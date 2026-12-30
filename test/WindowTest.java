import java.awt.Component;
import java.awt.Container;
import java.awt.Frame;
import java.awt.Window;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.prefs.Preferences;
import javax.imageio.ImageIO;
import javax.swing.*;

/**
 * Finds and operates components by their visible text or label.
 * Every helper works from the test's thread and waits until Swing has handled its action.
 */
abstract class WindowTest {
    static final String PASSED = "PASSED";
    static final String FAILED = "FAILED";
    private static final int TIMEOUT_SECONDS = 10;
    private static final int LIMIT_SECONDS = 180;
    /** Nothing listens here, so tests never contact a website. */
    private static final String CLOSED_PORT = "http://127.0.0.1:9/";
    private static final AtomicInteger LINKS = new AtomicInteger();

    interface Action {
        void run() throws Exception;
    }

    /** Records notifications instead of showing them. */
    static final class FakeTray implements Tray {
        final List<String> sent = new java.util.concurrent.CopyOnWriteArrayList<>();
        volatile Runnable open;
        volatile Runnable exit;
        volatile boolean installed;

        @Override
        public boolean install(Runnable open, Runnable exit) {
            this.open = open;
            this.exit = exit;
            installed = true;
            return true;
        }

        @Override public void remove() { installed = false; }
        @Override public void notify(String title, String text) { sent.add(title + ": " + text); }
    }

    protected final FakeTray tray = new FakeTray();
    protected ApplicationStore store;
    protected JFrame frame;
    /** The text the app finds on the clipboard. */
    protected volatile String clipboard;
    private Path pictures;
    private int passed;
    private int failed;

    protected abstract void run() throws Exception;

    final void execute(Path folder) throws Exception {
        if (!MemoryPreferences.active()) {
            throw new IllegalStateException("Window tests must not use the real preferences.");
        }
        pictures = folder;
        Thread.ofPlatform().daemon().start(() -> {
            pause(LIMIT_SECONDS * 1000);
            System.out.println("The test took longer than " + LIMIT_SECONDS + " seconds.");
            Runtime.getRuntime().halt(1);
        });
        Thread.setDefaultUncaughtExceptionHandler((thread, failure) -> fail(failure));
        store = new ApplicationStore(Files.createTempDirectory("records").resolve("data"));
        try {
            run();
        } catch (Exception | AssertionError failure) {
            fail(failure);
        }
        finish();
        System.exit(0);
    }

    private void fail(Throwable failure) {
        failure.printStackTrace(System.out);
        failed++;
        finish();
        Runtime.getRuntime().halt(1);
    }

    private void finish() {
        System.out.println(failed == 0 ? PASSED + " " + passed + " checks" : FAILED + " " + failed + " checks");
        System.out.flush();
    }

    // Checks

    protected final void check(String name, boolean condition) {
        if (condition) {
            passed++;
        } else {
            failed++;
        }
        System.out.println((condition ? "ok   " : "FAIL ") + name);
    }

    protected final void checkEqual(String name, Object expected, Object actual) {
        check(name + (expected.equals(actual) ? "" : ": expected " + expected + " but was " + actual),
                expected.equals(actual));
    }

    /** Checks something that becomes true after a short time. */
    protected final void checkEventually(String name, Callable<Boolean> condition) throws Exception {
        check(name, becomes(condition));
    }

    protected final void waitUntil(String name, Callable<Boolean> condition) throws Exception {
        if (!becomes(condition)) {
            throw new AssertionError("Timed out waiting: " + name);
        }
    }

    private static boolean becomes(Callable<Boolean> condition) throws Exception {
        long end = System.nanoTime() + TIMEOUT_SECONDS * 1_000_000_000L;
        while (!get(condition)) {
            if (System.nanoTime() > end) {
                return false;
            }
            pause(20);
        }
        return true;
    }

