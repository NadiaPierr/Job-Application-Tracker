# Job Application Tracker

A Java 25 desktop application for organizing job applications, monitoring postings, and managing interviews and follow-ups. Built with Swing and local storage, with no external dependencies.

**Current version:** 0.15.1

## Features

- Track posting links, sources, companies, contacts, and application dates.
- Fetch available posting details, detect duplicate links, and check for removal or reposting.
- Organize records with categories, source grouping, search, filters, and archiving.
- Manage statuses, timelines, interviews, follow-ups, notes, and attachments.
- Review source performance, export CSV files, and create or restore ZIP backups.
- Use light or dark mode with expandable application details.

## Build and run

Requires Windows and JDK 25 to build. From the project directory, run:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\build-windows.ps1
```

Launch `dist/JobApplicationTracker/JobApplicationTracker.exe`. The package includes Java. Keep its surrounding folders together when distributing it.

In VS Code, press **F5** for the development profile or **Ctrl+Shift+B** to rebuild the executable. The build script supports `-JdkHome` for custom JDK installations.

## Data storage

- User data is stored in `%LOCALAPPDATA%\JobApplicationTracker`.
- Development data is stored in the Git-ignored `tracker-data/` directory.
- Use `--data-dir <path>` to override the data location. With Java 25 on your PATH, run `java -jar dist/JobApplicationTracker/app/tracker.jar --cli` for the terminal interface.

Dates use `DD-MM-YYYY` throughout the application. Posting details and availability checks depend on the information accessible on each website.

## Version history

See [CHANGELOG.md](CHANGELOG.md) for release history.
