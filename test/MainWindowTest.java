import java.time.LocalDate;
import java.util.List;
import javax.swing.JTextArea;
import javax.swing.JTextField;

/** The application list, its filters, the agenda, and the actions on a selected application. */
final class MainWindowTest extends WindowTest {
    @Override
    protected void run() throws Exception {
        store.save(job("Java developer", "Alder", "linkedin.com", ApplicationStatus.INTERVIEWING, "Backend"));
        store.save(job("Data engineer", "Harbor", "indeed.com", ApplicationStatus.APPLIED, "Data")
                .withFollowUp(LocalDate.now().minusDays(2), "No reply yet."));
        store.save(job("QA engineer", "Fieldstone", "indeed.com", ApplicationStatus.SAVED, "Testing"));
        start();
        picture("light");
        emptySections();
        filters();
        agendaAndUndo();
        archive();
        form();
        statuses();
        click("Dark theme");
        picture("dark");
        click("Agenda");
        picture("dark-agenda");
        on(() -> frame.setSize(frame.getMinimumSize()));
        pause(200);
        picture("dark-agenda-smallest");
        click("Applications");
        select("Java developer");
        picture("dark-smallest");
    }

    private void emptySections() throws Exception {
        check("statuses without applications are hidden", shows("Saved 1") && shows("Applied 1")
                && !shows("Offered 0") && !shows("Rejected 0") && !shows("Withdrawn 0"));
        select("QA engineer");
        check("file actions are hidden without a file", !shows("Open") && !shows("Remove"));
        check("empty sections shrink to a link", shows("Add notes") && shows("Add file")
                && !notes().isShowing() && !shows("Notes") && !shows("Attachments"));
        picture("empty-sections");

        var dialog = openWith("Add notes");
        JTextArea text = find(dialog, JTextArea.class);
        on(() -> text.setText("Ask about the team"));
        click(dialog, "Save changes");
        check("notes can be added", notes().isShowing() && shows("Notes")
                && saved("QA engineer").notes.equals("Ask about the team"));

        dialog = openFrom(moreActions(), "Follow-up");
        type(dialog, "Follow-up date", date(LocalDate.now().plusDays(8)));
        click(dialog, "Save changes");
        checkEqual("a follow-up can be added from the menu", LocalDate.now().plusDays(8), saved("QA engineer").followUpOn);

        dialog = openFrom(moreActions(), "Follow-up");
        type(dialog, "Follow-up date", "");
        JTextArea current = find(dialog, JTextArea.class);
        on(() -> current.setText(""));
        click(dialog, "Save changes");
        check("cleared notes show the link again", shows("Add notes"));
    }

    private void filters() throws Exception {
        click("Saved 1");
        JTextField search = input(frame, "Search applications", JTextField.class);
        on(() -> search.setText("Java"));
        check("the active status stays visible without results", shows("Saved 0") && titles().isEmpty());
        picture("no-results");
        click("Clear search and filters");
        check("clearing shows everything", titles().size() == 3 && !shows("Saved 0"));

        select("Data engineer");
        click("Interviewing 1");
        checkEqual("a status filters the list", List.of("Java developer"), titles());
        click("Clear search and filters");
        checkEqual("clearing removes the status filter", 3, titles().size());

        chooseFrom(moreFilters(), "Data");
        checkEqual("a category filters the list", List.of("Data engineer"), titles());
        checkEqual("active filters are counted", "More filters (1)", moreFilters().getText());
        click("Clear search and filters");
        chooseFrom(moreFilters(), "Group by source");
        picture("grouped");
        chooseFrom(moreFilters(), "Group by source");
    }

    private void agendaAndUndo() throws Exception {
        click("Agenda");
        picture("agenda");
        click("Mark done");
        check("a follow-up can be marked done", saved("Data engineer").followUpOn == null);
        click("Undo");
        check("undo restores it and stays on the agenda", saved("Data engineer").followUpOn != null
                && !applications().isShowing());
        click("Data engineer");
        check("the agenda opens an application", applications().isShowing() && selectedTitle().equals("Data engineer"));
    }

    private void archive() throws Exception {
        chooseFrom(moreActions(), "Archive");
        check("archiving removes it from the list", saved("Data engineer").activity.archived() && titles().size() == 2);
        click("Archived");
        checkEqual("the archive lists it", List.of("Data engineer"), titles());
        picture("archived");
        chooseFrom(moreActions(), "Unarchive");
        check("it can be unarchived", !saved("Data engineer").activity.archived());
        click("Undo");
        check("unarchiving can be undone", saved("Data engineer").activity.archived() && titles().size() == 1);
        chooseFrom(moreActions(), "Unarchive");
        click("Applications");
        checkEqual("the list has it again", 3, titles().size());
    }

    private void form() throws Exception {
        var form = openWith("Add application");
        type(form, "Posting link", "nope");
        type(form, "Posted on", "2026-01-01");
        type(form, "Applied on", date(LocalDate.now().plusYears(50)));
        click(form, "Save application");
        check("an invalid form stays open", form.isShowing() && store.list().size() == 3);
        picture(form, "form-errors");
        click(form, "Cancel");

        form = openWith("Add application");
        type(form, "Posting link", newLink());
        type(form, "Job title", "Integration developer");
        click(form, "Today");
        click(form, "Save application");
        check("a saved application is selected", !form.isShowing()
                && LocalDate.now().equals(saved("Integration developer").appliedOn)
                && selectedTitle().equals("Integration developer"));

        select("Data engineer");
        form = openWith("Edit");
        click(form, "Save changes");
        var job = saved("Data engineer");
        check("editing keeps the other details", job.category.equals("Data") && job.followUpOn != null
                && job.notes.equals("No reply yet."));
    }

    private void statuses() throws Exception {
        select("QA engineer");
        pictureOfMenu(statusButton(), "status-menu");
        chooseFrom(statusButton(), "Applied");
        var job = saved("QA engineer");
        check("a status can be chosen next to the title", job.status == ApplicationStatus.APPLIED
                && job.appliedOn != null && statusButton().getText().equals("Applied"));
        chooseFrom(statusButton(), "Applied");
        checkEqual("the same status is not recorded again", job.activity.statusChanges(),
                saved("QA engineer").activity.statusChanges());
        chooseFrom(statusButton(), "Saved");
        click("Undo");
        checkEqual("a status can be undone", ApplicationStatus.APPLIED, saved("QA engineer").status);
        for (String status : List.of("Offered", "Rejected", "Withdrawn", "Saved")) {
            chooseFrom(statusButton(), status);
            checkEqual("status " + status, status, statusButton().getText());
        }
        check("details without a value are hidden", !shows("Last posting check") && !shows("Follow-up"));
        var result = openFrom(moreActions(), "Check posting");
        check("the check result appears in the details", shows("Last posting check"));
        click(result, "OK");
    }
}
