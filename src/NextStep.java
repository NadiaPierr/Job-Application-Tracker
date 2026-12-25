import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;

/** The earliest follow-up or upcoming interview for an application. */
record NextStep(Kind kind, LocalDate date, ApplicationActivity.Interview interview, LocalDate today) {
    enum Kind { INTERVIEW, FOLLOW_UP, NONE, ARCHIVED }

    static NextStep of(JobApplication job, LocalDateTime now) {
        LocalDate today = now.toLocalDate();
        if (job.activity.archived()) {
            return new NextStep(Kind.ARCHIVED, null, null, today);
        }
        var interview = job.activity.interviews().stream()
                .filter(candidate -> !candidate.scheduledAt().isBefore(now))
                .min(Comparator.comparing(ApplicationActivity.Interview::scheduledAt)).orElse(null);
        if (job.followUpOn != null && (interview == null
                || !job.followUpOn.isAfter(interview.scheduledAt().toLocalDate()))) {
            return new NextStep(Kind.FOLLOW_UP, job.followUpOn, null, today);
        }
        return interview == null ? new NextStep(Kind.NONE, null, null, today)
                : new NextStep(Kind.INTERVIEW, interview.scheduledAt().toLocalDate(), interview, today);
    }

    /** Whether a follow-up is due today or overdue. */
    boolean due() {
        return kind == Kind.FOLLOW_UP && !date.isAfter(today);
    }

    /** Whether the next step is overdue or within 7 days. */
    boolean soon() {
        return date != null && !date.isAfter(today.plusDays(7));
    }

    String heading() {
        return switch (kind) {
            case INTERVIEW -> interview.round();
            case FOLLOW_UP -> "Follow up";
            case NONE -> "Nothing scheduled";
            case ARCHIVED -> "Archived";
        };
    }

    String detail() {
        return switch (kind) {
            case INTERVIEW -> InterviewDialog.formatTime(interview.scheduledAt()) + ", " + relativeDay(today, date);
            case FOLLOW_UP -> followUpLabel(date, today);
            case NONE -> "Schedule a follow-up or add an interview.";
            case ARCHIVED -> "Unarchive this application to see its next step.";
        };
    }

    /** A short label for the application list, or an empty string when nothing is scheduled. */
    String summary() {
        return switch (kind) {
            case INTERVIEW -> "Interview " + relativeDay(today, date);
            case FOLLOW_UP -> "Follow-up " + relativeDay(today, date);
            case NONE, ARCHIVED -> "";
        };
    }

    static String followUpLabel(LocalDate date, LocalDate today) {
        return date == null ? "No follow-up scheduled"
                : JobApplication.formatPostingDate(date) + ", " + relativeDay(today, date);
    }

    static String relativeDay(LocalDate today, LocalDate date) {
        long days = ChronoUnit.DAYS.between(today, date);
        if (days < 0) {
            return days == -1 ? "1 day overdue" : -days + " days overdue";
        }
        return days == 0 ? "today" : days == 1 ? "tomorrow" : "in " + days + " days";
    }
}
