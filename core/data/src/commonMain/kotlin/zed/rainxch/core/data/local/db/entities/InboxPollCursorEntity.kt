package zed.rainxch.core.data.local.db.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "inbox_poll_cursors")
data class InboxPollCursorEntity(
    @PrimaryKey
    val host: String,
    val etag: String?,
    val pollIntervalSec: Int,
    val lastPolledAt: Long,
)
