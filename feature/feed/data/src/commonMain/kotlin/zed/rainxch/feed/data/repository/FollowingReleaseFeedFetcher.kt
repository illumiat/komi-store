package zed.rainxch.feed.data.repository

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import zed.rainxch.core.data.data_source.TokenStore
import zed.rainxch.core.data.dto.ForgejoRepoNetworkModel
import zed.rainxch.core.data.mappers.toSummary
import zed.rainxch.core.data.network.ForgejoClientRegistry
import zed.rainxch.core.data.network.GatewayNetworkRunner
import zed.rainxch.core.data.network.getUserStarred
import zed.rainxch.core.data.scheduling.NetworkGateway
import zed.rainxch.core.data.scheduling.NetworkSource
import zed.rainxch.core.data.scheduling.NetworkTrafficClass
import zed.rainxch.core.domain.logging.KomiStoreLogger
import zed.rainxch.core.domain.model.account.github.GithubRepoSummary
import zed.rainxch.core.domain.model.account.github.GithubUser
import zed.rainxch.core.domain.repository.HostTokenRepository
import zed.rainxch.core.domain.scheduling.TaskDemand
import zed.rainxch.feed.domain.model.ReleaseFeedAsset
import zed.rainxch.feed.domain.model.ReleaseFeedItem
import zed.rainxch.feed.domain.model.ReleaseFeedPage
import kotlin.time.Instant

