package zed.rainxch.repopages.data.repository

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import zed.rainxch.core.data.network.ForgejoClientRegistry
import zed.rainxch.core.data.network.GatewayNetworkRunner
import zed.rainxch.core.data.scheduling.NetworkGateway
import zed.rainxch.core.data.scheduling.NetworkSource
import zed.rainxch.core.data.scheduling.NetworkTrafficClass
import zed.rainxch.core.domain.model.account.HostNames
import zed.rainxch.core.domain.scheduling.TaskDemand
import zed.rainxch.repopages.domain.model.RepoCompareResult
import zed.rainxch.repopages.domain.model.RepoFileContent
import zed.rainxch.repopages.domain.model.RepoFileContentStatus
import zed.rainxch.repopages.domain.model.RepoRefItem
import zed.rainxch.repopages.domain.model.RepoRefKind
import zed.rainxch.repopages.domain.model.RepoTreeEntry
import zed.rainxch.repopages.domain.model.RepoTreeEntryType
import zed.rainxch.repopages.domain.model.UnifiedDiffFile
import zed.rainxch.repopages.domain.utils.UnifiedDiffParser
import kotlin.io.encoding.Base64

@Suppress("TooManyFunctions", "TooGenericExceptionCaught")
internal class RepoCodeAndCompareFetcher(
    private val githubClientProvider: () -> HttpClient,
    private val rawClientProvider: () -> HttpClient,
    private val forgejoClientRegistry: ForgejoClientRegistry?,
    private val networkRunner: GatewayNetworkRunner,
    private val gateway: NetworkGateway?,
) {
    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

    suspend fun listRefs(
        owner: String,
        repo: String,
        sourceHost: String?,
    ): Result<List<RepoRefItem>> =
        try {
            val host = normalizeForgejoHost(sourceHost)
            val refs =
                coroutineScope {
                    val branchesDeferred = async { fetchRefKind(owner, repo, host, RepoRefKind.BRANCH) }
                    val tagsDeferred = async { fetchRefKind(owner, repo, host, RepoRefKind.TAG) }
                    branchesDeferred.await() + tagsDeferred.await()
                }
            Result.success(refs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    suspend fun getDirectoryEntries(
        owner: String,
        repo: String,
        path: String,
        ref: String?,
        sourceHost: String?,
    ): Result<List<RepoTreeEntry>> =
        try {
            val host = normalizeForgejoHost(sourceHost)
            val cleanPath = path.trim('/')
            val suffix = if (cleanPath.isEmpty()) "" else "/$cleanPath"
            val body =
                if (host == null) {
                    networkRunner.runGithubHttp(
                        owner = OWNER,
                        operationId = "repo-tree:$owner/$repo:$cleanPath",
                        source = NetworkSource.Details,
                        trafficClass = NetworkTrafficClass.InteractiveUi,
                        demand = TaskDemand.ForegroundNeeded,
                        userInitiated = true,
                        request = {
                            githubClientProvider().get("https://api.github.com/repos/$owner/$repo/contents$suffix") {
                                ref?.takeIf { it.isNotBlank() }?.let { parameter("ref", it) }
                            }
                        },
                        decode = { response ->
                            if (!response.status.isSuccess()) error("HTTP ${response.status.value}")
                            response.bodyAsText()
                        },
                    )
                } else {
                    val registry = forgejoClientRegistry ?: error("Forgejo registry unavailable")
                    runForgejoText(
                        host = host,
                        operationId = "repo-fj-tree:$host:$owner/$repo:$cleanPath",
                    ) {
                        val client = registry.clientFor(host)
                        client.httpClient.get("${client.apiBaseUrl}/repos/$owner/$repo/contents$suffix") {
                            ref?.takeIf { it.isNotBlank() }?.let { parameter("ref", it) }
                        }
                    }
                }
            Result.success(parseTreeEntries(json, body))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    @Suppress("LongParameterList", "ReturnCount")
    suspend fun getFileContent(
        owner: String,
        repo: String,
        path: String,
        ref: String,
        sourceHost: String?,
        isPrivateRepo: Boolean,
    ): Result<RepoFileContent> =
        try {
            val host = normalizeForgejoHost(sourceHost)
            val cleanPath = path.trim('/')
            val meta = fetchFileMetadata(owner, repo, cleanPath, ref, host)
            if (meta.sizeBytes > MAX_TEXT_FILE_BYTES) {
                return Result.success(
                    RepoFileContent(
                        path = cleanPath,
                        ref = ref,
                        sizeBytes = meta.sizeBytes,
                        status = RepoFileContentStatus.TOO_LARGE,
                        downloadUrl = meta.downloadUrl,
                    ),
                )
            }
            val bytes =
                resolveFileBytes(
                    owner = owner,
                    repo = repo,
                    cleanPath = cleanPath,
                    ref = ref,
                    host = host,
                    meta = meta,
                    isPrivateRepo = isPrivateRepo,
                )
            Result.success(classifyFileBytes(cleanPath, ref, bytes, meta.downloadUrl))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    suspend fun compareRefs(
        owner: String,
        repo: String,
        baseRef: String,
        headRef: String,
        sourceHost: String?,
    ): Result<RepoCompareResult> =
        try {
            val host = normalizeForgejoHost(sourceHost)
            val spec = UnifiedDiffParser.buildCompareSpec(baseRef, headRef)
            val result =
                if (host == null) {
                    compareGithub(owner, repo, baseRef, headRef, spec)
                } else {
                    compareForgejo(host, owner, repo, baseRef, headRef, spec)
                }
            Result.success(result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    private suspend fun fetchRefKind(
        owner: String,
        repo: String,
        host: String?,
        kind: RepoRefKind,
    ): List<RepoRefItem> {
        val segment = if (kind == RepoRefKind.BRANCH) "branches" else "tags"
        val body =
            when {
                host == null -> {
                    networkRunner.runGithubHttp(
                        owner = OWNER,
                        operationId = "repo-$segment:$owner/$repo",
                        source = NetworkSource.Details,
                        trafficClass = NetworkTrafficClass.InteractiveUi,
                        demand = TaskDemand.ForegroundNeeded,
                        userInitiated = true,
                        request = {
                            githubClientProvider().get("https://api.github.com/repos/$owner/$repo/$segment") {
                                parameter("per_page", REFS_PER_PAGE)
                            }
                        },
                        decode = { response -> if (response.status.isSuccess()) response.bodyAsText() else "[]" },
                    )
                }

                forgejoClientRegistry != null -> {
                    runForgejoTextOrEmpty(host, "repo-fj-$segment:$host:$owner/$repo") {
                        val client = forgejoClientRegistry.clientFor(host)
                        client.httpClient.get("${client.apiBaseUrl}/repos/$owner/$repo/$segment") {
                            parameter("limit", REFS_PER_PAGE)
                        }
                    }
                }

                else -> {
                    "[]"
                }
            }
        val array = json.parseToJsonElement(body) as? JsonArray
        return array.orEmpty().mapNotNull { elem ->
            val obj = elem as? JsonObject
            val name = obj?.optString("name")
            if (obj != null && name != null) {
                val sha = (obj["commit"] as? JsonObject)?.optString("sha").orEmpty()
                RepoRefItem(name = name, commitSha = sha, kind = kind)
            } else {
                null
            }
        }
    }

    private suspend fun fetchFileMetadata(
        owner: String,
        repo: String,
        cleanPath: String,
        ref: String,
        host: String?,
    ): FileMeta {
        val body =
            if (host == null) {
                networkRunner.runGithubHttp(
                    owner = OWNER,
                    operationId = "repo-file-meta:$owner/$repo:$cleanPath",
                    source = NetworkSource.Details,
                    trafficClass = NetworkTrafficClass.InteractiveUi,
                    demand = TaskDemand.ForegroundNeeded,
                    userInitiated = true,
                    request = {
                        githubClientProvider().get("https://api.github.com/repos/$owner/$repo/contents/$cleanPath") {
                            if (ref.isNotBlank()) parameter("ref", ref)
                        }
                    },
                    decode = { response ->
                        if (!response.status.isSuccess()) error("HTTP ${response.status.value}")
                        response.bodyAsText()
                    },
                )
            } else {
                val registry = forgejoClientRegistry ?: error("Forgejo registry unavailable")
                runForgejoText(host, "repo-fj-file-meta:$host:$owner/$repo:$cleanPath") {
                    val client = registry.clientFor(host)
                    client.httpClient.get("${client.apiBaseUrl}/repos/$owner/$repo/contents/$cleanPath") {
                        if (ref.isNotBlank()) parameter("ref", ref)
                    }
                }
            }
        val obj = json.parseToJsonElement(body) as? JsonObject ?: error("Unexpected file metadata payload")
        return FileMeta(
            sizeBytes = obj["size"]?.jsonPrimitive?.longOrNull ?: 0L,
            downloadUrl = obj.optString("download_url"),
            base64Content = obj.optString("content"),
        )
    }

    @Suppress("LongParameterList")
    private suspend fun resolveFileBytes(
        owner: String,
        repo: String,
        cleanPath: String,
        ref: String,
        host: String?,
        meta: FileMeta,
        isPrivateRepo: Boolean,
    ): ByteArray {
        val publicRaw =
            if (host == null && !isPrivateRepo && !meta.downloadUrl.isNullOrBlank()) {
                fetchPublicRawBytes(meta.downloadUrl, cleanPath)
            } else {
                null
            }
        val decodedInline = if (publicRaw == null) meta.base64Content?.let { Base64.Mime.decode(it) } else null
        return publicRaw
            ?: decodedInline
            ?: fetchApiRawBytes(owner, repo, cleanPath, ref, host)
    }

    private suspend fun fetchApiRawBytes(
        owner: String,
        repo: String,
        cleanPath: String,
        ref: String,
        host: String?,
    ): ByteArray =
        if (host == null) {
            networkRunner.runGithubHttp(
                owner = OWNER,
                operationId = "repo-file-raw:$owner/$repo:$cleanPath",
                source = NetworkSource.Details,
                trafficClass = NetworkTrafficClass.InteractiveUi,
                demand = TaskDemand.ForegroundNeeded,
                userInitiated = true,
                request = {
                    githubClientProvider().get("https://api.github.com/repos/$owner/$repo/contents/$cleanPath") {
                        header(HttpHeaders.Accept, "application/vnd.github.raw+json")
                        if (ref.isNotBlank()) parameter("ref", ref)
                    }
                },
                decode = { response ->
                    if (!response.status.isSuccess()) error("HTTP ${response.status.value}")
                    response.bodyAsBytes()
                },
            )
        } else {
            val registry = forgejoClientRegistry ?: error("Forgejo registry unavailable")
            networkRunner.runHostHttp(
                host = host,
                credentialGroup = gateway?.forgejoCredentialGroup(host) ?: "forgejo:$host:anon",
                sourceKey = host,
                owner = OWNER,
                operationId = "repo-fj-file-raw:$host:$owner/$repo:$cleanPath",
                source = NetworkSource.Details,
                trafficClass = NetworkTrafficClass.InteractiveUi,
                demand = TaskDemand.ForegroundNeeded,
                userInitiated = true,
                request = {
                    val client = registry.clientFor(host)
                    client.httpClient.get("${client.apiBaseUrl}/repos/$owner/$repo/raw/$cleanPath") {
                        if (ref.isNotBlank()) parameter("ref", ref)
                    }
                },
                decode = { response ->
                    if (!response.status.isSuccess()) error("HTTP ${response.status.value}")
                    response.bodyAsBytes()
                },
            )
        }

    private suspend fun fetchPublicRawBytes(
        rawUrl: String,
        cleanPath: String,
    ): ByteArray? =
        try {
            networkRunner.runRawGithubHttp(
                rawUrl = rawUrl,
                sourcePrefix = "repo-raw",
                owner = OWNER,
                operationId = "repo-raw-download:$cleanPath",
                source = NetworkSource.Details,
                trafficClass = NetworkTrafficClass.InteractiveUi,
                demand = TaskDemand.ForegroundNeeded,
                userInitiated = true,
                request = { targetUrl -> rawClientProvider().get(targetUrl) },
                decode = { response -> if (response.status.isSuccess()) response.bodyAsBytes() else null },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    private suspend fun compareGithub(
        owner: String,
        repo: String,
        baseRef: String,
        headRef: String,
        spec: String,
    ): RepoCompareResult {
        val body =
            networkRunner.runGithubHttp(
                owner = OWNER,
                operationId = "repo-compare:$owner/$repo:$spec",
                source = NetworkSource.Details,
                trafficClass = NetworkTrafficClass.InteractiveUi,
                demand = TaskDemand.ForegroundNeeded,
                userInitiated = true,
                request = {
                    githubClientProvider().get("https://api.github.com/repos/$owner/$repo/compare/$spec")
                },
                decode = { response ->
                    if (!response.status.isSuccess()) error("Compare HTTP ${response.status.value}")
                    response.bodyAsText()
                },
            )
        val root = json.parseToJsonElement(body) as? JsonObject ?: error("Invalid compare JSON")
        val files =
            (root["files"] as? JsonArray).orEmpty().mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val filename = obj.optString("filename") ?: return@mapNotNull null
                UnifiedDiffFile(
                    path = filename,
                    previousPath = obj.optString("previous_filename"),
                    status = obj.optString("status") ?: "modified",
                    additions = obj["additions"]?.jsonPrimitive?.intOrNull ?: 0,
                    deletions = obj["deletions"]?.jsonPrimitive?.intOrNull ?: 0,
                    patch = obj.optString("patch").orEmpty(),
                )
            }
        return RepoCompareResult(
            baseRef = baseRef,
            headRef = headRef,
            aheadBy = root["ahead_by"]?.jsonPrimitive?.intOrNull ?: 0,
            behindBy = root["behind_by"]?.jsonPrimitive?.intOrNull ?: 0,
            totalCommits = root["total_commits"]?.jsonPrimitive?.intOrNull ?: 0,
            files = files,
            permissionDelta = UnifiedDiffParser.extractManifestPermissionDelta(files),
        )
    }

    @Suppress("LongParameterList")
    private suspend fun compareForgejo(
        host: String,
        owner: String,
        repo: String,
        baseRef: String,
        headRef: String,
        spec: String,
    ): RepoCompareResult =
        coroutineScope {
            val registry = forgejoClientRegistry ?: error("Forgejo registry unavailable")
            val jsonDeferred =
                async {
                    runForgejoTextOrEmpty(host, "repo-fj-compare-json:$host:$owner/$repo:$spec") {
                        val client = registry.clientFor(host)
                        client.httpClient.get("${client.apiBaseUrl}/repos/$owner/$repo/compare/$spec")
                    }
                }
            val diffDeferred =
                async {
                    runForgejoTextOrEmpty(host, "repo-fj-compare-diff:$host:$owner/$repo:$spec") {
                        val client = registry.clientFor(host)
                        val siteBase = client.apiBaseUrl.removeSuffix("/api/v1").trimEnd('/')
                        client.httpClient.get("$siteBase/$owner/$repo/compare/$spec.diff")
                    }
                }
            val jsonText = jsonDeferred.await()
            val diffText = diffDeferred.await()
            val parsedFiles = UnifiedDiffParser.parseRawDiff(diffText)
            val root = runCatching { json.parseToJsonElement(jsonText) as? JsonObject }.getOrNull()
            val totalCommits =
                root?.get("total_commits")?.jsonPrimitive?.intOrNull
                    ?: (root?.get("commits") as? JsonArray)?.size
                    ?: 0
            RepoCompareResult(
                baseRef = baseRef,
                headRef = headRef,
                totalCommits = totalCommits,
                files = parsedFiles,
                permissionDelta = UnifiedDiffParser.extractManifestPermissionDelta(parsedFiles),
            )
        }

    private suspend fun runForgejoText(
        host: String,
        operationId: String,
        request: suspend () -> io.ktor.client.statement.HttpResponse,
    ): String =
        networkRunner.runHostHttp(
            host = host,
            credentialGroup = gateway?.forgejoCredentialGroup(host) ?: "forgejo:$host:anon",
            sourceKey = host,
            owner = OWNER,
            operationId = operationId,
            source = NetworkSource.Details,
            trafficClass = NetworkTrafficClass.InteractiveUi,
            demand = TaskDemand.ForegroundNeeded,
            userInitiated = true,
            request = request,
            decode = { response ->
                if (!response.status.isSuccess()) error("Forgejo HTTP ${response.status.value}")
                response.bodyAsText()
            },
        )

    private suspend fun runForgejoTextOrEmpty(
        host: String,
        operationId: String,
        request: suspend () -> io.ktor.client.statement.HttpResponse,
    ): String =
        try {
            runForgejoText(host, operationId, request)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ""
        }

    private data class FileMeta(
        val sizeBytes: Long,
        val downloadUrl: String?,
        val base64Content: String?,
    )

    private companion object {
        const val OWNER = "RepoCodeFetcher"
        const val MAX_TEXT_FILE_BYTES = 512L * 1024L
        const val REFS_PER_PAGE = 50
    }
}

internal fun normalizeForgejoHost(sourceHost: String?): String? =
    sourceHost
        ?.let(HostNames::normalize)
        ?.takeIf { it.isNotEmpty() && it != "github.com" && it != GatewayNetworkRunner.GITHUB_HOST }

private fun classifyFileBytes(
    path: String,
    ref: String,
    bytes: ByteArray,
    downloadUrl: String?,
): RepoFileContent =
    when {
        bytes.size.toLong() > MAX_INLINE_BYTES -> {
            RepoFileContent(path, ref, bytes.size.toLong(), RepoFileContentStatus.TOO_LARGE, downloadUrl = downloadUrl)
        }

        bytes.any { it == 0.toByte() } -> {
            RepoFileContent(path, ref, bytes.size.toLong(), RepoFileContentStatus.BINARY, downloadUrl = downloadUrl)
        }

        else -> {
            RepoFileContent(
                path = path,
                ref = ref,
                sizeBytes = bytes.size.toLong(),
                status = RepoFileContentStatus.TEXT,
                text = bytes.decodeToString(),
                downloadUrl = downloadUrl,
            )
        }
    }

private fun parseTreeEntries(
    json: Json,
    body: String,
): List<RepoTreeEntry> {
    val array = json.parseToJsonElement(body) as? JsonArray ?: return emptyList()
    return array
        .mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val name = obj.optString("name") ?: return@mapNotNull null
            val entryPath = obj.optString("path") ?: name
            val type =
                when (obj.optString("type")?.lowercase()) {
                    "dir" -> RepoTreeEntryType.DIR
                    "symlink" -> RepoTreeEntryType.SYMLINK
                    "submodule" -> RepoTreeEntryType.SUBMODULE
                    else -> RepoTreeEntryType.FILE
                }
            RepoTreeEntry(
                name = name,
                path = entryPath,
                type = type,
                sizeBytes = obj["size"]?.jsonPrimitive?.longOrNull ?: 0L,
                downloadUrl = obj.optString("download_url"),
                sha = obj.optString("sha").orEmpty(),
            )
        }.sortedWith(compareBy<RepoTreeEntry> { it.type != RepoTreeEntryType.DIR }.thenBy { it.name.lowercase() })
}

private fun JsonObject.optString(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

private const val MAX_INLINE_BYTES = 512L * 1024L
