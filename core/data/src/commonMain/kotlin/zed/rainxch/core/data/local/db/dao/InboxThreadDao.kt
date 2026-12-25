package zed.rainxch.core.data.local.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import zed.rainxch.core.data.local.db.entities.InboxThreadEntity
import kotlin.time.Instant

@Dao
interface InboxThreadDao {
    @Query(
        "SELECT * FROM inbox_threads WHERE localArchived = 0 " +
            "ORDER BY localPinned DESC, remoteUpdatedAtEpochMs DESC",
    )
    fun observeActiveThreads(): Flow<List<InboxThreadEntity>>

    @Query(
        "SELECT * FROM inbox_threads WHERE localArchived = 1 " +
            "ORDER BY remoteUpdatedAtEpochMs DESC",
    )
    fun observeArchivedThreads(): Flow<List<InboxThreadEntity>>

    @Query(
        "SELECT * FROM inbox_threads " +
            "ORDER BY localArchived ASC, localPinned DESC, remoteUpdatedAtEpochMs DESC",
    )
    fun observeAllThreads(): Flow<List<InboxThreadEntity>>

    @Query("SELECT * FROM inbox_threads WHERE host = :host AND threadId IN (:threadIds)")
    suspend fun getByHostAndIds(
        host: String,
        threadIds: List<String>,
    ): List<InboxThreadEntity>

    @Upsert
    suspend fun upsertAll(threads: List<InboxThreadEntity>)

    @Query("UPDATE inbox_threads SET localArchived = :archived WHERE host = :host AND threadId = :threadId")
    suspend fun setLocalArchived(
        host: String,
        threadId: String,
        archived: Boolean,
    )

    @Query("UPDATE inbox_threads SET localUnreadOverride = :unreadOverride WHERE host = :host AND threadId = :threadId")
    suspend fun setLocalUnreadOverride(
        host: String,
        threadId: String,
        unreadOverride: Boolean?,
    )

    @Query("UPDATE inbox_threads SET localPinned = :pinned WHERE host = :host AND threadId = :threadId")
    suspend fun setLocalPinned(
        host: String,
        threadId: String,
        pinned: Boolean,
    )

    @Query("DELETE FROM inbox_threads WHERE host = :host AND threadId = :threadId")
    suspend fun deleteByKey(
        host: String,
        threadId: String,
    )

    @Transaction
    suspend fun mergeRemoteThreads(incoming: List<InboxThreadEntity>) {
        if (incoming.isEmpty()) return
        val merged = mutableListOf<InboxThreadEntity>()
        incoming.groupBy { it.host }.forEach { (host, hostIncoming) ->
            val existingById =
                getByHostAndIds(host, hostIncoming.map { it.threadId })
                    .associateBy { it.threadId }
            hostIncoming.forEach { remote ->
                merged += mergeInboxThreadRow(existingById[remote.threadId], remote)
            }
        }
        upsertAll(merged)
    }
}

fun parseInboxTimestampEpochMs(isoTimestamp: String): Long =
    runCatching { Instant.parse(isoTimestamp.trim()).toEpochMilliseconds() }.getOrDefault(0L)

internal fun mergeInboxThreadRow(
    existing: InboxThreadEntity?,
    remote: InboxThreadEntity,
): InboxThreadEntity {
    val resolvedEpochMs =
        if (remote.remoteUpdatedAtEpochMs > 0L) {
            remote.remoteUpdatedAtEpochMs
        } else {
            parseInboxTimestampEpochMs(remote.remoteUpdatedAt)
        }
    val normalizedRemote =
        remote.copy(
            remoteUpdatedAtEpochMs = resolvedEpochMs,
            lastSyncedUpdatedAtEpochMs = resolvedEpochMs,
        )
    if (existing == null) {
        return normalizedRemote.copy(
            localUnreadOverride = null,
            localPinned = false,
            localArchived = false,
        )
    }
    val advanced = resolvedEpochMs > existing.lastSyncedUpdatedAtEpochMs
    return if (advanced) {
        normalizedRemote.copy(
            localUnreadOverride = null,
            localPinned = existing.localPinned,
            localArchived = false,
            cachedSubjectState = remote.cachedSubjectState ?: existing.cachedSubjectState,
        )
    } else {
        existing.copy(
            repoOwner = remote.repoOwner,
            repoName = remote.repoName,
            subjectType = remote.subjectType,
            subjectTitle = remote.subjectTitle,
            subjectUrl = remote.subjectUrl ?: existing.subjectUrl,
            latestCommentUrl = remote.latestCommentUrl ?: existing.latestCommentUrl,
            reason = remote.reason,
            remoteUnread = remote.remoteUnread,
            cachedSubjectState = remote.cachedSubjectState ?: existing.cachedSubjectState,
            remoteUpdatedAt =
                if (resolvedEpochMs >= existing.remoteUpdatedAtEpochMs) {
                    remote.remoteUpdatedAt
                } else {
                    existing.remoteUpdatedAt
                },
            remoteUpdatedAtEpochMs = maxOf(resolvedEpochMs, existing.remoteUpdatedAtEpochMs),
        )
    }
}
