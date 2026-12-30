import java.awt.Dimension;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;
import javax.swing.JFrame;
import javax.swing.JSplitPane;

/** Remembers the window size, position, and list width between sessions. */
final class WindowPlacement {
    private static final int TITLE_HEIGHT = 30;
    /** Windows places snapped windows slightly outside the screen because of their invisible borders. */
    private static final int BORDER = 10;

    private WindowPlacement() {}

    static void save(Preferences preferences, JFrame frame, JSplitPane split) {
        preferences.putInt("listWidth", split.getDividerLocation());
        int state = frame.getExtendedState();
        if ((state & JFrame.ICONIFIED) != 0) {
            return;
        }
        boolean maximized = (state & JFrame.MAXIMIZED_BOTH) != 0;
        preferences.putBoolean("windowMaximized", maximized);
        // Keep the earlier size so that leaving full size has something to return to.
        if (!maximized) {
            preferences.putInt("windowX", frame.getX());
            preferences.putInt("windowY", frame.getY());
            preferences.putInt("windowWidth", frame.getWidth());
            preferences.putInt("windowHeight", frame.getHeight());
        }
    }

    /** Leaves the current size and position in place when nothing usable was saved. */
    static void restore(Preferences preferences, JFrame frame, JSplitPane split) {
        int listWidth = preferences.getInt("listWidth", 0);
        if (listWidth > 0) {
            split.setDividerLocation(listWidth);
        }
        Rectangle saved = new Rectangle(preferences.getInt("windowX", 0), preferences.getInt("windowY", 0),
                preferences.getInt("windowWidth", 0), preferences.getInt("windowHeight", 0));
        Rectangle placed = fit(saved, screens(), frame.getMinimumSize());
        if (placed != null) {
            frame.setBounds(placed);
        }
        if (preferences.getBoolean("windowMaximized", false)) {
            frame.setExtendedState(JFrame.MAXIMIZED_BOTH);
        }
    }

    private static List<Rectangle> screens() {
        List<Rectangle> screens = new ArrayList<>();
        for (GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
            var configuration = device.getDefaultConfiguration();
            Rectangle bounds = configuration.getBounds();
            Insets taskbar = Toolkit.getDefaultToolkit().getScreenInsets(configuration);
            screens.add(new Rectangle(bounds.x + taskbar.left, bounds.y + taskbar.top,
                    bounds.width - taskbar.left - taskbar.right, bounds.height - taskbar.top - taskbar.bottom));
        }
        return screens;
    }

    /** Returns bounds with a reachable title bar, or null when the window would be on no screen. */
    static Rectangle fit(Rectangle saved, List<Rectangle> screens, Dimension minimum) {
        if (saved.isEmpty()) {
            return null;
        }
        Rectangle screen = null;
        long largest = 0;
        for (Rectangle candidate : screens) {
            Rectangle shared = candidate.intersection(saved);
            long area = shared.isEmpty() ? 0 : (long) shared.width * shared.height;
            if (area > largest) {
                largest = area;
                screen = candidate;
            }
        }
        if (screen == null) {
            return null;
        }
        int width = Math.max(minimum.width, Math.min(saved.width, screen.width + 2 * BORDER));
        int height = Math.max(minimum.height, Math.min(saved.height, screen.height + 2 * BORDER));
        Rectangle title = new Rectangle(saved.x, saved.y, width, TITLE_HEIGHT).intersection(screen);
        if (saved.y >= screen.y - BORDER && title.height >= TITLE_HEIGHT - BORDER && title.width >= width / 3) {
            return new Rectangle(saved.x, saved.y, width, height);
        }
        return new Rectangle(Math.max(screen.x, Math.min(saved.x, screen.x + screen.width - width)),
                Math.max(screen.y, Math.min(saved.y, screen.y + screen.height - height)), width, height);
    }
}
