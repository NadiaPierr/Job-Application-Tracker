import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/** Runs without a test library so the project keeps no external dependencies. */
final class TrackerTests {
    private interface Test {
        void run(Path directory) throws Exception;
    }

    private static int failures;

    public static void main(String[] args) throws IOException {
        test("damaged record does not hide others", TrackerTests::damagedRecord);
        test("backup and restore keep readable records", TrackerTests::backupWithDamage);
        test("restore rejects a damaged backup", TrackerTests::damagedBackup);
        test("damaged history does not block transfers", TrackerTests::damagedHistory);
        test("new check replaces damaged history", TrackerTests::checkAfterDamage);
        test("applied date follows status", TrackerTests::appliedDate);
        test("equivalent links match", TrackerTests::matchingLinks);
        test("different postings do not match", TrackerTests::differentLinks);
        test("posting date is optional", TrackerTests::optionalPostingDate);
        test("notes are searchable", TrackerTests::searchNotes);
        test("deletion keeps other records", TrackerTests::deletion);
        test("attachment names stay unique", TrackerTests::duplicateAttachment);
        test("due summary", TrackerTests::dueSummary);
        test("agenda groups entries by date", TrackerTests::agenda);
        test("next step is the earliest event", TrackerTests::nextStep);
        test("saving the previous record undoes a status change", TrackerTests::undoStatus);
        test("company and entities are read from postings", TrackerTests::postingCompany);
        test("all saved fields are reloaded", TrackerTests::roundTrip);
        test("restore keeps existing records and rejects unsafe paths", TrackerTests::restoreSafety);
        test("CSV fields are escaped", TrackerTests::csvEscaping);
        test("source performance counts stages", TrackerTests::sourcePerformance);
        test("unusual posting pages are handled", TrackerTests::unusualPages);
        test("posting checks report changes", TrackerTests::postingChecks);
        test("automatic backups run when needed", TrackerTests::automaticBackup);
        test("automatic backups are limited", TrackerTests::backupRotation);
        test("posting pages are fetched", TrackerTests::fetching);
        if (failures > 0) {
            System.err.println(failures + " test(s) failed.");
            System.exit(1);
        }
        System.out.println("All tests passed.");
    }

    private static void damagedRecord(Path directory) throws Exception {
        var store = new ApplicationStore(directory.resolve("data"));
        var healthy = job("https://example.com/1");
        store.save(healthy);
        Path damaged = saveDamaged(store);
        String before = Files.readString(damaged);

        var listing = store.scan();
        equal(1, listing.applications().size());
        equal(healthy.id, listing.applications().getFirst().id);
        equal(List.of(damaged), listing.damaged());
        equal(true, listing.warning().contains(damaged.toString()));
        equal(before, Files.readString(damaged));
    }

    private static void backupWithDamage(Path directory) throws Exception {
        var store = new ApplicationStore(directory.resolve("data"));
        var healthy = job("https://example.com/1");
        store.save(healthy);
        Path damaged = saveDamaged(store);
        Path zip = directory.resolve("backup.zip");
        equal(new TrackerTransfer.Omitted(1, 0), new TrackerTransfer(store).backup(zip));
        equal(true, Files.exists(damaged));
        equal(new TrackerTransfer.Omitted(1, 0),
                new TrackerTransfer(store).exportCsv(directory.resolve("export.csv")));

        var restored = new ApplicationStore(directory.resolve("restored"));
        equal(new TrackerTransfer.RestoreResult(1, 0, 0), new TrackerTransfer(restored).restore(zip));
        equal(healthy.id, restored.list().getFirst().id);
    }

    private static void damagedBackup(Path directory) throws Exception {
        Path zip = directory.resolve("damaged.zip");
        String id = job("https://example.com/1").id.toString();
        try (var output = new java.util.zip.ZipOutputStream(Files.newOutputStream(zip))) {
            output.putNextEntry(new java.util.zip.ZipEntry("job-application-tracker-backup-v1"));
            output.putNextEntry(new java.util.zip.ZipEntry(id + "/" + ApplicationStore.METADATA));
            output.write("formatVersion=1\n".getBytes(StandardCharsets.UTF_8));
        }
        var store = new ApplicationStore(directory.resolve("data"));
        fails(IOException.class, () -> new TrackerTransfer(store).restore(zip));
        equal(0, store.list().size());
    }

