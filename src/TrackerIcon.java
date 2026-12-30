import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import javax.swing.Icon;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.UIManager;

enum TrackerIcon implements Icon {
    DATA, BACKUP, RESTORE, CSV, CHART, CALENDAR, ADD, SUN, MOON, FILTER, DOCUMENT, ATTACHMENT, NOTE, BRIEFCASE, ARCHIVE, MORE, CHECK, ALERT, CHEVRON, BELL;

    @Override public int getIconWidth() { return 16; }
    @Override public int getIconHeight() { return 16; }

    @Override
    public void paintIcon(Component component, Graphics graphics, int x, int y) {
        Graphics2D icon = (Graphics2D) graphics.create();
        try {
            icon.translate(x, y);
            icon.scale(getIconWidth() / 24.0, getIconHeight() / 24.0);
            icon.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            icon.setStroke(new BasicStroke(1.9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            icon.setColor(foreground(component));
            draw(icon);
        } finally {
            icon.dispose();
        }
    }

    private static Color foreground(Component component) {
        if (component instanceof JMenuItem item && (item.isArmed() || item.isSelected())) {
            Color selected = UIManager.getColor(item instanceof JMenu
                    ? "Menu.selectionForeground" : "MenuItem.selectionForeground");
            if (selected != null) {
                return selected;
            }
        }
        return component.getForeground();
    }

    private void draw(Graphics2D icon) {
        switch (this) {
            case DATA -> {
                icon.drawOval(4, 3, 16, 5);
                icon.drawLine(4, 6, 4, 18);
                icon.drawLine(20, 6, 20, 18);
                icon.drawArc(4, 10, 16, 5, 180, 180);
                icon.drawArc(4, 15, 16, 6, 180, 180);
            }
            case BACKUP, RESTORE -> {
                if (this == BACKUP) {
                    line(icon, 12, 3, 12, 14);
                    line(icon, 8, 10, 12, 14, 16, 10);
                } else {
                    line(icon, 12, 14, 12, 3);
                    line(icon, 8, 7, 12, 3, 16, 7);
                }
                line(icon, 4, 15, 4, 20, 20, 20, 20, 15);
            }
            case CSV -> {
                icon.drawRoundRect(3, 4, 18, 16, 3, 3);
                line(icon, 3, 9, 21, 9);
                line(icon, 3, 14, 21, 14);
                line(icon, 10, 9, 10, 20);
            }
            case CHART -> {
                line(icon, 3, 3, 3, 20, 21, 20);
                line(icon, 8, 16, 8, 12);
                line(icon, 13, 16, 13, 8);
                line(icon, 18, 16, 18, 5);
            }
            case CALENDAR -> {
                icon.drawRoundRect(3, 5, 18, 16, 4, 4);
                line(icon, 7, 3, 7, 7);
                line(icon, 17, 3, 17, 7);
                line(icon, 3, 10, 21, 10);
                line(icon, 8, 15, 11, 18, 16, 13);
            }
            case ADD -> {
                line(icon, 12, 5, 12, 19);
                line(icon, 5, 12, 19, 12);
            }
            case SUN -> {
                icon.drawOval(8, 8, 8, 8);
                line(icon, 12, 2, 12, 5);
                line(icon, 12, 19, 12, 22);
                line(icon, 2, 12, 5, 12);
                line(icon, 19, 12, 22, 12);
                line(icon, 5, 5, 7, 7);
                line(icon, 17, 17, 19, 19);
                line(icon, 5, 19, 7, 17);
                line(icon, 17, 7, 19, 5);
            }
            case MOON -> {
                Path2D crescent = new Path2D.Double();
                crescent.moveTo(20, 15);
                crescent.curveTo(17, 23, 4, 22, 4, 12);
                crescent.curveTo(4, 8, 7, 4, 11, 3);
                crescent.curveTo(8, 10, 13, 17, 20, 15);
                icon.draw(crescent);
            }
            case FILTER -> {
                line(icon, 3, 6, 21, 6);
                line(icon, 6, 12, 18, 12);
                line(icon, 9, 18, 15, 18);
            }
            case DOCUMENT -> {
                line(icon, 5, 3, 14, 3, 19, 8, 19, 21, 5, 21, 5, 3);
                line(icon, 14, 3, 14, 8, 19, 8);
                line(icon, 8, 12, 16, 12);
                line(icon, 8, 16, 16, 16);
            }
            case BRIEFCASE -> {
                icon.drawRoundRect(3, 8, 18, 12, 3, 3);
                line(icon, 9, 8, 9, 4, 15, 4, 15, 8);
                line(icon, 3, 13, 21, 13);
            }
            case ARCHIVE -> {
                icon.drawRect(3, 4, 18, 5);
                line(icon, 5, 9, 5, 20, 19, 20, 19, 9);
                line(icon, 10, 13, 14, 13);
            }
            case MORE -> {
                icon.fillOval(3, 10, 4, 4);
                icon.fillOval(10, 10, 4, 4);
                icon.fillOval(17, 10, 4, 4);
            }
            case CHEVRON -> line(icon, 6, 10, 12, 16, 18, 10);
            case BELL -> {
                Path2D bell = new Path2D.Double();
                bell.moveTo(4, 17);
                bell.curveTo(6, 15, 6, 13, 6, 10);
                bell.curveTo(6, 1, 18, 1, 18, 10);
                bell.curveTo(18, 13, 18, 15, 20, 17);
                bell.closePath();
                icon.draw(bell);
                line(icon, 10, 21, 14, 21);
            }
            case CHECK -> line(icon, 5, 12, 10, 17, 19, 7);
            case ALERT -> {
                icon.drawOval(3, 3, 18, 18);
                line(icon, 12, 7, 12, 13);
                line(icon, 12, 17, 12, 17);
            }
            case NOTE -> {
                line(icon, 4, 6, 20, 6);
                line(icon, 4, 12, 20, 12);
                line(icon, 4, 18, 13, 18);
            }
            case ATTACHMENT -> {
                Path2D clip = new Path2D.Double();
                clip.moveTo(9, 12);
                clip.lineTo(15, 6);
                clip.curveTo(18, 3, 22, 7, 19, 10);
                clip.lineTo(10, 19);
                clip.curveTo(6, 23, 1, 18, 5, 14);
                clip.lineTo(14, 5);
                icon.draw(clip);
            }
        }
    }

    private static void line(Graphics2D icon, int... points) {
        Path2D path = new Path2D.Double();
        path.moveTo(points[0], points[1]);
        for (int index = 2; index < points.length; index += 2) {
            path.lineTo(points[index], points[index + 1]);
        }
        icon.draw(path);
    }
}
