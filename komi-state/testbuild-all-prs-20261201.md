# Test build 1.9.4 (23) — all open PRs, 2026-12-01

Built from the combined PR branch at:

```text
commit 8e7ab57afb7fdd38e6a9f42ad01ab9b3fb83d79a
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
| #1287, #1288, #1295 | DB26 update evidence stack, revision fence, install lifecycle, recovery notice, unknown state, and forced selection |

Stack heads are merged once through #1216 and #1295, so the two stacked groups are not duplicated.

## Excluded

- #1217 was abandoned and is not included. Its detail theme implementation and resource keys are absent.

## Validation on the combined tree

```text
compileKotlinJvm / compileAndroidMain / compileDebugKotlin   pass
jvmTest + konsist                                            775 tests, 0 failures
detekt                                                       0 findings
spotlessCheck                                                pass
lintDebug / lintAndroidMain                                  pass
stabilityCheck                                               16/16 pass
assembleDebug                                                pass
```

APK:

```text
androidApp-debug.apk
73,163,186 bytes
sha256 bbc5d1354685267cd4e2dc122a0026ed17e351a09d2fb30d2f07a62efcf4c96e
```

## Integration notes

Only merge conflicts were resolved. No code issue required a fix or a record document.

## Installing

The GitHub release is marked as a pre-release. If the fork is tracked as a repository, enable the per-app prerelease option from the Library card's more actions menu before checking for updates.

The test build uses a rolling tag. A device already running the same test build can still show that build as an available update; only a newer test build is a real update.
