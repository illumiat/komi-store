package zed.rainxch.core.data.local.db.entities

import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "inbox_threads",
    primaryKeys = ["host", "threadId"],
    indices = [Index(value = ["localArchived", "localPinned", "remoteUpdatedAtEpochMs"])],
)
data class InboxThreadEntity(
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
    val localUnreadOverride: Boolean?,
    val localPinned: Boolean,
    val localArchived: Boolean,
    val cachedSubjectState: String?,
    val remoteUpdatedAt: String,
    val remoteUpdatedAtEpochMs: Long,
    val lastSyncedUpdatedAtEpochMs: Long,
)
