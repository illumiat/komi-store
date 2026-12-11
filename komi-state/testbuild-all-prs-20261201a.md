# Test build 1.9.4 (23a) — all open PRs, 2026-12-01

Rebuild of the same-day combined package with the stale update-flag fix.

Built from the combined PR branch at:

```text
commit f1e60995766fe160f50a3158628e8a462e23eca0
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
| #1287, #1288, #1295 | DB26 update evidence stack, revision fence, install lifecycle, recovery notice, unknown state, forced selection, and the settled update-flag fix |

Stack heads are merged once through #1216 and #1295, so the two stacked groups are not duplicated.

## Excluded

- #1217 was abandoned and is not included. Its detail theme implementation and resource keys are absent.

## Fixed in this rebuild

After installing a test build, the pending-install settlement compared the rolling tag with the APK version name and left `isUpdateAvailable=1` even though the installed and stored release were identical.

`settleInstallFromSystem` now clears the flag when the settled tag equals the stored latest tag and no snapshot version code is known. When a snapshot code is known, the existing "snapshot is still newer" behavior is unchanged.

Cause, evidence, red/green test, and result:

```text
komi-state/2026-12-01-update-label-after-install.md
```

## Validation on the combined tree

```text
compileKotlinJvm / compileAndroidMain / compileDebugKotlin   pass
jvmTest                                                      756 tests, 0 failures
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
73,616,156 bytes
sha256 5132c5d7d26a433c544eca6b4429bb08f1200e18ab77f8af1c5dd0ac1ec16254
```

## Installing

The GitHub release is marked as a pre-release. If the fork is tracked as a repository, enable the per-app prerelease option from the Library card's more actions menu before checking for updates.

This rebuild uses the tag `testbuild-all-prs-20261201a`. A device on `testbuild-all-prs-20261201` should see this as a real test-build update.
