Added the requested coverage. `parkedBytesMatch` is now a pure function (`ParkedBytesMatch.kt`) taking the installed hash, parked digest, parked file hash and release digest; the settler only hashes the parked file when no parked digest exists and delegates the decision.

`ParkedBytesMatchTest` covers all five rules:
- parked digest equals installed hash → settled
- parked digest differs → kept
- no parked digest, parked file hashes the same → settled
- no parked digest, only the release digest matches → settled
- no installed hash → kept

`spotlessApply`, `detekt` and `:core:data:jvmTest` are green.