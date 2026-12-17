import java.net.URI;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

record ApplicationActivity(String company, String contact, boolean archived,
                           List<StatusChange> statusChanges, List<Interview> interviews) {
    static final ApplicationActivity EMPTY = new ApplicationActivity("", "", false, List.of(), List.of());

    record StatusChange(Instant time, ApplicationStatus from, ApplicationStatus to) {}

    record Interview(LocalDateTime scheduledAt, String round, URI meetingLink, String notes) {}

    ApplicationActivity {
        company = company.strip();
        contact = contact.strip();
        statusChanges = List.copyOf(statusChanges);
        interviews = List.copyOf(interviews);
    }

    ApplicationActivity withEmployer(String company, String contact) {
        return new ApplicationActivity(company, contact, archived, statusChanges, interviews);
    }

    ApplicationActivity withArchived(boolean value) {
        return new ApplicationActivity(company, contact, value, statusChanges, interviews);
    }

    ApplicationActivity withStatusChange(ApplicationStatus from, ApplicationStatus to) {
        List<StatusChange> updated = new ArrayList<>(statusChanges);
        updated.add(new StatusChange(Instant.now(), from, to));
        return new ApplicationActivity(company, contact, archived, updated, interviews);
    }

    ApplicationActivity withInterviews(List<Interview> updated) {
        return new ApplicationActivity(company, contact, archived, statusChanges, updated);
    }
}
