package zed.rainxch.repopages.data.repository

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import zed.rainxch.core.data.data_source.TokenStore
import zed.rainxch.core.data.network.DiscoveryAuxClientProvider
import zed.rainxch.core.data.network.ForgejoClientRegistry
import zed.rainxch.core.data.network.GatewayNetworkRunner
import zed.rainxch.core.data.network.GitHubClientProvider
import zed.rainxch.core.data.network.HttpStatusException
import zed.rainxch.core.data.scheduling.NetworkGateway
import zed.rainxch.core.data.scheduling.NetworkSource
import zed.rainxch.core.data.scheduling.NetworkTrafficClass
import zed.rainxch.core.domain.logging.KomiStoreLogger
import zed.rainxch.core.domain.model.account.github.RepoPermissions
import zed.rainxch.core.domain.model.error.RateLimitException
import zed.rainxch.core.domain.model.error.RateLimitInfo
import zed.rainxch.core.domain.scheduling.TaskDemand
import zed.rainxch.repopages.data.dto.CreateCommentRequest
import zed.rainxch.repopages.data.dto.CreateIssueRequest
import zed.rainxch.repopages.data.dto.CreateReactionRequest
import zed.rainxch.repopages.data.dto.IssueCommentDto
import zed.rainxch.repopages.data.dto.IssueDto
import zed.rainxch.repopages.data.dto.PullRequestDto
import zed.rainxch.repopages.data.dto.RepoContentDto
import zed.rainxch.repopages.data.dto.SecurityAdvisoryDto
import zed.rainxch.repopages.data.mappers.toApiValue
import zed.rainxch.repopages.data.mappers.toIssueComment
import zed.rainxch.repopages.data.mappers.toIssueLabel
import zed.rainxch.repopages.data.mappers.toIssueState
import zed.rainxch.repopages.data.mappers.toRepoIssue
import zed.rainxch.repopages.data.mappers.toRepoPullRequest
import zed.rainxch.repopages.data.mappers.toSecurityAdvisory
import zed.rainxch.repopages.domain.model.AttachmentPayload
import zed.rainxch.repopages.domain.model.AttachmentUploadOutcome
import zed.rainxch.repopages.domain.model.CiFailureSummary
import zed.rainxch.repopages.domain.model.ForgejoAttachmentDraft
import zed.rainxch.repopages.domain.model.ForgejoAttachmentSubmitResult
import zed.rainxch.repopages.domain.model.IssueComment
import zed.rainxch.repopages.domain.model.IssueState
import zed.rainxch.repopages.domain.model.IssuesPage
import zed.rainxch.repopages.domain.model.ReactionKind
import zed.rainxch.repopages.domain.model.RepoCollaborationCounts
import zed.rainxch.repopages.domain.model.RepoCompareResult
import zed.rainxch.repopages.domain.model.RepoFileContent
import zed.rainxch.repopages.domain.model.RepoIssueDetail
import zed.rainxch.repopages.domain.model.RepoPullRequest
import zed.rainxch.repopages.domain.model.RepoRefItem
import zed.rainxch.repopages.domain.model.RepoTreeEntry
import zed.rainxch.repopages.domain.model.SecurityAdvisory
import zed.rainxch.repopages.domain.model.SecurityOverview
import zed.rainxch.repopages.domain.repository.RepoPagesRepository
import kotlin.io.encoding.Base64

