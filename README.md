# Job Application Tracker

A Java 25 desktop application for organizing job applications, monitoring postings, and managing interviews and follow-ups. Built with Swing and local storage, with no external dependencies.

**Current version:** 0.22.0

## Features

- Track posting links, sources, companies, contacts, and application dates.
- Open postings and attachments from the app, fetch available posting details, detect duplicate links, and check for removal or reposting.
- Organize records with categories, source grouping, search, status filters with counts, and archiving.
- See how many follow-ups and interviews need attention in the sidebar, and act on them from the **Agenda**.
- Manage statuses, timelines, interviews, follow-ups, notes, and attachments.
- Review source performance, export CSV files, and create or restore ZIP backups.
- See the next step, posting details, notes, and attachments together, and change the status next to the title. **Undo** covers status changes, completed follow-ups, and archiving.
- Use light or dark mode.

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

## Build and run

Requires Windows and JDK 25 to build. From the project directory, run:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\build-windows.ps1
```

The build runs the tests in `test/` and stops if any fail.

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
