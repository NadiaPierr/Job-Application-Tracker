import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.awt.Rectangle;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Callable;
import java.util.prefs.Preferences;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;

final class TrackerWindow {
    private static final Font BODY = new Font(Font.SANS_SERIF, Font.PLAIN, 14);
    private static final String THEME_STYLE = "tracker.themeStyle";
    private final Preferences preferences = Preferences.userRoot().node("JobApplicationTracker");
    private TrackerTheme theme = initialTheme();
    private final ApplicationStore store;
    private final JFrame frame = new JFrame("Job Application Tracker " + App.VERSION);
    private final DefaultListModel<JobApplication> jobs = new DefaultListModel<>();
    private final JList<JobApplication> applications = new JList<>(jobs);
    private final JComboBox<CategoryFilter> categoryFilter = new JComboBox<>();
    private final JComboBox<Object> statusFilter = new JComboBox<>();
    private final JCheckBox groupBySource = new JCheckBox("Group by source");
    private final JCheckBox archivedOnly = new JCheckBox("Show archived only");
    private final JTextField search = new JTextField();
    private List<JobApplication> records = List.of();
    private final DefaultListModel<Path> files = new DefaultListModel<>();
    private final JList<Path> attachments = new JList<>(files);
    private final JLabel title = new JLabel("Select an application");
    private final JTextField link = readOnlyField();
    private final JTextField source = readOnlyField();
    private final JTextField company = readOnlyField();
    private final JTextField contact = readOnlyField();
    private final JTextField posted = readOnlyField();
    private final JTextField applied = readOnlyField();
    private final JTextField nextAction = readOnlyField();
    private final JTextField age = readOnlyField();
    private final JTextField category = readOnlyField();
    private final JTextField followUp = readOnlyField();
    private final JTextField lastCheck = readOnlyField();
    private final JButton editFollowUp = new ActionButton("Follow-up and notes", false);
    private final JButton checkHistory = new ActionButton("History", false);
    private final JButton editCategory = new ActionButton("Change category", false);
    private final JButton editJob = new ActionButton("Edit application", false);
    private final JButton checkPosting = new ActionButton("Check posting", false);
    private final JComboBox<ApplicationStatus> status = new JComboBox<>(ApplicationStatus.values());
    private final JButton saveStatus = new ActionButton("Save status", false);
    private final JButton timeline = new ActionButton("Timeline", false);
    private final JButton interviews = new ActionButton("Interviews", false);
    private final JButton archive = new ActionButton("Archive", false);
    private final JButton addFile = new ActionButton("Add file", false);
    private final JButton removeFile = new ActionButton("Remove file", false);
    private boolean copyingFile;
    private boolean checkingPosting;
    private JPanel selectedDetails;
    private Disclosure sidebarFilters;
    private final DefaultListCellRenderer attachmentRenderer = new DefaultListCellRenderer();

    private record CategoryFilter(String value) {
        @Override
        public String toString() {
            return value == null ? "All categories" : JobApplication.categoryLabel(value);
        }
    }