    private static void damagedHistory(Path directory) throws Exception {
        var store = new ApplicationStore(directory.resolve("data"));
        var healthy = job("https://example.com/1");
        var affected = job("https://example.com/2");
        store.save(healthy);
        store.save(affected);
        store.recordCheck(healthy, new PostingCheck("Kept", "Details"));
        Path history = store.root().resolve(affected.id.toString()).resolve(ApplicationStore.CHECK_HISTORY);
        Files.writeString(history, "count=broken\n");
        var transfer = new TrackerTransfer(store);

        Path csv = directory.resolve("export.csv");
        equal(new TrackerTransfer.Omitted(0, 1), transfer.exportCsv(csv));
        equal(true, Files.readString(csv).contains("\"History unavailable\""));
        Path zip = directory.resolve("backup.zip");
        equal(new TrackerTransfer.Omitted(0, 1), transfer.backup(zip));
        equal("count=broken\n", Files.readString(history));
        var restored = new ApplicationStore(directory.resolve("restored"));
        equal(new TrackerTransfer.RestoreResult(2, 0, 0), new TrackerTransfer(restored).restore(zip));
        equal("Kept", restored.checkHistory(healthy).getFirst().result().summary());
        equal(List.of(), restored.checkHistory(affected));

        // Backups made before 0.15.3 can include the damaged file.
        Path older = directory.resolve("older.zip");
        try (var output = new java.util.zip.ZipOutputStream(Files.newOutputStream(older))) {
            output.putNextEntry(new java.util.zip.ZipEntry("job-application-tracker-backup-v1"));
            for (String name : List.of(ApplicationStore.METADATA, ApplicationStore.CHECK_HISTORY)) {
                output.putNextEntry(new java.util.zip.ZipEntry(affected.id + "/" + name));
                Files.copy(history.resolveSibling(name), output);
            }
        }
        var fromOlder = new ApplicationStore(directory.resolve("from-older"));
        equal(new TrackerTransfer.RestoreResult(1, 0, 1), new TrackerTransfer(fromOlder).restore(older));
        equal(affected.id, fromOlder.list().getFirst().id);
        equal(List.of(), fromOlder.checkHistory(affected));
    }

    private static void checkAfterDamage(Path directory) throws Exception {
        var store = new ApplicationStore(directory.resolve("data"));
        var job = job("https://example.com/1");
        store.save(job);
        Path folder = store.root().resolve(job.id.toString());
        Files.writeString(folder.resolve(ApplicationStore.CHECK_HISTORY), "count=broken\n");
        store.recordCheck(job, new PostingCheck("New", "Details"));
        equal(1, store.checkHistory(job).size());
        try (var files = Files.newDirectoryStream(folder, "posting-checks-damaged-*")) {
            equal("count=broken\n", Files.readString(files.iterator().next()));
        }
    }

    private static void appliedDate(Path directory) {
        var saved = job("https://example.com/1");
        equal(LocalDate.now(), saved.withStatus(ApplicationStatus.APPLIED).appliedOn);
        equal(null, saved.withStatus(ApplicationStatus.WITHDRAWN).appliedOn);
        equal(null, saved.withStatus(ApplicationStatus.INTERVIEWING)
                .withStatus(ApplicationStatus.APPLIED).appliedOn);
        LocalDate earlier = LocalDate.now().minusDays(3);
        equal(earlier, saved.withAppliedOn(JobApplication.formatPostingDate(earlier))
                .withStatus(ApplicationStatus.APPLIED).appliedOn);
    }

    private static void matchingLinks(Path directory) {
        var saved = job("https://example.com/jobs/1?id=7");
        for (String link : List.of("http://example.com/jobs/1?id=7", "https://example.com/jobs/1/?id=7",
                "https://EXAMPLE.com:443/jobs/1?id=7#apply",
                "https://example.com/jobs/1?utm_source=mail&id=7&gclid=abc")) {
            equal(true, saved.matchesLink(URI.create(link)));
        }
        equal(true, job("https://example.com").matchesLink(URI.create("https://example.com/?utm_medium=x")));
    }

    private static void differentLinks(Path directory) {
        var saved = job("https://example.com/jobs/1?id=7");
        for (String link : List.of("https://example.com/jobs/1?id=8", "https://example.com/jobs/1",
                "https://example.com/jobs/2?id=7", "https://example.com:8443/jobs/1?id=7",
                "https://other.example.com/jobs/1?id=7")) {
            equal(false, saved.matchesLink(URI.create(link)));
        }
    }

