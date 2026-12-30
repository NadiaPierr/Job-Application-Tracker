import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import javax.swing.JDialog;

/** Checking every saved posting at once. */
final class PostingCheckWindowTest extends WindowTest {
    private PostingServer server;

    @Override
    protected void run() throws Exception {
        server = new PostingServer();
        save(server.link("closed"), "Closed role", ApplicationStatus.SAVED);
        save(server.link("gone"), "Gone role", ApplicationStatus.SAVED);
        save(server.otherSite("broken"), "Broken role", ApplicationStatus.SAVED);
        save(server.link("open"), "Open role", ApplicationStatus.SAVED);
        save(server.link("closed-too"), "Applied role", ApplicationStatus.APPLIED);
        start();
        var results = check("light");
        click(results, "Archive");
        check("a closed posting is archived in place", shows(results, "Archived")
                && saved("Closed role").activity.archived() != saved("Gone role").activity.archived());
        click(results, "Broken role");
        check("a result opens its application", !results.isShowing() && selectedTitle().equals("Broken role")
                && shows("Last posting check"));
        click("Archived");
        chooseFrom(moreActions(), "Unarchive");
        check("it can be unarchived", store.list().stream().noneMatch(job -> job.activity.archived()));
        click("Applications");
        click("Dark theme");
        click(check("dark"), "Close");
        stop();
        limitedSite();
    }

    private void save(String link, String title, ApplicationStatus status) throws Exception {
        store.save(JobApplication.create(URI.create(link), title, "", LocalDate.of(2026, 1, 5), "").withStatus(status));
    }

    private static JDialog results() throws Exception {
        return awaitDialog(dialog -> shows(dialog, "Close"));
    }

    private JDialog check(String theme) throws Exception {
        server.delay = 250;
        var progress = openWith("Check postings");
        check(theme + ": progress can be stopped", shows(progress, "Stop"));
        picture(progress, theme + "-progress");
        var results = results();
        server.delay = 0;
        picture(results, theme + "-results");
        check(theme + ": closed postings come first", showsPart(results, "2 postings look closed")
                && showsPart(results, "Look closed (2)") && shows(results, "Closed role") && shows(results, "Gone role"));
        check(theme + ": the others are grouped", showsPart(results, "verify (1)") && shows(results, "Broken role")
                && showsPart(results, "No sign of closing (1)") && shows(results, "Open role"));
        check(theme + ": only saved jobs are checked, and every check is recorded", !shows(results, "Applied role")
                && !showsPart(results, "could not be saved"));
        return results;
    }

    private void stop() throws Exception {
        server.delay = 3000;
        int before = store.checkHistory(saved("Open role")).size();
        var progress = openWith("Check postings");
        long start = System.nanoTime();
        click(progress, "Stop");
        var results = results();
        check("stopping does not wait for the sites", System.nanoTime() - start < 2_000_000_000L);
        check("the results say how far it got", showsPart(results, "Stopped after 0 of 4"));
        picture(results, "stopped");
        click(results, "Close");
        checkEqual("stopped checks are not recorded", before, store.checkHistory(saved("Open role")).size());
        // Let the abandoned requests end so that they are not counted below.
        pause(server.delay);
        server.delay = 0;
    }

    private void limitedSite() throws Exception {
        for (JobApplication job : store.list()) {
            store.save(job.withActivity(job.activity.withArchived(true)));
        }
        for (String link : List.of(server.link("1"), server.link("2"), server.link("3"), server.otherSite("ok"))) {
            var form = openWith("Add application");
            type(form, "Posting link", link);
            click(form, "Save application");
        }
        server.status = 429;
        int before = server.visits.get();
        openLater("Check postings");
        var results = results();
        check("the rest of a limited site is left for later", showsPart(results, "Not checked (3)")
                && showsPart(results, "No sign of closing (1)"));
        checkEqual("a limited site is visited once", 2, server.visits.get() - before);
        picture(results, "limited");
        click(results, "Close");

        server.status = 200;
        before = server.visits.get();
        var question = openWith("Check postings");
        check("the remaining jobs are offered", showsPart(question, "3 jobs were not checked") && shows(question, "Check all 4"));
        picture(question, "remaining");
        on(() -> javax.swing.SwingUtilities.invokeLater(button(question, "Check remaining 3")::doClick));
        results = results();
        check("only the remaining jobs are checked", server.visits.get() - before == 3 && !showsPart(results, "Not checked"));
        click(results, "Close");
        openLater("Check postings");
        results = results();
        checkEqual("they are not offered again", 7, server.visits.get() - before);
        click(results, "Close");
    }

    /** Clicks without waiting, because the progress can already be gone when a test looks for it. */
    private void openLater(String text) throws Exception {
        javax.swing.SwingUtilities.invokeLater(button(text)::doClick);
    }
}
