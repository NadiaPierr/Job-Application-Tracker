# Changelog

### 0.22.0

- Hid status filters that have no matching applications.
- Notes now open for editing when clicked. **Open** and **Remove** appear on the selected attachment, and empty sections shrink to **Add notes** or **Add file**.
- Added **Follow-up** to the **More actions** menu.
- Removed the outlines on secondary buttons and the lines between sections.
- Simplified the application list to the title, company, and status, with the next step shown only when it is overdue or within 7 days.

### 0.21.0

- Replaced the row of statuses with one colored button next to the job title.
- Moved posting checks, check history, category, interviews, and the timeline to the **More actions** menu, and added **Copy link** there.
- Showed only the posting details that are recorded, and combined the posting date with its age.

### 0.20.0

- Restyled scrollbars, menus, drop-downs, tables, the file chooser, and every dialog to match the rest of the app in both themes.
- Added errors next to the fields they concern when editing follow-ups, interviews, and source performance dates.
- Interviews can now be added, edited, and removed without the list closing in between.

### 0.19.0

- Added a sidebar for applications, the agenda, archived applications, source performance, and backups, replacing the **Data** menu and toolbar.
- Added status filters with counts below the search box and colored status labels. Category and source grouping are under **More filters**.
- Turned the agenda into a page grouped by due date, with actions on each entry. A count in the sidebar replaces the notice at the top.
- Rebuilt the application form with the link first, optional fields in their own section, and errors next to the fields they concern. The category can now be changed there too.
- Moved **Archive** and **Delete** to a menu, and added **Undo** for archiving.

### 0.18.0

- Showed posting details, notes, attachments, and activity on one page instead of in collapsed sections.
- Added the next follow-up or interview to the top of an application, with its main action, and to the application list.
- Changed statuses to save in one click, with **Undo** for status changes and completed follow-ups.

### 0.17.0

- Added automatic daily backups that keep the five most recent copies.
- Extended the automated tests and moved dialogs and shared components out of the main window class.

### 0.16.0

- Added buttons to open postings and attachments.
- Made the posting date optional.
- Added the company to **Fetch details** and decoded special characters in fetched titles.
- Included follow-up and interview notes in search.
- Added deletion, which moves an application to the Recycle Bin.
- Added a notice for due follow-ups and interviews in the next seven days.
- Added keyboard shortcuts, an app icon, and a clearer message when an attachment name is already in use.

### 0.15.3

- Fixed CSV exports, restores, and new posting checks failing when an application's check history is damaged. Backups now leave damaged history out and report it.

### 0.15.2

- Kept readable applications available when another record is damaged, with a warning naming the affected files.
- Fixed fetching and checking postings that redirect from HTTP to HTTPS.
- Set **Applied on** to today when a saved application without a date is marked as applied.
- Improved duplicate detection for links that differ only by tracking parameters, a trailing slash, or HTTP and HTTPS.
- Added automated tests to the Windows build.

### 0.15.1

- Added icons to the desktop menu, toolbar, and expandable sections.

### 0.15.0

- Simplified the desktop overview and moved additional controls into expandable sections.

### 0.14.0

- Added status timelines, interview scheduling, company and contact fields, reversible archiving, and source performance.

### 0.13.0

- Added grouping by posting source.

### 0.12.0

- Added an optional application date to records and CSV exports.

### 0.11.0

- Added follow-up dates and notes, search and status filters, duplicate-link detection, posting check history, backup and restore, and CSV export.

### 0.10.0

- Added **Check posting** to check a saved link for removal notices and newer posting dates.

### 0.9.0

- Added a dark desktop theme and a theme switch that remembers your selection.

### 0.8.0

- Refreshed the desktop layout, application list, and action styling.

### 0.7.1

- Made **Fetch details** refresh prefilled fields on saved applications.

### 0.7.0

- Added **Fetch details** to prefill the source, title, and posting date from a link.

### 0.6.0

- Added editing for saved application details in the desktop and terminal interfaces.

### 0.5.0

- Added optional custom categories and category browsing.

### 0.4.1

- Changed posting date entry and display to `DD-MM-YYYY`.

### 0.4.0

- Added per-user storage, a separate VS Code development profile, and a `--data-dir` option.

### 0.3.0

- Added a Swing desktop interface for tracking applications and attachments.

### 0.2.0

- Updated the build and VS Code workspace to use Java 25.

### 0.1.0

- Added link-based application entry, posting source, posting date, and elapsed time.
- Added application status updates and local file attachments.
- Added persistent storage with application data format version 1.
