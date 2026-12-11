package zed.rainxch.core.data.services

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import zed.rainxch.core.data.download.AssetSourceRefetcher
import zed.rainxch.core.domain.model.account.github.GithubAsset
import zed.rainxch.core.domain.model.account.github.GithubRelease
import zed.rainxch.core.domain.model.apk.ApkPackageInfo
import zed.rainxch.core.domain.model.installation.DownloadProgress
import zed.rainxch.core.domain.model.installation.InstalledApp
import zed.rainxch.core.domain.model.installation.ParkedInstallDisposal
import zed.rainxch.core.domain.model.smart_detect.MatchingPreview
import zed.rainxch.core.domain.model.system.SystemArchitecture
import zed.rainxch.core.domain.model.update.RefreshedReleaseResult
import zed.rainxch.core.domain.model.update.UpdateAvailability
import zed.rainxch.core.domain.model.update.UpdateCheckResult
import zed.rainxch.core.domain.model.update.UpdateReason
import zed.rainxch.core.domain.network.AssetIdentity
import zed.rainxch.core.domain.network.DigestVerifier
import zed.rainxch.core.domain.network.Downloader
import zed.rainxch.core.domain.repository.InstalledAppsRepository
import zed.rainxch.core.domain.system.DownloadSpec
import zed.rainxch.core.domain.system.DownloadStage
import zed.rainxch.core.domain.system.InstallOutcome
import zed.rainxch.core.domain.system.InstallPolicy
import zed.rainxch.core.domain.system.Installer
import zed.rainxch.core.domain.system.InstallerInfoExtractor
import zed.rainxch.core.domain.system.MultiSourceDownloader
import zed.rainxch.core.domain.system.PendingInstallNotifier
import zed.rainxch.core.domain.system.SystemInstallSerializer
import zed.rainxch.core.domain.utils.ResolvedRelease
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DownloadSlotConcurrencyTest {
    private val tempDir = createTempDirectory("komi-dl-slots").toFile()

    @AfterTest
    fun cleanUp() {
        tempDir.deleteRecursively()
    }

    @Test
    fun no_more_than_three_downloads_run_at_once_under_a_burst_of_enqueues() =
        runBlocking {
            val inFlightPeaks = mutableListOf<Int>()
            val stagePeaks = mutableListOf<Int>()
            val violations = mutableListOf<String>()

            repeat(BURST_ROUNDS) { round ->
                val result = runBurstRound()
                inFlightPeaks += result.peakInFlight
                stagePeaks += result.peakStageDownloading
                if (result.peakInFlight != MAX_CONCURRENT || result.peakStageDownloading != MAX_CONCURRENT) {
                    violations +=
                        "round ${round + 1}: inFlight=${result.peakInFlight}, stage=${result.peakStageDownloading}"
                }
            }

            assertTrue(
                violations.isEmpty(),
                "expected peak concurrency to hit and never exceed $MAX_CONCURRENT; " +
                    "violations=$violations (inFlightPeaks=$inFlightPeaks, stagePeaks=$stagePeaks)",
            )
        }

    @Test
    fun cancelled_and_failing_downloads_release_their_slots_for_following_work() =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            try {
                val files = FakeFileLocations(tempDir)
                val cancelGate = CompletableDeferred<Unit>()
                val cancelEntered = CompletableDeferred<Unit>()
                val barrier = ThreeWayBarrier()
                val multi =
                    SlotRecoveryMultiSourceDownloader(
                        files = files,
                        cancelEntered = cancelEntered,
                        cancelGate = cancelGate,
                        barrier = barrier,
                    )
                val orchestrator =
                    newOrchestrator(
                        scope = scope,
                        downloader = TestDownloader(files),
                        multiSourceDownloader = multi,
                        digestVerifier = FailingForDigestVerifier(BAD_DIGEST),
                    )

                orchestrator.enqueue(spec(packageName = PKG_CANCEL))
                orchestrator.enqueue(spec(packageName = PKG_FAIL))
                orchestrator.enqueue(spec(packageName = PKG_DIGEST, digest = BAD_DIGEST))

                withTimeout(AWAIT_MS) { cancelEntered.await() }
                orchestrator.cancel(PKG_CANCEL)

                awaitStage(orchestrator, PKG_CANCEL, DownloadStage.Paused)
                awaitStage(orchestrator, PKG_FAIL, DownloadStage.Failed)
                awaitStage(orchestrator, PKG_DIGEST, DownloadStage.Failed)

                val followUps = List(MAX_CONCURRENT) { i -> "$PKG_FOLLOWUP_PREFIX$i" }
                followUps.forEach { pkg -> orchestrator.enqueue(spec(packageName = pkg)) }

                withTimeout(AWAIT_MS) { barrier.allEntered.await() }
                assertEquals(MAX_CONCURRENT, barrier.peakInFlight.get())
                followUps.forEach { pkg -> awaitStage(orchestrator, pkg, DownloadStage.AwaitingInstall) }
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun blocked_system_install_does_not_hold_a_download_slot() =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            try {
                val files = FakeFileLocations(tempDir)
                val installGate = CompletableDeferred<Unit>()
                val serializer = BlockingInstallSerializer(expectedBlocked = MAX_CONCURRENT, releaseGate = installGate)
                val barrier = ThreeWayBarrier()
                val multi =
                    InstallPhaseMultiSourceDownloader(
                        files = files,
                        barrierPrefix = PKG_NEXT_PREFIX,
                        barrier = barrier,
                    )
                val orchestrator =
                    newOrchestrator(
                        scope = scope,
                        downloader = TestDownloader(files),
                        multiSourceDownloader = multi,
                        systemInstallSerializer = serializer,
                    )

                val installing = List(MAX_CONCURRENT) { i -> "$PKG_INSTALL_PREFIX$i" }
                installing.forEach { pkg ->
                    orchestrator.enqueue(spec(packageName = pkg, policy = InstallPolicy.AlwaysInstall))
                }
                withTimeout(AWAIT_MS) { serializer.allBlocked.await() }
                installing.forEach { pkg -> awaitStage(orchestrator, pkg, DownloadStage.Installing) }

                val nextBatch = List(MAX_CONCURRENT) { i -> "$PKG_NEXT_PREFIX$i" }
                nextBatch.forEach { pkg ->
                    orchestrator.enqueue(spec(packageName = pkg, policy = InstallPolicy.DeferUntilUserAction))
                }

                // All three downloads must enter concurrently while the three installs remain suspended.
                withTimeout(AWAIT_MS) { barrier.allEntered.await() }
                nextBatch.forEach { pkg -> awaitStage(orchestrator, pkg, DownloadStage.AwaitingInstall) }
                installing.forEach { pkg ->
                    assertEquals(DownloadStage.Installing, orchestrator.downloads.value[pkg]?.stage)
                }

                installGate.complete(Unit)
                installing.forEach { pkg -> awaitStage(orchestrator, pkg, DownloadStage.Completed) }
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun immediate_cancel_after_enqueue_never_misses_unregistered_job() =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            try {
                val files = FakeFileLocations(tempDir)
                val barrier = ThreeWayBarrier()
                val multi = GatedCancelMultiSourceDownloader(files = files, barrier = barrier)
                val orchestrator =
                    newOrchestrator(
                        scope = scope,
                        downloader = TestDownloader(files),
                        multiSourceDownloader = multi,
                    )

                repeat(OBSERVER_CANCEL_ROUNDS) { round ->
                    verifyObserverTriggeredImmediateCancel(scope, orchestrator, multi, "$PKG_RACE_PREFIX$round")
                }
                repeat(DIRECT_CANCEL_ROUNDS) { round ->
                    verifyDirectImmediateCancel(orchestrator, multi, "$PKG_DIRECT_PREFIX$round")
                }

                val survivors = List(MAX_CONCURRENT) { i -> "$PKG_FOLLOWUP_PREFIX$i" }
                survivors.forEach { pkg -> orchestrator.enqueue(spec(packageName = pkg)) }
                withTimeout(AWAIT_MS) { barrier.allEntered.await() }
                survivors.forEach { pkg -> awaitStage(orchestrator, pkg, DownloadStage.AwaitingInstall) }
            } finally {
                scope.cancel()
            }
        }

    private suspend fun verifyObserverTriggeredImmediateCancel(
        scope: CoroutineScope,
        orchestrator: DefaultDownloadOrchestrator,
        multi: GatedCancelMultiSourceDownloader,
        packageName: String,
    ) {
        val releaseGate = CompletableDeferred<Unit>()
        multi.registerGate(packageName, releaseGate)
        val cancelDone = CompletableDeferred<Unit>()
        val observer =
            scope.launch(Dispatchers.Default) {
                orchestrator.downloads.first { packageName in it }
                orchestrator.cancel(packageName)
                cancelDone.complete(Unit)
            }
        val enqueuer =
            scope.launch(Dispatchers.IO) {
                orchestrator.enqueue(spec(packageName = packageName))
            }
        withTimeout(AWAIT_MS) {
            enqueuer.join()
            cancelDone.await()
            observer.join()
        }
        releaseGate.complete(Unit)
        delay(POST_CANCEL_SETTLE_MS)

        assertEquals(
            DownloadStage.Paused,
            orchestrator.downloads.value[packageName]?.stage,
            "observer cancel for $packageName must keep stage Paused",
        )
        assertFalse(
            packageName in multi.completedPackages,
            "cancelled download $packageName must not complete after cancel returns",
        )
    }

    private suspend fun verifyDirectImmediateCancel(
        orchestrator: DefaultDownloadOrchestrator,
        multi: GatedCancelMultiSourceDownloader,
        packageName: String,
    ) {
        val releaseGate = CompletableDeferred<Unit>()
        multi.registerGate(packageName, releaseGate)

        orchestrator.enqueue(spec(packageName = packageName))
        orchestrator.cancel(packageName)

        releaseGate.complete(Unit)
        delay(DIRECT_CANCEL_SETTLE_MS)

        assertEquals(
            DownloadStage.Paused,
            orchestrator.downloads.value[packageName]?.stage,
            "direct cancel for $packageName must keep stage Paused",
        )
        assertFalse(
            packageName in multi.completedPackages,
            "directly cancelled download $packageName must not complete",
        )
    }

    private suspend fun runBurstRound(): BurstPeak {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val peakStage = AtomicInteger(0)
        val multi = PinningMultiSourceDownloader()
        try {
            val orchestrator =
                newOrchestrator(
                    scope = scope,
                    downloader = TestDownloader(FakeFileLocations(tempDir)),
                    multiSourceDownloader = multi,
                )
            val sampler =
                scope.launch(Dispatchers.Default) {
                    orchestrator.downloads.collect { downloads ->
                        val active = downloads.values.count { it.stage == DownloadStage.Downloading }
                        peakStage.updateAndGet { maxOf(it, active) }
                    }
                }

            val startGate = CountDownLatch(1)
            val launchers =
                List(BURST_ENQUEUES) { index ->
                    scope.launch(Dispatchers.IO) {
                        startGate.await(AWAIT_MS, TimeUnit.MILLISECONDS)
                        orchestrator.enqueue(spec(packageName = "$PKG_BURST_PREFIX$index"))
                    }
                }
            startGate.countDown()
            launchers.joinAll()

            withTimeout(AWAIT_MS) {
                multi.threeEntered.await()
                orchestrator.downloads.first { map ->
                    map.values.count { it.stage == DownloadStage.Downloading } >= MAX_CONCURRENT
                }
            }
            delay(BURST_SETTLE_MS)
            sampler.cancelAndJoin()
            return BurstPeak(
                peakInFlight = multi.peakInFlight.get(),
                peakStageDownloading = peakStage.get(),
            )
        } finally {
            scope.cancel()
        }
    }

    private suspend fun awaitStage(
        orchestrator: DefaultDownloadOrchestrator,
        packageName: String,
        expected: DownloadStage,
    ) {
        withTimeout(AWAIT_MS) {
            orchestrator.downloads.first { it[packageName]?.stage == expected }
        }
    }

    private fun newOrchestrator(
        scope: CoroutineScope,
        downloader: Downloader,
        multiSourceDownloader: MultiSourceDownloader,
        digestVerifier: DigestVerifier = PassingDigestVerifier,
        systemInstallSerializer: SystemInstallSerializer = NoopInstallSerializer,
    ): DefaultDownloadOrchestrator =
        DefaultDownloadOrchestrator(
            downloader = downloader,
            multiSourceDownloader = multiSourceDownloader,
            assetSourceRefetcher = NoopAssetSourceRefetcher,
            digestVerifier = digestVerifier,
            installer = CompletingInstaller,
            installedAppsRepository = NoopInstalledAppsRepository,
            pendingInstallNotifier = NoopPendingInstallNotifier,
            appScope = scope,
            systemInstallSerializer = systemInstallSerializer,
            tokenStore = FakeTokenStore(),
        )

    private fun spec(
        packageName: String,
        policy: InstallPolicy = InstallPolicy.DeferUntilUserAction,
        digest: String? = null,
    ): DownloadSpec {
        val safeName = packageName.replace('.', '_')
        return DownloadSpec(
            packageName = packageName,
            repoOwner = "owner",
            repoName = safeName,
            asset =
                GithubAsset(
                    id = 0L,
                    name = "$safeName.apk",
                    contentType = "application/vnd.android.package-archive",
                    size = ASSET_SIZE,
                    downloadUrl = "https://example.invalid/$packageName/$safeName.apk",
                    digest = digest,
                ),
            displayAppName = packageName,
            installPolicy = policy,
            releaseTag = "v1.0.0",
        )
    }

    private data class BurstPeak(
        val peakInFlight: Int,
        val peakStageDownloading: Int,
    )

    private class ThreeWayBarrier {
        val activeInFlight = AtomicInteger(0)
        val peakInFlight = AtomicInteger(0)
        val allEntered = CompletableDeferred<Unit>()

        suspend fun awaitAllThree() {
            val now = activeInFlight.incrementAndGet()
            peakInFlight.updateAndGet { maxOf(it, now) }
            if (now >= MAX_CONCURRENT) {
                allEntered.complete(Unit)
            }
            try {
                allEntered.await()
            } finally {
                activeInFlight.decrementAndGet()
            }
        }
    }

    private class PinningMultiSourceDownloader : MultiSourceDownloader {
        private val activeInFlight = AtomicInteger(0)
        val peakInFlight = AtomicInteger(0)
        val threeEntered = CompletableDeferred<Unit>()
        private val holdGate = CompletableDeferred<Unit>()

        override fun download(
            githubUrl: String,
            suggestedFileName: String?,
            identity: AssetIdentity?,
        ): Flow<DownloadProgress> =
            flow {
                val now = activeInFlight.incrementAndGet()
                peakInFlight.updateAndGet { maxOf(it, now) }
                if (now >= MAX_CONCURRENT) {
                    threeEntered.complete(Unit)
                }
                try {
                    emit(DownloadProgress(bytesDownloaded = 1L, totalBytes = ASSET_SIZE, percent = 1))
                    holdGate.await()
                } finally {
                    activeInFlight.decrementAndGet()
                }
            }
    }

    private class SlotRecoveryMultiSourceDownloader(
        private val files: FileLocationsProvider,
        private val cancelEntered: CompletableDeferred<Unit>,
        private val cancelGate: CompletableDeferred<Unit>,
        private val barrier: ThreeWayBarrier,
    ) : MultiSourceDownloader {
        override fun download(
            githubUrl: String,
            suggestedFileName: String?,
            identity: AssetIdentity?,
        ): Flow<DownloadProgress> =
            flow {
                val fileName = requireNotNull(suggestedFileName)
                when {
                    PKG_CANCEL in githubUrl -> {
                        emit(DownloadProgress(bytesDownloaded = 1L, totalBytes = ASSET_SIZE, percent = 1))
                        cancelEntered.complete(Unit)
                        cancelGate.await()
                    }

                    PKG_FAIL in githubUrl -> {
                        throw IOException("simulated network drop")
                    }

                    PKG_DIGEST in githubUrl -> {
                        writeDummyFile(files, fileName)
                        emit(DownloadProgress(bytesDownloaded = ASSET_SIZE, totalBytes = ASSET_SIZE, percent = FULL_PERCENT))
                    }

                    else -> {
                        barrier.awaitAllThree()
                        writeDummyFile(files, fileName)
                        emit(DownloadProgress(bytesDownloaded = ASSET_SIZE, totalBytes = ASSET_SIZE, percent = FULL_PERCENT))
                    }
                }
            }
    }

    private class InstallPhaseMultiSourceDownloader(
        private val files: FileLocationsProvider,
        private val barrierPrefix: String,
        private val barrier: ThreeWayBarrier,
    ) : MultiSourceDownloader {
        override fun download(
            githubUrl: String,
            suggestedFileName: String?,
            identity: AssetIdentity?,
        ): Flow<DownloadProgress> =
            flow {
                val fileName = requireNotNull(suggestedFileName)
                if (barrierPrefix in githubUrl) {
                    barrier.awaitAllThree()
                }
                writeDummyFile(files, fileName)
                emit(DownloadProgress(bytesDownloaded = ASSET_SIZE, totalBytes = ASSET_SIZE, percent = FULL_PERCENT))
            }
    }

    private class GatedCancelMultiSourceDownloader(
        private val files: FileLocationsProvider,
        private val barrier: ThreeWayBarrier,
    ) : MultiSourceDownloader {
        private val gates = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
        val completedPackages: MutableSet<String> = ConcurrentHashMap.newKeySet()

        fun registerGate(
            packageName: String,
            gate: CompletableDeferred<Unit>,
        ) {
            gates[packageName] = gate
        }

        override fun download(
            githubUrl: String,
            suggestedFileName: String?,
            identity: AssetIdentity?,
        ): Flow<DownloadProgress> =
            flow {
                val fileName = requireNotNull(suggestedFileName)
                val packageName = githubUrl.substringAfter("https://example.invalid/").substringBefore('/')
                if (packageName.startsWith(PKG_FOLLOWUP_PREFIX)) {
                    barrier.awaitAllThree()
                } else {
                    emit(DownloadProgress(bytesDownloaded = 1L, totalBytes = ASSET_SIZE, percent = 1))
                    gates[packageName]?.await()
                }
                writeDummyFile(files, fileName)
                completedPackages += packageName
                emit(DownloadProgress(bytesDownloaded = ASSET_SIZE, totalBytes = ASSET_SIZE, percent = FULL_PERCENT))
            }
    }

    private class TestDownloader(
        private val files: FileLocationsProvider,
    ) : Downloader {
        override fun download(
            url: String,
            suggestedFileName: String?,
            bypassMirror: Boolean,
            identity: AssetIdentity?,
        ): Flow<DownloadProgress> =
            flow {
                val fileName = requireNotNull(suggestedFileName)
                writeDummyFile(files, fileName)
                emit(DownloadProgress(bytesDownloaded = ASSET_SIZE, totalBytes = ASSET_SIZE, percent = FULL_PERCENT))
            }

        override suspend fun saveToFile(
            url: String,
            suggestedFileName: String?,
        ): String = error("unused")

        override suspend fun getDownloadedFilePath(fileName: String): String? =
            File(files.appDownloadsDir(), fileName).takeIf { it.exists() }?.absolutePath

        override suspend fun cancelDownload(fileName: String): Boolean = true

        override suspend fun discardPartial(fileName: String): Boolean = true

        override suspend fun reclaimOrphanedPartials(claimedNames: Set<String>): Int = 0
    }

    private class FailingForDigestVerifier(
        private val badDigest: String,
    ) : DigestVerifier {
        override suspend fun verify(
            filePath: String,
            expectedDigest: String,
        ): String? = if (expectedDigest == badDigest) "expected $badDigest" else null

        override suspend fun computeSha256(filePath: String): String? = null
    }

    private object PassingDigestVerifier : DigestVerifier {
        override suspend fun verify(
            filePath: String,
            expectedDigest: String,
        ): String? = null

        override suspend fun computeSha256(filePath: String): String? = null
    }

    private class BlockingInstallSerializer(
        private val expectedBlocked: Int,
        private val releaseGate: CompletableDeferred<Unit>,
    ) : SystemInstallSerializer {
        private val blockedCount = AtomicInteger(0)
        val allBlocked = CompletableDeferred<Unit>()

        override suspend fun awaitFreeAndMarkPending(
            packageName: String,
            timeoutMs: Long,
        ) {
            if (blockedCount.incrementAndGet() >= expectedBlocked) {
                allBlocked.complete(Unit)
            }
            releaseGate.await()
        }

        override fun markCompleted(packageName: String) = Unit

        override fun onAppResumed() = Unit
    }

    private object NoopInstallSerializer : SystemInstallSerializer {
        override suspend fun awaitFreeAndMarkPending(
            packageName: String,
            timeoutMs: Long,
        ) = Unit

        override fun markCompleted(packageName: String) = Unit

        override fun onAppResumed() = Unit
    }

    private object CompletingInstaller : Installer {
        override suspend fun isSupported(extOrMime: String): Boolean = true

        override suspend fun ensurePermissionsOrThrow(extOrMime: String) = Unit

        override suspend fun install(
            filePath: String,
            extOrMime: String,
        ): InstallOutcome = InstallOutcome.COMPLETED

        override fun uninstall(packageName: String) = Unit

        override fun isAssetInstallable(assetName: String): Boolean = true

        override fun choosePrimaryAsset(assets: List<GithubAsset>): GithubAsset? = null

        override fun detectSystemArchitecture(): SystemArchitecture = SystemArchitecture.UNKNOWN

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

        override fun getApkInfoExtractor(): InstallerInfoExtractor = NoopExtractor

        override fun openApp(packageName: String): Boolean = false

        override fun openWithExternalInstaller(filePath: String) = Unit
    }

    private object NoopExtractor : InstallerInfoExtractor {
        override suspend fun extractPackageInfo(filePath: String): ApkPackageInfo? = null
    }

    private object NoopPendingInstallNotifier : PendingInstallNotifier {
        override fun notifyPending(
            packageName: String,
            repoOwner: String,
            repoName: String,
            appName: String,
            versionTag: String,
        ) = Unit

        override fun clearPending(packageName: String) = Unit
    }

    private object NoopAssetSourceRefetcher : AssetSourceRefetcher {
        override suspend fun refetch(spec: DownloadSpec): DownloadSpec? = null
    }

    private object NoopInstalledAppsRepository : InstalledAppsRepository {
        override suspend fun checkForUpdatesWithReleases(
            packageName: String,
            releases: List<GithubRelease>,
        ): Boolean = false

        override suspend fun checkForUpdatesResult(packageName: String): UpdateCheckResult =
            UpdateCheckResult(UpdateAvailability.UpToDate, UpdateReason.UP_TO_DATE)

        override suspend fun checkForUpdatesWithReleasesResult(
            packageName: String,
            releases: List<GithubRelease>,
        ): UpdateCheckResult = UpdateCheckResult(UpdateAvailability.UpToDate, UpdateReason.UP_TO_DATE)

        override suspend fun recordRefreshedRelease(
            packageName: String,
            release: GithubRelease,
            asset: GithubAsset,
        ): RefreshedReleaseResult = RefreshedReleaseResult.NotTracked

        override suspend fun setDetectAssetRebuildsInRelease(
            packageName: String,
            enabled: Boolean,
        ) = Unit

        override suspend fun resolveTrackedRelease(packageName: String): ResolvedRelease? = null

        override suspend fun setPendingInstallFilePath(
            packageName: String,
            path: String?,
            version: String?,
            assetName: String?,
        ) = Unit

        override suspend fun stageInstall(
            packageName: String,
            path: String,
            version: String?,
            assetName: String?,
            releaseId: Long?,
            assetId: Long?,
            releasePublishedAt: String?,
            assetDigest: String?,
            versionCode: Long?,
        ) = Unit

        override suspend fun discardParkedInstall(
            packageName: String,
            expectedPath: String?,
        ) = ParkedInstallDisposal.Discarded

        override fun getAllInstalledApps(): Flow<List<InstalledApp>> = emptyFlow()

        override fun getAppsWithUpdates(): Flow<List<InstalledApp>> = emptyFlow()

        override fun getUpdateCount(): Flow<Int> = flowOf(0)

        override suspend fun getAppByPackage(packageName: String): InstalledApp? = null

        override suspend fun getAppByRepoId(repoId: Long): InstalledApp? = null

        override fun getAppByRepoIdAsFlow(repoId: Long): Flow<InstalledApp?> = flowOf(null)

        override suspend fun getAppsByRepoId(repoId: Long): List<InstalledApp> = emptyList()

        override fun getAppsByRepoIdAsFlow(repoId: Long): Flow<List<InstalledApp>> = emptyFlow()

        override suspend fun isAppInstalled(repoId: Long): Boolean = false

        override suspend fun saveInstalledApp(app: InstalledApp) = Unit

        override suspend fun deleteInstalledApp(packageName: String) = Unit

        override suspend fun checkForUpdates(packageName: String): Boolean = false

        override suspend fun checkAllForUpdates() = Unit

        override suspend fun updateAppVersion(
            packageName: String,
            newTag: String,
            newReleaseId: Long?,
            newAssetId: Long?,
            newAssetDigest: String?,
            newReleasePublishedAt: String?,
            newAssetName: String?,
            newAssetUrl: String?,
            newVersionName: String,
            newVersionCode: Long,
            signingFingerprint: String?,
            isPendingInstall: Boolean,
        ) = Unit

        override suspend fun clearInstallBinding(packageName: String) = Unit

        override suspend fun updateApp(app: InstalledApp) = Unit

        override suspend fun updateInstalledVersion(
            packageName: String,
            installedVersion: String,
            installedVersionName: String?,
            installedVersionCode: Long,
            isUpdateAvailable: Boolean,
        ) = Unit

        override suspend fun updateSigningFingerprint(
            packageName: String,
            signingFingerprint: String,
        ) = Unit

        override suspend fun updatePendingStatus(
            packageName: String,
            isPending: Boolean,
        ) = Unit

        override suspend fun setIncludePreReleases(
            packageName: String,
            enabled: Boolean,
        ) = Unit

        override suspend fun setUpdateCheckEnabled(
            packageName: String,
            enabled: Boolean,
        ) = Unit

        override suspend fun setAssetFilter(
            packageName: String,
            regex: String?,
            fallbackToOlderReleases: Boolean,
        ) = Unit

        override suspend fun setPreferredVariant(
            packageName: String,
            variant: String?,
            tokens: String?,
            glob: String?,
            pickedIndex: Int?,
            siblingCount: Int?,
        ) = Unit

        override suspend fun clearPreferredVariant(packageName: String) = Unit

        override suspend fun setSkippedReleaseTag(
            packageName: String,
            tag: String?,
        ) = Unit

        override fun getAppsWithSkippedReleaseTag(): Flow<List<InstalledApp>> = emptyFlow()

        override suspend fun previewMatchingAssets(
            owner: String,
            repo: String,
            regex: String?,
            includePreReleases: Boolean,
            fallbackToOlderReleases: Boolean,
        ): MatchingPreview = error("unused")

        override suspend fun <R> executeInTransaction(block: suspend () -> R): R = block()
    }

    private companion object {
        const val MAX_CONCURRENT = 3
        const val BURST_ROUNDS = 20
        const val BURST_ENQUEUES = 12
        const val BURST_SETTLE_MS = 80L
        const val OBSERVER_CANCEL_ROUNDS = 40
        const val DIRECT_CANCEL_ROUNDS = 20
        const val POST_CANCEL_SETTLE_MS = 20L
        const val DIRECT_CANCEL_SETTLE_MS = 10L
        const val AWAIT_MS = 10_000L
        const val ASSET_SIZE = 100L
        const val FULL_PERCENT = 100
        const val PKG_BURST_PREFIX = "pkg.burst."
        const val PKG_CANCEL = "pkg.slot.cancel"
        const val PKG_FAIL = "pkg.slot.fail"
        const val PKG_DIGEST = "pkg.slot.digest"
        const val PKG_FOLLOWUP_PREFIX = "pkg.followup."
        const val PKG_INSTALL_PREFIX = "pkg.install."
        const val PKG_NEXT_PREFIX = "pkg.next."
        const val PKG_RACE_PREFIX = "pkg.race."
        const val PKG_DIRECT_PREFIX = "pkg.direct."
        const val BAD_DIGEST = "sha256:bad"

        fun writeDummyFile(
            files: FileLocationsProvider,
            fileName: String,
        ) {
            File(files.appDownloadsDir(), fileName).writeBytes(ByteArray(ASSET_SIZE.toInt()))
        }
    }
}
