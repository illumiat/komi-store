package zed.rainxch.core.data.local.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import zed.rainxch.core.data.local.db.entities.InboxPollCursorEntity

@Dao
interface InboxPollCursorDao {
    @Query("SELECT * FROM inbox_poll_cursors WHERE host = :host LIMIT 1")
    suspend fun getByHost(host: String): InboxPollCursorEntity?

    @Upsert
    suspend fun upsert(cursor: InboxPollCursorEntity)

    @Query("DELETE FROM inbox_poll_cursors WHERE host = :host")
    suspend fun deleteByHost(host: String)
}
