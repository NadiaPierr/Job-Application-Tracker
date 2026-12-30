import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Follow-ups and upcoming interviews from active applications, in date order. */
final class Agenda {
    enum Group {
        OVERDUE("Overdue"), TODAY("Today"), NEXT_WEEK("Next 7 days"), LATER("Later");

        private final String label;

        Group(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** The interview is null for a follow-up. */
    record Entry(JobApplication job, LocalDateTime time, ApplicationActivity.Interview interview) {
        Group group(LocalDate today) {
            LocalDate date = time.toLocalDate();
            if (date.isBefore(today)) {
                return Group.OVERDUE;
            }
            if (date.equals(today)) {
                return Group.TODAY;
            }
            return date.isAfter(today.plusDays(7)) ? Group.LATER : Group.NEXT_WEEK;
        }
    }

    private Agenda() {}

    /** Leaves out overdue follow-ups, which have no use in a calendar. */
    static List<Entry> upcoming(List<JobApplication> records, LocalDateTime now) {
        return entries(records, now).stream()
                .filter(entry -> entry.group(now.toLocalDate()) != Group.OVERDUE).toList();
    }

    static List<Entry> entries(List<JobApplication> records, LocalDateTime now) {
        var entries = new ArrayList<Entry>();
        for (JobApplication job : records) {
            if (job.activity.archived()) {
                continue;
            }
            if (job.followUpOn != null) {
                entries.add(new Entry(job, job.followUpOn.atStartOfDay(), null));
            }
            for (var interview : job.activity.interviews()) {
                if (!interview.scheduledAt().isBefore(now)) {
                    entries.add(new Entry(job, interview.scheduledAt(), interview));
                }
            }
        }
        entries.sort(Comparator.comparing(Entry::time));
        return entries;
    }
}
