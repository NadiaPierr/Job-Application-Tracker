import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Frame;
import java.io.IOException;
import java.net.URI;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import javax.swing.*;

/** Adds or edits an application and fetches details from its posting. */
final class ApplicationForm {
    private enum DuplicateChoice { OPEN_EXISTING, SAVE_SEPARATELY, KEEP_EDITING }

    private final TrackerUi ui;
    private final ApplicationStore store;
    private final JobApplication existing;
    private final TrackerDialog dialog;
    private final JTextField urlInput;
    private final JTextField titleInput;
    private final JTextField companyInput;
    private final JTextField sourceInput;
    private final JTextField dateInput;
    private final JTextField appliedInput;
    private final JTextField contactInput;
    private final JComboBox<String> categoryInput;
    private final TrackerUi.FormField urlField;
    private final TrackerUi.FormField dateField;
    private final TrackerUi.FormField appliedField;
    private final JButton fetch;
    private final JLabel feedback = new JLabel();
    private JobApplication result;

    /** Returns the application to select, or null when the form is cancelled. */
    static JobApplication show(Frame owner, TrackerUi ui, ApplicationStore store,
                               List<String> categories, JobApplication existing) {
        ApplicationForm form = new ApplicationForm(owner, ui, store, categories, existing);
        form.dialog.show();
        return form.result;
    }

    private ApplicationForm(Frame owner, TrackerUi ui, ApplicationStore store,
                            List<String> categories, JobApplication existing) {
        this.ui = ui;
        this.store = store;
        this.existing = existing;
        urlInput = ui.input();
        titleInput = ui.input();
        companyInput = ui.input();
        sourceInput = ui.input();
        dateInput = ui.input();
        appliedInput = ui.input();
        contactInput = ui.input();
        categoryInput = categoryInput(categories, existing == null ? "" : existing.category);
        fetch = ui.button("Fetch details", false);
        fetch.addActionListener(event -> fetchDetails());
        JButton today = ui.button("Today", false);
        today.addActionListener(event -> appliedInput.setText(JobApplication.formatPostingDate(LocalDate.now())));

        urlField = ui.formField("Posting link", "", urlInput, fetch);
        dateField = ui.formField("Posted on", "DD-MM-YYYY", dateInput, null);
        appliedField = ui.formField("Applied on", "DD-MM-YYYY", appliedInput, today);
        if (existing == null) {
            // Enter reads the pasted link instead of saving an unreviewed application.
            urlInput.addActionListener(event -> fetchDetails());
        } else {
            urlInput.setText(existing.link.toString());
            urlInput.setCaretPosition(0);
            titleInput.setText(existing.title);
            companyInput.setText(existing.activity.company());
            sourceInput.setText(existing.source);
            dateInput.setText(existing.formattedPostingDate());
            appliedInput.setText(existing.formattedAppliedDate());
            contactInput.setText(existing.activity.contact());
        }

        feedback.setFont(TrackerUi.BODY.deriveFont(13f));
        TrackerUi.style(feedback, () -> feedback.setForeground(ui.theme().muted));
        feedback.setText(existing == null ? "Paste a link, then fetch to fill in the details below."
                : "Fetch again to refresh the title, company, source, and posting date.");
        JPanel posting = new JPanel(new BorderLayout(0, 4));
        posting.setOpaque(false);
        posting.add(urlField, BorderLayout.NORTH);
        posting.add(feedback, BorderLayout.CENTER);

        JPanel details = grid();
        details.add(ui.formField("Job title", "defaults to the link", titleInput, null));
        details.add(ui.formField("Company", "", companyInput, null));
        details.add(ui.formField("Source", "defaults to the domain", sourceInput, null));
        details.add(dateField);
        JPanel optional = grid();
        optional.add(appliedField);
        optional.add(ui.formField("Category", "choose or type", categoryInput, null));
        optional.add(ui.formField("Recruiter / contact", "", contactInput, null));

        JPanel content = new JPanel();
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.setOpaque(false);
        content.add(posting);
        content.add(Box.createVerticalStrut(16));
        content.add(details);
        content.add(Box.createVerticalStrut(18));
        content.add(sectionHeading("Your application (optional)"));
        content.add(Box.createVerticalStrut(10));
        content.add(optional);
        dialog = new TrackerDialog(owner, ui, existing == null ? "Add application" : "Edit application", content, 620);
        dialog.addActions(existing == null ? "Save application" : "Save changes", this::save);
    }

    private static JPanel grid() {
        JPanel grid = new TrackerUi.Columns(240, 16, 12, 2);
        grid.setOpaque(false);
        return grid;
    }

