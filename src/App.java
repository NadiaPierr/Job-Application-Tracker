import java.io.EOFException;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Scanner;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;

public class App {
    static final String VERSION = "0.28.0";

    public static void main(String[] args) {
        if (args.length == 1 && "--version".equals(args[0])) {
            System.out.println(VERSION);
            return;
        }
        boolean cli = false;
        Path dataDirectory = null;
        try {
            for (int index = 0; index < args.length; index++) {
                switch (args[index]) {
                    case "--cli" -> cli = true;
                    case "--data-dir" -> {
                        if (dataDirectory != null || index + 1 == args.length
                                || args[index + 1].isBlank() || args[index + 1].startsWith("--")) {
                            throw new IllegalArgumentException("--data-dir requires one directory path.");
                        }
                        dataDirectory = Path.of(args[++index]);
                    }
                    default -> throw new IllegalArgumentException("Unknown option " + args[index]);
                }
            }
        } catch (IllegalArgumentException exception) {
            System.err.println(exception.getMessage());
            System.err.println("Usage: App [--cli] [--data-dir <path>] or App --version");
            System.exit(2);
            return;
        }

        ApplicationStore store = new ApplicationStore(
                dataDirectory == null ? defaultDataDirectory() : dataDirectory.toAbsolutePath());
        if (cli) {
            try (Scanner input = new Scanner(System.in)) {
                new TrackerConsole(input, store).run();
            }
            return;
        }
        var window = new AtomicReference<TrackerWindow>();
        Path socket = Path.of(System.getProperty("java.io.tmpdir"),
                "JobApplicationTracker-" + SingleInstance.key(store.root()) + ".sock");
        if (!SingleInstance.claim(socket, () -> SwingUtilities.invokeLater(() -> {
            if (window.get() != null) {
                window.get().bringToFront(false);
            }
        }))) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            window.set(new TrackerWindow(store));
            window.get().show();
        });
    }

    private static Path defaultDataDirectory() {
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null && !localAppData.isBlank()) {
            return Path.of(localAppData, "JobApplicationTracker");
        }
        return Path.of(System.getProperty("user.home"), ".job-application-tracker");
    }

    private static final class TrackerConsole {
        private final Scanner input;
        private final ApplicationStore store;

        TrackerConsole(Scanner input, ApplicationStore store) {
            this.input = input;
            this.store = store;
        }

        void run() {
            System.out.println("Job Application Tracker " + VERSION);
            try {
                AutomaticBackup.run(store, LocalDateTime.now());
            } catch (IOException exception) {
                System.out.println("The automatic backup could not be created. " + exception.getMessage());
            }
            while (true) {
                System.out.println("\n1. Add application\n2. View applications\n3. View by source"
                        + "\n4. View archived applications\n0. Exit");
                try {
                    switch (read("Choose an option: ")) {
                        case "1":
                            addApplication();
                            break;
                        case "2":
                            viewApplications(false, false);
                            break;
                        case "3":
                            viewApplications(true, false);
                            break;
                        case "4":
                            viewApplications(false, true);
                            break;
                        case "0":
                            return;
                        default:
                            System.out.println("Choose one of the listed options.");
                    }
                } catch (EOFException exception) {
                    return;
                } catch (IOException | IllegalArgumentException exception) {
                    System.out.println("Could not complete the action: " + exception.getMessage());
                }
            }
        }

        private void addApplication() throws IOException {
            URI link = JobApplication.postingLink(read("Job posting link: "));
            String title = read("Job title (optional): ");
            String source = read("Posting source [" + link.getHost() + "]: ");
            LocalDate postedOn = readPostingDate(null);
            String category = read("Category (optional): ");
            JobApplication duplicate = store.list().stream().filter(job -> job.matchesLink(link))
                    .findFirst().orElse(null);
            if (duplicate != null) {
                System.out.println("This link is already saved for " + duplicate.title + ".");
                switch (read("1. Open existing  2. Save separately  0. Cancel: ")) {
                    case "1":
                        viewApplication(duplicate);
                        return;
                    case "2":
                        break;
                    default:
                        return;
                }
            }
            JobApplication job = JobApplication.create(link, title, source, postedOn, category);
            store.save(job);
            System.out.println("Application saved.");
        }

        private LocalDate readPostingDate(JobApplication existing) throws EOFException {
            String prompt = existing == null ? "Posting date (DD-MM-YYYY, optional): "
                    : "Posting date (DD-MM-YYYY) [" + existing.formattedPostingDate() + "]: ";
            while (true) {
                try {
                    String value = read(prompt);
                    if (value.isEmpty()) {
                        return existing == null ? null : existing.postedOn;
                    }
                    LocalDate date = JobApplication.parsePostingDate(value);
                    if (!date.isAfter(LocalDate.now())) {
                        return date;
                    }
                    System.out.println("Posting date must be today or earlier.");
                } catch (DateTimeParseException exception) {
                    System.out.println("Enter a valid date in DD-MM-YYYY format.");
                }
            }
        }

        private void viewApplications(boolean bySource, boolean archived) throws IOException {
            var listing = store.scan();
            if (!listing.damaged().isEmpty()) {
                System.out.println("\n" + listing.warning());
            }
            List<JobApplication> applications = listing.applications();
            applications.removeIf(job -> job.activity.archived() != archived);
            if (applications.isEmpty()) {
                System.out.println(archived ? "No archived applications." : "No active applications.");
                return;
            }
            if (bySource) {
                applications.sort(JobApplication.BY_SOURCE);
            }
            String previousGroup = null;
            for (int index = 0; index < applications.size(); index++) {
                JobApplication job = applications.get(index);
                String group = bySource ? job.source : job.category;
                boolean sameGroup = bySource ? group.equalsIgnoreCase(previousGroup) : group.equals(previousGroup);
                if (!sameGroup) {
                    System.out.println("\n" + (bySource ? group : JobApplication.categoryLabel(group)));
                    previousGroup = group;
                }
                System.out.printf("%d. %s [%s] | %s | %s%n", index + 1,
                        job.title, job.status, job.source, job.postingSummary(LocalDate.now()));
            }
            int choice = choose("Application number (0 to go back): ", applications.size());
            if (choice > 0) {
                viewApplication(applications.get(choice - 1));
            }
        }

        private void viewApplication(JobApplication job) throws IOException {
            while (true) {
                System.out.printf("%n%s [%s]%nLink: %s%nSource: %s%n%s%nCategory: %s%n",
                        job.title, job.status, job.link, job.source,
                        job.postingSummary(LocalDate.now()), JobApplication.categoryLabel(job.category));
                System.out.println("Applied on: " + (job.appliedOn == null ? "—" : job.formattedAppliedDate()));
                System.out.println("Company: " + job.activity.company());
                System.out.println("Location: " + job.activity.terms().place());
                System.out.println("Salary: " + job.activity.terms().salary());
                System.out.println("Recruiter / contact: " + job.activity.contact());
                List<Path> attachments = store.attachments(job);
                System.out.println(attachments.isEmpty() ? "No attachments." : "Attachments:");
                for (int index = 0; index < attachments.size(); index++) {
                    System.out.printf("  %d. %s%n", index + 1, attachments.get(index));
                }
                System.out.println("1. Change status\n2. Add file\n3. Remove file\n4. Change category"
                        + "\n5. Edit application\n6. Change application date\n7. "
                        + (job.activity.archived() ? "Unarchive application" : "Archive application")
                        + "\n8. Delete application\n0. Back");
                switch (choose("Choose an option: ", 8)) {
                    case 1:
                        job = changeStatus(job);
                        break;
                    case 2:
                        store.addAttachment(job, Path.of(read("Path to file: ")));
                        System.out.println("File attached.");
                        break;
                    case 3:
                        if (!attachments.isEmpty()) {
                            int choice = choose("File number to remove (0 to cancel): ", attachments.size());
                            if (choice > 0) {
                                store.removeAttachment(job, attachments.get(choice - 1));
                                System.out.println("Attachment removed.");
                            }
                        }
                        break;
                    case 4:
                        JobApplication updated = job.withCategory(read("Category (blank to clear): "));
                        store.save(updated);
                        job = updated;
                        break;
                    case 5:
                        job = editApplication(job);
                        break;
                    case 6:
                        try {
                            JobApplication dated = job.withAppliedOn(read("Applied on (DD-MM-YYYY, blank to clear): "));
                            store.save(dated);
                            job = dated;
                        } catch (DateTimeParseException exception) {
                            System.out.println("Enter a valid application date in DD-MM-YYYY format.");
                        } catch (IllegalArgumentException exception) {
                            System.out.println(exception.getMessage());
                        }
                        break;
                    case 7:
                        store.save(job.withActivity(job.activity.withArchived(!job.activity.archived())));
                        return;
                    case 8:
                        if ("y".equalsIgnoreCase(read("Move this application and its attachments"
                                + " to the Recycle Bin? [y/N]: "))) {
                            store.delete(job);
                            System.out.println("Application deleted.");
                            return;
                        }
                        break;
                    default:
                        return;
                }
            }
        }

        private JobApplication editApplication(JobApplication job) throws IOException {
            System.out.println("Press Enter to keep the value shown in brackets.");
            String link = read("Posting link [" + job.link + "]: ");
            URI updatedLink = link.isEmpty() ? job.link : JobApplication.postingLink(link);
            String title = read("Job title [" + job.title + "]: ");
            String source = read("Posting source [" + job.source + "]: ");
            LocalDate postedOn = readPostingDate(job);
            JobApplication updated = job.withPostingDetails(updatedLink,
                    title.isEmpty() ? job.title : title, source.isEmpty() ? job.source : source,
                    postedOn);
            if (!"y".equalsIgnoreCase(read("Save changes? [y/N]: "))) {
                return job;
            }
            store.save(updated);
            System.out.println("Application updated.");
            return updated;
        }

        private JobApplication changeStatus(JobApplication job) throws IOException {
            ApplicationStatus[] statuses = ApplicationStatus.values();
            for (int index = 0; index < statuses.length; index++) {
                System.out.printf("%d. %s%n", index + 1, statuses[index]);
            }
            int choice = choose("New status (0 to cancel): ", statuses.length);
            if (choice == 0) {
                return job;
            }
            JobApplication updated = job.withStatus(statuses[choice - 1]);
            store.save(updated);
            return updated;
        }

        private int choose(String prompt, int maximum) throws EOFException {
            while (true) {
                String value = read(prompt);
                try {
                    int number = Integer.parseInt(value);
                    if (number >= 0 && number <= maximum) {
                        return number;
                    }
                } catch (NumberFormatException exception) {
                    // Out-of-range and nonnumeric input share the same prompt.
                }
                System.out.println("Enter a number from 0 to " + maximum + ".");
            }
        }

        private String read(String prompt) throws EOFException {
            System.out.print(prompt);
            if (!input.hasNextLine()) {
                throw new EOFException();
            }
            return input.nextLine().trim();
        }
    }
}
