import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

final class SourcePerformanceDialog {
    private SourcePerformanceDialog() {}

    static void show(Component owner, TrackerUi ui, List<JobApplication> records) {
        JTextField from = ui.input();
        JTextField through = ui.input();
        JButton apply = ui.button("Apply dates", false);
        var fromField = ui.formField("Applied from", "DD-MM-YYYY", from, null);
        var throughField = ui.formField("Applied through", "DD-MM-YYYY", through, apply);
        JPanel dates = new JPanel(new GridLayout(1, 2, 16, 0));
        dates.setOpaque(false);
        dates.add(fromField);
        dates.add(throughField);

        PerformanceTable model = new PerformanceTable();
        JTable table = new JTable(model);
        table.setAutoCreateRowSorter(true);
        table.setRowHeight(32);
        table.setShowVerticalLines(false);
        table.setIntercellSpacing(new Dimension(0, 1));
        table.setFillsViewportHeight(true);
        table.getTableHeader().setReorderingAllowed(false);
        table.getColumnModel().getColumn(0).setPreferredWidth(190);
        table.getColumnModel().getColumn(0).setCellRenderer(padded(SwingConstants.LEADING));
        table.setDefaultRenderer(Integer.class, padded(SwingConstants.TRAILING));
        table.setDefaultRenderer(SourcePerformance.Share.class, padded(SwingConstants.TRAILING));
        table.getColumnModel().getColumn(PerformanceTable.REPLY_TIME).setCellRenderer(padded(SwingConstants.TRAILING,
                value -> value == null ? "—" : days((Integer) value)));
        var header = table.getTableHeader().getDefaultRenderer();
        for (int column = 0; column < table.getColumnCount(); column++) {
            int alignment = column == 0 ? SwingConstants.LEADING : SwingConstants.TRAILING;
            table.getColumnModel().getColumn(column).setHeaderRenderer((owned, value, selected, focused, row, index) -> {
                Component cell = header.getTableCellRendererComponent(owned, value, selected, focused, row, index);
                if (cell instanceof JLabel label) {
                    label.setHorizontalAlignment(alignment);
                }
                return cell;
            });
        }
        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new Dimension(660, 245));
        JLabel overall = ui.heading(" ", 15);
        JPanel results = new JPanel(new BorderLayout(0, 10));
        results.setOpaque(false);
        results.add(overall, BorderLayout.NORTH);
        results.add(scroll, BorderLayout.CENTER);
        JLabel feedback = new JLabel();
        feedback.setFont(TrackerUi.BODY.deriveFont(13f));
        TrackerUi.style(feedback, () -> feedback.setForeground(ui.theme().muted));
        JPanel content = new JPanel(new BorderLayout(0, 12));
        content.setOpaque(false);
        content.add(dates, BorderLayout.NORTH);
        content.add(results, BorderLayout.CENTER);
        JLabel explanation = new JLabel("A reply is an interview, offer, or rejection, timed from when you changed the status.");
        explanation.setFont(TrackerUi.BODY.deriveFont(13f));
        TrackerUi.style(explanation, () -> explanation.setForeground(ui.theme().muted));
        JPanel notes = new JPanel(new GridLayout(0, 1, 0, 3));
        notes.setOpaque(false);
        notes.add(explanation);
        notes.add(feedback);
        content.add(notes, BorderLayout.SOUTH);
        TrackerDialog dialog = new TrackerDialog(owner, ui, "Source performance", content, 0);

        Runnable refresh = () -> {
            LocalDate start = date(fromField, from);
            LocalDate end = date(throughField, through);
            boolean valid = !fromField.hasError() && !throughField.hasError();
            if (valid && start != null && end != null && start.isAfter(end)) {
                fromField.setError("Enter a date on or before the end date.");
                valid = false;
            }
            if (valid) {
                model.setRows(SourcePerformance.summarize(records, start, end));
                overall.setText(describe(SourcePerformance.total(records, start, end)));
                feedback.setText(start == null && end == null
                        ? "Includes archived applications and applications without an applied date."
                        : "Includes archived applications. Only records with an applied date are counted.");
            }
            dialog.fit();
        };
        apply.addActionListener(event -> refresh.run());
        from.addActionListener(event -> refresh.run());
        through.addActionListener(event -> refresh.run());
        refresh.run();
        dialog.setDefault(dialog.add(ui.button("Close", true), dialog::close));
        dialog.show();
    }

    /** Returns text such as 12 applications, 5 replies (42%), typically after 9 days. */
    static String describe(SourcePerformance.Row total) {
        if (total.applied() == 0) {
            return "No applications to count";
        }
        return total.applied() + (total.applied() == 1 ? " application, " : " applications, ")
                + (total.replied() == 0 ? "no replies yet" : total.replied() + (total.replied() == 1 ? " reply (" : " replies (")
                        + total.replies().percent() + "%)"
                        + (total.replyDays() == null ? "" : ", typically " + (total.replyDays() == 0 ? "on the same day"
                                : "after " + days(total.replyDays()))));
    }

    private static String days(int days) {
        return days + (days == 1 ? " day" : " days");
    }

    /** Reads an optional date and shows an error on its field when it is invalid. */
    private static LocalDate date(TrackerUi.FormField field, JTextField input) {
        try {
            field.setError(null);
            return JobApplication.parseOptionalDate(input.getText());
        } catch (DateTimeParseException exception) {
            field.setError("Enter a date as DD-MM-YYYY.");
            return null;
        }
    }

    private static DefaultTableCellRenderer padded(int alignment) {
        return padded(alignment, value -> value);
    }

    @SuppressWarnings("serial")
    private static DefaultTableCellRenderer padded(int alignment, java.util.function.UnaryOperator<Object> text) {
        return new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                    boolean focused, int row, int column) {
                super.getTableCellRendererComponent(table, text.apply(value), selected, false, row, column);
                setHorizontalAlignment(alignment);
                setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));
                return this;
            }
        };
    }

    @SuppressWarnings("serial")
    private static final class PerformanceTable extends AbstractTableModel {
        static final int REPLY_TIME = 3;
        private final String[] columns = {"Source", "Applied", "Replied", "Reply time", "Interviewed", "Offered"};
        private List<SourcePerformance.Row> rows = List.of();

        void setRows(List<SourcePerformance.Row> rows) {
            this.rows = rows;
            fireTableDataChanged();
        }

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return columns.length; }
        @Override public String getColumnName(int column) { return columns[column]; }
        @Override public Class<?> getColumnClass(int column) {
            return column == 0 ? String.class : column == 2 ? SourcePerformance.Share.class : Integer.class;
        }

        @Override
        public Object getValueAt(int row, int column) {
            var result = rows.get(row);
            return switch (column) {
                case 0 -> result.source();
                case 1 -> result.applied();
                case 2 -> result.replies();
                case REPLY_TIME -> result.replyDays();
                case 4 -> result.interviewed();
                case 5 -> result.offered();
                default -> throw new IndexOutOfBoundsException(column);
            };
        }
    }
}