    private static void optionalPostingDate(Path directory) throws Exception {
        var store = new ApplicationStore(directory.resolve("data"));
        var undated = JobApplication.create(URI.create("https://example.com/1"), "Undated", "", null, "");
        var dated = job("https://example.com/2");
        store.save(undated);
        store.save(dated);
        equal(List.of(dated.id, undated.id), store.list().stream().map(job -> job.id).toList());
        equal(null, store.list().getLast().postedOn);
        equal(2L, store.list().stream().sorted(JobApplication.BY_SOURCE).count());
        equal("Posting date not recorded", undated.postingSummary(LocalDate.now()));
        equal("", undated.postedLabel(LocalDate.now()));
        var recent = job("https://example.com/recent");
        equal(recent.formattedPostingDate() + ", today", recent.postedLabel(LocalDate.now()));
        equal(recent.formattedPostingDate() + ", 1 day ago", recent.postedLabel(LocalDate.now().plusDays(1)));
        equal(recent.formattedPostingDate() + ", 23 days ago", recent.postedLabel(LocalDate.now().plusDays(23)));
        equal(new TrackerTransfer.Omitted(0, 0),
                new TrackerTransfer(store).exportCsv(directory.resolve("export.csv")));
    }

    private static void searchNotes(Path directory) {
        var job = job("https://example.com/1").withFollowUp(null, "Ask about Kubernetes");
        equal(true, job.matchesSearch("kubernetes"));
        equal(false, job.matchesSearch("terraform"));
        equal(true, withInterview(job, LocalDateTime.now()).matchesSearch("prepare examples"));
    }

    private static void deletion(Path directory) throws Exception {
        var store = new ApplicationStore(directory.resolve("data"));
        var kept = job("https://example.com/1");
        var removed = job("https://example.com/2");
        store.save(kept);
        store.save(removed);
        fails(IOException.class, () -> {
            store.delete(removed, folder -> false);
            return null;
        });
        equal(2, store.list().size());
        // Move the folder within the test directory so tests do not fill the Recycle Bin.
        store.delete(removed, folder -> folder.renameTo(directory.resolve("trash").toFile()));
        equal(List.of(kept.id), store.list().stream().map(job -> job.id).toList());
        equal(true, Files.exists(directory.resolve("trash").resolve(ApplicationStore.METADATA)));
    }

    private static void duplicateAttachment(Path directory) throws Exception {
        var store = new ApplicationStore(directory.resolve("data"));
        var job = job("https://example.com/1");
        store.save(job);
        Path file = Files.writeString(directory.resolve("cv.txt"), "first");
        store.addAttachment(job, file);
        Files.writeString(file, "second");
        var error = fails(IOException.class, () -> {
            store.addAttachment(job, file);
            return null;
        });
        equal(true, error.getMessage().startsWith("A file named cv.txt is already attached."));
        equal("first", Files.readString(store.attachments(job).getFirst()));
    }

    private static void dueSummary(Path directory) {
        var now = LocalDateTime.of(2026, 3, 10, 12, 0);
        var job = job("https://example.com/1");
        var overdue = job.withFollowUp(LocalDate.of(2026, 3, 9), "");
        var today = job.withFollowUp(LocalDate.of(2026, 3, 10), "");
        var later = job.withFollowUp(LocalDate.of(2026, 3, 11), "");
        equal("", DueSummary.describe(List.of(job, later), now));
        equal(2L, DueSummary.count(List.of(overdue, today, later), now));
        equal("2 follow-ups due", DueSummary.describe(List.of(overdue, today, later), now));
        equal("1 follow-up due and 1 interview in the next 7 days", DueSummary.describe(
                List.of(today, withInterview(job, now.plusDays(6)), withInterview(job, now.plusDays(8)),
                        withInterview(job, now.minusHours(1))), now));
        equal("", DueSummary.describe(List.of(overdue.withActivity(overdue.activity.withArchived(true))), now));
    }

