import com.sun.net.httpserver.HttpServer;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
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
        test("quiet applications are flagged", TrackerTests::quiet);
        test("follow-ups are suggested after applying", TrackerTests::suggestedFollowUp);
        test("applications are ordered", TrackerTests::ordering);
        test("window stays on screen", TrackerTests::windowPlacement);
        test("saving the previous record undoes a status change", TrackerTests::undoStatus);
        test("company and entities are read from postings", TrackerTests::postingCompany);
        test("job terms are read, saved, and searched", TrackerTests::jobTerms);
        test("links to replaced postings are recognized", TrackerTests::replacedPostings);
        test("all saved fields are reloaded", TrackerTests::roundTrip);
        test("restore keeps existing records and rejects unsafe paths", TrackerTests::restoreSafety);
        test("CSV fields are escaped", TrackerTests::csvEscaping);
        test("interviews from older versions keep their calendar ID", TrackerTests::olderInterviews);
        test("replies are counted and timed", TrackerTests::replies);
        test("reminders announce interviews and follow-ups once", TrackerTests::reminders);
        test("a second start reaches the first", TrackerTests::singleInstance);
        test("limited sites are left for later", TrackerTests::limitedSites);
        test("calendar files list upcoming entries", TrackerTests::calendarExport);
        test("source performance counts stages", TrackerTests::sourcePerformance);
        test("unusual posting pages are handled", TrackerTests::unusualPages);
        test("posting checks report changes", TrackerTests::postingChecks);
        test("saved postings are checked together", TrackerTests::postingSweep);
        test("a stopped check keeps finished results", TrackerTests::stoppedSweep);
        test("only a copied link is used", TrackerTests::copiedLink);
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

    /** An application added and moved to the status on the given days. */
    private static JobApplication dated(String title, String company, ApplicationStatus status,
                                        LocalDate added, LocalDate changed, LocalDate applied) {
        var zone = ZoneId.systemDefault();
        var changes = List.of(
                new ApplicationActivity.StatusChange(added.atTime(9, 0).atZone(zone).toInstant(),
                        ApplicationStatus.SAVED, ApplicationStatus.SAVED),
                new ApplicationActivity.StatusChange(changed.atTime(9, 0).atZone(zone).toInstant(),
                        ApplicationStatus.SAVED, status));
        return new JobApplication(UUID.randomUUID(), URI.create("https://example.com/" + title), title, "example.com",
                null, status, "", null, "", applied, new ApplicationActivity(company, "", JobTerms.NONE, false, changes, List.of()));
    }

    private static void quiet(Path directory) {
        var now = LocalDateTime.of(2026, 3, 30, 12, 0);
        var today = now.toLocalDate();
        var applied = dated("a", "", ApplicationStatus.APPLIED, today.minusDays(30), today.minusDays(2), today.minusDays(21));
        // The applied date counts, not the day it was recorded.
        equal("No reply for 21 days", NextStep.of(applied, now).summary());
        equal(true, NextStep.of(applied, now).soon());
        equal(false, NextStep.of(applied, now).due());
        equal(NextStep.Kind.FOLLOW_UP, NextStep.of(applied.withFollowUp(today.plusDays(30), ""), now).kind());
        equal(NextStep.Kind.INTERVIEW, NextStep.of(withInterview(applied, now.plusDays(30)), now).kind());
        equal(NextStep.Kind.NONE, NextStep.of(withInterview(applied, now.minusDays(3)), now).kind());
        equal(NextStep.Kind.ARCHIVED, NextStep.of(applied.withActivity(applied.activity.withArchived(true)), now).kind());
        equal(NextStep.Kind.NONE, NextStep.of(dated("b", "", ApplicationStatus.APPLIED,
                today.minusDays(30), today.minusDays(13), today.minusDays(13)), now).kind());
        equal(NextStep.Kind.QUIET, NextStep.of(dated("c", "", ApplicationStatus.APPLIED,
                today.minusDays(30), today.minusDays(14), null), now).kind());
        var interviewing = dated("d", "", ApplicationStatus.INTERVIEWING, today.minusDays(40), today.minusDays(20), today.minusDays(40));
        equal("No reply for 20 days", NextStep.of(interviewing, now).summary());
        equal("No reply for 15 days", NextStep.of(withInterview(interviewing, now.minusDays(15)), now).summary());
        for (var status : List.of(ApplicationStatus.SAVED, ApplicationStatus.OFFERED,
                ApplicationStatus.REJECTED, ApplicationStatus.WITHDRAWN)) {
            equal(NextStep.Kind.NONE, NextStep.of(dated("e", "", status,
                    today.minusDays(40), today.minusDays(40), today.minusDays(40)), now).kind());
        }
    }

    private static void suggestedFollowUp(Path directory) {
        var today = LocalDate.of(2026, 3, 30);
        equal(null, NextStep.suggestedFollowUp(job("https://example.com/1"), today));
        equal(today.plusDays(7), NextStep.suggestedFollowUp(dated("a", "", ApplicationStatus.APPLIED, today, today, today), today));
        equal(today.plusDays(4), NextStep.suggestedFollowUp(dated("a", "", ApplicationStatus.APPLIED, today, today, today.minusDays(3)), today));
        equal(today.plusDays(7), NextStep.suggestedFollowUp(dated("a", "", ApplicationStatus.APPLIED, today, today, today.minusDays(10)), today));
        equal(today.plusDays(7), NextStep.suggestedFollowUp(dated("a", "", ApplicationStatus.APPLIED, today, today, null), today));
    }

    private static void ordering(Path directory) {
        var now = LocalDateTime.of(2026, 3, 30, 12, 0);
        var today = now.toLocalDate();
        var old = dated("old", "beta", ApplicationStatus.SAVED, today.minusDays(50), today.minusDays(50), null);
        var recent = dated("recent", "", ApplicationStatus.SAVED, today.minusDays(1), today.minusDays(1), null);
        var overdue = dated("overdue", "Alpha", ApplicationStatus.SAVED, today.minusDays(40), today.minusDays(40), null)
                .withFollowUp(today.minusDays(2), "");
        var soon = withInterview(dated("soon", "Gamma", ApplicationStatus.INTERVIEWING,
                today.minusDays(45), today.minusDays(45), null), now.plusDays(3));
        var later = dated("later", "delta", ApplicationStatus.SAVED, today.minusDays(5), today.minusDays(5), null)
                .withFollowUp(today.plusDays(20), "");
        var quiet = dated("quiet", "Epsilon", ApplicationStatus.APPLIED, today.minusDays(30), today.minusDays(30), null);
        var records = List.of(old, quiet, later, soon, recent, overdue);
        equal(List.of("overdue", "soon", "recent", "later", "quiet", "old"), titles(records, ApplicationOrder.UPCOMING, now));
        equal(List.of("recent", "later", "quiet", "overdue", "soon", "old"), titles(records, ApplicationOrder.NEWEST, now));
        equal(List.of("overdue", "old", "later", "quiet", "soon", "recent"), titles(records, ApplicationOrder.COMPANY, now));
        equal(ApplicationOrder.COMPANY, ApplicationOrder.named("COMPANY"));
        equal(ApplicationOrder.UPCOMING, ApplicationOrder.named("unknown"));
    }

    private static List<String> titles(List<JobApplication> records, ApplicationOrder order, LocalDateTime now) {
        return records.stream().sorted(order.comparator(now)).map(job -> job.title).toList();
    }

    private static void windowPlacement(Path directory) {
        var minimum = new Dimension(960, 580);
        var main = new Rectangle(0, 0, 1920, 1040);
        var second = new Rectangle(1920, 0, 1920, 1040);
        var normal = new Rectangle(100, 80, 1200, 800);
        equal(normal, WindowPlacement.fit(normal, List.of(main), minimum));
        equal(null, WindowPlacement.fit(new Rectangle(), List.of(main), minimum));
        var other = new Rectangle(2100, 80, 1200, 800);
        equal(other, WindowPlacement.fit(other, List.of(main, second), minimum));
        // The second screen is no longer connected.
        equal(null, WindowPlacement.fit(other, List.of(main), minimum));
        var snapped = new Rectangle(-7, 0, 974, 1047);
        equal(snapped, WindowPlacement.fit(snapped, List.of(main), minimum));
        equal(new Rectangle(720, 240, 1200, 800),
                WindowPlacement.fit(new Rectangle(1800, 1000, 1200, 800), List.of(main), minimum));
        equal(new Rectangle(100, 0, 1200, 800),
                WindowPlacement.fit(new Rectangle(100, -200, 1200, 800), List.of(main), minimum));
        equal(new Dimension(1300, 740),
                WindowPlacement.fit(new Rectangle(0, 0, 1900, 1000), List.of(new Rectangle(0, 0, 1280, 720)), minimum).getSize());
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
        equal(new PostingDetails("R&D Engineer – Café", "Smith & Co", null, false, JobTerms.NONE), PostingDetails.parse(
                page("\"title\":\"R&amp;D Engineer &#8211; Caf&#xe9;\",\"hiringOrganization\":"
                        + "{\"@type\":\"Organization\",\"name\":\"Smith &amp; Co\"}")));
        equal("Acme", PostingDetails.parse(page("\"title\":\"A\",\"hiringOrganization\":\"Acme\"")).company());
        equal("A &unknown; &#0;", PostingDetails.parse(page("\"title\":\"A &unknown; &#0;\"")).title());
        equal("", PostingDetails.parse(page("\"title\":\"A\"")).company());
        // xe.gr comments out a CDATA section around its JSON.
        String title = "<html><head><title>Web Developer - Acme - Athens |...</title>"
                + "<meta property=\"og:title\" content=\"Web Developer - Acme - Athens |...\">";
        String json = "{\"@type\":\"JobPosting\",\"title\":\"Web Developer\",\"datePosted\":\"2026-01-05T14:08:56Z\","
                + "\"hiringOrganization\":{\"name\":\"Acme\"}}";
        for (String wrapped : new String[] {"//<![CDATA[\n" + json + "\n//]]>", "/*<![CDATA[*/" + json + "/*]]>*/",
                "<![CDATA[" + json + "]]>", json}) {
            equal(new PostingDetails("Web Developer", "Acme", LocalDate.of(2026, 1, 5), false, JobTerms.NONE), PostingDetails.parse(title
                    + "<script type=\"application/ld+json\">" + wrapped + "</script></head><body>Open</body></html>"));
        }
        // LinkedIn has no JSON, and its page title adds the company and place.
        String linkedIn = "<html><head><title>Developer at Acme — Athens | LinkedIn Jobs</title></head><body>"
                + "<h1 class=\"topcard__title\">Developer</h1><a class=\"topcard__org-name-link x\" data-tracking href=\"#\">\n Acme\n </a>"
                + "<a href=\"#\">Other</a><p>%s</p></body></html>";
        equal(new PostingDetails("Developer", "Acme", null, false, JobTerms.NONE), PostingDetails.parse(linkedIn.formatted("Open")));
        equal(true, PostingDetails.parse(linkedIn.formatted("No longer accepting applications")).closed());
        equal(false, PostingDetails.parse(linkedIn.formatted("We are no longer accepting applications by post")).closed());
        equal("Developers wanted", PostingDetails.parse("<html><head><meta property=\"og:title\" content=\"Developers wanted\">"
                + "</head><body><h1>Developer</h1></body></html>").title());
    }

    private static void jobTerms(Path directory) throws Exception {
        String place = "{\"@type\":\"Place\",\"address\":{\"addressLocality\":\"%s\",\"addressRegion\":\"%s\",\"addressCountry\":\"GR\"}}";
        equal(new JobTerms("Athens, Attica", JobTerms.Workplace.REMOTE, "EUR 30,000–40,000.5 a year"), terms(
                "\"jobLocationType\":\"TELECOMMUTE\",\"jobLocation\":" + place.formatted("Athens", "Attica")
                        + ",\"baseSalary\":{\"currency\":\"EUR\",\"value\":{\"minValue\":30000,\"maxValue\":\"40000.50\",\"unitText\":\"YEAR\"}}"));
        equal("Athens; Patras; Volos; and 1 more", terms("\"jobLocation\":[" + String.join(",", place.formatted("Athens", "Athens"),
                place.formatted("Athens", ""), place.formatted("Patras", ""), place.formatted("Volos", ""),
                place.formatted("Chania", "")) + "]").location());
        equal("GR", terms("\"jobLocation\":" + place.formatted("", "")).location());
        equal("Athens", terms("\"jobLocation\":\"Athens\"").location());
        for (var expected : java.util.Map.of("{\"currency\":\"USD\",\"value\":{\"value\":25,\"unitText\":\"HOUR\"}}", "USD 25 an hour",
                "{\"currency\":\"EUR\",\"value\":1500}", "EUR 1,500", "{\"value\":{\"minValue\":1200,\"maxValue\":0}}", "from 1,200",
                "{\"value\":{\"maxValue\":1200}}", "up to 1,200", "{\"value\":{\"minValue\":5,\"maxValue\":5}}", "5",
                "{\"currency\":\"EUR\",\"value\":0}", "", "{\"value\":1e999999999}", "", "{\"value\":\"Negotiable\"}", "",
                "[]", "").entrySet()) {
            equal(expected.getValue(), terms("\"baseSalary\":" + expected.getKey()).salary());
        }
        equal(new JobTerms("Athens Area", null, ""), PostingDetails.parse("<html><body><h1>A</h1>"
                + "<span class=\"topcard__flavor topcard__flavor--bullet\">\n Athens Area </span>"
                + "<span class=\"topcard__flavor--bullet\">Over 200 applicants</span></body></html>").terms());

        var store = new ApplicationStore(directory.resolve("data"));
        var plain = job("https://example.com/1");
        store.save(plain);
        equal(JobTerms.NONE, store.list().getFirst().activity.terms());
        var terms = new JobTerms(" Athens ", JobTerms.Workplace.HYBRID, " €30,000 ");
        store.save(plain.withActivity(plain.activity.withTerms(terms)).withStatus(ApplicationStatus.APPLIED));
        var saved = store.list().getFirst();
        saved = saved.withActivity(saved.activity.withArchived(true).withEmployer("Acme", "").withInterviews(List.of()));
        equal(new JobTerms("Athens", JobTerms.Workplace.HYBRID, "€30,000"), saved.activity.terms());
        equal("Athens (Hybrid)", saved.activity.terms().place());
        equal("Remote", new JobTerms("", JobTerms.Workplace.REMOTE, "").place());
        equal(true, saved.matchesSearch("hybrid") && saved.matchesSearch("athens") && saved.matchesSearch("€30,000"));
        new TrackerTransfer(store).exportCsv(directory.resolve("export.csv"));
        equal(true, Files.readString(directory.resolve("export.csv")).contains("\"No\",\"Athens\",\"Hybrid\",\"€30,000\"\r\n"));
    }

    private static JobTerms terms(String fields) throws IOException {
        return PostingDetails.parse(page("\"title\":\"A\"," + fields)).terms();
    }

    private static void replacedPostings(Path directory) {
        String id = "87bb9672-6b32-4578-904b-f1d2481f530a";
        URI link = URI.create("https://www.example.com/jobs/support-" + id);
        equal(true, PostingDetails.replaced(link, URI.create("https://www.example.com/jobs/support")));
        equal(true, PostingDetails.replaced(link, URI.create("https://gr.example.com/jobs")));
        for (String shown : new String[] {link.toString(), "https://www.example.com/en/" + id,
                "https://www.example.com/login", "https://www.example.com/authwall?back=" + id, "https://other.com/jobs"}) {
            equal(false, PostingDetails.replaced(link, URI.create(shown)));
        }
        equal(false, PostingDetails.replaced(URI.create("https://example.com/jobs/support"), URI.create("https://example.com/jobs")));
    }

    private static String page(String fields) {
        return "<html><head><script type=\"application/ld+json\">{\"@type\":\"JobPosting\"," + fields
                + "}</script></head><body>Open</body></html>";
    }

    private static JobApplication withInterview(JobApplication job, LocalDateTime time) {
        return job.withActivity(job.activity.withInterviews(List.of(
                new ApplicationActivity.Interview(UUID.randomUUID(), time, 60, "First round", null, "Prepare examples"))));
    }

    private static void roundTrip(Path directory) throws Exception {
        var store = new ApplicationStore(directory.resolve("data"));
        var job = JobApplication.create(URI.create("https://example.com/1?a=b"), "Café: engineer = \\ #1", "Board",
                LocalDate.of(2026, 1, 2), "Remote").withAppliedOn("03-01-2026")
                .withFollowUp(LocalDate.of(2026, 1, 9), "Line one\nLine two – ✓")
                .withStatus(ApplicationStatus.INTERVIEWING);
        job = job.withActivity(job.activity.withEmployer("Acme", "Sam").withArchived(true).withInterviews(List.of(
                new ApplicationActivity.Interview(UUID.randomUUID(), LocalDateTime.of(2026, 1, 8, 14, 30), 60, "First",
                        URI.create("https://example.com/call"), "Bring notes"),
                new ApplicationActivity.Interview(UUID.randomUUID(), LocalDateTime.of(2026, 1, 9, 9, 0), 60, "Second", null, ""))));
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

    private static void olderInterviews(Path directory) throws Exception {
        var store = new ApplicationStore(directory.resolve("data"));
        var job = withInterview(job("https://example.com/1"), LocalDateTime.of(2026, 7, 13, 14, 30));
        store.save(job);
        Path file = store.root().resolve(job.id.toString()).resolve(ApplicationStore.METADATA);
        Files.write(file, Files.readAllLines(file).stream()
                .filter(line -> !line.startsWith("interview.0.id") && !line.startsWith("interview.0.minutes")).toList());
        var loaded = store.list().getFirst();
        var interview = loaded.activity.interviews().getFirst();
        equal(60, interview.minutes());
        equal(UUID.nameUUIDFromBytes((job.id + "\n2026-07-13T14:30\nFirst round").getBytes(StandardCharsets.UTF_8)), interview.id());
        store.save(loaded);
        equal(interview, store.list().getFirst().activity.interviews().getFirst());
        Files.writeString(file, Files.readString(file).replace("interview.0.minutes=60", "interview.0.minutes=0"));
        equal(1, store.scan().damaged().size());
    }

    private static JobApplication replied(int days, ApplicationStatus... stages) {
        LocalDate applied = LocalDate.of(2026, 1, 5);
        var changes = new ArrayList<ApplicationActivity.StatusChange>();
        var last = ApplicationStatus.APPLIED;
        for (var stage : stages) {
            changes.add(new ApplicationActivity.StatusChange(applied.plusDays(days + changes.size()).atTime(12, 0)
                    .atZone(java.time.ZoneId.systemDefault()).toInstant(), last, stage));
            last = stage;
        }
        return new JobApplication(UUID.randomUUID(), URI.create("https://example.com/" + days), "Engineer", "example.com",
                null, last, "", null, "", applied, new ApplicationActivity("", "", JobTerms.NONE, false, changes, List.of()));
    }

    private static void replies(Path directory) {
        var records = List.of(replied(4, ApplicationStatus.INTERVIEWING, ApplicationStatus.REJECTED),
                replied(10, ApplicationStatus.REJECTED), replied(1, ApplicationStatus.WITHDRAWN), replied(0),
                // A reply recorded before the applied date cannot be timed.
                replied(-3, ApplicationStatus.OFFERED), job("https://example.com/saved"));
        var expected = new SourcePerformance.Row("example.com", 5, 3, 7, 1, 1);
        equal(List.of(expected), SourcePerformance.summarize(records, null, null));
        equal("3 (60%)", expected.replies().toString());
        var total = SourcePerformance.total(records, null, null);
        equal("5 applications, 3 replies (60%), typically after 7 days", SourcePerformanceDialog.describe(total));
        equal("1 application, no replies yet", SourcePerformanceDialog.describe(
                SourcePerformance.total(List.of(replied(0)), null, null)));
        equal("No applications to count", SourcePerformanceDialog.describe(SourcePerformance.total(List.of(), null, null)));
        equal(true, new SourcePerformance.Share(1, 2).compareTo(new SourcePerformance.Share(2, 5)) > 0);
    }

    private static void reminders(Path directory) {
        var now = LocalDateTime.of(2026, 3, 16, 14, 0);
        var job = job("https://example.com/1");
        job = job.withActivity(job.activity.withEmployer("Acme", ""));
        var soon = withInterview(job, now.plusMinutes(25));
        var shown = new java.util.HashSet<String>();
        equal(null, Reminders.interviews(List.of(withInterview(job, now.plusMinutes(31)), withInterview(job, now.minusMinutes(1)),
                soon.withActivity(soon.activity.withArchived(true))), now, 30, shown));
        equal(new Reminders.Message("Interview in 25 minutes", "14:25  First round: Engineer (Acme)"),
                Reminders.interviews(List.of(soon), now, 30, shown));
        equal(null, Reminders.interviews(List.of(soon), now.plusMinutes(1), 30, shown));
        var first = soon.activity.interviews().getFirst();
        var moved = soon.withActivity(soon.activity.withInterviews(List.of(new ApplicationActivity.Interview(first.id(),
                now.plusMinutes(60), 60, "Moved", null, ""))));
        equal("Interview in 1 minute", Reminders.interviews(List.of(moved), now.plusMinutes(59).plusSeconds(20), 30, shown).title());
        equal("2 interviews soon", Reminders.interviews(List.of(withInterview(job, now), withInterview(job, now.plusMinutes(5))),
                now, 30, shown).title());

        LocalDate today = now.toLocalDate();
        equal(null, Reminders.followUps(List.of(job, job.withFollowUp(today.plusDays(1), "")), today));
        equal(new Reminders.Message("1 follow-up due", "Engineer (Acme)"),
                Reminders.followUps(List.of(job.withFollowUp(today, "")), today));
        var due = job.withFollowUp(today.minusDays(1), "");
        equal(new Reminders.Message("5 follow-ups due", "Engineer (Acme)\nEngineer (Acme)\nEngineer (Acme)\nand 2 more"),
                Reminders.followUps(List.of(due, due, due, due, due), today));
    }

    private static void singleInstance(Path directory) throws Exception {
        Path socket = Files.createTempDirectory("jat").resolve("a.sock");
        var shown = new java.util.concurrent.CountDownLatch(1);
        equal(true, SingleInstance.claim(socket, shown::countDown));
        equal(false, SingleInstance.claim(socket, () -> { throw new IllegalStateException(); }));
        equal(true, shown.await(5, java.util.concurrent.TimeUnit.SECONDS));
        // A file left behind by a crash does not block the next start.
        Path stale = socket.resolveSibling("b.sock");
        Files.writeString(stale, "");
        equal(true, SingleInstance.claim(stale, () -> { }));
        equal(false, SingleInstance.claim(stale, () -> { }));
    }

    private static void limitedSites(Path directory) throws Exception {
        var store = new ApplicationStore(directory.resolve("data"));
        var jobs = List.of(job("https://a.example.com/1"), job("https://a.example.com/2"), job("https://b.example.com/1"),
                job("https://a.example.com/3"));
        for (var job : jobs) {
            store.save(job);
        }
        var requested = new ConcurrentLinkedQueue<String>();
        var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(Integer.parseInt(exchange.getRequestURI().getPath().substring(1)), -1);
            }
        });
        server.start();
        PostingCheck limited;
        try {
            String address = "http://localhost:" + server.getAddress().getPort() + "/";
            limited = PostingCheck.check(job(address + "429"));
            equal(true, limited.limited() && !limited.unverified() && !limited.closed());
            equal(true, PostingCheck.check(job(address + "999")).limited());
            equal(true, PostingCheck.check(job(address + "503")).unverified());
        } finally {
            server.stop(0);
        }
        var progress = new ConcurrentLinkedQueue<Integer>();
        var results = new PostingSweep(store, jobs, job -> {
            requested.add(job.link.toString());
            return job == jobs.get(1) ? limited : new PostingCheck("Still online", "Details");
        }, Duration.ZERO).run(progress::add);
        equal(java.util.Set.of("https://a.example.com/1", "https://a.example.com/2", "https://b.example.com/1"),
                java.util.Set.copyOf(requested));
        equal(List.of(jobs.get(1), jobs.get(3)), results.stream().filter(result -> result.check().limited())
                .map(PostingSweep.Result::job).toList());
        equal(4, progress.size());
        // The last useful result stays in the history.
        equal(List.of(), store.checkHistory(jobs.get(1)));
        equal(1, store.checkHistory(jobs.get(0)).size());
    }

    private static void calendarExport(Path directory) throws Exception {
        var store = new ApplicationStore(directory.resolve("data"));
        var now = java.time.ZonedDateTime.of(2026, 7, 10, 12, 0, 0, 0, java.time.ZoneId.of("Europe/Athens"));
        LocalDate today = now.toLocalDate();
        String round = "Τεχνική συνέντευξη; part 1, \\ online " + "é".repeat(60);
        var first = new ApplicationActivity.Interview(UUID.randomUUID(), LocalDateTime.of(2026, 7, 13, 14, 30), 45, round,
                URI.create("https://meet.example.com/a,b"), "Private notes");
        var winter = new ApplicationActivity.Interview(UUID.randomUUID(), LocalDateTime.of(2026, 12, 1, 9, 0), 60, "Final", null, "");
        var past = new ApplicationActivity.Interview(UUID.randomUUID(), LocalDateTime.of(2026, 7, 10, 11, 0), 60, "Past", null, "");
        var job = job("https://example.com/1").withFollowUp(today, "Private notes");
        job = job.withActivity(job.activity.withEmployer("Acme", "").withInterviews(List.of(past, first, winter)));
        store.save(job);
        store.save(job("https://example.com/2").withFollowUp(today.minusDays(1), ""));
        var archived = job("https://example.com/3").withFollowUp(today.plusDays(1), "");
        store.save(archived.withActivity(archived.activity.withArchived(true)));

        Path file = directory.resolve("calendar.ics");
        var result = new TrackerTransfer(store).exportCalendar(file, now);
        equal(new TrackerTransfer.CalendarExport(2, 1, new TrackerTransfer.Omitted(0, 0)), result);
        equal("2 interviews and 1 follow-up.", result.message());
        String text = Files.readString(file);
        equal(true, text.endsWith("END:VCALENDAR\r\n"));
        equal(false, text.replace("\r\n", "").contains("\n"));
        equal(true, text.lines().allMatch(line -> line.getBytes(StandardCharsets.UTF_8).length <= 75));
        var lines = text.replace("\r\n ", "").lines().toList();
        equal(3L, lines.stream().filter("BEGIN:VEVENT"::equals).count());
        equal(3L, lines.stream().filter(line -> line.startsWith("UID:")).distinct().count());
        for (String expected : List.of("DTSTART;VALUE=DATE:20260710", "DTEND;VALUE=DATE:20260711",
                "SUMMARY:Follow up: Engineer (Acme)",
                // Athens is three hours ahead of UTC in summer and two in winter.
                "DTSTART:20260713T113000Z", "DTEND:20260713T121500Z", "DTSTART:20261201T070000Z",
                "SUMMARY:Τεχνική συνέντευξη\\; part 1\\, \\\\ online " + "é".repeat(60) + ": Engineer (Acme)",
                "LOCATION:https://meet.example.com/a\\,b",
                "DESCRIPTION:Meeting: https://meet.example.com/a\\,b\\nPosting: https://example.com/1")) {
            equal(true, lines.contains(expected));
        }
        equal(false, text.contains("Private"));

        // A changed follow-up or interview replaces the earlier event.
        var moved = new ApplicationActivity.Interview(first.id(), first.scheduledAt().plusDays(1), 30, "Renamed", null, "");
        store.save(job.withFollowUp(today.plusDays(3), "").withActivity(job.activity.withInterviews(List.of(past, moved, winter))));
        new TrackerTransfer(store).exportCalendar(file, now.plusHours(1));
        var updated = Files.readString(file).replace("\r\n ", "").lines().toList();
        equal(lines.stream().filter(line -> line.startsWith("UID:")).sorted().toList(),
                updated.stream().filter(line -> line.startsWith("UID:")).sorted().toList());
        equal(true, updated.contains("DTSTART;VALUE=DATE:20260713"));
        equal(true, updated.contains("DTSTART:20260714T113000Z") && updated.contains("DTEND:20260714T120000Z"));
        fails(IOException.class, () -> new TrackerTransfer(store).exportCalendar(store.root().resolve("a.ics"), now));
    }

    private static void sourcePerformance(Path directory) {
        var saved = job("https://example.com/1");
        var applied = saved.withAppliedOn("05-01-2026");
        var offered = saved.withStatus(ApplicationStatus.INTERVIEWING).withStatus(ApplicationStatus.OFFERED)
                .withStatus(ApplicationStatus.REJECTED);
        var records = List.of(saved, applied, offered);
        equal(List.of(new SourcePerformance.Row("example.com", 2, 1, null, 1, 1)),
                SourcePerformance.summarize(records, null, null));
        equal(List.of(new SourcePerformance.Row("example.com", 1, 0, null, 0, 0)),
                SourcePerformance.summarize(records, LocalDate.of(2026, 1, 5), LocalDate.of(2026, 1, 5)));
        equal(List.of(), SourcePerformance.summarize(records, LocalDate.of(2026, 1, 6), null));
    }

    private static void unusualPages(Path directory) throws Exception {
        String broken = "<html><head><title>Fallback</title><script type=\"application/ld+json\">{broken"
                + "</script></head><body>This job is no longer available.</body></html>";
        equal(new PostingDetails("Fallback", "", null, true, JobTerms.NONE), PostingDetails.parse(broken));
        String posting = "{\"@type\":\"JobPosting\",\"title\":\"%s\"}";
        String several = "<html><head><title>Jobs</title><script type=\"application/ld+json\">["
                + posting.formatted("One") + "," + posting.formatted("Two") + "]</script></head><body>Open</body></html>";
        equal(new PostingDetails("", "", null, false, JobTerms.NONE), PostingDetails.parse(several));
        equal(null, PostingDetails.parse(page("\"title\":\"A\",\"datePosted\":\"2999-01-01\"")).postedOn());
    }

    private static void postingChecks(Path directory) throws Exception {
        var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (path.equals("/jobs/1234567")) {
                exchange.getResponseHeaders().add("Location", "/undated");
            }
            byte[] body = (path.equals("/undated") ? "<html><head><title>A - Acme</title></head><body>Open</body></html>"
                    : path.equals("/unrelated") ? "<html><head><title>All jobs</title></head><body>Open</body></html>"
                    : path.equals("/closed") ? "<html><body>This position has been filled.</body></html>"
                    : page("\"title\":\"A\",\"datePosted\":\"2026-01-05\"")).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/html");
            try (exchange) {
                exchange.sendResponseHeaders(path.equals("/gone") ? 410 : path.equals("/jobs/1234567") ? 302 : 200, body.length);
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
            equal("Still online", check(address + "/undated", null));
            equal("Couldn’t verify", check(address + "/unrelated", null));
            equal("Appears closed or removed", check(address + "/jobs/1234567", null));
        } finally {
            server.stop(0);
        }
    }

    private static String check(String link, LocalDate postedOn) {
        return PostingCheck.check(JobApplication.create(URI.create(link), "A", "", postedOn, "")).summary();
    }

    private static void postingSweep(Path directory) throws Exception {
        var store = new ApplicationStore(directory.resolve("data"));
        var jobs = new ArrayList<JobApplication>();
        for (int index = 0; index < 6; index++) {
            jobs.add(job("https://" + (index < 4 ? "a" : "b") + ".example.com/" + index));
            store.save(jobs.getLast());
        }
        store.save(job("https://example.com/other"));
        var unsaved = job("https://c.example.com/unsaved");
        jobs.add(unsaved);
        var active = new ConcurrentHashMap<String, Integer>();
        var overlapped = new AtomicBoolean();
        var progress = new ConcurrentLinkedQueue<Integer>();
        var results = new PostingSweep(store, jobs, job -> {
            String host = job.link.getHost();
            if (active.merge(host, 1, Integer::sum) > 1) {
                overlapped.set(true);
            }
            try {
                Thread.sleep(5);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
            active.merge(host, -1, Integer::sum);
            return new PostingCheck(job.link.getPath().equals("/1") ? "Likely removed" : "Posting date matches", "Details");
        }, Duration.ofMillis(1)).run(progress::add);
        equal(jobs, results.stream().map(PostingSweep.Result::job).toList());
        equal(false, overlapped.get());
        equal(7, progress.size());
        equal(List.of(jobs.get(1)), results.stream().filter(result -> result.check().closed())
                .map(PostingSweep.Result::job).toList());
        equal("Likely removed", store.checkHistory(jobs.get(1)).getLast().result().summary());
        // A result that cannot be saved is still reported.
        equal(List.of(unsaved), results.stream().filter(result -> !result.recorded())
                .map(PostingSweep.Result::job).toList());
    }

    private static void stoppedSweep(Path directory) throws Exception {
        var store = new ApplicationStore(directory.resolve("data"));
        var jobs = List.of(job("https://a.example.com/1"), job("https://a.example.com/2"), job("https://a.example.com/3"));
        for (var job : jobs) {
            store.save(job);
        }
        var sweep = new AtomicReference<PostingSweep>();
        sweep.set(new PostingSweep(store, jobs, job -> {
            if (job == jobs.get(1)) {
                sweep.get().stop();
            }
            return new PostingCheck("Couldn’t verify", "Details");
        }, Duration.ZERO));
        var results = sweep.get().run(done -> { });
        equal(List.of(jobs.getFirst()), results.stream().map(PostingSweep.Result::job).toList());
        equal(true, results.getFirst().check().unverified());
        equal(List.of(), store.checkHistory(jobs.get(1)));
        // Stopping before the start checks nothing.
        var early = new PostingSweep(store, jobs, job -> { throw new IllegalStateException(); }, Duration.ZERO);
        early.stop();
        equal(List.of(), early.run(done -> { }));
    }

    private static void copiedLink(Path directory) {
        equal(URI.create("https://example.com/jobs/1?id=7"), ApplicationForm.copiedLink("  https://example.com/jobs/1?id=7\n"));
        for (String text : new String[] {null, "", "Backend developer", "See https://example.com/jobs/1", "example.com/jobs/1",
                "https://example.com/1\nhttps://example.com/2", "file:///C:/notes.txt", "mailto:a@example.com",
                "https://name:secret@example.com/jobs/1", "https://example.com/" + "a".repeat(4000)}) {
            equal(null, ApplicationForm.copiedLink(text));
        }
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
            var expected = new PostingDetails("Engineer", "", LocalDate.of(2026, 1, 2), false, JobTerms.NONE);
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
