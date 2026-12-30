import java.awt.BasicStroke;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.UIManager;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.basic.BasicComboBoxUI;

/** A flat drop-down with a plain arrow. Swing creates it by name, so it must be public. */
public final class FlatComboBoxUI extends BasicComboBoxUI {
    private static final int VALUE_INDENT = 8;

    public static ComponentUI createUI(JComponent component) {
        return new FlatComboBoxUI();
    }

    @Override
    protected JButton createArrowButton() {
        return new ArrowButton();
    }

    @Override
    protected void configureEditor() {
        super.configureEditor();
        if (editor instanceof JComponent field) {
            field.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 6));
        }
    }

    @Override
    public void paintCurrentValueBackground(Graphics graphics, Rectangle bounds, boolean focused) {
        graphics.setColor(comboBox.getBackground());
        graphics.fillRect(bounds.x, bounds.y, bounds.width, bounds.height);
    }

    // Indents the value of a box that cannot be typed in, to line up with text fields.
    @Override
    public void paintCurrentValue(Graphics graphics, Rectangle bounds, boolean focused) {
        if (focused && !isPopupVisible(comboBox)) {
            graphics.setColor(listBox.getSelectionBackground());
            graphics.fillRect(bounds.x, bounds.y, bounds.width, bounds.height);
        }
        super.paintCurrentValue(graphics, new Rectangle(bounds.x + VALUE_INDENT, bounds.y,
                bounds.width - VALUE_INDENT, bounds.height), focused);
    }

    @SuppressWarnings("serial")
    private static final class ArrowButton extends JButton {
        ArrowButton() {
            setBorder(BorderFactory.createEmptyBorder());
            setContentAreaFilled(false);
            setFocusable(false);
        }

        @Override public Dimension getPreferredSize() { return new Dimension(28, 28); }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D arrow = (Graphics2D) graphics.create();
            arrow.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            arrow.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            arrow.setColor(UIManager.getColor("ComboBox.foreground"));
            int x = getWidth() / 2;
            int y = getHeight() / 2;
            arrow.drawPolyline(new int[] {x - 4, x, x + 4}, new int[] {y - 2, y + 2, y - 2}, 3);
            arrow.dispose();
        }
    }
}