internal class FollowingReleaseFeedFetcher(
    private val githubClientProvider: (() -> HttpClient)?,
    private val tokenStore: TokenStore?,
    private val forgejoClientRegistry: ForgejoClientRegistry?,
    private val hostTokenRepository: HostTokenRepository?,
    private val gateway: NetworkGateway?,
    private val logger: KomiStoreLogger,
) {
    private val networkRunner = GatewayNetworkRunner(gateway, tokenStore)
    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

    suspend fun fetch(forceRefresh: Boolean): Result<ReleaseFeedPage> {
        val githubSignedIn = tokenStore?.currentToken()?.accessToken?.isNotBlank() == true
        val forgejoHosts = loadConfiguredForgejoHosts()
        if (!githubSignedIn && forgejoHosts.isEmpty()) {
            return Result.success(ReleaseFeedPage(items = emptyList(), requiresSignIn = true))
        }

        var githubError: Throwable? = null
        val githubItems =
            if (githubSignedIn && githubClientProvider != null) {
                fetchGithubGraphqlReleases(forceRefresh).getOrElse { error ->
                    githubError = error
                    emptyList()
                }
            } else {
                emptyList()
            }

        val forgejoItems =
            if (forgejoHosts.isNotEmpty() && forgejoClientRegistry != null) {
                fetchForgejoStarredReleases(forgejoHosts, forceRefresh)
            } else {
                emptyList()
            }

        val merged =
            (githubItems + forgejoItems)
                .sortedByDescending { parseEpochMsOrZero(it.publishedAt) }

        val terminalError = githubError
        return if (merged.isEmpty() && terminalError != null && forgejoHosts.isEmpty()) {
            Result.failure(terminalError)
        } else {
            Result.success(ReleaseFeedPage(items = merged, requiresSignIn = false, fromCache = false))
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun loadConfiguredForgejoHosts(): List<String> {
        val repo = hostTokenRepository ?: return emptyList()
        return try {
            repo
                .observeAll()
                .first()
                .map { it.host.trim().lowercase() }
                .filter { it.isNotEmpty() && it != "github.com" && it != GatewayNetworkRunner.GITHUB_HOST }
                .distinct()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun fetchGithubGraphqlReleases(forceRefresh: Boolean): Result<List<ReleaseFeedItem>> {
        val client = githubClientProvider?.invoke() ?: return Result.success(emptyList())
        val payload = buildJsonObject { put("query", GRAPHQL_RELEASE_FEED_QUERY) }.toString()
        val credentialGroup = resolveGraphqlCredentialGroup()
        return try {
            val items =
                networkRunner.runHostHttp(
                    host = GatewayNetworkRunner.GITHUB_HOST,
                    credentialGroup = credentialGroup,
                    sourceKey = GRAPHQL_SOURCE_KEY,
                    owner = OWNER,
                    operationId = "feed-release-graphql",
                    source = NetworkSource.Browse,
                    trafficClass = NetworkTrafficClass.InteractiveUi,
                    demand = TaskDemand.ForegroundNeeded,
                    userInitiated = forceRefresh,
                    request = {
                        client.post(GITHUB_GRAPHQL_URL) {
                            header(HttpHeaders.Accept, "application/vnd.github+json")
                            contentType(ContentType.Application.Json)
                            setBody(payload)
                        }
                    },
                    decode = { response ->
                        val body = response.bodyAsText()
                        if (!response.status.isSuccess()) {
                            error("GitHub GraphQL release feed HTTP ${response.status.value}")
                        }
                        parseGithubGraphqlReleaseFeed(json, body)
                    },
                )
            Result.success(items)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("GitHub GraphQL release feed failed: ${e::class.simpleName}")
            Result.failure(e)
        }
    }

    private suspend fun fetchForgejoStarredReleases(
        hosts: List<String>,
        forceRefresh: Boolean,
    ): List<ReleaseFeedItem> {
        val registry = forgejoClientRegistry ?: return emptyList()
        val semaphore = Semaphore(FORGEJO_RELEASE_CONCURRENCY)
        val collected = mutableListOf<ReleaseFeedItem>()
        for (host in hosts) {
            val starred =
                networkRunner
                    .runForgejoResult(
                        host = host,
                        owner = OWNER,
                        operationId = "feed-forgejo-starred:$host",
                        source = NetworkSource.Browse,
                        trafficClass = NetworkTrafficClass.InteractiveUi,
                        demand = TaskDemand.ForegroundNeeded,
                        userInitiated = forceRefresh,
                    ) {
                        registry.clientFor(host).getUserStarred(page = 1, limit = STARRED_LIMIT)
                    }.getOrDefault(emptyList())
            val perHostItems =
                coroutineScope {
                    starred
                        .take(STARRED_LIMIT)
                        .map { repo ->
                            async {
                                semaphore.withPermit {
                                    fetchForgejoLatestReleaseItem(host, repo, registry, forceRefresh)
                                }
                            }
                        }.awaitAll()
                        .filterNotNull()
                }
            collected += perHostItems
        }
        return collected
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun fetchForgejoLatestReleaseItem(
        host: String,
        repo: ForgejoRepoNetworkModel,
        registry: ForgejoClientRegistry,
        forceRefresh: Boolean,
    ): ReleaseFeedItem? =
        try {
            val release =
                networkRunner
                    .runForgejoResult(
                        host = host,
                        owner = OWNER,
                        operationId = "feed-forgejo-release:$host:${repo.owner.login}/${repo.name}",
                        source = NetworkSource.Browse,
                        trafficClass = NetworkTrafficClass.Metadata,
                        demand = TaskDemand.NormalProgress,
                        userInitiated = forceRefresh,
                    ) {
                        registry.clientFor(host).getLatestRelease(repo.owner.login, repo.name)
                    }.getOrNull()
            val publishedAt = release?.publishedAt?.takeIf { it.isNotBlank() }
            if (release == null || publishedAt == null) {
                null
            } else {
                val summary =
                    repo.toSummary(host).copy(
                        latestReleaseDate = publishedAt,
                        latestReleaseTag = release.tagName,
                    )
                ReleaseFeedItem(
                    repository = summary,
                    tagName = release.tagName,
                    releaseName = release.name,
                    publishedAt = publishedAt,
                    isPrerelease = release.prerelease == true,
                    assets =
                        release.assets.map { asset ->
                            ReleaseFeedAsset(
                                name = asset.name,
                                downloadUrl = asset.downloadUrl,
                                size = asset.size,
                            )
                        },
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    private fun resolveGraphqlCredentialGroup(): String {
        val coreGroup = gateway?.githubCredentialGroup() ?: return "github-graphql:auth#live"
        return if (coreGroup.startsWith("github-core:")) {
            "github-graphql:" + coreGroup.removePrefix("github-core:")
        } else {
            "github-graphql:auth#live"
        }
    }

    private companion object {
        const val OWNER = "FollowingReleaseFeed"
        const val GRAPHQL_SOURCE_KEY = "github-graphql"
        const val GITHUB_GRAPHQL_URL = "https://api.github.com/graphql"
        const val STARRED_LIMIT = 30
        const val FORGEJO_RELEASE_CONCURRENCY = 3

        val GRAPHQL_RELEASE_FEED_QUERY =
            """
            query FollowingReleaseFeed {
              viewer {
                starredRepositories(first: 30, orderBy: {field: PUSHED_AT, direction: DESC}) {
                  nodes {
                    databaseId
                    name
                    description
                    stargazerCount
                    forkCount
                    primaryLanguage { name }
                    owner { login avatarUrl }
                    latestRelease {
                      tagName
                      name
                      publishedAt
                      isPrerelease
                      releaseAssets(first: 10) {
                        nodes { name downloadUrl size }
                      }
                    }
                  }
                }
              }
            }
            """.trimIndent()
    }
}

internal fun parseGithubGraphqlReleaseFeed(
    json: Json,
    body: String,
): List<ReleaseFeedItem> {
    val root = json.parseToJsonElement(body).jsonObject
    val nodes =
        root["data"]
            ?.jsonObject
            ?.get("viewer")
            ?.jsonObject
            ?.get("starredRepositories")
            ?.jsonObject
            ?.get("nodes")
            ?.jsonArray
            ?: return emptyList()

    return nodes
        .mapNotNull { element -> parseGraphqlRepoNode(element as? JsonObject ?: return@mapNotNull null) }
        .sortedByDescending { parseEpochMsOrZero(it.publishedAt) }
}

private fun parseGraphqlRepoNode(node: JsonObject): ReleaseFeedItem? {
    val release = node["latestRelease"] as? JsonObject
    val tagName = release?.stringField("tagName")
    val publishedAt = release?.stringField("publishedAt")
    val ownerObj = node["owner"] as? JsonObject
    val ownerLogin = ownerObj?.stringField("login")
    val repoName = node.stringField("name")
    val repoId = node["databaseId"]?.jsonPrimitive?.longOrNull
    val hasRequired =
        release != null &&
            tagName != null &&
            publishedAt != null &&
            ownerObj != null &&
            ownerLogin != null &&
            repoName != null &&
            repoId != null
    if (!hasRequired) return null

    val summary =
        buildGraphqlRepoSummary(
            node = node,
            repoId = repoId,
            repoName = repoName,
            ownerLogin = ownerLogin,
            avatarUrl = ownerObj["avatarUrl"]?.jsonPrimitive?.content.orEmpty(),
            publishedAt = publishedAt,
            tagName = tagName,
        )

    return ReleaseFeedItem(
        repository = summary,
        tagName = tagName,
        releaseName = release.stringField("name"),
        publishedAt = publishedAt,
        isPrerelease = release["isPrerelease"]?.jsonPrimitive?.booleanOrNull == true,
        assets = parseGraphqlAssets(release),
    )
}

@Suppress("LongParameterList")
private fun buildGraphqlRepoSummary(
    node: JsonObject,
    repoId: Long,
    repoName: String,
    ownerLogin: String,
    avatarUrl: String,
    publishedAt: String,
    tagName: String,
): GithubRepoSummary {
    val fullName = "$ownerLogin/$repoName"
    return GithubRepoSummary(
        id = repoId,
        name = repoName,
        fullName = fullName,
        owner =
            GithubUser(
                id = 0L,
                login = ownerLogin,
                avatarUrl = avatarUrl,
                htmlUrl = "https://github.com/$ownerLogin",
            ),
        description = node.stringField("description"),
        defaultBranch = "main",
        htmlUrl = "https://github.com/$fullName",
        stargazersCount = node["stargazerCount"]?.jsonPrimitive?.intOrNull ?: 0,
        forksCount = node["forkCount"]?.jsonPrimitive?.intOrNull ?: 0,
        language = (node["primaryLanguage"] as? JsonObject)?.stringField("name"),
        topics = null,
        releasesUrl = "https://api.github.com/repos/$fullName/releases",
        updatedAt = publishedAt,
        pushedAt = publishedAt,
        latestReleaseDate = publishedAt,
        latestReleaseTag = tagName,
    )
}

private fun JsonObject.stringField(key: String): String? = this[key]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }

private fun parseGraphqlAssets(release: JsonObject): List<ReleaseFeedAsset> {
    val assetNodes =
        (release["releaseAssets"] as? JsonObject)
            ?.get("nodes")
            ?.jsonArray
            ?: return emptyList()
    return assetNodes.mapNotNull { element ->
        val obj = element as? JsonObject
        val name =
            obj
                ?.get("name")
                ?.jsonPrimitive
                ?.content
                ?.takeIf { it.isNotBlank() }
        val url =
            obj
                ?.get("downloadUrl")
                ?.jsonPrimitive
                ?.content
                ?.takeIf { it.isNotBlank() }
        if (obj != null && name != null && url != null) {
            val size = obj["size"]?.jsonPrimitive?.longOrNull ?: 0L
            ReleaseFeedAsset(name = name, downloadUrl = url, size = size)
        } else {
            null
        }
    }
}

private fun parseEpochMsOrZero(isoTimestamp: String): Long =
    runCatching { Instant.parse(isoTimestamp.trim()).toEpochMilliseconds() }.getOrDefault(0L)
