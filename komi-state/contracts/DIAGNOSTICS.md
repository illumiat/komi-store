# Diagnostic event contract

This is the repository contract for diagnostic instrumentation, reporting, local recording, and export on Android and Desktop. The shared reporter and the existing DB, Main, and UI instrumentation described here are requirements for follow-up work, not a claim that they already ship.

## Ownership and reporting

The application owns one independent logging module. DB, Main, UI, scheduling, and other features are event producers, not log managers. Their only integration is the reporting interface; they do not depend on storage, settings, export, or logging UI. The logging module owns filtering, redaction, buffering, recording, retention, querying, and export. It must work before Room, the scheduler, and the network are ready. Android and Desktop can supply platform storage adapters without creating separate recording policies.

The in-app log viewer and settings are clients of this module: they query the same redacted history and change the shared recording threshold through its management interface. Display filters only change what the viewer shows; they do not change what gets recorded. The viewer does not read legacy files directly, receive raw events, or maintain a second history.

```text
Module that observes a fact
  -> report(typedEvent) through the shared DiagnosticReporter
  -> validate and redact; offer to a bounded queue without blocking
  -> one background writer appends versioned, line-oriented structured records
  -> user views or explicitly exports diagnostics; no automatic upload
```

- Record at the semantic boundary that can confirm the fact: decision, transaction completion, state publication, or lifecycle transition. Each layer reports its own fact, not another copy of the same failure. Pure decision functions return the outcome and evidence category; their callers report it.
- The application composition root supplies the reporter. Reuse an existing output adapter if it meets this contract. Modules do not choose a file, format an unstructured message, send telemetry, or surface a UI alert through `report`. Use a bounded startup buffer before the writer is ready; reporting must not depend on Room, network, or scheduler readiness.
- Aggregate ordinary high-frequency events. Do not report every recomposition, scroll frame, byte, poll, or database access. For live work, expose its current wait reason and elapsed time in a diagnostic snapshot rather than polling into the log.

## Severity and recording policy

| Severity, low to high | Meaning | Examples |
|---|---|---|
| `DEBUG` | Implementation detail for targeted investigation | Candidate ordering, an individual cache lookup |
| `INFO` | Expected lifecycle transitions and normal outcomes | Update decision, DB commit, UI publication, normal retry or cancellation |
| `WARN` | Actionable anomaly or degraded behavior; the operation may still continue or recover | Upstream throttling, FGS unavailable with best-effort download, unexpected quota refusal |
| `ERROR` | An operation failed or an invariant was violated and needs investigation | Unrecoverable DB failure, terminal download failure, invalid state transition |

- The event catalog defines each event's severity, or a severity mapping by outcome when the same event has several outcomes. The diagnostic manager owns the minimum recording level; callers do not bypass it or promote routine events just to get them into a release log.
- Release builds default to `WARN`: persist `WARN` and `ERROR`. A user can temporarily lower the threshold to `INFO` for an end-to-end reproduction or `DEBUG` for targeted investigation. Temporary capture expires and reverts to `WARN`; it cannot recover events that were filtered earlier. Changing the threshold applies to new events, not records already on disk.
- Filter before buffering and writing; threshold filtering is intentional, not an overload drop. Exports include the capture level and level changes for the available interval, so absence of an `INFO` event below the threshold is not treated as missing evidence. Redaction and resource budgets apply at every level.
- A warning or error must be useful without a preceding `INFO` trace: include the operation ID, stage, reason and relevant bounded, redacted state known at the time. Do not assume a successful cross-layer history can be reconstructed from the default log.

## Line-oriented physical format and shared decoding

- Each independent event, queue candidate entry, snapshot header, and snapshot footer occupies exactly one line. Fields use a contract-defined delimiter; a single record must not be pretty-printed across multiple lines. A queue snapshot consists of a header, one line per candidate, and a footer containing the actual candidate count, truncation count, and known dropped count. A missing or duplicate footer, wrong columns, invalid escaping, or a count mismatch makes the evidence incomplete.
- `schemaVersion` defines the record envelope. `catalogVersion` defines event and record types, numeric encodings, and column meanings. Column order is fixed for each record type. Dynamic strings either exclude delimiters and control characters or use reversible escaping for the delimiter, escape character, and CR/LF. Unknown schemas, catalogs, record types, or codes must not be guessed from position.
- Line-oriented structured records are the abstract physical contract. Legacy JSONL is one encoding, while versioned compact delimiter-separated records are another. The logical event model is independent of physical encoding and may reference OpenTelemetry's timestamps, severity, correlation context, and structured attributes without adopting OTLP or its SDK. New write formats must be explicitly identifiable rather than inferred from content. Legacy inputs keep their explicit decode and migration path.
- Compact encoding is not encryption, redaction, or access control. Fields are allowlisted and redacted before recording. The viewer and export use the same catalog and decoder for legacy and compact records, with no second history, query semantics, viewer, or export path.
- Expensive snapshots, formatting, and string construction are skipped for events rejected by the current capture threshold. High-frequency events are aggregated. Queue snapshots are bounded and generated asynchronously only at a threshold or for an explicit diagnostic need.

