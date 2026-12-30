import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Frame;
import java.io.IOException;
import java.net.URI;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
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
    private final JTextField locationInput;
    private final JComboBox<Object> workplaceInput = new JComboBox<>();
    private final JTextField salaryInput;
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

    /** Whether the link came from the clipboard. */
    private boolean copied;

    /**
     * Returns the application to select, or null when the form is cancelled.
     * A copied link is filled in and fetched. It is null when there is none.
     */
    static JobApplication show(Frame owner, TrackerUi ui, ApplicationStore store,
                               List<String> categories, JobApplication existing, URI copiedLink) {
        ApplicationForm form = new ApplicationForm(owner, ui, store, categories, existing);
        if (copiedLink != null) {
            form.copied = true;
            form.urlInput.setText(copiedLink.toString());
            // Pasting another link replaces this one. Selecting backwards shows the start of a long link.
            form.urlInput.setCaretPosition(form.urlInput.getText().length());
            form.urlInput.moveCaretPosition(0);
            form.fetchDetails();
        }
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
        locationInput = ui.input();
        workplaceInput.setFont(TrackerUi.BODY);
        workplaceInput.addItem("");
        for (JobTerms.Workplace workplace : JobTerms.Workplace.values()) {
            workplaceInput.addItem(workplace);
        }
        workplaceInput.setPreferredSize(new Dimension(120, 35));
        salaryInput = ui.input();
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
            JobTerms terms = existing.activity.terms();
            locationInput.setText(terms.location());
            workplaceInput.setSelectedItem(terms.workplace() == null ? "" : terms.workplace());
            salaryInput.setText(terms.salary());
            sourceInput.setText(existing.source);
            dateInput.setText(existing.formattedPostingDate());
            appliedInput.setText(existing.formattedAppliedDate());
            contactInput.setText(existing.activity.contact());
        }

        feedback.setFont(TrackerUi.BODY.deriveFont(13f));
        TrackerUi.style(feedback, () -> feedback.setForeground(ui.theme().muted));
        feedback.setText(existing == null ? "Paste a link, then fetch to fill in the details below."
                : "Fetch again to compare your details with the posting.");
        JPanel posting = new JPanel(new BorderLayout(0, 4));
        posting.setOpaque(false);
        posting.add(urlField, BorderLayout.NORTH);
        posting.add(feedback, BorderLayout.CENTER);

        JPanel details = grid();
        details.add(ui.formField("Job title", "defaults to the link", titleInput, null));
        details.add(ui.formField("Company", "", companyInput, null));
        details.add(ui.formField("Location", "", locationInput, null));
        details.add(ui.formField("Workplace", "", workplaceInput, null));
        details.add(ui.formField("Salary", "such as €30,000 a year", salaryInput, null));
        details.add(dateField);
        JPanel optional = grid();
        optional.add(appliedField);
        optional.add(ui.formField("Category", "choose or type", categoryInput, null));
        optional.add(ui.formField("Source", "defaults to the domain", sourceInput, null));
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
            if (existing == null && job.appliedOn != null) {
                job = job.withStatus(ApplicationStatus.APPLIED);
            }
            job = job.withActivity(job.activity.withEmployer(companyInput.getText(), contactInput.getText())
                    .withTerms(new JobTerms(locationInput.getText(),
                            workplaceInput.getSelectedItem() instanceof JobTerms.Workplace workplace ? workplace : null,
                            salaryInput.getText())));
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

    /** Returns the link when the text is nothing else, such as after copying it from a browser, or null. */
    static URI copiedLink(String text) {
        if (text == null || text.length() > 4000) {
            return null;
        }
        try {
            URI link = JobApplication.postingLink(text.strip());
            // Never send a user name or password that is part of a link.
            return link.getUserInfo() == null ? link : null;
        } catch (IllegalArgumentException exception) {
            return null;
        }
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
        // Keep long category names from widening the window.
        input.setPrototypeDisplayValue("Category name");
        input.setFont(TrackerUi.BODY);
        input.addItem("");
        categories.forEach(input::addItem);
        input.setSelectedItem(selected);
        input.setPreferredSize(new Dimension(120, 35));
        return input;
    }

    private void fetchDetails() {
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
        String originalLocation = locationInput.getText();
        Object originalWorkplace = workplaceInput.getSelectedItem();
        String originalSalary = salaryInput.getText();
        String originalDate = dateInput.getText();
        fetch.setEnabled(false);
        String origin = copied ? " from the link you copied" : "";
        copied = false;
        feedback.setText("Fetching posting details" + origin + "...");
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
                    String fetchedDate = details.postedOn() == null ? ""
                            : JobApplication.formatPostingDate(details.postedOn());
                    if (existing != null && sourceInput.getText().equals(existing.link.getHost())) {
                        sourceInput.setText(url.getHost());
                    } else {
                        fillBlank(sourceInput, originalSource, url.getHost());
                    }
                    boolean defaultTitle = existing != null && originalTitle.equals(existing.link.toString());
                    boolean filled = false;
                    var changes = new ArrayList<FetchReview.Change>();
                    filled |= useFetched("Job title", titleInput, originalTitle, details.title(), defaultTitle, changes);
                    filled |= useFetched("Company", companyInput, originalCompany, details.company(), false, changes);
                    filled |= useFetched("Location", locationInput, originalLocation, details.terms().location(), false, changes);
                    filled |= useWorkplace(originalWorkplace, details.terms().workplace(), changes);
                    filled |= useFetched("Salary", salaryInput, originalSalary, details.terms().salary(), false, changes);
                    filled |= useFetched("Posted on", dateInput, originalDate, fetchedDate, false, changes);
                    if (existing == null) {
                        feedback.setText(details.title().isBlank() || fetchedDate.isBlank()
                                ? "Some details were unavailable. Review the fields before saving."
                                : "Details filled in" + origin + ". Review them before saving.");
                        return;
                    }
                    boolean replaced = !changes.isEmpty() && FetchReview.show(dialog.window(), ui, changes) > 0;
                    feedback.setText(filled || replaced ? "Details updated. Save to keep them."
                            : changes.isEmpty() ? "The posting has nothing new." : "Your details were kept.");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    feedback.setText("Fetch interrupted. You can enter the details manually.");
                } catch (ExecutionException exception) {
                    fillBlank(sourceInput, originalSource, url.getHost());
                    feedback.setText(exception.getCause() instanceof PostingDetails.HttpFailure failure && failure.limited()
                            ? "The site is limiting visits. Try again later, or enter the details manually."
                            : "Could not read the posting. You can enter the details manually.");
                }
            }
        }.execute();
    }

    /** Fills a blank field, or adds a difference to review. Returns whether the field was filled. */
    private boolean useFetched(String label, JTextField field, String original, String fetched, boolean replaceable,
                               List<FetchReview.Change> changes) {
        if (replaceable && !fetched.isBlank() && field.getText().equals(original)) {
            setFromStart(field, fetched);
            return true;
        }
        if (existing != null && !fetched.isBlank() && !original.isBlank() && field.getText().equals(original)
                && !fetched.strip().equals(original.strip())) {
            changes.add(new FetchReview.Change(label, original, fetched, () -> setFromStart(field, fetched)));
        }
        return fillBlank(field, original, fetched);
    }

    private boolean useWorkplace(Object original, JobTerms.Workplace fetched, List<FetchReview.Change> changes) {
        if (fetched == null || fetched == original || !original.equals(workplaceInput.getSelectedItem())) {
            return false;
        }
        if (original.equals("")) {
            workplaceInput.setSelectedItem(fetched);
            return true;
        }
        if (existing != null) {
            changes.add(new FetchReview.Change("Workplace", original.toString(), fetched.toString(),
                    () -> workplaceInput.setSelectedItem(fetched)));
        }
        return false;
    }

    // Text typed while the posting was being fetched is kept.
    private static boolean fillBlank(JTextField field, String original, String fetched) {
        if (fetched.isBlank() || !original.isBlank() || !field.getText().equals(original)) {
            return false;
        }
        setFromStart(field, fetched);
        return true;
    }

    private static void setFromStart(JTextField field, String text) {
        field.setText(text);
        field.setCaretPosition(0);
    }
}
