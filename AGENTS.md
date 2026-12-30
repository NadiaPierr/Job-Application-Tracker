# Windows executable

When a change affects the application, run `build-windows.ps1` before completing the task. The package uses the version printed by `App --version` and is written to `dist/JobApplicationTracker/`.

When a change affects a window or dialog, run `build-windows.ps1 -WindowTests` instead. It also operates the real windows with temporary data and saves pictures in `dist/window-tests/`. Update the window tests in `test/` when the behavior they check changes.
