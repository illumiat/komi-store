# Tweaks Feature

Single home for app-level settings: appearance, language, proxy, GitHub mirror, custom forges, translation, installer choice (Default / Shizuku / Dhizuku / Root / Third-party), update checks, seen / hidden / skipped lists, access tokens, feedback, plus the About and Licenses screens. Presentation-only module.

## Structure

```
feature/tweaks/presentation/
├── TweaksViewModel / State / Action / Event / Root, RestartApp (expect/actual)
├── components/
│   ├── sections/    # TweaksSections.kt groups the per-section content files into the sections below
│   ├── shell/       # SettingsGroup / SettingsRow / SettingsDrillRow kit, also used by the sub-screens
│   ├── desktop/     # TweaksDesktopContent: sidebar (DesktopSection) over the same section composables
│   └── appearance/  # personality + accent pickers
├── appinfo/       # AppInfoRoot (About)
├── licenses/      # LicensesRoot, reads core/presentation composeResources files/licenses.json
├── feedback/      # FeedbackViewModel + bottom sheet
├── hidden/        # HiddenRepositoriesRoot
├── skipped/       # SkippedUpdatesRoot
├── hosttokens/    # HostTokensRoot (per-host PATs)
├── mirror/        # MirrorPickerRoot
├── connection/    # paste-a-proxy-URL sheet
├── model/         # ProxyScopeFormState, ProxyType, LanguagePickerOption
└── utils/         # TweaksDeepLinkBus: desktop Help > Feedback opens the feedback sheet
```

## Sections

Android: one scrolling column of Look & feel, Connectivity, Installs & updates, Privacy & data, App, Developer & diagnostics. Desktop: the same minus Installs & updates and Developer & diagnostics, one section at a time from a sidebar. Drill-ins: Mirror picker + custom forges (Connectivity), Skipped updates (Installs & updates), Hidden repos + Access tokens (Privacy & data), Feedback (App).

## Sub-screen VMs (registered in `composeApp/.../app/di/ViewModelsModule.kt`)

`SkippedUpdatesViewModel` (unskip = `setSkippedReleaseTag(pkg, null)` then `checkForUpdates`), `HiddenRepositoriesViewModel` (`HiddenReposRepository.unhide` / `clearAll`), `HostTokensViewModel` (`HostTokenRepository`), `FeedbackViewModel`, `MirrorPickerViewModel` (explicit `viewModel {}`; measures every mirror on open through `MirrorRepository.measureLatencies()`, Direct included (`MirrorRepositoryImpl` adds the bundled `direct` entry to a catalog that lacks it); "Pick fastest" (`OnAutoPickFastest`) applies `fastestReleaseMirror` once; the `named("test")` HttpClient only backs the 5 s "Test connection"), `AppInfoViewModel`, `LicensesViewModel`.

## Navigation

`TweaksScreen`, `DiagnosticsScreen`, `SkippedUpdatesScreen`, `HiddenRepositoriesScreen`, `HostTokensScreen`, `MirrorPickerScreen`, `AboutScreen` (opened from Profile and the desktop menu), `LicensesScreen` (from About).

## Notes

