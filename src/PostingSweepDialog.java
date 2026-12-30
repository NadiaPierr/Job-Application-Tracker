import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import javax.swing.*;

/** Checks the postings of saved jobs and lists the results, closed postings first. */
final class PostingSweepDialog {
    private static final String TITLE = "Check postings";
    private static final int WIDTH = 560;

    private final Component owner;
    private final TrackerUi ui;
    private final ApplicationStore store;
    private JobApplication opened;
    private TrackerDialog list;

    private PostingSweepDialog(Component owner, TrackerUi ui, ApplicationStore store) {
        this.owner = owner;
        this.ui = ui;
        this.store = store;
    }

    /**
     * Returns the application to open, or null.
     * The postponed IDs belong to jobs whose site was limiting visits. They are updated after each check.
     */
    static JobApplication show(Component owner, TrackerUi ui, ApplicationStore store, List<JobApplication> records,
                               Set<UUID> postponed) {
        var jobs = records.stream()
                .filter(job -> job.status == ApplicationStatus.SAVED && !job.activity.archived()).toList();
        if (jobs.isEmpty()) {
            TrackerDialog.message(owner, ui, TITLE, "There are no saved jobs to check.");
            return null;
        }
        var remaining = jobs.stream().filter(job -> postponed.contains(job.id)).toList();
        if (!remaining.isEmpty() && remaining.size() < jobs.size()) {
            jobs = chooseJobs(owner, ui, remaining, jobs);
            if (jobs.isEmpty()) {
                return null;
            }
        }
        PostingSweepDialog dialog = new PostingSweepDialog(owner, ui, store);
        var results = dialog.check(jobs);
        if (results != null) {
            for (var result : results) {
                if (result.check().limited()) {
                    postponed.add(result.job().id);
                } else {
                    postponed.remove(result.job().id);
                }
            }
            dialog.showResults(results, jobs.size());
        }
        return dialog.opened;
    }

    private static List<JobApplication> chooseJobs(Component owner, TrackerUi ui, List<JobApplication> remaining,
                                                   List<JobApplication> all) {
        var chosen = new java.util.ArrayList<JobApplication>();
        TrackerDialog question = TrackerDialog.withText(owner, ui, TITLE, (remaining.size() == 1 ? "1 job was" : remaining.size()
                + " jobs were") + " not checked last time because the site was limiting visits.", false);
        question.add(ui.button("Cancel", false), question::close);
        question.add(ui.button("Check all " + all.size(), false), () -> {
            chosen.addAll(all);
            question.close();
        });
        question.setDefault(question.add(ui.button("Check remaining " + remaining.size(), true), () -> {
            chosen.addAll(remaining);
            question.close();
        }));
        question.show();
        return chosen;
    }