    private static void agenda(Path directory) {
        var now = LocalDateTime.of(2026, 3, 10, 12, 0);
        var job = job("https://example.com/1");
        var archived = job.withFollowUp(LocalDate.of(2026, 3, 9), "");
        var entries = Agenda.entries(List.of(
                withInterview(job, now.plusDays(8)), withInterview(job, now.minusHours(1)),
                withInterview(job, now.plusHours(1)).withFollowUp(LocalDate.of(2026, 3, 17), ""),
                job.withFollowUp(LocalDate.of(2026, 3, 9), ""),
                archived.withActivity(archived.activity.withArchived(true))), now);
        equal(List.of(Agenda.Group.OVERDUE, Agenda.Group.TODAY, Agenda.Group.NEXT_WEEK, Agenda.Group.LATER),
                entries.stream().map(entry -> entry.group(now.toLocalDate())).toList());
        equal(true, entries.get(0).interview() == null);
        equal(true, entries.get(1).interview() != null);
    }

    private static void nextStep(Path directory) {
        var now = LocalDateTime.of(2026, 3, 10, 12, 0);
        var job = job("https://example.com/1");
        equal(NextStep.Kind.NONE, NextStep.of(job, now).kind());
        equal("", NextStep.of(job, now).summary());
        equal(NextStep.Kind.NONE, NextStep.of(withInterview(job, now.minusHours(1)), now).kind());

        var interview = NextStep.of(withInterview(job, now.plusDays(1)), now);
        equal(NextStep.Kind.INTERVIEW, interview.kind());
        equal("Interview tomorrow", interview.summary());
        equal("11-03-2026 12:00, tomorrow", interview.detail());
        equal(false, interview.due());

        var overdue = NextStep.of(withInterview(job, now.plusDays(1))
                .withFollowUp(LocalDate.of(2026, 3, 8), ""), now);
        equal("Follow-up 2 days overdue", overdue.summary());
        equal(true, overdue.due());
        var today = NextStep.of(job.withFollowUp(LocalDate.of(2026, 3, 10), ""), now);
        equal("Follow-up today", today.summary());
        equal(true, today.due());
        var later = NextStep.of(job.withFollowUp(LocalDate.of(2026, 3, 14), ""), now);
        equal("Follow-up in 4 days", later.summary());
        equal(false, later.due());
        equal(true, later.soon());
        equal(true, overdue.soon());
        equal(false, NextStep.of(job, now).soon());
        equal(true, NextStep.of(job.withFollowUp(LocalDate.of(2026, 3, 17), ""), now).soon());
        equal(false, NextStep.of(job.withFollowUp(LocalDate.of(2026, 3, 18), ""), now).soon());
        // An interview comes before a follow-up on a later day.
        equal(NextStep.Kind.INTERVIEW, NextStep.of(withInterview(job, now.plusDays(1))
                .withFollowUp(LocalDate.of(2026, 3, 12), ""), now).kind());
        equal(NextStep.Kind.ARCHIVED, NextStep.of(job.withActivity(job.activity.withArchived(true)), now).kind());
    }

    private static void undoStatus(Path directory) throws Exception {
        var store = new ApplicationStore(directory.resolve("data"));
        var saved = job("https://example.com/1");
        store.save(saved.withStatus(ApplicationStatus.APPLIED));
        equal(LocalDate.now(), store.list().getFirst().appliedOn);
        store.save(saved);
        var restored = store.list().getFirst();
        equal(ApplicationStatus.SAVED, restored.status);
        equal(null, restored.appliedOn);
        equal(saved.activity.statusChanges(), restored.activity.statusChanges());
    }

    private static void postingCompany(Path directory) throws Exception {
        equal(new PostingDetails("R&D Engineer – Café", "Smith & Co", null, false), PostingDetails.parse(
                page("\"title\":\"R&amp;D Engineer &#8211; Caf&#xe9;\",\"hiringOrganization\":"
                        + "{\"@type\":\"Organization\",\"name\":\"Smith &amp; Co\"}")));
        equal("Acme", PostingDetails.parse(page("\"title\":\"A\",\"hiringOrganization\":\"Acme\"")).company());
        equal("A &unknown; &#0;", PostingDetails.parse(page("\"title\":\"A &unknown; &#0;\"")).title());
        equal("", PostingDetails.parse(page("\"title\":\"A\"")).company());
    }

    private static String page(String fields) {
        return "<html><head><script type=\"application/ld+json\">{\"@type\":\"JobPosting\"," + fields
                + "}</script></head><body>Open</body></html>";
    }

