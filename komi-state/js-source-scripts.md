# Pure JS source scripts

Review scope: source-specific data translation and developer testability. The [shared handoff](js-handoff-contract.md) defines the common schema and how Komi consumes script output; the [Kotlin review document](js-kotlin-container.md) explains how the host executes it.

## 1. Translate source data for Komi

The script turns source responses into structured release and asset observations, UI presentation data, and download descriptions. Compare the input and output in sample-based reviews. Source-specific conventions belong here, not in Kotlin runtime branches.

| A script may provide | Komi decides or executes |
|---|---|
| Release, asset and signer/package observations | Validate evidence, calculate update verdicts, enforce package identity and signatures |
| Display name, summary, icon reference and declarative settings | Render app UI and preserve user settings and override precedence |
| Download items and bounded requests for more source data | Perform I/O, apply credential and request policy, and schedule retries |
| An explicit file-processing request and any independently executable alternate | Resolve allowed processors, control their invocation, verify the output and handle installation |
| A source verification outcome or human challenge | Manage secrets and render permitted challenge UI |

A source can use scoped read models for installed state and persisted update results. It does not read tables or write rows. Submitting observations is not a commit; Komi validates them and owns any write. Processed installs use the same result flow as ordinary installs.

## 2. Declare rather than execute

A script can return a one-shot request plan or a step in a bounded resolution flow. If it needs another response, it returns data describing the request and parse target. It cannot fetch, carry callbacks across the bridge, execute page code, or send commands to the host.

When a download needs processing, declare the processor identity, required execution form, input references, and bounded parameters. The references identify declared download items, not local paths. For example, select three related input files and request one processing operation over all three. Do not assume that those files can be concatenated or that the requested processor is installed.

A direct usable file needs no processing request. A processing request the host cannot execute is not equivalent to a direct file. An alternate must describe an independently usable route and is subject to the same rules. The first delivery does not require a third-party loader or a particular format.

## 2.1 Scheduling preferences

A source declares routes and scheduling preferences; it does not implement a scheduler. Use the [shared scheduling contract](js-handoff-contract.md#11-scheduling-declarations-and-host-limits) for ownership, validation and runtime behavior.

The source may choose a more aggressive or more conservative policy than the default inside the host range. Omitted fields receive conservative defaults. An explicit invalid value is an error, not a request for clamping. Source tests must cover omitted, lower/in-range, higher/in-range and out-of-range values.

Source documentation must explain defaults, units, safe ranges, recommended headroom and tradeoffs, including the consequences of excessive concurrency, long/short timeouts and aggressive/passive prefetch. Mirror latency supplied by a script is only a hint; it cannot manufacture priority or independent quota. It must also distinguish `single` from `smart`: single-channel use never silently switches mirrors, while smart selection remains inside the allowed set and re-evaluates expired measurements or a changed `networkGeneration`. A script does not implement a scheduler, a second cooldown owner or a fallback route of its own.

A source can state default demand for source-initiated work. It cannot downgrade an explicit user refresh/download, alter another source, choose an executor, or claim a quota group, credential scope or traffic-class meaning.

## 3. Developer diagnostics

Script developers choose what to report, when to report it, and its severity. Reporting is optional and not restricted to a fixed list of script diagnostic codes. Use the bounded structured interface in the [shared handoff](js-handoff-contract.md#4-diagnostics-at-the-boundary) instead of treating arbitrary console output as a recorded event.

Do not put credentials, full URLs, file paths, raw response content or unfiltered exceptions into a report. Komi derives the source label and operation ID and applies capture rules. A script report is attributed to the script; it cannot assert a Komi download, DB, or install outcome.

### Where the pure JS PR instruments the flow

- Provide the shared report seam in the script/test interface. Developers may call it at useful semantic points, such as an unexpected response shape or a decision to request another step. These are examples, not mandatory log points or a fixed severity mapping for developer reports.
- Keep the parser's output/error contract separate. Reporting a diagnostic does not return a parser error; returning a parser error does not automatically emit a second script diagnostic. Do not generate host acceptance, processing, install or commit events in JS.
- In standalone tests, capture reports in a test double and check the developer's code, severity and approved data shape. Also test that unavailable or rejected reporting does not change parser output. Tests must not fabricate a production source label or operation ID; real host attribution is a combined test.
- Use the distinct probe sink for test-only observations. The JS PR ships the report/probe seams and their script-side tests with the relevant behavior, not a console-to-file logger or a second persistent pipeline.

## 4. Test-run probes

The test harness provides a separate probe sink. Developers decide which branches, selections or planned actions to expose, and write assertions over them. For instance, test that a fixture produces three input references and one processing request rather than three invocations.

Use the same probe contract in standalone JS tests and in real container tests. Normal execution leaves probes disabled; probes are not automatically collected into production diagnostics or export, and do not grant DB, network or filesystem access.

## 5. Review and acceptance

Apply the [shared API naming rules](js-handoff-contract.md#api-and-symbol-naming) to script exports, bridge calls and payload fields. A request must not be named as though it executed or committed; keep diagnostic reporting distinct from test probes. Changes to public JS names or wire keys require shared schema and fixture review.

- Run standalone JS tests without building Android. Verify source text becomes the expected UI, release and download data, and that processing plans declare the correct inputs and execution form.
- Use the shared fixture corpus for supported versions and failure cases; keep source-specific examples adjacent to their scripts. Tests should assert selected data and typed outcomes, not incidental log wording.
- Cover empty input, malformed responses, absent evidence, request/hop boundaries and explicit alternates. A script cannot infer host outcomes or bypass a denied capability.
- Cover scheduling omission, valid choices on both sides of the default, out-of-range rejection, forbidden ownership fields and source-isolated failure. Treat latency measurements as hints in expected host inputs, not proof of priority.
- Exercise custom diagnostic codes and levels, and verify test-only probes can support assertions without changing parser output. Real host acceptance still requires the combined integration gate.

This is a local script/test boundary, not a commitment to publish an SDK or to support a Node-specific runtime API in production.
