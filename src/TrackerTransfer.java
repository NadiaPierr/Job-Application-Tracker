import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

final class TrackerTransfer {
    private static final String MANIFEST = "job-application-tracker-backup-v1";
    private final ApplicationStore store;

    TrackerTransfer(ApplicationStore store) {
        this.store = store;
    }

    /** Counts damaged data left out of an exported file. */
    record Omitted(int records, int histories) {
        String message() {
            return (records == 0 ? "" : "\nDamaged records left out: " + records + ".")
                    + (histories == 0 ? "" : "\nDamaged posting check histories left out: " + histories + ".");
        }
    }

    Omitted backup(Path destination) throws IOException {
        List<Path> damaged = new ArrayList<>();
        List<JobApplication> damagedHistories = new ArrayList<>();
        writeExport(destination, temporary -> {
            synchronized (store) {
                var listing = store.scan();
                damaged.addAll(listing.damaged());
                try (var zip = new ZipOutputStream(Files.newOutputStream(temporary))) {
                    zip.putNextEntry(new ZipEntry(MANIFEST));
                    zip.closeEntry();
                    for (JobApplication job : listing.applications()) {
                        Path directory = store.root().resolve(job.id.toString());
                        zipFile(zip, directory.resolve(ApplicationStore.METADATA), job.id + "/" + ApplicationStore.METADATA);
                        Path history = directory.resolve(ApplicationStore.CHECK_HISTORY);
                        if (!historyReadable(store, job)) {
                            damagedHistories.add(job);
                        } else if (Files.isRegularFile(history)) {
                            zipFile(zip, history, job.id + "/" + ApplicationStore.CHECK_HISTORY);
                        }
                        for (Path attachment : store.attachments(job)) {
                            zipFile(zip, attachment, job.id + "/attachments/" + attachment.getFileName());
                        }
                    }
                }
            }
        });
        return new Omitted(damaged.size(), damagedHistories.size());
    }

    private static boolean historyReadable(ApplicationStore store, JobApplication job) throws IOException {
        try {
            store.checkHistory(job);
            return true;
        } catch (ApplicationStore.DamagedHistory exception) {
            return false;
        }
    }

