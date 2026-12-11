# Shared handoff contract: JS scripts and the Kotlin host

Status: confirmed behavioral contract. Type names and sketches describe the handoff; they are not a shipped API or a frozen serialization schema.

## 1. Versioned data and ownership

Keep the wire schema, version and cross-side fixtures in the neutral `js/contract` implementation location. It is a data contract, not a third runtime module. Both implementations consume the same definition; do not maintain competing lists of wire fields or enum values.

The bridge carries bounded UTF-8 JSON. Use lowerCamelCase property names and wire enum values, and dotted resource IDs where applicable. Preserve separate DB naming rules; numeric host instants use `…At` and declare epoch milliseconds, while durations name their units, such as `durationMs`.

| Boundary data | Semantics |
|---|---|
| `ParseInput` | Host supplies the source/target context, a bounded response if present, and any scoped installed-state view. No raw credentials, host objects or file handles. |
| `ParseOutput` | Exactly one of observation, request plan, verification outcome, or typed error. An observation can carry release/asset evidence or a selection and can include presentation. Reject mixed shapes. |
| `RequestPlan` / `ResolveStep` | Data for a planned request or bounded host-executed resolution. A step asks to continue with a request, completes with a usable asset or artifact plan, or fails. No callbacks or executable strings. |
| `ObservedRelease` / `ObservedAsset` / `AppPresentation` | Source observations, not judgments. UI data cannot override package identity, trust, or update availability. |
| Host read/action surface | Scoped installed state and persisted update-result reads (bounded pages where applicable). Explicit action requests are not permission to write tables. The host checks scope and staleness and owns verdicts and commits. |
| `VerificationOutcome` | Source/platform verification or a human challenge, distinct from artifact verification and installation. Only host-scoped references, not raw tokens, cross the bridge. |

Check the contract version before running a script. Validate output shape, limits, supported capabilities and semantics before using it. The schema and shared samples must evolve together; do not describe support until real container ingestion has been tested.

### API and symbol naming

Follow fork [source naming](../worktrees/komi-main-pr/NAMING.md) for Kotlin and use the same domain terms in JS. [DB naming](../worktrees/komi-main-pr/DB-NAMING.md) owns persisted names and values; the [diagnostic contract](../worktrees/komi-main-pr/DIAGNOSTICS.md) owns diagnostic identifiers and payload evolution. A Kotlin source rename does not authorize a wire, diagnostic, or DB rename.

| Surface | Rule |
|---|---|
| Kotlin | Types use `UpperCamelCase`, functions and properties `lowerCamelCase`, `const val` uses `UPPER_SNAKE_CASE`; test names use `snake_case` sentences. Preserve required overrides and external identifiers. |
| JS and wire | Entry points, host methods, parameters, JSON keys, and wire enum values use `lowerCamelCase`. Resource and profile IDs use `section.resourceName`; do not append an instance value to an identifier to manufacture a new kind of resource. Opaque business IDs are data, not resource names. |
| Across layers | Use American English and one term per concept. Use nouns for types/values and verbs for behavior; omit the receiver's context rather than repeating it. Use positive predicates (`isAvailable`, `hasPendingInstall`, `canRetry`) and `on…` for callbacks. Keep `Id`, `Key`, `Ref`, `Version` and `VersionCode` distinct. |
| Units | Put units on untyped durations and sizes (`timeoutMs`, `sizeBytes`) and name counts as counts (`inputCount`, `maxInputCount`). Use typed durations on Kotlin-only boundaries where possible. A numeric instant is `…At` with its epoch-millisecond encoding documented. |

Function names must communicate lifetime, absence, and side effects. The examples below are for review, not frozen API names or overloads.

