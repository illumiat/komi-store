# JS review split: reading and compatibility map

The confirmed plan is in the [design index](js-source-contract.md), [Kotlin review](js-kotlin-container.md), [pure JS review](js-source-scripts.md), and [shared handoff](js-handoff-contract.md). This page preserves the old split proposal's link as a navigation aid. The split is for review, not separate runtimes, protocols, releases or user-facing log histories.

| Older monolithic references | Read now |
|---|---|
| §§1.9–1.10, 3–5: parser, resolution, types, host reads/actions | [Pure JS review](js-source-scripts.md) and [shared data contract](js-handoff-contract.md#1-versioned-data-and-ownership) |
| §1.7: shared scheduling | [Current scheduling contract](js-handoff-contract.md#11-scheduling-declarations-and-host-limits). This supersedes the archived serial-only/lower-only concurrency rule; JS may choose either side of the conservative default inside host limits. |
| §§1.11–1.12: artifact plan, processing, handlers | [Kotlin processing](js-kotlin-container.md#3-call-a-processor-and-publish-a-candidate) and [shared processing outcomes](js-handoff-contract.md#2-local-processing-request-and-result) |
| §§1.6.1, 1.17: persistence and installation | [Normal install callbacks and DB](js-kotlin-container.md#4-reuse-normal-install-callbacks-and-db-behavior) |
| §1.18: logging | [Shared diagnostic handoff](js-handoff-contract.md#4-diagnostics-at-the-boundary); test probes are [separate](js-handoff-contract.md#5-test-only-probes) |
| §§8–10: sequencing, scope and acceptance | [Delivery order](js-source-contract.md#delivery-order) and [combined gate](js-handoff-contract.md#6-combined-acceptance-before-exposure) |
| §§1.1–1.8, 1.13–1.16 and scenarios S0A–S59: earlier platform, catalog, settings, verification, trust and future handler designs | [Archived numbered design](archive/js-source-contract.pre-review-split.md). Unchanged background for follow-up design; not extra requirements for the first delivery. Current decisions take precedence where they overlap. |
