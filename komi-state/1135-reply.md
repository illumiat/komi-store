Changed `resolveTrackedRelease` to read the host's release list directly, the same source `DefaultAssetSourceRefetcher` uses:

- GitHub: `GET /repos/{owner}/{repo}/releases`, draft-filtered, pre-releases kept per the app's flag.
- Forgejo: still resolved through the configured host.
- The backend is no longer consulted on this path; that stale backend copy was the source of the dead URL, so there is nothing left to hand back unchanged.

The existing renamed-asset case (`aRenamedAssetIsFoundByResolvingTheTrackedRelease`) still passes, and `spotlessApply`, `detekt` and `:core:data:jvmTest` are green.

On the backend-stale case: reading the host directly makes that branch impossible by construction, rather than adding a mock that can only re-assert the new code path. If you'd still prefer a repository-level fake that records "backend never called", I can add it in this PR.