| Intent | Example and guarantee |
|---|---|
| Translate source data / resolve one step | `parse` and `resolve` name script entry points. `resolve` returns the next step or final result; it does not perform network I/O. Use `to…` for an I/O-free representation conversion. |
| Read / subscribe / access network | `findInstalledApp` allows absence without creating a record; `observeInstalledApps` describes an ongoing stream; `fetchReleaseMetadata` means external I/O; `refreshReleaseMetadata` means revalidation. Keep any existing wire keys such as `getInstalledApp` or `subscribeInstalledApps` until a reviewed wire change. `OrNull` distinguishes a nullable variant, not arbitrary failure. |
| Ask for work vs run it | `enqueueDownload` accepts work; `awaitDownloadResult` waits. A script's `processingRequest` declares intent; `invokeProcessor` is host execution and returns a candidate or typed outcome, not an installed artifact. |
| Check vs publish | `verifyArtifact` checks a candidate; `publishVerifiedArtifact` effects the handoff; `onInstallOutcome` is a callback, not proof of persistence. `check…`, `apply…` and `record…` are not interchangeable. |
| Diagnose vs test | `reportDiagnostic` submits a report for shared policy; it does not promise recording. `emitProbe` submits a test-only observation; it cannot record user diagnostics. |

Use `processor` for the file-processing role in this handoff. If an existing API or package descriptor uses `handler`, map that term explicitly instead of introducing a second role. At PR review, check the name at its call site and update affected callers, docs, schemas and fixtures when their surface changes. Do not rename unrelated symbols or silently change existing keys, event names, or persisted enum values.

## 1.1 Scheduling declarations and host limits

The scheduling interface accepts source routes and preferences, not a second scheduler. The Kotlin scheduling module owns validation, quota accounting, admission, route health and execution. Its implementation may change without requiring source-specific branches.

A source package can add or revise mirror declarations through its normal validated update path without an app release. A new executor, credential scope or host capability still requires host support.

### Ownership

| Decision | Owner and rule |
|---|---|
| Credentials and account ownership | Host. A source references a scoped capability; it cannot assert account identity or receive raw credentials. |
| Quota membership | Host. It assigns mirrors to quota groups from validated upstream/account facts. A source cannot create an independent group or separate two mirrors that share an upstream limit. Host-established independent upstreams may have independent groups. |
| Hard limits and fairness | Host. Global, quota-group, host, source and operation ceilings still apply when source preferences sum to a larger value. One source cannot monopolize the app. |
| Executor, persistence and background execution | Host. A source may describe desired behavior, but cannot inject an executor, force persistent downloads or bypass OS/background policy. |
| Traffic semantics | Host owns traffic classes and their meaning. A source may choose a supported demand/prefetch preference for its own work; it cannot invent a class or reprioritize other sources. |
| Integrity and commits | Host owns digest/signature checks, cache commits, artifact verification and installation. |
| Cancellation and accounting | Host owns stop propagation, write cutoff and exactly-once local resource accounting. |
| Route health and retry enforcement | Host owns observed attempt outcomes, shared 429 cooldowns and final retry budgets. A same-group mirror switch cannot escape group cooldown. |

Within that envelope, a source may choose mirror order/preference, per-mirror concurrency and request spacing, connection/first-byte/total timeouts, measurement cadence, prefetch/default demand and data-use versus speed preferences. These are real choices, not only permission to become more conservative.

Declarations have three strengths: hard invariants that cannot be overridden, scheduling guarantees that apply only when their stated preconditions hold, and default preferences that can be adjusted by later user intent or measured runtime facts with diagnostics. A guarantee is not an unconditional promise of immediate admission, fixed latency or upstream capacity. A valid preference can still be queued or throttled without being rewritten.

Explicit user intent outranks source defaults for that user's work. A user-initiated refresh cannot be downgraded to background prefetch, and an accepted download cannot be canceled by a source preference. User intent still cannot bypass hard limits, credentials, consent or shared quota.

### Defaults, valid choices and invalid declarations

Omitted fields use conservative host defaults with headroom. Defaults are recommendations, not hard minima or maxima. Explicit values may be above or below the default inside the host's inclusive safe range.

```text
Illustrative only: host range 1..4, default 2
omitted -> 2; source 1 -> 1; source 3 -> 3; source 100 -> validation error
```

An explicit out-of-range value, malformed number/unit, unknown scheduling field or forbidden ownership field is rejected. Never clamp `100` to `4`, substitute a default, or ignore a high-risk field while pretending the declaration was accepted.

Validate a declaration before activation. An invalid update keeps the last valid configuration; an invalid first configuration does not activate that source's scheduling. The failure is isolated to the offending source and returns a typed field/reason diagnostic. Other sources and the app remain usable.

