package zed.rainxch.core.data.inbox

import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import zed.rainxch.core.data.data_source.TokenStore
import zed.rainxch.core.data.local.db.dao.InboxPollCursorDao
import zed.rainxch.core.data.local.db.dao.InboxThreadDao
import zed.rainxch.core.data.local.db.dao.parseInboxTimestampEpochMs
import zed.rainxch.core.data.local.db.entities.InboxPollCursorEntity
import zed.rainxch.core.data.network.ForgejoClientRegistry
import zed.rainxch.core.data.network.GatewayNetworkRunner
import zed.rainxch.core.data.network.runGithubSearchHttp
import zed.rainxch.core.data.scheduling.NetworkGateway
import zed.rainxch.core.data.scheduling.NetworkSource
import zed.rainxch.core.data.scheduling.NetworkTrafficClass
import zed.rainxch.core.domain.inbox.CrossRepoWorkItem
import zed.rainxch.core.domain.inbox.InboxRepository
import zed.rainxch.core.domain.inbox.InboxSyncResult
import zed.rainxch.core.domain.inbox.InboxSyncStatus
import zed.rainxch.core.domain.inbox.InboxThread
import zed.rainxch.core.domain.logging.KomiStoreLogger
import zed.rainxch.core.domain.repository.HostTokenRepository
import zed.rainxch.core.domain.scheduling.TaskDemand
import kotlin.time.Clock

