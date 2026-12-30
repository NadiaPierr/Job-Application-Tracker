import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;

/** The orders available for the application list. */
enum ApplicationOrder {
    UPCOMING("Upcoming first"), NEWEST("Newest first"), COMPANY("Company A to Z");

    private static final Comparator<JobApplication> BY_NEWEST =
            Comparator.comparing(ApplicationOrder::addedAt, Comparator.reverseOrder())
                    .thenComparing(job -> job.title, String.CASE_INSENSITIVE_ORDER).thenComparing(job -> job.id);

    private final String label;

    ApplicationOrder(String label) {
        this.label = label;
    }

    @Override
    public String toString() {
        return label;
    }

    Comparator<JobApplication> comparator(LocalDateTime now) {
        return switch (this) {
            case UPCOMING -> Comparator.comparing((JobApplication job) -> upcomingDate(job, now),
                    Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(BY_NEWEST);
            case NEWEST -> BY_NEWEST;
            case COMPANY -> Comparator.comparing((JobApplication job) -> job.activity.company().isEmpty())
                    .thenComparing(job -> job.activity.company(), String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(BY_NEWEST);
        };
    }

    /** The date of an event that is overdue or within 7 days, or null. */
    private static LocalDate upcomingDate(JobApplication job, LocalDateTime now) {
        NextStep next = NextStep.of(job, now);
        return next.kind() != NextStep.Kind.QUIET && next.soon() ? next.date() : null;
    }

    private static Instant addedAt(JobApplication job) {
        var changes = job.activity.statusChanges();
        return changes.isEmpty() ? Instant.EPOCH : changes.getFirst().time();
    }

    static ApplicationOrder named(String name) {
        for (ApplicationOrder order : values()) {
            if (order.name().equals(name)) {
                return order;
            }
        }
        return UPCOMING;
    }
}
