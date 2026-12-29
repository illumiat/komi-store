package zed.rainxch.details.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.CreationExtras
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import zed.rainxch.core.domain.helpers.BrowserHelper
import zed.rainxch.core.domain.helpers.ShareManager
import zed.rainxch.core.domain.logging.KomiStoreLogger
import zed.rainxch.core.domain.model.account.github.GithubAsset
import zed.rainxch.core.domain.model.account.github.GithubRelease
import zed.rainxch.core.domain.model.account.github.GithubRepoSummary
import zed.rainxch.core.domain.model.account.github.GithubUser
import zed.rainxch.core.domain.model.account.github.GithubUserProfile
import zed.rainxch.core.domain.model.installation.DeviceApp
import zed.rainxch.core.domain.model.installation.InstallSource
import zed.rainxch.core.domain.model.installation.InstalledApp
import zed.rainxch.core.domain.model.installation.SystemPackageInfo
import zed.rainxch.core.domain.model.system.Platform
import zed.rainxch.core.domain.model.system.SystemArchitecture
import zed.rainxch.core.domain.network.DigestVerifier
import zed.rainxch.core.domain.repository.ExternalImportRepository
import zed.rainxch.core.domain.repository.FavouritesRepository
import zed.rainxch.core.domain.repository.InstalledAppsRepository
import zed.rainxch.core.domain.repository.ReviewsRepository
import zed.rainxch.core.domain.repository.SeenReposRepository
import zed.rainxch.core.domain.repository.StarredRepository
import zed.rainxch.core.domain.repository.TweaksRepository
import zed.rainxch.core.domain.repository.UserSessionRepository
import zed.rainxch.core.domain.scheduling.WriteSubmissionRunner
import zed.rainxch.core.domain.system.ApkInspector
import zed.rainxch.core.domain.system.DownloadOrchestrator
import zed.rainxch.core.domain.system.Installer
import zed.rainxch.core.domain.system.PackageMonitor
import zed.rainxch.core.domain.system.SystemInstallSerializer
import zed.rainxch.core.domain.translation.TranslationRepository
import zed.rainxch.core.domain.translation.TranslationResult
import zed.rainxch.core.domain.use_cases.SyncInstalledAppsUseCase
import zed.rainxch.details.domain.model.CachedReleases
import zed.rainxch.details.domain.model.RepoStats
import zed.rainxch.details.domain.repository.DetailsRepository
import zed.rainxch.details.domain.repository.LanguageCode
import zed.rainxch.details.domain.repository.ReadmeContent
import zed.rainxch.details.domain.repository.ReadmePath
import zed.rainxch.details.domain.system.AttestationVerifier
import zed.rainxch.details.domain.system.InstallationManager
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.reflect.KClass
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DetailsOrphanForkClaimTest {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterTest
    fun tearDown() {
        appScope.cancel()
    }

    @Test
    fun opening_fork_repo_claims_self_registered_orphan_via_size_gate_and_sha256() =
        runBlocking {
            val forkDigest = "sha256:${"9".repeat(64)}"
            val forkSize = 71_000_000L
            val forkRelease = sampleForkRelease(id = 500L, assetId = 501L, size = forkSize, digest = forkDigest)
            val rowsFlow =
                MutableStateFlow(
                    listOf(
                        orphanRow(packageName = "com.example.other", repoId = 77_777L, repoOwner = "other"),
                        orphanRow(packageName = SELF_PKG, repoId = SELF_REPO_ID, repoOwner = "komi-store"),
                    ),
                )
            val checkedReleases = CopyOnWriteArrayList<String>()
            val hashedPaths = CopyOnWriteArrayList<String>()
            val (vm, store) =
                buildFixture(
                    forkRelease = forkRelease,
                    rowsFlow = rowsFlow,
                    checkedReleases = checkedReleases,
                    sysInfos = orphanSystemInfos(forkSize),
                    verifier = recordingVerifier(forkDigest, hashedPaths),
                )
            val collectJob = launch { vm.state.collect {} }
            try {
                withTimeout(5_000L) {
                    while (vm.state.value.installedApp
                            ?.repoId != FORK_REPO_ID
                    ) {
                        delay(15L)
                    }
                }
                assertEquals(listOf("/data/app/self/base.apk"), hashedPaths)
                assertEquals(listOf(SELF_PKG), checkedReleases)
                val claimed = vm.state.value.installedApp!!
                assertEquals(SELF_PKG, claimed.packageName)
                assertEquals(FORK_REPO_ID, claimed.repoId)
                assertTrue(claimed.includePreReleases)
                assertEquals(forkDigest, claimed.installedAssetDigest)
                assertEquals(FORK_TAG, claimed.installedVersion)
                assertFalse(claimed.isUpdateAvailable)
            } finally {
                collectJob.cancel()
                store.clear()
            }
        }

    private fun orphanSystemInfos(forkSize: Long): Map<String, SystemPackageInfo> =
        mapOf(
            SELF_PKG to
                SystemPackageInfo(
                    packageName = SELF_PKG,
                    versionName = "1.9.4",
                    versionCode = 23L,
                    isInstalled = true,
                    signingFingerprint = "SIGN_A",
                    lastUpdateTime = 5_000L,
                    apkPath = "/data/app/self/base.apk",
                    apkSizeBytes = forkSize,
                ),
            "com.example.other" to
                SystemPackageInfo(
                    packageName = "com.example.other",
                    versionName = "1.0.0",
                    versionCode = 1L,
                    isInstalled = true,
                    signingFingerprint = "SIGN_B",
                    lastUpdateTime = 4_000L,
                    apkPath = "/data/app/other/base.apk",
                    apkSizeBytes = 12_345L,
                ),
        )

    @Test
    fun opening_fork_repo_with_unbound_same_repo_row_triggers_initial_library_sync() =
        runBlocking {
            val forkDigest = "sha256:${"8".repeat(64)}"
            val forkRelease = sampleForkRelease(id = 510L, assetId = 511L, size = 4_096L, digest = forkDigest)
            val rowsFlow =
                MutableStateFlow(
                    listOf(orphanRow(packageName = SELF_PKG, repoId = FORK_REPO_ID, repoOwner = "illumiat")),
                )
            val checkedReleases = CopyOnWriteArrayList<String>()
            val (vm, store) =
                buildFixture(
                    forkRelease = forkRelease,
                    rowsFlow = rowsFlow,
                    checkedReleases = checkedReleases,
                    sysInfos = emptyMap(),
                    verifier = null,
                )
            val collectJob = launch { vm.state.collect {} }
            try {
                withTimeout(5_000L) {
                    while (vm.state.value.installedApp
                            ?.installedReleaseId != 510L
                    ) {
                        delay(15L)
                    }
                }
                assertEquals(listOf(SELF_PKG), checkedReleases)
                assertEquals(
                    FORK_TAG,
                    vm.state.value.installedApp
                        ?.installedVersion,
                )
                assertFalse(
                    vm.state.value.installedApp
                        ?.isUpdateAvailable == true,
                )
            } finally {
                collectJob.cancel()
                store.clear()
            }
        }

    private fun buildFixture(
        forkRelease: GithubRelease,
        rowsFlow: MutableStateFlow<List<InstalledApp>>,
        checkedReleases: CopyOnWriteArrayList<String>,
        sysInfos: Map<String, SystemPackageInfo>,
        verifier: DigestVerifier?,
    ): Pair<DetailsViewModel, ViewModelStore> {
        val installedRepo = createInstalledRepo(forkRelease, rowsFlow, checkedReleases)
        val packageMonitor = createPackageMonitor(sysInfos)
        val vm =
            DetailsViewModel(
                repositoryId = FORK_REPO_ID,
                ownerParam = "illumiat",
                repoParam = "komi-store",
                sourceHostParam = null,
                detailsRepository = createDetailsRepo(forkRelease),
                installer = createInstaller(),
                platform = Platform.ANDROID,
                helper = proxyStub(BrowserHelper::class.java),
                shareManager = proxyStub(ShareManager::class.java),
                installedAppsRepository = installedRepo,
                favouritesRepository = proxyStub(FavouritesRepository::class.java),
                starredRepository = proxyStub(StarredRepository::class.java),
                packageMonitor = packageMonitor,
                syncInstalledAppsUseCase = SyncInstalledAppsUseCase(packageMonitor, installedRepo, Platform.ANDROID, NoOpLogger),
                translationRepository = NoOpTranslationRepo,
                logger = NoOpLogger,
                isComingFromUpdate = false,
                tweaksRepository = createTweaksRepo(),
                seenReposRepository = proxyStub(SeenReposRepository::class.java),
                installationManager = proxyStub(InstallationManager::class.java),
                attestationVerifier = proxyStub(AttestationVerifier::class.java),
                downloadOrchestrator = proxyStub(DownloadOrchestrator::class.java),
                externalImportRepository = proxyStub(ExternalImportRepository::class.java),
                apkInspector = proxyStub(ApkInspector::class.java),
                systemInstallSerializer = proxyStub(SystemInstallSerializer::class.java),
                userSessionRepository = createSessionRepo(),
                reviewsRepository = proxyStub(ReviewsRepository::class.java),
                appScope = appScope,
                writeSubmissionRunner = WriteSubmissionRunner(scope = appScope),
                digestVerifier = verifier,
            )
        val store = ViewModelStore()
        ViewModelProvider
            .create(
                store = store,
                factory =
                    object : ViewModelProvider.Factory {
                        @Suppress("UNCHECKED_CAST")
                        override fun <T : ViewModel> create(
                            modelClass: KClass<T>,
                            extras: CreationExtras,
                        ): T = vm as T
                    },
            )[DetailsViewModel::class]
        return vm to store
    }

    private fun createInstalledRepo(
        forkRelease: GithubRelease,
        rowsFlow: MutableStateFlow<List<InstalledApp>>,
        checkedReleases: CopyOnWriteArrayList<String>,
    ): InstalledAppsRepository =
        object : InstalledAppsRepository by proxyStub(InstalledAppsRepository::class.java) {
            override fun getAllInstalledApps(): Flow<List<InstalledApp>> = rowsFlow

            override fun getAppsByRepoIdAsFlow(repoId: Long): Flow<List<InstalledApp>> =
                rowsFlow.map { list -> list.filter { it.repoId == repoId } }

            override suspend fun getAppsByRepoId(repoId: Long): List<InstalledApp> = rowsFlow.value.filter { it.repoId == repoId }

            override suspend fun getAppByPackage(packageName: String): InstalledApp? =
                rowsFlow.value.firstOrNull { it.packageName == packageName }

            override suspend fun updateApp(app: InstalledApp) {
                rowsFlow.value =
                    rowsFlow.value.map { existing ->
                        if (existing.packageName == app.packageName) app else existing
                    }
            }

            override suspend fun checkForUpdatesWithReleases(
                packageName: String,
                releases: List<GithubRelease>,
            ): Boolean {
                checkedReleases += packageName
                val asset = forkRelease.assets.first()
                rowsFlow.value =
                    rowsFlow.value.map { existing ->
                        if (existing.packageName == packageName) {
                            existing.copy(
                                installedVersion = forkRelease.tagName,
                                installedReleaseId = forkRelease.id,
                                installedAssetId = asset.id,
                                installedAssetDigest = existing.installedAssetDigest ?: asset.digest,
                                latestVersion = forkRelease.tagName,
                                includePreReleases = true,
                                isUpdateAvailable = false,
                            )
                        } else {
                            existing
                        }
                    }
                return false
            }
        }

    private fun createPackageMonitor(sysInfos: Map<String, SystemPackageInfo>): PackageMonitor =
        object : PackageMonitor {
            override suspend fun isPackageInstalled(packageName: String): Boolean = packageName in sysInfos

            override suspend fun getInstalledPackageInfo(packageName: String): SystemPackageInfo? = sysInfos[packageName]

            override suspend fun getAllInstalledPackageNames(): Set<String> = sysInfos.keys

            override suspend fun getAllInstalledApps(): List<DeviceApp> = emptyList()

            override fun canEnumerateInstalledPackages(): Boolean = true
        }

    private fun createDetailsRepo(forkRelease: GithubRelease): DetailsRepository =
        object : DetailsRepository {
            override suspend fun getRepositoryById(id: Long) = forkRepo()

            override suspend fun getRepositoryByOwnerAndName(
                owner: String,
                name: String,
                sourceHost: String?,
            ) = forkRepo()

            override suspend fun refreshRepository(
                owner: String,
                name: String,
            ) = forkRepo()

            override suspend fun getLatestPublishedRelease(
                owner: String,
                repo: String,
                defaultBranch: String,
                sourceHost: String?,
            ) = forkRelease

            override suspend fun getAllReleases(
                owner: String,
                repo: String,
                defaultBranch: String,
                sourceHost: String?,
                bypassCache: Boolean,
                allowStale: Boolean,
                preferDirectSource: Boolean,
            ) = listOf(forkRelease)

            override suspend fun getCachedReleases(
                owner: String,
                repo: String,
                sourceHost: String?,
            ): CachedReleases? = null

            override suspend fun getReadme(
                owner: String,
                repo: String,
                defaultBranch: String,
                sourceHost: String?,
            ): Triple<ReadmeContent, LanguageCode?, ReadmePath>? = null

            override suspend fun getRepoStats(
                owner: String,
                repo: String,
                sourceHost: String?,
            ) = RepoStats(stars = 1, forks = 0, openIssues = 0)

            override suspend fun getUserProfile(username: String) =
                GithubUserProfile(
                    id = 2L,
                    login = username,
                    name = username,
                    avatarUrl = "",
                    htmlUrl = "",
                    bio = null,
                    followers = 0,
                    following = 0,
                    publicRepos = 1,
                    location = null,
                    company = null,
                    blog = null,
                    twitterUsername = null,
                )

            override suspend fun checkAttestations(
                owner: String,
                repo: String,
                sha256Digest: String,
            ): Boolean = false

            override suspend fun fetchRawMarkdown(url: String): String? = null
        }

    private fun createInstaller(): Installer =
        Proxy.newProxyInstance(
            Installer::class.java.classLoader,
            arrayOf(Installer::class.java),
        ) { _, method, args ->
            when (method.name) {
                "detectSystemArchitecture" -> SystemArchitecture.AARCH64
                "isAssetInstallable" -> (args?.firstOrNull() as? String)?.endsWith(".apk") == true
                "choosePrimaryAsset" -> (args?.firstOrNull() as? List<*>)?.firstOrNull()
                "isObtainiumInstalled", "isAppManagerInstalled" -> false
                else -> null
            }
        } as Installer

    private fun createTweaksRepo(): TweaksRepository =
        object : TweaksRepository by proxyStub(TweaksRepository::class.java) {
            override fun getAutoTranslateEnabled(): Flow<Boolean> = flowOf(false)

            override fun getShowAllPlatforms(): Flow<Boolean> = flowOf(false)

            override fun getDetailAutoLoadSections(): Flow<Boolean> = flowOf(true)

            override fun getApkInspectCoachmarkShown(): Flow<Boolean> = flowOf(true)

            override fun getChannelChipCoachmarkShown(): Flow<Boolean> = flowOf(true)
        }

    private fun createSessionRepo(): UserSessionRepository =
        object : UserSessionRepository by proxyStub(UserSessionRepository::class.java) {
            override fun isUserLoggedIn(): Flow<Boolean> = flowOf(true)

            override suspend fun isCurrentlyUserLoggedIn(): Boolean = true
        }

    private fun recordingVerifier(
        digest: String,
        hashedPaths: CopyOnWriteArrayList<String>,
    ): DigestVerifier =
        object : DigestVerifier {
            override suspend fun computeSha256(filePath: String): String {
                hashedPaths += filePath
                return digest.removePrefix("sha256:")
            }

            override suspend fun verify(
                filePath: String,
                expectedDigest: String,
            ): String? = null
        }

    private fun sampleForkRelease(
        id: Long,
        assetId: Long,
        size: Long,
        digest: String,
    ) = GithubRelease(
        id = id,
        tagName = FORK_TAG,
        name = "Fork Testbuild",
        author = GithubUser(id = 2L, login = "illumiat", avatarUrl = "", htmlUrl = ""),
        publishedAt = "2026-12-29T00:00:00Z",
        description = "Fork build",
        assets =
            listOf(
                GithubAsset(
                    id = assetId,
                    name = "Komi-Store-arm64.apk",
                    contentType = "application/vnd.android.package-archive",
                    size = size,
                    downloadUrl = "https://example.invalid/Komi-Store-arm64.apk",
                    uploader = GithubUser(id = 2L, login = "illumiat", avatarUrl = "", htmlUrl = ""),
                    digest = digest,
                ),
            ),
        tarballUrl = "",
        zipballUrl = "",
        htmlUrl = "https://github.com/illumiat/komi-store/releases/tag/$FORK_TAG",
        isPrerelease = true,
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

    private fun orphanRow(
        packageName: String,
        repoId: Long,
        repoOwner: String,
    ) = InstalledApp(
        packageName = packageName,
        repoId = repoId,
        repoName = "komi-store",
        repoOwner = repoOwner,
        repoOwnerAvatarUrl = "",
        repoDescription = null,
        primaryLanguage = "Kotlin",
        repoUrl = "https://github.com/$repoOwner/komi-store",
        installedVersion = "1.9.4",
        installedAssetName = null,
        installedAssetUrl = null,
        installedReleaseId = null,
        installedAssetId = null,
        installedAssetDigest = null,
        latestVersion = null,
        latestAssetName = null,
        latestAssetUrl = null,
        latestAssetSize = null,
        appName = "Komi Store",
        installSource = InstallSource.THIS_APP,
        installedAt = 1_000L,
        lastCheckedAt = 0L,
        lastUpdatedAt = 1_000L,
        isUpdateAvailable = false,
        systemArchitecture = "AARCH64",
        fileExtension = "apk",
        installedVersionName = "1.9.4",
        installedVersionCode = 23L,
        signingFingerprint = "SIGN_A",
        includePreReleases = false,
        boundAt = 5_000L,
    )

    private fun <T> proxyStub(clazz: Class<T>): T =
        clazz.cast(
            Proxy.newProxyInstance(clazz.classLoader, arrayOf(clazz)) { _, method, _ ->
                when (method.returnType) {
                    Boolean::class.javaPrimitiveType -> false
                    Int::class.javaPrimitiveType -> 0
                    Long::class.javaPrimitiveType -> 0L
                    Flow::class.java -> emptyFlow<Any>()
                    else -> null
                }
            },
        )

    private object NoOpTranslationRepo : TranslationRepository {
        override suspend fun translate(
            text: String,
            targetLanguage: String,
            sourceLanguage: String,
        ) = TranslationResult(text, "en")

        override fun getDeviceLanguageCode(): String = "en"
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
        const val SELF_PKG = "zed.rainxch.githubstore"
        const val SELF_REPO_ID = 1_101_281_251L
        const val FORK_REPO_ID = 2_000_000_001L
        const val FORK_TAG = "testbuild-all-prs-20261229"
    }
}