A valid preference can still be queued or temporarily throttled by current quota, upstream response, OS state or app-wide fairness. This is an admission outcome, not a silent configuration rewrite. Expose requested/effective state where applicable and report the reason without changing the stored declaration.

### Mirror measurement and route choice

Respect the source's route preference while candidates remain eligible. The host does not silently replace it with a host-favorite route. Departure requires host-observed evidence such as a failed attempt, applicable cooldown, valid measurement on the current network path, or a network change.

Route selection is explicit: `single` uses only the user-selected mirror and never silently falls back to another; `smart` selects only within the user- and host-allowed candidate set by valid quota, cooldown and health measurements. Source preferences provide the default, but cannot turn another mirror into the default channel without that mode being allowed.

Source-supplied latency is a hint only. Validate its schema and freshness, then measure through the actual host network path and incorporate real attempt outcomes. Never grant priority solely because a source reports low latency. Measurements carry a validity period and a privacy-safe `networkGeneration`; expiry requires remeasurement, and a VPN, proxy or route change increments the generation and invalidates prior measurements immediately. Re-evaluation applies to new admissions, not healthy in-flight work.

Every mirror is measured and declared independently, including its quota group and shared relationships. A same-group mirror switch cannot escape group cooldown. New attempts use the updated route and configuration; existing attempts retain their old accounting until they finish. Lowered concurrency drains naturally, while increased concurrency admits only otherwise-eligible candidates.

### Source-author documentation

Version scheduling documentation with the shared schema. For every field, state its unit, omitted default, host-enforced range, conservative starting recommendation, and the tradeoff of both higher and lower values. Distinguish recommendation from validation limit.

Document concrete consequences: excessive concurrency can starve the foreground and trigger shared 429 cooldown; very low concurrency can leave capacity unused. Short timeouts can cause weak-network route churn; long timeouts can stall work. Aggressive prefetch can waste data and quota; passive prefetch can delay desired content. State whether each failure rejects the declaration, queues work, or degrades a route.

## 2. Local processing request and result

A download description either yields a usable asset directly or explicitly requests processing. The processing request identifies one processor, its required execution form, its input references, and bounded JSON parameters. References resolve to declared download items, not local paths. For externally supplied forms, pin the installed processor identity/version or digest in the contract before enabling them; the loader ABI and exact wire literals are deferred.

The host validates that the processor and requested form are available and declared. It maps references to host-owned downloaded inputs and controls where candidate output is staged. A processor may return a candidate, a typed failure, or cancellation; only the host can publish a verified artifact. Multiple inputs belong to one invocation and one publication decision.

| Situation | Required result |
|---|---|
| No processing requested | Use the ordinary download/verification path. |
| Processor or execution form unavailable or undeclared | Return a typed reason; preserve trusted UI data where still valid. No silent substitution, implicit loading or handoff of the unprocessed input. |
| Processing failed or was canceled | No handoff for that attempt; discard its staged outputs. Normal cancellation is not a terminal error event. |
| Processor returned success, candidate invalid | Reject at host verification; no handoff. |
| Verified candidate | Hand it to the normal Komi flow, not to a second installer. This does not assert installation completed. |
| Script explicitly declares an alternate | Consider it only if independently executable and valid under the same capability, validation and retry rules. |

Download parts, transport range chunks, and archive volumes are different concepts. A multi-input fixture proves the handoff can carry a set of files; it does not certify a particular format or authorize concatenating those files.

## 3. Installation outcomes and persistence

For the same confirmed install result and equivalent initial state, the ordinary path and the JS/KT path use the same result callbacks and write the same range of existing business entries. Delegation to the system remains distinct from observed completion. No extension directly writes Room, and a processing rejection cannot create an installed record.

A callback can produce a business outcome and a diagnostic event. Persistence follows the business outcome; diagnostics are observational and never drive persistence. Do not create a verification history table for this flow. Source verification secrets remain under existing host credential policy.

## 4. Diagnostics at the boundary

Use the current local [diagnostic contract](contracts/DIAGNOSTICS.md). The target-branch copy must be synchronized separately when these design documents are uploaded; do not assume the old worktree contract already contains these revisions. The app supplies one `DiagnosticReporter`; the two review areas supply producers, not storage, thresholds, retention, exports or a second log history.

