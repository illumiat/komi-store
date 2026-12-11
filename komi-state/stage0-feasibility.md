# Stage 0 feasibility report

Status: Stage 0 closeout. Evidence record, not a design change.
Date: 2026-12-01 (Asia/Shanghai)
Contract under test: the [previous numbered design](archive/js-source-contract.pre-review-split.md).
The [current design index](js-source-contract.md) separates the review surfaces without changing the
probe evidence in this report.
Probe records:

- `<workspace-root>/komi-state\probes\range\README.md`
- `<workspace-root>/komi-state\probes\windows\README.md`
- `<workspace-root>/komi-state\probes\android\README.md`

This report separates what was actually executed from what remains unproven. A probe result is not
upgraded into a contract claim. In particular, `process-isolated` is not called `sandboxed`.

## 1. Stage 0 decision

| Track | Decision | Reason |
|---|---|---|
| Level 0/1 JS Core (pure parser, declarative plans) | **GO, with prerequisites** | No sandbox dependency; parser contract can continue. Runtime enablement still needs the prerequisites in section 7. |
| Level 2/3 third-party Kotlin handlers | **NO-GO** | Windows Probe B proved the process-isolated child is not OS-isolated on the tested token; Android has compile-only evidence and no device result. |
| Level 3 package mutation | **NO-GO, not entering implementation** | Level 3 is strict superstructure over Level 2; Level 2 is disabled and the sandbox requirement is not met. |
| Built-in handler degraded tier | **Allowed only for host-reviewed built-in handlers** | The process-isolated tier may be used for code shipped and reviewed with the host; it is never a third-party path and never called a sandbox. |
| Range download implementation | **Reference behavior accepted; production NO-GO** | 8/8 local fixture cases pass, but no real CDN/Android/Kotlin downloader was exercised. |
| Android runtime handler support | **NO-GO until a real device run exists** | Compile-only evidence; all 10 runtime assertions are unverified. |

The contract's minimum platform rule still applies: if the sandbox or process isolation is unavailable,
JS-only remains usable and Level 2/3 stay disabled.

## 2. Evidence matrix

| # | Probe | Exact execution | Observed result | What it proves | What it cannot prove |
|---|---|---|---|---|---|
| R1 | Range reference model | `python <workspace-root>/komi-state\probes\range\range_probe.py`; main-thread rerun | `RESULT: 8/8 cases passed`, `EXIT CODE: 0` | The reference model implements the contract's range rules: 206 + `Content-Range` validation, ignored-Range fallback, ETag invalidation, per-range retry, explicit parts, host cap, redirect allowlist. | It is a local fixture model, not the Komi downloader, not Android/Kotlin, not a real CDN. |
| W1 | Windows class/process isolation | `:core:data:jvmTest --tests "*HandlerIsolationProbeTest"`, final run | **13 tests, exit 0**, suite 6.366 s | Child runs as a separate JVM with a 4-entry classpath, no host classes, cleared environment, limit-modules, no JS OS/IO surface, digest gate, timeout and memory limits. | It does not prove OS isolation, packaged runtime behavior, or ARM64 support. |
| W2 | Windows OS access baseline ("Probe B") | Trusted `attack` mode in the same probe | `fileOpened=true socketConnected=true processSpawned=true` | The child JVM opened the real app DB, connected to parent loopback, and spawned a process on the tested Medium-integrity token. **`process-isolated` is not a sandbox.** | It does not prove AppContainer/restricted-token/Job-Object behavior; those were not executed. |
| W3 | QuickJS native extraction | Probe C normal and forced-kill runs | Normal explicit-path run leaves no DLL in sandbox; forced-kill leaves `quickjs_quickjs<random>.tmp` (856,064 bytes). A separate global `%TEMP%` file from the existing spike remained. | `deleteOnExit` cannot clean up after `TerminateProcess`; explicit native path avoids extraction; a global-temp cleanup gap exists in the spike path. | It does not prove a production cleanup implementation. |
| A1 | Android build | Probe worktree; debug and androidTest builds | `assembleDebug` exit 0; bare `compileDebugAndroidTestKotlin` exit 1 on pre-existing HEAD warnings; same task with `--project-prop komi.warningsAsErrors=false` exit 0; `assembleDebugAndroidTest` exit 0; combined `assembleDebug assembleDebugAndroidTest` exit 0 | The debug isolated-service declaration merges, the service and probe sources compile, and the test APK packages the fixtures. | It is compile-only. It does not prove UID isolation, file/socket/exec denial, PFD loading, or unbind behavior. |
| A2 | Android runtime | `adb devices -l`; no connected device or bootable image | No device; runtime suite not executed | Nothing about runtime behavior. | All 10 device assertions remain unverified. |

## 3. Range probe facts

The reference model is `probes/range/range_probe.py`; its README states it is a reference model, not
the Komi production downloader. The recorded environment is Windows 10 + Python 3.14.3; the
main-thread rerun produced `8/8 cases passed` and exit 0.

Covered cases:

