package zed.rainxch.repopages.presentation.issuedetail

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf
import zed.rainxch.repopages.domain.model.AttachmentPayload
import zed.rainxch.repopages.domain.model.CiFailureSummary
import zed.rainxch.repopages.domain.model.DeviceEnvironmentInfo
import zed.rainxch.repopages.domain.model.ForgejoAttachmentDraft
import zed.rainxch.repopages.domain.model.ReactionKind
import zed.rainxch.repopages.domain.model.RepoIssueDetail

data class IssueDetailUiState(
    val isLoading: Boolean = false,
    val detail: RepoIssueDetail? = null,
    val errorMessage: String? = null,
    val issueNumber: Int = 0,
    val sourceHost: String? = null,
    val isLoggedIn: Boolean = false,
    val commentText: String = "",
    val isPostingComment: Boolean = false,
    val isPreviewMode: Boolean = false,
    val isReactingIssue: Boolean = false,
    val reactingCommentIds: PersistentSet<Long> = persistentSetOf(),
    val selectedReactions: PersistentSet<ReactionKind> = persistentSetOf(),
    val reactionCounts: PersistentMap<ReactionKind, Int> = persistentMapOf(),
    val ciFailures: ImmutableList<CiFailureSummary> = persistentListOf(),
    val ciExpanded: Boolean = false,
    val lightboxImageUrl: String? = null,
    val pendingAttachment: AttachmentPayload? = null,
    val showAssetsRepoConfirm: Boolean = false,
    val assetsRepoOwner: String = "",
    val forgejoDraft: ForgejoAttachmentDraft? = null,
    val attachmentError: String? = null,
    val deviceEnvInfo: DeviceEnvironmentInfo? = null,
)
