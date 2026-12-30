import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.dnd.DropTargetAdapter;
import java.awt.dnd.DropTargetDragEvent;
import java.awt.dnd.DropTargetDropEvent;
import java.awt.dnd.DropTargetEvent;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.TooManyListenersException;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Callable;
import java.util.function.Supplier;
import java.util.prefs.Preferences;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.text.DefaultCaret;

final class TrackerWindow {
    /** Lines up the details with the text of the next step. */
    private static final int SECTION_INSET = 14;

    private final Preferences preferences = Preferences.userRoot().node("JobApplicationTracker");
    private final TrackerUi widgets = new TrackerUi(
            preferences.getBoolean("darkTheme", false) ? TrackerTheme.DARK : TrackerTheme.LIGHT);
    private final ApplicationStore store;
    private final Supplier<String> clipboard;
    private final JFrame frame = new JFrame("Job Application Tracker " + App.VERSION);
    private final DefaultListModel<JobApplication> jobs = new DefaultListModel<>();
    @SuppressWarnings("serial")
    private final JList<JobApplication> applications = new JList<>(jobs) {
        // Shorten long titles instead of pushing the status out of view.
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
    };
    private enum Page { APPLICATIONS, AGENDA, ARCHIVED }

    private Page page = Page.APPLICATIONS;
    private final CardLayout cards = new CardLayout();
    private final JPanel pages = new JPanel(cards);
    private final Map<Page, TrackerUi.NavigationButton> navigation = new EnumMap<>(Page.class);
    private final AgendaPanel agenda;
    private final JLabel listHeading = widgets.heading("Applications", 17);
    private final JButton moreFilters = widgets.button("More filters", false);
    private final JButton clearFilters = widgets.linkButton("Clear search and filters");
    private final Map<ApplicationStatus, JToggleButton> statusFilters = new EnumMap<>(ApplicationStatus.class);
    private final JToggleButton allStatuses = widgets.chip("All");
    /** The status, category, workplace, and archive filters. A null value matches everything. */
    private ApplicationStatus statusFilter;
    private String categoryFilter;
    private JobTerms.Workplace workplaceFilter;
    private boolean groupBySource;
    private ApplicationOrder order = ApplicationOrder.named(preferences.get("listOrder", ""));
    private boolean archivedView;
    private final JTextField search = widgets.input();
    private List<JobApplication> records = List.of();
    private List<Path> reportedDamage = List.of();
    private final DefaultListModel<Path> files = new DefaultListModel<>();
    @SuppressWarnings("serial")
    private final JList<Path> attachments = new JList<>(files) {
        /** Places the actions at the end of the selected row. */
        @Override
        public void doLayout() {
            Rectangle row = getSelectedIndex() < 0 ? null : getCellBounds(getSelectedIndex(), getSelectedIndex());
            if (row != null) {
                Dimension size = fileActions.getPreferredSize();
                fileActions.setBounds(row.x + row.width - size.width, row.y + (row.height - size.height) / 2,
                        size.width, size.height);
            }
        }
    };
    private final JLabel title = new JLabel("Select an application");
    private final JTextField company = widgets.readOnlyField();
    private final JPanel facts = new TrackerUi.Columns(240, 20, 8, 2, 1);
    private final JLabel notesHeading = sectionHeading("Notes", TrackerIcon.NOTE);
    private final JButton addNotes = widgets.linkButton("Add notes");
    private final JButton editJob = widgets.button("Edit", false);
    private final TrackerUi.StatusButton status = widgets.new StatusButton();
    private final JPanel nextPanel = new JPanel(new BorderLayout(0, 10));
    private final JLabel nextHeading = widgets.heading("", 17);
    private final JLabel nextDetail = new JLabel();
    private final JButton nextPrimary = widgets.button("", true);
    private final JButton nextSecondary = widgets.button("", false);
    private NextStep nextStep;
    /** The follow-up date offered in the next step, or null. */
    private LocalDate suggestedFollowUp;
    private final JTextArea notes = new JTextArea();
    private final JLabel attachmentsHeading = sectionHeading("Attachments", TrackerIcon.ATTACHMENT);
    private final JPanel undoBar = new JPanel(new BorderLayout(12, 0));
    private final JLabel undoMessage = new JLabel();
    private JobApplication undoable;
    private JScrollPane detailScroller;
    private final JSplitPane split;
    private UUID shownId;
    private final JButton more = widgets.button("", false);
    private final JButton openPosting = widgets.button("Open posting", false);
    private final JButton openFile = widgets.linkButton("Open");
    private final JButton addFile = widgets.linkButton("Add file");
    private final JButton removeFile = widgets.linkButton("Remove");
    /** Shown on the selected attachment. */
    private final JPanel fileActions = new JPanel(new FlowLayout(FlowLayout.TRAILING, 14, 0));
    private boolean copyingFile;
    /** The application whose posting is being checked, or null. */
    private UUID checkingId;
    /** Jobs that Check postings left out because their site was limiting visits. */
    private final java.util.Set<UUID> postponedChecks = new java.util.HashSet<>();
    private final Reminders reminders;
    private JPanel selectedDetails;
    private final DefaultListCellRenderer attachmentRenderer = new DefaultListCellRenderer();

    TrackerWindow(ApplicationStore store) {
        this(store, TrackerWindow::clipboardText, Tray.system());
    }