1. `Accept-Ranges: bytes` + 206 validation and assembly.
2. Server ignores Range and returns 200: discard partials, single-stream fallback.
3. Bad `Content-Range` is rejected, not repaired and not treated as fallback.
4. ETag change invalidates partials and restarts once.
5. Retry only the failed range, with a bounded attempt count.
6. Explicit `ArtifactPlan.parts` skip host auto-splitting.
7. Host concurrency cap is observable (`cap=2` vs control `cap=8`); platform-level serial semantics
   are unchanged.
8. Redirect allowlist rejects the disallowed target before connecting.

Not proven by this probe:

- real CDN / object-storage behavior (Cloudflare, R2, S3, OSS, signed URLs, HEAD/Range quirks);
- Android/Kotlin production downloader behavior;
- resume across process death or `.part` persistence;
- TLS, proxies, HTTP/2, auth, cookies, DAV, multi-host mirrors;
- large-file, timeout, slow-link, half-close and real network failures;
- production part size, retry count, concurrency, or timeout values.

## 4. Windows probe facts

Environment:

```text
worktree  <workspace-root>/worktrees\komi-js-spike
HEAD      19eb74474f5f45a63cca45fc1dc9b8f7314687f0 (detached)
JDK       Microsoft JDK 21.0.11+10-LTS
OS        Windows 10 Pro 19045 x64
shell     PowerShell 5.1
```

The final handler run was `13 tests, 0 failures, exit 0`, suite time 6.366 s. The two earlier runs were
real failures (11 tests, 1 failure) caused by reading child JVM arguments through
`ProcessHandle.info().arguments()` and by JDK normalization of `--limit-modules`; both were fixed and
re-run, not waived.

What the final run proves:

- child launch is a separate JVM with exactly four classpath entries (QuickJS jar, Kotlin stdlib,
  coroutines, jvmTest classes);
- host classes (`DesktopAppKt`, `AppDatabase`) are not loadable;
- attach, JDI, jshell and `HttpServer` are not loadable;
- `java.library.path` contains only the probe native directory; `jdk.module.path` and
  `jpackage.app-path` are empty;
- environment contains only the six allowed keys; no `PATH`, `CLASSPATH`, `JAVA_HOME`,
  `JAVA_TOOL_OPTIONS`, `JDK_JAVA_OPTIONS`, `_JAVA_OPTIONS`;
- JS surface has no `fetch`, `require`, `process`, `std`, `os`, `java`, `File` or `Socket`;
  static and dynamic `fs` imports fail with `ReferenceError: could not load module 'fs'`;
- **QuickJS** evaluation works (`1 + 1 == 2`), digest mismatch is caught before spawn and rechecked
  in the child, infinite JS loop is killed, memory limit is enforced, and unbind kills a busy child.

What it does **not** prove:

- **OS isolation.** Probe B observed `fileOpened=true socketConnected=true processSpawned=true`.
  The child is process-isolated, **not sandboxed**. This is the decisive no-go for third-party Level 2/3.
- AppContainer, restricted token and Job Object were not executed.
- The packaged `jpackage` runtime with `includeAllModules=true` was not executed.
- Windows ARM64: quickjs-kt 1.0.19 ships only a `windows_x64` native DLL.
- A production harness classpath: the probe used the whole `jvmTest` classes directory.

## 5. Android probe facts

Environment:

```text
worktree  <workspace-root>/worktrees\komi-android-probe
branch    probe/android-handler
HEAD      893bcf3d1
device    none; adb devices -l empty
```

Build evidence (debug-only probe; no production code, no `core`, no `#1287/#1288` changes):

```text
:androidApp:assembleDebug                                  exit 0
:androidApp:compileDebugAndroidTestKotlin                  exit 1 (pre-existing HEAD warnings)
same + --project-prop komi.warningsAsErrors=false           exit 0
:androidApp:assembleDebugAndroidTest (+ property)           exit 0
:androidApp:assembleDebug :androidApp:assembleDebugAndroidTest (+ property)  exit 0
```

The bare `compileDebugAndroidTestKotlin` failure is pre-existing at HEAD and is not caused by the
probe: `targetsdk/ClassicPersonalityInsetsTest.kt:27`, `targetsdk/EdgeToEdgeInsetsTest.kt:22`,
`targetsdk/PredictiveBackTest.kt:22` under `allWarningsAsErrors=true`. The probe test itself produced
no warnings. The property run is the only compile evidence; it is not a permanent CI waiver.

Static evidence:

- debug APK `androidApp-debug.apk`, 73,115,450 bytes, SHA-256
  `125fdaf18e50c133c3db02ced4e74f58141fc8059f72ea39a4424d692ae9867b`;
- merged manifest declares `IsolatedHandlerProbeService` with `android:isolatedProcess="true"`,
  `android:exported="false"`; `minSdkVersion=26`, `targetSdkVersion=37`;
- test APK `androidApp-debug-androidTest.apk`, 1,629,597 bytes, SHA-256
  `8da1a1536da09cbe0c393b73d5dbbe58875d01e1d53b1492f04267f2d71144fe`;
