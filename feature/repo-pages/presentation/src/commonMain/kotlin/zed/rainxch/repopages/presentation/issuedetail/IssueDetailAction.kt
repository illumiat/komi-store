package zed.rainxch.repopages.presentation.issuedetail

import zed.rainxch.repopages.domain.model.AttachmentPayload
import zed.rainxch.repopages.domain.model.ReactionKind

sealed interface IssueDetailAction {
    data object OnBackClick : IssueDetailAction

    data object OnRetryClick : IssueDetailAction

    data class OnCommentChange(
        val comment: String,
    ) : IssueDetailAction

    data object OnPostComment : IssueDetailAction

    data object OnReactIssue : IssueDetailAction

    data class OnReactComment(
        val id: Long,
    ) : IssueDetailAction

    data class OnToggleReaction(
        val kind: ReactionKind,
    ) : IssueDetailAction

    data object OnTogglePreview : IssueDetailAction

    data object OnToggleCiExpanded : IssueDetailAction

    data object OnInsertDeviceEnvironment : IssueDetailAction

    data class OnOpenLightbox(
        val url: String,
    ) : IssueDetailAction

    data object OnDismissLightbox : IssueDetailAction

    data class OnAttachmentSelected(
        val payload: AttachmentPayload,
    ) : IssueDetailAction

    data object OnConfirmCreateAssetsRepo : IssueDetailAction

    data object OnDismissAssetsRepoConfirm : IssueDetailAction

    data object OnRetryAttachmentUpload : IssueDetailAction
}
