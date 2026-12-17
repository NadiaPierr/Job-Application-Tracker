import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javax.swing.*;

final class InterviewDialog {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm")
            .withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd-MM-uuuu HH:mm");

    private InterviewDialog() {}

    static String label(ApplicationActivity.Interview interview) {
        return DATE_TIME.format(interview.scheduledAt()) + "  |  " + interview.round();
    }

    static List<ApplicationActivity.Interview> show(Component owner,
            List<ApplicationActivity.Interview> interviews) {
        var draft = new ArrayList<>(interviews);
        var selection = new JList<String>();
        selection.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        var listPane = new JScrollPane(selection);
        listPane.setPreferredSize(new Dimension(485, 210));
        Object[] actions = {"Add", "Edit", "Remove", "Open meeting link", "Save changes", "Cancel"};
        int selected = 0;
        while (true) {
            draft.sort(Comparator.comparing(ApplicationActivity.Interview::scheduledAt));
            selection.setListData(draft.stream().map(InterviewDialog::label).toArray(String[]::new));
            if (!draft.isEmpty()) {
                selection.setSelectedIndex(Math.min(selected, draft.size() - 1));
            }
            int choice = JOptionPane.showOptionDialog(owner, listPane, "Interviews",
                    JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, actions, actions[0]);
            selected = Math.max(0, selection.getSelectedIndex());
            if (choice == 4) {
                return draft;
            }
            if (choice == 5 || choice == JOptionPane.CLOSED_OPTION) {
                return null;
            }
            if (choice == 0) {
                var interview = edit(owner, null);
                if (interview != null) {
                    draft.add(interview);
                    draft.sort(Comparator.comparing(ApplicationActivity.Interview::scheduledAt));
                    selected = draft.indexOf(interview);
                }
                continue;
            }
            if (draft.isEmpty()) {
                JOptionPane.showMessageDialog(owner, "Add an interview first.");
                continue;
            }
            var interview = draft.get(selected);
            switch (choice) {
                case 1 -> {
                    var edited = edit(owner, interview);
                    if (edited != null) {
                        draft.set(selected, edited);
                        draft.sort(Comparator.comparing(ApplicationActivity.Interview::scheduledAt));
                        selected = draft.indexOf(edited);
                    }
                }
                case 2 -> draft.remove(selected);
                case 3 -> openLink(owner, interview);
                default -> throw new IllegalStateException("Unexpected interview action");
            }
        }
    }

    private static ApplicationActivity.Interview edit(Component owner, ApplicationActivity.Interview existing) {
        var date = new JTextField(existing == null ? "" : JobApplication.formatPostingDate(existing.scheduledAt().toLocalDate()), 24);
        var time = new JTextField(existing == null ? "" : TIME.format(existing.scheduledAt()));
        var round = new JTextField(existing == null ? "" : existing.round());
        var link = new JTextField(existing == null || existing.meetingLink() == null ? "" : existing.meetingLink().toString());
        var notes = new JTextArea(existing == null ? "" : existing.notes(), 5, 28);
        notes.setLineWrap(true);
        notes.setWrapStyleWord(true);
        var fields = new JPanel(new GridLayout(0, 2, 8, 8));
        addField(fields, "Date (DD-MM-YYYY)", date);
        addField(fields, "Time (HH:mm, local time)", time);
        addField(fields, "Round", round);
        addField(fields, "Meeting link (optional)", link);
        var notesPanel = new JPanel(new BorderLayout(0, 4));
        var notesLabel = new JLabel("Preparation notes");
        notesLabel.setLabelFor(notes);
        notesPanel.add(notesLabel, BorderLayout.NORTH);
        notesPanel.add(new JScrollPane(notes), BorderLayout.CENTER);
        var form = new JPanel(new BorderLayout(0, 12));
        form.add(fields, BorderLayout.NORTH);
        form.add(notesPanel, BorderLayout.CENTER);
        while (JOptionPane.showConfirmDialog(owner, form, existing == null ? "Add interview" : "Edit interview",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            try {
                var dateTime = LocalDateTime.of(JobApplication.parsePostingDate(date.getText().strip()),
                        LocalTime.parse(time.getText().strip(), TIME));
                String name = round.getText().strip();
                if (name.isEmpty()) {
                    throw new IllegalArgumentException("Enter the interview round.");
                }
                var meetingLink = link.getText().isBlank() ? null : JobApplication.postingLink(link.getText().strip());
                return new ApplicationActivity.Interview(dateTime, name, meetingLink, notes.getText());
            } catch (DateTimeParseException exception) {
                error(owner, "Enter a valid date and a 24-hour time such as 14:30.");
            } catch (IllegalArgumentException exception) {
                error(owner, exception.getMessage());
            }
        }
        return null;
    }

    private static void addField(JPanel fields, String caption, JTextField input) {
        JLabel label = new JLabel(caption);
        label.setLabelFor(input);
        fields.add(label);
        fields.add(input);
    }

    private static void openLink(Component owner, ApplicationActivity.Interview interview) {
        if (interview.meetingLink() == null) {
            error(owner, "This interview has no meeting link.");
            return;
        }
        try {
            Desktop.getDesktop().browse(interview.meetingLink());
        } catch (IOException | UnsupportedOperationException | SecurityException exception) {
            error(owner, "The meeting link could not be opened.");
        }
    }

    private static void error(Component owner, String message) {
        JOptionPane.showMessageDialog(owner, message, "Interviews", JOptionPane.ERROR_MESSAGE);
    }
}
