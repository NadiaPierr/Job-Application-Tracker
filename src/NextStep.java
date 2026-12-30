import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;

/** The earliest follow-up or upcoming interview for an application, or how long it has been quiet. */
record NextStep(Kind kind, LocalDate date, ApplicationActivity.Interview interview, LocalDate today) {
    enum Kind { INTERVIEW, FOLLOW_UP, QUIET, NONE, ARCHIVED }

    private static final int QUIET_DAYS = 14;
    private static final int FOLLOW_UP_DAYS = 7;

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
        if (interview != null) {
            return new NextStep(Kind.INTERVIEW, interview.scheduledAt().toLocalDate(), interview, today);
        }
        LocalDate since = waitingSince(job);
        return since == null || since.isAfter(today.minusDays(QUIET_DAYS))
                ? new NextStep(Kind.NONE, null, null, today) : new NextStep(Kind.QUIET, since, null, today);
    }

    /** The date of the last sign of progress while waiting for the employer, or null when not waiting. */
    private static LocalDate waitingSince(JobApplication job) {
        if (job.status != ApplicationStatus.APPLIED && job.status != ApplicationStatus.INTERVIEWING) {
            return null;
        }
        // The applied date can be earlier than the day the status was recorded here.
        LocalDate since = job.status == ApplicationStatus.APPLIED ? job.appliedOn : null;
        if (since == null) {
            var changes = job.activity.statusChanges();
            since = changes.isEmpty() ? job.appliedOn
                    : LocalDate.ofInstant(changes.getLast().time(), ZoneId.systemDefault());
        }
        // Every interview is in the past here.
        for (var interview : job.activity.interviews()) {
            LocalDate held = interview.scheduledAt().toLocalDate();
            since = since == null || held.isAfter(since) ? held : since;
        }
        return since;
    }

    /** A week after applying, or a week from today when that has passed. Null unless the status is Applied. */
    static LocalDate suggestedFollowUp(JobApplication job, LocalDate today) {
        if (job.status != ApplicationStatus.APPLIED) {
            return null;
        }
        LocalDate afterApplying = job.appliedOn == null ? today : job.appliedOn.plusDays(FOLLOW_UP_DAYS);
        return afterApplying.isAfter(today) ? afterApplying : today.plusDays(FOLLOW_UP_DAYS);
    }

    /** Whether a follow-up is due today or overdue. */
    boolean due() {
        return kind == Kind.FOLLOW_UP && !date.isAfter(today);
    }

    /** Whether to show this in the list: overdue, within 7 days, or quiet. */
    boolean soon() {
        return date != null && !date.isAfter(today.plusDays(7));
    }

    String heading() {
        return switch (kind) {
            case INTERVIEW -> interview.round();
            case FOLLOW_UP -> "Follow up";
            case QUIET -> quietLabel();
            case NONE -> "Nothing scheduled";
            case ARCHIVED -> "Archived";
        };
    }

    String detail() {
        return switch (kind) {
            case INTERVIEW -> InterviewDialog.formatTime(interview.scheduledAt()) + ", " + relativeDay(today, date);
            case FOLLOW_UP -> followUpLabel(date, today);
            case QUIET -> "Waiting since " + JobApplication.formatPostingDate(date) + ". Follow up, or close it.";
            case NONE -> "Schedule a follow-up or add an interview.";
            case ARCHIVED -> "Unarchive this application to see its next step.";
        };
    }

    /** A short label for the application list, or an empty string when nothing is scheduled. */
    String summary() {
        return switch (kind) {
            case INTERVIEW -> "Interview " + relativeDay(today, date);
            case FOLLOW_UP -> "Follow-up " + relativeDay(today, date);
            case QUIET -> quietLabel();
            case NONE, ARCHIVED -> "";
        };
    }

    private String quietLabel() {
        return "No reply for " + ChronoUnit.DAYS.between(date, today) + " days";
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
