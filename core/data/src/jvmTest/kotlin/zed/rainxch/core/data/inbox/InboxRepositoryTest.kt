package zed.rainxch.core.data.inbox

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import zed.rainxch.core.data.local.db.dao.InboxPollCursorDao
import zed.rainxch.core.data.local.db.dao.InboxThreadDao
import zed.rainxch.core.data.local.db.entities.InboxPollCursorEntity
import zed.rainxch.core.data.local.db.entities.InboxThreadEntity
import zed.rainxch.core.data.repository.NoopLogger
import zed.rainxch.core.data.scheduling.FakeHostTokenRepository
import zed.rainxch.core.data.scheduling.FakeTokenStore
import zed.rainxch.core.domain.inbox.CrossRepoWorkItemState
import zed.rainxch.core.domain.inbox.InboxSyncStatus
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InboxRepositoryTest {
    @Test
    fun sync_handles_check_suite_nulls_304_etag_preservation_and_zero_network_local_ops() =
        runBlocking<Unit> {
            val threadDao = InMemoryInboxThreadDao()
            val cursorDao = InMemoryInboxCursorDao()
            val networkCalls = AtomicInteger(0)
            val seenIfNoneMatch = mutableListOf<String?>()
            val client = mockNotificationsClient(networkCalls, seenIfNoneMatch)
            val repo = buildRepo(threadDao, cursorDao, client)
            try {
                val first = repo.syncNotifications(force = true)
                assertEquals(InboxSyncStatus.SYNCED, first.status)
                assertEquals(2, first.updatedCount)
                assertEquals(120, first.pollIntervalSeconds)
                val checkSuite = repo.observeActiveThreads().first().first { it.threadId == "t-ci" }
                assertNull(checkSuite.subjectUrl)
                assertNull(checkSuite.latestCommentUrl)

                val callsBeforeLocal = networkCalls.get()
                repo.archiveLocally(GITHUB_INBOX_HOST, "t-issue", archived = true)
                repo.togglePinLocally(GITHUB_INBOX_HOST, "t-ci", pinned = true)
                repo.toggleUnreadLocally(GITHUB_INBOX_HOST, "t-ci", unread = false)
                assertEquals(callsBeforeLocal, networkCalls.get(), "Local archive/pin/unread must perform 0 network calls")

                val second = repo.syncNotifications(force = true)
                assertEquals(InboxSyncStatus.NOT_MODIFIED, second.status)
                assertEquals("\"etag-v1\"", seenIfNoneMatch.last())
                assertEquals("\"etag-v1\"", cursorDao.getByHost(GITHUB_INBOX_HOST)?.etag)
                assertEquals(90, cursorDao.getByHost(GITHUB_INBOX_HOST)?.pollIntervalSec)
                assertEquals(1, repo.observeArchivedThreads().first().size)
                val activeOnly = repo.observeActiveThreads().first().single()
                assertFalse(activeOnly.effectiveUnread)
            } finally {
                client.close()
            }
        }

    private fun mockNotificationsClient(
        networkCalls: AtomicInteger,
        seenIfNoneMatch: MutableList<String?>,
    ): HttpClient =
        HttpClient(
            MockEngine { request ->
                val callNum = networkCalls.incrementAndGet()
                seenIfNoneMatch += request.headers[HttpHeaders.IfNoneMatch]
                if (callNum == 1) {
                    respond(
                        content = CHECK_SUITE_AND_ISSUE_JSON,
                        status = HttpStatusCode.OK,
                        headers =
                            headersOf(
                                HttpHeaders.ContentType to listOf("application/json"),
                                HttpHeaders.ETag to listOf("\"etag-v1\""),
                                "X-Poll-Interval" to listOf("120"),
                            ),
                    )
                } else {
                    respond(content = "", status = HttpStatusCode.NotModified, headers = headersOf("X-Poll-Interval" to listOf("90")))
                }
            },
        )

    @Test
    fun sync_403_degrades_to_missing_scope_and_remote_done_mute_and_search_work_items_succeed() =
        runBlocking<Unit> {
            val threadDao = InMemoryInboxThreadDao()
            val cursorDao = InMemoryInboxCursorDao()
            val seenMethods = mutableListOf<String>()
            val client =
                HttpClient(
                    MockEngine { request ->
                        seenMethods += "${request.method.value} ${request.url.encodedPath}"
                        when {
                            request.url.encodedPath.endsWith("/notifications") -> {
                                respond(content = "{}", status = HttpStatusCode.Forbidden)
                            }

                            request.url.encodedPath.endsWith("/search/issues") -> {
                                respond(
                                    content = SEARCH_PRS_JSON,
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                                )
                            }

                            request.method == HttpMethod.Delete || request.method == HttpMethod.Put -> {
                                respond(content = "{}", status = HttpStatusCode.NoContent)
                            }

                            else -> {
                                respond(content = "{}", status = HttpStatusCode.OK)
                            }
                        }
                    },
                )
            val repo = buildRepo(threadDao, cursorDao, client)
            try {
                assertEquals(InboxSyncStatus.MISSING_NOTIFICATION_SCOPE, repo.syncNotifications(force = true).status)
                assertTrue(repo.markDoneRemotely(GITHUB_INBOX_HOST, "99").isSuccess)
                assertTrue(repo.muteThreadRemotely(GITHUB_INBOX_HOST, "99").isSuccess)
                assertTrue(seenMethods.any { it == "DELETE /notifications/threads/99" })
                assertTrue(seenMethods.any { it == "PUT /notifications/threads/99/subscription" })

                val prs = repo.getMyPullRequests().getOrThrow()
                assertEquals(listOf(CrossRepoWorkItemState.MERGED, CrossRepoWorkItemState.DRAFT), prs.map { it.state })
            } finally {
                client.close()
            }
        }

    @Test
    fun my_work_items_surfaces_github_error_when_forgejo_configured_but_empty() =
        runBlocking<Unit> {
            val hostTokens = FakeHostTokenRepository()
            hostTokens.set("codeberg.org", "fj-tok", "Codeberg")
            val failingGithub =
                HttpClient(
                    MockEngine { respond(content = "boom", status = HttpStatusCode.InternalServerError) },
                )
            val repo =
                InboxRepositoryImpl(
                    inboxThreadDao = InMemoryInboxThreadDao(),
                    inboxPollCursorDao = InMemoryInboxCursorDao(),
                    githubClientProvider = { failingGithub },
                    tokenStore = FakeTokenStore("gho_inbox_tok"),
                    forgejoClientRegistry = null,
                    hostTokenRepository = hostTokens,
                    gateway = null,
                    logger = NoopLogger,
                )
            try {
                val result = repo.getMyIssues()
                assertTrue(result.isFailure, "GitHub failure must not be swallowed when Forgejo yields no items")
            } finally {
                failingGithub.close()
            }
        }

    private fun buildRepo(
        threadDao: InboxThreadDao,
        cursorDao: InboxPollCursorDao,
        client: HttpClient,
    ): InboxRepositoryImpl =
        InboxRepositoryImpl(
            inboxThreadDao = threadDao,
            inboxPollCursorDao = cursorDao,
            githubClientProvider = { client },
            tokenStore = FakeTokenStore("gho_inbox_tok"),
            forgejoClientRegistry = null,
            hostTokenRepository = FakeHostTokenRepository(),
            gateway = null,
            logger = NoopLogger,
        )

    private companion object {
        const val CHECK_SUITE_AND_ISSUE_JSON =
            """
            [
              {
                "id": "t-ci",
                "unread": true,
                "reason": "ci_activity",
                "updated_at": "2026-12-24T12:00:00Z",
                "subject": {
                  "title": "CI workflow failed",
                  "url": null,
                  "latest_comment_url": null,
                  "type": "CheckSuite"
                },
                "repository": { "name": "komi", "full_name": "acme/komi", "owner": { "login": "acme" } }
              },
              {
                "id": "t-issue",
                "unread": true,
                "reason": "mention",
                "updated_at": "2026-12-24T10:00:00Z",
                "subject": {
                  "title": "Fix bug",
                  "url": "https://api.github.com/repos/acme/komi/issues/12",
                  "latest_comment_url": "https://api.github.com/repos/acme/komi/issues/comments/5",
                  "type": "Issue"
                },
                "repository": { "name": "komi", "full_name": "acme/komi", "owner": { "login": "acme" } }
              }
            ]
            """

        const val SEARCH_PRS_JSON =
            """
            {
              "items": [
                {
                  "number": 10,
                  "title": "Merged PR",
                  "state": "closed",
                  "draft": false,
                  "updated_at": "2026-12-24T15:00:00Z",
                  "html_url": "https://github.com/acme/komi/pull/10",
                  "repository_url": "https://api.github.com/repos/acme/komi",
                  "pull_request": { "merged_at": "2026-12-24T14:00:00Z" }
                },
                {
                  "number": 11,
                  "title": "Draft PR",
                  "state": "open",
                  "draft": true,
                  "updated_at": "2026-12-24T11:00:00Z",
                  "html_url": "https://github.com/acme/komi/pull/11",
                  "repository_url": "https://api.github.com/repos/acme/komi",
                  "pull_request": { "merged_at": null }
                }
              ]
            }
            """
    }
}

