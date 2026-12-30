import java.awt.BorderLayout;
import java.awt.Component;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;

/** Shows where a posting differs from the saved details and lets the user choose what to replace. */
final class FetchReview {
    private static final int WIDTH = 500;

    record Change(String label, String current, String fetched, Runnable replace) {}

    private FetchReview() {}

    /** Replaces the chosen details and returns how many there were. */
    static int show(Component owner, TrackerUi ui, List<Change> changes) {
        JPanel rows = new JPanel();
        rows.setOpaque(false);
        rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
        List<JCheckBox> choices = new ArrayList<>();
        for (Change change : changes) {
            JCheckBox choice = ui.checkBox(change.label());
            choice.getAccessibleContext().setAccessibleDescription(
                    "Yours: " + change.current() + ". Posting: " + change.fetched());
            choices.add(choice);
            JPanel values = new JPanel(new BorderLayout(0, 2));
            values.setOpaque(false);
            values.setBorder(BorderFactory.createEmptyBorder(0, 26, 0, 0));
            values.add(ui.text("Yours: " + change.current(), WIDTH - 50), BorderLayout.NORTH);
            values.add(ui.text("Posting: " + change.fetched(), WIDTH - 50), BorderLayout.CENTER);
            JPanel row = new JPanel(new BorderLayout(0, 4));
            row.setOpaque(false);
            TrackerUi.style(row, () -> row.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(1, 0, 0, 0, ui.theme().border),
                    BorderFactory.createEmptyBorder(9, 0, 9, 8))));
            row.add(choice, BorderLayout.NORTH);
            row.add(values, BorderLayout.CENTER);
            rows.add(row);
        }
        JPanel content = new JPanel(new BorderLayout(0, 12));
        content.setOpaque(false);
        content.add(ui.text("The posting differs from your details. Select what to replace.", WIDTH), BorderLayout.NORTH);
        content.add(TrackerDialog.scroll(ui, rows, WIDTH, 400), BorderLayout.CENTER);

        int[] replaced = {0};
        TrackerDialog dialog = new TrackerDialog(owner, ui, "Review fetched details", content, 0);
        dialog.add(ui.button("Keep mine", false), dialog::close);
        JButton replace = dialog.add(ui.button("Replace selected", true), () -> {
            for (int index = 0; index < changes.size(); index++) {
                if (choices.get(index).isSelected()) {
                    changes.get(index).replace().run();
                    replaced[0]++;
                }
            }
            dialog.close();
        });
        replace.setEnabled(false);
        choices.forEach(choice -> choice.addItemListener(event ->
                replace.setEnabled(choices.stream().anyMatch(JCheckBox::isSelected))));
        dialog.setDefault(replace);
        dialog.show();
        return replaced[0];
    }
}
