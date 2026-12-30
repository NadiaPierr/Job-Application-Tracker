import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.KeyboardFocusManager;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import javax.swing.*;

/** Shared Swing components that follow the selected theme. */
final class TrackerUi {
    static final Font BODY = new Font(Font.SANS_SERIF, Font.PLAIN, 14);
    private static final String THEME_STYLE = "tracker.themeStyle";
    private TrackerTheme theme;

    TrackerUi(TrackerTheme theme) {
        this.theme = theme;
        theme.install();
    }

    TrackerTheme theme() {
        return theme;
    }

    void changeTheme(TrackerTheme updated, JFrame frame) {
        theme = updated;
        theme.install();
        SwingUtilities.updateComponentTreeUI(frame);
        refreshTheme(frame);
        frame.repaint();
    }

    void showError(Component owner, String message) {
        TrackerDialog.error(owner, this, "Job Application Tracker", message);
    }

    static JPanel actionRow(JButton... actions) {
        JPanel row = new Wrap(8);
        for (JButton action : actions) {
            row.add(action);
        }
        return row;
    }

    static void style(JComponent component, Runnable appearance) {
        component.putClientProperty(THEME_STYLE, appearance);
        appearance.run();
    }

    private static void refreshTheme(Component component) {
        if (component instanceof JComponent swing
                && swing.getClientProperty(THEME_STYLE) instanceof Runnable appearance) {
            appearance.run();
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                refreshTheme(child);
            }
        }
    }

    JTextField readOnlyField() {
        JTextField field = new JTextField();
        field.setEditable(false);
        field.setFont(BODY);
        return field;
    }

    /** Lets the panel behind the component receive dropped files. Text fields and lists refuse them. */
    static void passDrops(JComponent component) {
        component.setDropTarget(null);
    }

    /** A caption above its value, for showing details in columns. */
    JPanel detailField(String text, JTextField value) {
        JPanel field = new JPanel(new BorderLayout());
        field.setOpaque(false);
        JLabel label = new JLabel(text);
        label.setLabelFor(value);
        label.setFont(BODY.deriveFont(12f));
        style(label, () -> label.setForeground(theme.muted));
        value.setBorder(BorderFactory.createEmptyBorder(1, 0, 3, 0));
        style(value, () -> {
            value.setBackground(theme.surface);
            value.setForeground(theme.ink);
            passDrops(value);
        });
        field.add(label, BorderLayout.NORTH);
        field.add(value, BorderLayout.CENTER);
        return field;
    }

    /** Read-only text that wraps at the given width. */
    JTextArea text(String value, int width) {
        JTextArea text = new JTextArea(value);
        text.setFont(BODY);
        text.setEditable(false);
        text.setFocusable(false);
        text.setOpaque(false);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setBorder(BorderFactory.createEmptyBorder());
        style(text, () -> text.setForeground(theme.ink));
        // Text wraps only once it has a width, so measure it at its final one.
        text.setSize(width, Short.MAX_VALUE);
        text.setPreferredSize(new Dimension(width, text.getPreferredSize().height));
        return text;
    }

    JTextArea textArea(String value, int rows) {
        JTextArea area = new JTextArea(value, rows, 30);
        area.setFont(BODY);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setCaretPosition(0);
        area.setBorder(BorderFactory.createEmptyBorder(7, 9, 7, 9));
        // Tab moves to the next field, as it does everywhere else in a form.
        area.setFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS, null);
        area.setFocusTraversalKeys(KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS, null);
        style(area, () -> {
            area.setBackground(theme.surface);
            area.setForeground(theme.ink);
            area.setCaretColor(theme.ink);
        });
        return area;
    }

    JScrollPane textAreaPane(JTextArea area) {
        return outlined(new JScrollPane(area, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER), area);
    }

    /** Gives a scroll pane the same outline as a text field, following the focus of its content. */
    JScrollPane outlined(JScrollPane pane, JComponent content) {
        followFocus(content, pane, () -> pane.setBorder(
                BorderFactory.createLineBorder(content.hasFocus() ? theme.accent : theme.muted, 1, true)));
        return pane;
    }

    private static void followFocus(JComponent focused, JComponent styled, Runnable appearance) {
        style(styled, appearance);
        focused.addFocusListener(new FocusListener() {
            @Override public void focusGained(FocusEvent event) { appearance.run(); }
            @Override public void focusLost(FocusEvent event) { appearance.run(); }
        });
    }

    JLabel heading(String text, int size) {
        JLabel label = new JLabel(text);
        style(label, () -> label.setForeground(theme.ink));
        label.setFont(BODY.deriveFont(Font.BOLD, (float) size));
        return label;
    }

    JPanel card(int padding) {
        JPanel panel = new JPanel(new BorderLayout(0, 12));
        style(panel, () -> {
            panel.setBackground(theme.surface);
            panel.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(theme.border),
                    BorderFactory.createEmptyBorder(padding, padding, padding, padding)));
        });
        return panel;
    }

    JScrollPane listPane(JList<?> list) {
        JScrollPane pane = new JScrollPane(list);
        pane.setBorder(BorderFactory.createEmptyBorder());
        style(pane, () -> pane.getViewport().setBackground(theme.surface));
        return pane;
    }

    @SuppressWarnings("serial")
    static void onKey(JComponent component, int condition, KeyStroke key, Runnable action) {
        component.getInputMap(condition).put(key, key.toString());
        component.getActionMap().put(key.toString(), new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { action.run(); }
        });
    }

    JButton button(String label, boolean primary) {
        return new ActionButton(label, primary ? theme.primaryButton : null);
    }

    JButton dangerButton(String label) {
        return new ActionButton(label, new Color(0xA8261C));
    }

    /** A text field with a themed border that shows focus. */
    JTextField input() {
        // A set number of columns keeps long text, such as a link, from widening the window.
        JTextField field = new JTextField(12);
        field.setFont(BODY);
        followFocus(field, field, () -> {
            field.setBackground(theme.surface);
            field.setForeground(theme.ink);
            field.setCaretColor(theme.ink);
            field.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(field.hasFocus() ? theme.accent : theme.muted, 1, true),
                    BorderFactory.createEmptyBorder(7, 9, 7, 9)));
        });
        return field;
    }

    FormField formField(String caption, String hint, JComponent input, JButton action) {
        return new FormField(caption, hint, input, action);
    }

    JScrollPane scroll(ScrollColumn column) {
        JScrollPane pane = new JScrollPane(column);
        pane.setBorder(BorderFactory.createEmptyBorder());
        pane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        style(pane, () -> pane.getViewport().setBackground(theme.surface));
        pane.getVerticalScrollBar().setUnitIncrement(18);
        return pane;
    }

    /** A button that looks like a link and is underlined while it has focus. */
    @SuppressWarnings("serial")
    JCheckBox checkBox(String text) {
        JCheckBox box = new JCheckBox(text, new BoxIcon());
        box.setFont(BODY.deriveFont(Font.BOLD));
        box.setOpaque(false);
        box.setBorder(BorderFactory.createEmptyBorder());
        box.setIconTextGap(8);
        box.setFocusPainted(false);
        style(box, () -> box.setForeground(theme.ink));
        return box;
    }

    private final class BoxIcon implements Icon {
        @Override public int getIconWidth() { return 18; }
        @Override public int getIconHeight() { return 18; }

        @Override
        public void paintIcon(Component component, Graphics graphics, int x, int y) {
            boolean selected = ((JCheckBox) component).isSelected();
            Graphics2D box = smooth(graphics);
            box.translate(x, y);
            box.setColor(selected ? theme.accent : theme.surface);
            box.fillRoundRect(2, 2, 13, 13, 4, 4);
            box.setColor(selected || component.isFocusOwner() ? theme.accent : theme.muted);
            box.drawRoundRect(2, 2, 13, 13, 4, 4);
            if (component.isFocusOwner()) {
                box.drawRoundRect(0, 0, 17, 17, 6, 6);
            }
            if (selected) {
                box.setColor(theme.surface);
                box.setStroke(new java.awt.BasicStroke(1.8f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
                box.drawPolyline(new int[] {5, 8, 12}, new int[] {9, 12, 6}, 3);
            }
            box.dispose();
        }
    }

    JButton linkButton(String text) {
        JButton button = new JButton(text) {
            @Override
            protected void paintComponent(Graphics graphics) {
                super.paintComponent(graphics);
                if (hasFocus()) {
                    var metrics = graphics.getFontMetrics(getFont());
                    int start = getIcon() == null ? 0 : getIcon().getIconWidth() + getIconTextGap();
                    int width = Math.min(metrics.stringWidth(getText()), getWidth() - start);
                    graphics.setColor(getForeground());
                    graphics.fillRect(start, getHeight() - 2, width, 2);
                }
            }
        };
        button.setFocusPainted(false);
        button.setFont(BODY.deriveFont(Font.BOLD));
        button.setHorizontalAlignment(SwingConstants.LEADING);
        button.setContentAreaFilled(false);
        button.setBorder(BorderFactory.createEmptyBorder());
        button.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        style(button, () -> button.setForeground(theme.accent));
        return button;
    }

    NavigationButton navigationButton(String text, TrackerIcon icon) {
        return new NavigationButton(text, icon);
    }

    JToggleButton chip(String text) {
        return new Chip(text);
    }

    /** Shows a menu below its button. Swing moves it when it would leave the screen. */
    static void showMenu(JPopupMenu menu, JButton button) {
        menu.show(button, 0, button.getHeight() + 2);
    }

    /** A label with a rounded, status-colored background. */
    @SuppressWarnings("serial")
    final class StatusLabel extends JLabel {
        private Color fill;

        StatusLabel() {
            setFont(BODY.deriveFont(Font.BOLD, 12f));
            setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
        }

        void show(ApplicationStatus status) {
            setText(status.toString());
            fill = theme.statusSurface(status);
            setForeground(theme.statusInk(status));
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D shape = smooth(graphics);
            shape.setColor(fill);
            shape.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
            shape.dispose();
            super.paintComponent(graphics);
        }
    }

    /** A caption, input, and message that appears when the value is invalid. */
    @SuppressWarnings("serial")
    final class FormField extends JPanel {
        private final JComponent input;
        private final JLabel error = new JLabel();

        FormField(String caption, String hint, JComponent input, JButton action) {
            super(new BorderLayout(0, 4));
            // Describe the text area itself rather than its scroll pane.
            this.input = input instanceof JScrollPane pane ? (JComponent) pane.getViewport().getView() : input;
            setOpaque(false);
            JLabel label = heading(caption, 13);
            label.setLabelFor(this.input);
            JLabel note = new JLabel(hint);
            note.setFont(BODY.deriveFont(12f));
            style(note, () -> note.setForeground(theme.muted));
            JPanel top = new JPanel(new BorderLayout(8, 0));
            top.setOpaque(false);
            top.add(label, BorderLayout.WEST);
            top.add(note, BorderLayout.CENTER);
            JPanel row = new JPanel(new BorderLayout(8, 0));
            row.setOpaque(false);
            row.add(input, BorderLayout.CENTER);
            if (action != null) {
                row.add(action, BorderLayout.EAST);
            }
            error.setFont(BODY.deriveFont(12f));
            style(error, () -> error.setForeground(theme.error));
            error.setVisible(false);
            JPanel body = new JPanel(new BorderLayout(0, 4));
            body.setOpaque(false);
            body.add(row, BorderLayout.NORTH);
            body.add(error, BorderLayout.CENTER);
            add(top, BorderLayout.NORTH);
            add(body, BorderLayout.CENTER);
        }

        /** Shows a message, or clears it when null. */
        void setError(String message) {
            error.setText(message);
            error.setVisible(message != null);
            input.getAccessibleContext().setAccessibleDescription(message);
        }

        boolean hasError() {
            return error.isVisible();
        }
    }

    /** Places visible components in rows, wrapping to the available width. */
    @SuppressWarnings("serial")
    static final class Wrap extends JPanel {
        private final int gap;

        Wrap(int gap) {
            super(null);
            this.gap = gap;
            setOpaque(false);
        }

        /** Returns the size used within the width, moving the components there when asked to. */
        private Dimension arrange(int available, boolean place) {
            int x = 0;
            int y = 0;
            int rowHeight = 0;
            int widest = 0;
            for (Component child : getComponents()) {
                if (!child.isVisible()) {
                    continue;
                }
                Dimension size = child.getPreferredSize();
                if (x > 0 && x + size.width > available) {
                    x = 0;
                    y += rowHeight + gap;
                    rowHeight = 0;
                }
                if (place) {
                    child.setBounds(x, y, Math.min(size.width, available), size.height);
                }
                widest = Math.max(widest, x + size.width);
                x += size.width + gap;
                rowHeight = Math.max(rowHeight, size.height);
            }
            return new Dimension(widest, y + rowHeight);
        }

        @Override public void doLayout() { arrange(getWidth(), true); }

        @Override
        public Dimension getPreferredSize() {
            Dimension single = arrange(Integer.MAX_VALUE, false);
            return getWidth() == 0 ? single
                    : new Dimension(single.width, arrange(getWidth(), false).height);
        }

        @Override public Dimension getMinimumSize() { return new Dimension(0, getPreferredSize().height); }

        @Override
        public void setBounds(int x, int y, int width, int height) {
            boolean changed = width != getWidth();
            super.setBounds(x, y, width, height);
            if (changed) {
                // The new width can change the number of rows after the current layout pass.
                SwingUtilities.invokeLater(this::revalidate);
            }
        }
    }

    /** A light fill that sets a control apart on any background. */
    private Color tint(boolean active) {
        return new Color(theme.ink.getRed(), theme.ink.getGreen(), theme.ink.getBlue(), active ? 40 : 18);
    }

    private static Graphics2D smooth(Graphics graphics) {
        Graphics2D shape = (Graphics2D) graphics.create();
        shape.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        return shape;
    }

    @SuppressWarnings("serial")
    private final class Chip extends JToggleButton {
        Chip(String text) {
            super(text);
            setFont(BODY.deriveFont(Font.BOLD, 12f));
            setContentAreaFilled(false);
            setFocusPainted(false);
            setRolloverEnabled(true);
            setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));
            style(this, this::recolor);
            addItemListener(event -> recolor());
        }

        // The measured text can be slightly narrower than the drawn text.
        @Override
        public Dimension getPreferredSize() {
            Dimension size = super.getPreferredSize();
            return new Dimension(size.width + 4, size.height);
        }

        private void recolor() {
            setForeground(isSelected() ? theme.accent : theme.muted);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D shape = smooth(graphics);
            int arc = getHeight() - 1;
            shape.setColor(isSelected() ? theme.selected : tint(getModel().isRollover()));
            shape.fillRoundRect(0, 0, getWidth() - 1, arc, arc, arc);
            shape.setColor(theme.accent);
            if (isSelected() || hasFocus()) {
                shape.drawRoundRect(0, 0, getWidth() - 1, arc, arc, arc);
            }
            if (hasFocus()) {
                shape.drawRoundRect(2, 2, getWidth() - 5, arc - 4, arc - 4, arc - 4);
            }
            shape.dispose();
            super.paintComponent(graphics);
        }
    }

    /** A sidebar entry that can be marked as the current page and show a count. */
    @SuppressWarnings("serial")
    final class NavigationButton extends JButton {
        private boolean current;
        private String badge = "";

        NavigationButton(String text, TrackerIcon icon) {
            super(text, icon);
            setHorizontalAlignment(SwingConstants.LEADING);
            setIconTextGap(10);
            setContentAreaFilled(false);
            setFocusPainted(false);
            setRolloverEnabled(true);
            setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
            setAlignmentX(LEFT_ALIGNMENT);
            setFont(BODY);
            style(this, () -> setForeground(theme.ink));
        }

        void setCurrent(boolean current) {
            this.current = current;
            setFont(current ? BODY.deriveFont(Font.BOLD) : BODY);
            getAccessibleContext().setAccessibleDescription(current ? "Current page" : null);
            repaint();
        }

        void setBadge(long count, String description) {
            badge = count == 0 ? "" : Long.toString(count);
            getAccessibleContext().setAccessibleName(getText() + (description.isEmpty() ? "" : ", " + description));
            repaint();
        }

        @Override public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D shape = smooth(graphics);
            if (current || getModel().isRollover()) {
                shape.setColor(theme.selected);
                shape.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
            }
            if (hasFocus()) {
                shape.setColor(theme.accent);
                shape.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 10, 10);
            }
            if (!badge.isEmpty()) {
                shape.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                        RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                shape.setFont(BODY.deriveFont(Font.BOLD, 12f));
                var metrics = shape.getFontMetrics();
                int width = Math.max(22, metrics.stringWidth(badge) + 14);
                int x = getWidth() - width - 8;
                int y = (getHeight() - 20) / 2;
                shape.setColor(theme.warningSurface);
                shape.fillRoundRect(x, y, width, 20, 20, 20);
                shape.setColor(theme.warning);
                shape.drawString(badge, x + (width - metrics.stringWidth(badge)) / 2,
                        y + (20 - metrics.getHeight()) / 2 + metrics.getAscent());
            }
            shape.dispose();
            super.paintComponent(graphics);
        }
    }

    @SuppressWarnings("serial")
    static final class ScrollColumn extends JPanel implements Scrollable {
        ScrollColumn() {
            super(new BorderLayout());
            setOpaque(false);
        }

        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) { return 18; }
        @Override public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
            return Math.max(18, visible.height - 18);
        }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    /** Lays out equal columns, using fewer when the panel is too narrow for all of them. */
    @SuppressWarnings("serial")
    static final class Columns extends JPanel {
        private final int[] counts;
        private final int minimumWidth;

        /** Takes the column counts to try from widest to narrowest. The last always applies. */
        Columns(int minimumWidth, int horizontalGap, int verticalGap, int... counts) {
            super(new GridLayout(0, counts[0], horizontalGap, verticalGap));
            this.minimumWidth = minimumWidth;
            this.counts = counts;
        }

        @Override
        public void setBounds(int x, int y, int width, int height) {
            GridLayout grid = (GridLayout) getLayout();
            int columns = counts[counts.length - 1];
            for (int count : counts) {
                if (width >= count * minimumWidth) {
                    columns = count;
                    break;
                }
            }
            if (width > 0 && columns != grid.getColumns()) {
                grid.setColumns(columns);
                // The new row count changes the preferred height after the current layout pass.
                SwingUtilities.invokeLater(this::revalidate);
            }
            super.setBounds(x, y, width, height);
        }

        @Override public Dimension getMinimumSize() { return new Dimension(0, super.getMinimumSize().height); }
    }

    /** Shows the current status in its color and opens the choices. */
    @SuppressWarnings("serial")
    final class StatusButton extends JButton {
        private ApplicationStatus status = ApplicationStatus.SAVED;

        StatusButton() {
            setFont(BODY.deriveFont(Font.BOLD, 13f));
            setIcon(TrackerIcon.CHEVRON);
            setHorizontalTextPosition(SwingConstants.LEADING);
            setIconTextGap(6);
            setContentAreaFilled(false);
            setFocusPainted(false);
            setRolloverEnabled(true);
            setBorder(BorderFactory.createEmptyBorder(6, 13, 6, 10));
            setToolTipText("Change status");
            style(this, this::recolor);
        }

        void show(ApplicationStatus updated) {
            status = updated;
            setText(updated.toString());
            getAccessibleContext().setAccessibleName("Status: " + updated + ". Change status");
            recolor();
        }

        private void recolor() {
            setForeground(theme.statusInk(status));
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D shape = smooth(graphics);
            int height = getHeight() - 1;
            shape.setColor(theme.statusSurface(status));
            shape.fillRoundRect(0, 0, getWidth() - 1, height, height, height);
            shape.setColor(hasFocus() ? theme.accent
                    : getModel().isRollover() ? theme.muted : theme.border);
            shape.drawRoundRect(0, 0, getWidth() - 1, height, height, height);
            if (hasFocus()) {
                shape.setColor(getForeground());
                shape.drawRoundRect(2, 2, getWidth() - 5, height - 4, height - 4, height - 4);
            }
            shape.dispose();
            super.paintComponent(graphics);
        }
    }

    @SuppressWarnings("serial")
    private final class ActionButton extends JButton {
        /** The fill color, or null for a plain button. */
        private final Color accentFill;

        ActionButton(String label, Color accentFill) {
            super(label);
            this.accentFill = accentFill;
            setFont(BODY.deriveFont(Font.BOLD));
            style(this, () -> setForeground(accentFill != null ? Color.WHITE : theme.ink));
            setContentAreaFilled(false);
            setFocusPainted(false);
            setRolloverEnabled(true);
            setBorder(BorderFactory.createEmptyBorder(7, 12, 7, 12));
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D shape = (Graphics2D) graphics.create();
            shape.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            boolean primary = accentFill != null;
            boolean active = isEnabled() && (getModel().isRollover() || getModel().isPressed());
            Color fill = primary && isEnabled() ? (active ? accentFill.darker() : accentFill) : tint(active);
            shape.setColor(fill);
            shape.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
            if (hasFocus()) {
                shape.setColor(primary ? Color.WHITE : theme.accent);
                shape.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 10, 10);
            }
            shape.dispose();
            super.paintComponent(graphics);
        }
    }
}
