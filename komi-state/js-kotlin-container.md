# Kotlin container and local file processing

Review scope: Kotlin-side execution and integration. The [shared handoff](js-handoff-contract.md) owns the cross-side data model and outcomes. The current local [diagnostic contract](contracts/DIAGNOSTICS.md) owns recording and export; the target-branch copy must be synchronized separately before claiming equivalence.

## 1. Responsibility boundaries

| Component | Owns | Does not own |
|---|---|---|
| Kotlin JS container | Script lifecycle, version check, bounded JSON bridge, output validation, time and memory budgets, cancellation, capability access | Source-specific parsing or platform installation |
| Kotlin file processing | Resolving an allowed processor, executing it with the declared inputs, staging its candidate output, handing it back or failing | Source interpretation, downloading, DB writes or installation |
| Existing Komi services | Fetch and download, artifact verification, normal install callbacks and persistence, UI, settings, credentials and diagnostics | Extension-specific algorithms |

The two Kotlin responsibilities can be reviewed together without prescribing Gradle module names. Processing is a host capability, not a dependency on JS; a non-JS caller can use the same file handoff. A ready-to-use file skips processing, not verification.

## 2. Run scripts without handing over host control

Komi supplies bounded input and executes the vetted script. Treat returned data as untrusted; check version, shape, limits, source scope, and allowed capabilities before use. Requests and multi-hop resolution are host-executed, with host-managed credentials, redirects, rate limits and retry budgets.

The bridge carries data only. A source cannot supply a command, executable string, Kotlin object, DAO, raw credential or file handle. Repository trust, scheduling, presentation rendering, source verification UI and DB binding remain in their existing host layers, behind ports where needed.

### Scheduling implementation

The Kotlin scheduling module consumes one versioned declaration and keeps quota assignment, admission, route measurement and execution behind its interface. It must accept valid source preferences on either side of the conservative default, reject invalid explicit values without clamping, and isolate rejection to the offending source.

Preserve source route preference unless host-observed eligibility or measurement justifies a change. `single` uses only the user-selected mirror; `smart` selects only inside the user- and host-allowed set. Treat script measurements as hints, measure the real network path, and apply shared quota/cooldown across all routes assigned to the same group. Measurements expire, and a VPN, proxy or route change increments a privacy-safe `networkGeneration` and invalidates them for new admission without forcibly stopping healthy in-flight work. Explicit user demand can outrank source defaults but never the hard envelope.

At runtime, distinguish requested preference from effective admission. Report throttling, cooldown and route changes with their actual reasons; do not rewrite the declaration or emit a config rejection for a valid queued request. Configuration changes apply only to new attempts: lower concurrency drains naturally, increased concurrency admits only eligible candidates, and route or quota ownership changes never rewrite an active attempt's accounting.

## 3. Call a processor and publish a candidate

1. Resolve the processor reference and declared execution form against installed capabilities and current platform policy. Reject unsupported requests with a typed reason. Never arrange a new installation inside the download operation.
2. Komi downloads the declared inputs and checks them against the applicable download policy. Supply only the declared input set to the processor. Give the processor an invocation-local staging output; never hand over the final install location.
3. The processor returns a candidate descriptor, a typed failure, or cancellation. A successful return is not proof of a qualified artifact. Komi independently checks the candidate against the normal install-path requirements, including applicable identity, digest and signature checks.
4. Publish only a complete verified candidate to Komi's normal downstream flow. Failures and cancellation leave no staged file eligible for install. Clean up invocation-owned temporary outputs without touching previous valid artifacts.

Atomicity is about publishing a verified result, not rolling back arbitrary processor side effects. Komi defines the input/output boundary and refuses unauthorized capabilities; the developer defines the processing algorithm. Multiple input files are valid without implying support for any specific archive volume format.

For built-in archive processing, use private staging and bounded sizes, entry counts, time and nesting. Reject entry traversal, absolute paths, links and special files; never execute an extracted file. Transport splitting and byte-range resume belong to the downloader, not to the archive reader.

## 4. Reuse normal install callbacks and DB behavior

