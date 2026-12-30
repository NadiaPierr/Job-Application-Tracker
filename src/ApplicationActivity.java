import java.net.URI;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

record ApplicationActivity(String company, String contact, JobTerms terms, boolean archived,
                           List<StatusChange> statusChanges, List<Interview> interviews) {
    static final ApplicationActivity EMPTY = new ApplicationActivity("", "", JobTerms.NONE, false, List.of(), List.of());

    record StatusChange(Instant time, ApplicationStatus from, ApplicationStatus to) {}

    /** The ID stays the same when the interview changes, so that calendars can recognize it. */
    record Interview(UUID id, LocalDateTime scheduledAt, int minutes, String round, URI meetingLink, String notes) {
        static final int DEFAULT_MINUTES = 60;
        static final int MAX_MINUTES = 24 * 60;

        Interview {
            if (minutes < 1 || minutes > MAX_MINUTES) {
                throw new IllegalArgumentException("Invalid interview length.");
            }
        }
    }

    ApplicationActivity {
        company = company.strip();
        contact = contact.strip();
        statusChanges = List.copyOf(statusChanges);
        interviews = List.copyOf(interviews);
    }

    ApplicationActivity withEmployer(String company, String contact) {
        return new ApplicationActivity(company, contact, terms, archived, statusChanges, interviews);
    }

    ApplicationActivity withTerms(JobTerms updated) {
        return new ApplicationActivity(company, contact, updated, archived, statusChanges, interviews);
    }

    ApplicationActivity withArchived(boolean value) {
        return new ApplicationActivity(company, contact, terms, value, statusChanges, interviews);
    }

    ApplicationActivity withStatusChange(ApplicationStatus from, ApplicationStatus to) {
        List<StatusChange> updated = new ArrayList<>(statusChanges);
        updated.add(new StatusChange(Instant.now(), from, to));
        return new ApplicationActivity(company, contact, terms, archived, updated, interviews);
    }

    ApplicationActivity withInterviews(List<Interview> updated) {
        return new ApplicationActivity(company, contact, terms, archived, statusChanges, updated);
    }
}
