import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/** The workplace filter, reminders, and keeping the app running after its window is closed. */
final class ReminderWindowTest extends WindowTest {
    private static final String KEEP_RUNNING = "Keep running after closing the window";

    @Override
    protected void run() throws Exception {
        store.save(at("Remote role", JobTerms.Workplace.REMOTE, "").withFollowUp(LocalDate.now(), ""));
        store.save(at("Hybrid role", JobTerms.Workplace.HYBRID, "Athens Metropolitan Area").withStatus(ApplicationStatus.REJECTED));
        store.save(at("Plain role", null, "Patras"));
        var interview = at("Interview role", JobTerms.Workplace.REMOTE, "Volos").withStatus(ApplicationStatus.INTERVIEWING);
        store.save(interview.withActivity(interview.activity.withInterviews(List.of(new ApplicationActivity.Interview(
                UUID.randomUUID(), LocalDateTime.now().plusMinutes(20), 45, "Phone screen", null, "")))));
        start();
        check("the icon is shown", tray.installed);
        workplaceFilter();
        notifications();
        closing();
        settings();
        click("Dark theme");
        picture("dark");
        pictureOfMenu(button("Reminders"), "dark-menu");
        checkExits("closing ends the app when it is not kept running", this::pressClose);
    }

    private static JobApplication at(String title, JobTerms.Workplace workplace, String location) {
        var job = job(title, "Acme", "example.com", ApplicationStatus.APPLIED, "");
        return job.withActivity(job.activity.withTerms(new JobTerms(location, workplace, "")));
    }

    private void workplaceFilter() throws Exception {
        chooseFrom(moreFilters(), "Remote");
        check("a workplace filters the list", titles().size() == 2 && moreFilters().getText().equals("More filters (1)"));
        picture("remote");
        click("Interviewing 1");
        checkEqual("it combines with a status", List.of("Interview role"), titles());
        click("Clear search and filters");
        checkEqual("clearing removes it", 4, titles().size());
        pictureOfMenu(moreFilters(), "filters-menu");
    }

    private void notifications() throws Exception {
        waitUntil("first reminder", () -> !tray.sent.isEmpty());
        pause(200);
        check("an interview is announced " + tray.sent, tray.sent.getFirst()
                .matches("Interview in (19|20) minutes: .*Phone screen: Interview role \\(Acme\\)"));
        boolean afterNine = LocalTime.now().getHour() >= 9;
        checkEqual("due follow-ups are announced from nine", afterNine, tray.sent.contains("1 follow-up due: Remote role (Acme)"));
        pictureOfMenu(button("Reminders"), "light-menu");
    }

    private void closing() throws Exception {
        chooseFrom(button("Reminders"), KEEP_RUNNING);
        pressClose();
        check("closing hides the window and explains it", !frame.isVisible() && tray.sent.getLast().startsWith("Still running"));
        on(tray.open::run);
        check("opening after a reminder shows the agenda", frame.isVisible() && shows("Mark done"));
        int sent = tray.sent.size();
        click("Applications");
        pressClose();
        check("closing is explained once", !frame.isVisible() && tray.sent.size() == sent);
        on(tray.open::run);
        check("opening later keeps the page", frame.isVisible() && applications().isShowing());
        var form = openWith("Add application");
        on(tray.exit::run);
        check("exiting waits for an open dialog", form.isShowing());
        click(form, "Cancel");
    }

    private void settings() throws Exception {
        chooseFrom(button("Reminders"), "Show reminders");
        check("the icon stays while the app keeps running", tray.installed);
        chooseFrom(button("Reminders"), KEEP_RUNNING);
        check("the icon is removed when both are off", !tray.installed);
        chooseFrom(button("Reminders"), "Show reminders");
        check("the icon returns with the reminders", tray.installed);
    }
}