    private static void zipFile(ZipOutputStream zip, Path file, String name) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        Files.copy(file, zip);
        zip.closeEntry();
    }

    record RestoreResult(int imported, int skipped, int damagedHistories) {}

    RestoreResult restore(Path archive) throws IOException {
        Files.createDirectories(store.root());
        Path staging = Files.createTempDirectory(store.root(), ".restore-");
        try {
            unpack(archive, staging);
            ApplicationStore stagedStore = new ApplicationStore(staging);
            List<JobApplication> records = stagedStore.list();
            try (var directories = Files.list(staging)) {
                if (directories.count() != records.size()) {
                    throw new IOException("The backup contains an incomplete application.");
                }
            }
            // Older backups can contain a damaged history, which should not block the applications.
            Set<UUID> damagedHistories = new HashSet<>();
            for (JobApplication job : records) {
                if (!historyReadable(stagedStore, job)) {
                    Files.delete(staging.resolve(job.id.toString()).resolve(ApplicationStore.CHECK_HISTORY));
                    damagedHistories.add(job.id);
                }
            }
            int imported = 0;
            int importedWithoutHistory = 0;
            synchronized (store) {
                for (JobApplication job : records) {
                    String id = job.id.toString();
                    Path destination = store.root().resolve(id);
                    if (Files.notExists(destination)) {
                        Files.move(staging.resolve(id), destination);
                        imported++;
                        if (damagedHistories.contains(job.id)) {
                            importedWithoutHistory++;
                        }
                    }
                }
            }
            return new RestoreResult(imported, records.size() - imported, importedWithoutHistory);
        } finally {
            List<Path> paths;
            try (var remaining = Files.walk(staging)) {
                paths = remaining.sorted(Comparator.reverseOrder()).toList();
            }
            for (Path path : paths) {
                Files.delete(path);
            }
        }
    }

    private static void unpack(Path archive, Path staging) throws IOException {
        try (var zip = new ZipInputStream(Files.newInputStream(archive))) {
            ZipEntry entry = zip.getNextEntry();
            if (entry == null || !MANIFEST.equals(entry.getName()) || zip.read() != -1) {
                throw new IOException("Choose a Job Application Tracker backup ZIP.");
            }
            while ((entry = zip.getNextEntry()) != null) {
                String[] parts = entry.getName().split("/", -1);
                boolean metadata = parts.length == 2 && (parts[1].equals(ApplicationStore.METADATA)
                        || parts[1].equals(ApplicationStore.CHECK_HISTORY));
                boolean attachment = parts.length == 3 && parts[1].equals("attachments")
                        && validAttachmentName(parts[2]);
                if (!validId(parts[0]) || (!metadata && !attachment)) {
                    throw new IOException("The backup contains an invalid entry.");
                }
                Path target = staging.resolve(entry.getName()).normalize();
                if (!target.startsWith(staging) || target.equals(staging)) {
                    throw new IOException("The backup contains an invalid path.");
                }
                Files.createDirectories(target.getParent());
                Files.copy(zip, target);
                zip.closeEntry();
            }
        }
    }

    private static boolean validId(String value) {
        try {
            return UUID.fromString(value).toString().equals(value);
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private static boolean validAttachmentName(String name) {
        return !name.isBlank() && !name.endsWith(".") && !name.endsWith(" ")
                && !name.matches("(?i)(?:CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³])(?:\\..*)?")
                && name.chars().noneMatch(character -> character < 32 || "\\:\"<>|?*".indexOf(character) >= 0);
    }

    Omitted exportCsv(Path destination) throws IOException {
        List<Path> damaged = new ArrayList<>();
        List<JobApplication> damagedHistories = new ArrayList<>();
        writeExport(destination, temporary -> {
            try (var output = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                output.write("\uFEFF");
                output.write("Title,Link,Source,Posted on,Status,Category,Follow-up date,Notes,Last checked,"
                        + "Last check result,Applied on,Company,Recruiter or contact,Archived,Location,Workplace,Salary\r\n");
                synchronized (store) {
                    var listing = store.scan();
                    damaged.addAll(listing.damaged());
                    for (JobApplication job : listing.applications()) {
                        boolean readable = historyReadable(store, job);
                        if (!readable) {
                            damagedHistories.add(job);
                        }
                        var checks = readable ? store.checkHistory(job) : List.<ApplicationStore.RecordedCheck>of();
                        var last = checks.isEmpty() ? null : checks.getLast();
                        output.write(List.of(job.title, job.link.toString(), job.source, job.formattedPostingDate(),
                                        job.status.toString(), job.category,
                                        job.followUpOn == null ? "" : JobApplication.formatPostingDate(job.followUpOn),
                                        job.notes, last == null ? "" : last.checkedAt().toString(),
                                        !readable ? "History unavailable" : last == null ? "" : last.result().summary(), job.formattedAppliedDate(),
                                        job.activity.company(), job.activity.contact(),
                                        job.activity.archived() ? "Yes" : "No",
                                        job.activity.terms().location(), job.activity.terms().workplaceLabel(),
                                        job.activity.terms().salary()).stream()
                                .map(TrackerTransfer::csvField).collect(Collectors.joining(",")));
                        output.write("\r\n");
                    }
                }
            }
        });
        return new Omitted(damaged.size(), damagedHistories.size());
    }

    record CalendarExport(int interviews, int followUps, Omitted omitted) {
        String message() {
            return interviews + (interviews == 1 ? " interview" : " interviews") + " and "
                    + followUps + (followUps == 1 ? " follow-up." : " follow-ups.") + omitted.message();
        }
    }

    /** Exports upcoming interviews and follow-ups from active applications. */
    CalendarExport exportCalendar(Path destination, ZonedDateTime now) throws IOException {
        var listing = store.scan();
        var entries = Agenda.upcoming(listing.applications(), now.toLocalDateTime());
        writeExport(destination, temporary ->
                Files.writeString(temporary, CalendarFile.format(entries, now.getZone(), now.toInstant())));
        int interviews = (int) entries.stream().filter(entry -> entry.interview() != null).count();
        return new CalendarExport(interviews, entries.size() - interviews, new Omitted(listing.damaged().size(), 0));
    }

    private static String csvField(String value) {
        String text = value.stripLeading();
        if ((!text.isEmpty() && "=+-@".indexOf(text.charAt(0)) >= 0)
                || value.startsWith("\t") || value.startsWith("\r") || value.startsWith("\n")) {
            value = "'" + value;
        }
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    @FunctionalInterface
    private interface FileWriter {
        void write(Path path) throws IOException;
    }

    private void writeExport(Path destination, FileWriter writer) throws IOException {
        Path target = destination.toAbsolutePath().normalize();
        Files.createDirectories(store.root());
        Path parent = target.getParent().toRealPath();
        if (parent.startsWith(store.root().toRealPath())) {
            throw new IOException("Choose a location outside the tracker data directory.");
        }
        Path temporary = Files.createTempFile(parent, ".tracker-export-", ".tmp");
        try {
            writer.write(temporary);
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
