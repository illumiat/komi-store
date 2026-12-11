## Build is currently red on this branch — `commonTest` is not configured in `core:data`

Thanks for picking up #1040 — the approach is right, and the core change is what the issue asked for. One blocking problem before this can land, though.

### What I ran

```
git worktree add --detach <clean tree> b0af7da0
./gradlew :core:data:jvmTest
```

### Result

```
> Task :core:data:compileTestKotlinJvm FAILED
e: core/data/src/commonTest/kotlin/zed/rainxch/core/data/dto/GitHubStarredResponseWithTimestampTest.kt:4:15 Unresolved reference 'test'.
e: ...:5:15 Unresolved reference 'test'.
e: ...:6:15 Unresolved reference 'test'.
e: ...:10:6  Unresolved reference 'Test'.
e: ...:34:9  Unresolved reference 'assertEquals'.
e: ...:35:9  Unresolved reference 'assertEquals'.
e: ...:36:9  Unresolved reference 'assertEquals'.
e: ...:37:9  Unresolved reference 'assertEquals'.
e: ...:40:6  Unresolved reference 'Test'.
e: ...:63:9  Unresolved reference 'assertNull'.

BUILD FAILED in 20s
```

Main source compiles fine — this is only the test source set.

### Why

`core/data/build.gradle.kts` has no `commonTest` block, so `kotlin.test` is never on the test compile classpath. KMP registers `commonTest` automatically, so the moment a file exists under `src/commonTest/`, `compileTestKotlinJvm` tries to compile it — and can't resolve the imports.

The repo already does this correctly one module over, in `core/domain/build.gradle.kts`:

```kotlin
kotlin {
    sourceSets {
        commonMain { ... }
        commonTest {
            dependencies {
                implementation(kotlin("test"))
            }
        }
    }
}
```

### Suggested fix

Add the matching `commonTest` block to `core/data/build.gradle.kts` (or move the test to `jvmTest`, which already has a source set). I verified locally that adding the dependency block turns this green and the two decoding tests pass.

Worth stressing: **this repo has no CI**, so a red `:core:data:jvmTest` here would not be caught automatically after merge.

### Smaller points (non-blocking)

1. **The tests cover DTO decoding but not the behaviour this PR is about.** The interesting claim — "a starred repo with no installable release is no longer dropped" — has no test. That's the regression #1040 reported, and it's the part a future refactor could silently undo.
2. **`fetchStarredForUsername` is untouched.** The `/users/{u}/starred` path still runs the old filter-and-drop logic. Out of scope for #1040, but it's the same bug for other users' stars — worth a follow-up issue if you agree.
3. **A failed asset probe now nulls the version for an already-known repo.** With `latestVersion = release?.version`, a transient network failure in `checkForValidAssets` is indistinguishable from "this repo genuinely has no release", so the version badge disappears while the row stays. If it's cheap, consider distinguishing "probed, nothing usable" from "probe failed".
4. Nit: the PR description and the test fixture still reference `github.com/komi-store/komi-store`; the org is now `kurikomi-labs`.
