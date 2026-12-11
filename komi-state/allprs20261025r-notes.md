Unified single-app update writer.

- Detail refresh and library checks now share checkAgainstWindow / UpdateVerdict / revision CAS.
- Detail passes a forced release+asset; no second verdict implementation.
- Same-tag without installed identity does not report update.
- Tag adoption refuses digest-contradicting relabels.
- Tests: core:data 154, core:domain 353, details 33, all green.

versionCode 23 / 1.9.4, DB 24, debug-keystore signed.
SHA-256: 734e552e890e3e822b9296de092ce9f07ef1b8e1b542e328f8783761d9e047d1