    private JPanel sectionHeading(String text) {
        JPanel row = new JPanel(new BorderLayout());
        row.setOpaque(false);
        TrackerUi.style(row, () -> row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, ui.theme().border),
                BorderFactory.createEmptyBorder(14, 0, 0, 0))));
        row.add(ui.heading(text, 15), BorderLayout.CENTER);
        return row;
    }

    private void save() {
        URI url = null;
        try {
            url = JobApplication.postingLink(urlInput.getText().trim());
            urlField.setError(null);
        } catch (IllegalArgumentException exception) {
            urlField.setError(exception.getMessage());
        }
        boolean datesValid = validDate(dateField, dateInput, "Posting date must be today or earlier.")
                & validDate(appliedField, appliedInput, "Application date must be today or earlier.");
        dialog.fit();
        if (url == null || !datesValid) {
            (url == null ? urlInput : dateField.hasError() ? dateInput : appliedInput).requestFocusInWindow();
            return;
        }
        try {
            LocalDate date = JobApplication.parseOptionalDate(dateInput.getText());
            String title = titleInput.getText().trim();
            String source = sourceInput.getText().trim();
            String category = categoryInput.getEditor().getItem().toString();
            JobApplication job = (existing == null ? JobApplication.create(url, title, source, date, category)
                    : existing.withPostingDetails(url, title, source, date).withCategory(category))
                    .withAppliedOn(appliedInput.getText());
            job = job.withActivity(job.activity.withEmployer(companyInput.getText(), contactInput.getText()));
            UUID editedId = job.id;
            URI link = url;
            JobApplication duplicate = store.list().stream()
                    .filter(saved -> !saved.id.equals(editedId) && saved.matchesLink(link))
                    .findFirst().orElse(null);
            if (duplicate != null && (existing == null || !existing.matchesLink(url))) {
                switch (askAboutDuplicate(duplicate)) {
                    case OPEN_EXISTING -> {
                        result = duplicate;
                        dialog.close();
                        return;
                    }
                    case KEEP_EDITING -> {
                        return;
                    }
                    case SAVE_SEPARATELY -> { }
                }
            }
            store.save(job);
            result = job;
            dialog.close();
        } catch (IOException | IllegalArgumentException exception) {
            ui.showError(dialog.window(), exception.getMessage());
        }
    }

    private DuplicateChoice askAboutDuplicate(JobApplication duplicate) {
        DuplicateChoice[] choice = {DuplicateChoice.KEEP_EDITING};
        TrackerDialog question = TrackerDialog.withText(dialog.window(), ui, "Duplicate posting link",
                "This link is already saved for " + duplicate.title + ".", false);
        question.add(ui.button("Keep editing", false), question::close);
        question.add(ui.button("Save separately", false), () -> {
            choice[0] = DuplicateChoice.SAVE_SEPARATELY;
            question.close();
        });
        question.setDefault(question.add(ui.button("Open existing", true), () -> {
            choice[0] = DuplicateChoice.OPEN_EXISTING;
            question.close();
        }));
        question.show();
        return choice[0];
    }

    private static boolean validDate(TrackerUi.FormField field, JTextField input, String futureMessage) {
        String error = null;
        try {
            LocalDate date = JobApplication.parseOptionalDate(input.getText());
            if (date != null && date.isAfter(LocalDate.now())) {
                error = futureMessage;
            }
        } catch (DateTimeParseException exception) {
            error = "Enter a date as DD-MM-YYYY, or leave this blank.";
        }
        field.setError(error);
        return error == null;
    }

    static JComboBox<String> categoryInput(List<String> categories, String selected) {
        JComboBox<String> input = new JComboBox<>();
        input.setEditable(true);
        input.setFont(TrackerUi.BODY);
        input.addItem("");
        categories.forEach(input::addItem);
        input.setSelectedItem(selected);
        input.setPreferredSize(new Dimension(120, 35));
        return input;
    }

    private void fetchDetails() {
        boolean refreshExisting = existing != null;
        URI url;
        String enteredLink = urlInput.getText().strip();
        try {
            url = JobApplication.postingLink(enteredLink);
        } catch (IllegalArgumentException exception) {
            urlField.setError(exception.getMessage());
            dialog.fit();
            return;
        }
        urlField.setError(null);
        String originalTitle = titleInput.getText();
        String originalSource = sourceInput.getText();
        String originalCompany = companyInput.getText();
        String originalDate = dateInput.getText();
        fetch.setEnabled(false);
        feedback.setText("Fetching posting details...");
        new SwingWorker<PostingDetails, Void>() {
            @Override
            protected PostingDetails doInBackground() throws IOException {
                return PostingDetails.fetch(url);
            }

            @Override
            protected void done() {
                fetch.setEnabled(true);
                if (!urlInput.isShowing() || !enteredLink.equals(urlInput.getText().strip())) {
                    feedback.setText(" ");
                    return;
                }
                try {
                    PostingDetails details = get();
                    applyFetchedValue(sourceInput, originalSource, url.getHost(), refreshExisting);
                    applyFetchedValue(titleInput, originalTitle, details.title(), refreshExisting);
                    applyFetchedValue(companyInput, originalCompany, details.company(), refreshExisting);
                    String fetchedDate = details.postedOn() == null ? ""
                            : JobApplication.formatPostingDate(details.postedOn());
                    applyFetchedValue(dateInput, originalDate, fetchedDate, refreshExisting);
                    feedback.setText(details.title().isBlank() || fetchedDate.isBlank()
                            ? "Some details were unavailable. Review the fields before saving."
                            : "Details filled in. Review them before saving.");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    feedback.setText("Fetch interrupted. You can enter the details manually.");
                } catch (ExecutionException exception) {
                    applyFetchedValue(sourceInput, originalSource, url.getHost(), false);
                    feedback.setText("Could not read the posting. You can enter the details manually.");
                }
            }
        }.execute();
    }

    private static void applyFetchedValue(JTextField field, String original, String fetched,
                                          boolean refreshExisting) {
        if (!fetched.isBlank() && field.getText().equals(original)
                && (refreshExisting || original.isBlank())) {
            field.setText(fetched);
            field.setCaretPosition(0);
        }
    }
}
