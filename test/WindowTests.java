import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;

/**
 * Operates the real windows with temporary data. Each test runs in its own process, several at a time,
 * and saves pictures and a log in the results folder, which is dist/window-tests unless another is given.
 */
final class WindowTests {
    private static final String SINGLE = "--single";
    private static final Map<String, Supplier<WindowTest>> TESTS = new LinkedHashMap<>();

    static {
        // The slowest come first so that they do not finish alone.
        TESTS.put("dialogs", DialogWindowTest::new);
        TESTS.put("posting-checks", PostingCheckWindowTest::new);
        TESTS.put("application-form", FormWindowTest::new);
        TESTS.put("main-window", MainWindowTest::new);
        TESTS.put("next-steps", NextStepWindowTest::new);
        TESTS.put("placement", PlacementWindowTest::new);
        TESTS.put("reminders", ReminderWindowTest::new);
        TESTS.put("attachments", AttachmentWindowTest::new);
        TESTS.put("calendar", CalendarWindowTest::new);
    }

    private record Result(boolean passed, String text) {}

    public static void main(String[] args) throws Exception {
        if (args.length == 3 && args[0].equals(SINGLE)) {
            TESTS.get(args[1]).get().execute(Path.of(args[2]));
            return;
        }
        Path results = (args.length > 0 ? Path.of(args[0]) : Path.of("dist", "window-tests")).toAbsolutePath();
        int failures = 0;
        try (var pool = Executors.newFixedThreadPool(Math.clamp(Runtime.getRuntime().availableProcessors() / 2, 1, 6))) {
            List<Future<Result>> running = new ArrayList<>();
            for (String name : TESTS.keySet()) {
                running.add(pool.submit(() -> run(name, results.resolve(name))));
            }
            for (var test : running) {
                Result result = test.get();
                System.out.println(result.text());
                failures += result.passed() ? 0 : 1;
            }
        }
        System.out.println(failures == 0 ? "All window tests passed. Pictures are in " + results
                : failures + " window tests failed. Logs and pictures are in " + results);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static Result run(String name, Path folder) throws IOException, InterruptedException {
        Files.createDirectories(folder);
        try (var old = Files.newDirectoryStream(folder, "*.png")) {
            for (Path picture : old) {
                Files.delete(picture);
            }
        }
        Path log = folder.resolve("test.log");
        Path temporary = Files.createTempDirectory("tracker-window-test-");
        try {
            new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "-Djava.util.prefs.PreferencesFactory=" + MemoryPreferences.class.getName(),
                    "-Djava.io.tmpdir=" + temporary, "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8",
                    "-cp", System.getProperty("java.class.path"),
                    WindowTests.class.getName(), SINGLE, name, folder.toString())
                    .redirectErrorStream(true).redirectOutput(log.toFile()).start().waitFor();
        } finally {
            delete(temporary);
        }
        List<String> lines = Files.readAllLines(log);
        // A test that stops early has no summary, whatever its exit code says.
        String summary = lines.isEmpty() ? "" : lines.getLast();
        if (summary.startsWith(WindowTest.PASSED)) {
            return new Result(true, "PASS " + name + summary.substring(WindowTest.PASSED.length()));
        }
        lines.removeIf(line -> line.startsWith("ok "));
        return new Result(false, "FAIL " + name + "\n  " + String.join("\n  ", lines)
                + (summary.startsWith(WindowTest.FAILED) ? "" : "\n  The test stopped before it finished."));
    }

    private static void delete(Path directory) throws IOException {
        List<Path> paths;
        try (var files = Files.walk(directory)) {
            paths = files.sorted(Comparator.reverseOrder()).toList();
        }
        for (Path path : paths) {
            Files.deleteIfExists(path);
        }
    }
}
