import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.Window;
import java.awt.event.KeyEvent;
import javax.swing.*;

/** A modal dialog with themed content and a row of buttons. */
final class TrackerDialog {
    private static final int MESSAGE_WIDTH = 420;
    private final TrackerUi ui;
    private final JDialog dialog;
    private final JPanel buttons = new TrackerUi.Wrap(8);
    private final int minimumWidth;

    TrackerDialog(Component owner, TrackerUi ui, String title, JComponent content, int minimumWidth) {
        this.ui = ui;
        this.minimumWidth = minimumWidth;
        Window window = owner instanceof Window direct ? direct : SwingUtilities.getWindowAncestor(owner);
        dialog = new JDialog(window, title, Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        TrackerUi.onKey(dialog.getRootPane(), JComponent.WHEN_IN_FOCUSED_WINDOW,
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), () -> {
                    if (dialog.getDefaultCloseOperation() == WindowConstants.DISPOSE_ON_CLOSE) {
                        close();
                    }
                });
        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        footer.add(buttons, BorderLayout.EAST);
        JPanel body = new JPanel(new BorderLayout(0, 18));
        TrackerUi.style(body, () -> body.setBackground(ui.theme().surface));
        body.setBorder(BorderFactory.createEmptyBorder(20, 22, 20, 22));
        body.add(content, BorderLayout.CENTER);
        body.add(footer, BorderLayout.SOUTH);
        dialog.setContentPane(body);
        dialog.setResizable(false);
    }

    /** Adds a button to the end of the row. */
    JButton add(JButton button, Runnable action) {
        button.addActionListener(event -> action.run());
        buttons.add(button);
        return button;
    }

    /** Adds Cancel and a main action that Enter also runs. */
    void addActions(String label, Runnable action) {
        add(ui.button("Cancel", false), this::close);
        setDefault(add(ui.button(label, true), action));
    }

    void setDefault(JButton button) {
        dialog.getRootPane().setDefaultButton(button);
    }

    /** Hides the buttons and keeps the dialog open until it is closed from code. */
    void preventClosing() {
        dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        buttons.getParent().setVisible(false);
    }

    JDialog window() {
        return dialog;
    }

    /** Shows the dialog and waits until it closes. */
    void show() {
        fit();
        dialog.setLocationRelativeTo(dialog.getOwner());
        dialog.setVisible(true);
    }

    void close() {
        dialog.dispose();
    }

    /** Resizes the dialog, such as when an error message appears. */
    void fit() {
        dialog.pack();
        if (dialog.getWidth() < minimumWidth) {
            dialog.setSize(minimumWidth, dialog.getHeight());
        }
        dialog.validate();
    }

    static void message(Component owner, TrackerUi ui, String title, String text) {
        showMessage(owner, ui, title, text, false);
    }

    static void error(Component owner, TrackerUi ui, String title, String text) {
        showMessage(owner, ui, title, text, true);
    }

    private static void showMessage(Component owner, TrackerUi ui, String title, String text, boolean error) {
        TrackerDialog dialog = withText(owner, ui, title, text, error);
        dialog.setDefault(dialog.add(ui.button("OK", true), dialog::close));
        dialog.show();
    }

    /** Returns whether the action was confirmed. Enter cancels a destructive action. */
    static boolean confirm(Component owner, TrackerUi ui, String title, String text, String action,
                           boolean destructive) {
        boolean[] confirmed = {false};
        TrackerDialog dialog = withText(owner, ui, title, text, destructive);
        JButton cancel = dialog.add(ui.button("Cancel", false), dialog::close);
        JButton accept = dialog.add(destructive ? ui.dangerButton(action) : ui.button(action, true), () -> {
            confirmed[0] = true;
            dialog.close();
        });
        dialog.setDefault(destructive ? cancel : accept);
        dialog.show();
        return confirmed[0];
    }

    static TrackerDialog withText(Component owner, TrackerUi ui, String title, String text, boolean alert) {
        JPanel content = new JPanel(new BorderLayout(12, 0));
        content.setOpaque(false);
        if (alert) {
            JLabel icon = new JLabel(TrackerIcon.ALERT);
            icon.setVerticalAlignment(SwingConstants.TOP);
            icon.setBorder(BorderFactory.createEmptyBorder(1, 0, 0, 0));
            TrackerUi.style(icon, () -> icon.setForeground(ui.theme().error));
            content.add(icon, BorderLayout.WEST);
        }
        content.add(ui.text(text, MESSAGE_WIDTH), BorderLayout.CENTER);
        TrackerDialog dialog = new TrackerDialog(owner, ui, title, content, 320);
        dialog.dialog.getAccessibleContext().setAccessibleDescription(text);
        return dialog;
    }

    /** Wraps rows in a scroll pane that grows with its content up to a maximum height. */
    static JScrollPane scroll(TrackerUi ui, JComponent rows, int width, int maximumHeight) {
        TrackerUi.ScrollColumn column = new TrackerUi.ScrollColumn();
        column.add(rows, BorderLayout.NORTH);
        JScrollPane pane = ui.scroll(column);
        pane.setPreferredSize(new Dimension(width,
                Math.min(maximumHeight, rows.getPreferredSize().height)));
        return pane;
    }
}
