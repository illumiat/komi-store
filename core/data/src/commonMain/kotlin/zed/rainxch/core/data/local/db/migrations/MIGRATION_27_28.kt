package zed.rainxch.core.data.local.db.migrations

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

val MIGRATION_27_28 =
    object : Migration(27, 28) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `translation_cache` (" +
                    "`textHash` TEXT NOT NULL, " +
                    "`targetLang` TEXT NOT NULL, " +
                    "`provider` TEXT NOT NULL, " +
                    "`translatedText` TEXT NOT NULL, " +
                    "`detectedSourceLang` TEXT, " +
                    "`updatedAt` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`textHash`, `targetLang`, `provider`))",
            )
            connection.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_translation_cache_updatedAt` " +
                    "ON `translation_cache` (`updatedAt`)",
            )
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `inbox_threads` (" +
                    "`host` TEXT NOT NULL, " +
                    "`threadId` TEXT NOT NULL, " +
                    "`repoOwner` TEXT NOT NULL, " +
                    "`repoName` TEXT NOT NULL, " +
                    "`subjectType` TEXT NOT NULL, " +
                    "`subjectTitle` TEXT NOT NULL, " +
                    "`subjectUrl` TEXT, " +
                    "`latestCommentUrl` TEXT, " +
                    "`reason` TEXT NOT NULL, " +
                    "`remoteUnread` INTEGER NOT NULL, " +
                    "`localUnreadOverride` INTEGER, " +
                    "`localPinned` INTEGER NOT NULL, " +
                    "`localArchived` INTEGER NOT NULL, " +
                    "`cachedSubjectState` TEXT, " +
                    "`remoteUpdatedAt` TEXT NOT NULL, " +
                    "`remoteUpdatedAtEpochMs` INTEGER NOT NULL, " +
                    "`lastSyncedUpdatedAtEpochMs` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`host`, `threadId`))",
            )
            connection.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_inbox_threads_localArchived_localPinned_remoteUpdatedAtEpochMs` " +
                    "ON `inbox_threads` (`localArchived`, `localPinned`, `remoteUpdatedAtEpochMs`)",
            )
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `inbox_poll_cursors` (" +
                    "`host` TEXT NOT NULL, " +
                    "`etag` TEXT, " +
                    "`pollIntervalSec` INTEGER NOT NULL, " +
                    "`lastPolledAt` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`host`))",
            )
        }
    }
