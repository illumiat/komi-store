package zed.rainxch.core.data.diagnostics

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import eu.anifantakis.lib.ksafe.KSafe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import zed.rainxch.core.data.local.db.DatabaseTestFixtures.inMemoryDatabase
import zed.rainxch.core.data.logging.KermitLogger
import zed.rainxch.core.data.mappers.toDomain
import zed.rainxch.core.data.repository.FakeDigestVerifier
import zed.rainxch.core.data.repository.FakePackageMonitor
import zed.rainxch.core.data.repository.TweaksRepositoryImpl
import zed.rainxch.core.data.repository.testApp
import zed.rainxch.core.data.repository.testAsset
import zed.rainxch.core.data.repository.testPackageInfo
import zed.rainxch.core.data.repository.testRelease
import zed.rainxch.core.data.scheduling.FakeMonotonicClock
import zed.rainxch.core.data.scheduling.NetworkAttemptContext
import zed.rainxch.core.data.scheduling.RecordingDiagnosticReporter
import zed.rainxch.core.data.scheduling.RepoWindowTarget
import zed.rainxch.core.data.scheduling.UpdateWindowFetcher
import zed.rainxch.core.data.scheduling.WindowFetchResult
import zed.rainxch.core.data.update.LocalProbePort
import zed.rainxch.core.data.update.ReleaseMatch
import zed.rainxch.core.data.update.SourceObservationIngress
import zed.rainxch.core.data.update.UpdateGateway
import zed.rainxch.core.data.update.UpdateStore
import zed.rainxch.core.data.update.UpdateWrite
import zed.rainxch.core.data.update.VariantReport
import zed.rainxch.core.domain.diagnostics.DbWriteOutcome
import zed.rainxch.core.domain.diagnostics.DiagnosticEvent
import zed.rainxch.core.domain.diagnostics.DiagnosticFilter
import zed.rainxch.core.domain.diagnostics.DiagnosticRecorder
import zed.rainxch.core.domain.diagnostics.DiagnosticReporter
import zed.rainxch.core.domain.diagnostics.DiagnosticSeverity
import zed.rainxch.core.domain.diagnostics.DiagnosticSink
import zed.rainxch.core.domain.diagnostics.RuntimeDiagnosticEvent
import zed.rainxch.core.domain.diagnostics.UpdateApplyOutcome
import zed.rainxch.core.domain.diagnostics.UpdatePortOutcome
import zed.rainxch.core.domain.model.account.github.GithubAsset
import zed.rainxch.core.domain.model.appearance.AppMotionPreference
import zed.rainxch.core.domain.model.installation.DeviceApp
import zed.rainxch.core.domain.model.installation.SystemPackageInfo
import zed.rainxch.core.domain.model.system.SystemArchitecture
import zed.rainxch.core.domain.model.update.UpdateAvailability
import zed.rainxch.core.domain.model.update.UpdateCheckResult
import zed.rainxch.core.domain.model.update.UpdateReason
import zed.rainxch.core.domain.network.DigestVerifier
import zed.rainxch.core.domain.scheduling.TaskWaitReason
import zed.rainxch.core.domain.system.InstallOutcome
import zed.rainxch.core.domain.system.Installer
import zed.rainxch.core.domain.system.InstallerInfoExtractor
import zed.rainxch.core.domain.system.PackageMonitor
import zed.rainxch.core.domain.update.AssetCandidate
import zed.rainxch.core.domain.update.AssetPlatformMatcher
import zed.rainxch.core.domain.update.LocalProbeRequest
import zed.rainxch.core.domain.update.ObservationFetchOptions
import zed.rainxch.core.domain.update.ObservationFetchOutcome
import zed.rainxch.core.domain.update.ReleaseCandidate
import zed.rainxch.core.domain.update.RepoObservationTarget
import zed.rainxch.core.domain.update.SourceContractProfile
import zed.rainxch.core.domain.update.SourceKind
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DiagnosticsBridgeAndPortsTest {
    @Test
    fun kermit_logger_bridges_redacted_warn_and_error_with_recursion_guard() =
        runBlocking<Unit> {
            val sink = InMemorySink()
            val recorder = DiagnosticRecorder(sink, CoroutineScope(Dispatchers.Unconfined))
            KermitLogger.bindDiagnosticReporter(recorder)
            try {
                KermitLogger
                    .withTag("Installer")
                    .error(
                        "install failed for C:\\Users\\alice\\app.apk",
                        IOException("token=ghp_1234567890abcdef1234"),
                    )
                KermitLogger.warn("soft warning")
                KermitLogger.info("ignored info")
                recorder.flush()

                val records = recorder.query(DiagnosticFilter()).records
                assertEquals(2, records.size)
                val errorRecord = records.first { it.level == DiagnosticSeverity.ERROR }
                assertEquals("runtime.log", errorRecord.eventName)
                assertEquals("runtime", errorRecord.component)
                assertEquals("Installer", errorRecord.stage)
                assertEquals("IOException", errorRecord.reasonCode)
                val summary = errorRecord.data["summary"].orEmpty()
                assertTrue(summary.contains("<user>"), "Expected user path redaction: $summary")
                assertTrue(summary.contains("[REDACTED]"), "Expected token redaction: $summary")
                assertFalse(summary.contains("alice"))
                assertFalse(summary.contains("ghp_1234567890abcdef1234"))

                val recursionCounter = AtomicInteger(0)
                val recursiveReporter =
                    object : DiagnosticReporter {
                        override fun report(event: DiagnosticEvent) {
                            if (recursionCounter.incrementAndGet() <= 5) {
                                KermitLogger.error("nested failure")
                            }
                            error("sink exploded")
                        }
                    }
                KermitLogger.bindDiagnosticReporter(recursiveReporter)
                KermitLogger.error("outer failure")
                assertEquals(1, recursionCounter.get(), "ThreadLocal guard must block recursive bridge calls")
            } finally {
                KermitLogger.bindDiagnosticReporter(null)
            }
        }

    @Test
    fun crash_summary_extracts_exception_class_and_first_app_frame_without_raw_message_and_deduplicates() =
        runBlocking<Unit> {
            val rawReport =
                """
                Komi Store crash report
                time: 2026-12-25T04:00:00Z
                thread: main
                package: zed.rainxch.githubstore
                android: 17 (37)
                device: Xiaomi 23116PN5BC

                java.lang.IllegalStateException: Failed opening /data/user/0/zed.rainxch.githubstore/files/secret_token=ghp_1234567890abcdef
                	at android.app.ActivityThread.main(ActivityThread.java:8912)
                	at zed.rainxch.core.data.local.db.DbOpener.open(DbOpener.kt:42)
                	at zed.rainxch.githubstore.MainActivity.onCreate(MainActivity.kt:15)
                """.trimIndent()

            val parsed = parseUncaughtCrashSummary("crash-20261225-040000.txt", rawReport)
            assertEquals("java.lang.IllegalStateException", parsed.exceptionClass)
            assertEquals("zed.rainxch.core.data.local.db.DbOpener.open(DbOpener.kt:42)", parsed.appFrame)
            assertFalse(parsed.summary.contains("secret_token"))
            assertFalse(parsed.summary.contains("/data/user/0"))
            assertTrue(parsed.summary.contains("java.lang.IllegalStateException"))
            assertTrue(parsed.summary.contains("DbOpener.kt:42"))

            withTempTweaks { tweaks ->
                val reporter = RecordingDiagnosticReporter()
                reportUncaughtCrashIfNew(
                    latestCrash = { "crash-20261225-040000.txt" to rawReport },
                    reporter = reporter,
                    tweaks = tweaks,
                )
                reportUncaughtCrashIfNew(
                    latestCrash = { "crash-20261225-040000.txt" to rawReport },
                    reporter = reporter,
                    tweaks = tweaks,
                )

                val crashEvents = reporter.events.filterIsInstance<RuntimeDiagnosticEvent>()
                assertEquals(1, crashEvents.size)
                val event = crashEvents.single()
                assertEquals(RuntimeDiagnosticEvent.EVENT_UNCAUGHT_CRASH, event.eventName)
                assertEquals(DiagnosticSeverity.ERROR, event.severity)
                assertEquals("IllegalStateException", event.reasonCode)
                assertEquals("crash-20261225-040000.txt", tweaks.getLastReportedCrashFile().first())
            }
        }

    @Test
    fun tweaks_extra_preferences_and_restore_diagnostic_session_persist_and_expire_cleanly() =
        runBlocking<Unit> {
            withTempTweaks { tweaks ->
                assertEquals(AppMotionPreference.SYSTEM, tweaks.getMotionPreference().first())
                assertFalse(tweaks.getAutoTranslateRepoCards().first())
                assertNull(tweaks.getDiagnosticVerboseUntilEpochMs().first())
                assertNull(tweaks.getLastReportedCrashFile().first())

                tweaks.setMotionPreference(AppMotionPreference.SUBTLE)
                tweaks.setAutoTranslateRepoCards(true)
                tweaks.setDiagnosticCapacityMiB(12L)
                tweaks.setDiagnosticVerboseUntilEpochMs(2_000_000L)

                assertEquals(AppMotionPreference.SUBTLE, tweaks.getMotionPreference().first())
                assertTrue(tweaks.getAutoTranslateRepoCards().first())

                val recorder = DiagnosticRecorder(InMemorySink(), CoroutineScope(Dispatchers.Unconfined), now = { 1_000_000L })
                restoreDiagnosticSession(recorder, tweaks, nowMs = { 1_000_000L })
                assertEquals(12L, recorder.status.value.capacity.mebibytes)
                assertEquals(DiagnosticSeverity.DEBUG, recorder.status.value.captureThreshold)
                assertEquals(2_000_000L, recorder.status.value.verboseCaptureUntilEpochMs)

                val expiredRecorder = DiagnosticRecorder(InMemorySink(), CoroutineScope(Dispatchers.Unconfined), now = { 3_000_000L })
                restoreDiagnosticSession(expiredRecorder, tweaks, nowMs = { 3_000_000L })
                assertEquals(DiagnosticSeverity.WARN, expiredRecorder.status.value.captureThreshold)
                assertNull(expiredRecorder.status.value.verboseCaptureUntilEpochMs)
                assertNull(tweaks.getDiagnosticVerboseUntilEpochMs().first())
            }
        }

    @Test
    fun source_observation_ingress_reports_rejected_and_sanitized_outcomes() =
        runBlocking<Unit> {
            val reporter = RecordingDiagnosticReporter()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val ingress = SourceObservationIngress(invalidIdFetcher(), null, FakeMonotonicClock(), scope, reporter = reporter)
                assertIs<ObservationFetchOutcome.Failed>(
                    ingress.fetchWindowWithContext(
                        target = RepoObservationTarget(owner = "o", repo = "r"),
                        options = ObservationFetchOptions(),
                        operationId = "op-ingress-reject",
                        parentOperationId = null,
                        demandProvider = null,
                        userInitiatedProvider = null,
                    ),
                )
                val malformedRelease =
                    testRelease(
                        id = 10L,
                        tag = "1.0.0",
                        publishedAt = "2026-01-01T00:00:00Z",
                        assets =
                            listOf(
                                testAsset(id = 101L, name = "ok.apk"),
                                testAsset(id = 102L, name = "bad.apk").copy(downloadUrl = ""),
                            ),
                    )
                val sanitizedBatch =
                    assertNotNull(
                        ingress.admitMemoryReleases(
                            releases = listOf(malformedRelease),
                            sourceProfile = SourceContractProfile.githubDirect(),
                            observedAtMonotonicMs = 1L,
                        ),
                    )
                assertEquals(1, sanitizedBatch.droppedAssetCount)

                val ingressOutcomes = reporter.events.filterIsInstance<UpdatePortOutcome>().filter { it.port == "ingress" }
                assertTrue(ingressOutcomes.any { it.outcome == "rejected" && it.operationId == "op-ingress-reject" })
                assertTrue(ingressOutcomes.any { it.outcome == "sanitized" && it.extraData["droppedAssets"] == "1" })
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun local_probe_port_reports_failures_and_drift_with_operation_id_and_no_double_logging() =
        runBlocking<Unit> {
            val reporter = RecordingDiagnosticReporter()
            KermitLogger.bindDiagnosticReporter(reporter)
            try {
                val failingProbe =
                    LocalProbePort(
                        packageMonitor = failingPackageMonitor(),
                        digestVerifier = FakeDigestVerifier(null),
                        logger = KermitLogger.withTag("LocalProbePort"),
                        reporter = reporter,
                    )
                assertNull(failingProbe.readSystemInfo("com.example.app", operationId = "op-probe-io"))

                val driftingProbe =
                    LocalProbePort(
                        packageMonitor = driftingPackageMonitor(),
                        digestVerifier = failingDigestVerifier(),
                        logger = KermitLogger.withTag("LocalProbePort"),
                        reporter = reporter,
                    )
                val probeRes =
                    driftingProbe.probe(
                        app = testApp().toDomain(),
                        request = sampleProbeRequest(),
                        matcher = acceptAllMatcher(),
                        operationId = "op-probe-drift",
                    )
                assertTrue(probeRes.driftedDuringProbe)

                val outcomes = reporter.events.filterIsInstance<UpdatePortOutcome>().filter { it.port == "localProbe" }
                assertTrue(outcomes.any { it.operationId == "op-probe-io" && it.reasonCode == "packageMonitorIoFailed" })
                assertTrue(outcomes.any { it.operationId == "op-probe-drift" && it.reasonCode == "apkDigestIoFailed" })
                assertTrue(outcomes.any { it.operationId == "op-probe-drift" && it.outcome == "drifted" })
                assertTrue(
                    reporter.events.filterIsInstance<RuntimeDiagnosticEvent>().none { it.stage == "LocalProbePort" },
                    "Structured LocalProbePort catch blocks must not double-log WARN via KermitLogger",
                )
            } finally {
                KermitLogger.bindDiagnosticReporter(null)
            }
        }

    @Test
    fun update_store_commit_and_direct_mutations_report_db_write_and_apply_outcomes() =
        runBlocking<Unit> {
            val reporter = RecordingDiagnosticReporter()
            val db = inMemoryDatabase()
            try {
                val store = UpdateStore(db, reporter = reporter)
                val app = testApp(packageName = "com.example.diag").copy(isUpdateAvailable = false)
                store.saveInstalledApp(app)
                val snap = assertNotNull(store.snapshot(app.packageName))
                val release = testRelease(id = 200L, tag = "2.0.0", publishedAt = "2026-10-01T00:00:00Z")
                assertTrue(
                    store.commit(
                        snapshot = snap,
                        write =
                            UpdateWrite.Known(
                                latestMatch = ReleaseMatch(release, release.assets.single()),
                                isUpdateAvailable = true,
                                outcome = UpdateCheckResult(UpdateAvailability.UpdateAvailable, UpdateReason.VERSION_ADVANCED),
                            ),
                        variantReport = VariantReport.Keep,
                        operationId = "op-store-commit",
                    ),
                )
                assertTrue(store.setIncludePreReleases(app.packageName, true))
                store.setSkippedReleaseTag(app.packageName, "2.0.0")
                store.clearStoredUpdateState(app.packageName)
                store.delete(app.packageName)

                val commitWrite = reporter.events.filterIsInstance<DbWriteOutcome>().single { it.operationId == "op-store-commit" }
                assertEquals(false, commitWrite.updateFlagBefore)
                assertEquals(true, commitWrite.updateFlagAfter)
                assertEquals(true, commitWrite.fenceAdvanced)

                val writeKinds =
                    reporter.events
                        .filterIsInstance<DbWriteOutcome>()
                        .map { it.writeKind }
                        .toSet()
                assertTrue("saveInstalledApp" in writeKinds)
                assertTrue("includePreReleases" in writeKinds)
                assertTrue("skippedReleaseTag" in writeKinds)
                assertTrue("clearStoredUpdateState" in writeKinds)
                assertTrue("deleteInstalledApp" in writeKinds)

                val applyKinds =
                    reporter.events
                        .filterIsInstance<UpdateApplyOutcome>()
                        .map { it.applyKind }
                        .toSet()
                assertTrue("includePreReleases" in applyKinds)
                assertTrue("skippedReleaseTag" in applyKinds)
                assertTrue("clearStoredUpdateState" in applyKinds)
            } finally {
                db.close()
            }
        }

    @Test
    fun update_gateway_reports_window_regression_guard_outcome() =
        runBlocking<Unit> {
            val reporter = RecordingDiagnosticReporter()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val db = inMemoryDatabase()
            try {
                val store = UpdateStore(db, reporter = reporter)
                val ingress = SourceObservationIngress(invalidIdFetcher(), null, FakeMonotonicClock(), scope, reporter = reporter)
                val knownApp =
                    testApp(packageName = "com.example.gw", installed = "2.0.0").copy(
                        latestVersion = "3.0.0",
                        latestReleaseId = 300L,
                        latestReleasePublishedAt = "2026-12-20T00:00:00Z",
                        isUpdateAvailable = true,
                    )
                store.saveInstalledApp(knownApp)
                val olderBatch =
                    assertNotNull(
                        ingress.admitMemoryReleases(
                            releases = listOf(testRelease(id = 250L, tag = "2.5.0", publishedAt = "2026-12-01T00:00:00Z")),
                            sourceProfile = SourceContractProfile.komiBackend(),
                            observedAtMonotonicMs = 1L,
                        ),
                    )
                val gateway =
                    UpdateGateway(
                        localProbePort = LocalProbePort(FakePackageMonitor(testPackageInfo()), FakeDigestVerifier(null)),
                        installer = StubInstaller,
                        store = store,
                        logger = KermitLogger.withTag("UpdateGateway"),
                        reporter = reporter,
                    )
                val gwSnap = assertNotNull(store.snapshot(knownApp.packageName))
                val gwResult = gateway.check(gwSnap, olderBatch, recordUnmatched = true, operationId = "op-gw-regress")
                assertEquals(UpdateAvailability.UpdateAvailable, gwResult.availability)
                assertTrue(
                    reporter.events.filterIsInstance<UpdatePortOutcome>().any {
                        it.port == "gateway" &&
                            it.outcome == "regressedIgnored" &&
                            it.reasonCode == "windowRegressed" &&
                            it.operationId == "op-gw-regress"
                    },
                )
            } finally {
                scope.cancel()
                db.close()
            }
        }

    private suspend fun withTempTweaks(block: suspend (TweaksRepositoryImpl) -> Unit) {
        val dir = createTempDirectory("komi-tweaks-extra").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val ksafe = KSafe(fileName = "ghs_prefs_test", baseDir = dir)
        val dataStore =
            PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { File(dir, "legacy.preferences_pb") },
            )
        try {
            block(TweaksRepositoryImpl(ksafe = ksafe, legacyDataStore = dataStore))
        } finally {
            scope.cancel()
            ksafe.close()
            dir.deleteRecursively()
        }
    }

    private class InMemorySink : DiagnosticSink {
        private val builder = StringBuilder()

        override suspend fun append(
            record: String,
            maxBytes: Long,
        ) {
            builder.append(record).append('\n')
        }

        override suspend fun read(): String = builder.toString()

        override suspend fun usedBytes(): Long = builder.length.toLong()

        override suspend fun trim(maxBytes: Long) = Unit

        override suspend fun clear() {
            builder.clear()
        }
    }

    private object StubInstaller : Installer {
        override suspend fun isSupported(extOrMime: String): Boolean = true

        override suspend fun ensurePermissionsOrThrow(extOrMime: String) = Unit

        override suspend fun install(
            filePath: String,
            extOrMime: String,
            allowUserActionPrompt: Boolean,
        ): InstallOutcome = InstallOutcome.COMPLETED

        override fun uninstall(packageName: String) = Unit

        override fun isAssetInstallable(assetName: String): Boolean = assetName.endsWith(".apk", ignoreCase = true)

        override fun choosePrimaryAsset(assets: List<GithubAsset>): GithubAsset? = assets.firstOrNull()

        override fun detectSystemArchitecture(): SystemArchitecture = SystemArchitecture.AARCH64

        override fun isObtainiumInstalled(): Boolean = false

        override fun openInObtainium(
            repoOwner: String,
            repoName: String,
            onOpenInstaller: () -> Unit,
        ) = Unit

        override fun isAppManagerInstalled(): Boolean = false

        override fun openInAppManager(
            filePath: String,
            onOpenInstaller: () -> Unit,
        ) = Unit

        override fun getApkInfoExtractor(): InstallerInfoExtractor =
            object : InstallerInfoExtractor {
                override suspend fun extractPackageInfo(filePath: String) = null
            }

        override fun openApp(packageName: String): Boolean = false

        override fun openWithExternalInstaller(filePath: String) = Unit
    }
}

