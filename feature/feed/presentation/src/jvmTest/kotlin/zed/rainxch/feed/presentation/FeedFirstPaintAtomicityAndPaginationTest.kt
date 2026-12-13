package zed.rainxch.feed.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.CreationExtras
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import zed.rainxch.core.domain.helpers.ShareManager
import zed.rainxch.core.domain.logging.KomiStoreLogger
import zed.rainxch.core.domain.model.account.github.GithubRepoSummary
import zed.rainxch.core.domain.model.account.github.GithubUser
import zed.rainxch.core.domain.model.repository.DiscoveryPlatform
import zed.rainxch.core.domain.model.repository.FeedCategory
import zed.rainxch.core.domain.repository.BrowseFilterStore
import zed.rainxch.core.domain.repository.FavouritesRepository
import zed.rainxch.core.domain.repository.HiddenReposRepository
import zed.rainxch.core.domain.repository.InstalledAppsRepository
import zed.rainxch.core.domain.repository.SeenReposRepository
import zed.rainxch.core.domain.repository.StarredRepository
import zed.rainxch.core.domain.repository.TweaksRepository
import zed.rainxch.core.domain.repository.UserSessionRepository
import zed.rainxch.feed.domain.model.FeedPage
import zed.rainxch.feed.domain.repository.FeedRepository
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class FeedFirstPaintAtomicityAndPaginationTest {
    @Test
    fun initial_feed_load_commits_repos_and_clears_loading_atomically_without_empty_flash() =
        runBlocking {
            val page1Gate = CompletableDeferred<FeedPage>()
            val page2Entered = CompletableDeferred<Unit>()
            val page2Gate = CompletableDeferred<FeedPage>()
            val requestedPages = CopyOnWriteArrayList<Int>()
            val observedEmptyIdleFrames = CopyOnWriteArrayList<FeedState>()

            val repo =
                object : FeedRepository {
                    override suspend fun getFeed(
                        platform: DiscoveryPlatform,
                        page: Int,
                        forceRefresh: Boolean,
                    ): Result<FeedPage> {
                        requestedPages += page
                        return when (page) {
                            1 -> {
                                Result.success(page1Gate.await())
                            }

                            2 -> {
                                page2Entered.complete(Unit)
                                Result.success(page2Gate.await())
                            }

                            else -> {
                                Result.success(FeedPage(items = emptyList(), page = page, hasMore = false, rotation = "r"))
                            }
                        }
                    }
                }

            val (vm, store) = buildVm(repo)
            val collectJob =
                launch {
                    vm.state.collect { st ->
                        val emptyIdle = !st.isLoading && st.repos.isEmpty()
                        if (emptyIdle && st.errorMessage == null && requestedPages.contains(1)) {
                            observedEmptyIdleFrames += st
                        }
                    }
                }
            try {
                withTimeout(2_000L) {
                    while (!requestedPages.contains(1)) delay(5L)
                }
                page1Gate.complete(
                    FeedPage(
                        items = listOf(sampleRepo(1L), sampleRepo(2L)),
                        page = 1,
                        hasMore = true,
                        rotation = "2026-12-11",
                    ),
                )
                val loaded = withTimeout(2_000L) { vm.state.first { !it.isLoading && it.repos.size == 2 } }
                assertEquals(2, loaded.repos.size)
                assertEquals(0, observedEmptyIdleFrames.size, "Must never emit isLoading=false with empty repos before rebuild")

                // Duplicate rapid OnLoadMore triggers must not issue page 2 twice.
                vm.onAction(FeedAction.OnLoadMore)
                vm.onAction(FeedAction.OnLoadMore)
                withTimeout(2_000L) { page2Entered.await() }
                vm.onAction(FeedAction.OnLoadMore)
                delay(30L)
                assertEquals(listOf(1, 2), requestedPages)

                // Empty page response must clamp hasMore to false to break pagination loops.
                page2Gate.complete(FeedPage(items = emptyList(), page = 2, hasMore = true, rotation = "2026-12-11"))
                val settled = withTimeout(2_000L) { vm.state.first { !it.isLoadingMore } }
                assertFalse(settled.hasMore)
            } finally {
                collectJob.cancel()
                store.clear()
            }
        }

    private fun buildVm(feedRepository: FeedRepository): Pair<FeedViewModel, ViewModelStore> {
        val filterStore =
            object : BrowseFilterStore {
                override val platform: StateFlow<DiscoveryPlatform> = MutableStateFlow(DiscoveryPlatform.Android)
                override val category: StateFlow<FeedCategory> = MutableStateFlow(FeedCategory.All)

                override fun setPlatform(platform: DiscoveryPlatform) = Unit

                override fun setCategory(category: FeedCategory) = Unit
            }
        val tweaks =
            object : TweaksRepository by proxyStub(TweaksRepository::class.java) {
                override fun getRepoGridLayout(): Flow<Boolean> = flowOf(false)

                override fun getHideSeenEnabled(): Flow<Boolean> = flowOf(false)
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
            FeedViewModel(
                feedRepository = feedRepository,
                installedAppsRepository = proxyStub(InstalledAppsRepository::class.java),
                favouritesRepository = proxyStub(FavouritesRepository::class.java),
                starredRepository = proxyStub(StarredRepository::class.java),
                seenReposRepository = proxyStub(SeenReposRepository::class.java),
                hiddenReposRepository = proxyStub(HiddenReposRepository::class.java),
                userSessionRepository = proxyStub(UserSessionRepository::class.java),
                tweaksRepository = tweaks,
                browseFilterStore = filterStore,
                logger = logger,
                shareManager = proxyStub(ShareManager::class.java),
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
            )[FeedViewModel::class]
        return vm to store
    }

    private fun <T> proxyStub(clazz: Class<T>): T =
        clazz.cast(
            Proxy.newProxyInstance(clazz.classLoader, arrayOf(clazz)) { _, method, _ ->
                when (method.returnType) {
                    Boolean::class.javaPrimitiveType -> false
                    Flow::class.java -> emptyFlow<Any>()
                    else -> null
                }
            },
        )

    private fun sampleRepo(id: Long) =
        GithubRepoSummary(
            id = id,
            name = "repo-$id",
            fullName = "acme/repo-$id",
            owner = GithubUser(1L, "acme", "https://avatars.githubusercontent.com/u/1", ""),
            description = "desc",
            defaultBranch = "main",
            htmlUrl = "https://github.com/acme/repo-$id",
            stargazersCount = 10,
            forksCount = 1,
            language = "Kotlin",
            topics = emptyList(),
            releasesUrl = "",
            updatedAt = "2026-01-01T00:00:00Z",
        )
}
