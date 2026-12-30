import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JTextField;

/** The Add application and Edit application window, including details fetched from a posting. */
final class FormWindowTest extends WindowTest {
    private static final int WIDTH = 620;

    private PostingServer server;

    @Override
    protected void run() throws Exception {
        server = new PostingServer();
        start();
        copiedLinks();
        locationWorkplaceAndSalary();
        width();
        review("light");
        click("Dark theme");
        review("dark");
        limitedSite();
    }

    private static JComboBox<?> workplace(JDialog form) throws Exception {
        return input(form, "Workplace", JComboBox.class);
    }

    private static Object chosenWorkplace(JDialog form) throws Exception {
        return get(workplace(form)::getSelectedItem);
    }

    private static void chooseWorkplace(JDialog form, Object value) throws Exception {
        JComboBox<?> choice = workplace(form);
        on(() -> choice.setSelectedItem(value));
    }

    private void copiedLinks() throws Exception {
        clipboard = server.link("new?id=3");
        var form = openWith("Add application");
        JTextField title = input(form, "Job title", JTextField.class);
        JTextField company = input(form, "Company", JTextField.class);
        checkEventually("a copied link is fetched", () -> title.getText().equals("Platform engineer"));
        check("fetched values show their start", title.getCaretPosition() == 0 && company.getCaretPosition() == 0);
        check("the copied link is explained", text(form, "Posting link").equals(clipboard)
                && company.getText().equals("Acme") && showsPart(form, "from the link you copied"));
        check("location, workplace, and salary are fetched", text(form, "Location").equals("Athens, Attica")
                && text(form, "Salary").startsWith("EUR 30,000") && chosenWorkplace(form) == JobTerms.Workplace.REMOTE);
        picture(form, "copied-link");
        click(form, "Save application");
        checkEqual("a copied link is saved", clipboard, saved("Platform engineer").link.toString());
        checkEqual("the location is saved", "Athens, Attica (Remote)", saved("Platform engineer").activity.terms().place());

        form = openWith("Add application");
        check("a saved link is not offered again", text(form, "Posting link").isEmpty() && showsPart(form, "Paste a link"));
        click(form, "Cancel");
        clipboard = "just text";
        form = openWith("Add application");
        check("other copied text is ignored", text(form, "Posting link").isEmpty());
        click(form, "Cancel");
        clipboard = server.link("other");
        form = openWith("Edit");
        check("editing ignores the clipboard", !text(form, "Posting link").equals(clipboard));
        click(form, "Cancel");
        clipboard = null;
    }

    private void locationWorkplaceAndSalary() throws Exception {
        var form = openWith("Edit");
        checkEqual("editing shows the workplace", JobTerms.Workplace.REMOTE, chosenWorkplace(form));
        chooseWorkplace(form, JobTerms.Workplace.HYBRID);
        type(form, "Salary", "");
        click(form, "Save changes");
        checkEqual("workplace and salary can be changed",
                new JobTerms("Athens, Attica", JobTerms.Workplace.HYBRID, ""), saved("Platform engineer").activity.terms());
        form = openWith("Edit");
        chooseWorkplace(form, "");
        click(form, "Save changes");
        check("the workplace can be cleared", saved("Platform engineer").activity.terms().workplace() == null);

        clipboard = server.link("slow");
        server.delay = 700;
        form = openWith("Add application");
        chooseWorkplace(form, JobTerms.Workplace.ON_SITE);
        type(form, "Location", "Typed");
        JTextField title = input(form, "Job title", JTextField.class);
        waitUntil("details fetched", () -> !title.getText().isEmpty());
        check("fetching keeps what was typed meanwhile", text(form, "Location").equals("Typed")
                && chosenWorkplace(form) == JobTerms.Workplace.ON_SITE);
        click(form, "Cancel");
        clipboard = null;
        server.delay = 0;
    }

    private void width() throws Exception {
        String shortLink = newLink();
        String longLink = newLink() + "?" + "position=1&refId=abcdefghijklmnop&trackingId=qrstuvwxyz&".repeat(4);
        for (String link : new String[] {null, shortLink, longLink}) {
            String name = link == null ? "no link" : link.length() + " character link";
            clipboard = link;
            var form = openWith("Add application");
            checkEqual("width with " + name, WIDTH, form.getWidth());
            if (link != null) {
                JTextField field = input(form, "Posting link", JTextField.class);
                check("start shown and all selected of " + name, get(() -> field.getScrollOffset() == 0
                        && link.equals(field.getSelectedText())));
            }
            for (String label : List.of("Job title", "Company", "Location", "Salary", "Posted on", "Applied on")) {
                type(form, label, "Long text ".repeat(25));
            }
            click(form, "Save application");
            check("width with long details, errors, and " + name, form.isShowing() && form.getWidth() == WIDTH);
            picture(form, "errors-" + (link == null ? 0 : link.length()));
            click(form, "Cancel");
        }
        clipboard = null;

        String longTitle = "Senior backend developer ".repeat(10).strip();
        store.save(JobApplication.create(URI.create("https://example.com/" + "long-path-".repeat(30)), longTitle, "", null,
                "A very long category name ".repeat(8)));
        reload();
        select(longTitle);
        var form = openWith("Edit");
        checkEqual("width when editing long values", WIDTH, form.getWidth());
        click(form, "Cancel");
        var category = openFrom(moreActions(), "Change category");
        check("a long category keeps its dialog narrow", category.getWidth() <= WIDTH);
        click(category, "Cancel");
    }

    /** Makes the window read a record that the test saved directly. */
    private void reload() throws Exception {
        var form = openWith("Edit");
        click(form, "Save changes");
    }

    private void review(String theme) throws Exception {
        String title = "My title " + theme;
        var job = JobApplication.create(URI.create(server.link(theme)), title, "My source", LocalDate.of(2026, 1, 5), "");
        store.save(job.withActivity(job.activity.withEmployer("My company", "")
                .withTerms(new JobTerms("", JobTerms.Workplace.HYBRID, "9"))));
        reload();
        select(title);
        var form = openWith("Edit");
        var review = openWith(form, "Fetch details");
        List<JCheckBox> choices = all(review, JCheckBox.class);
        checkEqual(theme + ": differences are listed", List.of("Job title", "Company", "Workplace", "Salary"),
                choices.stream().map(JCheckBox::getText).toList());
        check(theme + ": nothing is selected at first", !button(review, "Replace selected").isEnabled());
        on(choices.getFirst()::doClick);
        picture(review, theme + "-review");
        check(theme + ": a selection can be replaced", button(review, "Replace selected").isEnabled());
        click(review, "Replace selected");
        check(theme + ": only the selection is replaced", text(form, "Job title").equals("Platform engineer")
                && text(form, "Company").equals("My company") && text(form, "Salary").equals("9"));
        check(theme + ": blanks are filled and the source is kept", text(form, "Location").equals("Athens, Attica")
                && text(form, "Source").equals("My source") && showsPart(form, "Details updated"));
        picture(form, theme + "-reviewed");
        click(form, "Cancel");

        form = openWith("Edit");
        click(openWith(form, "Fetch details"), "Keep mine");
        checkEqual(theme + ": every detail can be kept", title, text(form, "Job title"));
        click(form, "Cancel");
    }

    private void limitedSite() throws Exception {
        server.status = 429;
        var form = openWith("Edit");
        click(form, "Fetch details");
        checkEventually("a limited site is explained", () -> showsPart(form, "limiting visits"));
        click(form, "Cancel");
    }
}
