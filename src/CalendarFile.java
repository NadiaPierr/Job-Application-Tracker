import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Writes agenda entries in the iCalendar format (RFC 5545) that calendar apps import. */
final class CalendarFile {
    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'")
            .withZone(ZoneOffset.UTC);
    private static final int MAX_LINE_BYTES = 75;

    private final StringBuilder text = new StringBuilder();

    private CalendarFile() {}

    /** Interview times are local to the zone. */
    static String format(List<Agenda.Entry> entries, ZoneId zone, Instant now) {
        CalendarFile file = new CalendarFile();
        file.line("BEGIN:VCALENDAR");
        file.line("VERSION:2.0");
        file.line("PRODID:-//Job Application Tracker//" + App.VERSION + "//EN");
        file.line("CALSCALE:GREGORIAN");
        file.line("METHOD:PUBLISH");
        entries.forEach(entry -> file.event(entry, zone, now));
        file.line("END:VCALENDAR");
        return file.text.toString();
    }

    private void event(Agenda.Entry entry, ZoneId zone, Instant now) {
        JobApplication job = entry.job();
        var interview = entry.interview();
        line("BEGIN:VEVENT");
        // The same entry keeps its ID, so that importing again does not add it twice.
        line("UID:" + (interview == null ? job.id + "-follow-up" : interview.id()) + "@job-application-tracker");
        line("DTSTAMP:" + UTC.format(now));
        // A higher number tells calendar apps to replace an earlier import.
        line("SEQUENCE:" + now.getEpochSecond() / 60);
        if (interview == null) {
            LocalDate day = entry.time().toLocalDate();
            line("DTSTART;VALUE=DATE:" + DateTimeFormatter.BASIC_ISO_DATE.format(day));
            line("DTEND;VALUE=DATE:" + DateTimeFormatter.BASIC_ISO_DATE.format(day.plusDays(1)));
            line("TRANSP:TRANSPARENT");
        } else {
            Instant start = entry.time().atZone(zone).toInstant();
            line("DTSTART:" + UTC.format(start));
            line("DTEND:" + UTC.format(start.plusSeconds(interview.minutes() * 60L)));
        }
        String company = job.activity.company();
        line("SUMMARY:" + escape((interview == null ? "Follow up" : interview.round()) + ": " + job.title
                + (company.isEmpty() ? "" : " (" + company + ")")));
        String description = "Posting: " + job.link;
        if (interview != null && interview.meetingLink() != null) {
            line("LOCATION:" + escape(interview.meetingLink().toString()));
            description = "Meeting: " + interview.meetingLink() + "\n" + description;
        }
        line("DESCRIPTION:" + escape(description));
        line("END:VEVENT");
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,")
                .replaceAll("\\R", "\\\\n").replaceAll("\\p{Cntrl}", " ");
    }

    // Long lines continue on the next line after a space, without splitting a character.
    private void line(String content) {
        int bytes = 0;
        for (int character : content.codePoints().toArray()) {
            String next = Character.toString(character);
            int size = next.getBytes(StandardCharsets.UTF_8).length;
            if (bytes + size > MAX_LINE_BYTES) {
                text.append("\r\n ");
                bytes = 1;
            }
            text.append(next);
            bytes += size;
        }
        text.append("\r\n");
    }
}
