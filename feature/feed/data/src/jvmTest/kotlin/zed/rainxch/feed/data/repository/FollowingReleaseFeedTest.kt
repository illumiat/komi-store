package zed.rainxch.feed.data.repository

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import zed.rainxch.core.data.data_source.TokenStore
import zed.rainxch.core.data.dto.GithubDeviceTokenSuccessDto
import zed.rainxch.core.data.network.ForgejoApiClient
import zed.rainxch.core.data.network.ForgejoClientRegistry
import zed.rainxch.core.domain.logging.KomiStoreLogger
import zed.rainxch.core.domain.model.account.HostToken
import zed.rainxch.core.domain.model.account.TokenValidation
import zed.rainxch.core.domain.model.settings.ProxyConfig
import zed.rainxch.core.domain.repository.HostTokenRepository
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FollowingReleaseFeedTest {
    @Test
    fun requires_sign_in_when_neither_github_nor_forgejo_tokens_exist() =
        runBlocking<Unit> {
            val fetcher =
                FollowingReleaseFeedFetcher(
                    githubClientProvider = null,
                    tokenStore = InMemoryTokenStore(null),
                    forgejoClientRegistry = null,
                    hostTokenRepository = InMemoryHostTokens(emptyList()),
                    gateway = null,
                    logger = SilentLogger,
                )

            val page = fetcher.fetch(forceRefresh = false).getOrThrow()
            assertTrue(page.requiresSignIn)
            assertTrue(page.items.isEmpty())
        }

    @Test
    fun fetches_single_graphql_query_and_merges_forgejo_starred_releases_by_published_time() =
        runBlocking<Unit> {
            val graphqlCalls = AtomicInteger(0)
            val githubClient = mockGithubGraphqlClient(graphqlCalls)
            val hostTokens =
                InMemoryHostTokens(
                    listOf(HostToken("codeberg.org", "fj-tok", "Codeberg", createdAtEpochMillis = 1L)),
                )
            val forgejoBase = mockForgejoClient()
            val registry =
                ForgejoClientRegistry(
                    proxyConfigFlow = MutableStateFlow(ProxyConfig.None),
                    hostTokenRepository = hostTokens,
                    clientFactory = { host, _ -> ForgejoApiClient.createForTesting(host, forgejoBase, hostTokens) },
                )
            try {
                val fetcher =
                    FollowingReleaseFeedFetcher(
                        githubClientProvider = { githubClient },
                        tokenStore =
                            InMemoryTokenStore(
                                GithubDeviceTokenSuccessDto(
                                    accessToken = "gho_tok",
                                    tokenType = "bearer",
                                    scope = "repo",
                                ),
                            ),
                        forgejoClientRegistry = registry,
                        hostTokenRepository = hostTokens,
                        gateway = null,
                        logger = SilentLogger,
                    )

                val page = fetcher.fetch(forceRefresh = true).getOrThrow()
                assertFalse(page.requiresSignIn)
                assertEquals(1, graphqlCalls.get())
                assertEquals(listOf("v2.0.0", "v1.5.0"), page.items.map { it.tagName })
                assertEquals("codeberg.org", page.items[0].repository.sourceHost)
                assertEquals("owner/gh-app", page.items[1].repository.fullName)
                assertEquals(1, page.items[1].assets.size)
            } finally {
                registry.close()
                forgejoBase.close()
                githubClient.close()
            }
        }

    @Test
    fun graphql_parser_treats_json_null_as_kotlin_null_and_handles_null_data_errors() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val items = parseGithubGraphqlReleaseFeed(json, GITHUB_GRAPHQL_NULL_FIELDS_RESPONSE)
        assertEquals(1, items.size)
        assertNull(items.single().repository.description)
        assertNull(items.single().releaseName)
        assertNull(items.single().repository.language)

        assertFailsWith<IllegalStateException> {
            parseGithubGraphqlReleaseFeed(
                json,
                """{"data": null, "errors": [{"message": "Resource not accessible by personal access token"}]}""",
            )
        }
    }

    private fun mockGithubGraphqlClient(graphqlCalls: AtomicInteger): HttpClient =
        HttpClient(
            MockEngine { request ->
                assertEquals(HttpMethod.Post, request.method)
                assertTrue(request.url.encodedPath.endsWith("/graphql"))
                graphqlCalls.incrementAndGet()
                respond(
                    content = GITHUB_GRAPHQL_RESPONSE,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )

    private fun mockForgejoClient(): HttpClient =
        HttpClient(
            MockEngine { request ->
                val body =
                    when {
                        request.url.encodedPath.endsWith("/user/starred") -> FORGEJO_STARRED_JSON
                        request.url.encodedPath.endsWith("/releases/latest") -> FORGEJO_LATEST_RELEASE_JSON
                        else -> "[]"
                    }
                respond(
                    content = body,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )

    private companion object {
        const val GITHUB_GRAPHQL_RESPONSE =
            """
            {
              "data": {
                "viewer": {
                  "starredRepositories": {
                    "nodes": [
                      {
                        "databaseId": 100,
                        "name": "gh-app",
                        "description": "GitHub app",
                        "stargazerCount": 42,
                        "forkCount": 3,
                        "primaryLanguage": { "name": "Kotlin" },
                        "owner": { "login": "owner", "avatarUrl": "https://example.test/a.png" },
                        "latestRelease": {
                          "tagName": "v1.5.0",
                          "name": "Release 1.5",
                          "publishedAt": "2026-12-20T10:00:00Z",
                          "isPrerelease": false,
                          "releaseAssets": {
                            "nodes": [
                              { "name": "app-arm64.apk", "downloadUrl": "https://example.test/app.apk", "size": 2048 }
                            ]
                          }
                        }
                      },
                      {
                        "databaseId": 101,
                        "name": "no-release-repo",
                        "description": null,
                        "stargazerCount": 1,
                        "forkCount": 0,
                        "primaryLanguage": null,
                        "owner": { "login": "owner", "avatarUrl": "" },
                        "latestRelease": null
                      }
                    ]
                  }
                }
              }
            }
            """

        const val FORGEJO_STARRED_JSON =
            """
            [
              {
                "id": 200,
                "name": "fj-app",
                "full_name": "alice/fj-app",
                "owner": {
                  "id": 9,
                  "login": "alice",
                  "avatar_url": "https://codeberg.org/a.png",
                  "html_url": "https://codeberg.org/alice"
                },
                "description": "Forgejo app",
                "default_branch": "main",
                "html_url": "https://codeberg.org/alice/fj-app",
                "stars_count": 7,
                "forks_count": 1,
                "language": "Rust",
                "updated_at": "2026-12-22T00:00:00Z"
              }
            ]
            """

        const val GITHUB_GRAPHQL_NULL_FIELDS_RESPONSE =
            """
            {
              "data": {
                "viewer": {
                  "starredRepositories": {
                    "nodes": [
                      {
                        "databaseId": 300,
                        "name": "minimal-app",
                        "description": null,
                        "stargazerCount": 5,
                        "forkCount": 0,
                        "primaryLanguage": null,
                        "owner": { "login": "owner", "avatarUrl": null },
                        "latestRelease": {
                          "tagName": "v0.1.0",
                          "name": null,
                          "publishedAt": "2026-12-23T00:00:00Z",
                          "isPrerelease": false,
                          "releaseAssets": { "nodes": [] }
                        }
                      }
                    ]
                  }
                }
              }
            }
            """

        const val FORGEJO_LATEST_RELEASE_JSON =
            """
            {
              "id": 900,
              "tag_name": "v2.0.0",
              "name": "Forge 2.0",
              "published_at": "2026-12-22T12:00:00Z",
              "prerelease": false,
              "tarball_url": "https://codeberg.org/alice/fj-app/archive/v2.0.0.tar.gz",
              "zipball_url": "https://codeberg.org/alice/fj-app/archive/v2.0.0.zip",
              "html_url": "https://codeberg.org/alice/fj-app/releases/tag/v2.0.0",
              "assets": [
                {
                  "id": 901,
                  "name": "fj-app.apk",
                  "size": 4096,
                  "browser_download_url": "https://codeberg.org/alice/fj-app/releases/download/v2.0.0/fj-app.apk"
                }
              ]
            }
            """
    }
}

private class InMemoryTokenStore(
    initial: GithubDeviceTokenSuccessDto?,
) : TokenStore {
    private val flow = MutableStateFlow(initial)

    override suspend fun save(token: GithubDeviceTokenSuccessDto) {
        flow.value = token
    }

    override suspend fun currentToken(): GithubDeviceTokenSuccessDto? = flow.value

    override fun blockingCurrentToken(): GithubDeviceTokenSuccessDto? = flow.value

    override suspend fun isTokenExpired(): Boolean = false

    override fun tokenFlow(): Flow<GithubDeviceTokenSuccessDto?> = flow

    override suspend fun clear() {
        flow.value = null
    }
}

private class InMemoryHostTokens(
    initial: List<HostToken>,
) : HostTokenRepository {
    private val flow = MutableStateFlow(initial)

    override fun observeAll(): Flow<List<HostToken>> = flow

    override suspend fun get(host: String): HostToken? = flow.value.firstOrNull { it.host.equals(host, ignoreCase = true) }

    override suspend fun set(
        host: String,
        token: String,
        displayName: String?,
    ) = Unit

    override suspend fun delete(host: String) = Unit

    override suspend fun validate(
        host: String,
        token: String,
    ): Result<TokenValidation> = Result.success(TokenValidation(login = null, scopes = emptyList(), rateLimitRemaining = null))
}

private object SilentLogger : KomiStoreLogger {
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

    override fun withTag(tag: String): KomiStoreLogger = this
}