    TrackerWindow(ApplicationStore store) {
        this.store = store;
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setJMenuBar(dataMenu());

        JButton addJob = new ActionButton("Add application", true);
        addJob.setIcon(TrackerIcon.ADD);
        JButton themeButton = new ActionButton(theme == TrackerTheme.DARK ? "Light theme" : "Dark theme", false);
        themeButton.setIcon(theme == TrackerTheme.DARK ? TrackerIcon.SUN : TrackerIcon.MOON);
        themeButton.addActionListener(event -> {
            theme = theme == TrackerTheme.DARK ? TrackerTheme.LIGHT : TrackerTheme.DARK;
            themeButton.setText(theme == TrackerTheme.DARK ? "Light theme" : "Dark theme");
            themeButton.setIcon(theme == TrackerTheme.DARK ? TrackerIcon.SUN : TrackerIcon.MOON);
            theme.install();
            SwingUtilities.updateComponentTreeUI(frame);
            refreshTheme(frame);
            frame.repaint();
            preferences.putBoolean("darkTheme", theme == TrackerTheme.DARK);
        });
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, 8, 0));
        actions.setOpaque(false);
        JButton followUps = new ActionButton("Agenda", false);
        followUps.setIcon(TrackerIcon.CALENDAR);
        followUps.addActionListener(event -> showAgenda());
        actions.add(followUps);
        actions.add(themeButton);
        actions.add(addJob);
        JPanel toolbar = new JPanel(new BorderLayout(12, 0));
        toolbar.setOpaque(false);
        toolbar.add(heading("Job Application Tracker", 26), BorderLayout.CENTER);
        toolbar.add(actions, BorderLayout.EAST);
        addJob.addActionListener(event -> showApplicationForm(null));
        editJob.addActionListener(event -> {
            JobApplication selected = applications.getSelectedValue();
            if (selected != null) {
                showApplicationForm(selected);
            }
        });
        categoryFilter.setFont(BODY);
        categoryFilter.setPrototypeDisplayValue(new CategoryFilter("All categories"));
        categoryFilter.getAccessibleContext().setAccessibleName("Show category");
        categoryFilter.addActionListener(event -> {
            JobApplication selected = applications.getSelectedValue();
            showFilteredApplications(selected == null ? null : selected.id);
        });
        statusFilter.addItem("All statuses");
        for (ApplicationStatus value : ApplicationStatus.values()) {
            statusFilter.addItem(value);
        }
        statusFilter.setFont(BODY);
        statusFilter.getAccessibleContext().setAccessibleName("Filter by status");
        statusFilter.addActionListener(event -> refreshFilters());
        groupBySource.setOpaque(false);
        groupBySource.setFont(BODY);
        groupBySource.addActionListener(event -> refreshFilters());
        archivedOnly.setOpaque(false);
        archivedOnly.setFont(BODY);
        archivedOnly.addActionListener(event -> refreshFilters());
        search.setFont(BODY);
        search.getAccessibleContext().setAccessibleName("Search applications");
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { refreshFilters(); }
            @Override public void removeUpdate(DocumentEvent event) { refreshFilters(); }
            @Override public void changedUpdate(DocumentEvent event) { refreshFilters(); }
        });

        applications.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        style(applications, () -> applications.setBackground(theme.surface));
        applications.getAccessibleContext().setAccessibleName("Applications");
        applications.setCellRenderer(new ApplicationRow());
        applications.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                showSelection();
            }
        });

        JPanel sidebar = card(12);
        JPanel navigation = new JPanel(new BorderLayout(0, 10));
        navigation.setOpaque(false);
        navigation.add(heading("Applications", 17), BorderLayout.NORTH);
        JPanel filters = new JPanel(new GridLayout(0, 1, 0, 6));
        filters.setOpaque(false);
        JLabel searchLabel = new JLabel("Search applications");
        searchLabel.setLabelFor(search);
        filters.add(categoryFilter);
        filters.add(statusFilter);
        filters.add(groupBySource);
        filters.add(archivedOnly);
        JPanel searchControls = new JPanel(new BorderLayout(0, 6));
        searchControls.setOpaque(false);
        searchControls.add(searchLabel, BorderLayout.NORTH);
        searchControls.add(search, BorderLayout.CENTER);
        sidebarFilters = new Disclosure("Filters", TrackerIcon.FILTER, filters);
        searchControls.add(sidebarFilters, BorderLayout.SOUTH);
        navigation.add(searchControls, BorderLayout.CENTER);
        sidebar.add(navigation, BorderLayout.NORTH);
        JScrollPane applicationList = listPane(applications);
        applicationList.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sidebar.add(applicationList, BorderLayout.CENTER);
        sidebar.setMinimumSize(new Dimension(235, 100));
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, sidebar, details());
        split.setBorder(BorderFactory.createEmptyBorder());
        split.setOpaque(false);
        split.setDividerSize(14);
        split.setResizeWeight(0.30);
        split.setDividerLocation(275);

        JPanel content = new JPanel(new BorderLayout(0, 18));
        style(content, () -> content.setBackground(theme.canvas));
        content.setBorder(BorderFactory.createEmptyBorder(22, 24, 24, 24));
        content.add(toolbar, BorderLayout.NORTH);
        content.add(split, BorderLayout.CENTER);
        frame.setContentPane(content);
        frame.setMinimumSize(new Dimension(790, 560));
        frame.setSize(1080, 720);
        frame.setLocationRelativeTo(null);
    }

    void show() {
        frame.setVisible(true);
        reload(null);
    }

    private JMenuBar dataMenu() {
        JMenuBar bar = new JMenuBar();
        JMenu data = new JMenu("Data");
        data.setIcon(TrackerIcon.DATA);
        JMenuItem backup = new JMenuItem("Create backup ZIP", TrackerIcon.BACKUP);
        JMenuItem restore = new JMenuItem("Restore backup ZIP", TrackerIcon.RESTORE);
        JMenuItem csv = new JMenuItem("Export CSV", TrackerIcon.CSV);
        backup.addActionListener(event -> transferData("Create backup ZIP", "zip", false));
        restore.addActionListener(event -> transferData("Restore backup ZIP", "zip", true));
        csv.addActionListener(event -> transferData("Export CSV", "csv", false));
        data.add(backup);
        data.add(restore);
        data.addSeparator();
        data.add(csv);
        data.addSeparator();
        JMenuItem performance = new JMenuItem("Source performance", TrackerIcon.CHART);
        performance.addActionListener(event -> showSourcePerformance());
        data.add(performance);
        bar.add(data);
        return bar;
    }

    private void transferData(String action, String extension, boolean restoring) {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(action);
        chooser.setFileFilter(new FileNameExtensionFilter(extension.toUpperCase(java.util.Locale.ROOT) + " files",
                extension));
        int selected = restoring ? chooser.showOpenDialog(frame) : chooser.showSaveDialog(frame);
        if (selected != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path chosen = chooser.getSelectedFile().toPath();
        Path file = restoring || chosen.getFileName().toString().toLowerCase(java.util.Locale.ROOT)
                .endsWith("." + extension) ? chosen : chosen.resolveSibling(chosen.getFileName() + "." + extension);
        if (!restoring && java.nio.file.Files.exists(file) && JOptionPane.showConfirmDialog(frame,
                "Replace " + file.getFileName() + "?", action,
                JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
            return;
        }
        TrackerTransfer transfer = new TrackerTransfer(store);
        runTransfer(action, () -> {
            if (restoring) {
                var result = transfer.restore(file);
                return "Restored " + result.imported() + " applications. Skipped " + result.skipped()
                        + " records already in this tracker.";
            }
            if (extension.equals("zip")) {
                transfer.backup(file);
            } else {
                transfer.exportCsv(file);
            }
            return "Saved " + file.getFileName() + ".";
        });
    }

    private void runTransfer(String title, Callable<String> transfer) {
        JDialog progress = new JDialog(frame, title, true);
        progress.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        JProgressBar indicator = new JProgressBar();
        indicator.setIndeterminate(true);
        JPanel content = new JPanel(new BorderLayout());
        content.setBorder(BorderFactory.createEmptyBorder(18, 20, 18, 20));
        indicator.setPreferredSize(new Dimension(275, 16));
        content.add(indicator, BorderLayout.CENTER);
        progress.setContentPane(content);
        progress.pack();
        progress.setLocationRelativeTo(frame);
        SwingWorker<String, Void> worker = new SwingWorker<>() {
            @Override
            protected String doInBackground() throws Exception {
                return transfer.call();
            }

            @Override
            protected void done() {
                progress.dispose();
            }
        };
        worker.execute();
        progress.setVisible(true);
        JobApplication selected = applications.getSelectedValue();
        reload(selected == null ? null : selected.id);
        try {
            JOptionPane.showMessageDialog(frame, worker.get(), title, JOptionPane.INFORMATION_MESSAGE);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException exception) {
            showError(exception.getCause().getMessage());
        }
    }

    private JPanel details() {
        JPanel header = new JPanel(new BorderLayout(12, 0));
        header.setOpaque(false);
        title.setFont(BODY.deriveFont(Font.BOLD, 22f));
        style(title, () -> title.setForeground(theme.ink));
        header.add(title, BorderLayout.CENTER);
        header.add(editJob, BorderLayout.EAST);
        checkPosting.addActionListener(event -> checkSelectedPosting());

        JPanel posting = fieldRows();
        posting.add(detailField("Link", link));
        posting.add(detailField("Source", source));
        posting.add(detailField("Recruiter / contact", contact));
        posting.add(detailField("Posted on", posted));
        posting.add(detailField("Posting age", age));
        posting.add(detailField("Category", fieldAction(category, editCategory)));
        editCategory.addActionListener(event -> changeCategory());
        posting.add(detailField("Last posting check", fieldAction(lastCheck, checkHistory)));
        posting.add(actionRow(checkPosting));
        checkHistory.addActionListener(event -> showCheckHistory());

        JPanel summary = fieldRows();
        status.setFont(BODY);
        summary.add(detailField("Status", fieldAction(status, saveStatus)));
        summary.add(detailField("Applied on", applied));
        summary.add(detailField("Next action", nextAction));
        saveStatus.addActionListener(event -> saveStatus());

        JPanel activity = fieldRows();
        activity.add(detailField("Follow-up", fieldAction(followUp, editFollowUp)));
        activity.add(actionRow(interviews, timeline, archive));
        interviews.addActionListener(event -> editInterviews());
        archive.addActionListener(event -> toggleArchive());
        timeline.addActionListener(event -> showTimeline());
        editFollowUp.addActionListener(event -> editFollowUp());

        attachments.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        style(attachments, () -> {
            attachments.setBackground(theme.surface);
            attachments.setSelectionBackground(theme.selected);
            attachments.setSelectionForeground(theme.ink);
        });
        attachments.getAccessibleContext().setAccessibleName("Attachments");
        attachments.setCellRenderer((list, path, index, selected, focused) -> {
            Component cell = attachmentRenderer.getListCellRendererComponent(list,
                    path.getFileName(), index, selected, focused);
            cell.setFont(BODY);
            return cell;
        });
        attachments.addListSelectionListener(event -> updateControls());
        JScrollPane attachmentList = listPane(attachments);
        attachmentList.setPreferredSize(new Dimension(120, 115));
        addFile.addActionListener(event -> addAttachment());
        removeFile.addActionListener(event -> removeAttachment());

        JPanel attachmentSection = new JPanel(new BorderLayout(0, 8));
        attachmentSection.setOpaque(false);
        attachmentSection.add(attachmentList, BorderLayout.CENTER);
        attachmentSection.add(actionRow(addFile, removeFile), BorderLayout.SOUTH);

        JPanel sections = new JPanel();
        sections.setOpaque(false);
        sections.setLayout(new BoxLayout(sections, BoxLayout.Y_AXIS));
        sections.add(new Disclosure("Posting details", TrackerIcon.DOCUMENT, posting));
        sections.add(Box.createVerticalStrut(8));
        sections.add(new Disclosure("Activity", TrackerIcon.ACTIVITY, activity));
        sections.add(Box.createVerticalStrut(8));
        sections.add(new Disclosure("Attachments", TrackerIcon.ATTACHMENT, attachmentSection));

        selectedDetails = new JPanel(new BorderLayout(0, 16));
        selectedDetails.setOpaque(false);
        selectedDetails.add(summary, BorderLayout.NORTH);
        selectedDetails.add(sections, BorderLayout.CENTER);
        ScrollColumn column = new ScrollColumn();
        column.add(selectedDetails, BorderLayout.NORTH);
        JScrollPane scroller = new JScrollPane(column);
        scroller.setBorder(BorderFactory.createEmptyBorder());
        scroller.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        style(scroller, () -> scroller.getViewport().setBackground(theme.surface));
        scroller.getVerticalScrollBar().setUnitIncrement(18);

        JPanel identity = new JPanel(new BorderLayout(0, 3));
        identity.setOpaque(false);
        identity.add(header, BorderLayout.NORTH);
        company.setBorder(BorderFactory.createEmptyBorder());
        style(company, () -> {
            company.setBackground(theme.surface);
            company.setForeground(theme.muted);
        });
        identity.add(company, BorderLayout.CENTER);

        JPanel details = card(18);
        details.add(identity, BorderLayout.NORTH);
        details.add(scroller, BorderLayout.CENTER);
        return details;
    }

    private static JPanel fieldRows() {
        JPanel fields = new JPanel(new GridLayout(0, 1, 0, 7));
        fields.setOpaque(false);
        return fields;
    }

    private static JPanel actionRow(JButton... actions) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEADING, 8, 0));
        row.setOpaque(false);
        for (JButton action : actions) {
            row.add(action);
        }
        return row;
    }

    private static JPanel fieldAction(JComponent field, JButton action) {
        JPanel row = new JPanel(new BorderLayout(8, 0));
        row.setOpaque(false);
        row.add(field, BorderLayout.CENTER);
        row.add(action, BorderLayout.EAST);
        return row;
    }

    private void refreshFilters() {
        JobApplication selected = applications.getSelectedValue();
        showFilteredApplications(selected == null ? null : selected.id);
    }

    private void reload(UUID selectedId) {
        try {
            records = store.list();
            CategoryFilter previous = (CategoryFilter) categoryFilter.getSelectedItem();
            CategoryFilter all = new CategoryFilter(null);
            var options = new DefaultComboBoxModel<CategoryFilter>();
            options.addElement(all);
            options.addElement(new CategoryFilter(""));
            records.stream().map(job -> job.category).filter(value -> !value.isEmpty())
                    .distinct().map(CategoryFilter::new).forEach(options::addElement);
            if (previous != null && previous.value() != null
                    && options.getIndexOf(previous) >= 0
                    && (selectedId == null || records.stream().anyMatch(job ->
                            job.id.equals(selectedId) && job.category.equals(previous.value())))) {
                options.setSelectedItem(previous);
            }
            categoryFilter.setModel(options);
            showFilteredApplications(selectedId);
        } catch (IOException exception) {
            showError(exception.getMessage());
            showSelection();
        }
    }

    private void showFilteredApplications(UUID selectedId) {
        CategoryFilter filter = (CategoryFilter) categoryFilter.getSelectedItem();
        int activeFilters = filter != null && filter.value() != null ? 1 : 0;
        if (statusFilter.getSelectedIndex() > 0) activeFilters++;
        if (groupBySource.isSelected()) activeFilters++;
        if (archivedOnly.isSelected()) activeFilters++;
        sidebarFilters.setCaption(activeFilters == 0 ? "Filters" : "Filters (" + activeFilters + " active)");
        jobs.clear();
        int selected = 0;
        List<JobApplication> ordered = groupBySource.isSelected()
                ? records.stream().sorted(JobApplication.BY_SOURCE).toList() : records;
        for (JobApplication job : ordered) {
            if (job.activity.archived() == archivedOnly.isSelected()
                    && (filter == null || filter.value() == null || filter.value().equals(job.category))
                    && (!(statusFilter.getSelectedItem() instanceof ApplicationStatus selectedStatus)
                            || job.status == selectedStatus)
                    && job.matchesSearch(search.getText())) {
                if (job.id.equals(selectedId)) {
                    selected = jobs.size();
                }
                jobs.addElement(job);
            }
        }
        if (jobs.isEmpty()) {
            showSelection();
        } else {
            applications.setSelectedIndex(selected);
            applications.ensureIndexIsVisible(selected);
        }
    }

    private void showSelection() {
        JobApplication job = applications.getSelectedValue();
        title.setText(job == null ? "No applications to show" : job.title);
        title.setToolTipText(job == null ? null : job.title);
        link.setText(job == null ? "" : job.link.toString());
        source.setText(job == null ? "" : job.source);
        company.setText(job == null ? "" : job.activity.company());
        company.setVisible(job != null && !job.activity.company().isBlank());
        contact.setText(job == null ? "" : job.activity.contact());
        posted.setText(job == null ? "" : job.formattedPostingDate());
        applied.setText(job == null ? "" : job.appliedOn == null ? "Date not recorded" : job.formattedAppliedDate());
        nextAction.setText(job == null ? "" : nextActionLabel(job));
        nextAction.setToolTipText(job == null ? null : nextAction.getText());
        age.setText(job == null ? "" : job.ageOn(LocalDate.now()));
        category.setText(job == null ? "" : JobApplication.categoryLabel(job.category));
        followUp.setText(job == null ? "" : followUpLabel(job.followUpOn));
        showLastCheck(job);
        status.setSelectedItem(job == null ? null : job.status);
        archive.setText(job != null && job.activity.archived() ? "Unarchive" : "Archive");
        files.clear();
        if (job != null) {
            refreshAttachments(job);
        }
        updateControls();
    }

    private void updateControls() {
        boolean selected = applications.getSelectedValue() != null;
        selectedDetails.setVisible(selected);
        editJob.setVisible(selected);
        status.setEnabled(selected);
        saveStatus.setEnabled(selected);
        timeline.setEnabled(selected);
        interviews.setEnabled(selected);
        archive.setEnabled(selected);
        editJob.setEnabled(selected);
        editFollowUp.setEnabled(selected);
        checkHistory.setEnabled(selected);
        checkPosting.setEnabled(selected && !checkingPosting);
        editCategory.setEnabled(selected);
        addFile.setEnabled(selected && !copyingFile);
        removeFile.setEnabled(selected && attachments.getSelectedValue() != null);
    }

    private static String nextActionLabel(JobApplication job) {
        if (job.activity.archived()) {
            return "Archived";
        }
        LocalDateTime now = LocalDateTime.now();
        var next = job.activity.interviews().stream()
                .filter(interview -> !interview.scheduledAt().isBefore(now))
                .min(Comparator.comparing(ApplicationActivity.Interview::scheduledAt)).orElse(null);
        if (job.followUpOn != null && (next == null
                || !job.followUpOn.isAfter(next.scheduledAt().toLocalDate()))) {
            return "Follow-up  |  " + followUpLabel(job.followUpOn);
        }
        return next == null ? "Nothing scheduled" : "Interview  |  " + InterviewDialog.label(next);
    }

    private void checkSelectedPosting() {
        JobApplication job = applications.getSelectedValue();
        if (job == null) {
            return;
        }
        checkingPosting = true;
        checkPosting.setText("Checking...");
        updateControls();
        new SwingWorker<PostingCheck, Void>() {
            @Override
            protected PostingCheck doInBackground() {
                return PostingCheck.check(job);
            }

            @Override
            protected void done() {
                checkingPosting = false;
                checkPosting.setText("Check posting");
                updateControls();
                try {
                    PostingCheck result = get();
                    try {
                        store.recordCheck(job, result);
                        showLastCheck(applications.getSelectedValue());
                    } catch (IOException exception) {
                        showError("Could not save the posting check to history. " + exception.getMessage());
                    }
                    JTextArea message = new JTextArea(
                            job.title + "\n\n" + result.summary() + "\n" + result.explanation(), 0, 42);
                    message.setEditable(false);
                    message.setOpaque(false);
                    message.setFont(BODY);
                    message.setLineWrap(true);
                    message.setWrapStyleWord(true);
                    JOptionPane.showMessageDialog(frame, message, "Posting check",
                            JOptionPane.INFORMATION_MESSAGE);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    showError("Could not verify the posting.");
                }
            }
        }.execute();
    }

    private void showApplicationForm(JobApplication existing) {
        boolean adding = existing == null;
        JTextField urlInput = new JTextField(32);
        JTextField titleInput = new JTextField();
        JTextField sourceInput = new JTextField();
        JTextField companyInput = new JTextField();
        JTextField contactInput = new JTextField();
        JTextField dateInput = new JTextField();
        JTextField appliedInput = new JTextField();
        JComboBox<String> categoryInput = categoryInput("");
        JPanel fields = new JPanel(new GridLayout(0, 1, 0, 8));
        JButton fetch = new ActionButton("Fetch details", false);
        JPanel linkControls = new JPanel(new BorderLayout(8, 0));
        linkControls.add(urlInput, BorderLayout.CENTER);
        linkControls.add(fetch, BorderLayout.EAST);
        fields.add(labeled("Posting link", linkControls));
        fields.add(labeled("Job title (optional)", titleInput));
        fields.add(labeled("Source (defaults to domain)", sourceInput));
        fields.add(labeled("Posting date (DD-MM-YYYY)", dateInput));
        fields.add(labeled("Applied on (DD-MM-YYYY)", appliedInput));
        fields.add(labeled("Company (optional)", companyInput));
        fields.add(labeled("Recruiter / contact (optional)", contactInput));
        if (adding) {
            fields.add(labeled("Category (optional)", categoryInput));
        } else {
            urlInput.setText(existing.link.toString());
            titleInput.setText(existing.title);
            sourceInput.setText(existing.source);
            dateInput.setText(existing.formattedPostingDate());
            appliedInput.setText(existing.formattedAppliedDate());
            companyInput.setText(existing.activity.company());
            contactInput.setText(existing.activity.contact());
        }
        JLabel feedback = new JLabel(adding ? " " : "Fetch can refresh the saved title, source, and date.");
        JPanel form = new JPanel(new BorderLayout(0, 8));
        form.setBorder(BorderFactory.createEmptyBorder(8, 4, 8, 4));
        form.add(fields, BorderLayout.CENTER);
        form.add(feedback, BorderLayout.SOUTH);
        fetch.addActionListener(event -> fetchDetails(urlInput, titleInput, sourceInput,
                dateInput, fetch, feedback, !adding));
        String dialogTitle = adding ? "Add application" : "Edit application";
        while (JOptionPane.showConfirmDialog(frame, form, dialogTitle,
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            try {
                var url = JobApplication.postingLink(urlInput.getText().trim());
                var date = JobApplication.parsePostingDate(dateInput.getText().trim());
                String newTitle = titleInput.getText().trim();
                String newSource = sourceInput.getText().trim();
                JobApplication job = (adding
                        ? JobApplication.create(url, newTitle, newSource, date,
                                categoryInput.getEditor().getItem().toString())
                        : existing.withPostingDetails(url, newTitle, newSource, date))
                        .withAppliedOn(appliedInput.getText());
                job = job.withActivity(job.activity.withEmployer(companyInput.getText(), contactInput.getText()));
                UUID editedId = job.id;
                JobApplication duplicate = store.list().stream()
                        .filter(saved -> !saved.id.equals(editedId) && saved.matchesLink(url))
                        .findFirst().orElse(null);
                if (duplicate != null && (adding || !existing.matchesLink(url))) {
                    Object[] choices = {"Open existing", "Save separately", "Keep editing"};
                    int choice = JOptionPane.showOptionDialog(frame,
                            "This link is already saved for " + duplicate.title + ".",
                            "Duplicate posting link", JOptionPane.DEFAULT_OPTION,
                            JOptionPane.QUESTION_MESSAGE, null, choices, choices[0]);
                    if (choice == 0) {
                        reveal(duplicate);
                        return;
                    }
                    if (choice != 1) {
                        continue;
                    }
                }
                store.save(job);
                reveal(job);
                return;
            } catch (DateTimeParseException exception) {
                showError("Enter dates in DD-MM-YYYY format. Applied on can be left blank.");
            } catch (IOException | IllegalArgumentException exception) {
                showError(exception.getMessage());
            }
        }
    }

    private void reveal(JobApplication job) {
        archivedOnly.setSelected(job.activity.archived());
        if (!job.matchesSearch(search.getText())) {
            search.setText("");
        }
        if (statusFilter.getSelectedItem() instanceof ApplicationStatus selectedStatus
                && job.status != selectedStatus) {
            statusFilter.setSelectedIndex(0);
        }
        reload(job.id);
    }

    private static String followUpLabel(LocalDate date) {
        if (date == null) {
            return "No follow-up scheduled";
        }
        LocalDate today = LocalDate.now();
        String label = JobApplication.formatPostingDate(date);
        if (date.isBefore(today)) {
            return label + " (overdue)";
        }
        return date.equals(today) ? label + " (today)" : label;
    }

    private record AgendaEntry(JobApplication job, LocalDateTime time, String label) {}

    private void showAgenda() {
        var scheduled = new ArrayList<AgendaEntry>();
        LocalDateTime now = LocalDateTime.now();
        for (JobApplication job : records) {
            if (job.activity.archived()) {
                continue;
            }
            if (job.followUpOn != null) {
                scheduled.add(new AgendaEntry(job, job.followUpOn.atStartOfDay(),
                        followUpLabel(job.followUpOn) + "  |  Follow-up  |  " + job.title));
            }
            for (var interview : job.activity.interviews()) {
                if (!interview.scheduledAt().isBefore(now)) {
                    scheduled.add(new AgendaEntry(job, interview.scheduledAt(),
                            InterviewDialog.label(interview) + "  |  Interview  |  " + job.title));
                }
            }
        }
        scheduled.sort(Comparator.comparing(AgendaEntry::time));
        if (scheduled.isEmpty()) {
            JOptionPane.showMessageDialog(frame, "No follow-ups or upcoming interviews.", "Agenda",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JList<String> entries = new JList<>(scheduled.stream()
                .map(AgendaEntry::label).toArray(String[]::new));
        entries.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        entries.setSelectedIndex(0);
        JScrollPane pane = new JScrollPane(entries);
        pane.setPreferredSize(new Dimension(550, 250));
        if (JOptionPane.showConfirmDialog(frame, pane, "Agenda",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION
                && entries.getSelectedIndex() >= 0) {
            reveal(scheduled.get(entries.getSelectedIndex()).job());
        }
    }

    private void toggleArchive() {
        JobApplication job = applications.getSelectedValue();
        if (job == null) {
            return;
        }
        try {
            store.save(job.withActivity(job.activity.withArchived(!job.activity.archived())));
            reload(null);
        } catch (IOException exception) {
            showError(exception.getMessage());
        }
    }

    private void editInterviews() {
        JobApplication job = applications.getSelectedValue();
        if (job == null) {
            return;
        }
        var updated = InterviewDialog.show(frame, job.activity.interviews());
        if (updated != null) {
            try {
                store.save(job.withActivity(job.activity.withInterviews(updated)));
                reload(job.id);
            } catch (IOException exception) {
                showError(exception.getMessage());
            }
        }
    }

    private void showTimeline() {
        JobApplication job = applications.getSelectedValue();
        if (job == null) {
            return;
        }
        var changes = job.activity.statusChanges();
        JTextArea content = new JTextArea(12, 45);
        if (changes.isEmpty()) {
            content.setText("Current status: " + job.status + "\nNo status dates recorded yet.");
        } else {
            var latest = changes.getLast();
            long days = Math.max(0, Duration.between(latest.time(), Instant.now()).toDays());
            String duration = days == 0 ? "less than one day" : days + (days == 1 ? " day" : " days");
            content.append("Current status: " + job.status + " for " + duration + "\n\n");
            for (var change : changes.reversed()) {
                String transition = change.from() == change.to() ? change.to().toString()
                        : change.from() + " → " + change.to();
                content.append(formatTime(change.time()) + "  |  " + transition + "\n");
            }
        }
        content.setEditable(false);
        content.setCaretPosition(0);
        JOptionPane.showMessageDialog(frame, new JScrollPane(content), "Status timeline", JOptionPane.PLAIN_MESSAGE);
    }

    private void showSourcePerformance() {
        JTextField from = new JTextField();
        JTextField through = new JTextField();
        JPanel dates = new JPanel(new GridLayout(0, 1, 0, 6));
        dates.add(labeled("Applied from (DD-MM-YYYY)", from));
        dates.add(labeled("Applied through (DD-MM-YYYY)", through));
        PerformanceTable model = new PerformanceTable();
        JTable table = new JTable(model);
        table.setAutoCreateRowSorter(true);
        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new Dimension(570, 245));
        JPanel filters = new JPanel(new BorderLayout(8, 0));
        filters.add(dates, BorderLayout.CENTER);
        JButton apply = new JButton("Apply dates");
        filters.add(apply, BorderLayout.EAST);
        JLabel feedback = new JLabel();
        Runnable refresh = () -> {
            try {
                LocalDate start = from.getText().isBlank() ? null : JobApplication.parsePostingDate(from.getText().strip());
                LocalDate end = through.getText().isBlank() ? null : JobApplication.parsePostingDate(through.getText().strip());
                if (start != null && end != null && start.isAfter(end)) {
                    feedback.setText("The start date must be on or before the end date.");
                    return;
                }
                model.setRows(SourcePerformance.summarize(records, start, end));
                feedback.setText(start == null && end == null
                        ? "Includes archived applications and applications without an applied date."
                        : "Includes archived applications. Only records with an applied date are counted.");
            } catch (DateTimeParseException exception) {
                feedback.setText("Enter dates in DD-MM-YYYY format or leave them blank.");
            }
        };
        apply.addActionListener(event -> refresh.run());
        from.addActionListener(event -> refresh.run());
        through.addActionListener(event -> refresh.run());
        refresh.run();
        JPanel content = new JPanel(new BorderLayout(0, 10));
        content.add(filters, BorderLayout.NORTH);
        content.add(scroll, BorderLayout.CENTER);
        content.add(feedback, BorderLayout.SOUTH);
        JOptionPane.showMessageDialog(frame, content, "Source performance", JOptionPane.PLAIN_MESSAGE);
    }

    @SuppressWarnings("serial")
    private static final class PerformanceTable extends AbstractTableModel {
        private final String[] columns = {"Source", "Applied", "Interviewed", "Offered"};
        private List<SourcePerformance.Row> rows = List.of();

        void setRows(List<SourcePerformance.Row> rows) {
            this.rows = rows;
            fireTableDataChanged();
        }

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return columns.length; }
        @Override public String getColumnName(int column) { return columns[column]; }
        @Override public Class<?> getColumnClass(int column) { return column == 0 ? String.class : Integer.class; }

        @Override
        public Object getValueAt(int row, int column) {
            var result = rows.get(row);
            return switch (column) {
                case 0 -> result.source();
                case 1 -> result.applied();
                case 2 -> result.interviewed();
                case 3 -> result.offered();
                default -> throw new IndexOutOfBoundsException(column);
            };
        }
    }

    private void editFollowUp() {
        JobApplication job = applications.getSelectedValue();
        if (job == null) {
            return;
        }
        JTextField date = new JTextField(job.followUpOn == null ? "" : JobApplication.formatPostingDate(job.followUpOn));
        JTextArea notes = new JTextArea(job.notes, 7, 42);
        notes.setLineWrap(true);
        notes.setWrapStyleWord(true);
        notes.setFont(BODY);
        JPanel form = new JPanel(new BorderLayout(0, 8));
        form.add(labeled("Follow-up date (DD-MM-YYYY)", date), BorderLayout.NORTH);
        form.add(labeled("Notes", new JScrollPane(notes)), BorderLayout.CENTER);
        while (JOptionPane.showConfirmDialog(frame, form, "Follow-up and notes",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            try {
                String value = date.getText().strip();
                store.save(job.withFollowUp(value.isEmpty() ? null : JobApplication.parsePostingDate(value),
                        notes.getText()));
                reload(job.id);
                return;
            } catch (DateTimeParseException exception) {
                showError("Enter a valid follow-up date in DD-MM-YYYY format or leave it blank.");
            } catch (IOException exception) {
                showError(exception.getMessage());
            }
        }
    }

    private static String checkTime(ApplicationStore.RecordedCheck check) {
        return formatTime(check.checkedAt());
    }

    private static String formatTime(Instant instant) {
        return DateTimeFormatter.ofPattern("dd-MM-uuuu HH:mm").withZone(ZoneId.systemDefault())
                .format(instant);
    }

    private void showLastCheck(JobApplication job) {
        lastCheck.setText("");
        if (job != null) {
            try {
                var checks = store.checkHistory(job);
                if (checks.isEmpty()) {
                    lastCheck.setText("Never checked");
                } else {
                    var latest = checks.getLast();
                    lastCheck.setText(checkTime(latest) + "  |  " + latest.result().summary());
                }
            } catch (IOException exception) {
                lastCheck.setText("History unavailable");
            }
        }
    }

    private void showCheckHistory() {
        JobApplication job = applications.getSelectedValue();
        if (job == null) {
            return;
        }
        try {
            var checks = store.checkHistory(job);
            JTextArea content = new JTextArea(12, 45);
            for (var check : checks.reversed()) {
                content.append(checkTime(check) + "  |  " + check.result().summary()
                        + "\n" + check.result().explanation() + "\n\n");
            }
            if (checks.isEmpty()) {
                content.setText("This posting has not been checked yet.");
            }
            content.setEditable(false);
            content.setLineWrap(true);
            content.setWrapStyleWord(true);
            content.setCaretPosition(0);
            JOptionPane.showMessageDialog(frame, new JScrollPane(content), "Posting check history",
                    JOptionPane.PLAIN_MESSAGE);
        } catch (IOException exception) {
            showError(exception.getMessage());
        }
    }

    private void fetchDetails(JTextField urlInput, JTextField titleInput, JTextField sourceInput,
                              JTextField dateInput, JButton fetch, JLabel feedback,
                              boolean refreshExisting) {
        java.net.URI url;
        String enteredLink = urlInput.getText().strip();
        try {
            url = JobApplication.postingLink(enteredLink);
        } catch (IllegalArgumentException exception) {
            feedback.setText(exception.getMessage());
            return;
        }
        String originalTitle = titleInput.getText();
        String originalSource = sourceInput.getText();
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
                    String fetchedDate = details.postedOn() == null ? ""
                            : JobApplication.formatPostingDate(details.postedOn());
                    applyFetchedValue(dateInput, originalDate, fetchedDate, refreshExisting);
                    feedback.setText(details.title().isBlank() || fetchedDate.isBlank()
                            ? "Some details were unavailable. Review the fields before saving."
                            : "Review the details before saving.");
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
        }
    }

    private void saveStatus() {
        JobApplication job = applications.getSelectedValue();
        if (job == null) {
            return;
        }
        try {
            store.save(job.withStatus((ApplicationStatus) status.getSelectedItem()));
            reload(job.id);
        } catch (IOException exception) {
            showError(exception.getMessage());
        }
    }

    private void changeCategory() {
        JobApplication job = applications.getSelectedValue();
        if (job == null) {
            return;
        }
        JComboBox<String> input = categoryInput(job.category);
        if (JOptionPane.showConfirmDialog(frame, labeled("Category (blank to clear)", input),
                "Change category", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            try {
                store.save(job.withCategory(input.getEditor().getItem().toString()));
                reload(job.id);
            } catch (IOException exception) {
                showError(exception.getMessage());
            }
        }
    }

    private JComboBox<String> categoryInput(String selected) {
        JComboBox<String> input = new JComboBox<>();
        input.setEditable(true);
        input.addItem("");
        records.stream().map(job -> job.category).filter(value -> !value.isEmpty())
                .distinct().forEach(input::addItem);
        input.setSelectedItem(selected);
        return input;
    }

    private void addAttachment() {
        JobApplication job = applications.getSelectedValue();
        JFileChooser chooser = new JFileChooser();
        if (job == null || chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path sourceFile = chooser.getSelectedFile().toPath();
        copyingFile = true;
        addFile.setText("Copying file...");
        updateControls();
        // Copy large files without blocking the window.
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws IOException {
                store.addAttachment(job, sourceFile);
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                    JobApplication selected = applications.getSelectedValue();
                    if (selected != null && job.id.equals(selected.id)) {
                        refreshAttachments(job);
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    showError(exception.getCause().getMessage());
                } finally {
                    copyingFile = false;
                    addFile.setText("Add file");
                    updateControls();
                }
            }
        }.execute();
    }

    private void removeAttachment() {
        JobApplication job = applications.getSelectedValue();
        Path file = attachments.getSelectedValue();
        if (job != null && file != null && JOptionPane.showConfirmDialog(frame,
                "Remove " + file.getFileName() + " from this application?",
                "Remove attachment", JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
            try {
                store.removeAttachment(job, file);
                refreshAttachments(job);
            } catch (IOException exception) {
                showError(exception.getMessage());
            }
        }
    }

    private void refreshAttachments(JobApplication job) {
        try {
            var updated = store.attachments(job);
            files.clear();
            updated.forEach(files::addElement);
        } catch (IOException exception) {
            showError(exception.getMessage());
        }
    }

    private void showError(String message) {
        JOptionPane.showMessageDialog(frame, message, "Job Application Tracker",
                JOptionPane.ERROR_MESSAGE);
    }

    private TrackerTheme initialTheme() {
        TrackerTheme saved = preferences.getBoolean("darkTheme", false) ? TrackerTheme.DARK : TrackerTheme.LIGHT;
        saved.install();
        return saved;
    }

    private static void style(JComponent component, Runnable appearance) {
        component.putClientProperty(THEME_STYLE, appearance);
        appearance.run();
    }

    private static void refreshTheme(Component component) {
        if (component instanceof JComponent swing
                && swing.getClientProperty(THEME_STYLE) instanceof Runnable appearance) {
            appearance.run();
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                refreshTheme(child);
            }
        }
    }

    private JTextField readOnlyField() {
        JTextField field = new JTextField();
        field.setEditable(false);
        style(field, () -> {
            field.setBackground(theme.canvas);
            field.setForeground(theme.ink);
        });
        field.setFont(BODY);
        field.setBorder(BorderFactory.createEmptyBorder(6, 9, 6, 9));
        return field;
    }

    private JPanel labeled(String text, JComponent component) {
        return labeled(text, component, 205);
    }

    private JPanel detailField(String text, JComponent component) {
        return labeled(text, component, 132);
    }

    private JPanel labeled(String text, JComponent component, int labelWidth) {
        JPanel row = new JPanel(new BorderLayout(8, 0));
        row.setOpaque(false);
        JLabel label = new JLabel(text);
        label.setLabelFor(component);
        label.setFont(BODY);
        style(label, () -> label.setForeground(theme.muted));
        label.setPreferredSize(new Dimension(labelWidth, label.getPreferredSize().height));
        component.setFont(BODY);
        row.add(label, BorderLayout.WEST);
        row.add(component, BorderLayout.CENTER);
        return row;
    }

    private JLabel heading(String text, int size) {
        JLabel label = new JLabel(text);
        style(label, () -> label.setForeground(theme.ink));
        label.setFont(BODY.deriveFont(Font.BOLD, (float) size));
        return label;
    }

    private JPanel card(int padding) {
        JPanel panel = new JPanel(new BorderLayout(0, 12));
        style(panel, () -> {
            panel.setBackground(theme.surface);
            panel.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(theme.border),
                    BorderFactory.createEmptyBorder(padding, padding, padding, padding)));
        });
        return panel;
    }

    private JScrollPane listPane(JList<?> list) {
        JScrollPane pane = new JScrollPane(list);
        pane.setBorder(BorderFactory.createEmptyBorder());
        style(pane, () -> pane.getViewport().setBackground(theme.surface));
        return pane;
    }

    @SuppressWarnings("serial")
    private final class Disclosure extends JPanel {
        private final JToggleButton toggle = new JToggleButton();
        private final JComponent body;
        private String caption;

        Disclosure(String caption, TrackerIcon icon, JComponent content) {
            super(new BorderLayout());
            setOpaque(false);
            style(this, () -> setBorder(BorderFactory.createLineBorder(theme.border)));
            toggle.setHorizontalAlignment(SwingConstants.LEADING);
            toggle.setContentAreaFilled(false);
            toggle.setFont(BODY.deriveFont(Font.BOLD));
            toggle.setIcon(icon);
            toggle.setSelectedIcon(icon);
            toggle.setIconTextGap(8);
            toggle.setMargin(new java.awt.Insets(8, 11, 8, 11));
            style(toggle, () -> toggle.setForeground(theme.ink));
            body = new JPanel(new BorderLayout());
            body.setOpaque(false);
            body.setBorder(BorderFactory.createEmptyBorder(4, 10, 10, 10));
            body.add(content, BorderLayout.CENTER);
            body.setVisible(false);
            toggle.addActionListener(event -> {
                body.setVisible(toggle.isSelected());
                setCaption(this.caption);
                revalidate();
                repaint();
            });
            setCaption(caption);
            add(toggle, BorderLayout.NORTH);
            add(body, BorderLayout.CENTER);
        }

        void setCaption(String text) {
            caption = text;
            toggle.setText(text + (toggle.isSelected() ? "  ▾" : "  ▸"));
            toggle.getAccessibleContext().setAccessibleName(text);
        }
    }

    @SuppressWarnings("serial")
    private static final class ScrollColumn extends JPanel implements Scrollable {
        ScrollColumn() {
            super(new BorderLayout());
            setOpaque(false);
        }

        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) { return 18; }
        @Override public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
            return Math.max(18, visible.height - 18);
        }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    @SuppressWarnings("serial")
    private final class ApplicationRow extends JPanel implements ListCellRenderer<JobApplication> {
        private final JLabel jobTitle = heading("", 14);
        private final JLabel category = new JLabel();
        private final JLabel status = new JLabel();
        private final JLabel sourceHeading = heading("", 13);
        private final JPanel entry = new JPanel(new BorderLayout(8, 0));

        ApplicationRow() {
            super(new BorderLayout());
            setOpaque(false);
            sourceHeading.setBorder(BorderFactory.createEmptyBorder(12, 9, 4, 9));
            add(sourceHeading, BorderLayout.NORTH);
            JPanel text = new JPanel(new GridLayout(0, 1, 0, 3));
            text.setOpaque(false);
            text.add(jobTitle);
            text.add(category);
            entry.add(text, BorderLayout.CENTER);
            entry.add(status, BorderLayout.EAST);
            add(entry, BorderLayout.CENTER);
            category.setFont(BODY.deriveFont(12f));
            status.setFont(BODY.deriveFont(Font.BOLD, 12f));
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends JobApplication> list,
                JobApplication job, int index, boolean selected, boolean focused) {
            jobTitle.setText(job.title);
            String categoryLabel = JobApplication.categoryLabel(job.category);
            category.setText(job.activity.company().isEmpty() ? categoryLabel
                    : job.activity.company() + " | " + categoryLabel);
            status.setText(job.status.toString());
            boolean firstInSource = groupBySource.isSelected() && (index <= 0
                    || !job.source.equalsIgnoreCase(list.getModel().getElementAt(index - 1).source));
            sourceHeading.setVisible(firstInSource);
            sourceHeading.setText(firstInSource ? job.source : "");
            sourceHeading.setForeground(theme.ink);
            getAccessibleContext().setAccessibleName(job.title + ", " + category.getText()
                    + ", " + job.source + ", " + job.status);
            jobTitle.setForeground(theme.ink);
            category.setForeground(theme.muted);
            status.setForeground(selected ? theme.accent : theme.muted);
            entry.setBackground(selected ? theme.selected : theme.surface);
            entry.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(focused ? theme.accent : entry.getBackground()),
                    BorderFactory.createEmptyBorder(10, 8, 10, 8)));
            return this;
        }
    }

    @SuppressWarnings("serial")
    private final class ActionButton extends JButton {
        private final boolean primary;

        ActionButton(String label, boolean primary) {
            super(label);
            this.primary = primary;
            setFont(BODY.deriveFont(Font.BOLD));
            style(this, () -> setForeground(primary ? Color.WHITE : theme.ink));
            setContentAreaFilled(false);
            setFocusPainted(false);
            setRolloverEnabled(true);
            setBorder(BorderFactory.createEmptyBorder(7, 12, 7, 12));
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D shape = (Graphics2D) graphics.create();
            shape.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Color fill = theme.canvas;
            if (isEnabled()) {
                fill = primary ? theme.primaryButton : theme.surface;
                if (getModel().isRollover() || getModel().isPressed()) {
                    fill = primary ? theme.primaryButton.darker() : theme.selected;
                }
            }
            shape.setColor(fill);
            shape.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
            if (!primary || hasFocus()) {
                shape.setColor(hasFocus() && primary ? Color.WHITE : hasFocus() ? theme.accent : theme.border);
                shape.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 10, 10);
            }
            shape.dispose();
            super.paintComponent(graphics);
        }
    }
}
