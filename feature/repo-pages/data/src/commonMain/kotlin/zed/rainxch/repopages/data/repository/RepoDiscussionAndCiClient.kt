package zed.rainxch.repopages.data.repository

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import zed.rainxch.core.data.network.ForgejoClientRegistry
import zed.rainxch.core.data.network.GatewayNetworkRunner
import zed.rainxch.core.data.network.runGithubGraphqlHttp
import zed.rainxch.core.data.scheduling.NetworkGateway
import zed.rainxch.core.data.scheduling.NetworkSource
import zed.rainxch.core.data.scheduling.NetworkTrafficClass
import zed.rainxch.core.domain.scheduling.TaskDemand
import zed.rainxch.repopages.data.dto.CreateCommentRequest
import zed.rainxch.repopages.data.dto.CreateReactionRequest
import zed.rainxch.repopages.data.dto.IssueCommentDto
import zed.rainxch.repopages.data.mappers.toApiValue
import zed.rainxch.repopages.data.mappers.toIssueComment
import zed.rainxch.repopages.domain.model.CiFailureSummary
import zed.rainxch.repopages.domain.model.IssueComment
import zed.rainxch.repopages.domain.model.IssueState
import zed.rainxch.repopages.domain.model.ReactionKind

@Suppress("TooGenericExceptionCaught")
internal class RepoDiscussionAndCiClient(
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

    @Suppress("LongParameterList")
    suspend fun toggleReaction(
        owner: String,
        repo: String,
        targetNodeId: String?,
        issueNumber: Int?,
        commentId: Long?,
        reaction: ReactionKind,
        remove: Boolean,
        sourceHost: String?,
    ): Result<Boolean> =
        try {
            val host = normalizeForgejoHost(sourceHost)
            val ok =
                when {
                    host != null -> {
                        toggleForgejoReaction(host, owner, repo, issueNumber, commentId, reaction, remove)
                    }

                    !targetNodeId.isNullOrBlank() -> {
                        toggleGithubGraphqlReaction(targetNodeId, reaction, remove)
                    }

                    else -> {
                        postGithubRestReaction(owner, repo, issueNumber, commentId, reaction)
                    }
                }
            Result.success(ok)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    suspend fun editIssueComment(
        owner: String,
        repo: String,
        commentId: Long,
        body: String,
        sourceHost: String?,
    ): Result<IssueComment> =
        try {
            val host = normalizeForgejoHost(sourceHost)
            val updated =
                if (host == null) {
                    networkRunner.runGithubHttp(
                        owner = OWNER,
                        operationId = "repo-edit-comment:$owner/$repo:$commentId",
                        source = NetworkSource.Details,
                        trafficClass = NetworkTrafficClass.InteractiveUi,
                        demand = TaskDemand.ForegroundNeeded,
                        userInitiated = true,
                        request = {
                            githubClientProvider().patch("https://api.github.com/repos/$owner/$repo/issues/comments/$commentId") {
                                contentType(ContentType.Application.Json)
                                setBody(CreateCommentRequest(body = body))
                            }
                        },
                        decode = { response ->
                            if (!response.status.isSuccess()) error("Edit comment HTTP ${response.status.value}")
                            response.body<IssueCommentDto>().toIssueComment()
                        },
                    )
                } else {
                    val registry = forgejoClientRegistry ?: error("Forgejo registry unavailable")
                    networkRunner.runHostHttp(
                        host = host,
                        credentialGroup = gateway?.forgejoCredentialGroup(host) ?: "forgejo:$host:anon",
                        sourceKey = host,
                        owner = OWNER,
                        operationId = "repo-fj-edit-comment:$host:$commentId",
                        source = NetworkSource.Details,
                        trafficClass = NetworkTrafficClass.InteractiveUi,
                        demand = TaskDemand.ForegroundNeeded,
                        userInitiated = true,
                        request = {
                            val client = registry.clientFor(host)
                            client.httpClient.patch("${client.apiBaseUrl}/repos/$owner/$repo/issues/comments/$commentId") {
                                contentType(ContentType.Application.Json)
                                setBody(CreateCommentRequest(body = body))
                            }
                        },
                        decode = { response ->
                            if (!response.status.isSuccess()) error("Edit Forgejo comment HTTP ${response.status.value}")
                            response.body<IssueCommentDto>().toIssueComment()
                        },
                    )
                }
            Result.success(updated)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    suspend fun setIssueState(
        owner: String,
        repo: String,
        number: Int,
        state: IssueState,
        sourceHost: String?,
    ): Result<Unit> =
        try {
            val host = normalizeForgejoHost(sourceHost)
            val payload = buildJsonObject { put("state", state.toApiValue()) }.toString()
            if (host == null) {
                networkRunner.runGithubHttp(
                    owner = OWNER,
                    operationId = "repo-issue-state:$owner/$repo#$number",
                    source = NetworkSource.Details,
                    trafficClass = NetworkTrafficClass.InteractiveUi,
                    demand = TaskDemand.ForegroundNeeded,
                    userInitiated = true,
                    request = {
                        githubClientProvider().patch("https://api.github.com/repos/$owner/$repo/issues/$number") {
                            contentType(ContentType.Application.Json)
                            setBody(payload)
                        }
                    },
                    decode = { response ->
                        if (!response.status.isSuccess()) error("Update issue state HTTP ${response.status.value}")
                    },
                )
            } else {
                val registry = forgejoClientRegistry ?: error("Forgejo registry unavailable")
                networkRunner.runHostHttp(
                    host = host,
                    credentialGroup = gateway?.forgejoCredentialGroup(host) ?: "forgejo:$host:anon",
                    sourceKey = host,
                    owner = OWNER,
                    operationId = "repo-fj-issue-state:$host:$owner/$repo#$number",
                    source = NetworkSource.Details,
                    trafficClass = NetworkTrafficClass.InteractiveUi,
                    demand = TaskDemand.ForegroundNeeded,
                    userInitiated = true,
                    request = {
                        val client = registry.clientFor(host)
                        client.httpClient.patch("${client.apiBaseUrl}/repos/$owner/$repo/issues/$number") {
                            contentType(ContentType.Application.Json)
                            setBody(payload)
                        }
                    },
                    decode = { response ->
                        if (!response.status.isSuccess()) error("Update Forgejo issue state HTTP ${response.status.value}")
                    },
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    suspend fun getFailedCiChecks(
        owner: String,
        repo: String,
        commitSha: String,
        sourceHost: String?,
    ): Result<List<CiFailureSummary>> =
        try {
            val host = normalizeForgejoHost(sourceHost)
            val failures =
                if (host == null) {
                    fetchGithubFailedCiChecks(owner, repo, commitSha)
                } else {
                    fetchForgejoFailedCommitStatuses(host, owner, repo, commitSha)
                }
            Result.success(failures)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    private suspend fun toggleGithubGraphqlReaction(
        subjectId: String,
        reaction: ReactionKind,
        remove: Boolean,
    ): Boolean {
        val mutation =
            if (remove) {
                "mutation(${"$"}id: ID!, ${"$"}content: ReactionContent!) { " +
                    "removeReaction(input: {subjectId: ${"$"}id, content: ${"$"}content}) { reaction { content } } }"
            } else {
                "mutation(${"$"}id: ID!, ${"$"}content: ReactionContent!) { " +
                    "addReaction(input: {subjectId: ${"$"}id, content: ${"$"}content}) { reaction { content } } }"
            }
        val payload =
            buildJsonObject {
                put("query", mutation)
                put(
                    "variables",
                    buildJsonObject {
                        put("id", subjectId)
                        put("content", reaction.graphqlContent)
                    },
                )
            }.toString()
        return networkRunner.runGithubGraphqlHttp(
            gateway = gateway,
            owner = OWNER,
            operationId = "repo-gql-reaction:${if (remove) "rm" else "add"}:${reaction.restValue}",
            source = NetworkSource.Details,
            request = {
                githubClientProvider().post(GITHUB_GRAPHQL_URL) {
                    header(HttpHeaders.Accept, "application/vnd.github+json")
                    contentType(ContentType.Application.Json)
                    setBody(payload)
                }
            },
            decode = { response ->
                if (!response.status.isSuccess()) error("Reaction GraphQL HTTP ${response.status.value}")
                val root = json.parseToJsonElement(response.bodyAsText()) as? JsonObject
                val hasErrors = (root?.get("errors") as? JsonArray)?.isNotEmpty() == true
                !hasErrors
            },
        )
    }

    private suspend fun postGithubRestReaction(
        owner: String,
        repo: String,
        issueNumber: Int?,
        commentId: Long?,
        reaction: ReactionKind,
    ): Boolean {
        val path =
            when {
                commentId != null -> "https://api.github.com/repos/$owner/$repo/issues/comments/$commentId/reactions"
                issueNumber != null -> "https://api.github.com/repos/$owner/$repo/issues/$issueNumber/reactions"
                else -> error("Either issueNumber or commentId is required")
            }
        return networkRunner.runGithubHttp(
            owner = OWNER,
            operationId = "repo-rest-reaction:${reaction.restValue}",
            source = NetworkSource.Details,
            trafficClass = NetworkTrafficClass.InteractiveUi,
            demand = TaskDemand.ForegroundNeeded,
            userInitiated = true,
            request = {
                githubClientProvider().post(path) {
                    contentType(ContentType.Application.Json)
                    setBody(CreateReactionRequest(content = reaction.restValue))
                }
            },
            decode = { response ->
                if (!response.status.isSuccess()) error("Reaction HTTP ${response.status.value}")
                true
            },
        )
    }

    @Suppress("LongParameterList")
    private suspend fun toggleForgejoReaction(
        host: String,
        owner: String,
        repo: String,
        issueNumber: Int?,
        commentId: Long?,
        reaction: ReactionKind,
        remove: Boolean,
    ): Boolean {
        val registry = forgejoClientRegistry ?: error("Forgejo registry unavailable")
        val suffix =
            when {
                commentId != null -> "/repos/$owner/$repo/issues/comments/$commentId/reactions"
                issueNumber != null -> "/repos/$owner/$repo/issues/$issueNumber/reactions"
                else -> error("Either issueNumber or commentId is required")
            }
        return networkRunner.runHostHttp(
            host = host,
            credentialGroup = gateway?.forgejoCredentialGroup(host) ?: "forgejo:$host:anon",
            sourceKey = host,
            owner = OWNER,
            operationId = "repo-fj-reaction:$host:${reaction.restValue}",
            source = NetworkSource.Details,
            trafficClass = NetworkTrafficClass.InteractiveUi,
            demand = TaskDemand.ForegroundNeeded,
            userInitiated = true,
            request = {
                val client = registry.clientFor(host)
                val url = "${client.apiBaseUrl}$suffix"
                if (remove) {
                    client.httpClient.delete(url) {
                        contentType(ContentType.Application.Json)
                        setBody(CreateReactionRequest(content = reaction.restValue))
                    }
                } else {
                    client.httpClient.post(url) {
                        contentType(ContentType.Application.Json)
                        setBody(CreateReactionRequest(content = reaction.restValue))
                    }
                }
            },
            decode = { response ->
                if (!response.status.isSuccess()) error("Forgejo reaction HTTP ${response.status.value}")
                true
            },
        )
    }

    private suspend fun fetchGithubFailedCiChecks(
        owner: String,
        repo: String,
        commitSha: String,
    ): List<CiFailureSummary> {
        val body =
            networkRunner.runGithubHttp(
                owner = OWNER,
                operationId = "repo-ci-checks:$owner/$repo:${commitSha.take(SHA_PREFIX_LEN)}",
                source = NetworkSource.Details,
                trafficClass = NetworkTrafficClass.InteractiveUi,
                demand = TaskDemand.ForegroundNeeded,
                userInitiated = true,
                request = {
                    githubClientProvider().get("https://api.github.com/repos/$owner/$repo/commits/$commitSha/check-runs")
                },
                decode = { response ->
                    if (!response.status.isSuccess()) error("Check runs HTTP ${response.status.value}")
                    response.bodyAsText()
                },
            )
        val root = json.parseToJsonElement(body) as? JsonObject
        val runs = (root?.get("check_runs") as? JsonArray).orEmpty()
        val failedRuns =
            runs.mapNotNull { elem ->
                val obj = elem as? JsonObject
                val conclusion = obj?.optText("conclusion")
                if (obj != null && conclusion != null && conclusion.equals("failure", ignoreCase = true)) {
                    val appSlug = (obj["app"] as? JsonObject)?.optText("slug")
                    FailedCheckRun(
                        id = obj["id"]?.jsonPrimitive?.longOrNull,
                        name = obj.optText("name") ?: "CI Check",
                        conclusion = conclusion,
                        isGithubActions = appSlug.equals("github-actions", ignoreCase = true),
                        htmlUrl = obj.optText("html_url"),
                    )
                } else {
                    null
                }
            }
        return failedRuns.map { run ->
            val failedSteps =
                if (run.isGithubActions && run.id != null) {
                    fetchGithubActionsFailedSteps(owner, repo, run.id)
                } else {
                    emptyList()
                }
            CiFailureSummary(
                checkName = run.name,
                jobId = run.id,
                conclusion = run.conclusion,
                failedSteps = failedSteps,
                htmlUrl = run.htmlUrl,
            )
        }
    }

    private suspend fun fetchGithubActionsFailedSteps(
        owner: String,
        repo: String,
        jobId: Long,
    ): List<String> =
        try {
            // GitHub check_run.id equals Actions job_id directly; one request yields failed step names.
            networkRunner.runGithubHttp(
                owner = OWNER,
                operationId = "repo-ci-job:$owner/$repo:$jobId",
                source = NetworkSource.Details,
                trafficClass = NetworkTrafficClass.InteractiveUi,
                demand = TaskDemand.ForegroundNeeded,
                userInitiated = true,
                request = {
                    githubClientProvider().get("https://api.github.com/repos/$owner/$repo/actions/jobs/$jobId")
                },
                decode = { response ->
                    if (!response.status.isSuccess()) {
                        emptyList()
                    } else {
                        val obj = json.parseToJsonElement(response.bodyAsText()) as? JsonObject
                        val steps = obj?.get("steps") as? JsonArray
                        steps.orEmpty().mapNotNull { stepElem ->
                            val step = stepElem as? JsonObject ?: return@mapNotNull null
                            val conclusion = step.optText("conclusion")
                            if (conclusion.equals("failure", ignoreCase = true)) step.optText("name") else null
                        }
                    }
                },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }

    private suspend fun fetchForgejoFailedCommitStatuses(
        host: String,
        owner: String,
        repo: String,
        commitSha: String,
    ): List<CiFailureSummary> {
        val registry = forgejoClientRegistry
        val body =
            if (registry == null) {
                "{}"
            } else {
                networkRunner.runHostHttp(
                    host = host,
                    credentialGroup = gateway?.forgejoCredentialGroup(host) ?: "forgejo:$host:anon",
                    sourceKey = host,
                    owner = OWNER,
                    operationId = "repo-fj-status:$host:${commitSha.take(SHA_PREFIX_LEN)}",
                    source = NetworkSource.Details,
                    trafficClass = NetworkTrafficClass.InteractiveUi,
                    demand = TaskDemand.ForegroundNeeded,
                    userInitiated = true,
                    request = {
                        val client = registry.clientFor(host)
                        client.httpClient.get("${client.apiBaseUrl}/repos/$owner/$repo/commits/$commitSha/status")
                    },
                    decode = { response -> if (response.status.isSuccess()) response.bodyAsText() else "{}" },
                )
            }
        val root = json.parseToJsonElement(body) as? JsonObject
        val statuses = (root?.get("statuses") as? JsonArray).orEmpty()
        return statuses.mapNotNull { elem ->
            val obj = elem as? JsonObject
            val state = obj?.optText("status") ?: obj?.optText("state")
            val isFailure = state != null && (state.equals("failure", ignoreCase = true) || state.equals("error", ignoreCase = true))
            if (obj != null && isFailure) {
                CiFailureSummary(
                    checkName = obj.optText("context") ?: "CI",
                    jobId = obj["id"]?.jsonPrimitive?.longOrNull,
                    conclusion = state,
                    failedSteps = listOfNotNull(obj.optText("description")),
                    htmlUrl = obj.optText("target_url"),
                )
            } else {
                null
            }
        }
    }

    private data class FailedCheckRun(
        val id: Long?,
        val name: String,
        val conclusion: String,
        val isGithubActions: Boolean,
        val htmlUrl: String?,
    )

    private companion object {
        const val OWNER = "RepoDiscussionCi"
        const val GITHUB_GRAPHQL_URL = "https://api.github.com/graphql"
        const val SHA_PREFIX_LEN = 8
    }
}

private fun JsonObject.optText(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
