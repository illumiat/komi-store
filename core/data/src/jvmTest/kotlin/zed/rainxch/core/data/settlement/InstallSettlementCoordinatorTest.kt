package zed.rainxch.core.data.settlement

import kotlinx.coroutines.runBlocking
import zed.rainxch.core.data.local.db.DatabaseTestFixtures.inMemoryDatabase
import zed.rainxch.core.data.mappers.toDomain
import zed.rainxch.core.data.mappers.toEntity
import zed.rainxch.core.data.repository.testApp
import zed.rainxch.core.data.update.UpdateStore
import zed.rainxch.core.domain.logging.KomiStoreLogger
import zed.rainxch.core.domain.model.installation.DeviceApp
import zed.rainxch.core.domain.model.installation.SystemPackageInfo
import zed.rainxch.core.domain.model.installation.reparentIfRepoChanged
import zed.rainxch.core.domain.model.installation.stageInstall
import zed.rainxch.core.domain.network.DigestVerifier
import zed.rainxch.core.domain.settlement.ExternalChangeReconcileOutcome
import zed.rainxch.core.domain.settlement.ReconcileOutcome
import zed.rainxch.core.domain.system.PackageMonitor
import zed.rainxch.core.domain.update.AssetCandidate
import zed.rainxch.core.domain.update.AssetPlatformMatcher
import zed.rainxch.core.domain.update.InstallBindingState
import zed.rainxch.core.domain.update.ObservationBatch
import zed.rainxch.core.domain.update.ReleaseCandidate
import zed.rainxch.core.domain.update.ScopeNarrower
import zed.rainxch.core.domain.update.SourceContractProfile
import zed.rainxch.core.domain.update.UpdateAdvisory
import zed.rainxch.core.domain.update.UpdateArbiter
import zed.rainxch.core.domain.update.UpdateEvaluationInput
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InstallSettlementCoordinatorTest {
    private val digestOld = "sha256:${"5".repeat(64)}"

    private fun sha256Of(bytes: ByteArray): String {
        val hex = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        return "sha256:$hex"
    }

    private fun tornRealDeviceRow(parkedPath: String) =
        testApp(packageName = PKG, installed = "testbuild-old", installedCode = 23L).copy(
            installedVersionName = "1.9.4",
            installedReleaseId = null,
            installedAssetId = null,
            installedAssetDigest = null,
            boundAt = 5_000L,
            latestVersion = "testbuild-all-prs-20261226",
            latestVersionCode = 23L,
            latestReleaseId = 100L,
            latestAssetId = 900L,
            latestAssetDigest = digestOld,
            isUpdateAvailable = true,
            isPendingInstall = true,
            pendingInstallVersion = "testbuild-all-prs-20261226",
            pendingInstallVersionCode = 23L,
            pendingInstallReleaseId = 100L,
            pendingInstallAssetId = 900L,
            pendingInstallAssetDigest = digestOld,
            pendingInstallStartedAt = null,
            pendingInstallFilePath = parkedPath,
        )

    @Test
    fun real_device_torn_row_heals_from_disk_apk_bytes_and_clears_stale_pending_file() =
        runBlocking {
            val tmpDir = Files.createTempDirectory("settlement-heal").toFile()
            val db = inMemoryDatabase()
            try {
                val apkBytes = ByteArray(1024) { (it % 251).toByte() }
                val expectedSha = sha256Of(apkBytes)
                val installedApk = File(tmpDir, "base.apk").apply { writeBytes(apkBytes) }
                val parkedApk = File(tmpDir, "parked.apk").apply { writeBytes(apkBytes) }
                db.installedAppDao.insertApp(tornRealDeviceRow(parkedApk.absolutePath))

                val sysInfo =
                    SystemPackageInfo(
                        packageName = PKG,
                        versionName = "1.9.4",
                        versionCode = 23L,
                        isInstalled = true,
                        signingFingerprint = "SIGN_A",
                        lastUpdateTime = 5_000L,
                        apkPath = installedApk.absolutePath,
                        apkSizeBytes = installedApk.length(),
                    )
                val coordinator =
                    InstallSettlementCoordinator(
                        installedAppsDao = db.installedAppDao,
                        packageMonitor = SinglePackageMonitor(sysInfo),
                        digestVerifier = RealSha256Verifier(),
                        updateStore = UpdateStore(db),
                        logger = NoOpSettlementLogger,
                        historyDao = db.updateHistoryDao,
                        nowMsProvider = { 6_000L },
                    )

                val settled = assertIs<ReconcileOutcome.Settled>(coordinator.reconcile(PKG))
                assertEquals(expectedSha, settled.verdict.provenDigest)

                val row = db.installedAppDao.getAppByPackage(PKG)!!
                assertFalse(row.isPendingInstall)
                assertFalse(row.isUpdateAvailable)
                assertEquals("testbuild-all-prs-20261226", row.installedVersion)
                assertEquals(expectedSha, row.installedAssetDigest)
                assertEquals(expectedSha, row.latestAssetDigest)
                assertNull(row.pendingInstallFilePath)
                assertFalse(parkedApk.exists())
            } finally {
                db.close()
                tmpDir.deleteRecursively()
            }
        }

    @Test
    fun size_mismatch_without_external_change_skips_sha256_hashing_and_keeps_waiting() =
        runBlocking {
            val tmpDir = Files.createTempDirectory("settlement-size").toFile()
            val db = inMemoryDatabase()
            try {
                val installedApk = File(tmpDir, "base.apk").apply { writeBytes(ByteArray(512) { 1 }) }
                val parkedApk = File(tmpDir, "parked.apk").apply { writeBytes(ByteArray(1024) { 2 }) }
                val hashCalls = AtomicInteger(0)

                db.installedAppDao.insertApp(
                    testApp(packageName = PKG, installed = "v1", installedCode = 23L).copy(
                        installedVersionName = "1.9.4",
                        boundAt = 1_000L,
                        isPendingInstall = true,
                        pendingInstallVersion = "v2",
                        pendingInstallVersionCode = 23L,
                        pendingInstallFilePath = parkedApk.absolutePath,
                    ),
                )

                val sysInfo =
                    SystemPackageInfo(
                        packageName = PKG,
                        versionName = "1.9.4",
                        versionCode = 23L,
                        isInstalled = true,
                        signingFingerprint = "SIGN_A",
                        lastUpdateTime = 1_000L,
                        apkPath = installedApk.absolutePath,
                        apkSizeBytes = installedApk.length(),
                    )
                val coordinator =
                    InstallSettlementCoordinator(
                        installedAppsDao = db.installedAppDao,
                        packageMonitor = SinglePackageMonitor(sysInfo),
                        digestVerifier = CountingSha256Verifier(hashCalls),
                        updateStore = UpdateStore(db),
                        logger = NoOpSettlementLogger,
                        nowMsProvider = { 2_000L },
                    )

                assertEquals(ReconcileOutcome.StillWaiting, coordinator.reconcile(PKG))
                assertEquals(0, hashCalls.get(), "O(1) size pre-filter must skip streaming SHA-256")
                assertTrue(parkedApk.exists())
            } finally {
                db.close()
                tmpDir.deleteRecursively()
            }
        }

    @Test
    fun orphan_survived_file_pointer_only_retries_delete_without_reentering_judge_or_breaking_binding() =
        runBlocking {
            val tmpDir = Files.createTempDirectory("settlement-orphan").toFile()
            val db = inMemoryDatabase()
            try {
                val leftoverFile = File(tmpDir, "survived.apk").apply { writeBytes(ByteArray(256) { 7 }) }
                val hashCalls = AtomicInteger(0)

                db.installedAppDao.insertApp(
                    testApp(packageName = PKG, installed = "v2.0.0", installedCode = 200L).copy(
                        installedReleaseId = 500L,
                        installedAssetId = 600L,
                        installedAssetDigest = digestOld,
                        boundAt = 1_000L,
                        isPendingInstall = false,
                        pendingInstallFilePath = leftoverFile.absolutePath,
                    ),
                )

                val sysInfo =
                    SystemPackageInfo(
                        packageName = PKG,
                        versionName = "2.0.0",
                        versionCode = 200L,
                        isInstalled = true,
                        signingFingerprint = "SIGN_A",
                        lastUpdateTime = 9_999L,
                    )
                val coordinator =
                    InstallSettlementCoordinator(
                        installedAppsDao = db.installedAppDao,
                        packageMonitor = SinglePackageMonitor(sysInfo),
                        digestVerifier = CountingSha256Verifier(hashCalls),
                        updateStore = UpdateStore(db),
                        logger = NoOpSettlementLogger,
                        nowMsProvider = { 10_000L },
                    )

                assertEquals(ReconcileOutcome.NoPendingInstall, coordinator.reconcile(PKG))
                assertEquals(0, hashCalls.get())
                assertFalse(leftoverFile.exists())
                val row = db.installedAppDao.getAppByPackage(PKG)!!
                assertNull(row.pendingInstallFilePath)
                assertEquals(500L, row.installedReleaseId)
                assertEquals(600L, row.installedAssetId)
                assertEquals(digestOld, row.installedAssetDigest)
            } finally {
                db.close()
                tmpDir.deleteRecursively()
            }
        }

    @Test
    fun same_version_code_newer_timestamp_with_identical_apk_bytes_preserves_binding_and_advances_bound_at() =
        runBlocking {
            val tmpDir = Files.createTempDirectory("settlement-ext-preserve").toFile()
            val db = inMemoryDatabase()
            try {
                val apkBytes = ByteArray(1024) { (it * 7 % 251).toByte() }
                val expectedSha = sha256Of(apkBytes)
                val installedApk = File(tmpDir, "base.apk").apply { writeBytes(apkBytes) }

                db.installedAppDao.insertApp(
                    testApp(packageName = PKG, installed = "testbuild-all-prs-20261229", installedCode = 23L).copy(
                        installedVersionName = "1.9.4",
                        installedReleaseId = 700L,
                        installedAssetId = 701L,
                        installedAssetDigest = expectedSha,
                        boundAt = 5_000L,
                        isPendingInstall = false,
                        isUpdateAvailable = false,
                    ),
                )

                val sysInfo =
                    SystemPackageInfo(
                        packageName = PKG,
                        versionName = "1.9.4",
                        versionCode = 23L,
                        isInstalled = true,
                        signingFingerprint = "SIGN_A",
                        lastUpdateTime = 5_450L,
                        apkPath = installedApk.absolutePath,
                        apkSizeBytes = installedApk.length(),
                    )
                val coordinator =
                    InstallSettlementCoordinator(
                        installedAppsDao = db.installedAppDao,
                        packageMonitor = SinglePackageMonitor(sysInfo),
                        digestVerifier = RealSha256Verifier(),
                        updateStore = UpdateStore(db),
                        logger = NoOpSettlementLogger,
                        nowMsProvider = { 6_000L },
                    )

                val outcome = coordinator.reconcileExternalPackageChange(PKG, sysInfo)
                assertEquals(ExternalChangeReconcileOutcome.BindingPreservedTimestampAdvanced, outcome)

                val row = db.installedAppDao.getAppByPackage(PKG)!!
                assertEquals("testbuild-all-prs-20261229", row.installedVersion)
                assertEquals(700L, row.installedReleaseId)
                assertEquals(701L, row.installedAssetId)
                assertEquals(expectedSha, row.installedAssetDigest)
                assertEquals(5_450L, row.boundAt)
                assertFalse(row.isUpdateAvailable)
            } finally {
                db.close()
                tmpDir.deleteRecursively()
            }
        }

    @Test
    fun same_version_code_with_changed_apk_bytes_rebinds_as_local_digest_only() =
        runBlocking {
            val tmpDir = Files.createTempDirectory("settlement-ext-rebind").toFile()
            val db = inMemoryDatabase()
            try {
                val oldSha = sha256Of(ByteArray(1024) { 1 })
                val newBytes = ByteArray(1024) { 9 }
                val newSha = sha256Of(newBytes)
                val installedApk = File(tmpDir, "base.apk").apply { writeBytes(newBytes) }

                db.installedAppDao.insertApp(
                    testApp(packageName = PKG, installed = "testbuild-old", installedCode = 23L).copy(
                        installedVersionName = "1.9.4",
                        installedReleaseId = 700L,
                        installedAssetId = 701L,
                        installedAssetDigest = oldSha,
                        boundAt = 5_000L,
                        isPendingInstall = false,
                        isUpdateAvailable = false,
                    ),
                )

                val sysInfo =
                    SystemPackageInfo(
                        packageName = PKG,
                        versionName = "1.9.4",
                        versionCode = 23L,
                        isInstalled = true,
                        signingFingerprint = "SIGN_A",
                        lastUpdateTime = 5_800L,
                        apkPath = installedApk.absolutePath,
                        apkSizeBytes = installedApk.length(),
                    )
                val coordinator =
                    InstallSettlementCoordinator(
                        installedAppsDao = db.installedAppDao,
                        packageMonitor = SinglePackageMonitor(sysInfo),
                        digestVerifier = RealSha256Verifier(),
                        updateStore = UpdateStore(db),
                        logger = NoOpSettlementLogger,
                        nowMsProvider = { 6_000L },
                    )

                val outcome = coordinator.reconcileExternalPackageChange(PKG, sysInfo)
                assertEquals(ExternalChangeReconcileOutcome.ReboundAsExternal, outcome)

                val row = db.installedAppDao.getAppByPackage(PKG)!!
                assertNull(row.installedReleaseId)
                assertNull(row.installedAssetId)
                assertEquals(newSha, row.installedAssetDigest)
                assertEquals(5_800L, row.boundAt)
            } finally {
                db.close()
                tmpDir.deleteRecursively()
            }
        }

    @Test
    fun concurrent_pending_stage_during_external_hash_probe_aborts_write_via_toctou_fence() =
        runBlocking {
            val tmpDir = Files.createTempDirectory("settlement-ext-toctou").toFile()
            val db = inMemoryDatabase()
            try {
                val oldSha = sha256Of(ByteArray(512) { 2 })
                val newBytes = ByteArray(512) { 4 }
                val installedApk = File(tmpDir, "base.apk").apply { writeBytes(newBytes) }

                db.installedAppDao.insertApp(
                    testApp(packageName = PKG, installed = "v1.0.0", installedCode = 23L).copy(
                        installedVersionName = "1.9.4",
                        installedReleaseId = 700L,
                        installedAssetId = 701L,
                        installedAssetDigest = oldSha,
                        boundAt = 5_000L,
                        isPendingInstall = false,
                    ),
                )

                val sysInfo =
                    SystemPackageInfo(
                        packageName = PKG,
                        versionName = "1.9.4",
                        versionCode = 23L,
                        isInstalled = true,
                        signingFingerprint = "SIGN_A",
                        lastUpdateTime = 5_900L,
                        apkPath = installedApk.absolutePath,
                        apkSizeBytes = installedApk.length(),
                    )
                val racingVerifier =
                    object : DigestVerifier {
                        override suspend fun computeSha256(filePath: String): String {
                            val current = db.installedAppDao.getAppByPackage(PKG)!!
                            db.installedAppDao.updateApp(
                                current.copy(
                                    isPendingInstall = true,
                                    pendingInstallVersion = "vNext",
                                    pendingInstallReleaseId = 999L,
                                    pendingInstallFilePath = "/tmp/next.apk",
                                ),
                            )
                            return RealSha256Verifier().computeSha256(filePath)
                        }

                        override suspend fun verify(
                            filePath: String,
                            expectedDigest: String,
                        ): String? = null
                    }
                val coordinator =
                    InstallSettlementCoordinator(
                        installedAppsDao = db.installedAppDao,
                        packageMonitor = SinglePackageMonitor(sysInfo),
                        digestVerifier = racingVerifier,
                        updateStore = UpdateStore(db),
                        logger = NoOpSettlementLogger,
                        nowMsProvider = { 6_000L },
                    )

                val outcome = coordinator.reconcileExternalPackageChange(PKG, sysInfo)
                assertEquals(ExternalChangeReconcileOutcome.SkippedPendingOrMissing, outcome)

                val row = db.installedAppDao.getAppByPackage(PKG)!!
                assertTrue(row.isPendingInstall)
                assertEquals("vNext", row.pendingInstallVersion)
                assertEquals(999L, row.pendingInstallReleaseId)
                assertEquals(oldSha, row.installedAssetDigest)
            } finally {
                db.close()
                tmpDir.deleteRecursively()
            }
        }

    @Test
    fun cross_repo_reparent_settles_fork_prerelease_and_clears_old_variant() =
        runBlocking {
            val tmpDir = Files.createTempDirectory("settlement-cross-repo").toFile()
            val db = inMemoryDatabase()
            try {
                val upstreamSha = sha256Of(ByteArray(768) { 3 })
                val forkBytes = ByteArray(1024) { 6 }
                val forkSha = sha256Of(forkBytes)
                val installedApk = File(tmpDir, "base.apk").apply { writeBytes(forkBytes) }
                val parkedApk = File(tmpDir, "fork-testbuild.apk").apply { writeBytes(forkBytes) }
                val reparented = reparentUpstreamRowToFork(upstreamSha)

                assertEquals(2_000_000_001L, reparented.repoId)
                assertNull(reparented.installedReleaseId)
                assertNull(reparented.installedAssetId)
                assertNull(reparented.preferredAssetVariant)
                assertEquals(upstreamSha, reparented.installedAssetDigest)

                db.installedAppDao.insertApp(stageForkPendingEntity(reparented, forkSha, parkedApk.absolutePath))

                val sysInfo =
                    SystemPackageInfo(
                        packageName = PKG,
                        versionName = "1.9.4",
                        versionCode = 23L,
                        isInstalled = true,
                        signingFingerprint = "SIGN_A",
                        lastUpdateTime = 6_100L,
                        apkPath = installedApk.absolutePath,
                        apkSizeBytes = installedApk.length(),
                    )
                val coordinator =
                    InstallSettlementCoordinator(
                        installedAppsDao = db.installedAppDao,
                        packageMonitor = SinglePackageMonitor(sysInfo),
                        digestVerifier = RealSha256Verifier(),
                        updateStore = UpdateStore(db),
                        logger = NoOpSettlementLogger,
                        nowMsProvider = { 6_200L },
                    )

                assertIs<ReconcileOutcome.Settled>(coordinator.reconcile(PKG, sysInfo))
                val settledRow = db.installedAppDao.getAppByPackage(PKG)!!
                assertEquals(2_000_000_001L, settledRow.repoId)
                assertTrue(settledRow.includePreReleases)
                assertEquals("testbuild-all-prs-20261229", settledRow.installedVersion)
                assertEquals(500L, settledRow.installedReleaseId)
                assertEquals(501L, settledRow.installedAssetId)
                assertEquals(forkSha, settledRow.installedAssetDigest)
                assertFalse(settledRow.isPendingInstall)
                assertFalse(settledRow.isUpdateAvailable)
            } finally {
                db.close()
                tmpDir.deleteRecursively()
            }
        }

    private fun stageForkPendingEntity(
        reparented: zed.rainxch.core.domain.model.installation.InstalledApp,
        forkSha: String,
        parkedApkPath: String,
    ) = reparented
        .stageInstall(
            releaseId = 500L,
            assetId = 501L,
            assetDigest = forkSha,
            releasePublishedAt = "2026-12-29T00:00:00Z",
            startedAt = 6_000L,
            pendingInstallVersionCode = 23L,
        ).copy(
            pendingInstallFilePath = parkedApkPath,
            pendingInstallVersion = "testbuild-all-prs-20261229",
            pendingInstallAssetName = "komi-store-fork.apk",
            includePreReleases = true,
        ).toEntity()

    @Test
    fun abandoned_cross_repo_reparent_falls_back_to_local_digest_only_without_local_ahead_advisory() {
        val upstreamSha = sha256Of(ByteArray(768) { 3 })
        val forkSha = sha256Of(ByteArray(1024) { 6 })
        val reparented = reparentUpstreamRowToFork(upstreamSha)
        val abandonedInput =
            UpdateEvaluationInput(
                app = reparented.copy(includePreReleases = true),
                binding = InstallBindingState.LocalDigestOnly(localDigest = upstreamSha),
                systemVersionCode = 23L,
                systemLastUpdateTimeMs = 5_000L,
                canReadInstalledFile = false,
            )
        val forkRelease =
            ReleaseCandidate(
                id = 500L,
                tagName = "testbuild-all-prs-20261229",
                name = "Testbuild",
                description = null,
                isPrerelease = true,
                isEffectivelyPreRelease = true,
                effectivePublishedAt = "2026-12-29T00:00:00Z",
                effectivePublishedAtEpochMs = 1_798_502_400_000L,
                assets =
                    listOf(
                        AssetCandidate(
                            id = 501L,
                            name = "komi-store-fork.apk",
                            contentType = "application/vnd.android.package-archive",
                            downloadUrl = "https://example.invalid/fork.apk",
                            downloadSize = 1024L,
                            downloadDigest = forkSha,
                            artifactSize = 1024L,
                            artifactDigest = forkSha,
                        ),
                    ),
            )
        val batch =
            ObservationBatch(
                batchId = "fork-abandoned",
                observedAtMonotonicMs = 1L,
                sourceProfile = SourceContractProfile.githubDirect(),
                releases = listOf(forkRelease),
            )
        val matcher =
            object : AssetPlatformMatcher {
                override fun isInstallable(assetName: String): Boolean = assetName.endsWith(".apk")

                override fun choosePrimary(candidates: List<AssetCandidate>): AssetCandidate? = candidates.firstOrNull()
            }
        val narrowed = ScopeNarrower.narrow(batch, abandonedInput, matcher)
        val decision = assertIs<zed.rainxch.core.domain.update.ArbiterDecision.Final>(UpdateArbiter.decide(narrowed, abandonedInput))
        assertTrue(decision.result.advisory != UpdateAdvisory.LOCAL_AHEAD_OF_REMOTE)
    }

    private fun reparentUpstreamRowToFork(upstreamSha: String) =
        testApp(packageName = PKG, installed = "v1.9.4", installedCode = 23L)
            .copy(
                repoId = 1_101_281_251L,
                repoOwner = "komi-store",
                repoName = "komi-store",
                installedVersionName = "1.9.4",
                installedReleaseId = 900_000L,
                installedAssetId = 900_001L,
                installedAssetDigest = upstreamSha,
                preferredAssetVariant = "foss",
                includePreReleases = false,
                boundAt = 5_000L,
            ).toDomain()
            .reparentIfRepoChanged(
                targetRepoId = 2_000_000_001L,
                targetRepoName = "komi-store",
                targetRepoOwner = "illumiat",
                targetRepoOwnerAvatarUrl = "",
                targetRepoDescription = "Fork",
                targetPrimaryLanguage = "Kotlin",
                targetRepoUrl = "https://github.com/illumiat/komi-store",
                targetSourceHost = null,
            )

    private companion object {
        const val PKG = "zed.rainxch.githubstore"
    }
}