    private static JobApplication withInterview(JobApplication job, LocalDateTime time) {
        return job.withActivity(job.activity.withInterviews(List.of(
                new ApplicationActivity.Interview(time, "First round", null, "Prepare examples"))));
    }

    private static void roundTrip(Path directory) throws Exception {
        var store = new ApplicationStore(directory.resolve("data"));
        var job = JobApplication.create(URI.create("https://example.com/1?a=b"), "Café: engineer = \\ #1", "Board",
                LocalDate.of(2026, 1, 2), "Remote").withAppliedOn("03-01-2026")
                .withFollowUp(LocalDate.of(2026, 1, 9), "Line one\nLine two – ✓")
                .withStatus(ApplicationStatus.INTERVIEWING);
        job = job.withActivity(job.activity.withEmployer("Acme", "Sam").withArchived(true).withInterviews(List.of(
                new ApplicationActivity.Interview(LocalDateTime.of(2026, 1, 8, 14, 30), "First",
                        URI.create("https://example.com/call"), "Bring notes"),
                new ApplicationActivity.Interview(LocalDateTime.of(2026, 1, 9, 9, 0), "Second", null, ""))));
        store.save(job);
        var loaded = store.list().getFirst();
        equal(List.of(job.id, job.link, job.title, job.source, job.postedOn, job.status, job.category,
                        job.followUpOn, job.notes, job.appliedOn, job.activity),
                List.of(loaded.id, loaded.link, loaded.title, loaded.source, loaded.postedOn, loaded.status,
                        loaded.category, loaded.followUpOn, loaded.notes, loaded.appliedOn, loaded.activity));
    }

    private static void restoreSafety(Path directory) throws Exception {
        var store = new ApplicationStore(directory.resolve("data"));
        var job = job("https://example.com/1");
        store.save(job);
        store.addAttachment(job, Files.writeString(directory.resolve("cv.txt"), "resume"));
        Path zip = directory.resolve("backup.zip");
        var transfer = new TrackerTransfer(store);
        transfer.backup(zip);
        store.save(job.withFollowUp(null, "Newer note"));
        equal(new TrackerTransfer.RestoreResult(0, 1, 0), transfer.restore(zip));
        equal("Newer note", store.list().getFirst().notes);
        var restored = new ApplicationStore(directory.resolve("restored"));
        new TrackerTransfer(restored).restore(zip);
        equal("resume", Files.readString(restored.attachments(job).getFirst()));

        for (String name : List.of("../outside.txt", job.id + "/attachments/..", job.id + "/attachments/a\\b.txt",
                job.id + "/other.txt", job.id + "/attachments/CON.txt")) {
            Path unsafe = directory.resolve("unsafe.zip");
            try (var output = new java.util.zip.ZipOutputStream(Files.newOutputStream(unsafe))) {
                output.putNextEntry(new java.util.zip.ZipEntry("job-application-tracker-backup-v1"));
                output.putNextEntry(new java.util.zip.ZipEntry(name));
            }
            fails(IOException.class, () -> transfer.restore(unsafe));
        }
        equal(false, Files.exists(directory.resolve("outside.txt")));
        try (var entries = Files.list(store.root())) {
            equal(1L, entries.count());
        }
    }

    private static void csvEscaping(Path directory) throws Exception {
        var store = new ApplicationStore(directory.resolve("data"));
        store.save(JobApplication.create(URI.create("https://example.com/1"), "=SUM(A1)", "A \"quoted\", source",
                null, "").withFollowUp(null, "two\nlines"));
        Path csv = directory.resolve("export.csv");
        new TrackerTransfer(store).exportCsv(csv);
        String text = Files.readString(csv);
        equal(true, text.contains("\"'=SUM(A1)\""));
        equal(true, text.contains("\"A \"\"quoted\"\", source\""));
        equal(true, text.contains("\"two\nlines\""));
        fails(IOException.class, () -> new TrackerTransfer(store).exportCsv(store.root().resolve("export.csv")));
    }

