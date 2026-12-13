@file:Suppress("MaxLineLength")

package zed.rainxch.details.data.repository

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import zed.rainxch.core.data.cache.CacheManager
import zed.rainxch.core.data.data_source.TokenStore
import zed.rainxch.core.data.dto.GithubDeviceTokenSuccessDto
import zed.rainxch.core.data.local.db.dao.CacheDao
import zed.rainxch.core.data.local.db.entities.CacheEntryEntity
import zed.rainxch.core.data.network.BackendApiClient
import zed.rainxch.core.data.scheduling.MonotonicClock
import zed.rainxch.core.data.scheduling.NetworkAttemptContext
import zed.rainxch.core.data.scheduling.NetworkEgress
import zed.rainxch.core.data.scheduling.NetworkGateway
import zed.rainxch.core.data.scheduling.NetworkTrafficClass
import zed.rainxch.core.data.scheduling.createInMemoryNetworkGateway
import zed.rainxch.core.data.services.LocalizationManager
import zed.rainxch.core.domain.cache.RepoSummarySeedCache
import zed.rainxch.core.domain.logging.KomiStoreLogger
import zed.rainxch.core.domain.model.account.github.GithubRepoSummary
import zed.rainxch.core.domain.model.account.github.GithubUser
import zed.rainxch.core.domain.model.settings.ProxyConfig
import zed.rainxch.core.domain.scheduling.TaskDemand
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class DetailsTrafficTieringAndLocalSeedTest {
    private val wireJson =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
            encodeDefaults = true
        }

    @AfterTest
    fun tearDown() {
        RepoSummarySeedCache.clear()
    }

    private fun fixedClock(): MonotonicClock =
        object : MonotonicClock {
            override val sleepWakeGeneration = MutableStateFlow(0L)

            override fun nowMs(): Long = 1_000L

            override fun wallNowMs(): Long = 1_000L
        }

    @Test
    fun secondary_details_fetches_route_to_batch_scan_while_core_first_paint_uses_interactive_ui() =
        runBlocking {
            val recorded = CopyOnWriteArrayList<Triple<String, NetworkTrafficClass, TaskDemand>>()
            val delegate =
                createInMemoryNetworkGateway(
                    monotonicClock =
                        object : MonotonicClock {
                            override val sleepWakeGeneration = MutableStateFlow(0L)
                            private val clock = AtomicLong(1_000L)

                            override fun nowMs(): Long = clock.get()

                            override fun wallNowMs(): Long = clock.get()
                        },
                )
            val gateway =
                object : NetworkGateway by delegate {
                    override suspend fun admit(
                        egress: NetworkEgress,
                        context: NetworkAttemptContext,
                    ): NetworkGateway.Admission {
                        recorded += Triple(context.operationId, egress.trafficClass, context.demand)
                        return delegate.admit(egress, context)
                    }
                }
            val client = buildMockGithubClient()
            val repo = buildRepository(client, gateway)
            try {
                repo.getRepositoryById(101L)
                repo.getLatestPublishedRelease("acme", "app", "main")
                repo.getAllReleases("acme", "app", "main", backgroundPriority = true)
                repo.getRepoStats("acme", "app")
                repo.getUserProfile("acme")
                repo.getReadme("acme", "app", "main")

                val byOp = recorded.associateBy { it.first }
                assertEquals(NetworkTrafficClass.InteractiveUi, byOp.getValue("details-repo-id:101").second)
                assertEquals(TaskDemand.ForegroundNeeded, byOp.getValue("details-repo-id:101").third)
                assertEquals(NetworkTrafficClass.InteractiveUi, byOp.getValue("details-latest:acme/app").second)
                assertEquals(TaskDemand.ForegroundNeeded, byOp.getValue("details-latest:acme/app").third)

                assertEquals(NetworkTrafficClass.BatchScan, byOp.getValue("details-releases-gh:acme/app").second)
                assertEquals(TaskDemand.NormalProgress, byOp.getValue("details-releases-gh:acme/app").third)
                assertEquals(NetworkTrafficClass.BatchScan, byOp.getValue("details-stats-gh:acme/app").second)
                assertEquals(TaskDemand.NormalProgress, byOp.getValue("details-stats-gh:acme/app").third)
                assertEquals(NetworkTrafficClass.BatchScan, byOp.getValue("details-profile-gh:acme").second)
                assertEquals(TaskDemand.NormalProgress, byOp.getValue("details-profile-gh:acme").third)
                assertEquals(NetworkTrafficClass.BatchScan, byOp.getValue("details-readme-raw:acme/app").second)
                assertEquals(TaskDemand.NormalProgress, byOp.getValue("details-readme-raw:acme/app").third)
            } finally {
                client.close()
            }
        }

    @Test
    fun peek_local_repository_hits_seed_cache_and_stale_cache_without_network() =
        runBlocking {
            val networkCalls = AtomicInteger(0)
            val client =
                HttpClient(
                    MockEngine {
                        networkCalls.incrementAndGet()
                        respond("{}", HttpStatusCode.InternalServerError)
                    },
                )
            val cacheDao = InMemoryCacheDao()
            val cacheManager = CacheManager(cacheDao)
            val repo = buildRepository(client, createInMemoryNetworkGateway(monotonicClock = fixedClock()), cacheManager)
            try {
                val seed =
                    GithubRepoSummary(
                        id = 55L,
                        name = "seeded",
                        fullName = "acme/seeded",
                        owner = GithubUser(1L, "acme", "", ""),
                        description = "From seed cache",
                        defaultBranch = "main",
                        htmlUrl = "https://github.com/acme/seeded",
                        stargazersCount = 7,
                        forksCount = 1,
                        language = "Kotlin",
                        topics = emptyList(),
                        releasesUrl = "",
                        updatedAt = "",
                    )
                RepoSummarySeedCache.put(seed)
                val fromSeed = repo.peekLocalRepository(id = 55L, owner = "acme", name = "seeded")
                assertEquals(seed, fromSeed)

                RepoSummarySeedCache.clear()
                cacheManager.put("details:repo:acme/seeded", seed, ttlMillis = -1_000L)
                val fromStale = repo.peekLocalRepository(id = 55L, owner = "acme", name = "seeded")
                assertNotNull(fromStale)
                assertEquals("acme/seeded", fromStale.fullName)
                assertEquals(0, networkCalls.get())
            } finally {
                client.close()
            }
        }

    private fun buildMockGithubClient(): HttpClient =
        HttpClient(
            MockEngine { request ->
                val path = request.url.encodedPath
                val body =
                    when {
                        path == "/repositories/101" -> {
                            """{"id":101,"name":"app","full_name":"acme/app","owner":{"id":1,"login":"acme","avatar_url":"","html_url":""},"html_url":"https://github.com/acme/app","stargazers_count":9,"forks_count":2,"updated_at":"2026-01-01T00:00:00Z","default_branch":"main"}"""
                        }

                        path == "/repos/acme/app/releases/latest" -> {
                            """{"id":10,"tag_name":"v1.0.0","name":"v1.0.0","draft":false,"prerelease":false,"published_at":"2026-01-01T00:00:00Z","created_at":"2026-01-01T00:00:00Z","body":"ok","tarball_url":"","zipball_url":"","html_url":"","assets":[]}"""
                        }

                        path == "/repos/acme/app/releases" -> {
                            """[{"id":10,"tag_name":"v1.0.0","name":"v1.0.0","draft":false,"prerelease":false,"published_at":"2026-01-01T00:00:00Z","created_at":"2026-01-01T00:00:00Z","body":"ok","tarball_url":"","zipball_url":"","html_url":"","assets":[]}]"""
                        }

                        path == "/repos/acme/app" -> {
                            """{"stargazers_count":9,"forks_count":2,"open_issues_count":1}"""
                        }

                        path == "/users/acme" -> {
                            """{"id":1,"login":"acme","name":"Acme","avatar_url":"","html_url":"","followers":1,"following":1,"public_repos":1}"""
                        }

                        else -> {
                            "# Readme"
                        }
                    }
                val contentType =
                    if (body.startsWith("#")) ContentType.Text.Plain else ContentType.Application.Json
                respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, contentType.toString()))
            },
        ) {
            install(ContentNegotiation) { json(wireJson) }
            defaultRequest { url("https://api.github.com") }
        }

    private fun buildRepository(
        client: HttpClient,
        gateway: NetworkGateway,
        cacheManager: CacheManager = CacheManager(InMemoryCacheDao()),
    ): DetailsRepositoryImpl =
        DetailsRepositoryImpl(
            httpClientProvider = { client },
            backendApiClient = BackendApiClient(MutableStateFlow(ProxyConfig.Http(host = "127.0.0.1", port = 9)), StubTokenStore()),
            localizationManager = StubLocalization,
            logger = NoOpLogger,
            cacheManager = cacheManager,
            forgejoClientRegistry = null,
            tokenStore = StubTokenStore(),
            gateway = gateway,
        )

    private class InMemoryCacheDao : CacheDao {
        private val entries = LinkedHashMap<String, CacheEntryEntity>()

        override suspend fun getValid(
            key: String,
            now: Long,
        ): CacheEntryEntity? = entries[key]?.takeIf { it.expiresAt > now }

        override suspend fun getAny(key: String): CacheEntryEntity? = entries[key]

        override suspend fun getValidByPrefix(
            prefix: String,
            now: Long,
        ): List<CacheEntryEntity> = entries.values.filter { it.key.startsWith(prefix) && it.expiresAt > now }

        override suspend fun put(entry: CacheEntryEntity) {
            entries[entry.key] = entry
        }

        override suspend fun delete(key: String) {
            entries.remove(key)
        }

        override suspend fun deleteIfMatches(
            key: String,
            cachedAt: Long,
        ) {
            if (entries[key]?.cachedAt == cachedAt) entries.remove(key)
        }

        override suspend fun deleteByPrefix(prefix: String) {
            entries.keys.filter { it.startsWith(prefix) }.forEach { entries.remove(it) }
        }

        override suspend fun deleteExpired(now: Long) {
            entries.entries.removeAll { it.value.expiresAt <= now }
        }

        override suspend fun deleteAll() {
            entries.clear()
        }
    }

    private class StubTokenStore : TokenStore {
        private val token = MutableStateFlow<GithubDeviceTokenSuccessDto?>(GithubDeviceTokenSuccessDto("tok", "bearer"))

        override fun tokenFlow(): Flow<GithubDeviceTokenSuccessDto?> = token

        override suspend fun currentToken(): GithubDeviceTokenSuccessDto? = token.value

        override fun blockingCurrentToken(): GithubDeviceTokenSuccessDto? = token.value

        override suspend fun save(token: GithubDeviceTokenSuccessDto) {
            this.token.value = token
        }

        override suspend fun clear() {
            token.value = null
        }

        override suspend fun isTokenExpired(): Boolean = false
    }

    private object StubLocalization : LocalizationManager {
        override fun getCurrentLanguageCode(): String = "en"

        override fun getPrimaryLanguageCode(): String = "en"

        override fun setActiveLanguageTag(tag: String?) = Unit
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
}
