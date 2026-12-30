import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;

final class ApplicationStore {
    static final String METADATA = "application.properties";
    static final String CHECK_HISTORY = "posting-checks.properties";
    private static final String FORMAT_VERSION = "1";
    private final Path root;

    ApplicationStore(Path root) {
        this.root = root;
    }

    record Listing(List<JobApplication> applications, List<Path> damaged) {
        String warning() {
            String files = damaged.stream().limit(5).map(Path::toString).collect(Collectors.joining("\n"));
            if (damaged.size() > 5) {
                files += "\nand " + (damaged.size() - 5) + " more";
            }
            return "These application records could not be read and are not shown:\n" + files
                    + "\n\nThe files have not been changed. To recover a record from a backup, move its folder"
                    + "\nout of the tracker data directory, then restore the backup.";
        }
    }

    List<JobApplication> list() throws IOException {
        return scan().applications();
    }

    // Keep readable records available when others are damaged.
    Listing scan() throws IOException {
        Files.createDirectories(root);
        List<JobApplication> applications = new ArrayList<>();
        List<Path> damaged = new ArrayList<>();
        try (DirectoryStream<Path> directories = Files.newDirectoryStream(root)) {
            for (Path directory : directories) {
                Path metadata = directory.resolve(METADATA);
                if (Files.isRegularFile(metadata)) {
                    try {
                        applications.add(load(metadata));
                    } catch (IOException exception) {
                        damaged.add(metadata);
                    }
                }
            }
        }
        applications.sort(Comparator.comparing((JobApplication job) -> job.category)
                .thenComparing(job -> job.postedOn, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(job -> job.title).thenComparing(job -> job.id));
        damaged.sort(Comparator.naturalOrder());
        return new Listing(applications, damaged);
    }

    private JobApplication load(Path metadata) throws IOException {
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(metadata)) {
            properties.load(input);
            if (!FORMAT_VERSION.equals(properties.getProperty("formatVersion"))) {
                throw new IOException("Unsupported data format in " + metadata);
            }
            return new JobApplication(
                    UUID.fromString(metadata.getParent().getFileName().toString()),
                    JobApplication.postingLink(required(properties, "link")),
                    required(properties, "title"),
                    required(properties, "source"),
                    properties.getProperty("postedOn") == null ? null
                            : LocalDate.parse(properties.getProperty("postedOn")),
                    ApplicationStatus.valueOf(properties.getProperty("status")),
                    properties.getProperty("category", ""),
                    properties.getProperty("followUpOn") == null ? null
                            : LocalDate.parse(properties.getProperty("followUpOn")),
                    properties.getProperty("notes", ""),
                    properties.getProperty("appliedOn") == null ? null
                            : LocalDate.parse(properties.getProperty("appliedOn")),
                    readActivity(properties, metadata.getParent().getFileName().toString()));
        } catch (RuntimeException exception) {
            throw new IOException("Invalid application data in " + metadata, exception);
        }
    }

    synchronized void save(JobApplication job) throws IOException {
        Path directory = root.resolve(job.id.toString());
        Files.createDirectories(directory);
        Properties properties = new Properties();
        properties.setProperty("formatVersion", FORMAT_VERSION);
        properties.setProperty("link", job.link.toString());
        properties.setProperty("title", job.title);
        properties.setProperty("source", job.source);
        if (job.postedOn != null) {
            properties.setProperty("postedOn", job.postedOn.toString());
        }
        properties.setProperty("status", job.status.name());
        properties.setProperty("category", job.category);
        if (job.followUpOn != null) {
            properties.setProperty("followUpOn", job.followUpOn.toString());
        }
        properties.setProperty("notes", job.notes);
        if (job.appliedOn != null) {
            properties.setProperty("appliedOn", job.appliedOn.toString());
        }
        writeActivity(properties, job.activity);
        writeProperties(directory.resolve(METADATA), properties);
    }

    void delete(JobApplication job) throws IOException {
        delete(job, folder -> Desktop.isDesktopSupported()
                && Desktop.getDesktop().isSupported(Desktop.Action.MOVE_TO_TRASH)
                && Desktop.getDesktop().moveToTrash(folder));
    }