    private static void sourcePerformance(Path directory) {
        var saved = job("https://example.com/1");
        var applied = saved.withAppliedOn("05-01-2026");
        var offered = saved.withStatus(ApplicationStatus.INTERVIEWING).withStatus(ApplicationStatus.OFFERED)
                .withStatus(ApplicationStatus.REJECTED);
        var records = List.of(saved, applied, offered);
        equal(List.of(new SourcePerformance.Row("example.com", 2, 1, 1)),
                SourcePerformance.summarize(records, null, null));
        equal(List.of(new SourcePerformance.Row("example.com", 1, 0, 0)),
                SourcePerformance.summarize(records, LocalDate.of(2026, 1, 5), LocalDate.of(2026, 1, 5)));
        equal(List.of(), SourcePerformance.summarize(records, LocalDate.of(2026, 1, 6), null));
    }

    private static void unusualPages(Path directory) throws Exception {
        String broken = "<html><head><title>Fallback</title><script type=\"application/ld+json\">{broken"
                + "</script></head><body>This job is no longer available.</body></html>";
        equal(new PostingDetails("Fallback", "", null, true), PostingDetails.parse(broken));
        String posting = "{\"@type\":\"JobPosting\",\"title\":\"%s\"}";
        String several = "<html><head><title>Jobs</title><script type=\"application/ld+json\">["
                + posting.formatted("One") + "," + posting.formatted("Two") + "]</script></head><body>Open</body></html>";
        equal(new PostingDetails("", "", null, false), PostingDetails.parse(several));
        equal(null, PostingDetails.parse(page("\"title\":\"A\",\"datePosted\":\"2999-01-01\"")).postedOn());
    }