@Suppress("TooManyFunctions", "TooGenericExceptionCaught", "LargeClass")
class RepoPagesRepositoryImpl(
    private val clientProvider: GitHubClientProvider,
    private val logger: KomiStoreLogger,
    private val gateway: NetworkGateway? = null,
    private val forgejoClientRegistry: ForgejoClientRegistry? = null,
    tokenStore: TokenStore? = null,
    private val auxClientProvider: DiscoveryAuxClientProvider? = null,
) : RepoPagesRepository {
    private val httpClient: HttpClient get() = clientProvider.client
    private val rawClient: HttpClient get() = auxClientProvider?.client ?: clientProvider.client
    private val networkRunner = GatewayNetworkRunner(gateway, tokenStore)
    private val codeFetcher =
        RepoCodeAndCompareFetcher(
            githubClientProvider = { httpClient },
            rawClientProvider = { rawClient },
            forgejoClientRegistry = forgejoClientRegistry,
            networkRunner = networkRunner,
            gateway = gateway,
        )
    private val discussionClient =
        RepoDiscussionAndCiClient(
            githubClientProvider = { httpClient },
            forgejoClientRegistry = forgejoClientRegistry,
            networkRunner = networkRunner,
            gateway = gateway,
        )
    private val attachmentCoordinator =
        AttachmentUploadCoordinator(
            githubClientProvider = { httpClient },
            forgejoClientRegistry = forgejoClientRegistry,
            networkRunner = networkRunner,
            gateway = gateway,
        )
    private val openCountsFetcher = RepoOpenCountsFetcher({ httpClient }, forgejoClientRegistry, networkRunner, gateway)

    private suspend fun <T> hostHttp(
        sourceHost: String?,
        operationId: String,
        userInitiated: Boolean = false,
        request: suspend (client: HttpClient, apiBase: String) -> HttpResponse,
        decode: suspend (HttpResponse) -> T,
    ): T {
        val forgejoHost = normalizeForgejoHost(sourceHost)
        return if (forgejoHost == null) {
            networkRunner.runGithubHttp(
                owner = OWNER,
                operationId = operationId,
                source = NetworkSource.Details,
                trafficClass = NetworkTrafficClass.InteractiveUi,
                demand = TaskDemand.ForegroundNeeded,
                userInitiated = userInitiated,
                request = { request(httpClient, "https://api.github.com") },
                decode = decode,
            )
        } else {
            val registry = forgejoClientRegistry ?: error("Forgejo client registry unavailable")
            networkRunner.runHostHttp(
                host = forgejoHost,
                credentialGroup = gateway?.forgejoCredentialGroup(forgejoHost) ?: "forgejo:$forgejoHost:anon",
                sourceKey = forgejoHost,
                owner = OWNER,
                operationId = operationId,
                source = NetworkSource.Details,
                trafficClass = NetworkTrafficClass.InteractiveUi,
                demand = TaskDemand.ForegroundNeeded,
                userInitiated = userInitiated,
                request = {
                    val fj = registry.clientFor(forgejoHost)
                    request(fj.httpClient, fj.apiBaseUrl)
                },
                decode = decode,
            )
        }
    }

    override suspend fun getIssues(
        owner: String,
        repo: String,
        state: IssueState,
        page: Int,
        sourceHost: String?,
    ): Result<IssuesPage> =
        withContext(Dispatchers.IO) {
            val isForgejo = normalizeForgejoHost(sourceHost) != null
            try {
                hostHttp(
                    sourceHost = sourceHost,
                    operationId = "repo-issues:$owner/$repo:$page",
                    userInitiated = page == 1,
                    request = { client, apiBase ->
                        client.get("$apiBase/repos/$owner/$repo/issues") {
                            parameter("state", state.toApiValue())
                            parameter(if (isForgejo) "limit" else "per_page", PER_PAGE)
                            parameter("page", page)
                            if (isForgejo) {
                                parameter("type", "issues")
                            } else {
                                parameter("sort", "created")
                                parameter("direction", "desc")
                            }
                        }
                    },
                    decode = { response ->
                        if (!response.status.isSuccess()) {
                            HttpStatusException
                                .fromResponse(response)
                                .toRateLimitExceptionOrNull()
                                ?.let { throw it }
                            Result.failure(Exception("Failed to fetch issues: ${response.status.description}"))
                        } else {
                            val dtos: List<IssueDto> = response.body()
                            val issues = dtos.filter { it.pullRequest == null }.map { it.toRepoIssue() }
                            Result.success(IssuesPage(issues = issues, hasMore = dtos.size >= PER_PAGE))
                        }
                    },
                )
            } catch (e: RateLimitException) {
                Result.failure(e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error("Failed to fetch issues for $owner/$repo: ${e.message}")
                Result.failure(e)
            }
        }

    override suspend fun getIssueDetail(
        owner: String,
        repo: String,
        number: Int,
        sourceHost: String?,
    ): Result<RepoIssueDetail> =
        withContext(Dispatchers.IO) {
            val isForgejo = normalizeForgejoHost(sourceHost) != null
            try {
                coroutineScope {
                    val issueDeferred =
                        async {
                            hostHttp(
                                sourceHost = sourceHost,
                                operationId = "repo-issue:$owner/$repo#$number",
                                userInitiated = true,
                                request = { client, apiBase -> client.get("$apiBase/repos/$owner/$repo/issues/$number") },
                                decode = { response ->
                                    if (!response.status.isSuccess()) {
                                        HttpStatusException
                                            .fromResponse(response)
                                            .toRateLimitExceptionOrNull()
                                            ?.let { throw it }
                                        Result.failure<IssueDto>(Exception("Failed to fetch issue: ${response.status.description}"))
                                    } else {
                                        Result.success(response.body<IssueDto>())
                                    }
                                },
                            )
                        }
                    val commentsDeferred =
                        async {
                            hostHttp(
                                sourceHost = sourceHost,
                                operationId = "repo-issue-comments:$owner/$repo#$number",
                                userInitiated = true,
                                request = { client, apiBase ->
                                    client.get("$apiBase/repos/$owner/$repo/issues/$number/comments") {
                                        parameter(if (isForgejo) "limit" else "per_page", COMMENTS_PER_PAGE)
                                    }
                                },
                                decode = { response ->
                                    if (response.status.isSuccess()) {
                                        response.body<List<IssueCommentDto>>().map { it.toIssueComment() }
                                    } else {
                                        emptyList()
                                    }
                                },
                            )
                        }

                    val issueDto = issueDeferred.await().getOrElse { return@coroutineScope Result.failure(it) }
                    val isPr = issueDto.pullRequest != null
                    val headSha = if (isPr) fetchPullHeadSha(owner, repo, number, sourceHost) else null
                    Result.success(issueDto.toRepoIssueDetail(commentsDeferred.await(), isPullRequest = isPr, headSha = headSha))
                }
            } catch (e: RateLimitException) {
                Result.failure(e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error("Failed to fetch issue $owner/$repo#$number: ${e.message}")
                Result.failure(e)
            }
        }

    override suspend fun getSecurityOverview(
        owner: String,
        repo: String,
        sourceHost: String?,
    ): Result<SecurityOverview> =
        withContext(Dispatchers.IO) {
            try {
                coroutineScope {
                    val advisoriesDeferred =
                        async {
                            if (normalizeForgejoHost(sourceHost) == null) {
                                fetchAdvisories(owner, repo)
                            } else {
                                Result.success(emptyList())
                            }
                        }
                    val policyDeferred = async { fetchSecurityPolicy(owner, repo, sourceHost) }
                    val advisories = advisoriesDeferred.await()
                    val policy = policyDeferred.await()
                    if (advisories.isFailure && policy.isFailure) {
                        throw advisories.exceptionOrNull()
                            ?: policy.exceptionOrNull()
                            ?: IllegalStateException("Security overview unavailable")
                    }
                    Result.success(
                        SecurityOverview(
                            advisories = advisories.getOrDefault(emptyList()),
                            securityPolicyMarkdown = policy.getOrNull(),
                        ),
                    )
                }
            } catch (e: RateLimitException) {
                Result.failure(e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error("Failed to fetch security overview for $owner/$repo: ${e.message}")
                Result.failure(e)
            }
        }

    override suspend fun addIssueComment(
        owner: String,
        repo: String,
        number: Int,
        body: String,
        sourceHost: String?,
    ): Result<IssueComment> =
        withContext(Dispatchers.IO) {
            try {
                hostHttp(
                    sourceHost = sourceHost,
                    operationId = "repo-comment:$owner/$repo#$number",
                    userInitiated = true,
                    request = { client, apiBase ->
                        client.post("$apiBase/repos/$owner/$repo/issues/$number/comments") {
                            contentType(ContentType.Application.Json)
                            setBody(CreateCommentRequest(body = body))
                        }
                    },
                    decode = { response ->
                        if (!response.status.isSuccess()) {
                            Result.failure(authAwareError(response.status.value, "Failed to post comment"))
                        } else {
                            Result.success(response.body<IssueCommentDto>().toIssueComment())
                        }
                    },
                )
            } catch (e: RateLimitException) {
                Result.failure(e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error("Failed to post comment on $owner/$repo#$number: ${e.message}")
                Result.failure(e)
            }
        }

    override suspend fun createIssue(
        owner: String,
        repo: String,
        title: String,
        body: String,
        sourceHost: String?,
    ): Result<Int> =
        withContext(Dispatchers.IO) {
            try {
                hostHttp(
                    sourceHost = sourceHost,
                    operationId = "repo-create-issue:$owner/$repo",
                    userInitiated = true,
                    request = { client, apiBase ->
                        client.post("$apiBase/repos/$owner/$repo/issues") {
                            contentType(ContentType.Application.Json)
                            setBody(CreateIssueRequest(title = title, body = body))
                        }
                    },
                    decode = { response ->
                        if (!response.status.isSuccess()) {
                            Result.failure(authAwareError(response.status.value, "Failed to create issue"))
                        } else {
                            Result.success(response.body<IssueDto>().number)
                        }
                    },
                )
            } catch (e: RateLimitException) {
                Result.failure(e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error("Failed to create issue on $owner/$repo: ${e.message}")
                Result.failure(e)
            }
        }

    override suspend fun reactToIssue(
        owner: String,
        repo: String,
        number: Int,
        sourceHost: String?,
    ): Result<Boolean> = postReaction("/repos/$owner/$repo/issues/$number/reactions", sourceHost)

    override suspend fun reactToComment(
        owner: String,
        repo: String,
        commentId: Long,
        sourceHost: String?,
    ): Result<Boolean> = postReaction("/repos/$owner/$repo/issues/comments/$commentId/reactions", sourceHost)

    override suspend fun getPullRequests(
        owner: String,
        repo: String,
        state: IssueState,
        page: Int,
        sourceHost: String?,
    ): Result<List<RepoPullRequest>> =
        withContext(Dispatchers.IO) {
            val isForgejo = normalizeForgejoHost(sourceHost) != null
            try {
                hostHttp(
                    sourceHost = sourceHost,
                    operationId = "repo-pulls:$owner/$repo:$page",
                    userInitiated = page == 1,
                    request = { client, apiBase ->
                        client.get("$apiBase/repos/$owner/$repo/pulls") {
                            parameter("state", state.toApiValue())
                            parameter(if (isForgejo) "limit" else "per_page", PER_PAGE)
                            parameter("page", page)
                            if (!isForgejo) {
                                parameter("sort", "created")
                                parameter("direction", "desc")
                            }
                        }
                    },
                    decode = { response ->
                        if (!response.status.isSuccess()) {
                            HttpStatusException
                                .fromResponse(response)
                                .toRateLimitExceptionOrNull()
                                ?.let { throw it }
                            Result.failure(Exception("Failed to fetch pull requests: ${response.status.description}"))
                        } else {
                            Result.success(response.body<List<PullRequestDto>>().map { it.toRepoPullRequest() })
                        }
                    },
                )
            } catch (e: RateLimitException) {
                Result.failure(e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error("Failed to fetch pull requests for $owner/$repo: ${e.message}")
                Result.failure(e)
            }
        }

    override suspend fun getOpenCollaborationCounts(
        owner: String,
        repo: String,
        knownOpenIssuesCount: Int?,
        sourceHost: String?,
    ): Result<RepoCollaborationCounts> =
        withContext(Dispatchers.IO) { openCountsFetcher.fetchOpenCounts(owner, repo, knownOpenIssuesCount, sourceHost) }

    override suspend fun listRefs(
        owner: String,
        repo: String,
        sourceHost: String?,
    ): Result<List<RepoRefItem>> = withContext(Dispatchers.IO) { codeFetcher.listRefs(owner, repo, sourceHost) }

    override suspend fun getDirectoryEntries(
        owner: String,
        repo: String,
        path: String,
        ref: String?,
        sourceHost: String?,
    ): Result<List<RepoTreeEntry>> = withContext(Dispatchers.IO) { codeFetcher.getDirectoryEntries(owner, repo, path, ref, sourceHost) }

    override suspend fun getFileContent(
        owner: String,
        repo: String,
        path: String,
        ref: String,
        sourceHost: String?,
        isPrivateRepo: Boolean,
    ): Result<RepoFileContent> =
        withContext(Dispatchers.IO) {
            codeFetcher.getFileContent(owner, repo, path, ref, sourceHost, isPrivateRepo)
        }

    override suspend fun compareRefs(
        owner: String,
        repo: String,
        baseRef: String,
        headRef: String,
        sourceHost: String?,
    ): Result<RepoCompareResult> = withContext(Dispatchers.IO) { codeFetcher.compareRefs(owner, repo, baseRef, headRef, sourceHost) }

    @Suppress("LongParameterList")
    override suspend fun toggleReaction(
        owner: String,
        repo: String,
        targetNodeId: String?,
        issueNumber: Int?,
        commentId: Long?,
        reaction: ReactionKind,
        remove: Boolean,
        sourceHost: String?,
    ): Result<Boolean> =
        withContext(Dispatchers.IO) {
            discussionClient.toggleReaction(owner, repo, targetNodeId, issueNumber, commentId, reaction, remove, sourceHost)
        }

    override suspend fun editIssueComment(
        owner: String,
        repo: String,
        commentId: Long,
        body: String,
        sourceHost: String?,
    ): Result<IssueComment> = withContext(Dispatchers.IO) { discussionClient.editIssueComment(owner, repo, commentId, body, sourceHost) }

    override suspend fun setIssueState(
        owner: String,
        repo: String,
        number: Int,
        state: IssueState,
        sourceHost: String?,
    ): Result<Unit> = withContext(Dispatchers.IO) { discussionClient.setIssueState(owner, repo, number, state, sourceHost) }

    override suspend fun getFailedCiChecks(
        owner: String,
        repo: String,
        commitSha: String,
        sourceHost: String?,
    ): Result<List<CiFailureSummary>> =
        withContext(Dispatchers.IO) { discussionClient.getFailedCiChecks(owner, repo, commitSha, sourceHost) }

    @Suppress("LongParameterList")
    override suspend fun uploadGithubAttachment(
        owner: String,
        repo: String,
        repoId: Long,
        viewerLogin: String,
        permissions: RepoPermissions?,
        attachment: AttachmentPayload,
        confirmedAssetsRepo: Boolean,
    ): AttachmentUploadOutcome =
        withContext(Dispatchers.IO) {
            val resolvedMeta =
                if (repoId <= 0L || permissions == null) {
                    hostHttp(
                        sourceHost = null,
                        operationId = "repo-meta:$owner/$repo",
                        userInitiated = true,
                        request = { client, apiBase -> client.get("$apiBase/repos/$owner/$repo") },
                        decode = ::decodeGithubRepoMeta,
                    )
                } else {
                    repoId to permissions
                }
            attachmentCoordinator.uploadGithubAttachment(
                repoId = resolvedMeta?.first ?: repoId,
                viewerLogin = viewerLogin,
                permissions = resolvedMeta?.second ?: permissions,
                attachment = attachment,
                confirmedAssetsRepo = confirmedAssetsRepo,
            )
        }

    private suspend fun fetchPullHeadSha(
        owner: String,
        repo: String,
        number: Int,
        sourceHost: String?,
    ): String? =
        try {
            hostHttp(
                sourceHost = sourceHost,
                operationId = "repo-pull-head:$owner/$repo#$number",
                userInitiated = true,
                request = { client, apiBase -> client.get("$apiBase/repos/$owner/$repo/pulls/$number") },
                decode = ::decodePullHeadSha,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    override suspend fun submitForgejoCommentWithAttachment(draft: ForgejoAttachmentDraft): ForgejoAttachmentSubmitResult =
        withContext(Dispatchers.IO) {
            attachmentCoordinator.submitForgejoCommentWithAttachment(draft)
        }

    private fun IssueDto.toRepoIssueDetail(
        comments: List<IssueComment>,
        isPullRequest: Boolean = false,
        headSha: String? = null,
    ): RepoIssueDetail =
        RepoIssueDetail(
            number = number,
            title = title,
            state = state.toIssueState(),
            authorLogin = user?.login.orEmpty(),
            authorAvatarUrl = user?.avatarUrl,
            bodyMarkdown = body.orEmpty(),
            createdAt = createdAt,
            labels = labels.map { it.toIssueLabel() },
            comments = comments,
            reactionThumbsUp = reactions?.plusOne ?: 0,
            isPullRequest = isPullRequest,
            headSha = headSha,
        )

    private suspend fun fetchAdvisories(
        owner: String,
        repo: String,
    ): Result<List<SecurityAdvisory>> =
        try {
            hostHttp(
                sourceHost = null,
                operationId = "repo-advisories:$owner/$repo",
                userInitiated = true,
                request = { client, apiBase ->
                    client.get("$apiBase/repos/$owner/$repo/security-advisories") {
                        parameter("per_page", PER_PAGE)
                        parameter("state", "published")
                    }
                },
                decode = { response ->
                    if (!response.status.isSuccess()) {
                        Result.failure(Exception("Failed to fetch security advisories: ${response.status.description}"))
                    } else {
                        Result.success(response.body<List<SecurityAdvisoryDto>>().map { it.toSecurityAdvisory() })
                    }
                },
            )
        } catch (e: RateLimitException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("Failed to fetch advisories for $owner/$repo: ${e.message}")
            Result.failure(e)
        }

    @Suppress("NestedBlockDepth")
    private suspend fun fetchSecurityPolicy(
        owner: String,
        repo: String,
        sourceHost: String?,
    ): Result<String?> {
        var lastFailure: Throwable? = null
        for (path in SECURITY_PATHS) {
            try {
                val decodedResult =
                    hostHttp(
                        sourceHost = sourceHost,
                        operationId = "repo-security-policy:$owner/$repo:$path",
                        userInitiated = true,
                        request = { client, apiBase -> client.get("$apiBase/repos/$owner/$repo/contents/$path") },
                        decode = { response ->
                            if (!response.status.isSuccess()) {
                                Result.success<String?>(null)
                            } else {
                                val dto: RepoContentDto = response.body()
                                Result.success(
                                    dto.content
                                        ?.let { Base64.Mime.decode(it).decodeToString() }
                                        ?.takeIf { it.isNotBlank() },
                                )
                            }
                        },
                    )
                val decoded = decodedResult.getOrNull()
                if (decodedResult.isSuccess) {
                    if (decoded != null) return Result.success(decoded)
                } else {
                    lastFailure = decodedResult.exceptionOrNull()
                }
            } catch (e: RateLimitException) {
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warn("Failed to read $path for $owner/$repo: ${e.message}")
                lastFailure = e
            }
        }
        return lastFailure?.let { Result.failure(it) } ?: Result.success(null)
    }

    private suspend fun postReaction(
        path: String,
        sourceHost: String?,
    ): Result<Boolean> =
        withContext(Dispatchers.IO) {
            try {
                hostHttp(
                    sourceHost = sourceHost,
                    operationId = "repo-reaction:$path",
                    userInitiated = true,
                    request = { client, apiBase ->
                        client.post("$apiBase$path") {
                            contentType(ContentType.Application.Json)
                            setBody(CreateReactionRequest(content = "+1"))
                        }
                    },
                    decode = { response ->
                        if (response.status.isSuccess()) {
                            Result.success(response.status == HttpStatusCode.Created)
                        } else {
                            Result.failure(authAwareError(response.status.value, "Failed to add reaction"))
                        }
                    },
                )
            } catch (e: RateLimitException) {
                Result.failure(e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun authAwareError(
        statusCode: Int,
        fallback: String,
    ): Exception =
        when (statusCode) {
            HTTP_UNAUTHORIZED -> Exception("Authentication required. Please sign in.")
            HTTP_FORBIDDEN -> Exception("$fallback (forbidden: missing permission or rate-limited).")
            else -> Exception(fallback)
        }

    companion object {
        private const val OWNER = "RepoPagesRepository"
        private const val PER_PAGE = 30
        private const val COMMENTS_PER_PAGE = 100
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
        private val SECURITY_PATHS =
            listOf(
                "SECURITY.md",
                ".github/SECURITY.md",
                "docs/SECURITY.md",
            )
    }
}

private val repoMetaJsonTopLevel = Json { ignoreUnknownKeys = true }

private suspend fun decodePullHeadSha(response: HttpResponse): String? {
    if (!response.status.isSuccess()) return null
    val obj = repoMetaJsonTopLevel.parseToJsonElement(response.bodyAsText()) as? JsonObject
    return (obj?.get("head") as? JsonObject)
        ?.get("sha")
        ?.jsonPrimitive
        ?.contentOrNull
        ?.takeIf { it.isNotBlank() }
}

private suspend fun decodeGithubRepoMeta(response: HttpResponse): Pair<Long, RepoPermissions>? {
    val obj =
        if (response.status.isSuccess()) {
            repoMetaJsonTopLevel.parseToJsonElement(response.bodyAsText()) as? JsonObject
        } else {
            null
        }
    return obj?.let { parsed ->
        val id = parsed["id"]?.jsonPrimitive?.longOrNull ?: 0L
        val permsObj = parsed["permissions"] as? JsonObject
        val perms =
            RepoPermissions(
                admin = permsObj?.get("admin")?.jsonPrimitive?.booleanOrNull ?: false,
                maintain = permsObj?.get("maintain")?.jsonPrimitive?.booleanOrNull ?: false,
                push = permsObj?.get("push")?.jsonPrimitive?.booleanOrNull ?: false,
                triage = permsObj?.get("triage")?.jsonPrimitive?.booleanOrNull ?: false,
                pull = permsObj?.get("pull")?.jsonPrimitive?.booleanOrNull ?: true,
            )
        id to perms
    }
}

internal fun HttpStatusException.toRateLimitExceptionOrNull(): RateLimitException? {
    if (!isRateLimitedResponse) return null
    return RateLimitException(
        rateLimitInfo =
            RateLimitInfo(
                limit = limit ?: 0,
                remaining = remaining ?: 0,
                resetTimestamp = resetEpochSeconds ?: 0L,
                resource = "repo-pages",
                retryAfterSeconds = retryAfterSeconds,
                serverDateHeader = httpDateHeader,
                retryAfterHeader = retryAfterHeader,
            ),
    )
}