- test APK carries `assets/probe/java-handler.dex` (4,268 bytes) and
  `assets/probe/kotlin-handler.dex` (2,740 bytes).

No device result exists. These 10 runtime assertions are unverified:

1. isolated service starts with the real `GithubStoreApp` Application and startup work;
2. service UID is in the AOSP isolated range and differs from the app UID;
3. app-private file and cache read/write are denied;
4. sockets fail by permission (`EACCES`/permission denied), not `ConnectException`;
5. `/system/bin/toybox id` execution is denied (permission/security, not "no such file");
6. read-only PFD is readable and `InMemoryDexClassLoader` loads the Java fixture on API 26;
7. digest is checked before loader construction;
8. minimal parent does not delegate to app classes while the app-parent control does;
9. Kotlin fixture loads with an app parent; stdlib-only/bundled-stdlib route is unresolved;
10. unbinding a busy handler stops the isolated process within 5 s.

Hard Android risks still open:

- `Application.onCreate` may fail in the isolated process (Koin, diagnostics, receivers,
  WorkManager, Room);
- API 26 has only the single-`ByteBuffer` `InMemoryDexClassLoader`; multi-dex and bundled stdlib are
  not demonstrated;
- archive resources are not loadable (`AssetManager.addAssetPath` is not public API);
- only a detached SHA-256 digest is implemented, not publisher signature/APK signing/key pinning;
- Binder 1 MB is avoided with PFD but not measured as a product path;
- `isolatedProcess` provides no CPU/memory cgroup control; OEM behavior is untested.

## 6. Go/no-go register

| Item | Status | Consequence |
|---|---|---|
| Level 0/1 pure parser | GO | Parser/contract work can continue; runtime still needs section 7 prerequisites. |
| Level 2 third-party Kotlin handler | NO-GO | Do not load third-party KT on any platform yet. JS-only remains usable. |
| Level 3 package mutation | NO-GO | Not implemented; no consent path ships. |
| Built-in handler degraded tier | ALLOWED ONLY HOST-REVIEWED | Process-isolated, unblocked capabilities disclosed; never described as sandboxed; never third-party. |
| Windows x64 process-isolated runtime | PASS as process-isolated | Only for host-reviewed built-ins after packaging/harness work; not a sandbox claim. |
| Windows ARM64 handler | NO-GO | No native QuickJS library in quickjs-kt 1.0.19 for Windows ARM64. |
| Packaged `jpackage` runtime | UNVERIFIED | Do not assume `includeAllModules=true` runtime matches the JDK 21 probe. |
| QuickJS temp cleanup | BLOCKED | Production must set an explicit native path or sweep extraction temp; deleteOnExit is insufficient. |
| Android compile evidence | PASS (property build) | Compile only. |
| Android runtime | NO-GO | No device; all runtime assertions pending. |
| Range reference behavior | PASS | Reference only; no production claim. |
| Real CDN / Kotlin downloader | UNVERIFIED | Keep Stage 3 gate open. |

## 7. JS Core prerequisites before runtime enablement

These are entry conditions, not optional cleanup:

1. **Explicit QuickJS native path + temp cleanup.** Ship a verified native library path
   (`com.dokar.quickjs.library.path`) or a host-owned extraction directory with a startup and
   post-crash sweep. The current global `%TEMP%` extraction file is a real leak; `deleteOnExit`
   cannot run after a forced child kill.
2. **Dedicated harness classpath.** Replace the probe's `jvmTest` classes directory with a
   production harness jar and an explicit allowlist. The four-entry probe classpath is evidence of
   the shape, not a shippable classpath.
3. **Windows/CI runtime verification.** Run the packaged `jpackage` runtime on the supported Windows
   CI image, verify module set and QuickJS load, and record the result. Keep Windows ARM64 disabled
   until a native library exists.
4. **Android device run.** Execute the 10 assertions in section 5 on a real API 26 device (or a
   provisioned API 26 image), including the `Application.onCreate` observation and unbind test.
   Until then, third-party Level 2/3 stays disabled.
5. **Range product validation.** Re-run range behavior against a real CDN/object storage and the
   Kotlin downloader, including resume/restart and signed URLs. The 8/8 fixture pass does not cover
   that.
6. **DB27 binding.** The DB27 plan is the parallel next-stage entry; it can proceed without JS
   runtime enablement, but no binding is written by a JS runtime that is not yet enabled.

## 8. Next-stage entry

```text
Stage 1  DB27 binding schema + Room/migration/compat gates
         (see komi-state/db27-binding-plan.md)

Stage 2  Level 0/1 JS Core (parser, declarative plans, bounded read/write)
         only after the QuickJS/harness/CI prerequisites above

Stage 3  ArtifactPlan / range implementation
         only after the real CDN and Kotlin downloader probe

Stage 4  third-party Kotlin handler
         blocked until Windows sandbox and Android device evidence exist

Stage 5  Level 3
         not entering implementation
```
