Adds a session-only developer diagnostic mode.

- `DiagnosticSession.install()` runs before Koin/logging and unconditionally resets `enabled = false`, so a restart always shows the switch OFF and never resumes capture.
- A Kermit `LogWriter` mirrors every app log (timestamp, severity, tag, thread, message, stacktrace) to `filesDir/diagnostics/app.log` only while enabled. Writes are on a single-thread executor, with a 2 MB ring trim.
- Settings gains an Android-only "Developer & diagnostics" section with a clear-data warning, a session switch, and a share action enabled only when a session log exists.
- Sharing builds a redacted bundle with app version, package, device, OS, app.log and the latest crash report, then hands it to the existing FileProvider/ShareManager. No upload, no new permission.
- Secrets are redacted (Authorization/Bearer, token/access_token/api_key style values); pure redaction and ring-trim logic have jvm tests.

Session is intentionally not persisted. Closing the switch stops capture; the log stays until the next session starts so a crashed session can still be shared.