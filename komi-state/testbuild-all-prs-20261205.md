# Test build 1.9.4 (23) — all open non-draft PRs, 2026-12-05

Built from the refreshed combined branch at:

```text
commit 924090efe7f16a4f7bd4e8e68dc0af075f9fc830
base   origin/main 19eb74474f5f45a63cca45fc1dc9b8f7314687f0
```

This is a pre-release test package, not a production release.

## Included PRs

| PR | Change |
|---|---|
| #1215, #1216 | OAuth callback error mapping and paced device-code polling |
| #1218 | Defer README and release loading |
| #1223 | Wrap settings text and show full version lines |
| #1267 | Index-Translate, Baidu, and OpenAI-compatible translation providers |
| #1287, #1288, #1295 | DB27 update evidence stack, recovery, Unknown state, forced selection, and settled update flags |
| #1305 | Four-level diagnostics history manager |
| #1309 | Refresh sync through the shown release |

Stack heads are merged once through #1216, #1305, and #1309, so the stacked groups are not duplicated.

## Excluded

- #1217 is abandoned and is not included.
- #1308 is a draft and is not included.

## Validation on the combined tree

```text
compileKotlinJvm / compileAndroidMain / compileDebugKotlin   pass
jvmTest                                                      786 tests, 0 failures
konsist                                                      20 tests, 0 failures
detekt                                                       0 findings
spotlessCheck                                                pass
lintDebug / lintAndroidMain                                  pass, no new issues
stabilityCheck                                               16/16 pass
assembleDebug                                                pass
```

APK:

```text
androidApp-debug.apk
73,281,590 bytes
sha256 dd07d3961ba9317af8885eb5ca1bd283791c93789e7ecb982b6b41c014d83583
```

## Device verification

Installed on tablet SM-X730:

```text
installed hash       matches the built APK
database             user_version 27, integrity_check ok
library              loaded, no crash
```

## DB26 compatibility caveat

DB26 was reset internally while the version number stayed 26:

```text
old DB26   updateMetadataJson
new DB26   updateCheckMetadataJson
```

MIGRATION_26_27 only adds the library snapshot columns. It does not copy
`updateMetadataJson` into `updateCheckMetadataJson`, and the migration tests
construct version 26 from the current 26.json, so the old internal DB26 variant
is not exercised.

An old internal DB26 is therefore not a supported in-place inheritance source.
The observed 43 installed rows after upgrade are resynced application state, not
proof that the old database was inherited. DB26 was never a production release;
this rebuild does not add legacy DB26 conversion.


## Installing

The GitHub release is marked as a pre-release. If the fork is tracked as a repository, enable the per-app prerelease option from the Library card's more actions menu before checking for updates.