Both ordinary downloads and processed candidates enter the same normal install path. That path alone writes the business state associated with the host-confirmed install result. For the same outcome and equivalent initial state, the same entries and fields may change; processing does not create additional permissions or a separate table.

Keep candidate publication, install delegation, observed completion, and DB write result distinct. Delegation uses the ordinary rules and is not proof of completion. If processing or verification fails before install, do not synthesize an install result. Source verification credentials stay in the host secret scope, not in a new verification history table.

## 5. Diagnostic handoff

Kotlin calls the app-supplied `DiagnosticReporter`; it does not own a writer or viewer. Use [the shared event ownership table](js-handoff-contract.md#4-diagnostics-at-the-boundary) with the host operation context. Report validated parse output, dispatch decisions, handler results and candidate verification only at the boundaries that can observe them.

The bridge accepts structured script reports and binds them to the actual source identity and operation. Preserve a clear distinction between script self-report and host-confirmed facts. The app applies the common redaction, volume and threshold rules. A rejected or dropped diagnostic must not change the business result.

Test runs can inject a probe receiver separate from the reporter. Probe observations do not become production records, exported events or capabilities. The container never accepts script-supplied log identity or host outcome.

### Where the Kotlin PR instruments the flow

- At the host entry point, receive or create the operation context before calling the bridge. Bind script reports to the actual invocation, then forward the typed event through the injected reporter. Pure decisions and the reference processor return results; they do not also report the host's outcome.
- At bridge completion, report after version, execution and output validation have resolved. At dispatch, report once the installed capability and execution form are known. If dispatch refuses, do not emit a processing result for work that never ran.
- At scheduling validation, report acceptance/rejection with the offending allowlisted field and stable reason. At admission, report meaningful throttle/cooldown decisions rather than every queue poll. At route selection, report a host-observed preference override with its opaque route ID and reason. Config rejection, runtime throttling and route health are different facts.
- At processing completion, report when the invocation returns, times out or is canceled. At verification and publication, report the verifier's rejection or the handoff owner's actual publication, not the processor's exit status. Retried attempts keep the operation ID and get distinct attempt IDs.
- Pass the operation context into the ordinary download and install callbacks. Reuse existing diagnostic producers: Main reports its decision/application, DB reports after the transaction returns, and UI reports observable publication. Do not add JS-path copies of those events. If a downstream producer is missing, identify its owning PR and verify the combined gate before exposure.

In this PR, wire the producer and its event assertions alongside each behavior. Use an in-memory reporter for attribution, ordering and deduplication; exercise default-threshold refusal and ensure rejection or dropping of a diagnostic does not alter the workflow. No persistent writer, export path or diagnostic database belongs in this PR.

## 6. First review gate

Apply the [shared API naming rules](js-handoff-contract.md#api-and-symbol-naming) to new host interfaces and Kotlin call sites. In review, distinguish dispatch, execution, verification, publication and install callbacks by name; no function should imply that a candidate has already been installed or written to the DB.

- Run a built-in reference processor on controlled local inputs and prove that a valid candidate reaches the normal handoff.
- Exercise multiple inputs, unavailable processor, cancellation, processor failure, and a processor that returns success with an invalid candidate. Assert no handoff on the negative cases.
- Compare normal and processed install settlement under equivalent starting conditions and the same host-confirmed outcomes. Cover completion and delegation separately; diagnostic capture must not affect the writes.
- Use an in-memory reporter to assert owner, reason, severity, correlation and event order. Keep Android and Desktop claims tied to exercised environments.

## 7. Deferred: externally supplied processors

Libraries and independently runnable programs are intended extension forms, not first-delivery support. Platform loaders, packaging, isolation and enablement conditions require their own review. A child process alone is not a security boundary; do not enable a third-party form without evidence that its required boundaries hold.

Disclose runnable code and execution forms at extension installation, and disclose new execution capabilities when installing updates. Calls use the installed declarations without prompting again. Missing or undeclared execution forms fail closed. The extension warning does not replace normal app-install confirmation.