@Suppress("TooManyFunctions", "LongParameterList")
class InboxRepositoryImpl(
    private val inboxThreadDao: InboxThreadDao,
    private val inboxPollCursorDao: InboxPollCursorDao,
    private val githubClientProvider: () -> HttpClient,
    private val tokenStore: TokenStore,
    private val forgejoClientRegistry: ForgejoClientRegistry?,
    private val hostTokenRepository: HostTokenRepository?,
    private val gateway: NetworkGateway?,
    private val logger: KomiStoreLogger,
) : InboxRepository {
    private val networkRunner = GatewayNetworkRunner(gateway, tokenStore)
    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

    override fun observeActiveThreads(): Flow<List<InboxThread>> =
        inboxThreadDao.observeActiveThreads().map { rows -> rows.map { it.toDomain() } }

    override fun observeArchivedThreads(): Flow<List<InboxThread>> =
        inboxThreadDao.observeArchivedThreads().map { rows -> rows.map { it.toDomain() } }

    override fun observeUnreadCount(): Flow<Int> =
        inboxThreadDao.observeActiveThreads().map { rows ->
            rows.count { row -> row.localUnreadOverride ?: row.remoteUnread }
        }

    override suspend fun syncNotifications(force: Boolean): InboxSyncResult =
        withContext(Dispatchers.IO) {
            val githubSignedIn = tokenStore.currentToken()?.accessToken?.isNotBlank() == true
            val forgejoHosts = configuredForgejoHosts()
            if (!githubSignedIn && forgejoHosts.isEmpty()) {
                return@withContext InboxSyncResult(status = InboxSyncStatus.NOT_SIGNED_IN)
            }

            val githubResult =
                if (githubSignedIn) {
                    syncGithubNotifications(force)
                } else {
                    null
                }
            val forgejoCount = syncForgejoNotifications(forgejoHosts, force)

            when {
                githubResult != null -> {
                    githubResult.copy(updatedCount = githubResult.updatedCount + forgejoCount)
                }

                forgejoCount > 0 -> {
                    InboxSyncResult(status = InboxSyncStatus.SYNCED, updatedCount = forgejoCount)
                }

                else -> {
                    InboxSyncResult(status = InboxSyncStatus.NOT_MODIFIED)
                }
            }
        }

    override suspend fun archiveLocally(
        host: String,
        threadId: String,
        archived: Boolean,
    ) = withContext(Dispatchers.IO) {
        inboxThreadDao.setLocalArchived(host.trim().lowercase(), threadId, archived)
    }

    override suspend fun toggleUnreadLocally(
        host: String,
        threadId: String,
        unread: Boolean,
    ) = withContext(Dispatchers.IO) {
        inboxThreadDao.setLocalUnreadOverride(host.trim().lowercase(), threadId, unread)
    }

    override suspend fun togglePinLocally(
        host: String,
        threadId: String,
        pinned: Boolean,
    ) = withContext(Dispatchers.IO) {
        inboxThreadDao.setLocalPinned(host.trim().lowercase(), threadId, pinned)
    }

    @Suppress("TooGenericExceptionCaught")
    override suspend fun markDoneRemotely(
        host: String,
        threadId: String,
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            val normalizedHost = host.trim().lowercase()
            try {
                if (normalizedHost == GITHUB_INBOX_HOST) {
                    networkRunner.runGithubHttp(
                        owner = OWNER,
                        operationId = "inbox-done:$threadId",
                        source = NetworkSource.Browse,
                        trafficClass = NetworkTrafficClass.InteractiveUi,
                        demand = TaskDemand.ForegroundNeeded,
                        userInitiated = true,
                        request = {
                            githubClientProvider().delete("https://api.github.com/notifications/threads/$threadId")
                        },
                        decode = { response ->
                            if (!response.status.isSuccess() && response.status != HttpStatusCode.ResetContent) {
                                error("Failed to mark notification done: HTTP ${response.status.value}")
                            }
                        },
                    )
                } else {
                    val registry = forgejoClientRegistry ?: error("Forgejo client registry unavailable")
                    networkRunner.runHostHttp(
                        host = normalizedHost,
                        credentialGroup = gateway?.forgejoCredentialGroup(normalizedHost) ?: "forgejo:$normalizedHost:anon",
                        sourceKey = normalizedHost,
                        owner = OWNER,
                        operationId = "inbox-fj-done:$normalizedHost:$threadId",
                        source = NetworkSource.Browse,
                        trafficClass = NetworkTrafficClass.InteractiveUi,
                        demand = TaskDemand.ForegroundNeeded,
                        userInitiated = true,
                        request = {
                            val client = registry.clientFor(normalizedHost)
                            client.httpClient.put("${client.apiBaseUrl}/notifications/threads/$threadId") {
                                parameter("status-type", "read")
                            }
                        },
                        decode = { response ->
                            if (!response.status.isSuccess()) {
                                error("Failed to mark Forgejo thread read: HTTP ${response.status.value}")
                            }
                        },
                    )
                }
                inboxThreadDao.setLocalArchived(normalizedHost, threadId, true)
                inboxThreadDao.setLocalUnreadOverride(normalizedHost, threadId, false)
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    @Suppress("TooGenericExceptionCaught")
    override suspend fun muteThreadRemotely(
        host: String,
        threadId: String,
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            val normalizedHost = host.trim().lowercase()
            try {
                if (normalizedHost == GITHUB_INBOX_HOST) {
                    networkRunner.runGithubHttp(
                        owner = OWNER,
                        operationId = "inbox-mute:$threadId",
                        source = NetworkSource.Browse,
                        trafficClass = NetworkTrafficClass.InteractiveUi,
                        demand = TaskDemand.ForegroundNeeded,
                        userInitiated = true,
                        request = {
                            githubClientProvider().put("https://api.github.com/notifications/threads/$threadId/subscription") {
                                contentType(ContentType.Application.Json)
                                setBody("""{"ignored":true}""")
                            }
                        },
                        decode = { response ->
                            if (!response.status.isSuccess()) {
                                error("Failed to mute thread: HTTP ${response.status.value}")
                            }
                        },
                    )
                }
                inboxThreadDao.setLocalArchived(normalizedHost, threadId, true)
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    override suspend fun getMyIssues(
        page: Int,
        perPage: Int,
    ): Result<List<CrossRepoWorkItem>> = fetchMyWorkItems(isPullRequest = false, page = page, perPage = perPage)

    override suspend fun getMyPullRequests(
        page: Int,
        perPage: Int,
    ): Result<List<CrossRepoWorkItem>> = fetchMyWorkItems(isPullRequest = true, page = page, perPage = perPage)

    @Suppress("TooGenericExceptionCaught")
    private suspend fun syncGithubNotifications(force: Boolean): InboxSyncResult {
        val nowMs = Clock.System.now().toEpochMilliseconds()
        val cursor = inboxPollCursorDao.getByHost(GITHUB_INBOX_HOST)
        if (!force && cursor != null && cursor.lastPolledAt > 0L) {
            val minWaitMs = cursor.pollIntervalSec.coerceAtLeast(MIN_POLL_INTERVAL_SECONDS) * MILLIS_PER_SECOND
            if (nowMs - cursor.lastPolledAt < minWaitMs) {
                return InboxSyncResult(
                    status = InboxSyncStatus.NOT_MODIFIED,
                    pollIntervalSeconds = cursor.pollIntervalSec.coerceAtLeast(MIN_POLL_INTERVAL_SECONDS),
                )
            }
        }

        return try {
            networkRunner.runGithubHttp(
                owner = OWNER,
                operationId = "inbox-sync-github",
                source = NetworkSource.Browse,
                trafficClass = NetworkTrafficClass.InteractiveUi,
                demand = TaskDemand.ForegroundNeeded,
                userInitiated = force,
                request = {
                    githubClientProvider().get("https://api.github.com/notifications") {
                        parameter("all", "true")
                        parameter("per_page", NOTIFICATIONS_PER_PAGE)
                        cursor?.etag?.takeIf { it.isNotBlank() }?.let { etag ->
                            header(HttpHeaders.IfNoneMatch, etag)
                        }
                    }
                },
                decode = { response -> handleGithubNotificationsResponse(response, cursor, nowMs) },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("GitHub inbox sync failed: ${e::class.simpleName}")
            InboxSyncResult(status = InboxSyncStatus.ERROR, errorMessage = e.message)
        }
    }

    private suspend fun handleGithubNotificationsResponse(
        response: io.ktor.client.statement.HttpResponse,
        cursor: InboxPollCursorEntity?,
        nowMs: Long,
    ): InboxSyncResult {
        val pollInterval =
            response.headers[HEADER_POLL_INTERVAL]
                ?.toIntOrNull()
                ?.coerceAtLeast(MIN_POLL_INTERVAL_SECONDS)
                ?: cursor?.pollIntervalSec?.coerceAtLeast(MIN_POLL_INTERVAL_SECONDS)
                ?: MIN_POLL_INTERVAL_SECONDS
        return when {
            response.status == HttpStatusCode.NotModified -> {
                inboxPollCursorDao.upsert(
                    InboxPollCursorEntity(
                        host = GITHUB_INBOX_HOST,
                        etag = cursor?.etag,
                        pollIntervalSec = pollInterval,
                        lastPolledAt = nowMs,
                    ),
                )
                InboxSyncResult(status = InboxSyncStatus.NOT_MODIFIED, pollIntervalSeconds = pollInterval)
            }

            response.status == HttpStatusCode.Forbidden -> {
                InboxSyncResult(
                    status = InboxSyncStatus.MISSING_NOTIFICATION_SCOPE,
                    pollIntervalSeconds = pollInterval,
                    errorMessage = "Missing notifications OAuth scope",
                )
            }

            !response.status.isSuccess() -> {
                InboxSyncResult(
                    status = InboxSyncStatus.ERROR,
                    pollIntervalSeconds = pollInterval,
                    errorMessage = "HTTP ${response.status.value}",
                )
            }

            else -> {
                val dtos = json.decodeFromString<List<GithubNotificationDto>>(response.bodyAsText())
                inboxThreadDao.mergeRemoteThreads(dtos.map { it.toEntity() })
                inboxPollCursorDao.upsert(
                    InboxPollCursorEntity(
                        host = GITHUB_INBOX_HOST,
                        etag = response.headers[HttpHeaders.ETag] ?: cursor?.etag,
                        pollIntervalSec = pollInterval,
                        lastPolledAt = nowMs,
                    ),
                )
                InboxSyncResult(
                    status = InboxSyncStatus.SYNCED,
                    updatedCount = dtos.size,
                    pollIntervalSeconds = pollInterval,
                )
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun syncForgejoNotifications(
        hosts: List<String>,
        force: Boolean,
    ): Int {
        val registry = forgejoClientRegistry ?: return 0
        var total = 0
        for (host in hosts) {
            val count =
                try {
                    networkRunner.runHostHttp(
                        host = host,
                        credentialGroup = gateway?.forgejoCredentialGroup(host) ?: "forgejo:$host:anon",
                        sourceKey = host,
                        owner = OWNER,
                        operationId = "inbox-sync-fj:$host",
                        source = NetworkSource.Browse,
                        trafficClass = NetworkTrafficClass.InteractiveUi,
                        demand = TaskDemand.ForegroundNeeded,
                        userInitiated = force,
                        request = {
                            val client = registry.clientFor(host)
                            client.httpClient.get("${client.apiBaseUrl}/notifications") {
                                parameter("status-types", "unread,read,pinned")
                                parameter("limit", NOTIFICATIONS_PER_PAGE)
                            }
                        },
                        decode = { response ->
                            if (!response.status.isSuccess()) {
                                0
                            } else {
                                val dtos = json.decodeFromString<List<ForgejoNotificationDto>>(response.bodyAsText())
                                inboxThreadDao.mergeRemoteThreads(dtos.map { it.toEntity(host) })
                                dtos.size
                            }
                        },
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    0
                }
            total += count
        }
        return total
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun fetchMyWorkItems(
        isPullRequest: Boolean,
        page: Int,
        perPage: Int,
    ): Result<List<CrossRepoWorkItem>> =
        withContext(Dispatchers.IO) {
            val collected = mutableListOf<CrossRepoWorkItem>()
            var githubError: Throwable? = null
            if (tokenStore.currentToken()?.accessToken?.isNotBlank() == true) {
                try {
                    val qualifier = if (isPullRequest) "is:pr author:@me" else "is:issue author:@me"
                    collected +=
                        networkRunner.runGithubSearchHttp(
                            gateway = gateway,
                            owner = OWNER,
                            operationId = "inbox-my-${if (isPullRequest) "prs" else "issues"}:$page",
                            source = NetworkSource.Search,
                            request = {
                                githubClientProvider().get("https://api.github.com/search/issues") {
                                    parameter("q", qualifier)
                                    parameter("sort", "updated")
                                    parameter("order", "desc")
                                    parameter("page", page)
                                    parameter("per_page", perPage)
                                }
                            },
                            decode = { response ->
                                if (!response.status.isSuccess()) {
                                    error("GitHub search issues HTTP ${response.status.value}")
                                }
                                json
                                    .decodeFromString<GithubIssueSearchResponseDto>(response.bodyAsText())
                                    .items
                                    .map { it.toWorkItem(isPullRequest) }
                            },
                        )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    githubError = e
                }
            }

            val forgejoHosts = configuredForgejoHosts()
            if (forgejoClientRegistry != null && forgejoHosts.isNotEmpty()) {
                collected += fetchForgejoMyWorkItems(forgejoHosts, isPullRequest, page, perPage)
            }

            if (collected.isEmpty() && githubError != null && forgejoHosts.isEmpty()) {
                Result.failure(githubError)
            } else {
                Result.success(collected.sortedByDescending { parseInboxTimestampEpochMs(it.updatedAt) })
            }
        }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun fetchForgejoMyWorkItems(
        hosts: List<String>,
        isPullRequest: Boolean,
        page: Int,
        perPage: Int,
    ): List<CrossRepoWorkItem> {
        val registry = forgejoClientRegistry ?: return emptyList()
        val results = mutableListOf<CrossRepoWorkItem>()
        val typeParam = if (isPullRequest) "pulls" else "issues"
        for (host in hosts) {
            val hostItems =
                try {
                    networkRunner.runHostHttp(
                        host = host,
                        credentialGroup = gateway?.forgejoCredentialGroup(host) ?: "forgejo:$host:anon",
                        sourceKey = host,
                        owner = OWNER,
                        operationId = "inbox-fj-$typeParam:$host:$page",
                        source = NetworkSource.Search,
                        trafficClass = NetworkTrafficClass.InteractiveUi,
                        demand = TaskDemand.ForegroundNeeded,
                        userInitiated = true,
                        request = {
                            val client = registry.clientFor(host)
                            client.httpClient.get("${client.apiBaseUrl}/repos/issues/search") {
                                parameter("type", typeParam)
                                parameter("created", "true")
                                parameter("page", page)
                                parameter("limit", perPage)
                            }
                        },
                        decode = { response ->
                            if (!response.status.isSuccess()) {
                                emptyList()
                            } else {
                                json
                                    .decodeFromString<List<ForgejoSearchIssueItemDto>>(response.bodyAsText())
                                    .map { it.toWorkItem(host, isPullRequest) }
                            }
                        },
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
            results += hostItems
        }
        return results
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun configuredForgejoHosts(): List<String> {
        val repo = hostTokenRepository ?: return emptyList()
        return try {
            repo
                .observeAll()
                .first()
                .map { it.host.trim().lowercase() }
                .filter { it.isNotEmpty() && it != GITHUB_INBOX_HOST && it != GatewayNetworkRunner.GITHUB_HOST }
                .distinct()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    private companion object {
        const val OWNER = "InboxRepository"
        const val NOTIFICATIONS_PER_PAGE = 50
        const val MIN_POLL_INTERVAL_SECONDS = 60
        const val MILLIS_PER_SECOND = 1_000L
        const val HEADER_POLL_INTERVAL = "X-Poll-Interval"
    }
}
