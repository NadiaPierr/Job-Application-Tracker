import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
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

    void backup(Path destination) throws IOException {
        writeExport(destination, temporary -> {
            synchronized (store) {
                try (var zip = new ZipOutputStream(Files.newOutputStream(temporary))) {
                    zip.putNextEntry(new ZipEntry(MANIFEST));
                    zip.closeEntry();
                    for (JobApplication job : store.list()) {
                        Path directory = store.root().resolve(job.id.toString());
                        zipFile(zip, directory.resolve(ApplicationStore.METADATA), job.id + "/" + ApplicationStore.METADATA);
                        Path history = directory.resolve(ApplicationStore.CHECK_HISTORY);
                        if (Files.isRegularFile(history)) {
                            zipFile(zip, history, job.id + "/" + ApplicationStore.CHECK_HISTORY);
                        }
                        for (Path attachment : store.attachments(job)) {
                            zipFile(zip, attachment, job.id + "/attachments/" + attachment.getFileName());
                        }
                    }
                }
            }
        });
    }

    private static void zipFile(ZipOutputStream zip, Path file, String name) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        Files.copy(file, zip);
        zip.closeEntry();
    }

    record RestoreResult(int imported, int skipped) {}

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
            for (JobApplication job : records) {
                stagedStore.checkHistory(job);
            }
            int imported = 0;
            synchronized (store) {
                for (JobApplication job : records) {
                    String id = job.id.toString();
                    Path destination = store.root().resolve(id);
                    if (Files.notExists(destination)) {
                        Files.move(staging.resolve(id), destination);
                        imported++;
                    }
                }
            }
            return new RestoreResult(imported, records.size() - imported);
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

    void exportCsv(Path destination) throws IOException {
        writeExport(destination, temporary -> {
            try (var output = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                output.write("\uFEFF");
                output.write("Title,Link,Source,Posted on,Status,Category,Follow-up date,Notes,Last checked,"
                        + "Last check result,Applied on,Company,Recruiter or contact,Archived\r\n");
                synchronized (store) {
                    for (JobApplication job : store.list()) {
                        var checks = store.checkHistory(job);
                        var last = checks.isEmpty() ? null : checks.getLast();
                        output.write(List.of(job.title, job.link.toString(), job.source, job.formattedPostingDate(),
                                        job.status.toString(), job.category,
                                        job.followUpOn == null ? "" : JobApplication.formatPostingDate(job.followUpOn),
                                        job.notes, last == null ? "" : last.checkedAt().toString(),
                                        last == null ? "" : last.result().summary(), job.formattedAppliedDate(),
                                        job.activity.company(), job.activity.contact(),
                                        job.activity.archived() ? "Yes" : "No").stream()
                                .map(TrackerTransfer::csvField).collect(Collectors.joining(",")));
                        output.write("\r\n");
                    }
                }
            }
        });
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
