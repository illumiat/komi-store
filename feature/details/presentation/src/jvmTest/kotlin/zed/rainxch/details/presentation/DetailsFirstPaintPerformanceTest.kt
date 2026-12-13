package zed.rainxch.details.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.CreationExtras
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import zed.rainxch.core.domain.cache.RepoSummarySeedCache
import zed.rainxch.core.domain.helpers.BrowserHelper
import zed.rainxch.core.domain.helpers.ShareManager
import zed.rainxch.core.domain.logging.KomiStoreLogger
import zed.rainxch.core.domain.model.account.github.GithubAsset
import zed.rainxch.core.domain.model.account.github.GithubRelease
import zed.rainxch.core.domain.model.account.github.GithubRepoSummary
import zed.rainxch.core.domain.model.account.github.GithubUser
import zed.rainxch.core.domain.model.account.github.GithubUserProfile
import zed.rainxch.core.domain.model.installation.DeviceApp
import zed.rainxch.core.domain.model.installation.InstalledApp
import zed.rainxch.core.domain.model.installation.SystemPackageInfo
import zed.rainxch.core.domain.model.repository.DiscoveryPlatform
import zed.rainxch.core.domain.model.system.Platform
import zed.rainxch.core.domain.model.system.SystemArchitecture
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
import zed.rainxch.core.domain.use_cases.SyncInstalledAppsUseCase
import zed.rainxch.details.domain.model.CachedReleases
import zed.rainxch.details.domain.model.RepoStats
import zed.rainxch.details.domain.model.TranslationResult
import zed.rainxch.details.domain.repository.DetailsRepository
import zed.rainxch.details.domain.repository.LanguageCode
import zed.rainxch.details.domain.repository.ReadmeContent
import zed.rainxch.details.domain.repository.ReadmePath
import zed.rainxch.details.domain.repository.TranslationRepository
import zed.rainxch.details.domain.system.AttestationVerifier
import zed.rainxch.details.domain.system.InstallationManager
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicInteger
import kotlin.reflect.KClass
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DetailsFirstPaintPerformanceTest {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterTest
    fun tearDown() {
        RepoSummarySeedCache.clear()
        appScope.cancel()
    }

    @Test
    fun local_seed_paints_header_instantly_and_cached_releases_clears_loading_on_first_frame() =
        runBlocking {
            val seed = sampleRepo(id = 77L, name = "seeded-app")
            val cachedRelease = sampleRelease(id = 500L, tag = "v5.0.0")
            val remoteRepoGate = CompletableDeferred<GithubRepoSummary>()
            val repo =
                StubDetailsRepo(
                    onPeekLocal = { seed },
                    onGetRepo = { remoteRepoGate.await() },
                    onGetCachedReleases = { CachedReleases(listOf(cachedRelease), cachedAtEpochMs = Long.MAX_VALUE) },
                )
            val (vm, store) = buildVm(repo, repoId = 77L, owner = "acme", name = "seeded-app")
            val collectJob = launch { vm.state.collect {} }
            try {
                val firstFrame =
                    withTimeout(2_000L) {
                        vm.state.first { it.repository?.name == "seeded-app" && !it.isLoading }
                    }
                assertEquals("v5.0.0", firstFrame.selectedRelease?.tagName)
                assertNotNull(firstFrame.primaryAsset)
                assertFalse(firstFrame.areSectionsPending)
            } finally {
                remoteRepoGate.complete(seed)
                collectJob.cancel()
                store.clear()
            }
        }

    @Test
    @Suppress("LongMethod")
    fun parallel_latest_preview_clears_loading_and_defers_remote_secondary_fetches_until_first_paint(): Unit =
        runBlocking {
            val repoGate = CompletableDeferred<GithubRepoSummary>()
            val latestGate = CompletableDeferred<GithubRelease?>()
            val allReleasesGate = CompletableDeferred<List<GithubRelease>>()
            val statsCalls = AtomicInteger(0)
            val profileCalls = AtomicInteger(0)
            val readmeCalls = AtomicInteger(0)
            val latestEntered = CompletableDeferred<Unit>()
            val allReleasesBackgroundFlag = CompletableDeferred<Boolean>()

            val repo =
                StubDetailsRepo(
                    onGetRepo = { repoGate.await() },
                    onGetLatest = {
                        latestEntered.complete(Unit)
                        latestGate.await()
                    },
                    onGetAllReleases = { bg ->
                        allReleasesBackgroundFlag.complete(bg)
                        allReleasesGate.await()
                    },
                    onGetStats = {
                        statsCalls.incrementAndGet()
                        RepoStats(stars = 10, forks = 2, openIssues = 1)
                    },
                    onGetProfile = {
                        profileCalls.incrementAndGet()
                        sampleProfile()
                    },
                    onGetReadme = {
                        readmeCalls.incrementAndGet()
                        Triple("# Hello", "en", "README.md")
                    },
                )
            val (vm, store) = buildVm(repo, repoId = 88L, owner = "acme", name = "fast-app")
            val collectJob = launch { vm.state.collect {} }
            try {
                // /releases/latest launches in parallel with repository summary without waiting for summary RTT.
                withTimeout(2_000L) { latestEntered.await() }
                assertEquals(0, statsCalls.get())
                assertEquals(0, profileCalls.get())
                assertEquals(0, readmeCalls.get())

                repoGate.complete(sampleRepo(id = 88L, name = "fast-app"))
                withTimeout(2_000L) { vm.state.first { it.repository != null } }
                delay(40L)
                // Remote secondary requests stay gated until first-paint preview or releases arrive.
                assertEquals(0, statsCalls.get())
                assertEquals(0, profileCalls.get())
                assertEquals(0, readmeCalls.get())
                assertTrue(withTimeout(2_000L) { allReleasesBackgroundFlag.await() })

                latestGate.complete(sampleRelease(id = 601L, tag = "v6.1.0"))
                val previewPainted =
                    withTimeout(2_000L) {
                        vm.state.first { !it.isLoading && it.selectedRelease?.tagName == "v6.1.0" }
                    }
                assertNotNull(previewPainted.primaryAsset)
                assertTrue(previewPainted.areSectionsPending)

                // Once preview lights up the screen, remote secondary fetches unlock and settle.
                val settledSecondary =
                    withTimeout(2_000L) {
                        vm.state.first { it.stats != null && it.userProfile != null && it.readmeMarkdown == "# Hello" }
                    }
                assertEquals(10, settledSecondary.stats?.stars)
                allReleasesGate.complete(listOf(sampleRelease(id = 601L, tag = "v6.1.0")))
            } finally {
                if (!repoGate.isCompleted) repoGate.complete(sampleRepo(id = 88L, name = "fast-app"))
                if (!latestGate.isCompleted) latestGate.complete(null)
                if (!allReleasesGate.isCompleted) allReleasesGate.complete(emptyList())
                collectJob.cancel()
                store.clear()
            }
        }

    @Test
    fun details_view_mapper_reuses_derived_lists_when_unrelated_fields_change() {
        val mapper = DetailsViewMapper()
        val r1 = sampleRelease(id = 1L, tag = "v1.0.0")
        val r2 = sampleRelease(id = 2L, tag = "v2.0.0")
        val base =
            RawDetailsState(
                repository = sampleRepo(id = 99L, name = "memo-app"),
                allReleases = listOf(r2, r1),
                selectedRelease = r2,
                installableAssets = r2.assets,
                releasePlatforms =
                    persistentMapOf(
                        1L to persistentSetOf(DiscoveryPlatform.Android),
                        2L to persistentSetOf(DiscoveryPlatform.Android),
                    ),
                deviceBuildReleaseIds = persistentSetOf(1L, 2L),
                devicePlatform = DiscoveryPlatform.Android,
            )

        val first = mapper.map(base)
        val afterStarAndProgress =
            mapper.map(
                base.copy(
                    isFavourite = true,
                    isStarred = true,
                    downloadProgressPercent = 42,
                    stats = RepoStats(stars = 123, forks = 4, openIssues = 1),
                ),
            )

        assertSame(first.allReleases, afterStarAndProgress.allReleases)
        assertSame(first.filteredReleases, afterStarAndProgress.filteredReleases)
        assertSame(first.platformReleases, afterStarAndProgress.platformReleases)
        assertSame(first.installableAssets, afterStarAndProgress.installableAssets)
        assertTrue(afterStarAndProgress.isFavourite)
        assertTrue(afterStarAndProgress.isStarred)
        assertEquals(42, afterStarAndProgress.downloadProgressPercent)
    }

    private inner class StubDetailsRepo(
        val onPeekLocal: suspend () -> GithubRepoSummary? = { null },
        val onGetRepo: suspend () -> GithubRepoSummary = { sampleRepo() },
        val onGetLatest: suspend () -> GithubRelease? = { null },
        val onGetCachedReleases: suspend () -> CachedReleases? = { null },
        val onGetAllReleases: suspend (backgroundPriority: Boolean) -> List<GithubRelease> = { emptyList() },
        val onGetReadme: suspend () -> Triple<ReadmeContent, LanguageCode?, ReadmePath>? = { null },
        val onGetStats: suspend () -> RepoStats = { RepoStats(stars = 1, forks = 0, openIssues = 0) },
        val onGetProfile: suspend () -> GithubUserProfile = { sampleProfile() },
    ) : DetailsRepository {
        override suspend fun peekLocalRepository(
            id: Long,
            owner: String?,
            name: String?,
            sourceHost: String?,
        ): GithubRepoSummary? = onPeekLocal()

        override suspend fun getRepositoryById(id: Long): GithubRepoSummary = onGetRepo()

        override suspend fun getRepositoryByOwnerAndName(
            owner: String,
            name: String,
            sourceHost: String?,
        ): GithubRepoSummary = onGetRepo()

        override suspend fun refreshRepository(
            owner: String,
            name: String,
        ): GithubRepoSummary = onGetRepo()

        override suspend fun getLatestPublishedRelease(
            owner: String,
            repo: String,
            defaultBranch: String,
            sourceHost: String?,
        ): GithubRelease? = onGetLatest()

        override suspend fun getAllReleases(
            owner: String,
            repo: String,
            defaultBranch: String,
            sourceHost: String?,
            bypassCache: Boolean,
            allowStale: Boolean,
            preferDirectSource: Boolean,
            backgroundPriority: Boolean,
        ): List<GithubRelease> = onGetAllReleases(backgroundPriority)

        override suspend fun getCachedReleases(
            owner: String,
            repo: String,
            sourceHost: String?,
        ): CachedReleases? = onGetCachedReleases()

        override suspend fun getReadme(
            owner: String,
            repo: String,
            defaultBranch: String,
            sourceHost: String?,
        ): Triple<ReadmeContent, LanguageCode?, ReadmePath>? = onGetReadme()

        override suspend fun getRepoStats(
            owner: String,
            repo: String,
            sourceHost: String?,
        ): RepoStats = onGetStats()

        override suspend fun getUserProfile(username: String): GithubUserProfile = onGetProfile()

        override suspend fun checkAttestations(
            owner: String,
            repo: String,
            sha256Digest: String,
        ): Boolean = false

        override suspend fun fetchRawMarkdown(url: String): String? = null
    }

    @Suppress("LongMethod")
    private fun buildVm(
        detailsRepo: DetailsRepository,
        repoId: Long,
        owner: String,
        name: String,
    ): Pair<DetailsViewModel, ViewModelStore> {
        val tweaksRepo =
            object : TweaksRepository by proxyStub(TweaksRepository::class.java) {
                override fun getAutoTranslateEnabled(): Flow<Boolean> = flowOf(false)

                override fun getShowAllPlatforms(): Flow<Boolean> = flowOf(false)

                override fun getDetailAutoLoadSections(): Flow<Boolean> = flowOf(true)

                override fun getApkInspectCoachmarkShown(): Flow<Boolean> = flowOf(true)

                override fun getChannelChipCoachmarkShown(): Flow<Boolean> = flowOf(true)
            }
        val installedRepo =
            object : InstalledAppsRepository by proxyStub(InstalledAppsRepository::class.java) {
                override fun getAppsByRepoIdAsFlow(repoId: Long): Flow<List<InstalledApp>> = flowOf(emptyList())

                override suspend fun getAppsByRepoId(repoId: Long): List<InstalledApp> = emptyList()
            }
        val installer =
            Proxy.newProxyInstance(Installer::class.java.classLoader, arrayOf(Installer::class.java)) { _, method, args ->
                when (method.name) {
                    "detectSystemArchitecture" -> SystemArchitecture.AARCH64
                    "isAssetInstallable" -> true
                    "choosePrimaryAsset" -> (args?.firstOrNull() as? List<*>)?.firstOrNull()
                    "isObtainiumInstalled", "isAppManagerInstalled" -> false
                    else -> null
                }
            } as Installer
        val packageMonitor =
            object : PackageMonitor {
                override suspend fun isPackageInstalled(packageName: String): Boolean = false

                override suspend fun getInstalledPackageInfo(packageName: String): SystemPackageInfo? = null

                override suspend fun getAllInstalledPackageNames(): Set<String> = emptySet()

                override suspend fun getAllInstalledApps(): List<DeviceApp> = emptyList()

                override fun canEnumerateInstalledPackages(): Boolean = true
            }
        val translationRepo =
            object : TranslationRepository {
                override suspend fun translate(
                    text: String,
                    targetLanguage: String,
                    sourceLanguage: String,
                ): TranslationResult = TranslationResult(text, "en")

                override fun getDeviceLanguageCode(): String = "en"
            }
        val logger =
            object : KomiStoreLogger {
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
        val vm =
            DetailsViewModel(
                repositoryId = repoId,
                ownerParam = owner,
                repoParam = name,
                sourceHostParam = null,
                detailsRepository = detailsRepo,
                installer = installer,
                platform = Platform.ANDROID,
                helper = proxyStub(BrowserHelper::class.java),
                shareManager = proxyStub(ShareManager::class.java),
                installedAppsRepository = installedRepo,
                favouritesRepository = proxyStub(FavouritesRepository::class.java),
                starredRepository = proxyStub(StarredRepository::class.java),
                packageMonitor = packageMonitor,
                syncInstalledAppsUseCase = SyncInstalledAppsUseCase(packageMonitor, installedRepo, Platform.ANDROID, logger),
                translationRepository = translationRepo,
                logger = logger,
                isComingFromUpdate = false,
                tweaksRepository = tweaksRepo,
                seenReposRepository = proxyStub(SeenReposRepository::class.java),
                installationManager = proxyStub(InstallationManager::class.java),
                attestationVerifier = proxyStub(AttestationVerifier::class.java),
                downloadOrchestrator = proxyStub(DownloadOrchestrator::class.java),
                externalImportRepository = proxyStub(ExternalImportRepository::class.java),
                apkInspector = proxyStub(ApkInspector::class.java),
                systemInstallSerializer = proxyStub(SystemInstallSerializer::class.java),
                userSessionRepository = proxyStub(UserSessionRepository::class.java),
                reviewsRepository = proxyStub(ReviewsRepository::class.java),
                appScope = appScope,
                writeSubmissionRunner = WriteSubmissionRunner(scope = appScope),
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

    private fun sampleRepo(
        id: Long = 100L,
        name: String = "demo-app",
    ) = GithubRepoSummary(
        id = id,
        name = name,
        fullName = "acme/$name",
        owner = GithubUser(id = 1L, login = "acme", avatarUrl = "https://example.com/a.png", htmlUrl = ""),
        description = "Demo",
        defaultBranch = "main",
        htmlUrl = "https://github.com/acme/$name",
        stargazersCount = 42,
        forksCount = 7,
        language = "Kotlin",
        topics = emptyList(),
        releasesUrl = "",
        updatedAt = "2026-01-01T00:00:00Z",
    )

    private fun sampleProfile() =
        GithubUserProfile(
            id = 1L,
            login = "acme",
            name = "Acme",
            bio = null,
            avatarUrl = "",
            htmlUrl = "",
            followers = 1,
            following = 1,
            publicRepos = 1,
            location = null,
            company = null,
            blog = null,
            twitterUsername = null,
        )

    private fun sampleRelease(
        id: Long,
        tag: String,
    ) = GithubRelease(
        id = id,
        tagName = tag,
        name = "Release $tag",
        author = GithubUser(id = 1L, login = "acme", avatarUrl = "", htmlUrl = ""),
        publishedAt = "2026-01-0${id.coerceIn(1L, 9L)}T00:00:00Z",
        description = "Notes $tag",
        assets =
            listOf(
                GithubAsset(
                    id = id * 10L,
                    name = "app-$tag-arm64.apk",
                    contentType = "application/vnd.android.package-archive",
                    size = 1_024L,
                    downloadUrl = "https://example.com/app-$tag.apk",
                    uploader = GithubUser(id = 1L, login = "acme", avatarUrl = "", htmlUrl = ""),
                ),
            ),
        tarballUrl = "",
        zipballUrl = "",
        htmlUrl = "https://github.com/acme/demo/releases/tag/$tag",
    )
}