    private static void postingChecks(Path directory) throws Exception {
        var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            byte[] body = (path.equals("/closed") ? "<html><body>This position has been filled.</body></html>"
                    : page("\"title\":\"A\",\"datePosted\":\"2026-01-05\"")).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/html");
            try (exchange) {
                exchange.sendResponseHeaders(path.equals("/gone") ? 410 : 200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        try {
            String address = "http://localhost:" + server.getAddress().getPort();
            equal("Posting date matches", check(address + "/open", LocalDate.of(2026, 1, 5)));
            equal("Possibly reposted", check(address + "/open", LocalDate.of(2026, 1, 4)));
            equal("Site shows an earlier posting date", check(address + "/open", LocalDate.of(2026, 1, 6)));
            equal("Posting date found", check(address + "/open", null));
            equal("Appears closed or removed", check(address + "/closed", null));
            equal("Likely removed", check(address + "/gone", null));
        } finally {
            server.stop(0);
        }
    }

    private static String check(String link, LocalDate postedOn) {
        return PostingCheck.check(JobApplication.create(URI.create(link), "A", "", postedOn, "")).summary();
    }

    private static void automaticBackup(Path directory) throws Exception {
        var store = new ApplicationStore(directory.resolve("data"));
        var day = LocalDateTime.of(2026, 3, 1, 9, 0);
        equal(false, AutomaticBackup.run(store, day));
        var job = job("https://example.com/1");
        var other = job("https://example.com/2");
        store.save(job);
        store.save(other);
        makeOlder(store.root());
        equal(true, AutomaticBackup.run(store, day));
        equal(directory.resolve("data-backups"), AutomaticBackup.directory(store));
        equal(false, AutomaticBackup.run(store, day.plusDays(1)));
        store.save(job.withFollowUp(null, "Changed"));
        equal(false, AutomaticBackup.run(store, day.plusHours(1)));
        equal(true, AutomaticBackup.run(store, day.plusDays(1)));
        makeOlder(store.root());
        store.delete(other, folder -> folder.renameTo(directory.resolve("trash").toFile()));
        equal(true, AutomaticBackup.run(store, day.plusDays(2)));

        var restored = new ApplicationStore(directory.resolve("restored"));
        var backups = AutomaticBackup.backups(AutomaticBackup.directory(store));
        equal(new TrackerTransfer.RestoreResult(2, 0, 0), new TrackerTransfer(restored).restore(backups.getFirst()));
    }

    private static void backupRotation(Path directory) throws Exception {
        var store = new ApplicationStore(directory.resolve("data"));
        var day = LocalDateTime.of(2026, 3, 1, 9, 0);
        Path folder = Files.createDirectories(AutomaticBackup.directory(store));
        Path own = Files.writeString(folder.resolve("my-backup.zip"), "keep");
        for (int index = 0; index < AutomaticBackup.KEEP + 2; index++) {
            store.save(job("https://example.com/" + index));
            equal(true, AutomaticBackup.run(store, day.plusDays(index)));
        }
        var backups = AutomaticBackup.backups(folder);
        equal(AutomaticBackup.KEEP, backups.size());
        equal("automatic-20260303-090000.zip", backups.getFirst().getFileName().toString());
        equal(true, Files.exists(own));
        saveDamaged(store);
        equal(true, AutomaticBackup.run(store, day.plusDays(30)));
        equal(AutomaticBackup.KEEP + 1, AutomaticBackup.backups(folder).size());
    }

    private static void makeOlder(Path root) throws IOException {
        var time = java.nio.file.attribute.FileTime.from(java.time.Instant.now().minusSeconds(60));
        try (var paths = Files.walk(root)) {
            for (Path path : paths.toList()) {
                Files.setLastModifiedTime(path, time);
            }
        }
    }

    private static void fetching(Path directory) throws Exception {
        var agent = new AtomicReference<String>();
        var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        String address = "localhost:" + server.getAddress().getPort();
        server.createContext("/", exchange -> {
            agent.set(exchange.getRequestHeaders().getFirst("User-Agent"));
            String path = exchange.getRequestURI().getPath();
            String location = switch (path) {
                case "/moved" -> "/job";
                case "/secure" -> "https://" + address + "/job";
                default -> null;
            };
            int status = location != null ? 301 : path.equals("/missing") ? 404 : 200;
            if (location != null) {
                exchange.getResponseHeaders().add("Location", location);
            }
            exchange.getResponseHeaders().add("Content-Type", "text/html; charset=UTF-8");
            byte[] page = ("<html><head><title>Engineer</title><meta name=\"datePosted\" content=\"2026-01-02\">"
                    + "</head><body>" + (path.equals("/large") ? "x".repeat(2 * 1024 * 1024) : "Open")
                    + "</body></html>").getBytes(StandardCharsets.UTF_8);
            try (exchange) {
                exchange.sendResponseHeaders(status, page.length);
                exchange.getResponseBody().write(page);
            }
        });
        server.start();
        try {
            var expected = new PostingDetails("Engineer", "", LocalDate.of(2026, 1, 2), false);
            equal(expected, PostingDetails.fetch(URI.create("http://" + address + "/job")));
            equal("JobApplicationTracker/" + App.VERSION, agent.get());
            equal(expected, PostingDetails.fetch(URI.create("http://" + address + "/moved")));
            var missing = fails(PostingDetails.HttpFailure.class,
                    () -> PostingDetails.fetch(URI.create("http://" + address + "/missing")));
            equal(404, missing.status);
            fails(IOException.class, () -> PostingDetails.fetch(URI.create("http://" + address + "/large")));
            // The local server has no certificate, so a followed redirect ends in a TLS error instead of HTTP 301.
            var secure = fails(IOException.class,
                    () -> PostingDetails.fetch(URI.create("http://" + address + "/secure")));
            equal(true, secure.getCause() instanceof javax.net.ssl.SSLException);
        } finally {
            server.stop(0);
        }
    }

    private static JobApplication job(String link) {
        return JobApplication.create(URI.create(link), "Engineer", "", LocalDate.now(), "");
    }

    private static Path saveDamaged(ApplicationStore store) throws IOException {
        var job = job("https://example.com/damaged");
        store.save(job);
        return Files.writeString(store.root().resolve(job.id.toString()).resolve(ApplicationStore.METADATA),
                "formatVersion=1\n");
    }

    private static void equal(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError("Expected " + expected + " but got " + actual);
        }
    }

    private static <T extends Throwable> T fails(Class<T> type, java.util.concurrent.Callable<?> action) {
        try {
            action.call();
        } catch (Throwable thrown) {
            if (type.isInstance(thrown)) {
                return type.cast(thrown);
            }
            throw new AssertionError("Expected " + type.getSimpleName(), thrown);
        }
        throw new AssertionError("Expected " + type.getSimpleName());
    }

    private static void test(String name, Test test) throws IOException {
        Path directory = Files.createTempDirectory("tracker-test-");
        try {
            test.run(directory);
            System.out.println("PASS " + name);
        } catch (Exception | AssertionError failure) {
            failures++;
            System.err.println("FAIL " + name);
            failure.printStackTrace();
        } finally {
            List<Path> paths;
            try (var files = Files.walk(directory)) {
                paths = files.sorted(Comparator.reverseOrder()).toList();
            }
            for (Path path : paths) {
                Files.delete(path);
            }
        }
    }
}
