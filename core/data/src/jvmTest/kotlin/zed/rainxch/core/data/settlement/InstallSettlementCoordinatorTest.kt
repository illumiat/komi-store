package zed.rainxch.core.data.settlement

import kotlinx.coroutines.runBlocking
import zed.rainxch.core.data.local.db.DatabaseTestFixtures.inMemoryDatabase
import zed.rainxch.core.data.repository.testApp
import zed.rainxch.core.data.update.UpdateStore
import zed.rainxch.core.domain.logging.KomiStoreLogger
import zed.rainxch.core.domain.model.installation.DeviceApp
import zed.rainxch.core.domain.model.installation.SystemPackageInfo
import zed.rainxch.core.domain.network.DigestVerifier
import zed.rainxch.core.domain.settlement.ReconcileOutcome
import zed.rainxch.core.domain.system.PackageMonitor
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
