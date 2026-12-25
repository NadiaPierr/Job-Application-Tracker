import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Keeps recent backups beside the data directory, at most one per day. */
final class AutomaticBackup {
    static final int KEEP = 5;
    private static final String PREFIX = "automatic-";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("uuuuMMdd");
    private static final DateTimeFormatter NAME = DateTimeFormatter.ofPattern("uuuuMMdd-HHmmss");

    private AutomaticBackup() {}

    static Path directory(ApplicationStore store) {
        Path root = store.root().toAbsolutePath().normalize();
        // A drive root has no name or sibling, so exporting there reports an unusable location.
        return root.getFileName() == null ? root : root.resolveSibling(root.getFileName() + "-backups");
    }

    /** Returns whether a backup was needed and created. */
    static boolean run(ApplicationStore store, LocalDateTime now) throws IOException {
        synchronized (store) {
            var listing = store.scan();
            if (listing.applications().isEmpty()) {
                return false;
            }
            Path directory = directory(store);
            Files.createDirectories(directory);
            List<Path> existing = backups(directory);
            if (!existing.isEmpty()) {
                Path latest = existing.getLast();
                if (latest.getFileName().toString().startsWith(PREFIX + DAY.format(now))
                        || !changedSince(store.root(), Files.getLastModifiedTime(latest))) {
                    return false;
                }
            }
            removeUnfinished(directory);
            // Allow for coarse file times so a change made during the backup is not missed next time.
            FileTime started = FileTime.from(Instant.now().minusSeconds(1));
            Path backup = directory.resolve(PREFIX + NAME.format(now) + ".zip");
            var omitted = new TrackerTransfer(store).backup(backup);
            Files.setLastModifiedTime(backup, started);
            // An older backup may hold the only good copy of a damaged record, so keep them all until it is resolved.
            if (omitted.records() == 0 && omitted.histories() == 0) {
                List<Path> all = backups(directory);
                for (Path old : all.subList(0, Math.max(0, all.size() - KEEP))) {
                    Files.delete(old);
                }
            }
            return true;
        }
    }

    static List<Path> backups(Path directory) throws IOException {
        try (var files = Files.list(directory)) {
            return files.filter(file -> file.getFileName().toString().matches(PREFIX + "\\d{8}-\\d{6}\\.zip"))
                    .sorted().toList();
        }
    }

    private static boolean changedSince(Path root, FileTime time) throws IOException {
        // Folder times are included so that deleted applications and attachments count as changes.
        try (var paths = Files.walk(root)) {
            for (Path path : (Iterable<Path>) paths::iterator) {
                if (Files.getLastModifiedTime(path).compareTo(time) > 0) {
                    return true;
                }
            }
            return false;
        } catch (UncheckedIOException exception) {
            throw exception.getCause();
        }
    }

    // Closing the app during a backup can leave its temporary file behind.
    private static void removeUnfinished(Path directory) throws IOException {
        FileTime yesterday = FileTime.from(Instant.now().minus(Duration.ofDays(1)));
        try (var files = Files.newDirectoryStream(directory, ".tracker-export-*.tmp")) {
            for (Path file : files) {
                if (Files.getLastModifiedTime(file).compareTo(yesterday) < 0) {
                    Files.delete(file);
                }
            }
        }
    }
}
