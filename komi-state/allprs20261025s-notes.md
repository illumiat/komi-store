Unified update writer + distinct unknown-tag reporting.

- Detail refresh and library checks share checkAgainstWindow / UpdateVerdict / revision CAS.
- Same-tag without installed identity remains suppressed.
- Distinct unknown tags now report by publishedAt (o -> r is an update).
- Tests: 354 domain, 154 data, 33 details.

versionCode 23 / 1.9.4, DB 24, debug-keystore signed.
SHA-256: 04845ea294f8be55ae8a0e32250822aa94791b48fd17d54e2e970e058cabacc6