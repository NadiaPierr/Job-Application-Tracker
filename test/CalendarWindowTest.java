import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import javax.swing.JDialog;
import javax.swing.JFileChooser;

/** Exporting interviews and follow-ups as a calendar file. */
final class CalendarWindowTest extends WindowTest {
    @Override
    protected void run() throws Exception {
        var job = job("Java developer", "Alder", "example.com", ApplicationStatus.INTERVIEWING, "");
        store.save(job);
        start();
        var message = export();
        check("nothing upcoming is explained", showsPart(message, "There are no upcoming"));
        picture(message, "empty");
        click(message, "OK");

        store.save(job.withFollowUp(LocalDate.now().plusDays(2), "").withActivity(job.activity.withInterviews(List.of(
                new ApplicationActivity.Interview(UUID.randomUUID(), LocalDateTime.now().plusDays(3).withNano(0), 45,
                        "Phone screen", URI.create("https://meet.example.com/x"), "")))));
        // Saving the form reads the records again.
        var form = openWith("Add application");
        type(form, "Posting link", newLink());
        click(form, "Save application");
        Path folder = Files.createTempDirectory("calendar");
        save("light", folder.resolve("light-cal"));
        check("the extension is added", Files.exists(folder.resolve("light-cal.ics")));
        click("Dark theme");
        save("dark", folder.resolve("dark-cal.ics"));
    }

    private JDialog export() throws Exception {
        return openFrom(button("Backup and export"), "Export calendar");
    }

    private void save(String theme, Path target) throws Exception {
        var chooser = export();
        checkEqual(theme + ": a name is suggested", "job-applications.ics",
                find(chooser, JFileChooser.class).getSelectedFile().getName());
        picture(chooser, theme + "-chooser");
        var message = saveAs(chooser, target);
        check(theme + ": the result is explained", showsPart(message, "cal.ics with 1 interview and 1 follow-up."));
        picture(message, theme + "-exported");
        click(message, "OK");
    }
}