    synchronized void delete(JobApplication job, Predicate<File> recycle) throws IOException {
        if (!recycle.test(root.resolve(job.id.toString()).toFile())) {
            throw new IOException("The application could not be moved to the Recycle Bin."
                    + " Close any of its attachments that are open and try again.");
        }
    }

    private static ApplicationActivity readActivity(Properties properties, String jobId) {
        List<ApplicationActivity.StatusChange> changes = new ArrayList<>();
        int changeCount = entryCount(properties, "statusChanges", 3);
        for (int index = 0; index < changeCount; index++) {
            String key = "statusChange." + index + ".";
            changes.add(new ApplicationActivity.StatusChange(Instant.parse(required(properties, key + "time")),
                    ApplicationStatus.valueOf(required(properties, key + "from")),
                    ApplicationStatus.valueOf(required(properties, key + "to"))));
        }
        List<ApplicationActivity.Interview> interviews = new ArrayList<>();
        int interviewCount = entryCount(properties, "interviews", 4);
        for (int index = 0; index < interviewCount; index++) {
            String key = "interview." + index + ".";
            String link = required(properties, key + "link");
            String time = required(properties, key + "time");
            String round = required(properties, key + "round");
            String id = properties.getProperty(key + "id");
            interviews.add(new ApplicationActivity.Interview(
                    // Records from before 0.27 have no ID. This one matches their earlier calendar exports.
                    id != null ? UUID.fromString(id) : UUID.nameUUIDFromBytes(
                            (jobId + "\n" + time + "\n" + round).getBytes(StandardCharsets.UTF_8)),
                    LocalDateTime.parse(time),
                    Integer.parseInt(properties.getProperty(key + "minutes",
                            Integer.toString(ApplicationActivity.Interview.DEFAULT_MINUTES))),
                    round,
                    link.isEmpty() ? null : JobApplication.postingLink(link),
                    required(properties, key + "notes")));
        }
        return new ApplicationActivity(properties.getProperty("company", ""), properties.getProperty("contact", ""),
                new JobTerms(properties.getProperty("location", ""),
                        properties.getProperty("workplace") == null ? null
                                : JobTerms.Workplace.valueOf(properties.getProperty("workplace")),
                        properties.getProperty("salary", "")),
                Boolean.parseBoolean(properties.getProperty("archived", "false")), changes, interviews);
    }

    private static int entryCount(Properties properties, String key, int fieldsPerEntry) {
        int count = Integer.parseInt(properties.getProperty(key, "0"));
        if (count < 0 || count > properties.size() / fieldsPerEntry) {
            throw new IllegalArgumentException("Invalid count for " + key);
        }
        return count;
    }

    private static void writeActivity(Properties properties, ApplicationActivity activity) {
        properties.setProperty("company", activity.company());
        properties.setProperty("contact", activity.contact());
        properties.setProperty("location", activity.terms().location());
        if (activity.terms().workplace() != null) {
            properties.setProperty("workplace", activity.terms().workplace().name());
        }
        properties.setProperty("salary", activity.terms().salary());
        properties.setProperty("archived", Boolean.toString(activity.archived()));
        properties.setProperty("statusChanges", Integer.toString(activity.statusChanges().size()));
        for (int index = 0; index < activity.statusChanges().size(); index++) {
            String key = "statusChange." + index + ".";
            var change = activity.statusChanges().get(index);
            properties.setProperty(key + "time", change.time().toString());
            properties.setProperty(key + "from", change.from().name());
            properties.setProperty(key + "to", change.to().name());
        }
        properties.setProperty("interviews", Integer.toString(activity.interviews().size()));
        for (int index = 0; index < activity.interviews().size(); index++) {
            String key = "interview." + index + ".";
            var interview = activity.interviews().get(index);
            properties.setProperty(key + "id", interview.id().toString());
            properties.setProperty(key + "time", interview.scheduledAt().toString());
            properties.setProperty(key + "minutes", Integer.toString(interview.minutes()));
            properties.setProperty(key + "round", interview.round());
            properties.setProperty(key + "link", interview.meetingLink() == null ? "" : interview.meetingLink().toString());
            properties.setProperty(key + "notes", interview.notes());
        }
    }

