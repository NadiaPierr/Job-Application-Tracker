import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.swing.text.MutableAttributeSet;
import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.parser.ParserDelegator;

record PostingDetails(String title, String company, LocalDate postedOn, boolean closed, JobTerms terms) {
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int FETCH_SECONDS = 20;
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(5)).build();
    private static final Pattern CHARSET = Pattern.compile("(?i)charset\\s*=\\s*\"?([\\w.-]+)");
    private static final Pattern ENTITY = Pattern.compile("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z]+);");
    private static final Map<String, String> ENTITIES = Map.ofEntries(
            Map.entry("amp", "&"), Map.entry("lt", "<"), Map.entry("gt", ">"), Map.entry("quot", "\""),
            Map.entry("apos", "'"), Map.entry("nbsp", " "), Map.entry("ndash", "–"), Map.entry("mdash", "—"),
            Map.entry("lsquo", "‘"), Map.entry("rsquo", "’"), Map.entry("ldquo", "“"), Map.entry("rdquo", "”"),
            Map.entry("hellip", "…"), Map.entry("bull", "•"), Map.entry("middot", "·"));
    private static final Pattern CLOSED_NOTICE = Pattern.compile(
            "(?i)\\b(?:this (?:job(?: posting)?|position|vacancy|posting|listing) "
                    + "(?:is no longer (?:available|accepting applications)|has (?:expired|been filled|been removed)|is closed)"
                    + "|we are no longer accepting applications for this (?:job|position))\\b");

    private static final String LINKEDIN_CLOSED = "No longer accepting applications";
    // Some sites wrap their JSON in a CDATA section, usually commented out.
    private static final Pattern CDATA = Pattern.compile(
            "\\A\\s*(?://|/\\*)?\\s*<!\\[CDATA\\[(?:\\s*\\*/)?|(?://|/\\*)?\\s*\\]\\]>(?:\\s*\\*/)?\\s*\\z");
    private static final Pattern POSTING_ID = Pattern.compile("(?i)[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}|[0-9]{6,}");
    private static final Pattern ACCESS_PAGE = Pattern.compile(
            "(?i)log-?in|sign-?in|auth|captcha|challenge|checkpoint|consent|verify|block");

    /** The site answered a posting's link with one of its other pages, such as its job search. */
    @SuppressWarnings("serial")
    static final class PostingReplaced extends IOException {
        PostingReplaced() {
            super("The link now opens a different page on the site, so the posting has probably been removed.");
        }
    }

    @SuppressWarnings("serial")
    static final class HttpFailure extends IOException {
        final int status;

        HttpFailure(int status) {
            super("The posting site returned HTTP " + status + ".");
            this.status = status;
        }

        /** Whether the site refused because of too many visits. LinkedIn also uses 999 for this. */
        boolean limited() {
            return status == 429 || status == 999;
        }
    }

    static PostingDetails fetch(URI link) throws IOException {
        HttpResponse<byte[]> response = send(link);
        if (!successful(response.statusCode())) {
            throw new HttpFailure(response.statusCode());
        }
        String contentType = response.headers().firstValue("Content-Type").orElse(null);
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
        PostingDetails details = parse(new String(response.body(), charset));
        if (details.company.isEmpty() && details.postedOn == null && !details.closed
                && replaced(link, response.uri())) {
            throw new PostingReplaced();
        }
        return details;
    }

    /** Whether a redirect within a site dropped the ID that the posting's link contains. */
    static boolean replaced(URI link, URI shown) {
        List<String> ids = POSTING_ID.matcher(link.getPath()).results().map(MatchResult::group).toList();
        return !ids.isEmpty() && ids.stream().noneMatch(shown.toString()::contains)
                && site(link).equals(site(shown)) && !ACCESS_PAGE.matcher(shown.getPath()).find();
    }

    // Ignores subdomains, since a site can redirect to a regional one.
    private static String site(URI link) {
        String[] parts = link.getHost().toLowerCase(Locale.ROOT).split("\\.");
        return parts.length < 2 ? parts[0] : parts[parts.length - 2] + "." + parts[parts.length - 1];
    }

    private static HttpResponse<byte[]> send(URI link) throws IOException {
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(link)
                    .header("Accept", "text/html, application/xhtml+xml")
                    .header("User-Agent", "JobApplicationTracker/" + App.VERSION).build();
        } catch (IllegalArgumentException exception) {
            throw new IOException("The posting link could not be requested.", exception);
        }
        // Error pages are reported by status, so their content is not needed.
        var pending = CLIENT.sendAsync(request, info -> successful(info.statusCode())
                ? HttpResponse.BodyHandlers.limiting(HttpResponse.BodyHandlers.ofByteArray(), MAX_BYTES).apply(info)
                : HttpResponse.BodySubscribers.replacing(new byte[0]));
        try {
            // This limit also covers a page that stops sending data partway through.
            return pending.get(FETCH_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            throw new IOException("The request was interrupted.", exception);
        } catch (TimeoutException exception) {
            pending.cancel(true);
            throw new IOException("The posting site took too long to respond.", exception);
        } catch (ExecutionException exception) {
            throw new IOException("The posting page could not be read.", exception.getCause());
        }
    }

    private static boolean successful(int status) {
        return status >= 200 && status < 300;
    }

    static PostingDetails parse(String html) throws IOException {
        PageMetadata page = new PageMetadata();
        new ParserDelegator().parse(new StringReader(html), page, true);
        boolean closed = page.closedLabel || CLOSED_NOTICE.matcher(page.visibleText).find()
                || page.heading.toString().strip().matches("(?i)(?:job|posting|position) (?:not found|no longer available)[.!]?");
        List<Map<?, ?>> postings = new ArrayList<>();
        for (String script : page.scripts) {
            try {
                collectPostings(new Json(CDATA.matcher(script).replaceAll("")).read(), postings);
            } catch (IllegalArgumentException ignored) {
                // Other metadata can still be read if a script is malformed.
            }
        }
        List<Map<?, ?>> unique = postings.stream().distinct().toList();
        if (unique.size() > 1) {
            return new PostingDetails("", "", null, closed, JobTerms.NONE);
        }
        Map<?, ?> posting = unique.isEmpty() ? Map.of() : unique.getFirst();
        return new PostingDetails(firstText(jsonText(posting.get("title")), page.title()),
                firstText(organizationName(posting.get("hiringOrganization")), page.company.toString()),
                readDate(firstText(posting.get("datePosted"), page.postingDate)), closed,
                new JobTerms(firstText(locations(posting.get("jobLocation")), page.location.toString()),
                        "TELECOMMUTE".equalsIgnoreCase(jsonText(posting.get("jobLocationType")))
                                ? JobTerms.Workplace.REMOTE : null,
                        salary(posting.get("baseSalary"))));
    }

    private static String locations(Object value) {
        List<String> places = (value instanceof List<?> list ? list.stream() : Stream.ofNullable(value))
                .map(PostingDetails::location).filter(place -> !place.isEmpty()).distinct().toList();
        return places.stream().limit(3).collect(Collectors.joining("; "))
                + (places.size() > 3 ? "; and " + (places.size() - 3) + " more" : "");
    }

    private static String location(Object place) {
        Object address = place instanceof Map<?, ?> object ? object.get("address") : place;
        if (!(address instanceof Map<?, ?> parts)) {
            return firstText(jsonText(address), place instanceof Map<?, ?> object ? jsonText(object.get("name")) : "");
        }
        Object country = parts.get("addressCountry");
        String area = Stream.of(parts.get("addressLocality"), parts.get("addressRegion")).map(PostingDetails::jsonText)
                .filter(text -> !text.isEmpty()).distinct().collect(Collectors.joining(", "));
        return firstText(area, jsonText(country instanceof Map<?, ?> object ? object.get("name") : country));
    }

    /** Returns text such as EUR 30,000–40,000 a year, or an empty string when no amount is given. */
    private static String salary(Object value) {
        if (!(value instanceof Map<?, ?> salary)) {
            return "";
        }
        Map<?, ?> range = salary.get("value") instanceof Map<?, ?> object ? object : salary;
        String low = amount(range.get("minValue"));
        String high = amount(range.get("maxValue"));
        String amount = low.isEmpty() || high.isEmpty() || low.equals(high)
                ? !low.isEmpty() ? (high.isEmpty() ? "from " : "") + low
                        : !high.isEmpty() ? "up to " + high : amount(range.get("value"))
                : low + "–" + high;
        if (amount.isEmpty()) {
            return "";
        }
        String period = switch (firstText(jsonText(range.get("unitText")), jsonText(salary.get("unitText")))
                .toUpperCase(Locale.ROOT)) {
            case "HOUR" -> " an hour";
            case "DAY" -> " a day";
            case "WEEK" -> " a week";
            case "MONTH" -> " a month";
            case "YEAR" -> " a year";
            default -> "";
        };
        return (firstText(jsonText(salary.get("currency")), jsonText(range.get("currency"))) + " " + amount + period).strip();
    }

    private static String amount(Object value) {
        String text = value instanceof Json.Literal literal ? literal.value() : jsonText(value);
        try {
            BigDecimal number = new BigDecimal(text);
            // Sites use zero for a missing amount. The upper limit also keeps huge exponents from being written out.
            return number.signum() <= 0 || number.compareTo(BigDecimal.valueOf(1_000_000_000_000L)) > 0 ? ""
                    : new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.ROOT)).format(number);
        } catch (NumberFormatException exception) {
            return "";
        }
    }

    private static String organizationName(Object organization) {
        if (organization instanceof List<?> list) {
            return list.isEmpty() ? "" : organizationName(list.getFirst());
        }
        return jsonText(organization instanceof Map<?, ?> object ? object.get("name") : organization);
    }

    // Sites often leave HTML entities in JSON text, which the HTML parser does not decode.
    private static String jsonText(Object value) {
        return ENTITY.matcher(firstText(value)).replaceAll(match -> {
            String name = match.group(1);
            String decoded = ENTITIES.get(name);
            if (name.startsWith("#")) {
                boolean hex = name.startsWith("x", 1) || name.startsWith("X", 1);
                int code = Integer.parseInt(name.substring(hex ? 2 : 1), hex ? 16 : 10);
                decoded = Character.isValidCodePoint(code) && !Character.isISOControl(code)
                        ? Character.toString(code) : null;
            }
            return Matcher.quoteReplacement(decoded == null ? match.group() : decoded);
        }).strip();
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
        final StringBuilder company = new StringBuilder();
        final StringBuilder location = new StringBuilder();
        final StringBuilder visibleText = new StringBuilder();
        String openGraphTitle = "";
        String postingDate = "";
        boolean inHeading;
        boolean inTitle;
        boolean inCompany;
        boolean inLocation;
        boolean inJson;
        boolean closedLabel;

        /** Returns the main heading when the page title only adds to it, such as a company and place. */
        String title() {
            String name = heading.toString().strip();
            String full = firstText(openGraphTitle, name, pageTitle.toString());
            boolean extended = !name.isEmpty() && full.length() > name.length()
                    && full.regionMatches(true, 0, name, 0, name.length())
                    && !Character.isLetterOrDigit(full.charAt(name.length()));
            return extended ? name : full;
        }

        @Override
        public void handleStartTag(HTML.Tag tag, MutableAttributeSet attributes, int position) {
            if (tag == HTML.Tag.SCRIPT) {
                inJson = "application/ld+json".equalsIgnoreCase(
                        attribute(attributes, HTML.Attribute.TYPE));
            }
            inHeading |= tag == HTML.Tag.H1 && heading.isEmpty();
            inTitle |= tag == HTML.Tag.TITLE;
            // LinkedIn's public pages give the company and location only in these elements.
            inCompany |= tag == HTML.Tag.A && company.isEmpty()
                    && attribute(attributes, HTML.Attribute.CLASS).contains("topcard__org-name-link");
            inLocation |= tag == HTML.Tag.SPAN && location.isEmpty()
                    && attribute(attributes, HTML.Attribute.CLASS).contains("topcard__flavor--bullet");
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
            if (tag == HTML.Tag.A) inCompany = false;
            if (tag == HTML.Tag.SPAN) inLocation = false;
        }

        @Override
        public void handleText(char[] text, int position) {
            if (inHeading) heading.append(text);
            if (inTitle) pageTitle.append(text);
            if (inCompany) company.append(text);
            if (inLocation) location.append(text);
            // LinkedIn shows this as a label of its own. Within a sentence it could mean anything.
            closedLabel |= new String(text).strip().equalsIgnoreCase(LINKEDIN_CLOSED);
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
        private final Matcher tokens;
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
            return Matcher.quoteReplacement(value);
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