- `include_pre_releases` is only a default: new `InstalledApp` rows (install in `InstallationManagerImpl`, link in `AppsRepositoryImpl.linkAppToRepo`) copy it into `includePreReleases`. Existing rows keep their per-app value.
- **Proxy:** a master config plus one config per `ProxyScope` (`DISCOVERY` / `DOWNLOAD` / `TRANSLATION`). Only the per-scope configs reach `ProxyManager`; `TweaksViewModel` copies the master into every scope flagged use-master when it is saved. `ProxyRepository.setMasterProxyConfig` alone changes no traffic.
- **Repository layout (Look & feel):** `OnRepoLayoutSelected` writes `TweaksRepository.setRepoGridLayout`, the list or grid that Explore, Top Charts, Search and the category list read. Those screens have no toggle of their own.
- **Content width (desktop only, Look & feel):** `OnContentWidthSelected` persists `ContentWidth` (`COMPACT` / `WIDE` / `EXTRA_WIDE`). `MainViewModel` feeds it to `LocalContentWidth` (provided in `AppNavigation`); screens read it through `contentWidthCap()` / `Modifier.constrainedContentWidth()` (core/presentation).
- **Refresh rate (Android only, Look & feel):** the row lists `rememberDisplayModeOptions()` (core/presentation; empty on desktop, which hides the row) plus Automatic. `OnDisplayModeSelected` persists the mode id (`SYSTEM_DEFAULT_DISPLAY_MODE_ID` = Automatic); `MainActivity` applies it to `preferredDisplayModeId` and falls back to the system default for an id the display no longer reports. Some devices (HyperOS) accept the request but keep the panel at its peak rate.
- **Custom forges (Connectivity):** `CustomForgesDialog` adds / removes hosts in `TweaksRepository`; the host rows under the entry can also remove. Hosts become `SearchSourceUi.CustomForge` chips in Search and are passed to `RepositoryUrlParser.parse` by the Apps link sheet and external import.
- **Access Tokens (`HostTokensScreen`):** lists / adds / edits / deletes / validates per-host PATs in `HostTokenRepository`. Saved tokens are sent to their host by `HostTokenInterceptor` (`docs/agents/forges.md`).
- **Translation provider:** Index-Translate, Google and LibreTranslate switch immediately. OpenAI-compatible, Baidu, Youdao, DeepL and Microsoft with a required field blank only set `draftTranslationProvider` (form shown, persisted provider unchanged). Tapping a configured provider chip persists the current form before switching, so an unsaved URL/model/key cannot leave the provider active with empty credentials. Changing an OpenAI-compatible base URL or key clears the fetched model list and its error; an in-flight list request is cancelled and its result is ignored if the endpoint changed. The OpenAI form has an explicit "Allow insecure HTTP" switch, off by default, for Android LAN servers.
- **Third-party installer:** the picked package is stored as `external_installer_package` in `TweaksRepository`. `ExternalInstallerDiscovery` lists apps with an APK `ACTION_VIEW` / `INSTALL_PACKAGE` filter, minus Komi and system apps. `SilentInstallerDispatcher` hands the APK over with `setPackage`, skipping Komi's own "Install unknown apps" check while an app is picked, and falls back to the Default install when nothing is picked or the app cannot be opened.
- **Language:** `OnAppLanguageSelected` persists the tag. Android applies it from `MainActivity` (collects `getAppLanguage()`, then `recreate()`). Desktop gets `OnAppLanguageChangeRequiresRestart`; the toast action calls `restartAppAfterLanguageChange()` (relaunch + `exitProcess`). The Android actual is empty and never called.
- **Diagnostic logs (Developer & diagnostics):** the shared `DiagnosticRecorder` writes typed JSONL records to `filesDir/diagnostics/v2/log.txt` on Android and the app-data `diagnostics/v2` directory on Desktop. Its default capture threshold is `WARN` (zero-allocation suppression for ordinary `DEBUG`/`INFO` events unless a temporary verbose capture window is active via `setVerboseCaptureUntil` or the event declares `alwaysRecord = true`). `KermitLogger` `warn`/`error` calls bridge into `runtime.log` with a recursion guard, and Android startup reports any new `CrashLogs` file as `runtime.uncaughtCrash` (exception class + first app frame only). `DiagnosticCapacity` defaults to and enforces a minimum of 4 MiB with severity-first eviction at 75%. The Tweaks `DiagnosticsViewModel` manages capacity, display-level filter (view only), paged history, clear, and export-current/all actions; share bundles include `schemaVersion`, `captureThreshold`, `verboseCaptureUntil`, `capacityMiB`, `levelCounts`, `droppedEvents`, and `writeFailures`. Nothing is uploaded automatically.
