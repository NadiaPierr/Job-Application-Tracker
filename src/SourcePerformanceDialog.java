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
        table.getColumnModel().getColumn(0).setPreferredWidth(230);
        table.getColumnModel().getColumn(0).setCellRenderer(padded(SwingConstants.LEADING));
        table.setDefaultRenderer(Integer.class, padded(SwingConstants.TRAILING));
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
        scroll.setPreferredSize(new Dimension(580, 245));
        JLabel feedback = new JLabel();
        feedback.setFont(TrackerUi.BODY.deriveFont(13f));
        TrackerUi.style(feedback, () -> feedback.setForeground(ui.theme().muted));
        JPanel content = new JPanel(new BorderLayout(0, 12));
        content.setOpaque(false);
        content.add(dates, BorderLayout.NORTH);
        content.add(scroll, BorderLayout.CENTER);
        content.add(feedback, BorderLayout.SOUTH);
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

    @SuppressWarnings("serial")
    private static DefaultTableCellRenderer padded(int alignment) {
        return new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                    boolean focused, int row, int column) {
                super.getTableCellRendererComponent(table, value, selected, false, row, column);
                setHorizontalAlignment(alignment);
                setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));
                return this;
            }
        };
    }

    @SuppressWarnings("serial")
    private static final class PerformanceTable extends AbstractTableModel {
        private final String[] columns = {"Source", "Applied", "Interviewed", "Offered"};
        private List<SourcePerformance.Row> rows = List.of();

        void setRows(List<SourcePerformance.Row> rows) {
            this.rows = rows;
            fireTableDataChanged();
        }

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return columns.length; }
        @Override public String getColumnName(int column) { return columns[column]; }
        @Override public Class<?> getColumnClass(int column) { return column == 0 ? String.class : Integer.class; }

        @Override
        public Object getValueAt(int row, int column) {
            var result = rows.get(row);
            return switch (column) {
                case 0 -> result.source();
                case 1 -> result.applied();
                case 2 -> result.interviewed();
                case 3 -> result.offered();
                default -> throw new IndexOutOfBoundsException(column);
            };
        }
    }
}
