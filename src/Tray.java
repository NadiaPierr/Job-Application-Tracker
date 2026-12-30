import java.awt.AWTException;
import java.awt.Image;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.TrayIcon;

/** The app's icon in the notification area, which also shows Windows notifications. */
interface Tray {
    /** Returns whether the icon is shown. */
    boolean install(Runnable open, Runnable exit);

    void remove();

    void notify(String title, String text);

    /** Returns null when the system has no notification area. */
    static Tray system() {
        return SystemTray.isSupported() ? new Desktop() : null;
    }

    final class Desktop implements Tray {
        private TrayIcon icon;

        @Override
        public boolean install(Runnable open, Runnable exit) {
            if (icon != null) {
                return true;
            }
            MenuItem openItem = new MenuItem("Open Job Application Tracker");
            openItem.addActionListener(event -> open.run());
            MenuItem exitItem = new MenuItem("Exit");
            exitItem.addActionListener(event -> exit.run());
            PopupMenu menu = new PopupMenu();
            menu.add(openItem);
            menu.addSeparator();
            menu.add(exitItem);
            int width = SystemTray.getSystemTray().getTrayIconSize().width;
            Image image = AppIcon.images().stream().filter(candidate -> candidate.getWidth(null) >= width)
                    .findFirst().orElse(AppIcon.images().getLast());
            TrayIcon added = new TrayIcon(image, "Job Application Tracker", menu);
            added.setImageAutoSize(true);
            // Runs after a double click on the icon and after a click on a notification.
            added.addActionListener(event -> open.run());
            try {
                SystemTray.getSystemTray().add(added);
                icon = added;
                return true;
            } catch (AWTException exception) {
                return false;
            }
        }

        @Override
        public void remove() {
            if (icon != null) {
                SystemTray.getSystemTray().remove(icon);
                icon = null;
            }
        }

        @Override
        public void notify(String title, String text) {
            if (icon != null) {
                icon.displayMessage(title, text, TrayIcon.MessageType.NONE);
            }
        }
    }
}
