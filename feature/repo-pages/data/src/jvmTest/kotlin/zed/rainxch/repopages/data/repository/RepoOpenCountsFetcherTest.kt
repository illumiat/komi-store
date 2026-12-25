package zed.rainxch.repopages.data.repository

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import zed.rainxch.core.data.network.ForgejoApiClient
import zed.rainxch.core.data.network.ForgejoClientRegistry
import zed.rainxch.core.data.network.GatewayNetworkRunner
import zed.rainxch.core.domain.model.account.HostToken
import zed.rainxch.core.domain.model.account.TokenValidation
import zed.rainxch.core.domain.model.settings.ProxyConfig
import zed.rainxch.core.domain.repository.HostTokenRepository
import zed.rainxch.repopages.domain.model.RepoCollaborationCounts
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RepoOpenCountsFetcherTest {
    @Test
    fun parse_paged_total_count_does_not_misread_per_page_1_before_page_param() {
        val link =
            "<https://api.github.com/repositories/1/pulls?state=open&per_page=1&page=2>; rel=\"next\", " +
                "<https://api.github.com/repositories/1/pulls?state=open&per_page=1&page=42>; rel=\"last\""
        assertEquals(42, parsePagedTotalCount(xTotalCountHeader = null, linkHeader = link, pageOneItemCount = 1))
    }

    @Test
    fun parse_paged_total_count_handles_rel_order_x_total_count_and_no_headers() {
        val lastFirstLink =
            "<https://api.github.com/repos/o/r/pulls?per_page=1&page=19&state=open>; rel=\"last\", " +
                "<https://api.github.com/repos/o/r/pulls?per_page=1&page=2&state=open>; rel=\"next\""
        assertEquals(19, parsePagedTotalCount(null, lastFirstLink, 1))

        val combinedRel =
            "<https://api.github.com/repos/o/r/pulls?state=open&per_page=1&page=7>; rel=\"next last\""
        assertEquals(7, parsePagedTotalCount(null, combinedRel, 1))

        assertEquals(17, parsePagedTotalCount("17", lastFirstLink, 1))
        assertEquals(0, parsePagedTotalCount(null, null, 0))
        assertEquals(1, parsePagedTotalCount(null, null, 1))
        assertEquals(0, parsePagedTotalCount("-3", null, -5))
    }

    @Test
    fun github_known_open_issues_subtracts_prs_and_clamps_negative_without_repo_call() =
        runBlocking<Unit> {
            val pullsHits = AtomicInteger(0)
            val repoHits = AtomicInteger(0)
            val client =
                HttpClient(
                    MockEngine { request ->
                        when (request.url.encodedPath) {
                            "/repos/o/r/pulls" -> {
                                pullsHits.incrementAndGet()
                                assertEquals("open", request.url.parameters["state"])
                                assertEquals("1", request.url.parameters["per_page"])
                                assertEquals("1", request.url.parameters["page"])
                                respond(
                                    content = """[{"id":1}]""",
                                    status = HttpStatusCode.OK,
                                    headers =
                                        headersOf(
                                            HttpHeaders.ContentType to listOf("application/json"),
                                            HttpHeaders.Link to
                                                listOf(
                                                    "<https://api.github.com/repos/o/r/pulls?state=open&per_page=1&page=4>; rel=\"last\"",
                                                ),
                                        ),
                                )
                            }

                            "/repos/o/r" -> {
                                repoHits.incrementAndGet()
                                respond("""{"open_issues_count":15}""", HttpStatusCode.OK)
                            }

                            else -> {
                                error("Unexpected URL: ${request.url}")
                            }
                        }
                    },
                )
            val fetcher = RepoOpenCountsFetcher({ client }, null, GatewayNetworkRunner(null), null)
            try {
                val normal = fetcher.fetchOpenCounts("o", "r", knownOpenIssuesCount = 15, sourceHost = null).getOrThrow()
                assertEquals(RepoCollaborationCounts(openIssues = 11, openPullRequests = 4), normal)

                val clamped = fetcher.fetchOpenCounts("o", "r", knownOpenIssuesCount = 2, sourceHost = null).getOrThrow()
                assertEquals(RepoCollaborationCounts(openIssues = 0, openPullRequests = 4), clamped)

                assertEquals(2, pullsHits.get())
                assertEquals(0, repoHits.get())
            } finally {
                client.close()
            }
        }

    @Test
    fun github_no_link_header_uses_json_array_size_for_zero_and_one_open_prs() =
        runBlocking<Unit> {
            val responses = ArrayDeque(listOf("[]", """[{"id":99}]"""))
            val client =
                HttpClient(
                    MockEngine {
                        respond(
                            content = responses.removeFirst(),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    },
                )
            val fetcher = RepoOpenCountsFetcher({ client }, null, GatewayNetworkRunner(null), null)
            try {
                val zeroPr = fetcher.fetchOpenCounts("o", "r", knownOpenIssuesCount = 5, sourceHost = null).getOrThrow()
                assertEquals(RepoCollaborationCounts(openIssues = 5, openPullRequests = 0), zeroPr)

                val onePr = fetcher.fetchOpenCounts("o", "r", knownOpenIssuesCount = 5, sourceHost = null).getOrThrow()
                assertEquals(RepoCollaborationCounts(openIssues = 4, openPullRequests = 1), onePr)
            } finally {
                client.close()
            }
        }

    @Test
    fun github_unknown_open_issues_fetches_repo_and_pulls_in_parallel() =
        runBlocking<Unit> {
            val repoHits = AtomicInteger(0)
            val pullsHits = AtomicInteger(0)
            val client =
                HttpClient(
                    MockEngine { request ->
                        when (request.url.encodedPath) {
                            "/repos/o/r" -> {
                                repoHits.incrementAndGet()
                                respond(
                                    content = """{"open_issues_count":30}""",
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                                )
                            }

                            "/repos/o/r/pulls" -> {
                                pullsHits.incrementAndGet()
                                respond(
                                    content = """[{"id":1}]""",
                                    status = HttpStatusCode.OK,
                                    headers =
                                        headersOf(
                                            HttpHeaders.ContentType to listOf("application/json"),
                                            HttpHeaders.Link to
                                                listOf(
                                                    "<https://api.github.com/repos/o/r/pulls?state=open&per_page=1&page=12>; rel=\"last\"",
                                                ),
                                        ),
                                )
                            }

                            else -> {
                                error("Unexpected URL: ${request.url}")
                            }
                        }
                    },
                )
            val fetcher = RepoOpenCountsFetcher({ client }, null, GatewayNetworkRunner(null), null)
            try {
                val counts = fetcher.fetchOpenCounts("o", "r", knownOpenIssuesCount = null, sourceHost = null).getOrThrow()
                assertEquals(RepoCollaborationCounts(openIssues = 18, openPullRequests = 12), counts)
                assertEquals(1, repoHits.get())
                assertEquals(1, pullsHits.get())
            } finally {
                client.close()
            }
        }

    @Test
    fun forgejo_does_not_subtract_open_prs_from_pure_open_issues_count() =
        runBlocking<Unit> {
            val repoHits = AtomicInteger(0)
            val pullsHits = AtomicInteger(0)
            val fjClient = mockForgejoCountsClient(repoHits, pullsHits)
            val ghClient = HttpClient(MockEngine { error("GitHub client must not be called for Forgejo") })
            val hostTokens = CountsTestHostTokenRepository()
            val registry =
                ForgejoClientRegistry(
                    proxyConfigFlow = MutableStateFlow(ProxyConfig.None),
                    hostTokenRepository = hostTokens,
                    clientFactory = { host, _ -> ForgejoApiClient.createForTesting(host, fjClient, hostTokens) },
                )
            val fetcher = RepoOpenCountsFetcher({ ghClient }, registry, GatewayNetworkRunner(null), null)
            try {
                val withKnown = fetcher.fetchOpenCounts("o", "r", knownOpenIssuesCount = 10, sourceHost = "codeberg.org").getOrThrow()
                assertEquals(RepoCollaborationCounts(openIssues = 10, openPullRequests = 6), withKnown)
                assertEquals(1, pullsHits.get())
                assertEquals(0, repoHits.get())

                val withUnknownCounter =
                    fetcher.fetchOpenCounts("o", "r", knownOpenIssuesCount = null, sourceHost = "codeberg.org").getOrThrow()
                assertEquals(RepoCollaborationCounts(openIssues = 10, openPullRequests = 6), withUnknownCounter)
                assertEquals(1, repoHits.get())
                assertEquals(1, pullsHits.get())

                val withFallbackPr =
                    fetcher
                        .fetchOpenCounts("o", "no-pr-counter", knownOpenIssuesCount = null, sourceHost = "codeberg.org")
                        .getOrThrow()
                assertEquals(RepoCollaborationCounts(openIssues = 8, openPullRequests = 3), withFallbackPr)
                assertEquals(2, repoHits.get())
                assertEquals(2, pullsHits.get())
            } finally {
                fjClient.close()
                ghClient.close()
            }
        }

    private fun mockForgejoCountsClient(
        repoHits: AtomicInteger,
        pullsHits: AtomicInteger,
    ): HttpClient =
        HttpClient(
            MockEngine { request ->
                when (request.url.encodedPath) {
                    "/api/v1/repos/o/r/pulls" -> {
                        pullsHits.incrementAndGet()
                        assertEquals("open", request.url.parameters["state"])
                        assertEquals("1", request.url.parameters["limit"])
                        assertEquals("1", request.url.parameters["page"])
                        respond(
                            content = """[{"id":1}]""",
                            status = HttpStatusCode.OK,
                            headers =
                                headersOf(
                                    HttpHeaders.ContentType to listOf("application/json"),
                                    "X-Total-Count" to listOf("6"),
                                ),
                        )
                    }

                    "/api/v1/repos/o/r" -> {
                        repoHits.incrementAndGet()
                        respond(
                            content = """{"open_issues_count":10,"open_pr_counter":6}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }

                    "/api/v1/repos/o/no-pr-counter" -> {
                        repoHits.incrementAndGet()
                        respond(
                            content = """{"open_issues_count":8}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }

                    "/api/v1/repos/o/no-pr-counter/pulls" -> {
                        pullsHits.incrementAndGet()
                        respond(
                            content = """[{"id":2}]""",
                            status = HttpStatusCode.OK,
                            headers =
                                headersOf(
                                    HttpHeaders.ContentType to listOf("application/json"),
                                    "X-Total-Count" to listOf("3"),
                                ),
                        )
                    }

                    else -> {
                        error("Unexpected Forgejo URL: ${request.url}")
                    }
                }
            },
        )

    @Test
    fun http_failure_returns_failure_result_without_crashing() =
        runBlocking<Unit> {
            val client =
                HttpClient(
                    MockEngine {
                        respond("Internal error", HttpStatusCode.InternalServerError)
                    },
                )
            val fetcher = RepoOpenCountsFetcher({ client }, null, GatewayNetworkRunner(null), null)
            try {
                val result = fetcher.fetchOpenCounts("o", "r", knownOpenIssuesCount = 10, sourceHost = null)
                assertTrue(result.isFailure)
            } finally {
                client.close()
            }
        }
}

private class CountsTestHostTokenRepository : HostTokenRepository {
    override fun observeAll(): Flow<List<HostToken>> = MutableStateFlow(emptyList())

    override suspend fun get(host: String): HostToken? = null

    override suspend fun set(
        host: String,
        token: String,
        displayName: String?,
    ) = Unit

    override suspend fun delete(host: String) = Unit

    override suspend fun validate(
        host: String,
        token: String,
    ): Result<TokenValidation> = Result.success(TokenValidation(null, emptyList(), null))
}
