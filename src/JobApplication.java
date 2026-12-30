import java.net.URI;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

final class JobApplication {
    static final Comparator<JobApplication> BY_SOURCE =
            Comparator.comparing((JobApplication job) -> job.source, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(job -> job.postedOn, Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(job -> job.title).thenComparing(job -> job.id);

    private static final DateTimeFormatter POSTING_DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd-MM-uuuu", Locale.ROOT)
                    .withResolverStyle(ResolverStyle.STRICT);

    private static final Pattern TRACKING_PARAMETER = Pattern.compile(
            "(?i)(?:utm_[^=]*|gclid|gbraid|wbraid|dclid|fbclid|msclkid|mc_cid|mc_eid|gh_src|trk)(?:=.*)?");

    static LocalDate parsePostingDate(String value) {
        return LocalDate.parse(value, POSTING_DATE_FORMAT);
    }

    static LocalDate parseOptionalDate(String value) {
        return value.isBlank() ? null : parsePostingDate(value.strip());
    }

    static URI postingLink(String value) {
        URI link;
        try {
            link = URI.create(value);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Enter a full HTTP or HTTPS link.");
        }
        if (link.getHost() == null || (!"http".equalsIgnoreCase(link.getScheme())
                && !"https".equalsIgnoreCase(link.getScheme()))) {
            throw new IllegalArgumentException("Enter a full HTTP or HTTPS link.");
        }
        return link;
    }

    static JobApplication create(URI link, String title, String source, LocalDate postedOn,
                                 String category) {
        return withPostingDetails(UUID.randomUUID(), link, title, source, postedOn,
                ApplicationStatus.SAVED, category, null, "", null,
                ApplicationActivity.EMPTY.withStatusChange(ApplicationStatus.SAVED, ApplicationStatus.SAVED));
    }

    JobApplication withPostingDetails(URI link, String title, String source, LocalDate postedOn) {
        return withPostingDetails(id, link, title, source, postedOn, status, category, followUpOn, notes,
                appliedOn, activity);
    }

    private static JobApplication withPostingDetails(UUID id, URI link, String title,
                                                     String source, LocalDate postedOn,
                                                     ApplicationStatus status, String category,
                                                     LocalDate followUpOn, String notes, LocalDate appliedOn,
                                                     ApplicationActivity activity) {
        if (postedOn != null && postedOn.isAfter(LocalDate.now())) {
            throw new IllegalArgumentException("Posting date must be today or earlier.");
        }
        return new JobApplication(id, link,
                title.isEmpty() ? link.toString() : title,
                source.isEmpty() ? link.getHost() : source, postedOn, status, category, followUpOn, notes,
                appliedOn, activity);
    }

    final UUID id;
    final URI link;
    final String title;
    final String source;
    final LocalDate postedOn;
    final ApplicationStatus status;
    final String category;
    final LocalDate followUpOn;
    final String notes;
    final LocalDate appliedOn;
    final ApplicationActivity activity;

    JobApplication(UUID id, URI link, String title, String source, LocalDate postedOn,
                   ApplicationStatus status, String category, LocalDate followUpOn, String notes,
                   LocalDate appliedOn, ApplicationActivity activity) {
        this.id = id;
        this.link = link;
        this.title = title;
        this.source = source;
        this.postedOn = postedOn;
        this.status = status;
        this.category = category.strip();
        this.followUpOn = followUpOn;
        this.notes = notes;
        this.appliedOn = appliedOn;
        this.activity = activity;
    }

    JobApplication withStatus(ApplicationStatus newStatus) {
        if (newStatus == status) {
            return this;
        }
        // Later stages imply an earlier application, so only a saved job is dated today.
        LocalDate applied = appliedOn == null && status == ApplicationStatus.SAVED
                && newStatus == ApplicationStatus.APPLIED ? LocalDate.now() : appliedOn;
        return new JobApplication(id, link, title, source, postedOn, newStatus, category, followUpOn, notes,
                applied, activity.withStatusChange(status, newStatus));
    }

    JobApplication withCategory(String newCategory) {
        return new JobApplication(id, link, title, source, postedOn, status, newCategory, followUpOn, notes,
                appliedOn, activity);
    }

    JobApplication withFollowUp(LocalDate date, String notes) {
        return new JobApplication(id, link, title, source, postedOn, status, category, date, notes, appliedOn, activity);
    }

    JobApplication withAppliedOn(String value) {
        LocalDate date = parseOptionalDate(value);
        if (date != null && date.isAfter(LocalDate.now())) {
            throw new IllegalArgumentException("Application date must be today or earlier.");
        }
        return new JobApplication(id, link, title, source, postedOn, status, category, followUpOn, notes, date, activity);
    }

    JobApplication withActivity(ApplicationActivity updated) {
        return new JobApplication(id, link, title, source, postedOn, status, category, followUpOn, notes,
                appliedOn, updated);
    }

    boolean reached(ApplicationStatus stage) {
        return status == stage || activity.statusChanges().stream()
                .anyMatch(change -> change.from() == stage || change.to() == stage);
    }

    String formattedAppliedDate() {
        return appliedOn == null ? "" : formatPostingDate(appliedOn);
    }

    boolean matchesSearch(String query) {
        String text = String.join(" ", title, source, categoryLabel(category), link.toString(),
                activity.company(), activity.contact(), activity.terms().place(), activity.terms().salary(), notes,
                activity.interviews().stream().map(interview -> interview.round() + " " + interview.notes())
                        .collect(Collectors.joining(" ")));
        return text.toLowerCase(Locale.ROOT).contains(query.strip().toLowerCase(Locale.ROOT));
    }

    boolean matchesLink(URI other) {
        return comparableLink(link).equals(comparableLink(other));
    }

    // Ignore differences that lead to the same posting, but keep other query values such as job IDs.
    private static String comparableLink(URI link) {
        URI normalized = link.normalize();
        int port = normalized.getPort();
        String path = normalized.getRawPath() == null ? "" : normalized.getRawPath().replaceFirst("/+$", "");
        String query = normalized.getRawQuery() == null ? "" : Arrays.stream(normalized.getRawQuery().split("&"))
                .filter(parameter -> !parameter.isEmpty() && !TRACKING_PARAMETER.matcher(parameter).matches())
                .collect(Collectors.joining("&"));
        return normalized.getHost().toLowerCase(Locale.ROOT)
                + (port == -1 || port == 80 || port == 443 ? "" : ":" + port)
                + path + (query.isEmpty() ? "" : "?" + query);
    }

    static String categoryLabel(String category) {
        return category.isEmpty() ? "Uncategorized" : category;
    }

    String formattedPostingDate() {
        return postedOn == null ? "" : formatPostingDate(postedOn);
    }

    static String formatPostingDate(LocalDate date) {
        return POSTING_DATE_FORMAT.format(date);
    }

    String postingSummary(LocalDate today) {
        return postedOn == null ? "Posting date not recorded"
                : "Posted " + formattedPostingDate() + " (" + ageOn(today) + ")";
    }

    /** The posting date with its age in days, or an empty string when it is not recorded. */
    String postedLabel(LocalDate today) {
        if (postedOn == null) {
            return "";
        }
        long days = Math.max(0, ChronoUnit.DAYS.between(postedOn, today));
        return formattedPostingDate() + ", "
                + (days == 0 ? "today" : days == 1 ? "1 day ago" : days + " days ago");
    }

    String ageOn(LocalDate date) {
        if (postedOn == null) {
            return "Unknown";
        }
        long days = Math.max(0, ChronoUnit.DAYS.between(postedOn, date));
        long months = Math.max(0, ChronoUnit.MONTHS.between(postedOn, date));
        return String.format("%d days / %d full weeks / %d full months", days, days / 7, months);
    }
}
