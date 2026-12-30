# Job Application Tracker

A Java 25 desktop application for organizing job applications, monitoring postings, and managing interviews and follow-ups. Built with Swing and local storage, with no external dependencies.

**Current version:** 0.28.0

## Features

- Track posting links, sources, companies, locations, salaries, contacts, and application dates.
- Open postings and attachments from the app, fetch available posting details, detect duplicate links, and check for removal or reposting.
- Organize records with categories, source grouping, search, status and workplace filters, and archiving.
- See how many follow-ups and interviews need attention in the sidebar, and act on them from the **Agenda**.
- Manage statuses, timelines, interviews, follow-ups, notes, and attachments.
- See how often and how quickly companies reply for each source, export CSV files, and create or restore ZIP backups.
- See the next step, posting details, notes, and attachments together, and change the status next to the title. **Undo** covers status changes, completed follow-ups, and archiving.
- List upcoming and overdue items first, or sort by newest or company. Applications without a reply for 14 days are flagged.
- Accept a suggested follow-up date after applying.
- Copy a job link before choosing **Add application** to fill in its details. Drop files onto an application to attach them.
- Check every saved job at once and archive those whose posting has closed. If a site limits visits, its remaining jobs are left for a later check.
- Use light or dark mode. The window size, position, and list width are remembered.

## Keyboard shortcuts

| Shortcut | Action |
| --- | --- |
| Ctrl+N | Add an application |
| Ctrl+E | Edit the selected application |
| Ctrl+O | Open the selected posting |
| Ctrl+F | Search |
| Ctrl+G | Open the agenda |
| Delete | Delete the application selected in the list |
| Enter | Open the selected attachment, or edit the notes when they have focus |

## Reminders

Windows notifications announce interviews 30 minutes ahead, and due follow-ups once a day from 09:00. Change this under **Reminders** in the sidebar.

- Reminders need the app to be running. Turn on **Keep running after closing the window** to keep it in the notification area. Right-click its icon there to exit.
- Starting the app again shows the window that is already running with the same data. Exit the app before rebuilding or replacing it.

## Calendar export

Choose **Backup and export > Export calendar** to save upcoming interviews and follow-ups as an `.ics` file, then import it in Google Calendar, Outlook, or Apple Calendar.

- Interviews use the length you entered, which is one hour unless you change it. Follow-ups are all-day events.
- Preparation notes and application notes are not included.
- The file is a copy, so export and import it again after changes. Events keep the same ID, so that calendar apps can update them instead of adding duplicates. After removing an interview or follow-up, delete its event from the calendar yourself.

## Build and run

Requires Windows and JDK 25 to build. From the project directory, run:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\build-windows.ps1
```

The build runs the unit tests in `test/` and stops if any fail. After changing a window or dialog, add `-WindowTests` to also operate the real windows:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\build-windows.ps1 -WindowTests
```

- Windows open and close for under a minute. Avoid using the mouse and keyboard until it finishes.
- These tests use temporary records and settings, and a local test website instead of real ones.
- Pictures of the windows in both themes, and a log for each test, are saved in `dist/window-tests/`.

Launch `dist/JobApplicationTracker/JobApplicationTracker.exe`. The package includes Java. Keep its surrounding folders together when distributing it.

In VS Code, press **F5** for the development profile or **Ctrl+Shift+B** to rebuild the executable. The build script supports `-JdkHome` for custom JDK installations.

## Data storage

- User data is stored in `%LOCALAPPDATA%\JobApplicationTracker`.
- Development data is stored in the Git-ignored `tracker-data/` directory.
- The app backs up automatically when it opens, at most once a day and only after changes. The five most recent backups are kept in a `-backups` folder beside the data directory, such as `%LOCALAPPDATA%\JobApplicationTracker-backups`. Older ones are also kept while any record is damaged.
- To recover from a backup, choose **Backup and export > Restore backup ZIP**. Applications already in the tracker are left unchanged.
- Use `--data-dir <path>` to override the data location. With Java 25 on your PATH, run `java -jar dist/JobApplicationTracker/app/tracker.jar --cli` for the terminal interface.

Dates use `DD-MM-YYYY` throughout the application. Posting details and availability checks depend on the information accessible on each website.

## Version history

See [CHANGELOG.md](CHANGELOG.md) for release history.