private class InMemoryInboxThreadDao : InboxThreadDao {
    private val rows = MutableStateFlow<Map<Pair<String, String>, InboxThreadEntity>>(emptyMap())

    override fun observeActiveThreads(): Flow<List<InboxThreadEntity>> =
        rows.map { map ->
            map.values
                .filterNot { it.localArchived }
                .sortedWith(compareByDescending<InboxThreadEntity> { it.localPinned }.thenByDescending { it.remoteUpdatedAtEpochMs })
        }

    override fun observeArchivedThreads(): Flow<List<InboxThreadEntity>> =
        rows.map { map -> map.values.filter { it.localArchived }.sortedByDescending { it.remoteUpdatedAtEpochMs } }

    override fun observeAllThreads(): Flow<List<InboxThreadEntity>> = rows.map { it.values.toList() }

    override suspend fun getByHostAndIds(
        host: String,
        threadIds: List<String>,
    ): List<InboxThreadEntity> = threadIds.mapNotNull { id -> rows.value[host to id] }

    override suspend fun upsertAll(threads: List<InboxThreadEntity>) {
        val next = rows.value.toMutableMap()
        threads.forEach { next[it.host to it.threadId] = it }
        rows.value = next
    }

    override suspend fun setLocalArchived(
        host: String,
        threadId: String,
        archived: Boolean,
    ) {
        updateRow(host, threadId) { it.copy(localArchived = archived) }
    }

    override suspend fun setLocalUnreadOverride(
        host: String,
        threadId: String,
        unreadOverride: Boolean?,
    ) {
        updateRow(host, threadId) { it.copy(localUnreadOverride = unreadOverride) }
    }

    override suspend fun setLocalPinned(
        host: String,
        threadId: String,
        pinned: Boolean,
    ) {
        updateRow(host, threadId) { it.copy(localPinned = pinned) }
    }

    override suspend fun deleteByKey(
        host: String,
        threadId: String,
    ) {
        rows.value = rows.value - (host to threadId)
    }

    private fun updateRow(
        host: String,
        threadId: String,
        transform: (InboxThreadEntity) -> InboxThreadEntity,
    ) {
        val current = rows.value[host to threadId] ?: return
        rows.value = rows.value + ((host to threadId) to transform(current))
    }
}

private class InMemoryInboxCursorDao : InboxPollCursorDao {
    private val map = LinkedHashMap<String, InboxPollCursorEntity>()

    override suspend fun getByHost(host: String): InboxPollCursorEntity? = map[host]

    override suspend fun upsert(cursor: InboxPollCursorEntity) {
        map[cursor.host] = cursor
    }

    override suspend fun deleteByHost(host: String) {
        map.remove(host)
    }
}
