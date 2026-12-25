import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.UIManager;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.basic.BasicScrollBarUI;

/** A slim scrollbar without arrow buttons. Swing creates it by name, so it must be public. */
public final class FlatScrollBarUI extends BasicScrollBarUI {
    public static ComponentUI createUI(JComponent component) {
        return new FlatScrollBarUI();
    }

    @Override protected JButton createDecreaseButton(int orientation) { return emptyButton(); }
    @Override protected JButton createIncreaseButton(int orientation) { return emptyButton(); }

    private static JButton emptyButton() {
        JButton button = new JButton();
        button.setPreferredSize(new Dimension());
        button.setMinimumSize(new Dimension());
        button.setMaximumSize(new Dimension());
        button.setFocusable(false);
        return button;
    }

    @Override protected Dimension getMinimumThumbSize() { return new Dimension(32, 32); }

    @Override
    protected void paintTrack(Graphics graphics, JComponent component, Rectangle bounds) {
        graphics.setColor(component.getBackground());
        graphics.fillRect(bounds.x, bounds.y, bounds.width, bounds.height);
    }

    @Override
    protected void paintThumb(Graphics graphics, JComponent component, Rectangle bounds) {
        if (bounds.isEmpty() || !scrollbar.isEnabled()) {
            return;
        }
        Graphics2D shape = (Graphics2D) graphics.create();
        shape.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        shape.setColor(UIManager.getColor(isDragging || isThumbRollover()
                ? "Tracker.scrollThumbActive" : "Tracker.scrollThumb"));
        int arc = Math.min(bounds.width, bounds.height) - 4;
        shape.fillRoundRect(bounds.x + 2, bounds.y + 2, bounds.width - 4, bounds.height - 4, arc, arc);
        shape.dispose();
    }
}
