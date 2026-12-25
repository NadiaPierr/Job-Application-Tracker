import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import javax.swing.*;

/** Shows follow-ups and interviews grouped by when they are due. */
@SuppressWarnings("serial")
final class AgendaPanel extends JPanel {
    interface Actions {
        void open(JobApplication job);
        void markDone(JobApplication job);
        void changeDate(JobApplication job);
        void openMeeting(ApplicationActivity.Interview interview);
        void editInterviews(JobApplication job);
    }

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private final TrackerUi ui;
    private final Actions actions;
    private final JLabel summary = new JLabel();
    private final JPanel groups = new JPanel();

    AgendaPanel(TrackerUi ui, Actions actions) {
        super(new BorderLayout());
        this.ui = ui;
        this.actions = actions;
        setOpaque(false);
        JPanel header = new JPanel(new BorderLayout(0, 3));
        header.setOpaque(false);
        header.add(ui.heading("Agenda", 22), BorderLayout.NORTH);
        summary.setFont(TrackerUi.BODY);
        TrackerUi.style(summary, () -> summary.setForeground(ui.theme().muted));
        header.add(summary, BorderLayout.CENTER);

        groups.setOpaque(false);
        groups.setLayout(new BoxLayout(groups, BoxLayout.Y_AXIS));
        groups.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 10));
        TrackerUi.ScrollColumn column = new TrackerUi.ScrollColumn();
        column.add(groups, BorderLayout.NORTH);
        JPanel card = ui.card(18);
        card.add(header, BorderLayout.NORTH);
        card.add(ui.scroll(column), BorderLayout.CENTER);
        add(card, BorderLayout.CENTER);
    }

    void refresh(List<JobApplication> records, LocalDateTime now) {
        var entries = Agenda.entries(records, now);
        String due = DueSummary.describe(records, now);
        summary.setText(entries.isEmpty() ? "No follow-ups or upcoming interviews."
                : due.isEmpty() ? "Nothing due in the next 7 days." : due);
        groups.removeAll();
        for (Agenda.Group group : Agenda.Group.values()) {
            var matching = entries.stream().filter(entry -> entry.group(now.toLocalDate()) == group).toList();
            if (matching.isEmpty()) {
                continue;
            }
            JPanel section = new JPanel(new BorderLayout(0, 8));
            section.setOpaque(false);
            section.setBorder(BorderFactory.createEmptyBorder(8, 0, 14, 0));
            section.add(ui.heading(group.toString(), 15), BorderLayout.NORTH);
            JPanel rows = new JPanel();
            rows.setOpaque(false);
            rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
            matching.forEach(entry -> rows.add(row(entry, now.toLocalDate())));
            section.add(rows, BorderLayout.CENTER);
            groups.add(section);
        }
        groups.revalidate();
        groups.repaint();
    }

    private JPanel row(Agenda.Entry entry, LocalDate today) {
        JobApplication job = entry.job();
        LocalDate date = entry.time().toLocalDate();
        boolean followUp = entry.interview() == null;
        boolean due = followUp && !date.isAfter(today);

        JLabel day = ui.heading(JobApplication.formatPostingDate(date), 14);
        String relative = NextStep.relativeDay(today, date);
        JLabel when = note(followUp ? relative : TIME.format(entry.time()) + ", " + relative, due);
        JPanel dates = new JPanel(new BorderLayout(0, 2));
        dates.setOpaque(false);
        dates.add(day, BorderLayout.NORTH);
        dates.add(when, BorderLayout.CENTER);
        dates.setPreferredSize(new Dimension(130, dates.getPreferredSize().height));

        JButton title = ui.linkButton(job.title);
        title.setToolTipText(job.title);
        title.addActionListener(event -> actions.open(job));
        String company = job.activity.company().isEmpty() ? "" : job.activity.company() + "  |  ";
        JPanel text = new JPanel(new BorderLayout(0, 2));
        text.setOpaque(false);
        text.add(title, BorderLayout.NORTH);
        text.add(note(company + (followUp ? "Follow-up" : entry.interview().round()), false), BorderLayout.CENTER);

        JButton primary = null;
        JButton secondary = ui.button(followUp ? "Change date" : "Edit interviews", false);
        if (followUp) {
            primary = ui.button("Mark done", false);
            primary.addActionListener(event -> actions.markDone(job));
            secondary.addActionListener(event -> actions.changeDate(job));
        } else {
            if (entry.interview().meetingLink() != null) {
                primary = ui.button("Open meeting link", false);
                primary.addActionListener(event -> actions.openMeeting(entry.interview()));
            }
            secondary.addActionListener(event -> actions.editInterviews(job));
        }
        JPanel buttons = primary == null ? TrackerUi.actionRow(secondary) : TrackerUi.actionRow(primary, secondary);

        JPanel row = new JPanel(new BorderLayout(14, 0));
        row.setOpaque(false);
        TrackerUi.style(row, () -> row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, ui.theme().border),
                BorderFactory.createEmptyBorder(10, 0, 10, 0))));
        row.add(dates, BorderLayout.WEST);
        row.add(text, BorderLayout.CENTER);
        row.add(buttons, BorderLayout.EAST);
        return row;
    }

    private JLabel note(String text, boolean due) {
        JLabel label = new JLabel(text);
        label.setFont(TrackerUi.BODY.deriveFont(due ? Font.BOLD : Font.PLAIN, 13f));
        TrackerUi.style(label, () -> label.setForeground(due ? ui.theme().warning : ui.theme().muted));
        return label;
    }
}