private fun invalidIdFetcher(): UpdateWindowFetcher =
    object : UpdateWindowFetcher {
        override suspend fun fetchRawWindowWithCallbacks(
            target: RepoWindowTarget,
            context: NetworkAttemptContext,
            onHostSelected: (String) -> Unit,
            onWait: (TaskWaitReason) -> Unit,
            onGranted: () -> Unit,
            beforeNetwork: suspend () -> Boolean,
        ): WindowFetchResult =
            WindowFetchResult.Releases(
                releases = listOf(testRelease(id = 0L, tag = "1.0.0", publishedAt = "2026-01-01T00:00:00Z")),
                sourceKind = SourceKind.GITHUB_DIRECT,
            )
    }

private fun failingPackageMonitor(): PackageMonitor =
    object : PackageMonitor {
        override suspend fun isPackageInstalled(packageName: String): Boolean = false

        override suspend fun getInstalledPackageInfo(packageName: String): SystemPackageInfo? =
            throw IOException("cannot read /data/app/x.apk")

        override suspend fun getAllInstalledPackageNames(): Set<String> = emptySet()

        override suspend fun getAllInstalledApps(): List<DeviceApp> = emptyList()

        override fun canEnumerateInstalledPackages(): Boolean = true
    }

private fun driftingPackageMonitor(): PackageMonitor {
    val calls = AtomicInteger(0)
    return object : PackageMonitor {
        override suspend fun isPackageInstalled(packageName: String): Boolean = true

        override suspend fun getInstalledPackageInfo(packageName: String): SystemPackageInfo =
            if (calls.incrementAndGet() == 1) {
                testPackageInfo(versionCode = 100L, apkPath = "/data/app/base.apk")
                    .copy(lastUpdateTime = 1_000L, apkSizeBytes = 1024L)
            } else {
                testPackageInfo(versionCode = 200L, apkPath = "/data/app/base.apk")
                    .copy(lastUpdateTime = 2_000L, apkSizeBytes = 1024L)
            }

        override suspend fun getAllInstalledPackageNames(): Set<String> = setOf("com.example.app")

        override suspend fun getAllInstalledApps(): List<DeviceApp> = emptyList()

        override fun canEnumerateInstalledPackages(): Boolean = true
    }
}

