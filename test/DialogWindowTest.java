import java.awt.Component;
import java.awt.KeyboardFocusManager;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import javax.swing.JButton;
import javax.swing.JList;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;

/** The dialogs of an application and the attachments section, in both themes. */
final class DialogWindowTest extends WindowTest {
    private static final String TITLE = "Java developer";

    @Override
    protected void run() throws Exception {
        var job = job(TITLE, "Alder Software", "linkedin.com", ApplicationStatus.INTERVIEWING, "Backend")
                .withFollowUp(null, "Pair programming on a small service. Prepare questions about on-call rotations.");
        job = job.withActivity(job.activity.withInterviews(List.of(new ApplicationActivity.Interview(UUID.randomUUID(),
                LocalDateTime.now().plusDays(4), 45, "Technical interview", URI.create("https://meet.example.com/x"), ""))));
        store.save(job);
        store.addAttachment(job, Files.writeString(Files.createTempDirectory("files").resolve("CV-backend.pdf"), "x"));
        store.save(job("Data engineer", "Harbor", "indeed.com", ApplicationStatus.APPLIED, "Data"));
        start();
        select(TITLE);
        dialogs("light");
        click("Dark theme");
        dialogs("dark");
        removeAttachment();
    }

    private void dialogs(String theme) throws Exception {
        interviews(theme);
        followUp(theme);
        others(theme);
        delete(theme);
        attachments(theme);
        exportCsv(theme);
    }

    private void interviews(String theme) throws Exception {
        var list = openWith("Edit interviews");
        picture(list, theme + "-interviews");
        var entry = openWith(list, "Add interview");
        click(entry, "Add interview");
        check(theme + ": an empty interview is refused", entry.isShowing());
        picture(entry, theme + "-interview-errors");
        type(entry, "Date", date(LocalDate.now().plusDays(10)));
        type(entry, "Time", "09:00");
        type(entry, "Length", "0");
        type(entry, "Round", "Final round");
        click(entry, "Add interview");
        check(theme + ": a length of zero is refused", entry.isShowing());
        type(entry, "Length", "90");
        click(entry, "Add interview");
        JList<?> interviews = find(list, JList.class);
        check(theme + ": an interview is added", !entry.isShowing() && interviews.getModel().getSize() == 2);
        click(list, "Remove");
        checkEqual(theme + ": an interview is removed", 1, interviews.getModel().getSize());
        click(list, "Cancel");
        checkEqual(theme + ": cancelling keeps the saved interviews", 1, saved(TITLE).activity.interviews().size());
    }

    private void followUp(String theme) throws Exception {
        JTextArea notes = notes();
        var dialog = open(() -> pressMouse(notes));
        checkEventually(theme + ": clicking the notes starts in the notes", () -> !dialog.isFocused()
                || KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() instanceof JTextArea);
        type(dialog, "Follow-up date", "x");
        click(dialog, "Save changes");
        check(theme + ": an invalid follow-up date is refused", dialog.isShowing());
        picture(dialog, theme + "-follow-up");
        type(dialog, "Follow-up date", "");
        click(dialog, "Save changes");
        check(theme + ": the notes are kept", !dialog.isShowing() && saved(TITLE).notes.startsWith("Pair"));
    }

    private void others(String theme) throws Exception {
        var timeline = openFrom(moreActions(), "Timeline");
        picture(timeline, theme + "-timeline");
        click(timeline, "Close");
        store.recordCheck(saved(TITLE), PostingCheck.check(JobApplication.create(URI.create(newLink()), "t", "", null, "")));
        var history = openFrom(moreActions(), "Check history");
        picture(history, theme + "-check-history");
        click(history, "Close");

        var sources = openWith("Source performance");
        picture(sources, theme + "-sources");
        type(sources, "Applied from", "bad");
        click(sources, "Apply dates");
        picture(sources, theme + "-sources-error");
        click(sources, "Close");

        var category = openFrom(moreActions(), "Change category");
        picture(category, theme + "-category");
        click(category, "Save changes");
        checkEqual(theme + ": an unchanged category is kept", "Backend", saved(TITLE).category);
        pictureOfMenu(moreActions(), theme + "-actions-menu");
        pictureOfMenu(moreFilters(), theme + "-filters-menu");
        pictureOfMenu(button("Backup and export"), theme + "-data-menu");
    }

    private void delete(String theme) throws Exception {
        var action = applications().getActionMap().get(KeyStroke.getKeyStroke("DELETE").toString());
        var question = open(() -> action.actionPerformed(null));
        JButton initial = question.getRootPane().getDefaultButton();
        checkEqual(theme + ": Enter does not delete", "Cancel", initial.getText());
        picture(question, theme + "-delete");
        on(initial::doClick);
        checkEqual(theme + ": cancelling deletes nothing", 2, store.list().size());
    }

    private void attachments(String theme) throws Exception {
        var chooser = openWith("Add file");
        picture(chooser, theme + "-add-file");
        on(chooser::dispose);
        JList<?> files = named(JList.class, "Attachments");
        on(() -> files.setSelectedIndex(0));
        picture(theme + "-attachment");
        check(theme + ": a selected file shows its actions", shows("Open") && shows("Remove"));
        check(theme + ": the actions fit inside the row",
                files.getCellBounds(0, 0).contains(button("Remove").getParent().getBounds()));
        click(openWith("Remove"), "Cancel");
        checkEqual(theme + ": cancelling keeps the file", 1, files.getModel().getSize());
        on(files::clearSelection);
        check(theme + ": the actions hide again", !shows("Open"));
    }

    private void removeAttachment() throws Exception {
        JList<?> files = named(JList.class, "Attachments");
        on(() -> files.setSelectedIndex(0));
        click(openWith("Remove"), "Remove");
        check("removing the last file shrinks the section", !files.isShowing() && !shows("Attachments") && shows("Add file"));
    }

    private void exportCsv(String theme) throws Exception {
        Path target = Files.createTempDirectory("csv").resolve("out.csv");
        var message = saveAs(openFrom(button("Backup and export"), "Export CSV"), target);
        check(theme + ": a CSV file is exported", Files.exists(target));
        picture(message, theme + "-message");
        click(message, "OK");
    }

    private static void pressMouse(Component target) {
        for (int id : new int[] {MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED}) {
            target.dispatchEvent(new MouseEvent(target, id, System.currentTimeMillis(),
                    id == MouseEvent.MOUSE_PRESSED ? InputEvent.BUTTON1_DOWN_MASK : 0, 20, 10, 1, false, MouseEvent.BUTTON1));
        }
    }
}
