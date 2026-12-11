Added the confirmation layer for legacy rows (asset id bound, digest missing).

**Hash only when a re-release is suspected.** Hashing the installed APK on every check would cost a full read each time, so the confirmation runs only when all of these hold:

- the row has an asset id but no digest,
- the matched tag is the one the device runs,
- the release carries a digest,
- `matched.publishedAt > installedPublishedAt` (the only signal that a re-release happened).

**Write the confirmation back.** When the local hash equals the release digest, it is stored on the binding, so later checks compare digests instead of hashing again. A re-uploaded, byte-identical asset therefore never reports an update — which closes the "legacy row + identical re-upload" gap noted earlier.

Implementation is extracted into `InstalledReleaseBinding.kt` (`resolveInstalledBinding` / `confirmInstalledDigest`), which also keeps `InstalledAppsRepositoryImpl` under the architecture line limit (789 lines). `VersionMath.publishedAtAfter` is the public comparison used by the data layer.

Test: `a_confirmed_matching_digest_makes_a_republished_tag_a_non_update`. `core:domain:jvmTest`, `core:data:jvmTest`, `konsist`, `spotlessApply`, `detekt` and the debug compile are green.