private fun failingDigestVerifier(): DigestVerifier =
    object : DigestVerifier {
        override suspend fun verify(
            filePath: String,
            expectedDigest: String,
        ): String? = null

        override suspend fun computeSha256(filePath: String): String = throw IOException("apk unreadable")
    }

private fun sampleProbeRequest(): LocalProbeRequest {
    val targetAsset =
        AssetCandidate(
            id = 1L,
            name = "app.apk",
            contentType = "application/vnd.android.package-archive",
            downloadUrl = "https://example.test/app.apk",
            downloadSize = 1024L,
            downloadDigest = "sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            artifactSize = 1024L,
            artifactDigest = "sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            createdAt = null,
            updatedAt = null,
            uploader = null,
            downloadCount = 0L,
            versionCode = null,
            signingFingerprint = null,
        )
    val targetRelease =
        ReleaseCandidate(
            id = 1L,
            tagName = "1.0.0",
            name = "1.0.0",
            author = null,
            description = null,
            isPrerelease = false,
            isEffectivelyPreRelease = false,
            effectivePublishedAt = "2026-01-01T00:00:00Z",
            effectivePublishedAtEpochMs = 1_767_225_600_000L,
            assets = listOf(targetAsset),
            tarballUrl = "",
            zipballUrl = "",
            htmlUrl = "",
        )
    return LocalProbeRequest(targetRelease, targetAsset, listOf(targetRelease))
}

private fun acceptAllMatcher(): AssetPlatformMatcher =
    object : AssetPlatformMatcher {
        override fun isInstallable(assetName: String): Boolean = true

        override fun choosePrimary(candidates: List<AssetCandidate>): AssetCandidate? = candidates.firstOrNull()
    }
