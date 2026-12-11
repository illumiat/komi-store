Test build from latest main fc65863bd plus the current install-identity PRs.

- #1211 pending install proof, DB 21→22
- #1212 binding provenance, DB 22→23
- #1192 library resume re-read (closed upstream, included as a test-only extra)
- Main already contains #1179, #1183, #1184, #1185, #1186, #1189, #1199, #1205 etc.

Not included: #1190 revision CAS, because it still targets the old DB 24 base and must be renumbered to 23→24.

versionCode 22 / 1.9.3, targetSdk 37, debug-keystore signed. SHA-256: a42ee3b3b3f2ca8bc957b76fcf7a21b5ae7eb1bc8ff812f87ad50a690219b6eb