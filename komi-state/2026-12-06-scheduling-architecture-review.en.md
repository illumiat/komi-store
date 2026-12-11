# Komi Store Scheduling Architecture Contract (Review Draft)

Status: review draft, not approved, no product code changes.  
Purpose: collect the agreed boundaries, states, failure semantics, and acceptance criteria in one document that can be reviewed clause by clause.  
See the [design index](2026-12-01-parallel-scheduling-design.md) for the current specifications. This draft preserves the original review; see the [review response](scheduling-review-response.md) for this round.  
Chinese: [调度层架构契约（评审稿）](2026-12-06-scheduling-architecture-review.md).

## Review Follow-up

The original clause and question numbers below are retained for reference, not as the latest rules. For the five points addressed in this round, use the current specifications for [task outcomes and stopping](scheduling-kernel.md#32-共用-taskhandle-与结果契约), [admission order](scheduling-kernel.md#41-准入顺序), [visible capacity and the three admission tiers](scheduling-scene.md#52-可见保留), and [the three page phases and close event](scheduling-scene.md#76-页面三阶段与关闭事件sched-scene). Those rules supersede the draft's unconditional lending of idle capacity, blanket lowest-priority fallback for missing context in release builds, and retention of all permits after a stop timeout.

See [current decisions D22–D31](2026-12-04-scheduling-decisions.md#d22d31现行设计决策) for the additional revisions: public cancel records intent only, focus is excluded, three page phases plus a close event, measured mirror profiles with networkGeneration, monotonic freshness for all sources, targeted startup reconciliation, UI result projection, and compact line-oriented diagnostics. C1–C30 and R1–R8 retain their original numbers; these revisions do not imply reviewer approval. The AutoUpdate unvalidated-APK fix is evidenced by #1288 commit `89dda8249e2babdbe9d894ecee51c8ff03ee2392`; the other two issues remain pending reproduction.

## 0. Review Notes

Annotate contract clauses by `C` number and answer open questions by `R` number. Focus on:

```text
overlapping ownership
holes in the state machines
recoverability of failures and cancellation
testability
migration order that could produce two schedulers
```

This draft does not reopen agreed goals. It checks whether they are expressed accurately. Concrete concurrency limits, timeout values, and retention capacities are not frozen here; they are measured parameters.

## 1. One-Sentence Goal

The scheduling layer does not put every task into one global queue. It gives page intent, execution resources, and lifecycle ownership clear owners so that correctness, explicit user actions, and visible content survive together when resources are scarce.

```text
The page says what it needs now.
The scheduler decides whether it can run now and which work goes first.
The executor does the work and actually stops when asked to stop.
```

```text
SceneSession
  demand(WorkKey, level)
        |
        v
Coordinator: demand / fairness / admission / cancellation
        |
        +--> NamedOperation
        |       |
        |       v
        |   NetworkGateway --> host / mirror
        |
        +--> DownloadExecutionHost --> FGS / notification
        |
        +--> BrowsingCache --> disk
```

## 2. Design Principles and Conflict Priority

### 2.1 Principles

```text
P1 Correctness over continuity
P2 The executor owns its lifecycle
P3 Unify the network egress, not the global queue
P4 Throughput first, but do not starve visible content
P5 Keep cache eviction, freshness, and page refresh separate
P6 Keep lifecycle actions separate; do not create one universal "logout"
```

### 2.2 Conflict Order

```text
correctness and recoverability
-> explicit user action
-> throughput
-> no starvation of visible content
-> scene fairness
-> background and prefetch
```

## 3. Domain Model

| Concept | Meaning | What it is not |
|---|---|---|
| `SceneSession` | Lifetime of one page visit | Not a resource identity and not a cache key |
| `SceneDemand` | A page registering "I need this resource at this priority" | Not a start command and does not carry arbitrary lambdas |
| `WorkKey` | Stable resource identity used for deduplication and Join | Not a page URL, file path, or UI instance |
| `NamedOperation` | Named operations such as `UpdateTasks` and `DownloadTasks` | Not a generic `submit(spec, lambda)` |
| `WorkContext` | Who initiated the work, which operation owns it, its priority, and its causal links | Not an optional debugging field |
| `TrafficClass` | `BrowsingText`, `BrowsingImage`, or `BulkTransfer` | Not a repository host |
| `ResourceLease` | A held permit against an execution budget | Not a coroutine and not released automatically when `await` is cancelled |
| `BrowsingCache` | Independent disk cache for UI-visible browsing resources | Not APK or user-file storage |

### C1: Named Operations Only

Every entry point that creates shared resources, spans page lifetimes, or produces cancellable work must be a named operation. Callers must not submit arbitrary suspend lambdas for the scheduler to execute.

```text
Allowed: UpdateTasks.checkWindow(packageName)
Allowed: DownloadTasks.enqueue(request)
Forbidden: Schedule.submit(spec, scope) { ... }
```

**Failure semantics:** an entry point whose resources, host, cancellation behavior, and owner cannot be proven does not enter the scheduling layer.

### C2: SceneDemand Expresses Priority Only

A page registers a `WorkKey` and a demand level. It does not start work directly. Actual loading is submitted by a named operation.

```text
Critical / Visible / Prefetch / Background
```

`focused` is not a default resource level. Focus promotes direct user actions only; it does not promote every resource on that page.

**Failure semantics:** a page may withdraw only its own demand. It may not directly cancel shared work that another page still needs.

## 4. Page Lifecycle Contract

### C3: WorkKey Is Resource Identity; SceneSession Is Visit Identity

The same `WorkKey` may be registered by multiple pages. Cache and network deduplication use `WorkKey`; page state and generations use `SceneSession`.

```text
Page A leaving does not mean the resource is cancelled.
Page A returning is a new SceneSession, not the old page coming back to life.
```

### C4: Closing a Page Withdraws Demand Only

`SceneSession.close()` must be idempotent. It withdraws that session's demand and waiter registrations, does not delete cache entries, and does not cancel work that still has another valid demand.

```text
close()
-> withdraw this session's demand
-> detach this session's waits
-> coordinator recomputes remaining demand
-> do not block the UI; cleanup completes in the background
```

### C5: Completion, Incompleteness, and the Leave Race

| Point in time | Result |
|---|---|
| Content is complete and validated, and the resource has a `cacheProfile` | Register the cache commit immediately; page exit does not revoke it |
| Content is complete but the resource has no `cacheProfile` | Publish to the page only; release it after the page leaves |
| Body incomplete, validation failed, or request aborted | Withdraw demand; cancel if unobserved; do not write a partial cache entry |
| Page close happens before completion | Cancel the unfinished work; the late result must not be published |
| Completion happens before page close | Cache commit continues; the page only detaches |
| Another page still needs the same WorkKey | Do not cancel because the current page left |

Completion and close may have exactly one linearized result. It must be impossible to "complete the bytes but lose them because the page left", or to "cancel the request but leave a partial entry that can be hit".

### C6: User Downloads Are Not Page Lifecycle

A user-accepted APK or large-file download is owned by the download operation:

```text
Page exit -> download continues
Process killed -> Interrupted, progress retained
Next launch -> resume with Range / digest
```

Page close, backgrounding, and notification-permission denial do not cancel the download. Only an explicit user `cancel` does.

## 5. Scheduling, Admission, and Fairness

### C7: One Admission Checks Every Applicable Budget

```text
effective cap = min(global, host, credential, trafficClass, source)
```

An admission must atomically check and account against every applicable bucket. It cannot use the `min` of one path as the whole answer. For example, with a global cap of 4 and two hosts capped at 3 each, total concurrency still cannot exceed 4.

- A concurrency permit is released when the request body ends, closes, or cancellation is confirmed.
- Request-window usage advances with time. It does not roll back when a concurrency permit is released.
- Configuration may tighten limits or declare caps. It cannot bypass upstream cooldown.

### C8: Fairness Is Measured in Admission Opportunities, Not Bytes

At the same effective demand level:

```text
visible scenes rotate with equal weight
each successful admission counts as one share
within a scene, choose an admissible candidate in submission order
shared work runs once and is charged to the scene selected for that round
a candidate blocked by cooldown is skipped without losing a share or accumulating catch-up credit
```

The first version guarantees admission opportunity, not identical execution time for jobs of different sizes. Focus promotes direct user actions only, not ordinary visible resources.

Configure `reserveForVisible` per bottleneck. Reserve execution or network capacity, not an empty queue. Background work may borrow the reserve when no visible demand exists; the reserve is reclaimed at the next admission when visible demand appears. With `cap=1`, there is no parallel slot to reserve, so background work must not start while visible demand exists. Do not apply one global fixed reserve across every host and local slot.

### C9: Overload Must Be Bounded

- Deduplicate first, then limit the number of unique pending jobs.
- Readiness waits, execution queues, retry waits, and network cooldowns must all be bounded.
- Expand batches in chunks according to available capacity; do not create one child task per input item up front.
- A page publishes a latest-viewport snapshot and coalesces intermediate changes; stale prefetches must not come back to life after resources recover.
- At saturation, withdraw invalid prefetches first. If admission is still impossible, return an identifiable overload result.
- Accepted user downloads retain persistent state and must not be treated as eviction candidates.

### C10: Cancellation, Stopping, and Timeout

| Event | Result |
|---|---|
| A waiter leaves while other demand or an owner remains | Detach only; recompute priority from remaining demand |
| Queued cancellation wins before admission | Remove atomically; do not start; do not hold a permit |
| Admission wins before cancellation | Enter `Stopping`, revoke eligibility to publish normal results, and send one stop request to the underlying executor |
| A same-key request arrives while `Stopping` | Do not Join the stopping execution; merge it into a bounded candidate and admit again after the old execution stops |
| The executor confirms stop and cleanup completes | Return the permit and publish the terminal state |
| Stop confirmation times out | Return `StopTimedOut`; the task remains `Stopping` and retains its permit and key; record a `WARN`; do not pretend it is cancelled and do not start another same-key execution |

`stopConfirmTimeoutMs` starts when the stop request is registered. Repeated cancellation does not reset it. UI wait deadlines, task runtime timeouts, and stop-confirmation timeouts are three separate concerns; they do not share one value. The actual millisecond value is measured per platform adapter.

### C11: Retry and Cooldown Have One Owner Each

```text
Gateway: network cooldown, request window, whether another network attempt is allowed
NamedOperation: whether to retry, how many times, and whether the business operation is retryable
WorkManager: background recovery and system retry
```

Retries must not stack across layers. No execution permit is held during cooldown or backoff. Re-admission rechecks the owner, latest demand, and budget. A candidate blocked by one host must not block other admissible candidates.

## 6. NetworkGateway Contract

### C12: All Network Egress Is Unified

Ktor API calls, Coil fetchers, downloaders, JS sources, mirrors, and the actual request after a redirect must all pass through `NetworkGateway`.

- Coil retains the memory bitmap, decode, and request lifecycle. Disable or bypass Coil's disk cache.
- The downloader must not create a second host-cooldown ledger.
- `unmanaged` is a conservative fallback inside Gateway, not an egress path that bypasses Gateway.

### C13: Separate Buckets

```text
BrowsingText
BrowsingImage
BulkTransfer
```

Image prefetch must not consume the Core API reserve. BulkTransfer must not crowd out visible metadata. CDN and API traffic are separate accounts.

### C14: Missing WorkContext

| Build | Behavior |
|---|---|
| Debug | Fail immediately and report host, method, redacted URL, caller, missing fields, and the fix entry point |
| Release | Classify as `unmanaged`, use the lowest priority, do not consume visible or Core API reserves, record diagnostics, and do not crash |

Do not provide a type-level overload without context. CI must block new direct network entry points.

### C15: Redirects, Mirrors, and 429

- A redirect or mirror switch is a new network attempt: close the previous hop, release its concurrency permit, and re-admit against the actual target.
- Do not carry a permit or request-count eligibility from the old host to the new one.
- On 429, pause new requests for the actual quota group and recover in a controlled way only after cooldown. Local backoff must not shorten an upstream cooldown.

## 7. Downloads and Foreground Service

### C16: The Download Module Owns the Downloader, Notification, and FGS

```text
DownloadTasks
  exposes enqueue / cancel / state

DownloadExecutionHost
  internal owner in the download module
  owns the download queue, notification, foreground service, progress, and stop

DownloadForegroundService
  Android platform adapter
  calls startForeground() immediately
```

Do not return to a `notification-only guard` or a two-state structure where execution lives below and notification lives above.

### C17: FGS Is Best-Effort

- A user-initiated download does not pause when the app backgrounds.
- FGS start failure or timeout does not cancel the download and does not delete `.part`; the download enters `RunningBestEffort` or `Interrupted`.
- Process death enters `Interrupted`; recovery uses chunks, Range, ETag/Last-Modified, digest, and startup reconciliation.
- Only one effective start is allowed per session; timeout/failure must not cause three consecutive starts.
- If notification permission is denied, still attempt to start FGS and tell the user that notifications are hidden. Do not treat permission denial as download failure.
- Do not keep the process alive indefinitely, auto-revive after force-stop, or ignore `onTimeout`. Recover on the next launch.

### C18: Auto-Update and User Downloads

- `AutoUpdateWorker` keeps WorkManager foreground behavior. Do not rewrite its retry or recovery semantics.
- While a user download is active, new auto-update batches yield. An auto-update already in progress is not forcibly interrupted.
- Both share `BulkTransfer` capacity but do not share the custom FGS session.
- Fix AutoUpdate canonical keys and digest validation independently first. Only then integrate it with shared arbitration.

## 8. Browsing Cache Contract

### C19: BrowsingCache Owns the Disk

```text
BrowsingCache: encoded bytes, disk, capacity, retention, freshness metadata
Coil: memory bitmaps, target-size decode, EXIF/animation, request lifecycle
Coil disk cache: disabled or bypassed
```

Use one total capacity. Image, text, and metadata share one pool; the first version does not impose a hard category split. Clearing BrowsingCache must not touch APKs, `.part` files, or installation files.

### C20: Retention and Freshness Are Separate

```text
retention: how long the entry may remain
freshness: whether the content may still be trusted
eviction: which entry to delete when space is short
refresh: what the page asks to revalidate
```

- Update `lastAccessedAt` only on an actual cache hit that is read or on a successful write. Merely registering demand does not extend retention.
- `304` updates only `lastValidatedAt`; `200` updates the content and both timestamps.
- Page exit neither extends nor deletes the entry. Idle time and capacity eventually evict it.
- Capacity eviction is independent of retention. A recently accessed entry can still be evicted under capacity pressure.
- Page refresh does not clear the whole cache. Manual refresh affects only the relevant keys.

### C21: Cache Identity and Authorization Scope

`CacheKey` includes the canonical resource identity, representation variant, and schema version. It does not include sceneId, priority, or refresh count. When the account or authorization scope changes, entries from the old scope are not read. Only content that is verifiably public and representation-compatible may be reused across scopes.

## 9. Resource Catalog and Configuration

### C22: The JSON Catalog Is the Source of Truth

A resource declaration includes a stable id, template, `networkProfile`, `cacheProfile`, freshness, cancellation, demand, owner, executor, and storageClass. Kotlin constants and documentation are generated from it.

Naming rules:

```text
JSON uses lowerCamelCase
resource IDs are dot-separated lowerCamelCase
sections are plural
profile IDs are namespaced
American English, one term per concept
units use Ms / Bytes / Count
```

### C23: Configuration Supplies Caps and Initial Values Only

```text
builtin defaults
-> provider profile
-> source/user override
-> runtime adaptive target
```

- Ordinary defaults may be overridden. Hard limits may only tighten, and multiple limits on the same dimension all apply.
- If defaults conflict at the same layer, reject that configuration. Do not resolve conflicts by file order.
- Validate a candidate configuration as a whole and switch atomically. On failure, keep the previous valid configuration.
- Hot reload affects new admissions only and does not interrupt in-flight tasks. Do not admit more work into a bucket until its usage is below the new cap.
- Diagnostics show the configuration version, effective rule sources, cap, target, and the reason for any downgrade.

### C24: Resource Declarations Cannot Execute Arbitrary Code

A JS source may reference only host templates and profiles. It may not change traffic semantics, declare bulk work as browsing, read another source's credentials, or inject an arbitrary executor.

## 10. Diagnostics Contract

### C25: One Independent Logging Module; Features Only Report

```text
feature module -> report(typedEvent)
-> DiagnosticReporter
-> validation, redaction, bounded queue
-> single background writer appends rotating JSONL
-> user views or explicitly exports
```

The logging module owns filtering, redaction, buffering, recording, retention, querying, and export. Feature modules do not open files, send telemetry, or show UI from `report`. The logging module must work before Room, the scheduler, or the network is ready.

### C26: Four Severity Levels and a Default Threshold

```text
DEBUG: implementation detail for targeted investigation
INFO: normal lifecycle transitions
WARN: actionable anomaly or degraded behavior
ERROR: terminal failure or invariant violation
```

Release builds persist only `WARN` and `ERROR` by default. A user may temporarily enable `INFO` or `DEBUG`; capture expires and returns to the default. Filtering cannot recover events discarded earlier. Exports include the capture level and time range so "below threshold" is not mistaken for "did not happen".

### C27: Correlated and Reconstructable Events

Every event carries `schemaVersion`, `event`, `severity`, `component`, `outcome`, `reasonCode`, `operationId`, when needed `parentOperationId` / `attemptId`, `processSessionId`, timestamps/durations, and typed `data`. Logs must answer:

```text
who initiated the work
which stage it is stuck in
why it did not continue
when the permit was released
what the final outcome was
```

Do not record accounts, tokens, cookies, full URLs, request or response bodies, SQL or bind values, local paths, or unsanitized exception text. Logging must not block the UI or downloads, extend a transaction, or change a business outcome. When records are lost, persist loss counts and the evidence boundary.

## 11. Acceptance and Completion Criteria

### C28: Hard Invariants

```text
no unbounded queues and no ownerless background work
zero executions for work cancelled while queued
no permit release before cancellation is confirmed stopped
runtime target never exceeds effective cap
every network egress has WorkContext or is explicitly unmanaged
page exit does not delete loaded cache entries
incomplete content is never written as a partial cache entry
completed content is not discarded because the page left
FGS failure does not mark a download Failed
the same FGS session is not started twice
```

### C29: Adversarial Scenarios That Must Be Covered

1. Two visible scenes fast-scroll while a download continues.
2. Cold start while the DB is not ready; independent visible requests still run.
3. A 429 followed by a mirror switch and re-admission.
4. Lowering a configuration cap while tasks are running.
5. Page close before completion and completion before page close.
6. Cancellation succeeds but the executor does not confirm stop for a long time.
7. Two pages Join the same key, and the promoted page leaves first.
8. A late `304` / `200` / failure from an old generation.
9. FGS start timeout, notification permission denied, and process death.
10. Log queue saturation, rotation, write failure, and restart.

### C30: Performance Acceptance

Compare fixed and adaptive policies with the same load, device, and build. Report:

```text
visible-task queue wait p95
first frame, missed-frame ratio, longest frame
invalid requests and duplicate bytes
429 count
user-download throughput
```

Timed-out or cancelled visible requests are counted separately. Do not remove them from the sample to shorten p95. Higher throughput with worse visible waits is not an overall improvement.

## 12. Migration Order and Ownership

| ID | Scope | Depends on | Notes |
|---|---|---|---|
| `SCHED-D` | Documentation index and child-spec split | This draft approved | Main document becomes an index only |
| `SCHED-G` | NetworkGateway multi-bucket admission, cooldown, config, diagnostics | None | Validate with the first real network call |
| `SCHED-K` | Scheduler kernel plus UpdateTasks as the first named operation | G (may ship together) | Join, cancellation, gating, bounded batches |
| `SCHED-M` | Home/Search/Starred metadata entry points | G | Do not reimplement UpdateTasks |
| `SCHED-SCENE` | Multi-scene demand, rotation, viewport promotion/demotion, page exit | K | Takes over page-local gates |
| `SCHED-R` | Resource catalog validation, generated constants, docs | None | Freeze schema before values |
| `SCHED-S` | Startup/DB non-blocking init and short transactions | None | Real dependencies, no global phase barrier |
| `SCHED-B0` | DownloadExecutionHost, FGS/notification consolidation | None | Independent correctness PR |
| `SCHED-B` | User downloads through Gateway, stages, resume | B0, G | Do not rewrite AutoUpdate |
| `SCHED-AU` | Fix AutoUpdate canonical key/digest, then shared arbitration | Reuse fix may ship alone | Keep WorkManager |
| `SCHED-C` | BrowsingCache disk ownership, capacity, refresh/eviction | Network integration depends on G | Coil keeps memory/decode only |
| `SCHED-OBS` | Independent logging module, viewer/export, legacy migration | None | Ship with behavior-changing PRs |
| `SCHED-SETTINGS` | Settings child-page navigation and the "Settings" rename | Inventory current options | "My" page unchanged |
| `SCHED-DETAILS-PRE` | Details first-screen UX patch #1308 | Independent | Non-blocking; migrate into SCENE after merge |

`SCHED-DETAILS-PRE` is a page-local precursor, not a second scheduler. If it merges first, `SCHED-SCENE` must take over its gate, token, and generation behavior. Do not layer a new gate on top.

## 13. Open Review Questions

Answer or annotate by number. These confirm wording and migration boundaries; they do not reopen agreed goals.

**R1. SceneSession API shape**  
Is it acceptable for a page to own a session and for `close()` to withdraw demand without waiting for the underlying execution to stop? Do we need an explicit `visitId` to test stale results?

**R2. Cancellation timeout**  
Is it enough for `StopTimedOut` to retain the permit and key and forbid another same-key execution? After timeout, may the user press cancel again, or only inspect diagnostics?

**R3. Scene fairness**  
Is charging one share per successful admission acceptable for the first version? Do we need weighting by queue length or wait time? This draft does not recommend weighting initially.

**R4. Cache renewal**  
Is it correct to slide retention only on an actual read or write, and not on demand registration? Do we need an absolute "keep at least this long" deadline?

**R5. Completion/leave race**  
Is the linearization clear: commit on completion, detach on leave, cancel incomplete work without partial cache? Is there a third "just finished" outcome to handle?

**R6. AutoUpdate yielding**  
Is it enough to block new auto-update batches while a user download is active and let an in-progress auto-update finish its current work? Or should the next auto-update asset pause when the user download starts?

**R7. Missing WorkContext**  
Is the split between debug failure and release conservative `unmanaged` acceptable? Do we need an explicit developer switch to simulate release behavior?

**R8. Documentation split**  
Do you accept an index-only main document with separate `kernel`, `scene-demand`, `network-gateway`, `download-foreground`, and `cache-freshness` specifications? After approval, split the documents while keeping the `C` / `R` numbering aligned with this English translation.

## 14. Explicitly Out of Scope

```text
no generic suspend-lambda submitter
no global FIFO or global semaphore
no single state machine for network, downloads, and cache
no page-level gate treated as the scheduler
no infinite keepalive fighting Android
no promise that all parameters are frozen at the document stage
no mixing design docs, implementation, and old PRs in one commit
```

## 15. Next Steps After Review

1. Resolve every `C` annotation and `R` answer.
2. Write confirmed changes back to the decision record and freeze this as the index version.
3. Split child specifications while keeping this document as the architecture overview.
4. Maintain the English translation with identical `C` / `R` numbering for side-by-side review.