| Boundary | Reporter | Facts it may confirm |
|---|---|---|
| Script self-report | Script via host bridge | Developer-selected diagnostic code, severity and bounded structured context. Mark distinctly as script-reported. |
| Parse acceptance or rejection | Kotlin JS bridge | Host validated or rejected the output. Acceptance says nothing about download or handler availability. |
| Processing dispatch | Kotlin processing boundary | Selected declared form is callable, or request was refused with a stable reason. |
| Processing execution | Kotlin processing boundary | Candidate returned, execution failed, or canceled. A candidate is not a verified artifact. |
| Artifact verification and publication | Host verifier / handoff owner | Candidate rejected or verified and handed back. No assertion about installation. |
| Download, install and DB | Existing observers | Own transport result, install outcome or transaction result. Do not repeat the original failure at each layer. |

### PR event catalog and recording path

Use the following proposed event entries for the new producer boundaries. Confirm names and call sites against the target branch before implementation; reuse any existing equivalent event rather than adding a second one. These are diagnostic envelope event names, not JS business wire fields.

| Proposed event | Emit after | Outcome and allowlisted context |
|---|---|---|
| `source.scriptReport` | The bridge validates the script report and binds it to the active invocation | Script-selected severity and bounded code/context, with a host-derived source label; not a host outcome |
| `source.parseOutcome` | The bridge accepts output or stops on compatibility, runtime, output validation, or cancellation | Accepted, rejected, failed, or canceled; stable reason and bounded output category when known |
| `source.schedulingConfigOutcome` | The host accepts or rejects a source scheduling declaration before activation | Accepted or rejected; offending allowlisted field key, stable reason, and bounded numeric limit/value where safe. No full route URL or credential identity |
| `source.admissionOutcome` | The scheduler makes a meaningful admission, throttle or cooldown decision | Admitted, queued, throttled, or refused; stable reason and requested/effective count where applicable. Aggregate routine queue events |
| `source.routeOutcome` | The host selects a route or departs from the declared preference | Host-issued opaque route ID, selection/override reason, and attempt ID when applicable; never the full URL |
| `artifact.dispatchOutcome` | The processing entry point resolves or refuses the requested processor/form | Callable or refused; stable reason and execution form when known. No execution event for a dispatch refusal |
| `artifact.processingOutcome` | One actual processing attempt returns, fails, times out, or is canceled | Candidate returned, failed, or canceled; stable reason, input count and elapsed time where available |
| `artifact.handoffOutcome` | The host rejects the candidate at verification or actually publishes it | Verified and handed back, rejected, or publication failed; typed verification category/reason, never local paths or installation status |

For host outcomes, expected transitions, normal retry and cancellation are `INFO`; actionable degradation where the workflow can continue is `WARN`; terminal failure or invariant violation is `ERROR`. A terminal refusal must stand alone with operation ID, stage, stable reason and bounded redacted context. Record a fact once per applicable attempt; a later layer may report a genuinely different fact, not a copy of the same error.

```text
Script report -> host attribution and payload validation ──┐
Host boundary -> typed outcome with host operation context ├─> app DiagnosticReporter
Existing install/DB/UI owner -> existing typed event ───────┘
  -> shared filtering/redaction before buffering -> bounded nonblocking queue
  -> one asynchronous line-oriented structured history -> shared decoder for viewer or explicit redacted export
```

The composition root injects the reporter. Neither PR adds a writer or depends on writer, Room, network or scheduler readiness. For behavior migrated from a legacy persistent producer, retire that producer's old persistent path at the switch and check at-most-once recording. Preserve existing DB/Main/UI ownership: transaction result after return, decision distinct from apply result, and UI publication distinct from rendering.

Each PR includes the instrumentation and tests for the behavior it introduces. Verify standalone script emission in the JS PR, and capture typed events with an in-memory reporter in the Kotlin PR. Verify release threshold, redaction, shared export and absence of duplicate legacy records in the combined gate where applicable; a producer unit test alone is not evidence of actual recording.

The script chooses when to report, its diagnostic code, context and severity. The host validates the severity and uses it for the shared recording threshold. A script's `ERROR` does not upgrade or determine any host outcome.

The reporter uses a stable app-owned event type for script reports; the developer's code is a bounded payload field, not a new host event name. Developers may define their own codes without adding each one to the host event catalog.

