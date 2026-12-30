import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

final class SourcePerformance {
    /** The typical reply days are the median, or null when no reply can be timed. */
    record Row(String source, int applied, int replied, Integer replyDays, int interviewed, int offered) {
        Share replies() {
            return new Share(replied, applied);
        }
    }

    /** A count with its percentage. Sorts by percentage first. */
    record Share(int count, int total) implements Comparable<Share> {
        int percent() {
            return total == 0 ? 0 : Math.round(100f * count / total);
        }

        @Override
        public int compareTo(Share other) {
            int order = Long.compare((long) count * other.total, (long) other.count * total);
            return order != 0 ? order : Integer.compare(count, other.count);
        }

        @Override
        public String toString() {
            return count + " (" + percent() + "%)";
        }
    }

    private SourcePerformance() {}

    static List<Row> summarize(List<JobApplication> records, LocalDate from, LocalDate through) {
        var sources = new TreeMap<String, List<JobApplication>>(String.CASE_INSENSITIVE_ORDER);
        for (JobApplication job : applied(records, from, through)) {
            sources.computeIfAbsent(job.source, ignored -> new ArrayList<>()).add(job);
        }
        return sources.entrySet().stream().map(source -> row(source.getKey(), source.getValue())).toList();
    }

    /** All sources together. */
    static Row total(List<JobApplication> records, LocalDate from, LocalDate through) {
        return row("", applied(records, from, through));
    }

    private static List<JobApplication> applied(List<JobApplication> records, LocalDate from, LocalDate through) {
        return records.stream().filter(job -> {
            LocalDate date = job.appliedOn;
            if ((from != null && (date == null || date.isBefore(from)))
                    || (through != null && (date == null || date.isAfter(through)))) {
                return false;
            }
            return date != null || replied(job) || job.reached(ApplicationStatus.APPLIED);
        }).toList();
    }

    private static Row row(String source, List<JobApplication> jobs) {
        List<Long> days = jobs.stream().map(SourcePerformance::replyDays).filter(value -> value != null).sorted().toList();
        int middle = days.size() / 2;
        Integer typical = days.isEmpty() ? null : days.size() % 2 == 1 ? days.get(middle).intValue()
                : (int) Math.round((days.get(middle - 1) + days.get(middle)) / 2.0);
        return new Row(source, jobs.size(), count(jobs, SourcePerformance::replied), typical,
                count(jobs, job -> job.reached(ApplicationStatus.INTERVIEWING)),
                count(jobs, job -> job.reached(ApplicationStatus.OFFERED)));
    }

    private static int count(List<JobApplication> jobs, java.util.function.Predicate<JobApplication> condition) {
        return (int) jobs.stream().filter(condition).count();
    }

    // Withdrawing is the applicant's own decision, so it is not a reply.
    private static boolean reply(ApplicationStatus status) {
        return status == ApplicationStatus.INTERVIEWING || status == ApplicationStatus.OFFERED
                || status == ApplicationStatus.REJECTED;
    }

    private static boolean replied(JobApplication job) {
        return reply(job.status) || job.activity.statusChanges().stream()
                .anyMatch(change -> reply(change.from()) || reply(change.to()));
    }

    /** Days from applying until the first reply was recorded, or null when either is unknown. */
    private static Long replyDays(JobApplication job) {
        if (job.appliedOn == null) {
            return null;
        }
        return job.activity.statusChanges().stream().filter(change -> reply(change.to())).findFirst()
                .map(change -> ChronoUnit.DAYS.between(job.appliedOn, LocalDate.ofInstant(change.time(), ZoneId.systemDefault())))
                .filter(days -> days >= 0).orElse(null);
    }
}
