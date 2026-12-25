import java.time.LocalDateTime;
import java.util.List;

final class DueSummary {
    private static final int INTERVIEW_DAYS = 7;

    private DueSummary() {}

    /** The number of due follow-ups and interviews in the next seven days. */
    static long count(List<JobApplication> records, LocalDateTime now) {
        return followUps(records, now) + interviews(records, now);
    }

    private static long followUps(List<JobApplication> records, LocalDateTime now) {
        return records.stream().filter(job -> !job.activity.archived() && job.followUpOn != null
                && !job.followUpOn.isAfter(now.toLocalDate())).count();
    }

    private static long interviews(List<JobApplication> records, LocalDateTime now) {
        return records.stream().filter(job -> !job.activity.archived())
                .flatMap(job -> job.activity.interviews().stream())
                .filter(interview -> !interview.scheduledAt().isBefore(now)
                        && !interview.scheduledAt().isAfter(now.plusDays(INTERVIEW_DAYS))).count();
    }

    static String describe(List<JobApplication> records, LocalDateTime now) {
        long followUps = followUps(records, now);
        long interviews = interviews(records, now);
        String due = followUps == 0 ? "" : followUps + (followUps == 1 ? " follow-up due" : " follow-ups due");
        String upcoming = interviews == 0 ? "" : interviews + (interviews == 1 ? " interview" : " interviews")
                + " in the next " + INTERVIEW_DAYS + " days";
        return due + (due.isEmpty() || upcoming.isEmpty() ? "" : " and ") + upcoming;
    }
}