    /** The tray is null when the system has none. */
    TrackerWindow(ApplicationStore store, Supplier<String> clipboard, Tray tray) {
        this.store = store;
        this.clipboard = clipboard;
        reminders = new Reminders(preferences, tray, SingleInstance.key(store.root()), () -> records,
                this::bringToFront, this::exit);
        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        agenda = new AgendaPanel(widgets, agendaActions());

        JButton addJob = widgets.button("Add application", true);
        addJob.setIcon(TrackerIcon.ADD);
        addJob.addActionListener(event -> showApplicationForm(null));
        editJob.addActionListener(event -> {
            JobApplication selected = applications.getSelectedValue();
            if (selected != null) {
                showApplicationForm(selected);
            }
        });
        shortcut(addJob, KeyEvent.VK_N, "Ctrl+N");
        shortcut(editJob, KeyEvent.VK_E, "Ctrl+E");
        shortcut(openPosting, KeyEvent.VK_O, "Ctrl+O");
        JPanel sidebar = sidebar(addJob);
        shortcut(navigation.get(Page.AGENDA), KeyEvent.VK_G, "Ctrl+G");
        TrackerUi.onKey(frame.getRootPane(), JComponent.WHEN_IN_FOCUSED_WINDOW,
                KeyStroke.getKeyStroke(KeyEvent.VK_F, InputEvent.CTRL_DOWN_MASK), () -> {
                    if (page == Page.AGENDA) {
                        showPage(Page.APPLICATIONS);
                    }
                    search.requestFocusInWindow();
                    search.selectAll();
                });
        search.setToolTipText("Ctrl+F");
        TrackerUi.onKey(applications, JComponent.WHEN_FOCUSED, KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), this::deleteApplication);
        search.getAccessibleContext().setAccessibleName("Search applications");
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { refreshFilters(); }
            @Override public void removeUpdate(DocumentEvent event) { refreshFilters(); }
            @Override public void changedUpdate(DocumentEvent event) { refreshFilters(); }
        });

        applications.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        TrackerUi.style(applications, () -> applications.setBackground(widgets.theme().surface));
        applications.getAccessibleContext().setAccessibleName("Applications");
        applications.setCellRenderer(new ApplicationRow());
        applications.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                clearUndo();
                showSelection();
            }
        });

        pages.setOpaque(false);
        split = applicationsPage();
        pages.add(split, Page.APPLICATIONS.name());
        pages.add(agenda, Page.AGENDA.name());
        JPanel main = new JPanel(new BorderLayout(0, 12));
        main.setOpaque(false);
        main.setBorder(BorderFactory.createEmptyBorder(16, 0, 16, 16));
        main.add(pages, BorderLayout.CENTER);
        main.add(undoPanel(), BorderLayout.SOUTH);
        JPanel content = new JPanel(new BorderLayout());
        TrackerUi.style(content, () -> content.setBackground(widgets.theme().canvas));
        content.add(sidebar, BorderLayout.WEST);
        content.add(main, BorderLayout.CENTER);
        frame.setIconImages(AppIcon.images());
        frame.setContentPane(content);
        frame.setMinimumSize(new Dimension(960, 580));
        frame.setSize(1240, 780);
        frame.setLocationRelativeTo(null);
        WindowPlacement.restore(preferences, frame, split);
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent event) {
                WindowPlacement.save(preferences, frame, split);
                if (reminders.hideOnClose()) {
                    frame.setVisible(false);
                } else {
                    System.exit(0);
                }
            }
        });
    }

    /** Shows the window again, such as from the notification area or when the app is started twice. */
    void bringToFront(boolean showAgenda) {
        boolean hidden = !frame.isVisible();
        frame.setVisible(true);
        frame.setExtendedState(frame.getExtendedState() & ~JFrame.ICONIFIED);
        frame.toFront();
        if (openDialog()) {
            return;
        }
        if (hidden) {
            // Dates move on while the window is hidden.
            JobApplication selected = applications.getSelectedValue();
            reload(selected == null ? null : selected.id);
        }
        if (showAgenda) {
            showPage(Page.AGENDA);
        }
    }

    private boolean openDialog() {
        return java.util.Arrays.stream(frame.getOwnedWindows())
                .anyMatch(window -> window instanceof JDialog && window.isVisible());
    }

    private void exit() {
        if (openDialog()) {
            // It can hold unsaved text.
            bringToFront(false);
            return;
        }
        if (frame.isVisible()) {
            WindowPlacement.save(preferences, frame, split);
        }
        System.exit(0);
    }

    private boolean darkTheme() {
        return widgets.theme() == TrackerTheme.DARK;
    }

    private JPanel sidebar(JButton addJob) {
        JPanel sidebar = new JPanel();
        sidebar.setOpaque(false);
        sidebar.setLayout(new BoxLayout(sidebar, BoxLayout.Y_AXIS));
        sidebar.setBorder(BorderFactory.createEmptyBorder(20, 12, 16, 12));
        JLabel name = widgets.heading("Job Application Tracker", 15);
        name.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 0));
        name.setAlignmentX(Component.LEFT_ALIGNMENT);
        addJob.setAlignmentX(Component.LEFT_ALIGNMENT);
        addJob.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        addJob.setPreferredSize(new Dimension(190, 40));
        sidebar.add(name);
        sidebar.add(Box.createVerticalStrut(16));
        sidebar.add(addJob);
        sidebar.add(Box.createVerticalStrut(14));
        addPage(sidebar, Page.APPLICATIONS, "Applications", TrackerIcon.BRIEFCASE);
        addPage(sidebar, Page.AGENDA, "Agenda", TrackerIcon.CALENDAR);
        addPage(sidebar, Page.ARCHIVED, "Archived", TrackerIcon.ARCHIVE);
        JButton performance = widgets.navigationButton("Source performance", TrackerIcon.CHART);
        performance.addActionListener(event -> SourcePerformanceDialog.show(frame, widgets, records));
        sidebar.add(performance);
        sidebar.add(Box.createVerticalStrut(2));
        JButton postings = widgets.navigationButton("Check postings", TrackerIcon.CHECK);
        postings.setToolTipText("Find saved jobs whose posting has closed");
        postings.addActionListener(event -> checkPostings());
        sidebar.add(postings);
        sidebar.add(Box.createVerticalGlue());
        JButton reminderMenu = widgets.navigationButton("Reminders", TrackerIcon.BELL);
        reminderMenu.addActionListener(event -> TrackerUi.showMenu(reminders.menu(), reminderMenu));
        sidebar.add(reminderMenu);
        sidebar.add(Box.createVerticalStrut(2));
        JButton data = widgets.navigationButton("Backup and export", TrackerIcon.DATA);
        data.addActionListener(event -> TrackerUi.showMenu(dataMenu(), data));
        sidebar.add(data);
        sidebar.add(Box.createVerticalStrut(2));
        JButton themeButton = widgets.navigationButton("", TrackerIcon.MOON);
        showThemeChoice(themeButton);
        themeButton.addActionListener(event -> {
            widgets.changeTheme(darkTheme() ? TrackerTheme.LIGHT : TrackerTheme.DARK, frame);
            showThemeChoice(themeButton);
            preferences.putBoolean("darkTheme", darkTheme());
        });
        sidebar.add(themeButton);
        navigation.get(page).setCurrent(true);
        return sidebar;
    }

    private void addPage(JPanel sidebar, Page target, String caption, TrackerIcon icon) {
        TrackerUi.NavigationButton button = widgets.navigationButton(caption, icon);
        button.addActionListener(event -> showPage(target));
        navigation.put(target, button);
        sidebar.add(button);
        sidebar.add(Box.createVerticalStrut(2));
    }

    private void showPage(Page target) {
        page = target;
        navigation.forEach((value, button) -> button.setCurrent(value == target));
        if (target == Page.AGENDA) {
            refreshAgenda();
        } else {
            listHeading.setText(target == Page.ARCHIVED ? "Archived" : "Applications");
            if (archivedView != (target == Page.ARCHIVED)) {
                archivedView = !archivedView;
                refreshFilters();
            }
        }
        cards.show(pages, (target == Page.AGENDA ? Page.AGENDA : Page.APPLICATIONS).name());
    }

    private void refreshAgenda() {
        LocalDateTime now = LocalDateTime.now();
        agenda.refresh(records, now);
        navigation.get(Page.AGENDA).setBadge(DueSummary.count(records, now), DueSummary.describe(records, now));
    }

    private AgendaPanel.Actions agendaActions() {
        return new AgendaPanel.Actions() {
            @Override public void open(JobApplication job) { TrackerWindow.this.open(job); }
            @Override public void markDone(JobApplication job) { markFollowUpDone(job); }
            @Override public void changeDate(JobApplication job) { editFollowUp(job); }
            @Override public void openMeeting(ApplicationActivity.Interview interview) {
                InterviewDialog.openLink(frame, widgets, interview);
            }
            @Override public void editInterviews(JobApplication job) { TrackerWindow.this.editInterviews(job); }
        };
    }

    private JSplitPane applicationsPage() {
        moreFilters.setIcon(TrackerIcon.FILTER);
        moreFilters.addActionListener(event -> TrackerUi.showMenu(filterMenu(), moreFilters));
        JPanel heading = new JPanel(new BorderLayout(8, 0));
        heading.setOpaque(false);
        heading.add(listHeading, BorderLayout.CENTER);
        heading.add(moreFilters, BorderLayout.EAST);

        JPanel statuses = new TrackerUi.Wrap(5);
        statuses.getAccessibleContext().setAccessibleName("Filter by status");
        allStatuses.addActionListener(event -> filterByStatus(null));
        statuses.add(allStatuses);
        for (ApplicationStatus value : ApplicationStatus.values()) {
            JToggleButton chip = widgets.chip(value.toString());
            chip.addActionListener(event -> filterByStatus(value));
            statusFilters.put(value, chip);
            statuses.add(chip);
        }
        clearFilters.addActionListener(event -> clearFilters());
        clearFilters.setVisible(false);

        JLabel searchLabel = new JLabel("Search applications");
        searchLabel.setLabelFor(search);
        searchLabel.setFont(TrackerUi.BODY.deriveFont(12f));
        TrackerUi.style(searchLabel, () -> searchLabel.setForeground(widgets.theme().muted));
        JPanel searchRow = new JPanel(new BorderLayout(0, 4));
        searchRow.setOpaque(false);
        searchRow.add(searchLabel, BorderLayout.NORTH);
        searchRow.add(search, BorderLayout.CENTER);
        JPanel filters = new JPanel(new BorderLayout(0, 8));
        filters.setOpaque(false);
        filters.add(searchRow, BorderLayout.NORTH);
        filters.add(statuses, BorderLayout.CENTER);
        filters.add(clearFilters, BorderLayout.SOUTH);
        JPanel controls = new JPanel(new BorderLayout(0, 8));
        controls.setOpaque(false);
        controls.add(heading, BorderLayout.NORTH);
        controls.add(filters, BorderLayout.CENTER);

        JPanel listCard = widgets.card(12);
        listCard.add(controls, BorderLayout.NORTH);
        JScrollPane applicationList = widgets.listPane(applications);
        applicationList.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        listCard.add(applicationList, BorderLayout.CENTER);
        listCard.setMinimumSize(new Dimension(270, 100));
        JPanel details = details();
        details.setMinimumSize(new Dimension(360, 100));
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, listCard, details);
        split.setBorder(BorderFactory.createEmptyBorder());
        split.setOpaque(false);
        split.setDividerSize(12);
        // Keep the chosen list width when the window changes size.
        split.setResizeWeight(0);
        split.setDividerLocation(310);
        return split;
    }

    private JPopupMenu filterMenu() {
        JPopupMenu menu = new JPopupMenu();
        ButtonGroup group = new ButtonGroup();
        addCategoryChoice(menu, group, "All categories", null);
        addCategoryChoice(menu, group, JobApplication.categoryLabel(""), "");
        categories().forEach(value -> addCategoryChoice(menu, group, value, value));
        menu.addSeparator();
        ButtonGroup workplaces = new ButtonGroup();
        addWorkplaceChoice(menu, workplaces, "Any workplace", null);
        for (JobTerms.Workplace value : JobTerms.Workplace.values()) {
            addWorkplaceChoice(menu, workplaces, value.toString(), value);
        }
        menu.addSeparator();
        ButtonGroup orders = new ButtonGroup();
        for (ApplicationOrder value : ApplicationOrder.values()) {
            JRadioButtonMenuItem choice = new JRadioButtonMenuItem(value.toString(), order == value);
            choice.addActionListener(event -> {
                order = value;
                preferences.put("listOrder", value.name());
                refreshFilters();
            });
            orders.add(choice);
            menu.add(choice);
        }
        menu.addSeparator();
        JCheckBoxMenuItem grouping = new JCheckBoxMenuItem("Group by source", groupBySource);
        grouping.addActionListener(event -> {
            groupBySource = grouping.isSelected();
            refreshFilters();
        });
        menu.add(grouping);
        return menu;
    }

    private void addCategoryChoice(JPopupMenu menu, ButtonGroup group, String caption, String value) {
        JRadioButtonMenuItem choice = new JRadioButtonMenuItem(caption, Objects.equals(categoryFilter, value));
        choice.addActionListener(event -> {
            categoryFilter = value;
            refreshFilters();
        });
        group.add(choice);
        menu.add(choice);
    }

    private void addWorkplaceChoice(JPopupMenu menu, ButtonGroup group, String caption, JobTerms.Workplace value) {
        JRadioButtonMenuItem choice = new JRadioButtonMenuItem(caption, workplaceFilter == value);
        choice.addActionListener(event -> {
            workplaceFilter = value;
            refreshFilters();
        });
        group.add(choice);
        menu.add(choice);
    }

    private void filterByStatus(ApplicationStatus value) {
        statusFilter = value;
        refreshFilters();
    }

    private void clearFilters() {
        statusFilter = null;
        categoryFilter = null;
        workplaceFilter = null;
        search.setText("");
        refreshFilters();
    }

    private JPopupMenu moreActions() {
        JPopupMenu menu = new JPopupMenu();
        JobApplication job = applications.getSelectedValue();
        if (job == null) {
            return menu;
        }
        addAction(menu, "Copy link", this::copyLink);
        menu.addSeparator();
        addAction(menu, checkingId == null ? "Check posting" : "Checking posting...", this::checkSelectedPosting)
                .setEnabled(checkingId == null);
        addAction(menu, "Check history", this::showCheckHistory);
        menu.addSeparator();
        addAction(menu, "Follow-up", () -> editFollowUp(job));
        addAction(menu, "Interviews", () -> editInterviews(job));
        addAction(menu, "Timeline", this::showTimeline);
        addAction(menu, "Change category", this::changeCategory);
        menu.addSeparator();
        addAction(menu, job.activity.archived() ? "Unarchive" : "Archive", this::toggleArchive);
        addAction(menu, "Delete", this::deleteApplication).setEnabled(canDelete());
        return menu;
    }

    private static JMenuItem addAction(JPopupMenu menu, String caption, Runnable action) {
        JMenuItem item = new JMenuItem(caption);
        item.addActionListener(event -> action.run());
        menu.add(item);
        return item;
    }

    private JPopupMenu statusMenu() {
        JPopupMenu menu = new JPopupMenu();
        JobApplication job = applications.getSelectedValue();
        ButtonGroup group = new ButtonGroup();
        for (ApplicationStatus value : ApplicationStatus.values()) {
            JRadioButtonMenuItem choice = new JRadioButtonMenuItem(value.toString(),
                    job != null && job.status == value);
            choice.addActionListener(event -> changeStatus(value));
            group.add(choice);
            menu.add(choice);
        }
        return menu;
    }

    private void copyLink() {
        JobApplication job = applications.getSelectedValue();
        if (job == null) {
            return;
        }
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new StringSelection(job.link.toString()), null);
        } catch (IllegalStateException exception) {
            showError("The link could not be copied because another app is using the clipboard. Try again.");
        }
    }

    private boolean canDelete() {
        return !copyingFile && checkingId == null;
    }

    private void showThemeChoice(JButton button) {
        button.setText(darkTheme() ? "Light theme" : "Dark theme");
        button.setIcon(darkTheme() ? TrackerIcon.SUN : TrackerIcon.MOON);
    }

    private List<String> categories() {
        return records.stream().map(job -> job.category).filter(value -> !value.isEmpty()).distinct().toList();
    }

    private void showApplicationForm(JobApplication existing) {
        open(ApplicationForm.show(frame, widgets, store, categories(), existing,
                existing == null ? newCopiedLink() : null));
    }

    /** The link on the clipboard, or null when there is none or it is already saved. */
    private URI newCopiedLink() {
        URI link = ApplicationForm.copiedLink(clipboard.get());
        return link == null || records.stream().anyMatch(job -> job.matchesLink(link)) ? null : link;
    }

    /** The text on the clipboard, or null when there is none or it cannot be read. */
    private static String clipboardText() {
        try {
            return (String) Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
        } catch (IOException | UnsupportedFlavorException | IllegalStateException exception) {
            return null;
        }
    }

    private void checkPostings() {
        JobApplication selected = applications.getSelectedValue();
        JobApplication opened = PostingSweepDialog.show(frame, widgets, store, records, postponedChecks);
        if (opened != null) {
            open(opened);
        } else {
            reload(selected == null ? null : selected.id);
        }
    }

    private void open(JobApplication job) {
        if (job != null) {
            page = Page.APPLICATIONS;
            reveal(job);
        }
    }

    private void editFollowUp(JobApplication job) {
        if (FollowUpDialog.show(frame, widgets, store, job, false)) {
            reload(job.id);
        }
    }

    private void editNotes() {
        JobApplication job = applications.getSelectedValue();
        if (job != null && FollowUpDialog.show(frame, widgets, store, job, true)) {
            reload(job.id);
        }
    }

    private void showTimeline() {
        JobApplication job = applications.getSelectedValue();
        if (job != null) {
            HistoryDialog.showTimeline(frame, widgets, job);
        }
    }

    private void showCheckHistory() {
        JobApplication job = applications.getSelectedValue();
        if (job != null) {
            HistoryDialog.showChecks(frame, widgets, store, job);
        }
    }

    void show() {
        frame.setVisible(true);
        reload(null);
        applications.requestFocusInWindow();
        backUpAutomatically();
        reminders.start();
    }

    private void backUpAutomatically() {
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws IOException {
                AutomaticBackup.run(store, LocalDateTime.now());
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    showError("The automatic backup could not be created. " + exception.getCause().getMessage());
                }
            }
        }.execute();
    }

    private void shortcut(JButton button, int key, String label) {
        button.setToolTipText(label);
        TrackerUi.onKey(frame.getRootPane(), JComponent.WHEN_IN_FOCUSED_WINDOW,
                KeyStroke.getKeyStroke(key, InputEvent.CTRL_DOWN_MASK), () -> {
                    if (button.isShowing()) {
                        button.doClick();
                    }
                });
    }

    private JPopupMenu dataMenu() {
        JPopupMenu data = new JPopupMenu();
        JMenuItem backup = new JMenuItem("Create backup ZIP", TrackerIcon.BACKUP);
        JMenuItem restore = new JMenuItem("Restore backup ZIP", TrackerIcon.RESTORE);
        JMenuItem csv = new JMenuItem("Export CSV", TrackerIcon.CSV);
        JMenuItem calendar = new JMenuItem("Export calendar", TrackerIcon.CALENDAR);
        calendar.setToolTipText("Save upcoming interviews and follow-ups for a calendar app");
        backup.addActionListener(event -> transferData("Create backup ZIP", "zip", false));
        restore.addActionListener(event -> transferData("Restore backup ZIP", "zip", true));
        csv.addActionListener(event -> transferData("Export CSV", "csv", false));
        calendar.addActionListener(event -> exportCalendar());
        data.add(backup);
        data.add(restore);
        data.addSeparator();
        data.add(csv);
        data.add(calendar);
        return data;
    }

    private void exportCalendar() {
        if (Agenda.upcoming(records, LocalDateTime.now()).isEmpty()) {
            TrackerDialog.message(frame, widgets, "Export calendar",
                    "There are no upcoming interviews or follow-ups to export.");
            return;
        }
        transferData("Export calendar", "ics", false);
    }

    private void transferData(String action, String extension, boolean restoring) {
        JFileChooser chooser = new JFileChooser();
        if (restoring && java.nio.file.Files.isDirectory(AutomaticBackup.directory(store))) {
            chooser.setCurrentDirectory(AutomaticBackup.directory(store).toFile());
        }
        if (extension.equals("ics")) {
            chooser.setSelectedFile(new java.io.File("job-applications.ics"));
        }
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
        if (!restoring && java.nio.file.Files.exists(file) && !TrackerDialog.confirm(frame, widgets, action,
                "Replace " + file.getFileName() + "?", "Replace", true)) {
            return;
        }
        TrackerTransfer transfer = new TrackerTransfer(store);
        runTransfer(action, () -> {
            if (restoring) {
                var result = transfer.restore(file);
                return "Restored " + result.imported() + " applications. Skipped " + result.skipped()
                        + " records already in this tracker."
                        + (result.damagedHistories() == 0 ? "" : "\nRestored without their damaged posting check history: "
                                + result.damagedHistories() + ".");
            }
            if (extension.equals("ics")) {
                return "Saved " + file.getFileName() + " with "
                        + transfer.exportCalendar(file, java.time.ZonedDateTime.now()).message()
                        + "\n\nImport this file in your calendar app.";
            }
            var omitted = extension.equals("zip") ? transfer.backup(file) : transfer.exportCsv(file);
            return "Saved " + file.getFileName() + "." + omitted.message();
        });
    }

    private void runTransfer(String title, Callable<String> transfer) {
        JProgressBar indicator = new JProgressBar();
        indicator.setIndeterminate(true);
        indicator.setPreferredSize(new Dimension(300, 8));
        indicator.getAccessibleContext().setAccessibleName(title);
        TrackerDialog progress = new TrackerDialog(frame, widgets, title, indicator, 0);
        progress.preventClosing();
        SwingWorker<String, Void> worker = new SwingWorker<>() {
            @Override
            protected String doInBackground() throws Exception {
                return transfer.call();
            }

            @Override
            protected void done() {
                progress.close();
            }
        };
        worker.execute();
        progress.show();
        JobApplication selected = applications.getSelectedValue();
        reload(selected == null ? null : selected.id);
        try {
            TrackerDialog.message(frame, widgets, title, worker.get());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException exception) {
            showError(exception.getCause().getMessage());
        }
    }

    private JPanel details() {
        more.setIcon(TrackerIcon.MORE);
        more.setToolTipText("More actions");
        more.getAccessibleContext().setAccessibleName("More actions");
        more.addActionListener(event -> TrackerUi.showMenu(moreActions(), more));
        title.setFont(TrackerUi.BODY.deriveFont(Font.BOLD, 22f));
        TrackerUi.style(title, () -> title.setForeground(widgets.theme().ink));
        openPosting.addActionListener(event -> openPosting());
        status.addActionListener(event -> TrackerUi.showMenu(statusMenu(), status));
        facts.setOpaque(false);

        notes.setEditable(false);
        notes.setLineWrap(true);
        notes.setWrapStyleWord(true);
        notes.setFont(TrackerUi.BODY);
        notes.setToolTipText("Click to edit notes");
        notes.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        notes.getAccessibleContext().setAccessibleName("Notes");
        notes.getAccessibleContext().setAccessibleDescription("Press Enter to edit");
        TrackerUi.style(notes, () -> {
            // Changing the text must not scroll the details. A theme change replaces the caret, so set this again.
            ((DefaultCaret) notes.getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
            notes.setForeground(widgets.theme().ink);
            TrackerUi.passDrops(notes);
            highlightNotes(false);
        });
        notes.addFocusListener(new FocusListener() {
            @Override public void focusGained(FocusEvent event) { highlightNotes(false); }
            @Override public void focusLost(FocusEvent event) { highlightNotes(false); }
        });
        notes.addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent event) { highlightNotes(true); }
            @Override public void mouseExited(MouseEvent event) { highlightNotes(false); }

            @Override
            public void mouseClicked(MouseEvent event) {
                // Dragging still selects text to copy.
                if (SwingUtilities.isLeftMouseButton(event) && notes.getSelectedText() == null) {
                    editNotes();
                }
            }
        });
        TrackerUi.onKey(notes, JComponent.WHEN_FOCUSED, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), this::editNotes);
        addNotes.setIcon(TrackerIcon.ADD);
        addNotes.addActionListener(event -> editNotes());

        attachments.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        TrackerUi.style(attachments, () -> {
            attachments.setBackground(widgets.theme().surface);
            attachments.setSelectionBackground(widgets.theme().selected);
            attachments.setSelectionForeground(widgets.theme().ink);
            TrackerUi.passDrops(attachments);
        });
        attachments.getAccessibleContext().setAccessibleName("Attachments");
        attachments.setCellRenderer((list, path, index, selected, focused) -> {
            attachmentRenderer.getListCellRendererComponent(list, path.getFileName(), index, selected, focused);
            attachmentRenderer.setFont(TrackerUi.BODY);
            // Leave room for the actions so that a long name is shortened instead of covered.
            attachmentRenderer.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(focused ? widgets.theme().accent : attachmentRenderer.getBackground()),
                    BorderFactory.createEmptyBorder(0, SECTION_INSET - 1, 0,
                            selected ? fileActions.getPreferredSize().width + 2 * SECTION_INSET : SECTION_INSET)));
            return attachmentRenderer;
        });
        attachments.setFixedCellHeight(34);
        fileActions.setOpaque(false);
        fileActions.add(openFile);
        fileActions.add(removeFile);
        openFile.getAccessibleContext().setAccessibleName("Open attachment");
        removeFile.getAccessibleContext().setAccessibleName("Remove attachment");
        attachments.add(fileActions);
        addFile.setIcon(TrackerIcon.ADD);
        addFile.setToolTipText("You can also drop files anywhere on these details");
        attachments.addListSelectionListener(event -> showFileActions());
        addFile.addActionListener(event -> addAttachment());
        openFile.addActionListener(event -> openAttachment());
        TrackerUi.onKey(attachments, JComponent.WHEN_FOCUSED, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), openFile::doClick);
        attachments.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                int index = attachments.locationToIndex(event.getPoint());
                if (event.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(event) && index >= 0
                        && attachments.getCellBounds(index, index).contains(event.getPoint())) {
                    openFile.doClick();
                }
            }
        });
        removeFile.addActionListener(event -> removeAttachment());

        JPanel sections = new JPanel();
        sections.setOpaque(false);
        sections.setLayout(new BoxLayout(sections, BoxLayout.Y_AXIS));
        facts.setBorder(BorderFactory.createEmptyBorder(0, SECTION_INSET, 0, 0));
        sections.add(section(sectionHeading("Posting", TrackerIcon.DOCUMENT), null, facts));
        sections.add(section(notesHeading, addNotes, notes));
        sections.add(section(attachmentsHeading, addFile, attachments));
        selectedDetails = new JPanel(new BorderLayout(0, 18));
        selectedDetails.setOpaque(false);
        selectedDetails.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 10));
        selectedDetails.add(nextStepPanel(), BorderLayout.NORTH);
        selectedDetails.add(sections, BorderLayout.CENTER);
        TrackerUi.ScrollColumn column = new TrackerUi.ScrollColumn();
        column.add(selectedDetails, BorderLayout.NORTH);
        JScrollPane scroller = new JScrollPane(column);
        detailScroller = scroller;
        scroller.setBorder(BorderFactory.createEmptyBorder());
        scroller.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        TrackerUi.style(scroller, () -> scroller.getViewport().setBackground(widgets.theme().surface));
        scroller.getVerticalScrollBar().setUnitIncrement(18);

        JPanel identity = new JPanel(new BorderLayout(0, 8));
        identity.setOpaque(false);
        JPanel titleRow = new JPanel(new BorderLayout(12, 0));
        titleRow.setOpaque(false);
        titleRow.add(title, BorderLayout.CENTER);
        titleRow.add(status, BorderLayout.EAST);
        identity.add(titleRow, BorderLayout.NORTH);
        company.setBorder(BorderFactory.createEmptyBorder());
        TrackerUi.style(company, () -> {
            company.setBackground(widgets.theme().surface);
            company.setForeground(widgets.theme().muted);
            TrackerUi.passDrops(company);
        });
        JPanel employer = new JPanel(new BorderLayout(12, 0));
        employer.setOpaque(false);
        employer.add(company, BorderLayout.CENTER);
        employer.add(TrackerUi.actionRow(openPosting, editJob, more), BorderLayout.EAST);
        identity.add(employer, BorderLayout.CENTER);

        JPanel details = widgets.card(18);
        details.add(identity, BorderLayout.NORTH);
        details.add(scroller, BorderLayout.CENTER);
        acceptFiles(details);
        return details;
    }

    private void refreshFilters() {
        JobApplication selected = applications.getSelectedValue();
        showFilteredApplications(selected == null ? null : selected.id);
    }

    private void reload(UUID selectedId) {
        clearUndo();
        try {
            var listing = store.scan();
            records = listing.applications();
            JobApplication target = records.stream().filter(job -> job.id.equals(selectedId)).findFirst().orElse(null);
            if (categoryFilter != null && (target != null ? !target.category.equals(categoryFilter)
                    : records.stream().noneMatch(job -> job.category.equals(categoryFilter)))) {
                categoryFilter = null;
            }
            if (workplaceFilter != null && target != null && target.activity.terms().workplace() != workplaceFilter) {
                workplaceFilter = null;
            }
            refreshAgenda();
            showFilteredApplications(selectedId);
            if (!listing.damaged().equals(reportedDamage)) {
                reportedDamage = listing.damaged();
                if (!reportedDamage.isEmpty()) {
                    showError(listing.warning());
                }
            }
        } catch (IOException exception) {
            showError(exception.getMessage());
            showSelection();
        }
    }

    private void showFilteredApplications(UUID selectedId) {
        var candidates = records.stream().filter(job -> job.activity.archived() == archivedView
                && (categoryFilter == null || categoryFilter.equals(job.category))
                && (workplaceFilter == null || job.activity.terms().workplace() == workplaceFilter)
                && job.matchesSearch(search.getText())).toList();
        showFilters(candidates);
        jobs.clear();
        int selected = 0;
        var sorting = order.comparator(LocalDateTime.now());
        if (groupBySource) {
            sorting = Comparator.comparing((JobApplication job) -> job.source, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(sorting);
        }
        for (JobApplication job : candidates.stream().sorted(sorting).toList()) {
            if (statusFilter == null || job.status == statusFilter) {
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

    /** Counts each status among the applications that match every other filter, and hides those without any. */
    private void showFilters(List<JobApplication> candidates) {
        allStatuses.setText("All " + candidates.size());
        allStatuses.setSelected(statusFilter == null);
        statusFilters.forEach((value, chip) -> {
            long count = candidates.stream().filter(job -> job.status == value).count();
            chip.setText(value + " " + count);
            chip.setSelected(statusFilter == value);
            // Keep the active filter so that it can be seen and cleared.
            chip.setVisible(count > 0 || statusFilter == value);
        });
        int active = (categoryFilter == null ? 0 : 1) + (workplaceFilter == null ? 0 : 1) + (groupBySource ? 1 : 0);
        moreFilters.setText(active == 0 ? "More filters" : "More filters (" + active + ")");
        clearFilters.setVisible(statusFilter != null || categoryFilter != null || workplaceFilter != null
                || !search.getText().isBlank());
    }

    private void showSelection() {
        JobApplication job = applications.getSelectedValue();
        title.setText(job == null ? "No applications to show" : job.title);
        title.setToolTipText(job == null ? null : job.title);
        company.setText(job == null ? "" : job.activity.company());
        company.setVisible(job != null && !job.activity.company().isBlank());
        showNextStep(job);
        showNotes(job);
        showFacts(job);
        showStatus(job);
        files.clear();
        if (job != null) {
            refreshAttachments(job);
        }
        updateControls();
        company.setCaretPosition(0);
        UUID current = job == null ? null : job.id;
        if (!Objects.equals(shownId, current)) {
            shownId = current;
            detailScroller.getVerticalScrollBar().setValue(0);
        }
    }

    private void updateControls() {
        boolean selected = applications.getSelectedValue() != null;
        selectedDetails.setVisible(selected);
        editJob.setVisible(selected);
        openPosting.setVisible(selected);
        openPosting.setEnabled(selected);
        more.setVisible(selected);
        showFileActions();
        editJob.setEnabled(selected);
        addFile.setEnabled(selected && !copyingFile);
    }

    private void checkSelectedPosting() {
        JobApplication job = applications.getSelectedValue();
        if (job == null || checkingId != null) {
            return;
        }
        checkingId = job.id;
        showFacts(job);
        new SwingWorker<PostingCheck, Void>() {
            @Override
            protected PostingCheck doInBackground() {
                return PostingCheck.check(job);
            }

            @Override
            protected void done() {
                checkingId = null;
                showFacts(applications.getSelectedValue());
                try {
                    PostingCheck result = get();
                    try {
                        if (!result.limited()) {
                            store.recordCheck(job, result);
                        }
                        showFacts(applications.getSelectedValue());
                    } catch (IOException exception) {
                        showError("Could not save the posting check to history. " + exception.getMessage());
                    }
                    TrackerDialog.message(frame, widgets, "Posting check",
                            job.title + "\n\n" + result.summary() + "\n" + result.explanation());
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    showError("Could not verify the posting.");
                }
            }
        }.execute();
    }

    private void reveal(JobApplication job) {
        if (job == null) {
            return;
        }
        archivedView = job.activity.archived();
        if (page != Page.AGENDA) {
            page = archivedView ? Page.ARCHIVED : Page.APPLICATIONS;
        }
        if (!job.matchesSearch(search.getText())) {
            search.setText("");
        }
        if (job.status != statusFilter) {
            statusFilter = null;
        }
        reload(job.id);
        showPage(page);
    }

    private void toggleArchive() {
        JobApplication job = applications.getSelectedValue();
        if (job == null) {
            return;
        }
        boolean archiving = !job.activity.archived();
        saveWithUndo(job, job.withActivity(job.activity.withArchived(archiving)),
                job.title + (archiving ? " archived." : " returned to Applications."));
    }

    private void deleteApplication() {
        JobApplication job = applications.getSelectedValue();
        if (job == null || !canDelete()) {
            return;
        }
        if (!TrackerDialog.confirm(frame, widgets, "Delete application", "Delete " + job.title + "?\n"
                + "Its notes, history, and attachments will move to the Recycle Bin.", "Delete", true)) {
            return;
        }
        try {
            store.delete(job);
        } catch (IOException exception) {
            showError(exception.getMessage());
        }
        reload(null);
    }

    private void openPosting() {
        JobApplication job = applications.getSelectedValue();
        if (job == null) {
            return;
        }
        try {
            Desktop.getDesktop().browse(job.link);
        } catch (IOException | UnsupportedOperationException exception) {
            showError("The posting link could not be opened.");
        }
    }

    private void openAttachment() {
        Path file = attachments.getSelectedValue();
        if (file == null) {
            return;
        }
        try {
            Desktop.getDesktop().open(file.toFile());
        } catch (IOException | IllegalArgumentException | UnsupportedOperationException exception) {
            showError("Could not open " + file.getFileName()
                    + ". It may be missing, or Windows may have no app set for this file type.");
        }
    }

    private void editInterviews(JobApplication job) {
        if (job == null) {
            return;
        }
        var updated = InterviewDialog.show(frame, widgets, job.activity.interviews());
        if (updated != null) {
            try {
                store.save(job.withActivity(job.activity.withInterviews(updated)));
                reload(job.id);
            } catch (IOException exception) {
                showError(exception.getMessage());
            }
        }
    }

    /** Shows only the details that are recorded and not already in the next step. */
    private void showFacts(JobApplication job) {
        facts.removeAll();
        if (job != null) {
            LocalDate today = LocalDate.now();
            addFact("Applied on", job.formattedAppliedDate());
            addFact("Posted on", job.postedLabel(today));
            addFact("Location", job.activity.terms().place());
            addFact("Salary", job.activity.terms().salary());
            addFact("Source", job.source);
            addFact("Category", job.category);
            addFact("Recruiter / contact", job.activity.contact());
            if (job.followUpOn != null && nextStep.kind() != NextStep.Kind.FOLLOW_UP) {
                addFact("Follow-up", NextStep.followUpLabel(job.followUpOn, today));
            }
            addFact("Last posting check", lastCheck(job));
        }
        facts.revalidate();
        facts.repaint();
    }

    private void addFact(String caption, String value) {
        if (!value.isBlank()) {
            JTextField field = widgets.readOnlyField();
            field.setText(value);
            // Show the start of values that do not fit.
            field.setCaretPosition(0);
            facts.add(widgets.detailField(caption, field));
        }
    }

    private String lastCheck(JobApplication job) {
        if (job.id.equals(checkingId)) {
            return "Checking now...";
        }
        try {
            var checks = store.checkHistory(job);
            return checks.isEmpty() ? "" : HistoryDialog.formatTime(checks.getLast().checkedAt()) + "  |  "
                    + checks.getLast().result().summary();
        } catch (IOException exception) {
            return "History unavailable";
        }
    }

    private void changeStatus(ApplicationStatus updated) {
        JobApplication job = applications.getSelectedValue();
        if (job == null || job.status == updated) {
            showStatus(job);
            return;
        }
        saveWithUndo(job, job.withStatus(updated), job.title + " marked as " + updated + ".");
    }

    private void markFollowUpDone(JobApplication job) {
        saveWithUndo(job, job.withFollowUp(null, job.notes), "Follow-up for " + job.title + " done.");
    }

    private void saveWithUndo(JobApplication previous, JobApplication updated, String message) {
        try {
            store.save(updated);
        } catch (IOException exception) {
            showSelection();
            showError(exception.getMessage());
            return;
        }
        reload(updated.id);
        undoable = previous;
        undoMessage.setText(message);
        undoBar.setVisible(true);
    }

    private void undo() {
        JobApplication previous = undoable;
        if (previous == null) {
            return;
        }
        try {
            store.save(previous);
        } catch (IOException exception) {
            showError(exception.getMessage());
            return;
        }
        reveal(previous);
    }

    private void clearUndo() {
        undoable = null;
        undoBar.setVisible(false);
    }

    private void showStatus(JobApplication job) {
        status.setVisible(job != null);
        if (job != null) {
            status.show(job.status);
        }
    }

    private void showNextStep(JobApplication job) {
        nextStep = job == null ? null : NextStep.of(job, LocalDateTime.now());
        if (nextStep == null) {
            return;
        }
        nextHeading.setText(nextStep.heading());
        nextHeading.setToolTipText(nextStep.heading());
        nextDetail.setText(nextStep.detail());
        suggestedFollowUp = null;
        switch (nextStep.kind()) {
            case INTERVIEW -> {
                nextPrimary.setText("Open meeting link");
                nextSecondary.setText("Edit interviews");
            }
            case FOLLOW_UP -> {
                nextPrimary.setText("Mark done");
                nextSecondary.setText("Change date");
            }
            case QUIET -> {
                nextPrimary.setText("Schedule follow-up");
                nextSecondary.setText("Mark as rejected");
            }
            case NONE -> {
                suggestedFollowUp = NextStep.suggestedFollowUp(job, nextStep.today());
                if (suggestedFollowUp == null) {
                    nextPrimary.setText("Schedule follow-up");
                    nextSecondary.setText("Add interview");
                } else {
                    nextDetail.setText("Pick a day to follow up with the employer.");
                    nextPrimary.setText("Follow up on " + JobApplication.formatPostingDate(suggestedFollowUp));
                    nextSecondary.setText("Choose another date");
                }
            }
            case ARCHIVED -> { }
        }
        boolean archived = nextStep.kind() == NextStep.Kind.ARCHIVED;
        nextPrimary.setVisible(!archived && (nextStep.interview() == null
                || nextStep.interview().meetingLink() != null));
        nextSecondary.setVisible(!archived);
        styleNextStep();
    }

    private void styleNextStep() {
        boolean due = nextStep != null && nextStep.due();
        nextPanel.setBackground(due ? widgets.theme().warningSurface : widgets.theme().canvas);
        nextDetail.setForeground(due ? widgets.theme().warning : widgets.theme().muted);
    }

    private void runNextStep(boolean primary) {
        JobApplication job = applications.getSelectedValue();
        if (job == null || nextStep == null) {
            return;
        }
        switch (nextStep.kind()) {
            case INTERVIEW -> {
                if (primary) {
                    InterviewDialog.openLink(frame, widgets, nextStep.interview());
                } else {
                    editInterviews(job);
                }
            }
            case FOLLOW_UP -> {
                if (primary) {
                    markFollowUpDone(job);
                } else {
                    editFollowUp(job);
                }
            }
            case QUIET -> {
                if (primary) {
                    editFollowUp(job);
                } else {
                    changeStatus(ApplicationStatus.REJECTED);
                }
            }
            case NONE -> {
                if (primary && suggestedFollowUp != null) {
                    saveWithUndo(job, job.withFollowUp(suggestedFollowUp, job.notes), "Follow-up for " + job.title
                            + " set for " + JobApplication.formatPostingDate(suggestedFollowUp) + ".");
                } else if (primary || suggestedFollowUp != null) {
                    editFollowUp(job);
                } else {
                    editInterviews(job);
                }
            }
            case ARCHIVED -> { }
        }
    }

    private JPanel nextStepPanel() {
        nextDetail.setFont(TrackerUi.BODY);
        nextPrimary.addActionListener(event -> runNextStep(true));
        nextSecondary.addActionListener(event -> runNextStep(false));
        JPanel text = new JPanel(new BorderLayout(0, 2));
        text.setOpaque(false);
        text.add(nextHeading, BorderLayout.NORTH);
        text.add(nextDetail, BorderLayout.CENTER);
        nextPanel.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        nextPanel.add(text, BorderLayout.CENTER);
        nextPanel.add(TrackerUi.actionRow(nextPrimary, nextSecondary), BorderLayout.SOUTH);
        nextPanel.getAccessibleContext().setAccessibleName("Next step");
        TrackerUi.style(nextPanel, this::styleNextStep);
        return nextPanel;
    }

    private JLabel sectionHeading(String caption, TrackerIcon icon) {
        JLabel heading = widgets.heading(caption, 15);
        heading.setIcon(icon);
        heading.setIconTextGap(8);
        heading.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 14));
        return heading;
    }

    /** Places the action next to the heading, or on its own when the heading is hidden. */
    private static JPanel section(JLabel heading, JButton action, JComponent content) {
        FlowLayout layout = new FlowLayout(FlowLayout.LEADING, 0, 0);
        layout.setAlignOnBaseline(true);
        JPanel top = new JPanel(layout);
        top.setOpaque(false);
        top.setBorder(BorderFactory.createEmptyBorder(0, SECTION_INSET, 0, 0));
        top.add(heading);
        if (action != null) {
            top.add(action);
        }
        JPanel section = new JPanel(new BorderLayout(0, 6));
        section.setOpaque(false);
        section.setBorder(BorderFactory.createEmptyBorder(0, 0, 20, 0));
        section.add(top, BorderLayout.NORTH);
        section.add(content, BorderLayout.CENTER);
        return section;
    }

    /** Marks the notes as editable while the pointer is over them or they have focus. */
    private void highlightNotes(boolean hovered) {
        notes.setBackground(hovered ? widgets.theme().canvas : widgets.theme().surface);
        notes.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(notes.isFocusOwner() ? widgets.theme().accent : notes.getBackground()),
                BorderFactory.createEmptyBorder(4, SECTION_INSET - 1, 4, SECTION_INSET - 1)));
    }

    private void showNotes(JobApplication job) {
        String text = job == null ? "" : job.notes;
        notes.setText(text);
        notes.setVisible(!text.isBlank());
        notesHeading.setVisible(!text.isBlank());
        addNotes.setVisible(text.isBlank());
    }

    private void showFileActions() {
        fileActions.setVisible(attachments.getSelectedValue() != null);
        attachments.revalidate();
        attachments.repaint();
    }

    private JPanel undoPanel() {
        undoMessage.setFont(TrackerUi.BODY);
        TrackerUi.style(undoMessage, () -> undoMessage.setForeground(widgets.theme().ink));
        TrackerUi.style(undoBar, () -> undoBar.setBackground(widgets.theme().selected));
        undoBar.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 6));
        JButton undo = widgets.button("Undo", false);
        undo.addActionListener(event -> undo());
        undoBar.add(undoMessage, BorderLayout.CENTER);
        undoBar.add(undo, BorderLayout.EAST);
        undoBar.setVisible(false);
        return undoBar;
    }

    private void changeCategory() {
        JobApplication job = applications.getSelectedValue();
        if (job == null) {
            return;
        }
        JComboBox<String> input = ApplicationForm.categoryInput(categories(), job.category);
        TrackerDialog dialog = new TrackerDialog(frame, widgets, "Change category",
                widgets.formField("Category", "choose or type, blank to clear", input, null), 400);
        dialog.addActions("Save changes", () -> {
            try {
                store.save(job.withCategory(input.getEditor().getItem().toString()));
                dialog.close();
                reload(job.id);
            } catch (IOException exception) {
                widgets.showError(dialog.window(), exception.getMessage());
            }
        });
        dialog.show();
    }

    private void addAttachment() {
        JobApplication job = applications.getSelectedValue();
        JFileChooser chooser = new JFileChooser();
        if (job == null || chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        attach(job, List.of(chooser.getSelectedFile().toPath()));
    }

    /** Attaches files dropped anywhere on the details. */
    @SuppressWarnings("serial")
    private void acceptFiles(JPanel details) {
        details.setTransferHandler(new TransferHandler() {
            @Override
            public boolean canImport(TransferSupport support) {
                if (!canAttach() || !support.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                    return false;
                }
                if (support.isDrop()) {
                    if ((support.getSourceDropActions() & COPY) == 0) {
                        return false;
                    }
                    // Never move the original file.
                    support.setDropAction(COPY);
                }
                return true;
            }

            @Override
            public boolean importData(TransferSupport support) {
                if (!canImport(support)) {
                    return false;
                }
                try {
                    List<?> dropped = (List<?>) support.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    attach(applications.getSelectedValue(),
                            dropped.stream().map(file -> ((File) file).toPath()).toList());
                    return true;
                } catch (IOException | UnsupportedFlavorException exception) {
                    return false;
                }
            }
        });
        try {
            details.getDropTarget().addDropTargetListener(new DropTargetAdapter() {
                @Override public void dragEnter(DropTargetDragEvent event) {
                    highlight(canAttach() && event.isDataFlavorSupported(DataFlavor.javaFileListFlavor));
                }
                @Override public void dragExit(DropTargetEvent event) { highlight(false); }
                @Override public void drop(DropTargetDropEvent event) { highlight(false); }

                private void highlight(boolean ready) {
                    details.setBorder(BorderFactory.createCompoundBorder(
                            BorderFactory.createLineBorder(ready ? widgets.theme().accent : widgets.theme().border, ready ? 2 : 1),
                            BorderFactory.createEmptyBorder(ready ? 17 : 18, ready ? 17 : 18, ready ? 17 : 18, ready ? 17 : 18)));
                }
            });
        } catch (TooManyListenersException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private boolean canAttach() {
        return applications.getSelectedValue() != null && !copyingFile;
    }

    private void attach(JobApplication job, List<Path> sources) {
        copyingFile = true;
        addFile.setText(sources.size() == 1 ? "Copying file..." : "Copying files...");
        updateControls();
        // Copy large files without blocking the window.
        new SwingWorker<List<String>, Void>() {
            @Override
            protected List<String> doInBackground() {
                List<String> problems = new ArrayList<>();
                for (Path source : sources) {
                    try {
                        store.addAttachment(job, source);
                    } catch (IOException exception) {
                        problems.add(Files.isDirectory(source)
                                ? source.getFileName() + " is a folder. Attach its files instead." : exception.getMessage());
                    }
                }
                return problems;
            }

            @Override
            protected void done() {
                try {
                    List<String> problems = get();
                    JobApplication selected = applications.getSelectedValue();
                    if (selected != null && job.id.equals(selected.id)) {
                        refreshAttachments(job);
                    }
                    if (!problems.isEmpty()) {
                        showError(String.join("\n", problems));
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
        if (job != null && file != null && TrackerDialog.confirm(frame, widgets, "Remove attachment",
                "Remove " + file.getFileName() + " from this application?", "Remove", true)) {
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
            attachments.setVisible(!files.isEmpty());
            attachmentsHeading.setVisible(!files.isEmpty());
        } catch (IOException exception) {
            showError(exception.getMessage());
        }
    }

    private void showError(String message) {
        widgets.showError(frame, message);
    }

    @SuppressWarnings("serial")
    private final class ApplicationRow extends JPanel implements ListCellRenderer<JobApplication> {
        private final JLabel jobTitle = widgets.heading("", 14);
        private final JLabel company = new JLabel();
        private final TrackerUi.StatusLabel status = widgets.new StatusLabel();
        private final JLabel nextLabel = new JLabel();
        private final JLabel sourceHeading = widgets.heading("", 13);
        private final JPanel entry = new JPanel(new BorderLayout(8, 0));

        ApplicationRow() {
            super(new BorderLayout());
            setOpaque(false);
            sourceHeading.setBorder(BorderFactory.createEmptyBorder(12, 9, 4, 9));
            add(sourceHeading, BorderLayout.NORTH);
            JPanel text = new JPanel(new BorderLayout(0, 3));
            text.setOpaque(false);
            text.add(jobTitle, BorderLayout.CENTER);
            text.add(company, BorderLayout.SOUTH);
            entry.add(text, BorderLayout.CENTER);
            // Keep the label at its own height instead of stretching it to the row.
            JPanel statusCorner = new JPanel(new BorderLayout());
            statusCorner.setOpaque(false);
            statusCorner.add(status, BorderLayout.NORTH);
            entry.add(statusCorner, BorderLayout.EAST);
            entry.add(nextLabel, BorderLayout.SOUTH);
            nextLabel.setFont(TrackerUi.BODY.deriveFont(12f));
            nextLabel.setBorder(BorderFactory.createEmptyBorder(3, 0, 0, 0));
            add(entry, BorderLayout.CENTER);
            company.setFont(TrackerUi.BODY.deriveFont(12f));
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends JobApplication> list,
                JobApplication job, int index, boolean selected, boolean focused) {
            NextStep next = NextStep.of(job, LocalDateTime.now());
            jobTitle.setText(job.title);
            String place = job.activity.terms().place();
            company.setText(job.activity.company() + (job.activity.company().isEmpty() || place.isEmpty() ? "" : "  |  ") + place);
            company.setVisible(!company.getText().isEmpty());
            status.show(job.status);
            boolean firstInSource = groupBySource && (index <= 0
                    || !job.source.equalsIgnoreCase(list.getModel().getElementAt(index - 1).source));
            sourceHeading.setVisible(firstInSource);
            sourceHeading.setText(firstInSource ? job.source : "");
            sourceHeading.setForeground(widgets.theme().ink);
            String upcoming = next.soon() ? next.summary() : "";
            getAccessibleContext().setAccessibleName(job.title
                    + (company.getText().isEmpty() ? "" : ", " + company.getText())
                    + ", " + job.source + ", " + job.status
                    + (upcoming.isEmpty() ? "" : ", " + upcoming));
            nextLabel.setText(upcoming);
            nextLabel.setVisible(!upcoming.isEmpty());
            nextLabel.setForeground(next.due() ? widgets.theme().warning : widgets.theme().muted);
            nextLabel.setFont(TrackerUi.BODY.deriveFont(next.due() ? Font.BOLD : Font.PLAIN, 12f));
            jobTitle.setForeground(widgets.theme().ink);
            company.setForeground(widgets.theme().muted);
            entry.setBackground(selected ? widgets.theme().selected : widgets.theme().surface);
            entry.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(focused ? widgets.theme().accent : entry.getBackground()),
                    BorderFactory.createEmptyBorder(10, 8, 10, 8)));
            return this;
        }
    }
}
