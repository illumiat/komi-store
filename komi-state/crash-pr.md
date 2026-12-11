Adds the missing on-device crash capture step: ordinary users no longer need adb to get a stacktrace.

- `CrashLogs.install()` sets an uncaught-exception handler in `GithubStoreApp`.
- Writes `filesDir/crashes/crash-<timestamp>.txt` with app package, Android/device info, thread and full stacktrace.
- Keeps the three newest reports.
- Adds `crashes/` to the existing FileProvider paths and exposes `shareIntent()` for a future explicit "share crash log" action.

No automatic upload and no permission changes; the file is only shared when the user triggers it.

Scope note: this only records Java/Kotlin uncaught exceptions. Native tombstones and ANR traces remain separate work.