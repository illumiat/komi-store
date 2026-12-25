package zed.rainxch.profile.presentation.inbox

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import zed.rainxch.core.domain.inbox.CrossRepoWorkItem
import zed.rainxch.core.domain.inbox.InboxSyncStatus
import zed.rainxch.core.domain.inbox.InboxThread

enum class InboxTab {
    ACTIVE,
    ARCHIVED,
    MY_ISSUES,
    MY_PULLS,
}

data class InboxState(
    val selectedTab: InboxTab = InboxTab.ACTIVE,
    val activeThreads: ImmutableList<InboxThread> = persistentListOf(),
    val archivedThreads: ImmutableList<InboxThread> = persistentListOf(),
    val myIssues: ImmutableList<CrossRepoWorkItem> = persistentListOf(),
    val myPulls: ImmutableList<CrossRepoWorkItem> = persistentListOf(),
    val unreadCount: Int = 0,
    val isSyncing: Boolean = false,
    val isLoadingWorkItems: Boolean = false,
    val syncStatus: InboxSyncStatus? = null,
    val errorMessage: String? = null,
)
