package zed.rainxch.core.data.update

import kotlinx.coroutines.runBlocking
import zed.rainxch.core.data.local.db.AppDatabase
import zed.rainxch.core.data.local.db.DatabaseTestFixtures.inMemoryDatabase
import zed.rainxch.core.data.repository.FakeDigestVerifier
import zed.rainxch.core.data.repository.FakePackageMonitor
import zed.rainxch.core.data.repository.NoopLogger
import zed.rainxch.core.data.repository.testApp
import zed.rainxch.core.data.repository.testAsset
import zed.rainxch.core.data.repository.testPackageInfo
import zed.rainxch.core.data.repository.testRelease
import zed.rainxch.core.domain.model.account.github.GithubAsset
import zed.rainxch.core.domain.model.system.SystemArchitecture
import zed.rainxch.core.domain.model.update.UpdateAvailability
import zed.rainxch.core.domain.system.InstallOutcome
import zed.rainxch.core.domain.system.Installer
import zed.rainxch.core.domain.system.InstallerInfoExtractor
import zed.rainxch.core.domain.update.IngressGate
import zed.rainxch.core.domain.update.RawWindowInput
import zed.rainxch.core.domain.update.SourceContractProfile
import zed.rainxch.core.domain.update.toRawReleaseEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ForkPreReleaseHashClaimTest {
    @Test
    fun pure_prerelease_single_apk_fork_claims_unbound_install_promotes_channel_and_writes_known() =
        withStore { store, db ->
            val app = unboundSelfRow(installedDigest = null)
            db.installedAppDao.insertApp(app)
            val batch =
                admitReleases(
                    batchId = "pure-prerelease-fork",
                    releases =
                        listOf(
                            singleApkRelease(
                                id = 810L,
                                tag = FORK_TAG,
                                assetId = 811L,
                                digest = DIGEST_CURRENT,
                                publishedAt = "2026-12-29T00:00:00Z",
                                isPrerelease = true,
                            ),
                        ),
                )
            val gateway = testGateway(store = store, apkPath = "/fake/base.apk", verifiedDigest = DIGEST_CURRENT)
            val snapshot = assertNotNull(store.snapshot(app.packageName))

            val result = gateway.check(snapshot, batch, recordUnmatched = true, operationId = "pure-fork")

            assertEquals(UpdateAvailability.UpToDate, result.availability)
            val row = assertNotNull(db.installedAppDao.getAppByPackage(app.packageName))
            assertTrue(row.includePreReleases)
            assertEquals(FORK_TAG, row.installedVersion)
            assertEquals(810L, row.installedReleaseId)
            assertEquals(811L, row.installedAssetId)
            assertEquals(DIGEST_CURRENT, row.installedAssetDigest)
            assertEquals(FORK_TAG, row.latestVersion)
            assertEquals(810L, row.latestReleaseId)
            assertFalse(row.isUpdateAvailable)
        }

    @Test
    fun mixed_stable_and_prerelease_single_apk_fork_claims_local_digest_only_and_renarrows_via_channel_promoted() =
        withStore { store, db ->
            val app = unboundSelfRow(installedDigest = DIGEST_NEXT)
            db.installedAppDao.insertApp(app)
            val batch =
                admitReleases(
                    batchId = "mixed-fork",
                    releases =
                        listOf(
                            singleApkRelease(
                                id = 820L,
                                tag = FORK_TAG,
                                assetId = 821L,
                                digest = DIGEST_NEXT,
                                publishedAt = "2026-12-29T00:00:00Z",
                                isPrerelease = true,
                            ),
                            singleApkRelease(
                                id = 700L,
                                tag = "v1.0.0",
                                assetId = 701L,
                                digest = DIGEST_OLD,
                                publishedAt = "2026-01-01T00:00:00Z",
                                isPrerelease = false,
                            ),
                        ),
                )
            val gateway = testGateway(store = store)
            val snapshot = assertNotNull(store.snapshot(app.packageName))

            val result = gateway.check(snapshot, batch, recordUnmatched = true, operationId = "mixed-fork")

            assertEquals(UpdateAvailability.UpToDate, result.availability)
            val row = assertNotNull(db.installedAppDao.getAppByPackage(app.packageName))
            assertTrue(row.includePreReleases)
            assertEquals(FORK_TAG, row.installedVersion)
            assertEquals(820L, row.installedReleaseId)
            assertEquals(821L, row.installedAssetId)
            assertEquals(DIGEST_NEXT, row.installedAssetDigest)
            assertEquals(FORK_TAG, row.latestVersion)
            assertEquals(820L, row.latestReleaseId)
            assertFalse(row.isUpdateAvailable)
        }

    private fun unboundSelfRow(installedDigest: String?) =
        testApp(installed = "1.9.4", installedCode = 23L).copy(
            installedVersionName = "1.9.4",
            installedReleaseId = null,
            installedAssetId = null,
            installedAssetDigest = installedDigest,
            includePreReleases = false,
            latestVersion = null,
            isUpdateAvailable = false,
        )

    @Suppress("LongParameterList")
    private fun singleApkRelease(
        id: Long,
        tag: String,
        assetId: Long,
        digest: String,
        publishedAt: String,
        isPrerelease: Boolean,
    ) = testRelease(
        id = id,
        tag = tag,
        publishedAt = publishedAt,
        isPrerelease = isPrerelease,
        assets =
            listOf(
                testAsset(
                    id = assetId,
                    tag = tag,
                    name = "Komi-Store-arm64.apk",
                    digest = digest,
                ),
            ),
    ).toRawReleaseEntry()

    private fun admitReleases(
        batchId: String,
        releases: List<zed.rainxch.core.domain.update.RawReleaseEntry>,
    ) = assertNotNull(
        IngressGate.admit(
            RawWindowInput(
                batchId = batchId,
                observedAtMonotonicMs = 1L,
                sourceProfile = SourceContractProfile.githubDirect(),
                rawReleases = releases,
            ),
        ),
    )

    private fun testGateway(
        store: UpdateStore,
        apkPath: String? = null,
        verifiedDigest: String? = null,
    ): UpdateGateway {
        val pkgInfo = if (apkPath != null) testPackageInfo(apkPath = apkPath) else testPackageInfo()
        return UpdateGateway(
            LocalProbePort(FakePackageMonitor(pkgInfo), FakeDigestVerifier(verifiedDigest)),
            FirstApkInstaller,
            store,
            NoopLogger,
        )
    }

    private fun withStore(block: suspend (UpdateStore, AppDatabase) -> Unit) =
        runBlocking {
            val db = inMemoryDatabase()
            try {
                block(UpdateStore(db), db)
            } finally {
                db.close()
            }
        }

    private object FirstApkInstaller : Installer {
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

    private companion object {
        const val FORK_TAG = "testbuild-all-prs-20261229"
        const val DIGEST_OLD = "sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        const val DIGEST_CURRENT = "sha256:cba06b5736faf67e54b07b561eae94395e774c517a7d910a54369e1263ccfbd4"
        const val DIGEST_NEXT = "sha256:61be55a8e2f6b4e172338bddf184d6dbee29c98853e0a0485ecee7f27b9af0b4"
    }
}