    private List<PostingSweep.Result> check(List<JobApplication> jobs) {
        PostingSweep sweep = new PostingSweep(store, jobs, PostingCheck::check, Duration.ofSeconds(1));
        JProgressBar bar = new JProgressBar(0, jobs.size());
        bar.setPreferredSize(new Dimension(360, 8));
        bar.getAccessibleContext().setAccessibleName(TITLE);
        JLabel progress = new JLabel(progress(0, jobs.size()));
        progress.setFont(TrackerUi.BODY);
        TrackerUi.style(progress, () -> progress.setForeground(ui.theme().ink));
        JPanel content = new JPanel(new BorderLayout(0, 10));
        content.setOpaque(false);
        content.add(progress, BorderLayout.NORTH);
        content.add(bar, BorderLayout.CENTER);
        TrackerDialog dialog = new TrackerDialog(owner, ui, TITLE, content, 0);
        JButton stop = ui.button("Stop", false);
        dialog.setDefault(dialog.add(stop, () -> {
            stop.setEnabled(false);
            sweep.stop();
        }));
        // Closing the dialog stops the checks and shows what was found so far.
        dialog.window().setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        dialog.window().addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent event) { stop.doClick(); }
        });
        TrackerUi.onKey(dialog.window().getRootPane(), JComponent.WHEN_IN_FOCUSED_WINDOW,
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), stop::doClick);
        SwingWorker<List<PostingSweep.Result>, Void> worker = new SwingWorker<>() {
            @Override
            protected List<PostingSweep.Result> doInBackground() throws InterruptedException {
                return sweep.run(done -> SwingUtilities.invokeLater(() -> {
                    // Updates from different sites can arrive out of order.
                    bar.setValue(Math.max(bar.getValue(), done));
                    progress.setText(progress(bar.getValue(), jobs.size()));
                }));
            }

            @Override
            protected void done() {
                dialog.close();
            }
        };
        worker.execute();
        dialog.show();
        try {
            return worker.get();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException exception) {
            ui.showError(owner, "The postings could not be checked.");
        }
        return null;
    }

    private static String progress(int done, int total) {
        return "Checked " + done + " of " + total + (total == 1 ? " saved job" : " saved jobs");
    }

    private void showResults(List<PostingSweep.Result> results, int total) {
        var closed = results.stream().filter(result -> result.check().closed()).toList();
        var unverified = results.stream().filter(result -> result.check().unverified()).toList();
        var limited = results.stream().filter(result -> result.check().limited()).toList();
        var open = results.stream().filter(result -> !result.check().closed() && !result.check().unverified()
                && !result.check().limited()).toList();
        JPanel rows = new JPanel();
        rows.setOpaque(false);
        rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
        addGroup(rows, "Look closed", closed, true);
        addGroup(rows, "Not checked", limited, false);
        addGroup(rows, "Couldn’t verify", unverified, false);
        addGroup(rows, "No sign of closing", open, false);
        JPanel content = new JPanel(new BorderLayout(0, 12));
        content.setOpaque(false);
        content.add(summary(results.size(), total, limited.size(), closed.size(),
                results.stream().allMatch(PostingSweep.Result::recorded)), BorderLayout.NORTH);
        content.add(TrackerDialog.scroll(ui, rows, WIDTH, 380), BorderLayout.CENTER);
        list = new TrackerDialog(owner, ui, TITLE, content, 0);
        list.setDefault(list.add(ui.button("Close", true), list::close));
        list.show();
    }

    private JPanel summary(int finished, int total, int limited, int closed, boolean recorded) {
        String heading = finished < total ? "Stopped after " + finished + " of " + total
                : limited == total ? "No postings could be checked"
                : closed == 0 ? "No closed postings found"
                : closed == 1 ? "1 posting looks closed" : closed + " postings look closed";
        JPanel top = new JPanel(new BorderLayout(0, 4));
        top.setOpaque(false);
        top.add(ui.heading(heading, 16), BorderLayout.NORTH);
        if (!recorded) {
            top.add(ui.text("Some results could not be saved to the check history.", WIDTH), BorderLayout.CENTER);
        }
        return top;
    }

    private void addGroup(JPanel rows, String caption, List<PostingSweep.Result> results, boolean canArchive) {
        if (results.isEmpty()) {
            return;
        }
        JLabel heading = ui.heading(caption + " (" + results.size() + ")", 14);
        heading.setBorder(BorderFactory.createEmptyBorder(8, 0, 8, 0));
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(heading, BorderLayout.CENTER);
        rows.add(top);
        for (var result : results) {
            rows.add(row(result, canArchive));
        }
    }

    private JPanel row(PostingSweep.Result result, boolean canArchive) {
        JobApplication job = result.job();
        JButton title = ui.linkButton(job.title);
        title.setToolTipText("Show this application");
        title.addActionListener(event -> {
            opened = job;
            list.close();
        });
        String company = job.activity.company();
        JPanel text = new JPanel(new BorderLayout(0, 2));
        text.setOpaque(false);
        text.add(title, BorderLayout.NORTH);
        text.add(ui.text((company.isEmpty() ? "" : company + "  |  ") + result.check().explanation(),
                WIDTH - 130), BorderLayout.CENTER);
        JPanel row = new JPanel(new BorderLayout(10, 0));
        row.setOpaque(false);
        TrackerUi.style(row, () -> row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, ui.theme().border),
                BorderFactory.createEmptyBorder(9, 0, 9, 8))));
        row.add(text, BorderLayout.CENTER);
        if (canArchive) {
            JButton archive = ui.button("Archive", false);
            archive.getAccessibleContext().setAccessibleName("Archive " + job.title);
            archive.addActionListener(event -> archive(job, archive));
            JPanel corner = new JPanel(new BorderLayout());
            corner.setOpaque(false);
            corner.add(archive, BorderLayout.NORTH);
            row.add(corner, BorderLayout.EAST);
        }
        return row;
    }

    private void archive(JobApplication job, JButton button) {
        try {
            store.save(job.withActivity(job.activity.withArchived(true)));
            button.setText("Archived");
            button.setEnabled(false);
        } catch (IOException exception) {
            ui.showError(list.window(), exception.getMessage());
        }
    }
}