Accept only the bounded typed fields allowed for that event. Reject content that cannot be safely validated or redacted; do not assume arbitrary text can be made safe. Dropping an invalid report does not fail the business call. Raw output streams are not the reporting API.

The host derives source identity from the active invocation and creates/propagates `operationId` in host context. Add `stage` and attempt/parent IDs when applicable; joined work references the shared execution. Do not trust IDs supplied by script, correlate by timestamps, or add DB columns for diagnostic correlation.

Apply the same privacy boundary to script and host reports: no raw tokens, cookies, credentials, account identifiers, complete URLs or paths, raw bodies or unsanitized exceptions. The shared recorder validates/redacts before buffering and writes asynchronously. Viewer and explicit export use the same redacted history; no automatic upload.

## 5. Test-only probes

Provide a separate test sink usable by standalone JS tests and real-container integration tests. Developers choose probe identifiers, bounded observations, and assertions. Without a test-configured sink it is inactive. It grants no extra host capabilities and is not routed into user logs or exports.

## 6. Combined acceptance before exposure

Keep the following cases in the shared fixture corpus. These are fixture requirements, not claims that fixtures or implementation exist today.

| Fixture | Expected across the boundary |
|---|---|
| Direct asset; no processor requested | Normal download and verification, with no processing call |
| Multiple declared inputs; built-in reference processor | One invocation; verified candidate published once |
| Processor unavailable; no alternate | Typed refusal; valid presentation remains usable; no unprocessed handoff |
| Explicit valid alternate | Host validates it independently before executing it; no implicit substitution |
| Failed, canceled or invalid candidate | No publication or synthetic install completion |
| Equivalent normal and processed install outcomes | Same callbacks and business write scope; delegation remains distinct from completion |
| Script diagnostic and test probe | Source label comes from the host; script event is not a host result; probe is not exported |
| Omitted, lower/in-range and higher/in-range scheduling values | Conservative default for omission; explicit valid choices preserved in either direction |
| Out-of-range or forbidden scheduling field | Typed rejection without clamp/default substitution; prior valid update remains active; other sources unaffected |
| Shared-quota mirrors and user-initiated work | Group limits/cooldown cannot be bypassed; user demand outranks source defaults inside the hard envelope |
| Source latency hint and route override | Hint alone grants no priority; host path measurement/attempt evidence governs and route override records its reason |
| Single versus smart route mode | Single never silently changes the user-selected mirror; smart stays inside the allowed candidate set |
| Measurement expiry and networkGeneration | Expired or previous-generation measurements are not used for new admission; healthy in-flight work is not forcibly stopped |
| Line-oriented diagnostics and shared decoding | Each event/queue entry/snapshot header/footer is one line; counts, truncation and unknown versions are explicit; legacy and compact records share query/export decoding |

1. Run the same cross-side fixture corpus in standalone JS tests and the Kotlin harness. Exercise real JS output in the real container; handwritten host inputs are useful for unit tests but do not satisfy this gate.
2. With controlled inputs, prove that JS can request the built-in reference processor, Komi can run it and accept a qualified candidate. Prove unavailable, failed, canceled and invalid-output cases cannot publish an artifact. Do not infer third-party execution or format support from this reference run.
3. For the install/DB comparison, drive equivalent ordinary and processed flows with the same host-confirmed outcomes and assert identical callback/persistence scope. A test of the reference handoff need not complete an OS install. If installation is exercised, distinguish delegation and completion.
4. At temporary `INFO` capture, correlate acceptance, dispatch, execution and handoff. At the default `WARN` release threshold, show that refusal contains its own context and reason. Test that script self-reports are attributed, secrets are not recorded, and host failures are not duplicated.
5. Exercise the same test-probe seam standalone and with the real runtime. Verify it is inactive in normal runs and absent from the diagnostic export.
6. Validate scheduling at the declaration seam and execution at the host seam. Prove that an in-range preference above the default is accepted, an out-of-range value is rejected rather than clamped, shared quota survives mirror switching, and an invalid source cannot affect another source. Prove that a host-observed route override carries its reason and a self-reported latency hint alone changes no admission decision.

Use the fork's shared diagnostic infrastructure and test its integration in the same change as each behavior. Platform support is limited to the evidence gathered for that platform.