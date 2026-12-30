import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.prefs.Preferences;
import java.util.stream.Collectors;
import javax.swing.ButtonGroup;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.Timer;

/** Notifies about interviews shortly before they start, and once a day about due follow-ups. */
final class Reminders {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final int[] LEAD_MINUTES = {15, 30, 60};
    private static final int DEFAULT_LEAD = 30;
    private static final int CHECK_MILLISECONDS = 20_000;
    private static final int FOLLOW_UP_HOUR = 9;
    private static final int LISTED = 3;
    /** Opening the app this soon after a reminder shows the agenda. */
    private static final Duration RECENT = Duration.ofMinutes(10);

    record Message(String title, String text) {}

    private final Preferences preferences;
    private final Tray tray;
    private final Supplier<List<JobApplication>> records;
    private final Consumer<Boolean> open;
    private final Runnable exit;
    /** Separates the daily reminders of different data folders. */
    private final String followUpKey;
    private final Set<String> shown = new HashSet<>();
    private boolean installed;
    private LocalDateTime lastReminder;

    /** The tray is null when the system has none. Opening receives whether to show the agenda. */
    Reminders(Preferences preferences, Tray tray, String dataKey, Supplier<List<JobApplication>> records,
              Consumer<Boolean> open, Runnable exit) {
        this.preferences = preferences;
        this.tray = tray;
        this.records = records;
        this.open = open;
        this.exit = exit;
        followUpKey = "followUpReminder-" + dataKey;
    }

    void start() {
        updateTray();
        Timer timer = new Timer(CHECK_MILLISECONDS, event -> check(LocalDateTime.now()));
        timer.setInitialDelay(3000);
        timer.start();
    }

    private boolean enabled() {
        return preferences.getBoolean("reminders", true);
    }

    private boolean keepRunning() {
        return preferences.getBoolean("keepRunning", false);
    }

    private void updateTray() {
        if (tray == null) {
            return;
        }
        if (enabled() || keepRunning()) {
            installed = tray.install(this::openWindow, exit);
        } else {
            tray.remove();
            installed = false;
        }
    }

    private void openWindow() {
        boolean recent = lastReminder != null && lastReminder.plus(RECENT).isAfter(LocalDateTime.now());
        lastReminder = null;
        open.accept(recent);
    }

    /** Whether closing the window should only hide it. Explains this the first time. */
    boolean hideOnClose() {
        if (!installed || !keepRunning()) {
            return false;
        }
        if (!preferences.getBoolean("trayExplained", false)) {
            preferences.putBoolean("trayExplained", true);
            tray.notify("Still running", "Job Application Tracker stays in the notification area. Right-click its icon to exit.");
        }
        return true;
    }

    JPopupMenu menu() {
        JPopupMenu menu = new JPopupMenu();
        if (tray == null) {
            JMenuItem unavailable = new JMenuItem("Reminders are not available on this system");
            unavailable.setEnabled(false);
            menu.add(unavailable);
            return menu;
        }
        JCheckBoxMenuItem show = new JCheckBoxMenuItem("Show reminders", enabled());
        show.addActionListener(event -> {
            preferences.putBoolean("reminders", show.isSelected());
            updateTray();
        });
        menu.add(show);
        menu.addSeparator();
        ButtonGroup group = new ButtonGroup();
        for (int minutes : LEAD_MINUTES) {
            JRadioButtonMenuItem choice = new JRadioButtonMenuItem(minutes + " minutes before interviews", lead() == minutes);
            choice.setEnabled(enabled());
            choice.addActionListener(event -> preferences.putInt("reminderMinutes", minutes));
            group.add(choice);
            menu.add(choice);
        }
        menu.addSeparator();
        JCheckBoxMenuItem keep = new JCheckBoxMenuItem("Keep running after closing the window", keepRunning());
        keep.addActionListener(event -> {
            preferences.putBoolean("keepRunning", keep.isSelected());
            updateTray();
        });
        menu.add(keep);
        return menu;
    }

    private int lead() {
        return preferences.getInt("reminderMinutes", DEFAULT_LEAD);
    }

    void check(LocalDateTime now) {
        if (!installed || !enabled()) {
            return;
        }
        show(interviews(records.get(), now, lead(), shown), now);
        String today = now.toLocalDate().toString();
        if (now.getHour() >= FOLLOW_UP_HOUR && !today.equals(preferences.get(followUpKey, ""))) {
            Message message = followUps(records.get(), now.toLocalDate());
            if (message != null) {
                preferences.put(followUpKey, today);
                show(message, now);
            }
        }
    }

    private void show(Message message, LocalDateTime now) {
        if (message != null) {
            lastReminder = now;
            tray.notify(message.title(), message.text());
        }
    }

    /** Returns interviews that start within the lead time and are not in the shown set, or null. Adds them to it. */
    static Message interviews(List<JobApplication> records, LocalDateTime now, int leadMinutes, Set<String> shown) {
        List<String> lines = new ArrayList<>();
        long minutes = 0;
        for (Agenda.Entry entry : Agenda.entries(records, now)) {
            // A moved interview is announced again.
            if (entry.interview() == null || entry.time().isAfter(now.plusMinutes(leadMinutes))
                    || !shown.add(entry.interview().id() + " " + entry.time())) {
                continue;
            }
            if (lines.isEmpty()) {
                minutes = (Duration.between(now, entry.time()).toSeconds() + 59) / 60;
            }
            lines.add(TIME.format(entry.time()) + "  " + entry.interview().round() + ": " + name(entry.job()));
        }
        return switch (lines.size()) {
            case 0 -> null;
            case 1 -> new Message(minutes == 0 ? "Interview now" : "Interview in " + minutes
                    + (minutes == 1 ? " minute" : " minutes"), lines.getFirst());
            default -> new Message(lines.size() + " interviews soon", listed(lines));
        };
    }

    /** Returns the follow-ups due today or earlier, or null. */
    static Message followUps(List<JobApplication> records, LocalDate today) {
        List<String> due = Agenda.entries(records, today.atStartOfDay()).stream()
                .filter(entry -> entry.interview() == null && !entry.time().toLocalDate().isAfter(today))
                .map(entry -> name(entry.job())).toList();
        return due.isEmpty() ? null
                : new Message(due.size() + (due.size() == 1 ? " follow-up due" : " follow-ups due"), listed(due));
    }

    // Windows cuts off long notifications.
    private static String listed(List<String> lines) {
        return lines.stream().limit(LISTED).collect(Collectors.joining("\n"))
                + (lines.size() > LISTED ? "\nand " + (lines.size() - LISTED) + " more" : "");
    }

    private static String name(JobApplication job) {
        String name = job.title + (job.activity.company().isEmpty() ? "" : " (" + job.activity.company() + ")");
        return name.length() > 60 ? name.substring(0, 59).strip() + "…" : name;
    }
}
