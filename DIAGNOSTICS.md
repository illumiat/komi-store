# Diagnostic event and capture-threshold contract

This document describes the diagnostics implementation in Komi Store. Diagnostic events are reported through `DiagnosticReporter`, filtered by the capture threshold and retained in one severity-aware bounded history by `DiagnosticRecorder`, and read through `DiagnosticManagement` by the Tweaks diagnostics screen.

## Ownership and reporting

The application owns one independent logging module. DB, update ports, UI, scheduling, and runtime layers are event producers, not log managers. Their only integration is the reporting interface; they do not depend on storage, settings, export, or logging UI. The logging module owns capture gating, buffering, redaction, recording, retention, querying, and export. It must work before Room, the scheduler, and the network are ready. Android and Desktop supply platform storage adapters without creating separate recording policies.

```text
Module that observes a fact (or KermitLogger warn/error bridge)
  -> report(typedEvent) through the shared DiagnosticReporter
  -> capture-threshold gate (zero allocation/serialization when suppressed)
  -> per-severity bounded queue
  -> redact secrets and local user/app paths, write one JSONL record to log.txt
  -> in-app diagnostics screen queries one retained history with structured fields
  -> user exports or shares the same redacted records; nothing is uploaded automatically
```

- Record at the semantic boundary that can confirm the fact: decision, port failure/rejection, transaction completion, state publication, or lifecycle transition. Each layer reports its own fact, not another copy of the same failure.
- The application composition root supplies `DiagnosticReporter` and binds `KermitLogger.bindDiagnosticReporter(recorder)` at startup so `warn` and `error` logs across modules are bridged into `runtime.log` with a thread-local recursion guard.
- Android startup also checks `CrashLogs.latest` and reports any unreported uncaught crash as `runtime.uncaughtCrash` using only the exception class name and first `zed.rainxch.*` stack frame (never raw exception messages).
- Aggregate ordinary high-frequency events. Do not report every recomposition, scroll frame, byte, poll, or database access.
- `report(event)` is non-blocking: events suppressed by the capture threshold return immediately with zero serialization and zero drop accounting; a full queue counts a dropped event for that severity instead of waiting. `flush()` waits until every accepted event has reached its sink.

## Capture threshold vs display filter

| Severity, low to high | Meaning | Default capture |
|---|---|---|
| `DEBUG` | Implementation detail for targeted investigation | Suppressed unless verbose capture window is active |
| `INFO` | Expected lifecycle transitions and normal outcomes | Suppressed unless verbose capture window is active (or `alwaysRecord = true`) |
| `WARN` | Actionable anomaly or degraded behavior | Always captured |
| `ERROR` | Operation failed or invariant violated | Always captured |

- **Default capture threshold is `WARN`.** Ordinary `DEBUG` and `INFO` events are dropped at the entry of `DiagnosticRecorder.report` before timestamp formatting, allocation, queuing, or JSON serialization, and do not increment `droppedEvents`.
- **Temporary verbose capture window:** `DiagnosticManagement.setVerboseCaptureUntil(untilEpochMs)` lowers the active capture threshold to `DEBUG` until `untilEpochMs` (persisted in `TweaksRepository` and restored on startup if not yet expired). Once `now() >= untilEpochMs`, the recorder atomically clears the deadline and reverts to `WARN`. `clearHistory()` clears retained records without cancelling an active verbose capture window.
- **`alwaysRecord` bypass:** low-frequency critical fallback or lifecycle events (such as `SchedulingFallbackEvent`) may set `alwaysRecord = true` so they are captured even under the default `WARN` threshold.
- **Independent display filter:** `visibleLevels` is a viewer query filter only and never alters capture behavior. Its default is `WARN + ERROR`.
- **Bounded retention:** each severity has its own bounded queue (`Channel`, capacity 64) and its own `droppedEvents` / `writeFailures` counters. The disk budget is shared (`DiagnosticCapacity`, default and minimum 4 MiB). When over budget, `DiagnosticLogRing.trimBySeverity` evicts the lowest severity first (`DEBUG` -> `INFO` -> `WARN` -> `ERROR`), oldest first within one severity, down to 75%.
- Redaction strips credentials, tokens, URL passwords, Windows/macOS/Linux user directory segments (`<user>`), and Android private data/storage prefixes (`<app-data>`). A write failure increments `writeFailures` and never recursively logs back into the same sink.

