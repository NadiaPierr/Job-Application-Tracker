import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import javax.swing.text.MutableAttributeSet;
import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.parser.ParserDelegator;

record PostingDetails(String title, LocalDate postedOn, boolean closed) {
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final Pattern CHARSET = Pattern.compile("(?i)charset\\s*=\\s*\"?([\\w.-]+)");
    private static final Pattern CLOSED_NOTICE = Pattern.compile(
            "(?i)\\b(?:this (?:job(?: posting)?|position|vacancy|posting|listing) "
                    + "(?:is no longer (?:available|accepting applications)|has (?:expired|been filled|been removed)|is closed)"
                    + "|we are no longer accepting applications for this (?:job|position))\\b");

    @SuppressWarnings("serial")
    static final class HttpFailure extends IOException {
        final int status;

        HttpFailure(int status) {
            super("The posting site returned HTTP " + status + ".");
            this.status = status;
        }
    }

    static PostingDetails fetch(URI link) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) link.toURL().openConnection();
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(5000);
        connection.setRequestProperty("Accept", "text/html, application/xhtml+xml");
        try {
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                throw new HttpFailure(status);
            }
            String contentType = connection.getContentType();
            if (contentType != null && !contentType.toLowerCase(Locale.ROOT).contains("html")) {
                throw new IOException("The link did not return an HTML page.");
            }
            Charset charset = StandardCharsets.UTF_8;
            if (contentType != null) {
                var match = CHARSET.matcher(contentType);
                if (match.find() && Charset.isSupported(match.group(1))) {
                    charset = Charset.forName(match.group(1));
                }
            }
            try (InputStream input = connection.getInputStream()) {
                byte[] html = input.readNBytes(MAX_BYTES + 1);
                if (html.length > MAX_BYTES) {
                    throw new IOException("The posting page is too large to read.");
                }
                return parse(new String(html, charset));
            }
        } finally {
            connection.disconnect();
        }
    }

    static PostingDetails parse(String html) throws IOException {
        PageMetadata page = new PageMetadata();
        new ParserDelegator().parse(new StringReader(html), page, true);
        boolean closed = CLOSED_NOTICE.matcher(page.visibleText).find()
                || page.heading.toString().strip().matches("(?i)(?:job|posting|position) (?:not found|no longer available)[.!]?");
        List<Map<?, ?>> postings = new ArrayList<>();
        for (String script : page.scripts) {
            try {
                collectPostings(new Json(script).read(), postings);
            } catch (IllegalArgumentException ignored) {
                // Other metadata can still be read if a script is malformed.
            }
        }
        List<Map<?, ?>> unique = postings.stream().distinct().toList();
        if (unique.size() > 1) {
            return new PostingDetails("", null, closed);
        }
        Map<?, ?> posting = unique.isEmpty() ? Map.of() : unique.getFirst();
        return new PostingDetails(firstText(posting.get("title"), page.openGraphTitle,
                page.heading.toString(), page.pageTitle.toString()),
                readDate(firstText(posting.get("datePosted"), page.postingDate)), closed);
    }

    private static void collectPostings(Object value, List<Map<?, ?>> postings) {
        if (value instanceof Map<?, ?> object) {
            Object type = object.get("@type");
            if (isPostingType(type) || type instanceof List<?> types
                    && types.stream().anyMatch(PostingDetails::isPostingType)) {
                postings.add(object);
            }
            object.values().forEach(child -> collectPostings(child, postings));
        } else if (value instanceof List<?> list) {
            list.forEach(child -> collectPostings(child, postings));
        }
    }

    private static boolean isPostingType(Object type) {
        return "JobPosting".equals(type) || "https://schema.org/JobPosting".equals(type)
                || "http://schema.org/JobPosting".equals(type);
    }

    private static String firstText(Object... values) {
        for (Object value : values) {
            if (value instanceof String text && !text.isBlank()) {
                return text.strip();
            }
        }
        return "";
    }

    private static LocalDate readDate(String text) {
        try {
            LocalDate date = LocalDate.from(DateTimeFormatter.ISO_DATE_TIME.parse(text));
            return date.isAfter(LocalDate.now()) ? null : date;
        } catch (DateTimeParseException ignored) {
            try {
                LocalDate date = LocalDate.parse(text);
                return date.isAfter(LocalDate.now()) ? null : date;
            } catch (DateTimeParseException invalid) {
                return null;
            }
        }
    }

    private static final class PageMetadata extends HTMLEditorKit.ParserCallback {
        final List<String> scripts = new ArrayList<>();
        final StringBuilder heading = new StringBuilder();
        final StringBuilder pageTitle = new StringBuilder();
        final StringBuilder visibleText = new StringBuilder();
        String openGraphTitle = "";
        String postingDate = "";
        boolean inHeading;
        boolean inTitle;
        boolean inJson;

        @Override
        public void handleStartTag(HTML.Tag tag, MutableAttributeSet attributes, int position) {
            if (tag == HTML.Tag.SCRIPT) {
                inJson = "application/ld+json".equalsIgnoreCase(
                        attribute(attributes, HTML.Attribute.TYPE));
            }
            inHeading |= tag == HTML.Tag.H1 && heading.isEmpty();
            inTitle |= tag == HTML.Tag.TITLE;
            readMetadata(tag, attributes);
        }

        @Override
        public void handleSimpleTag(HTML.Tag tag, MutableAttributeSet attributes, int position) {
            readMetadata(tag, attributes);
        }

        private void readMetadata(HTML.Tag tag, MutableAttributeSet attributes) {
            if (tag == HTML.Tag.META && "og:title".equalsIgnoreCase(attribute(attributes, "property"))) {
                openGraphTitle = firstText(openGraphTitle, attribute(attributes, HTML.Attribute.CONTENT));
            }
            if ("datePosted".equalsIgnoreCase(attribute(attributes, "itemprop"))
                    || tag == HTML.Tag.META && "datePosted".equalsIgnoreCase(
                            attribute(attributes, HTML.Attribute.NAME))) {
                postingDate = firstText(postingDate, attribute(attributes, HTML.Attribute.CONTENT),
                        attribute(attributes, "datetime"));
            }
        }

        @Override
        public void handleEndTag(HTML.Tag tag, int position) {
            if (tag == HTML.Tag.SCRIPT) inJson = false;
            if (tag == HTML.Tag.H1) inHeading = false;
            if (tag == HTML.Tag.TITLE) inTitle = false;
        }

        @Override
        public void handleText(char[] text, int position) {
            if (inHeading) heading.append(text);
            if (inTitle) pageTitle.append(text);
            visibleText.append(text).append(' ');
        }

        @Override
        public void handleComment(char[] text, int position) {
            if (inJson) scripts.add(new String(text));
        }

        private static String attribute(MutableAttributeSet attributes, Object name) {
            return firstText(attributes.getAttribute(name));
        }
    }

    // Read JSON values so nested organization titles cannot be mistaken for job titles.
    private static final class Json {
        private static final Pattern TOKEN = Pattern.compile(
                "\\s*(\"(?:[^\"\\\\\\p{Cntrl}]++|\\\\(?:[\"\\\\/bfnrt]|u[0-9a-fA-F]{4}))*+\""
                        + "|[{}\\[\\]:,]|true|false|null|-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?)");
        private static final Pattern ESCAPE = Pattern.compile("\\\\(u[0-9a-fA-F]{4}|.)");
        private final java.util.regex.Matcher tokens;
        private final String input;
        private int end;
        private String token;

        Json(String input) {
            this.input = input;
            tokens = TOKEN.matcher(input);
            advance();
        }

        Object read() {
            Object value = value(0);
            if (token != null) throw new IllegalArgumentException();
            return value;
        }

        private Object value(int depth) {
            if (depth > 64 || token == null) throw new IllegalArgumentException();
            if (take("{")) {
                Map<String, Object> object = new LinkedHashMap<>();
                if (!take("}")) {
                    do {
                        String name = string();
                        expect(":");
                        object.put(name, value(depth + 1));
                    } while (take(","));
                    expect("}");
                }
                return object;
            }
            if (take("[")) {
                List<Object> array = new ArrayList<>();
                if (!take("]")) {
                    do {
                        array.add(value(depth + 1));
                    } while (take(","));
                    expect("]");
                }
                return array;
            }
            if (token.startsWith("\"")) return string();
            if ("}:],".contains(token)) throw new IllegalArgumentException();
            String literal = token;
            advance();
            return new Literal(literal);
        }

        private record Literal(String value) {}

        private String string() {
            if (token == null || !token.startsWith("\"")) throw new IllegalArgumentException();
            String text = token.substring(1, token.length() - 1);
            advance();
            return ESCAPE.matcher(text).replaceAll(Json::unescape);
        }

        private static String unescape(MatchResult match) {
            String code = match.group(1);
            String value = switch (code.charAt(0)) {
                case 'u' -> String.valueOf((char) Integer.parseInt(code.substring(1), 16));
                case 'b', 'f', 'n', 'r', 't' -> " ";
                default -> code;
            };
            return java.util.regex.Matcher.quoteReplacement(value);
        }

        private void advance() {
            tokens.region(end, input.length());
            if (tokens.lookingAt()) {
                token = tokens.group(1);
                end = tokens.end();
            } else if (input.substring(end).isBlank()) {
                token = null;
            } else {
                throw new IllegalArgumentException();
            }
        }

        private boolean take(String expected) {
            if (!expected.equals(token)) return false;
            advance();
            return true;
        }

        private void expect(String expected) {
            if (!take(expected)) throw new IllegalArgumentException();
        }
    }
}
