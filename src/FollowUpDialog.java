import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.time.format.DateTimeParseException;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;

final class FollowUpDialog {
    private FollowUpDialog() {}

    /** Starts in the notes or in the date. Returns whether changes were saved. */
    static boolean show(Component owner, TrackerUi ui, ApplicationStore store, JobApplication job,
            boolean startInNotes) {
        JTextField date = ui.input();
        date.setText(job.followUpOn == null ? "" : JobApplication.formatPostingDate(job.followUpOn));
        JTextArea notes = ui.textArea(job.notes, 8);
        var dateField = ui.formField("Follow-up date", "DD-MM-YYYY, blank for none", date, null);
        JPanel form = new JPanel(new BorderLayout(0, 14));
        form.setOpaque(false);
        form.add(dateField, BorderLayout.NORTH);
        form.add(ui.formField("Notes", "", ui.textAreaPane(notes), null), BorderLayout.CENTER);
        boolean[] saved = {false};
        TrackerDialog dialog = new TrackerDialog(owner, ui, "Follow-up and notes", form, 520);
        dialog.addActions("Save changes", () -> {
            try {
                store.save(job.withFollowUp(JobApplication.parseOptionalDate(date.getText()), notes.getText()));
                saved[0] = true;
                dialog.close();
            } catch (DateTimeParseException exception) {
                dateField.setError("Enter a date as DD-MM-YYYY, or leave this blank.");
                dialog.fit();
                date.requestFocusInWindow();
            } catch (IOException exception) {
                ui.showError(dialog.window(), exception.getMessage());
            }
        });
        if (startInNotes) {
            dialog.window().addWindowListener(new WindowAdapter() {
                @Override public void windowOpened(WindowEvent event) { notes.requestFocusInWindow(); }
            });
        }
        dialog.show();
        return saved[0];
    }
}