private class SinglePackageMonitor(
    private val info: SystemPackageInfo?,
) : PackageMonitor {
    override suspend fun isPackageInstalled(packageName: String): Boolean = info?.packageName == packageName

    override suspend fun getInstalledPackageInfo(packageName: String): SystemPackageInfo? = info?.takeIf { it.packageName == packageName }

    override suspend fun getAllInstalledPackageNames(): Set<String> = info?.let { setOf(it.packageName) } ?: emptySet()

    override suspend fun getAllInstalledApps(): List<DeviceApp> = emptyList()

    override fun canEnumerateInstalledPackages(): Boolean = true
}

private class RealSha256Verifier : DigestVerifier {
    override suspend fun computeSha256(filePath: String): String {
        val bytes = File(filePath).readBytes()
        return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }

    override suspend fun verify(
        filePath: String,
        expectedDigest: String,
    ): String? = null
}

private class CountingSha256Verifier(
    private val counter: AtomicInteger,
) : DigestVerifier {
    override suspend fun computeSha256(filePath: String): String {
        counter.incrementAndGet()
        return RealSha256Verifier().computeSha256(filePath)
    }

    override suspend fun verify(
        filePath: String,
        expectedDigest: String,
    ): String? = null
}

private object NoOpSettlementLogger : KomiStoreLogger {
    override fun debug(message: String) = Unit

    override fun info(message: String) = Unit

    override fun warn(
        message: String,
        throwable: Throwable?,
    ) = Unit

    override fun error(
        message: String,
        throwable: Throwable?,
    ) = Unit
}
