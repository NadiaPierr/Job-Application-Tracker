import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

final class SourcePerformance {
    record Row(String source, int applied, int interviewed, int offered) {}

    private SourcePerformance() {}

    static List<Row> summarize(List<JobApplication> records, LocalDate from, LocalDate through) {
        var counts = new TreeMap<String, int[]>(String.CASE_INSENSITIVE_ORDER);
        for (JobApplication job : records) {
            LocalDate date = job.appliedOn;
            if ((from != null && (date == null || date.isBefore(from)))
                    || (through != null && (date == null || date.isAfter(through)))) {
                continue;
            }
            boolean interviewed = job.reached(ApplicationStatus.INTERVIEWING);
            boolean offered = job.reached(ApplicationStatus.OFFERED);
            if (date == null && !interviewed && !offered && !job.reached(ApplicationStatus.APPLIED)
                    && !job.reached(ApplicationStatus.REJECTED)) {
                continue;
            }
            int[] source = counts.computeIfAbsent(job.source, ignored -> new int[3]);
            source[0]++;
            if (interviewed) {
                source[1]++;
            }
            if (offered) {
                source[2]++;
            }
        }
        List<Row> rows = new ArrayList<>();
        counts.forEach((source, values) -> rows.add(new Row(source, values[0], values[1], values[2])));
        return rows;
    }
}
