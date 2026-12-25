package zed.rainxch.core.data.inbox

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import zed.rainxch.core.data.local.db.dao.parseInboxTimestampEpochMs
import zed.rainxch.core.data.local.db.entities.InboxThreadEntity
import zed.rainxch.core.domain.inbox.CrossRepoWorkItem
import zed.rainxch.core.domain.inbox.CrossRepoWorkItemState
import zed.rainxch.core.domain.inbox.InboxThread
import zed.rainxch.core.domain.navigation.KomiLinkRouter

@Serializable
internal data class GithubNotificationDto(
    @SerialName("id") val id: String,
    @SerialName("unread") val unread: Boolean = false,
    @SerialName("reason") val reason: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("subject") val subject: GithubNotificationSubjectDto,
    @SerialName("repository") val repository: GithubNotificationRepoDto,
)

@Serializable
internal data class GithubNotificationSubjectDto(
    @SerialName("title") val title: String = "",
    @SerialName("url") val url: String? = null,
    @SerialName("latest_comment_url") val latestCommentUrl: String? = null,
    @SerialName("type") val type: String = "",
)

@Serializable
internal data class GithubNotificationRepoDto(
    @SerialName("name") val name: String = "",
    @SerialName("full_name") val fullName: String = "",
    @SerialName("owner") val owner: GithubNotificationOwnerDto? = null,
)

@Serializable
internal data class GithubNotificationOwnerDto(
    @SerialName("login") val login: String = "",
)

@Serializable
internal data class ForgejoNotificationDto(
    @SerialName("id") val id: Long,
    @SerialName("unread") val unread: Boolean = false,
    @SerialName("pinned") val pinned: Boolean = false,
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("subject") val subject: ForgejoNotificationSubjectDto,
    @SerialName("repository") val repository: GithubNotificationRepoDto,
)

@Serializable
internal data class ForgejoNotificationSubjectDto(
    @SerialName("title") val title: String = "",
    @SerialName("url") val url: String? = null,
    @SerialName("latest_comment_url") val latestCommentUrl: String? = null,
    @SerialName("type") val type: String = "",
    @SerialName("state") val state: String? = null,
)

@Serializable
internal data class GithubIssueSearchResponseDto(
    @SerialName("items") val items: List<GithubSearchIssueItemDto> = emptyList(),
)

@Serializable
internal data class GithubSearchIssueItemDto(
    @SerialName("number") val number: Int,
    @SerialName("title") val title: String = "",
    @SerialName("state") val state: String = "open",
    @SerialName("draft") val draft: Boolean = false,
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    @SerialName("repository_url") val repositoryUrl: String = "",
    @SerialName("comments") val comments: Int = 0,
    @SerialName("pull_request") val pullRequest: GithubSearchPrMarkerDto? = null,
)

@Serializable
internal data class GithubSearchPrMarkerDto(
    @SerialName("merged_at") val mergedAt: String? = null,
)

@Serializable
internal data class ForgejoSearchIssueItemDto(
    @SerialName("number") val number: Int,
    @SerialName("title") val title: String = "",
    @SerialName("state") val state: String = "open",
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    @SerialName("comments") val comments: Int = 0,
    @SerialName("repository") val repository: ForgejoSearchIssueRepoDto? = null,
    @SerialName("pull_request") val pullRequest: ForgejoSearchPrMarkerDto? = null,
)

@Serializable
internal data class ForgejoSearchIssueRepoDto(
    @SerialName("owner") val owner: String = "",
    @SerialName("name") val name: String = "",
    @SerialName("full_name") val fullName: String = "",
)

@Serializable
internal data class ForgejoSearchPrMarkerDto(
    @SerialName("merged") val merged: Boolean = false,
    @SerialName("draft") val draft: Boolean = false,
)

internal fun InboxThreadEntity.toDomain(): InboxThread =
    InboxThread(
        host = host,
        threadId = threadId,
        repoOwner = repoOwner,
        repoName = repoName,
        subjectType = subjectType,
        subjectTitle = subjectTitle,
        subjectUrl = subjectUrl,
        latestCommentUrl = latestCommentUrl,
        reason = reason,
        remoteUnread = remoteUnread,
        remoteUpdatedAt = remoteUpdatedAt,
        remoteUpdatedAtEpochMs = remoteUpdatedAtEpochMs,
        localUnreadOverride = localUnreadOverride,
        localPinned = localPinned,
        localArchived = localArchived,
        cachedSubjectState = cachedSubjectState,
    )