    record RecordedCheck(Instant checkedAt, PostingCheck result) {}

    /** The history file was read but its contents are invalid. */
    @SuppressWarnings("serial")
    static final class DamagedHistory extends IOException {
        DamagedHistory(Throwable cause) {
            super("Invalid posting check history.", cause);
        }
    }

    List<RecordedCheck> checkHistory(JobApplication job) throws IOException {
        Path file = root.resolve(job.id.toString()).resolve(CHECK_HISTORY);
        if (!Files.exists(file)) {
            return List.of();
        }
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(file)) {
            properties.load(input);
            int count = Integer.parseInt(properties.getProperty("count"));
            if (count < 0 || count > properties.size() / 3) {
                throw new IllegalArgumentException("Invalid check count");
            }
            List<RecordedCheck> checks = new ArrayList<>();
            for (int index = 0; index < count; index++) {
                checks.add(new RecordedCheck(Instant.parse(properties.getProperty(index + ".time")),
                        new PostingCheck(required(properties, index + ".summary"),
                                required(properties, index + ".explanation"))));
            }
            return checks;
        } catch (RuntimeException exception) {
            throw new DamagedHistory(exception);
        }
    }

    private static String required(Properties properties, String key) {
        return java.util.Objects.requireNonNull(properties.getProperty(key), key);
    }

    synchronized void recordCheck(JobApplication job, PostingCheck result) throws IOException {
        Path file = root.resolve(job.id.toString()).resolve(CHECK_HISTORY);
        List<RecordedCheck> checks = new ArrayList<>();
        try {
            checks.addAll(checkHistory(job));
        } catch (DamagedHistory exception) {
            // Keep the unreadable file, but let new checks start a fresh history.
            Files.move(file, Files.createTempFile(file.getParent(), "posting-checks-damaged-", ".properties"),
                    StandardCopyOption.REPLACE_EXISTING);
        }
        checks.add(new RecordedCheck(Instant.now(), result));
        Properties properties = new Properties();
        properties.setProperty("count", Integer.toString(checks.size()));
        for (int index = 0; index < checks.size(); index++) {
            RecordedCheck check = checks.get(index);
            properties.setProperty(index + ".time", check.checkedAt().toString());
            properties.setProperty(index + ".summary", check.result().summary());
            properties.setProperty(index + ".explanation", check.result().explanation());
        }
        writeProperties(file, properties);
    }

    private static void writeProperties(Path file, Properties properties) throws IOException {
        // Write the complete record before replacing the current one.
        Path temporary = Files.createTempFile(file.getParent(), "application-", ".tmp");
        try {
            try (OutputStream output = Files.newOutputStream(temporary)) {
                properties.store(output, null);
            }
            Files.move(temporary, file,
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    List<Path> attachments(JobApplication job) throws IOException {
        Path directory = attachmentDirectory(job);
        List<Path> files = new ArrayList<>();
        if (Files.isDirectory(directory)) {
            try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
                for (Path entry : entries) {
                    if (Files.isRegularFile(entry)) {
                        files.add(entry);
                    }
                }
            }
        }
        files.sort(Comparator.comparing(file -> file.getFileName().toString()));
        return files;
    }

    synchronized void addAttachment(JobApplication job, Path source) throws IOException {
        if (!Files.isRegularFile(source)) {
            throw new IOException("Choose an existing file.");
        }
        Path directory = attachmentDirectory(job);
        if (Files.exists(directory.resolve(source.getFileName()))) {
            throw new IOException("A file named " + source.getFileName()
                    + " is already attached. Rename the new file or remove the attached one first.");
        }
        Files.createDirectories(directory);
        Path temporary = Files.createTempFile(directory.getParent(), "attachment-", ".tmp");
        try {
            Files.copy(source, temporary, StandardCopyOption.REPLACE_EXISTING);
            Files.move(temporary, directory.resolve(source.getFileName()));
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    synchronized void removeAttachment(JobApplication job, Path fileName) throws IOException {
        Files.delete(attachmentDirectory(job).resolve(fileName.getFileName()));
    }

    Path root() {
        return root;
    }

    private Path attachmentDirectory(JobApplication job) {
        return root.resolve(job.id.toString()).resolve("attachments");
    }
}
