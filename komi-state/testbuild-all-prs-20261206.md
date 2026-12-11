# Test build 1.9.4 (23) — all open non-draft PRs, 2026-12-06

Rebuild with the refreshed #1309 detail refresh sync.

Built from the combined branch at:

```text
commit f4a51128b950be497ea05853c359b28cb8a8ebd8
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
| #1309 | Rescan tracked apps without persisting browsed versions |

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
sha256 ba30ade70e2f28ac325feeacc9cb347ec66a48743bfa9260fc7d209943ae4403
```

## DB26 compatibility caveat

DB26 was reset internally while the version number stayed 26:

```text
old DB26   updateMetadataJson
new DB26   updateCheckMetadataJson
```

An old internal DB26 is not a supported in-place inheritance source. It may be
backed up and replaced by a fresh DB27; installed apps and seen history can be
resynced, but old update metadata is not copied automatically.

## Installing

The GitHub release is marked as a pre-release. If the fork is tracked as a
repository, enable the per-app prerelease option from the Library card's more
actions menu before checking for updates.
