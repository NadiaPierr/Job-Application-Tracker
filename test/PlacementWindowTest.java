import java.awt.Component;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.util.List;
import javax.swing.JFrame;
import javax.swing.JSplitPane;

/** The remembered window size, position, list width, and order. */
final class PlacementWindowTest extends WindowTest {
    private static final Rectangle PLACE = new Rectangle(60, 40, 1100, 700);

    private JSplitPane split;

    @Override
    protected void run() throws Exception {
        store.save(job("First", "Beta", "example.com", ApplicationStatus.SAVED, ""));
        store.save(job("Second", "Alpha", "example.com", ApplicationStatus.SAVED, ""));
        open();
        checkEqual("default size", new Dimension(1240, 780), frame.getSize());
        checkEqual("default list width", 310, split.getDividerLocation());
        chooseFrom(moreFilters(), "Company A to Z");
        place(360);
        reopen();
        checkEqual("the window returns to its place", PLACE, frame.getBounds());
        checkEqual("the list width returns", 360, split.getDividerLocation());
        checkEqual("the order returns", List.of("Second", "First"), titles());

        shrink();
        check("the list gives way in the smallest window", details().getWidth() == 360
                && split.getLeftComponent().getWidth() >= 270);
        picture("smallest");
        resize(new Dimension(1240, 780));
        on(() -> split.setDividerLocation(700));
        shrink();
        check("a wide list leaves room for the details", details().getWidth() >= 360);

        place(330);
        reopen();
        maximize();
        checkEqual("the list keeps its width when maximized", 330, split.getDividerLocation());
        reopen();
        checkEventually("a maximized window returns maximized", this::maximized);
        checkEqual("with the same list width", 330, split.getDividerLocation());
        on(() -> frame.setExtendedState(JFrame.NORMAL));
        checkEventually("and still knows its normal place", () -> frame.getBounds().equals(PLACE));
    }

    private void open() throws Exception {
        start();
        split = find(frame, JSplitPane.class);
    }

    private void reopen() throws Exception {
        closeWindow();
        open();
    }

    private Component details() {
        return split.getRightComponent();
    }

    private void place(int listWidth) throws Exception {
        on(() -> frame.setBounds(PLACE));
        waitForLayout();
        on(() -> split.setDividerLocation(listWidth));
    }

    private void shrink() throws Exception {
        resize(frame.getMinimumSize());
    }

    private void resize(Dimension size) throws Exception {
        on(() -> frame.setSize(size));
        waitForLayout();
    }

    private boolean maximized() {
        return (frame.getExtendedState() & JFrame.MAXIMIZED_BOTH) == JFrame.MAXIMIZED_BOTH;
    }

    private void maximize() throws Exception {
        on(() -> frame.setExtendedState(JFrame.MAXIMIZED_BOTH));
        waitUntil("window maximized", this::maximized);
        waitForLayout();
    }

    /** Windows reports a new size in a later event. */
    private void waitForLayout() throws Exception {
        pause(400);
        on(() -> { });
    }
}