internal fun GithubNotificationDto.toEntity(): InboxThreadEntity {
    val owner = repository.owner?.login?.ifBlank { null } ?: repository.fullName.substringBefore('/', "")
    val repoName = repository.name.ifBlank { repository.fullName.substringAfter('/', "") }
    val epochMs = parseInboxTimestampEpochMs(updatedAt)
    return InboxThreadEntity(
        host = GITHUB_INBOX_HOST,
        threadId = id,
        repoOwner = owner,
        repoName = repoName,
        subjectType = subject.type,
        subjectTitle = subject.title,
        subjectUrl = KomiLinkRouter.normalizeInboxSubjectUrl(subject.url),
        latestCommentUrl = KomiLinkRouter.normalizeInboxSubjectUrl(subject.latestCommentUrl),
        reason = reason,
        remoteUnread = unread,
        localUnreadOverride = null,
        localPinned = false,
        localArchived = false,
        cachedSubjectState = null,
        remoteUpdatedAt = updatedAt,
        remoteUpdatedAtEpochMs = epochMs,
        lastSyncedUpdatedAtEpochMs = epochMs,
    )
}

internal fun ForgejoNotificationDto.toEntity(host: String): InboxThreadEntity {
    val owner = repository.owner?.login?.ifBlank { null } ?: repository.fullName.substringBefore('/', "")
    val repoName = repository.name.ifBlank { repository.fullName.substringAfter('/', "") }
    val epochMs = parseInboxTimestampEpochMs(updatedAt)
    return InboxThreadEntity(
        host = host.trim().lowercase(),
        threadId = id.toString(),
        repoOwner = owner,
        repoName = repoName,
        subjectType = subject.type,
        subjectTitle = subject.title,
        subjectUrl = KomiLinkRouter.normalizeInboxSubjectUrl(subject.url),
        latestCommentUrl = KomiLinkRouter.normalizeInboxSubjectUrl(subject.latestCommentUrl),
        reason = if (pinned) "pinned" else "subscribed",
        remoteUnread = unread,
        localUnreadOverride = null,
        localPinned = false,
        localArchived = false,
        cachedSubjectState = subject.state,
        remoteUpdatedAt = updatedAt,
        remoteUpdatedAtEpochMs = epochMs,
        lastSyncedUpdatedAtEpochMs = epochMs,
    )
}

internal fun GithubSearchIssueItemDto.toWorkItem(expectPullRequest: Boolean): CrossRepoWorkItem {
    val parts = repositoryUrl.substringAfter("/repos/", "").split('/')
    val owner = parts.getOrNull(0).orEmpty()
    val repo = parts.getOrNull(1).orEmpty()
    val isPr = expectPullRequest || pullRequest != null
    val resolvedState =
        when {
            isPr && !pullRequest?.mergedAt.isNullOrBlank() -> CrossRepoWorkItemState.MERGED
            state.equals("closed", ignoreCase = true) -> CrossRepoWorkItemState.CLOSED
            isPr && draft -> CrossRepoWorkItemState.DRAFT
            else -> CrossRepoWorkItemState.OPEN
        }
    return CrossRepoWorkItem(
        sourceHost = null,
        owner = owner,
        repo = repo,
        number = number,
        title = title,
        isPullRequest = isPr,
        state = resolvedState,
        updatedAt = updatedAt,
        htmlUrl = htmlUrl,
        commentsCount = comments,
    )
}

internal fun ForgejoSearchIssueItemDto.toWorkItem(
    host: String,
    expectPullRequest: Boolean,
): CrossRepoWorkItem {
    val fullName = repository?.fullName.orEmpty()
    val owner = repository?.owner?.ifBlank { null } ?: fullName.substringBefore('/', "")
    val repo = repository?.name?.ifBlank { null } ?: fullName.substringAfter('/', "")
    val isPr = expectPullRequest || pullRequest != null
    val resolvedState =
        when {
            isPr && pullRequest?.merged == true -> CrossRepoWorkItemState.MERGED
            state.equals("closed", ignoreCase = true) -> CrossRepoWorkItemState.CLOSED
            isPr && pullRequest?.draft == true -> CrossRepoWorkItemState.DRAFT
            else -> CrossRepoWorkItemState.OPEN
        }
    return CrossRepoWorkItem(
        sourceHost = host.trim().lowercase(),
        owner = owner,
        repo = repo,
        number = number,
        title = title,
        isPullRequest = isPr,
        state = resolvedState,
        updatedAt = updatedAt,
        htmlUrl = htmlUrl,
        commentsCount = comments,
    )
}

internal const val GITHUB_INBOX_HOST = "github.com"
