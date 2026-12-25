package zed.rainxch.repopages.data.repository

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import zed.rainxch.core.data.network.ForgejoClientRegistry
import zed.rainxch.core.data.network.GatewayNetworkRunner
import zed.rainxch.core.data.network.HttpStatusException
import zed.rainxch.core.data.scheduling.NetworkGateway
import zed.rainxch.core.data.scheduling.NetworkSource
import zed.rainxch.core.data.scheduling.NetworkTrafficClass
import zed.rainxch.core.domain.model.error.RateLimitException
import zed.rainxch.core.domain.scheduling.TaskDemand
import zed.rainxch.repopages.domain.model.RepoCollaborationCounts

private val LINK_ENTRY_REGEX = Regex("""<([^>]+)>([^,]*)""")
private val REL_LAST_REGEX = Regex("""(?i)\brel\s*=\s*(?:"[^"]*\blast\b[^"]*"|last\b)""")
private val QUERY_PAGE_REGEX = Regex("""[?&]page=(\d+)(?:&|#|$)""")

internal fun parsePagedTotalCount(
    xTotalCountHeader: String?,
    linkHeader: String?,
    pageOneItemCount: Int,
): Int = parsePagedTotalCountFromHeaders(xTotalCountHeader, linkHeader) ?: pageOneItemCount.coerceAtLeast(0)

private fun parsePagedTotalCountFromHeaders(
    xTotalCountHeader: String?,
    linkHeader: String?,
): Int? {
    xTotalCountHeader
        ?.trim()
        ?.toIntOrNull()
        ?.takeIf { it >= 0 }
        ?.let { return it }

    return extractLastPageFromLinkHeader(linkHeader)?.takeIf { it >= 0 }
}

private fun extractLastPageFromLinkHeader(linkHeader: String?): Int? =
    linkHeader
        ?.takeIf { it.isNotBlank() }
        ?.let { raw ->
            LINK_ENTRY_REGEX.findAll(raw).firstNotNullOfOrNull { match ->
                val params = match.groupValues[2]
                if (!REL_LAST_REGEX.containsMatchIn(params)) {
                    null
                } else {
                    val url = match.groupValues[1].trim()
                    runCatching { Url(url).parameters["page"]?.toIntOrNull() }.getOrNull()
                        ?: QUERY_PAGE_REGEX
                            .find(url)
                            ?.groupValues
                            ?.getOrNull(1)
                            ?.toIntOrNull()
                }
            }
        }