## Reference and evidence boundaries

- [Logback Rolling File](https://logback.qos.ch/manual/appenders-rolling.html), [NLog FileTarget](https://nlog-project.org/documentation/v6.0.0/html/T_NLog_Targets_FileTarget.htm), and [Java FileHandler](https://docs.oracle.com/en/java/javase/11/docs/api/java.logging/java/util/logging/FileHandler.html) are references only for per-file rollover, file-count limits, and total-retention budgeting. Their default capacities, filenames, archive scope, and eviction behavior are not Komi's current behavior.
- [Kermit](https://kermit.touchlab.co/docs/) is a reference only for severity filtering and lazy message evaluation, not for Komi's writer, query model, or storage implementation.
- [OpenTelemetry Logs Data Model](https://opentelemetry.io/docs/specs/otel/logs/data-model/) is a reference for logical records, timestamps, severity, correlation context, and structured attributes. It does not imply OTLP or an SDK, and it does not replace Komi's line format, snapshot integrity, redaction, or loss semantics.

## Event schema and correlation

| Field | Contract |
|---|---|
| `schemaVersion`, `catalogVersion`, `event` | Versioned envelope and stable event identity. Existing fields and codes must not silently change meaning. |
| `severity` | `DEBUG`, `INFO`, `WARN`, or `ERROR`, assigned by the event definition and used by the recording policy. |
| `component`, `outcome`, `reasonCode` | Owning module, typed outcome, and stable reason code. Raw exception text is not a reason code. |
| `operationId` | Created at the initiating boundary and propagated across layers. A shared execution has one execution ID; joined callers reference it. |
| `parentOperationId`, `stage`, `attemptId` | Use when applicable for causally related operations, execution stages, and individual attempts or network hops. |
| `timestampUtc`, `observedTimestampUtc` | UTC time when the event occurred and when the recorder received or wrote it, for display, filtering, and cross-evidence alignment. |
| `processSessionId`, `recordOrder` | Process session separates restarts. The recorder assigns a strict storage order; pagination and ordering do not depend only on timestamps. |
| `monotonicMs`, `durationMs` | Queueing, stage duration, and expiry calculations use monotonic time within one process session, never subtraction across processes. |
| `data` | Per-event allowlisted typed fields, such as flags, counts, evidence categories, and controlled error codes. |

A durable workflow may use an existing opaque ID, such as `downloadId`, to correlate restart and recovery. If the cause or source operation is unknown, say so; time proximity is not correlation. Do not add diagnostic fields to business DTOs or the Room schema simply to carry an ID. Reject or sanitize fields before buffering or persisting them. Do not record credentials, cookies, account identifiers, full URLs, local paths, request or response bodies, SQL or bind values, full business objects, or unsanitized exception text. Viewing and export use the same redacted records.

## Replacement of built-in logging

Inventory existing producers, writers, viewers, and exports before changing behavior. Migrate producers through the shared reporter; a temporary compatibility adapter may translate legacy events only if it preserves the same filtering and redaction path. For each migrated producer, disable its legacy persistent writer when switching it over. Do not merge unverified legacy history into the new viewer or export. At completion, the app owns one diagnostic history and one recording policy, and superseded writers/settings/viewers are removed. Platform debug output is not a second user-facing history.

Verify a migrated event is recorded at most once and is governed by the same threshold in both viewer and export. Updating a display filter must not alter capture, and changing the capture threshold must not rewrite stored records.

## Local recording and export

- Use app-private storage separate from browsing cache and downloads, and write asynchronously in batches. Total storage is user-configurable with a product default of 4 MB; this is not a minimum or an immutable limit. Enforce both a per-file budget and a total budget covering every active and archived file, including files for all severities. Do not rely on archive counts alone. Evict the oldest ordinary records first while preserving critical `WARN` and `ERROR` records where possible. Per-file rollover and total-budget eviction are separate actions: rollover does not prove total-budget compliance.
- Lowering the total budget starts bounded asynchronous eviction until active and archived files fit again. Raising it only increases future retention capacity and never restores evicted records. Lowering the per-file budget does not rewrite historical files; an active file already above the new limit rolls before the next append. Configuration changes must not rewrite record contents, capture thresholds, or existing evidence gaps. Eviction follows the exact order oldest `DEBUG`, oldest `INFO`, oldest `WARN`, then oldest `ERROR`. Even `ERROR` records are evicted when necessary to enforce the hard total cap. Active files are never deleted directly: the single writer rotates them before eviction and serializes appends, rollover, and deletion. If an append would exceed the active file budget, rollover happens first. A record is never split across lines or files; an oversized record is dropped and counted. The writer maintains a manifest of active/archive files and bytes, reconciles it with actual files at startup, and never claims capacity compliance after a deletion failure.
- The writer, queue, and startup buffer all have finite budgets owned by the diagnostic implementation, not by individual callers. Under pressure, coalesce or drop repeated ordinary events first and reserve room for critical ones. Critical events may still be dropped once their bounded capacity is exhausted. Count losses by category and persist a loss summary when writing resumes. A write failure must not recursively report into the same sink.
- Logging must not block the UI or download path, extend a database transaction, or change a business outcome. A process stop can lose events that were not yet flushed. Rotation, losses, or a missing terminal event are limits on the evidence, not proof that nothing happened.
- Show recent redacted records and allow filtering by operation ID. User-initiated export includes the records, build and schema versions, available time range, and known dropped-event counts. Do not upload by default.

## Instrumentation in the update stack

The source PR numbers identify the original scope, not the delivery status of diagnostic follow-ups. Confirm the exact call sites against the corresponding PR before implementation.

| Source | When to report | Required facts |
|---|---|---|
| DB #1287 | `db.writeOutcome` after the transaction returns; `db.migrationOutcome` if the touched scope includes migration | Committed, no write/CAS miss, rolled back, or failed. Include the operation category, affected-row count when available, and relevant typed state transition. Never report a statement inside a transaction as a committed write. |
| Main #1288 | `update.decision` at the check or install-settlement decision; `update.applyOutcome` when applying that decision finishes | Update available, no update, or insufficient evidence; evidence category and comparison result; applied, not applied, superseded, or failed. A successful decision is not evidence of a successful write. |
| UI #1295 | `ui.updateIndicator` on observable state publication or transition, not during each composition | Visible, hidden, or unknown; reference the source operation or state revision when available. Publication is not proof of a rendered frame. If a reopened page reads an existing snapshot with no traceable operation, mark the source as `persistedSnapshot` and report the original operation as unknown. |

## Verification

- Verify that the default release threshold retains only `WARN` and `ERROR`, and that an anomaly can be diagnosed from those records alone. Check that temporary capture expires, the export reports the capture level, and threshold filtering is distinct from buffer loss.
- With a release build at temporary `INFO` capture and only its diagnostic export, trace installation of an unchanged rolling-tag build through Main's no-update decision, the DB commit clearing the flag, and the UI publishing the hidden indicator. Use correlation IDs or explicit snapshot provenance, not timestamp proximity.
- Also exercise changed digest, rollback or CAS miss, stale results arriving late, and reopening from an untraceable snapshot. Assert that no layer claims an outcome it did not observe. Use an in-memory reporter for event, correlation, and commit-order tests.
- Verify total-budget accounting with active files, asynchronous eviction after a budget decrease, no restoration after an increase, preservation of critical `WARN` and `ERROR` records, and expiry of temporary capture. Test per-file rollover separately from total-budget eviction.
- Verify single-line records, delimiter and newline escaping, fixed column order, unknown schema/catalog/record types, missing or duplicate footers, count mismatches, and truncation. An incomplete snapshot must not be presented as complete evidence. Legacy JSONL and compact records use the same query and export decoder, and capacity or format changes never rewrite existing records.
- Independently verify actual release recording, rotation, overload loss accounting, write failure, restart, redaction, and explicit export. Compare startup, scrolling, and active download under the same load with and without diagnostic instrumentation. Ship required events alongside each behavior change rather than deferring them to a cleanup PR.
