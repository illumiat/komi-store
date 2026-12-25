package zed.rainxch.repopages.domain.repository

import zed.rainxch.core.domain.model.account.github.RepoPermissions
import zed.rainxch.repopages.domain.model.AttachmentPayload
import zed.rainxch.repopages.domain.model.AttachmentUploadOutcome
import zed.rainxch.repopages.domain.model.CiFailureSummary
import zed.rainxch.repopages.domain.model.ForgejoAttachmentDraft
import zed.rainxch.repopages.domain.model.ForgejoAttachmentSubmitResult
import zed.rainxch.repopages.domain.model.IssueComment
import zed.rainxch.repopages.domain.model.IssueState
import zed.rainxch.repopages.domain.model.IssuesPage
import zed.rainxch.repopages.domain.model.ReactionKind
import zed.rainxch.repopages.domain.model.RepoCollaborationCounts
import zed.rainxch.repopages.domain.model.RepoCompareResult
import zed.rainxch.repopages.domain.model.RepoFileContent
import zed.rainxch.repopages.domain.model.RepoIssueDetail
import zed.rainxch.repopages.domain.model.RepoPullRequest
import zed.rainxch.repopages.domain.model.RepoRefItem
import zed.rainxch.repopages.domain.model.RepoTreeEntry
import zed.rainxch.repopages.domain.model.SecurityOverview

@Suppress("TooManyFunctions", "LongParameterList")
interface RepoPagesRepository {
    suspend fun getIssues(
        owner: String,
        repo: String,
        state: IssueState,
        page: Int,
        sourceHost: String? = null,
    ): Result<IssuesPage>

    suspend fun getIssueDetail(
        owner: String,
        repo: String,
        number: Int,
        sourceHost: String? = null,
    ): Result<RepoIssueDetail>

    suspend fun getSecurityOverview(
        owner: String,
        repo: String,
        sourceHost: String? = null,
    ): Result<SecurityOverview>

    suspend fun addIssueComment(
        owner: String,
        repo: String,
        number: Int,
        body: String,
        sourceHost: String? = null,
    ): Result<IssueComment>

    suspend fun createIssue(
        owner: String,
        repo: String,
        title: String,
        body: String,
        sourceHost: String? = null,
    ): Result<Int>

    suspend fun reactToIssue(
        owner: String,
        repo: String,
        number: Int,
        sourceHost: String? = null,
    ): Result<Boolean>

    suspend fun reactToComment(
        owner: String,
        repo: String,
        commentId: Long,
        sourceHost: String? = null,
    ): Result<Boolean>

    suspend fun getPullRequests(
        owner: String,
        repo: String,
        state: IssueState,
        page: Int,
        sourceHost: String? = null,
    ): Result<List<RepoPullRequest>>

    suspend fun getOpenCollaborationCounts(
        owner: String,
        repo: String,
        knownOpenIssuesCount: Int? = null,
        sourceHost: String? = null,
    ): Result<RepoCollaborationCounts> = Result.failure(UnsupportedOperationException("Not implemented"))

    suspend fun listRefs(
        owner: String,
        repo: String,
        sourceHost: String? = null,
    ): Result<List<RepoRefItem>> = Result.success(emptyList())

    suspend fun getDirectoryEntries(
        owner: String,
        repo: String,
        path: String = "",
        ref: String? = null,
        sourceHost: String? = null,
    ): Result<List<RepoTreeEntry>> = Result.success(emptyList())

    suspend fun getFileContent(
        owner: String,
        repo: String,
        path: String,
        ref: String,
        sourceHost: String? = null,
        isPrivateRepo: Boolean = false,
    ): Result<RepoFileContent> = Result.failure(UnsupportedOperationException("Not implemented"))

    suspend fun compareRefs(
        owner: String,
        repo: String,
        baseRef: String,
        headRef: String,
        sourceHost: String? = null,
    ): Result<RepoCompareResult> = Result.failure(UnsupportedOperationException("Not implemented"))

    suspend fun toggleReaction(
        owner: String,
        repo: String,
        targetNodeId: String?,
        issueNumber: Int? = null,
        commentId: Long? = null,
        reaction: ReactionKind,
        remove: Boolean = false,
        sourceHost: String? = null,
    ): Result<Boolean> = Result.failure(UnsupportedOperationException("Not implemented"))

    suspend fun editIssueComment(
        owner: String,
        repo: String,
        commentId: Long,
        body: String,
        sourceHost: String? = null,
    ): Result<IssueComment> = Result.failure(UnsupportedOperationException("Not implemented"))

    suspend fun setIssueState(
        owner: String,
        repo: String,
        number: Int,
        state: IssueState,
        sourceHost: String? = null,
    ): Result<Unit> = Result.failure(UnsupportedOperationException("Not implemented"))

    suspend fun getFailedCiChecks(
        owner: String,
        repo: String,
        commitSha: String,
        sourceHost: String? = null,
    ): Result<List<CiFailureSummary>> = Result.success(emptyList())

    suspend fun uploadGithubAttachment(
        owner: String,
        repo: String,
        repoId: Long,
        viewerLogin: String,
        permissions: RepoPermissions?,
        attachment: AttachmentPayload,
        confirmedAssetsRepo: Boolean = false,
    ): AttachmentUploadOutcome = AttachmentUploadOutcome.Failed("Not implemented")

    suspend fun submitForgejoCommentWithAttachment(draft: ForgejoAttachmentDraft): ForgejoAttachmentSubmitResult =
        ForgejoAttachmentSubmitResult(
            comment = null,
            updatedDraft = draft,
            errorMessage = "Not implemented",
        )
}
