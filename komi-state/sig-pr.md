Stacked on top of #1171.

- External installs (same-version and version-change) refresh the stored signing baseline.
- Android falls back to the live installed package signature when the DB baseline is missing.
- Parked installs record `pendingInstallVersionCode` so the pending proof can match the parked build.

Unknown signatures stay silent; only a known mismatch warns.