@Suppress("TooGenericExceptionCaught")
internal class RepoOpenCountsFetcher(
    private val githubClientProvider: () -> HttpClient,
    private val forgejoClientRegistry: ForgejoClientRegistry?,
    private val networkRunner: GatewayNetworkRunner,
    private val gateway: NetworkGateway?,
) {
    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

    suspend fun fetchOpenCounts(
        owner: String,
        repo: String,
        knownOpenIssuesCount: Int?,
        sourceHost: String?,
    ): Result<RepoCollaborationCounts> =
        try {
            val forgejoHost = normalizeForgejoHost(sourceHost)
            val counts =
                if (forgejoHost == null) {
                    fetchGithubOpenCounts(owner, repo, knownOpenIssuesCount)
                } else {
                    fetchForgejoOpenCounts(forgejoHost, owner, repo, knownOpenIssuesCount)
                }
            Result.success(counts)
        } catch (e: RateLimitException) {
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    private suspend fun fetchGithubOpenCounts(
        owner: String,
        repo: String,
        knownOpenIssuesCount: Int?,
    ): RepoCollaborationCounts {
        val (combinedOpenCount, openPrCount) =
            if (knownOpenIssuesCount != null) {
                knownOpenIssuesCount to fetchGithubOpenPullRequestsCount(owner, repo)
            } else {
                coroutineScope {
                    val combinedDeferred = async { fetchGithubRepoOpenIssuesCount(owner, repo) }
                    val prsDeferred = async { fetchGithubOpenPullRequestsCount(owner, repo) }
                    combinedDeferred.await() to prsDeferred.await()
                }
            }
        return RepoCollaborationCounts(
            openIssues = (combinedOpenCount - openPrCount).coerceAtLeast(0),
            openPullRequests = openPrCount.coerceAtLeast(0),
        )
    }

    private suspend fun fetchForgejoOpenCounts(
        host: String,
        owner: String,
        repo: String,
        knownOpenIssuesCount: Int?,
    ): RepoCollaborationCounts {
        if (knownOpenIssuesCount != null) {
            val openPrCount = fetchForgejoOpenPullRequestsCount(host, owner, repo)
            return RepoCollaborationCounts(
                openIssues = knownOpenIssuesCount.coerceAtLeast(0),
                openPullRequests = openPrCount.coerceAtLeast(0),
            )
        }
        val (openIssuesCount, openPrCounter) = fetchForgejoRepoCounters(host, owner, repo)
        val openPrCount = openPrCounter ?: fetchForgejoOpenPullRequestsCount(host, owner, repo)
        return RepoCollaborationCounts(
            openIssues = openIssuesCount.coerceAtLeast(0),
            openPullRequests = openPrCount.coerceAtLeast(0),
        )
    }

    private suspend fun fetchGithubOpenPullRequestsCount(
        owner: String,
        repo: String,
    ): Int =
        networkRunner.runGithubHttp(
            owner = OWNER,
            operationId = "repo-open-pr-count:$owner/$repo",
            source = NetworkSource.Details,
            trafficClass = NetworkTrafficClass.InteractiveUi,
            demand = TaskDemand.ForegroundNeeded,
            userInitiated = false,
            request = {
                githubClientProvider().get("https://api.github.com/repos/$owner/$repo/pulls") {
                    parameter("state", "open")
                    parameter("per_page", 1)
                    parameter("page", 1)
                }
            },
            decode = ::decodePagedCountResponse,
        )

    private suspend fun fetchGithubRepoOpenIssuesCount(
        owner: String,
        repo: String,
    ): Int =
        networkRunner.runGithubHttp(
            owner = OWNER,
            operationId = "repo-open-issues-count:$owner/$repo",
            source = NetworkSource.Details,
            trafficClass = NetworkTrafficClass.InteractiveUi,
            demand = TaskDemand.ForegroundNeeded,
            userInitiated = false,
            request = { githubClientProvider().get("https://api.github.com/repos/$owner/$repo") },
            decode = { response ->
                ensureSuccessOrThrow(response, "Failed to fetch repository counts")
                val obj = json.parseToJsonElement(response.bodyAsText()) as? JsonObject
                obj?.get("open_issues_count")?.jsonPrimitive?.intOrNull ?: 0
            },
        )

    private suspend fun fetchForgejoOpenPullRequestsCount(
        host: String,
        owner: String,
        repo: String,
    ): Int {
        val registry = forgejoClientRegistry ?: error("Forgejo client registry unavailable")
        return networkRunner.runHostHttp(
            host = host,
            credentialGroup = gateway?.forgejoCredentialGroup(host) ?: "forgejo:$host:anon",
            sourceKey = host,
            owner = OWNER,
            operationId = "repo-fj-open-pr-count:$host:$owner/$repo",
            source = NetworkSource.Details,
            trafficClass = NetworkTrafficClass.InteractiveUi,
            demand = TaskDemand.ForegroundNeeded,
            userInitiated = false,
            request = {
                val client = registry.clientFor(host)
                client.httpClient.get("${client.apiBaseUrl}/repos/$owner/$repo/pulls") {
                    parameter("state", "open")
                    parameter("limit", 1)
                    parameter("page", 1)
                }
            },
            decode = ::decodePagedCountResponse,
        )
    }

    private suspend fun fetchForgejoRepoCounters(
        host: String,
        owner: String,
        repo: String,
    ): Pair<Int, Int?> {
        val registry = forgejoClientRegistry ?: error("Forgejo client registry unavailable")
        return networkRunner.runHostHttp(
            host = host,
            credentialGroup = gateway?.forgejoCredentialGroup(host) ?: "forgejo:$host:anon",
            sourceKey = host,
            owner = OWNER,
            operationId = "repo-fj-open-counts:$host:$owner/$repo",
            source = NetworkSource.Details,
            trafficClass = NetworkTrafficClass.InteractiveUi,
            demand = TaskDemand.ForegroundNeeded,
            userInitiated = false,
            request = {
                val client = registry.clientFor(host)
                client.httpClient.get("${client.apiBaseUrl}/repos/$owner/$repo")
            },
            decode = { response ->
                ensureSuccessOrThrow(response, "Failed to fetch Forgejo repository counts")
                val obj = json.parseToJsonElement(response.bodyAsText()) as? JsonObject
                val openIssues = obj?.get("open_issues_count")?.jsonPrimitive?.intOrNull ?: 0
                val openPrs = obj?.get("open_pr_counter")?.jsonPrimitive?.intOrNull
                openIssues to openPrs
            },
        )
    }

    private suspend fun decodePagedCountResponse(response: HttpResponse): Int {
        ensureSuccessOrThrow(response, "Failed to fetch open pull requests count")
        val xTotal = response.headers["X-Total-Count"]
        val link = response.headers[HttpHeaders.Link]
        parsePagedTotalCountFromHeaders(xTotal, link)?.let { return it }
        val pageOneItemCount = (json.parseToJsonElement(response.bodyAsText()) as? JsonArray)?.size ?: 0
        return parsePagedTotalCount(xTotal, link, pageOneItemCount)
    }

    private fun ensureSuccessOrThrow(
        response: HttpResponse,
        context: String,
    ) {
        if (response.status.isSuccess()) return
        HttpStatusException
            .fromResponse(response)
            .toRateLimitExceptionOrNull()
            ?.let { throw it }
        error("$context: HTTP ${response.status.value}")
    }

    private companion object {
        const val OWNER = "RepoOpenCountsFetcher"
    }
}
