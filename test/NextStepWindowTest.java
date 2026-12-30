import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** The suggested next step, the list orders, and the status given to new applications. */
final class NextStepWindowTest extends WindowTest {
    @Override
    protected void run() throws Exception {
        store.save(changedDaysAgo("Quiet role", "Beta", ApplicationStatus.APPLIED, 21));
        store.save(changedDaysAgo("Newer role", "Alpha", ApplicationStatus.SAVED, 1));
        store.save(changedDaysAgo("Fresh applied", "Gamma", ApplicationStatus.SAVED, 3));
        store.save(changedDaysAgo("Overdue role", "Delta", ApplicationStatus.APPLIED, 40)
                .withFollowUp(LocalDate.now().minusDays(1), ""));
        start();
        checkEqual("upcoming items come first", List.of("Overdue role", "Newer role", "Fresh applied", "Quiet role"), titles());
        checkEqual("the most urgent is selected", "Overdue role", selectedTitle());
        quiet();
        suggestion();
        orders();
        for (int daysAgo : new int[] {-1, 3, 20}) {
            newApplication(daysAgo);
        }
        select("Newer role");
        var form = openWith("Edit");
        type(form, "Applied on", date(LocalDate.now()));
        click(form, "Save changes");
        var job = saved("Newer role");
        check("editing the applied date keeps the status", job.status == ApplicationStatus.SAVED && job.appliedOn != null);
        click("Dark theme");
        select("Quiet role");
        picture("quiet-dark");
    }

    private static JobApplication changedDaysAgo(String title, String company, ApplicationStatus status, int days) {
        var change = new ApplicationActivity.StatusChange(Instant.now().minus(Duration.ofDays(days)),
                ApplicationStatus.SAVED, status);
        return new JobApplication(UUID.randomUUID(), URI.create(newLink()), title, "example.com", null, status, "Data",
                null, "", status == ApplicationStatus.SAVED ? null : LocalDate.now().minusDays(days),
                new ApplicationActivity(company, "", JobTerms.NONE, false, List.of(change), List.of()));
    }

    private void quiet() throws Exception {
        select("Quiet role");
        check("a quiet application offers next steps", shows("No reply for 21 days")
                && shows("Schedule follow-up") && shows("Mark as rejected"));
        picture("quiet");
        click("Mark as rejected");
        check("it can be marked as rejected", saved("Quiet role").status == ApplicationStatus.REJECTED
                && shows("Undo") && !shows("No reply for 21 days"));
        click("Undo");
        check("that can be undone", saved("Quiet role").status == ApplicationStatus.APPLIED && shows("No reply for 21 days"));
    }

    private void suggestion() throws Exception {
        LocalDate suggested = LocalDate.now().plusDays(7);
        String accept = "Follow up on " + date(suggested);
        select("Fresh applied");
        chooseFrom(statusButton(), "Applied");
        check("a follow-up is suggested after applying", shows(accept) && shows("Choose another date") && shows("Undo"));
        picture("suggestion");
        click(openWith("Choose another date"), "Cancel");
        check("cancelling another date changes nothing", saved("Fresh applied").followUpOn == null);
        click(accept);
        checkEqual("the suggestion can be accepted", suggested, saved("Fresh applied").followUpOn);
        check("it moves up and stays selected", selectedTitle().equals("Fresh applied")
                && titles().indexOf("Fresh applied") == 1);
        click("Undo");
        check("accepting can be undone", saved("Fresh applied").followUpOn == null && shows(accept));
    }

    private void orders() throws Exception {
        chooseFrom(moreFilters(), "Company A to Z");
        checkEqual("company order", List.of("Newer role", "Quiet role", "Overdue role", "Fresh applied"), titles());
        checkEqual("the order is not counted as a filter", "More filters", moreFilters().getText());
        chooseFrom(moreFilters(), "Group by source");
        checkEqual("grouping keeps every application", 4, titles().size());
        chooseFrom(moreFilters(), "Group by source");
        chooseFrom(moreFilters(), "Newest first");
        checkEqual("newest order", "Newer role", titles().getFirst());
    }

    /** A negative number leaves the applied date blank. */
    private void newApplication(int daysAgo) throws Exception {
        LocalDate applied = daysAgo < 0 ? null : LocalDate.now().minusDays(daysAgo);
        String title = "Applied " + daysAgo;
        var form = openWith("Add application");
        type(form, "Posting link", newLink());
        type(form, "Job title", title);
        type(form, "Applied on", applied == null ? "" : date(applied));
        click(form, "Save application");
        var job = saved(title);
        if (applied == null) {
            check("without an applied date it is saved", job.status == ApplicationStatus.SAVED && job.appliedOn == null);
            check("a saved application offers a follow-up", shows("Schedule follow-up"));
            return;
        }
        check("with an applied date it is applied, " + daysAgo + " days ago", job.appliedOn.equals(applied)
                && job.status == ApplicationStatus.APPLIED && job.reached(ApplicationStatus.APPLIED));
        check("its next step fits the date, " + daysAgo + " days ago",
                shows(daysAgo > 14 ? "No reply for " + daysAgo + " days" : "Follow up on " + date(applied.plusDays(7))));
    }
}
