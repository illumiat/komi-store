# Komi source extensions: design and review index

Status: confirmed design; not an implementation or a platform support claim.

The split is for review. JS translates source data; Kotlin hosts that translation and, when requested, turns downloaded files into usable artifacts. Komi keeps control of downloads, verification, installation, and persistence.

| Read this | Review scope |
|---|---|
| [Kotlin container and local file processing](js-kotlin-container.md) | Runtime, capability boundary, file handling, install callbacks, DB and diagnostic reporting |
| [Pure JS source scripts](js-source-scripts.md) | Source-specific mapping, UI data, download declarations, processing requests, diagnostics and test probes |
| [Shared handoff contract](js-handoff-contract.md) | Versioned data exchange, scheduling declarations and limits, failure semantics, correlation, and combined acceptance |

Both sides depend on the shared contract, not on each other's implementation. Changing field semantics, execution-form selection, failure behavior, or the meaning of a diagnostic boundary requires both reviewers. A private parser change or a processor algorithm change does not require a protocol change if the contract stays intact.

## Delivery order

1. Review the shared handoff and cross-side fixture requirements first.
2. Review the two implementation PRs separately. Either may merge independently if its own changes carry their tests and do not expose an incomplete workflow.
3. Enable the end-to-end workflow only after a real script runs through the real Kotlin container and the combined gate passes. A green test on one side is not enough.

The first delivery proves the handoff with a built-in reference processor. It does not promise a list of archive formats or third-party loading on Android or Desktop. See the [Stage 0 feasibility report](stage0-feasibility.md#1-stage-0-decision) for the evidence limits. Third-party loading requires its own review.

## Supporting records

- [Fork diagnostic contract](../worktrees/komi-main-pr/DIAGNOSTICS.md) governs recording, filtering, privacy, and export for both modules.
- [DB27 binding plan](db27-binding-plan.md) owns its schema and migration scope. This split does not change DB26, DB27, or the existing DB/Main PRs.
- [Previous monolithic design](archive/js-source-contract.pre-review-split.md) preserves the detailed design and scenarios for work outside this first review gate. The split does not discard those designs or approve them for the first delivery. Where they overlap, use the current handoff for logging, consent, processor invocation, and rollout.

For existing references to the old numbering, see [the compatibility map](js-container-script-split.md).