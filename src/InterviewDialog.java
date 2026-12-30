import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.net.URI;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import javax.swing.*;

final class InterviewDialog {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm")
            .withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd-MM-uuuu HH:mm");

    private InterviewDialog() {}

    static String formatTime(LocalDateTime time) {
        return DATE_TIME.format(time);
    }

    private static String label(ApplicationActivity.Interview interview) {
        return formatTime(interview.scheduledAt()) + "  |  " + interview.round()
                + "  |  " + interview.minutes() + " min";
    }

    /** Returns the updated interviews, or null when the dialog is cancelled. */
    static List<ApplicationActivity.Interview> show(Component owner, TrackerUi ui,
            List<ApplicationActivity.Interview> interviews) {
        var draft = new DefaultListModel<ApplicationActivity.Interview>();
        draft.addAll(interviews);
        sort(draft);
        var selection = new JList<>(draft);
        selection.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        selection.getAccessibleContext().setAccessibleName("Interviews");
        TrackerUi.style(selection, () -> selection.setBackground(ui.theme().surface));
        var renderer = new DefaultListCellRenderer();
        selection.setCellRenderer((list, interview, index, selected, focused) -> {
            JLabel cell = (JLabel) renderer.getListCellRendererComponent(list, label(interview), index,
                    selected, focused);
            cell.setBorder(BorderFactory.createEmptyBorder(9, 10, 9, 10));
            return cell;
        });
        JScrollPane listPane = ui.outlined(new JScrollPane(selection), selection);
        listPane.setPreferredSize(new Dimension(500, 190));

        JLabel empty = new JLabel("No interviews yet.");
        empty.setFont(TrackerUi.BODY);
        TrackerUi.style(empty, () -> empty.setForeground(ui.theme().muted));
        JButton add = ui.button("Add interview", false);
        JButton edit = ui.button("Edit", false);
        JButton remove = ui.button("Remove", false);
        JButton open = ui.button("Open meeting link", false);
        JPanel content = new JPanel(new BorderLayout(0, 10));
        content.setOpaque(false);
        content.add(empty, BorderLayout.NORTH);
        content.add(listPane, BorderLayout.CENTER);
        content.add(TrackerUi.actionRow(add, edit, remove, open), BorderLayout.SOUTH);
        TrackerDialog dialog = new TrackerDialog(owner, ui, "Interviews", content, 0);

        Runnable refresh = () -> {
            var chosen = selection.getSelectedValue();
            empty.setVisible(draft.isEmpty());
            edit.setEnabled(chosen != null);
            remove.setEnabled(chosen != null);
            open.setEnabled(chosen != null && chosen.meetingLink() != null);
        };
        selection.addListSelectionListener(event -> refresh.run());
        add.addActionListener(event -> {
            var added = edit(dialog.window(), ui, null);
            if (added != null) {
                draft.addElement(added);
                sort(draft);
                selection.setSelectedValue(added, true);
            }
        });
        edit.addActionListener(event -> {
            var edited = edit(dialog.window(), ui, selection.getSelectedValue());
            if (edited != null) {
                draft.set(selection.getSelectedIndex(), edited);
                sort(draft);
                selection.setSelectedValue(edited, true);
            }
        });
        remove.addActionListener(event -> {
            int index = selection.getSelectedIndex();
            draft.remove(index);
            selection.setSelectedIndex(Math.min(index, draft.size() - 1));
            refresh.run();
        });
        open.addActionListener(event -> openLink(dialog.window(), ui, selection.getSelectedValue()));
        TrackerUi.onKey(selection, JComponent.WHEN_FOCUSED, KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0),
                remove::doClick);
        selection.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                int index = selection.locationToIndex(event.getPoint());
                if (event.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(event) && index >= 0
                        && selection.getCellBounds(index, index).contains(event.getPoint())) {
                    edit.doClick();
                }
            }
        });
        if (!draft.isEmpty()) {
            selection.setSelectedIndex(0);
        }
        refresh.run();

        boolean[] saved = {false};
        dialog.addActions("Save changes", () -> {
            saved[0] = true;
            dialog.close();
        });
        dialog.show();
        return saved[0] ? Collections.list(draft.elements()) : null;
    }

    private static void sort(DefaultListModel<ApplicationActivity.Interview> draft) {
        var sorted = Collections.list(draft.elements());
        sorted.sort(Comparator.comparing(ApplicationActivity.Interview::scheduledAt));
        draft.clear();
        draft.addAll(sorted);
    }

    private static ApplicationActivity.Interview edit(Component owner, TrackerUi ui,
            ApplicationActivity.Interview existing) {
        JTextField date = ui.input();
        JTextField time = ui.input();
        JTextField length = ui.input();
        length.setText(Integer.toString(existing == null ? ApplicationActivity.Interview.DEFAULT_MINUTES
                : existing.minutes()));
        JTextField round = ui.input();
        JTextField link = ui.input();
        if (existing != null) {
            date.setText(JobApplication.formatPostingDate(existing.scheduledAt().toLocalDate()));
            time.setText(TIME.format(existing.scheduledAt()));
            round.setText(existing.round());
            link.setText(existing.meetingLink() == null ? "" : existing.meetingLink().toString());
            link.setCaretPosition(0);
        }
        JTextArea notes = ui.textArea(existing == null ? "" : existing.notes(), 5);
        var dateField = ui.formField("Date", "DD-MM-YYYY", date, null);
        var timeField = ui.formField("Time", "24-hour, your local time", time, null);
        var lengthField = ui.formField("Length", "in minutes", length, null);
        var roundField = ui.formField("Round", "such as Phone screen", round, null);
        var linkField = ui.formField("Meeting link", "optional", link, null);
        JPanel fields = new TrackerUi.Columns(220, 16, 12, 2);
        fields.setOpaque(false);
        fields.add(dateField);
        fields.add(timeField);
        fields.add(lengthField);
        fields.add(roundField);
        JPanel details = new JPanel(new BorderLayout(0, 12));
        details.setOpaque(false);
        details.add(fields, BorderLayout.NORTH);
        details.add(linkField, BorderLayout.CENTER);
        JPanel form = new JPanel(new BorderLayout(0, 14));
        form.setOpaque(false);
        form.add(details, BorderLayout.NORTH);
        form.add(ui.formField("Preparation notes", "", ui.textAreaPane(notes), null), BorderLayout.CENTER);

        ApplicationActivity.Interview[] result = {null};
        TrackerDialog dialog = new TrackerDialog(owner, ui, existing == null ? "Add interview" : "Edit interview",
                form, 560);
        dialog.addActions(existing == null ? "Add interview" : "Update interview", () -> {
            LocalDate day = null;
            LocalTime clock = null;
            int minutes = 0;
            URI meetingLink = null;
            try {
                day = JobApplication.parsePostingDate(date.getText().strip());
                dateField.setError(null);
            } catch (DateTimeParseException exception) {
                dateField.setError("Enter a date as DD-MM-YYYY.");
            }
            try {
                clock = LocalTime.parse(time.getText().strip(), TIME);
                timeField.setError(null);
            } catch (DateTimeParseException exception) {
                timeField.setError("Enter a time such as 14:30.");
            }
            try {
                minutes = Integer.parseInt(length.getText().strip());
            } catch (NumberFormatException exception) {
                // Zero is reported below as well.
            }
            lengthField.setError(minutes < 1 || minutes > ApplicationActivity.Interview.MAX_MINUTES
                    ? "Enter the minutes, such as 45." : null);
            roundField.setError(round.getText().isBlank() ? "Enter the interview round." : null);
            try {
                meetingLink = link.getText().isBlank() ? null : JobApplication.postingLink(link.getText().strip());
                linkField.setError(null);
            } catch (IllegalArgumentException exception) {
                linkField.setError(exception.getMessage());
            }
            if (dateField.hasError() || timeField.hasError() || lengthField.hasError() || roundField.hasError() || linkField.hasError()) {
                dialog.fit();
                (dateField.hasError() ? date : timeField.hasError() ? time
                        : lengthField.hasError() ? length : roundField.hasError() ? round : link).requestFocusInWindow();
                return;
            }
            result[0] = new ApplicationActivity.Interview(existing == null ? UUID.randomUUID() : existing.id(),
                    LocalDateTime.of(day, clock), minutes, round.getText().strip(), meetingLink, notes.getText());
            dialog.close();
        });
        dialog.show();
        return result[0];
    }

    static void openLink(Component owner, TrackerUi ui, ApplicationActivity.Interview interview) {
        try {
            Desktop.getDesktop().browse(interview.meetingLink());
        } catch (IOException | UnsupportedOperationException | SecurityException exception) {
            TrackerDialog.error(owner, ui, "Interviews", "The meeting link could not be opened.");
        }
    }
}
