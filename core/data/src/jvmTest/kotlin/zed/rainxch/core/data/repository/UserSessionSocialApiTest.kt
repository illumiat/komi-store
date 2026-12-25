package zed.rainxch.core.data.repository

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import zed.rainxch.core.data.cache.CacheManager
import zed.rainxch.core.data.local.db.dao.CacheDao
import zed.rainxch.core.data.local.db.entities.CacheEntryEntity
import zed.rainxch.core.data.network.ForgejoApiClient
import zed.rainxch.core.data.network.ForgejoClientRegistry
import zed.rainxch.core.data.scheduling.FakeHostTokenRepository
import zed.rainxch.core.data.scheduling.FakeTokenStore
import zed.rainxch.core.domain.model.settings.ProxyConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UserSessionSocialApiTest {
    @Test
    fun github_user_repos_followers_and_following_are_fetched_and_mapped() =
        runBlocking<Unit> {
            val seenPaths = mutableListOf<String>()
            val githubClient =
                HttpClient(
                    MockEngine { request ->
                        seenPaths += request.url.encodedPathAndQuery
                        val body =
                            when {
                                request.url.encodedPath.endsWith("/user/repos") -> GITHUB_REPOS_JSON
                                request.url.encodedPath.endsWith("/user/followers") -> GITHUB_USERS_JSON
                                request.url.encodedPath.endsWith("/user/following") -> GITHUB_USERS_JSON
                                else -> "[]"
                            }
                        respond(
                            content = body,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    },
                ) {
                    install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
                }
            val tokenStore = FakeTokenStore("tok")
            val repo =
                UserSessionRepositoryImpl(
                    tokenStore = tokenStore,
                    cacheManager = CacheManager(cacheDaoProvider = { NoopCacheDao }),
                    httpClientProvider = { githubClient },
                    logger = NoopLogger,
                    gateway = null,
                    forgejoClientRegistry = null,
                )
            try {
                val repos = repo.getUserRepositories(page = 1, perPage = 20).getOrThrow()
                val followers = repo.getUserFollowers(page = 1, perPage = 20).getOrThrow()
                val following = repo.getUserFollowing(page = 2, perPage = 10).getOrThrow()

                assertEquals(1, repos.size)
                assertEquals("komi-store/komi-store", repos.single().fullName)
                assertEquals("octocat", followers.single().login)
                assertEquals("octocat", following.single().login)
                assertTrue(seenPaths.any { it.contains("/user/repos") && it.contains("affiliation=owner") && it.contains("sort=updated") })
                assertTrue(seenPaths.any { it.contains("/user/followers") })
                assertTrue(seenPaths.any { it.contains("/user/following") && it.contains("page=2") })
            } finally {
                githubClient.close()
            }
        }

    @Test
    fun forgejo_user_repos_followers_and_following_route_through_forgejo_client_registry() =
        runBlocking<Unit> {
            val hostTokens = FakeHostTokenRepository()
            val mockBase =
                HttpClient(
                    MockEngine { request ->
                        val body =
                            when {
                                request.url.encodedPath.endsWith("/user/repos") -> FORGEJO_REPOS_JSON
                                else -> GITHUB_USERS_JSON
                            }
                        respond(
                            content = body,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    },
                )
            val registry =
                ForgejoClientRegistry(
                    proxyConfigFlow = MutableStateFlow(ProxyConfig.None),
                    hostTokenRepository = hostTokens,
                    clientFactory = { host, _ -> ForgejoApiClient.createForTesting(host, mockBase, hostTokens) },
                )
            val repo =
                UserSessionRepositoryImpl(
                    tokenStore = FakeTokenStore(null),
                    cacheManager = CacheManager(cacheDaoProvider = { NoopCacheDao }),
                    httpClientProvider = { mockBase },
                    logger = NoopLogger,
                    gateway = null,
                    forgejoClientRegistry = registry,
                )
            try {
                val repos = repo.getUserRepositories(sourceHost = "codeberg.org").getOrThrow()
                val followers = repo.getUserFollowers(sourceHost = "codeberg.org").getOrThrow()
                val following = repo.getUserFollowing(sourceHost = "codeberg.org").getOrThrow()

                assertEquals("codeberg.org", repos.single().sourceHost)
                assertEquals("alice/forge-app", repos.single().fullName)
                assertEquals("octocat", followers.single().login)
                assertEquals("octocat", following.single().login)
            } finally {
                registry.close()
                mockBase.close()
            }
        }

    private companion object {
        const val GITHUB_REPOS_JSON =
            """
            [
              {
                "id": 101,
                "name": "komi-store",
                "full_name": "komi-store/komi-store",
                "owner": {
                  "id": 1,
                  "login": "komi-store",
                  "avatar_url": "https://example.test/avatar.png",
                  "html_url": "https://github.com/komi-store"
                },
                "description": "Store app",
                "default_branch": "main",
                "html_url": "https://github.com/komi-store/komi-store",
                "stargazers_count": 50,
                "forks_count": 5,
                "language": "Kotlin",
                "releases_url": "https://api.github.com/repos/komi-store/komi-store/releases{/id}",
                "updated_at": "2026-12-20T00:00:00Z"
              }
            ]
            """

        const val FORGEJO_REPOS_JSON =
            """
            [
              {
                "id": 202,
                "name": "forge-app",
                "full_name": "alice/forge-app",
                "owner": {
                  "id": 2,
                  "login": "alice",
                  "avatar_url": "https://codeberg.org/avatar.png",
                  "html_url": "https://codeberg.org/alice"
                },
                "description": "Self-hosted app",
                "default_branch": "main",
                "html_url": "https://codeberg.org/alice/forge-app",
                "stars_count": 12,
                "forks_count": 3,
                "language": "Rust",
                "updated_at": "2026-12-21T00:00:00Z"
              }
            ]
            """

        const val GITHUB_USERS_JSON =
            """
            [
              {
                "id": 7,
                "login": "octocat",
                "avatar_url": "https://example.test/octo.png",
                "html_url": "https://github.com/octocat"
              }
            ]
            """
    }
}

private object NoopCacheDao : CacheDao {
    override suspend fun getValid(
        key: String,
        now: Long,
    ): CacheEntryEntity? = null

    override suspend fun getAny(key: String): CacheEntryEntity? = null

    override suspend fun getValidByPrefix(
        prefix: String,
        now: Long,
    ): List<CacheEntryEntity> = emptyList()

    override suspend fun put(entry: CacheEntryEntity) = Unit

    override suspend fun delete(key: String) = Unit

    override suspend fun deleteIfMatches(
        key: String,
        cachedAt: Long,
    ) = Unit

    override suspend fun deleteByPrefix(prefix: String) = Unit

    override suspend fun deleteExpired(now: Long) = Unit

    override suspend fun deleteAll() = Unit
}
