package zed.rainxch.core.domain.inbox

import kotlinx.coroutines.flow.Flow

data class InboxThread(
    val host: String,
    val threadId: String,
    val repoOwner: String,
    val repoName: String,
    val subjectType: String,
    val subjectTitle: String,
    val subjectUrl: String?,
    val latestCommentUrl: String?,
    val reason: String,
    val remoteUnread: Boolean,
    val remoteUpdatedAt: String,
    val remoteUpdatedAtEpochMs: Long,
    val localUnreadOverride: Boolean?,
    val localPinned: Boolean,
    val localArchived: Boolean,
    val cachedSubjectState: String?,
) {
    val effectiveUnread: Boolean
        get() = localUnreadOverride ?: remoteUnread
}

enum class InboxSyncStatus {
    SYNCED,
    NOT_MODIFIED,
    MISSING_NOTIFICATION_SCOPE,
    NOT_SIGNED_IN,
    ERROR,
}

data class InboxSyncResult(
    val status: InboxSyncStatus,
    val updatedCount: Int = 0,
    val pollIntervalSeconds: Int = DEFAULT_POLL_INTERVAL_SECONDS,
    val errorMessage: String? = null,
) {
    companion object {
        const val DEFAULT_POLL_INTERVAL_SECONDS = 60
    }
}

enum class CrossRepoWorkItemState {
    OPEN,
    CLOSED,
    DRAFT,
    MERGED,
}

data class CrossRepoWorkItem(
    val sourceHost: String?,
    val owner: String,
    val repo: String,
    val number: Int,
    val title: String,
    val isPullRequest: Boolean,
    val state: CrossRepoWorkItemState,
    val updatedAt: String,
    val htmlUrl: String,
    val commentsCount: Int = 0,
)

@Suppress("TooManyFunctions")
interface InboxRepository {
    fun observeActiveThreads(): Flow<List<InboxThread>>

    fun observeArchivedThreads(): Flow<List<InboxThread>>

    fun observeUnreadCount(): Flow<Int>

    suspend fun syncNotifications(force: Boolean = false): InboxSyncResult

    suspend fun archiveLocally(
        host: String,
        threadId: String,
        archived: Boolean = true,
    )

    suspend fun toggleUnreadLocally(
        host: String,
        threadId: String,
        unread: Boolean,
    )

    suspend fun togglePinLocally(
        host: String,
        threadId: String,
        pinned: Boolean,
    )

    suspend fun markDoneRemotely(
        host: String,
        threadId: String,
    ): Result<Unit>

    suspend fun muteThreadRemotely(
        host: String,
        threadId: String,
    ): Result<Unit>

    suspend fun getMyIssues(
        page: Int = 1,
        perPage: Int = DEFAULT_PAGE_SIZE,
    ): Result<List<CrossRepoWorkItem>>

    suspend fun getMyPullRequests(
        page: Int = 1,
        perPage: Int = DEFAULT_PAGE_SIZE,
    ): Result<List<CrossRepoWorkItem>>

    companion object {
        const val DEFAULT_PAGE_SIZE = 30
    }
}