    /** Passes when the action ends the app. This has to be the last step of a test. */
    protected final void checkExits(String name, Action action) throws Exception {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            check(name, true);
            finish();
        }));
        on(action);
        pause(TIMEOUT_SECONDS * 1000);
        System.out.println("FAIL " + name);
        Runtime.getRuntime().halt(1);
    }

    // Swing's thread

    protected static void pause(int milliseconds) {
        try {
            Thread.sleep(milliseconds);
        } catch (InterruptedException exception) {
            throw new IllegalStateException(exception);
        }
    }

    protected static void on(Action action) throws Exception {
        get(() -> {
            action.run();
            return null;
        });
        if (!SwingUtilities.isEventDispatchThread()) {
            // Closing a dialog continues the code that opened it in later events.
            for (int turn = 0; turn < 4; turn++) {
                SwingUtilities.invokeAndWait(() -> { });
            }
        }
    }

    protected static <T> T get(Callable<T> query) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) {
            return query.call();
        }
        var result = new AtomicReference<T>();
        var failure = new AtomicReference<Exception>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                result.set(query.call());
            } catch (Exception exception) {
                failure.set(exception);
            }
        });
        if (failure.get() != null) {
            throw failure.get();
        }
        return result.get();
    }

    // The main window

    protected final void start() throws Exception {
        SwingUtilities.invokeAndWait(() -> new TrackerWindow(store, () -> clipboard, tray).show());
        frame = (JFrame) Arrays.stream(Frame.getFrames()).filter(Component::isShowing).findFirst().orElseThrow();
        pause(400);
        on(() -> { });
    }

    /** Closes the window as a user would, but without ending the test. */
    protected final void closeWindow() throws Exception {
        Preferences.userRoot().node("JobApplicationTracker").putBoolean("keepRunning", true);
        pressClose();
        waitUntil("window hidden", () -> !frame.isVisible());
        on(frame::dispose);
    }

    protected final void pressClose() throws Exception {
        on(() -> frame.dispatchEvent(new WindowEvent(frame, WindowEvent.WINDOW_CLOSING)));
    }

    @SuppressWarnings("unchecked")
    protected final JList<JobApplication> applications() throws Exception {
        return (JList<JobApplication>) named(JList.class, "Applications");
    }

    protected final List<String> titles() throws Exception {
        var model = applications().getModel();
        return get(() -> {
            List<String> titles = new ArrayList<>();
            for (int index = 0; index < model.getSize(); index++) {
                titles.add(model.getElementAt(index).title);
            }
            return titles;
        });
    }

    protected final String selectedTitle() throws Exception {
        var list = applications();
        return get(() -> list.getSelectedValue().title);
    }

    protected final void select(String title) throws Exception {
        int index = titles().indexOf(title);
        if (index < 0) {
            throw new NoSuchElementException("No application named " + title);
        }
        var list = applications();
        on(() -> list.setSelectedIndex(index));
    }

    protected final JTextArea notes() throws Exception {
        return named(JTextArea.class, "Notes");
    }

    /** The menu with the less common actions of the selected application. */
    protected final JButton moreActions() throws Exception {
        return withTooltip("More actions");
    }

    protected final JButton statusButton() throws Exception {
        return withTooltip("Change status");
    }

    protected final AbstractButton moreFilters() throws Exception {
        return find(frame, AbstractButton.class, button -> startsWith(button.getText(), "More filters"));
    }

    private JButton withTooltip(String text) throws Exception {
        return find(frame, JButton.class, button -> text.equals(button.getToolTipText()));
    }

    protected final <T extends JComponent> T named(Class<T> type, String accessibleName) throws Exception {
        return find(frame, type, value -> accessibleName.equals(value.getAccessibleContext().getAccessibleName()));
    }

    // Records

    protected static JobApplication job(String title, String company, String source, ApplicationStatus status,
                                        String category) {
        var job = JobApplication.create(URI.create(CLOSED_PORT + LINKS.incrementAndGet()), title, source,
                LocalDate.now().minusDays(23), category).withStatus(status);
        return job.withActivity(job.activity.withEmployer(company, "Priya N."));
    }

    protected static String newLink() {
        return CLOSED_PORT + LINKS.incrementAndGet();
    }

    protected final JobApplication saved(String title) throws IOException {
        return store.list().stream().filter(job -> job.title.equals(title)).findFirst().orElseThrow();
    }

    protected static String date(LocalDate value) {
        return JobApplication.formatPostingDate(value);
    }

    // Components

    protected static <T extends Component> List<T> all(Container root, Class<T> type) throws Exception {
        return get(() -> {
            List<T> found = new ArrayList<>();
            // Skip dialogs and menus that belong to a window.
            collect(root instanceof RootPaneContainer window ? window.getContentPane() : root, type, found);
            return found;
        });
    }

    private static <T extends Component> void collect(Component component, Class<T> type, List<T> found) {
        if (type.isInstance(component)) {
            found.add(type.cast(component));
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                collect(child, type, found);
            }
        }
    }

    protected static <T extends Component> T find(Container root, Class<T> type, Predicate<T> condition) throws Exception {
        List<T> components = all(root, type);
        return get(() -> components.stream().filter(condition).findFirst()
                .orElseThrow(() -> new NoSuchElementException("No matching " + type.getSimpleName())));
    }

    protected static <T extends Component> T find(Container root, Class<T> type) throws Exception {
        return find(root, type, component -> true);
    }

    protected static AbstractButton button(Container root, String text) throws Exception {
        try {
            return find(root, AbstractButton.class, button -> text.equals(button.getText()));
        } catch (NoSuchElementException exception) {
            throw new NoSuchElementException("No button named " + text);
        }
    }

    protected final AbstractButton button(String text) throws Exception {
        return button(frame, text);
    }

    /** Clicks a button that does not open a dialog. */
    protected static void click(Container root, String text) throws Exception {
        on(button(root, text)::doClick);
    }

    protected final void click(String text) throws Exception {
        click(frame, text);
    }

    /** The field below a label in a form. */
    protected static <T extends Component> T input(Container root, String label, Class<T> type) throws Exception {
        try {
            return type.cast(find(root, JLabel.class,
                    value -> label.equals(value.getText()) && type.isInstance(value.getLabelFor())).getLabelFor());
        } catch (NoSuchElementException exception) {
            throw new NoSuchElementException("No field labelled " + label);
        }
    }

    protected static String text(Container root, String label) throws Exception {
        JTextField field = input(root, label, JTextField.class);
        return get(field::getText);
    }

    protected static void type(Container root, String label, String text) throws Exception {
        JTextField field = input(root, label, JTextField.class);
        on(() -> field.setText(text));
    }

    protected static boolean shows(Container root, String text) throws Exception {
        return anyText(root, text::equals);
    }

    protected final boolean shows(String text) throws Exception {
        return shows(frame, text);
    }

    protected static boolean showsPart(Container root, String text) throws Exception {
        return anyText(root, value -> value.contains(text));
    }

    /** Looks at buttons, labels, and messages, but not at text that can be edited. */
    private static boolean anyText(Container root, Predicate<String> condition) throws Exception {
        List<JComponent> components = all(root, JComponent.class);
        return get(() -> components.stream().filter(Component::isShowing).map(component -> switch (component) {
            case AbstractButton button -> button.getText();
            case JLabel label -> label.getText();
            case JTextArea area when !area.isEditable() -> area.getText();
            default -> null;
        }).anyMatch(text -> text != null && condition.test(text)));
    }

    protected static boolean startsWith(String text, String start) {
        return text != null && text.startsWith(start);
    }

    // Dialogs and menus

    /** Runs an action that opens a dialog and returns the dialog. */
    protected static JDialog open(Action action) throws Exception {
        Set<JDialog> before = dialogs();
        SwingUtilities.invokeLater(() -> {
            try {
                action.run();
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
        });
        return awaitDialog(dialog -> !before.contains(dialog));
    }

    protected final JDialog openWith(String button) throws Exception {
        return open(button(button)::doClick);
    }

    protected static JDialog openWith(Container root, String button) throws Exception {
        return open(button(root, button)::doClick);
    }

    protected interface DialogCondition {
        boolean test(JDialog dialog) throws Exception;
    }

    protected static JDialog awaitDialog(DialogCondition condition) throws Exception {
        var found = new AtomicReference<JDialog>();
        boolean opened = becomes(() -> {
            for (JDialog dialog : dialogs()) {
                if (condition.test(dialog)) {
                    found.set(dialog);
                    return true;
                }
            }
            return false;
        });
        if (!opened) {
            throw new AssertionError("No dialog opened.");
        }
        pause(60);
        on(() -> { });
        return found.get();
    }

    private static Set<JDialog> dialogs() throws Exception {
        return get(() -> {
            Set<JDialog> dialogs = new HashSet<>();
            for (Window window : Window.getWindows()) {
                if (window instanceof JDialog dialog && dialog.isShowing()) {
                    dialogs.add(dialog);
                }
            }
            return dialogs;
        });
    }

    /** Saves in a file chooser and returns the message that follows. */
    protected static JDialog saveAs(JDialog dialog, Path target) throws Exception {
        JFileChooser chooser = find(dialog, JFileChooser.class);
        SwingUtilities.invokeLater(() -> {
            chooser.setSelectedFile(target.toFile());
            chooser.approveSelection();
        });
        return awaitDialog(other -> other != dialog && shows(other, "OK"));
    }

    protected final void chooseFrom(AbstractButton opener, String item) throws Exception {
        on(menuItem(opener, item)::doClick);
    }

    protected final JDialog openFrom(AbstractButton opener, String item) throws Exception {
        return open(menuItem(opener, item)::doClick);
    }

    private static JMenuItem menuItem(AbstractButton opener, String text) throws Exception {
        return withMenu(opener, menu -> {
            for (Component component : menu.getComponents()) {
                if (component instanceof JMenuItem item && text.equals(item.getText())) {
                    return item;
                }
            }
            throw new NoSuchElementException("No menu item named " + text);
        });
    }

    protected final void pictureOfMenu(AbstractButton opener, String name) throws Exception {
        withMenu(opener, menu -> {
            save(menu, name);
            return null;
        });
    }

    private interface MenuQuery<T> {
        T read(JPopupMenu menu) throws Exception;
    }

    /** Opens and closes the menu in one step, because it also closes when another window becomes active. */
    private static <T> T withMenu(AbstractButton opener, MenuQuery<T> query) throws Exception {
        return get(() -> {
            opener.doClick();
            var manager = MenuSelectionManager.defaultManager();
            try {
                for (MenuElement element : manager.getSelectedPath()) {
                    if (element instanceof JPopupMenu menu) {
                        return query.read(menu);
                    }
                }
                throw new NoSuchElementException("No menu opened.");
            } finally {
                manager.clearSelectedPath();
            }
        });
    }

    // Pictures

    protected final void picture(String name) throws Exception {
        picture(frame, name);
    }

    protected final void picture(Window window, String name) throws Exception {
        on(() -> {
            window.validate();
            save(window, name);
        });
    }

    private void save(Component component, String name) throws IOException {
        var image = new BufferedImage(component.getWidth(), component.getHeight(), BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        component.paint(graphics);
        graphics.dispose();
        ImageIO.write(image, "png", pictures.resolve(name + ".png").toFile());
    }
}