## Event schema and correlation

| Field | Contract |
|---|---|
| `schemaVersion`, `event` | Versioned envelope (`schemaVersion = 1`) and stable event name (`db.*`, `update.*`, `ui.*`, `runtime.*`, `scheduling.*`). |
| `severity` | `DEBUG`, `INFO`, `WARN`, or `ERROR`, assigned by the event definition. |
| `component`, `outcome`, `reasonCode` | Owning module (`db`, `update`, `ui`, `runtime`), typed outcome, and stable reason code. Raw exception text is not a reason code. |
| `operationId` | Created at the initiating boundary and propagated across layers (including `SourceObservationIngress`, `LocalProbePort`, `UpdateGateway`, and `UpdateStore`). |
| `parentOperationId`, `stage`, `attemptId` | Causally related operations, execution stages, and individual attempts. |
| `processSessionId`, `sequence`, `recordOrder`, `timestamp` | Sequence and record order are assigned by the recorder within a process session. |
| `data` | Per-event allowlisted typed fields, decoded back into `DiagnosticRecord` alongside `component`, `outcome`, `reasonCode`, `stage`, `attemptId`, and `parentOperationId`. |

## Retention, query and export

- Android writes the shared file under `filesDir/diagnostics/v2/log.txt`; Desktop writes it under the app-data directory at `diagnostics/v2/log.txt`.
- `DiagnosticManagement.query(filter, cursor, limit)` pages newest-first and populates structured `DiagnosticRecord` fields (`component`, `outcome`, `reasonCode`, `stage`, `attemptId`, `parentOperationId`, `data`) from the JSONL envelope.
- `DiagnosticManagement.prepareExport(scope, filter)` supports `CURRENT_RESULTS` and `ALL_RETAINED` and carries `schemaVersion`, `captureThreshold`, `verboseCaptureUntilEpochMs`, `capacity`, `levelCounts`, `droppedEvents`, and `writeFailures`. Both `AndroidDiagnosticSessionController` and `DesktopDiagnosticSessionController` emit these metadata lines in the share bundle header.
- `clearHistory()` clears the shared file plus legacy lane/unified files (`debug/info/warn/error.jsonl`, `events.jsonl`) and increments `historyGeneration`.

## Instrumentation in the update and runtime stack

| Source | When to report | Required facts |
|---|---|---|
| `SourceObservationIngress` | `update.portOutcome` (`port = "ingress"`) when `IngressGate.admit` rejects a window or drops malformed assets | `outcome` (`rejected` / `sanitized`), `reasonCode`, `operationId`, `sourceKind`, sanitized `host`, `droppedAssets` |
| `LocalProbePort` | `update.portOutcome` (`port = "localProbe"`) on `driftedDuringProbe` or `PackageMonitor` / APK digest failures | `outcome` (`drifted` / `failed`), `reasonCode`, `operationId`, `stage`, `exceptionClass` (never raw APK paths) |
| `UpdateGateway` | `update.decision` on verdict; `update.portOutcome` (`port = "gateway"`) on window regression guard or top-level failure | `outcome`, `reasonCode`, `operationId`, `attemptId`, `stage` |
| `UpdateStore` | `db.writeOutcome` and `update.applyOutcome` after transaction completion for `commit` and direct mutations | `writeKind`, `commitStatus`, `affectedRows`, `updateFlagBefore`, `updateFlagAfter`, `fenceAdvanced` |
| `KermitLogger` / `CrashLogs` | `runtime.log` on `warn`/`error` (guarded against recursion); `runtime.uncaughtCrash` on unreported Android crash file | `stage` (tag), `reasonCode`, redacted single-line `summary` (crash reports use exception class + first `zed.rainxch.*` frame only) |
