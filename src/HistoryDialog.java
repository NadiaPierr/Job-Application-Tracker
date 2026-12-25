import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import javax.swing.*;

final class HistoryDialog {
    private static final int WIDTH = 500;
    private static final int TIME_WIDTH = 130;

    private HistoryDialog() {}

    static void showTimeline(Component owner, TrackerUi ui, JobApplication job) {
        var changes = job.activity.statusChanges();
        String current = job.status.toString();
        JPanel rows = rows();
        if (changes.isEmpty()) {
            rows.add(ui.text("No status dates recorded yet.", WIDTH - 20));
        } else {
            long days = Math.max(0, Duration.between(changes.getLast().time(), Instant.now()).toDays());
            current += " for " + (days == 0 ? "less than one day" : days + (days == 1 ? " day" : " days"));
            for (var change : changes.reversed()) {
                String transition = change.from() == change.to() ? change.to().toString()
                        : change.from() + " → " + change.to();
                rows.add(row(ui, change.time(), transition, ""));
            }
        }
        show(owner, ui, "Status timeline", current, rows);
    }

    static void showChecks(Component owner, TrackerUi ui, ApplicationStore store, JobApplication job) {
        try {
            var checks = store.checkHistory(job);
            JPanel rows = rows();
            for (var check : checks.reversed()) {
                rows.add(row(ui, check.checkedAt(), check.result().summary(), check.result().explanation()));
            }
            if (checks.isEmpty()) {
                rows.add(ui.text("This posting has not been checked yet.", WIDTH - 20));
            }
            show(owner, ui, "Posting check history", job.title, rows);
        } catch (IOException exception) {
            ui.showError(owner, exception.getMessage());
        }
    }

    private static JPanel rows() {
        JPanel rows = new JPanel();
        rows.setOpaque(false);
        rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
        return rows;
    }

    private static JPanel row(TrackerUi ui, Instant time, String heading, String detail) {
        JLabel when = new JLabel(formatTime(time));
        when.setFont(TrackerUi.BODY);
        when.setVerticalAlignment(SwingConstants.TOP);
        when.setPreferredSize(new Dimension(TIME_WIDTH, when.getPreferredSize().height));
        TrackerUi.style(when, () -> when.setForeground(ui.theme().muted));
        JPanel text = new JPanel(new BorderLayout(0, 2));
        text.setOpaque(false);
        text.add(ui.heading(heading, 14), BorderLayout.NORTH);
        if (!detail.isBlank()) {
            text.add(ui.text(detail, WIDTH - TIME_WIDTH - 40), BorderLayout.CENTER);
        }
        JPanel row = new JPanel(new BorderLayout(10, 0));
        row.setOpaque(false);
        TrackerUi.style(row, () -> row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, ui.theme().border),
                BorderFactory.createEmptyBorder(9, 0, 9, 0))));
        row.add(when, BorderLayout.WEST);
        row.add(text, BorderLayout.CENTER);
        return row;
    }

    private static void show(Component owner, TrackerUi ui, String title, String heading, JPanel rows) {
        JPanel content = new JPanel(new BorderLayout(0, 12));
        content.setOpaque(false);
        JLabel label = ui.heading(heading, 16);
        label.setPreferredSize(new Dimension(WIDTH, label.getPreferredSize().height));
        content.add(label, BorderLayout.NORTH);
        content.add(TrackerDialog.scroll(ui, rows, WIDTH, 340), BorderLayout.CENTER);
        TrackerDialog dialog = new TrackerDialog(owner, ui, title, content, 0);
        dialog.setDefault(dialog.add(ui.button("Close", true), dialog::close));
        dialog.show();
    }

    static String formatTime(Instant instant) {
        return DateTimeFormatter.ofPattern("dd-MM-uuuu HH:mm").withZone(ZoneId.systemDefault())
                .format(instant);
    }
}
