package zed.rainxch.details.data.system

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import zed.rainxch.core.domain.logging.KomiStoreLogger
import zed.rainxch.core.domain.model.account.github.GithubRepoSummary
import zed.rainxch.core.domain.model.account.github.GithubUser
import zed.rainxch.core.domain.model.apk.ApkPackageInfo
import zed.rainxch.core.domain.model.installation.DeviceApp
import zed.rainxch.core.domain.model.installation.InstallSource
import zed.rainxch.core.domain.model.installation.InstalledApp
import zed.rainxch.core.domain.model.installation.SystemPackageInfo
import zed.rainxch.core.domain.model.system.SystemArchitecture
import zed.rainxch.core.domain.repository.FavouritesRepository
import zed.rainxch.core.domain.repository.InstalledAppsRepository
import zed.rainxch.core.domain.repository.TweaksRepository
import zed.rainxch.core.domain.system.InstallOutcome
import zed.rainxch.core.domain.system.Installer
import zed.rainxch.core.domain.system.InstallerInfoExtractor
import zed.rainxch.core.domain.system.PackageMonitor
import zed.rainxch.details.domain.model.SaveInstalledAppParams
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InstallationManagerCrossRepoTest {
    private val digestUpstream = "sha256:${"a".repeat(64)}"
    private val digestFork = "sha256:${"b".repeat(64)}"

    @Test
    fun staging_cross_repo_prerelease_reparents_row_clears_old_variant_and_enables_prereleases() =
        runBlocking {
            val existing =
                upstreamInstalledApp(
                    preferredVariant = "foss",
                    includePreReleases = false,
                )
            val savedRows = mutableMapOf(existing.packageName to existing)
            val manager = createManager(savedRows)

            val saved =
                assertNotNull(
                    manager.saveNewInstalledApp(
                        SaveInstalledAppParams(
                            repo = forkRepo(),
                            apkInfo = sampleApkInfo(),
                            assetName = "komi-store-fork.apk",
                            assetUrl = "https://github.com/illumiat/komi-store/releases/download/testbuild/komi-store-fork.apk",
                            assetSize = 4_096L,
                            releaseTag = "testbuild-all-prs-20261229",
                            releaseId = 500L,
                            assetId = 501L,
                            assetDigest = digestFork,
                            releasePublishedAt = "2026-12-29T00:00:00Z",
                            isPendingInstall = true,
                            isFavourite = false,
                            siblingAssetCount = 1,
                            pickedAssetIndex = 0,
                            pendingInstallFilePath = "/tmp/fork.apk",
                            startedAt = 10_000L,
                            isPreRelease = true,
                        ),
                    ),
                )

            assertEquals(FORK_REPO_ID, saved.repoId)
            assertEquals("illumiat", saved.repoOwner)
            assertTrue(saved.includePreReleases)
            assertNull(saved.installedReleaseId)
            assertNull(saved.installedAssetId)
            assertNull(saved.preferredAssetVariant)
            assertEquals(digestUpstream, saved.installedAssetDigest)
            assertEquals(500L, saved.pendingInstallReleaseId)
            assertEquals(501L, saved.pendingInstallAssetId)
            assertEquals(digestFork, saved.pendingInstallAssetDigest)
        }

    @Test
    fun non_pending_cross_repo_save_preserves_existing_prerelease_opt_in() =
        runBlocking {
            val existing =
                upstreamInstalledApp(
                    preferredVariant = null,
                    includePreReleases = true,
                )
            val savedRows = mutableMapOf(existing.packageName to existing)
            val manager = createManager(savedRows)

            val saved =
                assertNotNull(
                    manager.saveNewInstalledApp(
                        SaveInstalledAppParams(
                            repo = forkRepo(),
                            apkInfo = sampleApkInfo(),
                            assetName = "komi-store-fork.apk",
                            assetUrl = "https://github.com/illumiat/komi-store/releases/download/v2/komi-store-fork.apk",
                            assetSize = 4_096L,
                            releaseTag = "v2.0.0",
                            releaseId = 600L,
                            assetId = 601L,
                            assetDigest = digestFork,
                            releasePublishedAt = "2026-12-29T00:00:00Z",
                            isPendingInstall = false,
                            isFavourite = false,
                            siblingAssetCount = 1,
                            pickedAssetIndex = 0,
                            isPreRelease = false,
                        ),
                    ),
                )

            assertEquals(FORK_REPO_ID, saved.repoId)
            assertTrue(saved.includePreReleases)
            assertEquals("v2.0.0", saved.installedVersion)
            assertEquals(600L, saved.installedReleaseId)
        }

    private fun createManager(savedRows: MutableMap<String, InstalledApp>): InstallationManagerImpl {
        val installedRepo =
            object : InstalledAppsRepository by proxyStub(InstalledAppsRepository::class.java) {
                override suspend fun getAppByPackage(packageName: String): InstalledApp? = savedRows[packageName]

                override suspend fun saveInstalledApp(app: InstalledApp) {
                    savedRows[app.packageName] = app
                }
            }
        val tweaksRepo =
            object : TweaksRepository by proxyStub(TweaksRepository::class.java) {
                override fun getIncludePreReleases(): Flow<Boolean> = flowOf(false)
            }
        val monitor =
            object : PackageMonitor {
                override suspend fun isPackageInstalled(packageName: String): Boolean = true

                override suspend fun getInstalledPackageInfo(packageName: String): SystemPackageInfo =
                    SystemPackageInfo(
                        packageName = packageName,
                        versionName = "1.9.4",
                        versionCode = 23L,
                        isInstalled = true,
                        signingFingerprint = "SIGN_A",
                        lastUpdateTime = 11_000L,
                    )

                override suspend fun getAllInstalledPackageNames(): Set<String> = setOf(PKG)

                override suspend fun getAllInstalledApps(): List<DeviceApp> = emptyList()

                override fun canEnumerateInstalledPackages(): Boolean = true
            }
        return InstallationManagerImpl(
            installer = FakeInstaller,
            installedAppsRepository = installedRepo,
            favouritesRepository = proxyStub(FavouritesRepository::class.java),
            tweaksRepository = tweaksRepo,
            packageMonitor = monitor,
            logger = NoOpLogger,
        )
    }

    private fun upstreamInstalledApp(
        preferredVariant: String?,
        includePreReleases: Boolean,
    ) = InstalledApp(
        packageName = PKG,
        repoId = UPSTREAM_REPO_ID,
        repoName = "komi-store",
        repoOwner = "komi-store",
        repoOwnerAvatarUrl = "",
        repoDescription = "Upstream",
        primaryLanguage = "Kotlin",
        repoUrl = "https://github.com/komi-store/komi-store",
        installedVersion = "v1.9.4",
        installedAssetName = "komi-foss.apk",
        installedAssetUrl = "https://example.invalid/komi-foss.apk",
        installedReleaseId = 900_000L,
        installedAssetId = 900_001L,
        installedAssetDigest = digestUpstream,
        latestVersion = "v1.9.5",
        latestAssetName = "komi-foss.apk",
        latestAssetUrl = "https://example.invalid/komi-foss-new.apk",
        latestAssetSize = 4_096L,
        appName = "Komi Store",
        installSource = InstallSource.THIS_APP,
        installedAt = 1_000L,
        lastCheckedAt = 2_000L,
        lastUpdatedAt = 2_000L,
        isUpdateAvailable = true,
        systemArchitecture = "AARCH64",
        fileExtension = "apk",
        installedVersionName = "1.9.4",
        installedVersionCode = 23L,
        signingFingerprint = "SIGN_A",
        preferredAssetVariant = preferredVariant,
        includePreReleases = includePreReleases,
        boundAt = 1_500L,
    )

    private fun forkRepo() =
        GithubRepoSummary(
            id = FORK_REPO_ID,
            name = "komi-store",
            fullName = "illumiat/komi-store",
            owner = GithubUser(id = 2L, login = "illumiat", avatarUrl = "", htmlUrl = ""),
            description = "Fork repo",
            defaultBranch = "main",
            htmlUrl = "https://github.com/illumiat/komi-store",
            stargazersCount = 1,
            forksCount = 0,
            language = "Kotlin",
            topics = emptyList(),
            releasesUrl = "",
            updatedAt = "2026-12-29T00:00:00Z",
        )

    private fun sampleApkInfo() =
        ApkPackageInfo(
            packageName = PKG,
            versionName = "1.9.4",
            versionCode = 23L,
            appName = "Komi Store",
            signingFingerprint = "SIGN_A",
        )

    private fun <T> proxyStub(clazz: Class<T>): T =
        clazz.cast(
            Proxy.newProxyInstance(clazz.classLoader, arrayOf(clazz)) { _, method, _ ->
                when (method.returnType) {
                    Boolean::class.javaPrimitiveType -> false
                    Int::class.javaPrimitiveType -> 0
                    Long::class.javaPrimitiveType -> 0L
                    Flow::class.java -> flowOf<Any>()
                    else -> null
                }
            },
        )

    private object FakeInstaller : Installer {
        override suspend fun isSupported(extOrMime: String): Boolean = true

        override suspend fun ensurePermissionsOrThrow(extOrMime: String) = Unit

        override suspend fun install(
            filePath: String,
            extOrMime: String,
            allowUserActionPrompt: Boolean,
        ): InstallOutcome = InstallOutcome.COMPLETED

        override fun uninstall(packageName: String) = Unit

        override fun isAssetInstallable(assetName: String): Boolean = assetName.endsWith(".apk")

        override fun choosePrimaryAsset(assets: List<zed.rainxch.core.domain.model.account.github.GithubAsset>) = assets.firstOrNull()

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

    private object NoOpLogger : KomiStoreLogger {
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

    private companion object {
        const val PKG = "zed.rainxch.githubstore"
        const val UPSTREAM_REPO_ID = 1_101_281_251L
        const val FORK_REPO_ID = 2_000_000_001L
    }
}
