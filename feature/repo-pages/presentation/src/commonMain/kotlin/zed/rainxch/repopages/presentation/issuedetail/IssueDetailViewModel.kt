package zed.rainxch.repopages.presentation.issuedetail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import kotlinx.collections.immutable.minus
import kotlinx.collections.immutable.plus
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import zed.rainxch.core.domain.getOsVersion
import zed.rainxch.core.domain.getPlatform
import zed.rainxch.core.domain.repository.InstalledAppsRepository
import zed.rainxch.core.domain.repository.TweaksRepository
import zed.rainxch.core.domain.repository.UserSessionRepository
import zed.rainxch.core.domain.scheduling.RequestResidency
import zed.rainxch.core.domain.scheduling.RequestResidencyElement
import zed.rainxch.core.domain.scheduling.SceneSlot
import zed.rainxch.core.domain.scheduling.SceneTicket
import zed.rainxch.core.presentation.navigation.GithubStoreGraph
import zed.rainxch.core.presentation.utils.toUserMessage
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.failed_to_load
import zed.rainxch.githubstore.core.presentation.res.repo_pages_comment_failed
import zed.rainxch.githubstore.core.presentation.res.repo_pages_comment_posted
import zed.rainxch.githubstore.core.presentation.res.repo_pages_comment_sign_in
import zed.rainxch.githubstore.core.presentation.res.repo_pages_react_failed
import zed.rainxch.githubstore.core.presentation.res.repo_pages_react_sign_in
import zed.rainxch.repopages.domain.model.AttachmentPayload
import zed.rainxch.repopages.domain.model.AttachmentUploadOutcome
import zed.rainxch.repopages.domain.model.DeviceEnvironmentInfo
import zed.rainxch.repopages.domain.model.ForgejoAttachmentDraft
import zed.rainxch.repopages.domain.model.ReactionKind
import zed.rainxch.repopages.domain.model.RepoIssueDetail
import zed.rainxch.repopages.domain.repository.RepoPagesRepository
import zed.rainxch.repopages.domain.utils.DeviceEnvironmentSummaryBuilder

@Suppress("TooManyFunctions", "LongParameterList")
class IssueDetailViewModel(
    savedStateHandle: SavedStateHandle,
    private val repository: RepoPagesRepository,
    private val userSessionRepository: UserSessionRepository,
    private val installedAppsRepository: InstalledAppsRepository? = null,
    private val tweaksRepository: TweaksRepository? = null,
) : ViewModel() {
    internal constructor(
        owner: String,
        repo: String,
        issueNumber: Int,
        repository: RepoPagesRepository,
        userSessionRepository: UserSessionRepository,
        sourceHost: String? = null,
    ) : this(
        savedStateHandle =
            SavedStateHandle(
                buildMap {
                    put("owner", owner)
                    put("repo", repo)
                    put("issueNumber", issueNumber)
                    if (sourceHost != null) put("sourceHost", sourceHost)
                },
            ),
        repository = repository,
        userSessionRepository = userSessionRepository,
    )

    private val route = savedStateHandle.toRoute<GithubStoreGraph.RepoIssueDetailScreen>()
    private val owner: String = route.owner
    private val repo: String = route.repo
    private val issueNumber: Int = route.issueNumber
    private val sourceHost: String? = route.sourceHost

    val sceneTicket: SceneTicket = SceneTicket(SceneSlot.StackScreen, "issue:$owner/$repo:$issueNumber:${hashCode()}")
    private val sceneScope: CoroutineScope
        get() = CoroutineScope(viewModelScope.coroutineContext + RequestResidencyElement(RequestResidency.SceneBound(sceneTicket)))
    private val _state = MutableStateFlow(IssueDetailUiState(issueNumber = issueNumber, sourceHost = sourceHost))
    val state = _state.asStateFlow()

    private val _events = Channel<IssueDetailEvent>()
    val events = _events.receiveAsFlow()

    init {
        load()
        loadInstalledEnvironmentInfo()
        sceneScope.launch {
            _state.update { it.copy(isLoggedIn = userSessionRepository.isCurrentlyUserLoggedIn()) }
        }
    }

    private fun loadInstalledEnvironmentInfo() {
        val appsRepo = installedAppsRepository ?: return
        sceneScope.launch {
            val matched =
                appsRepo.getAllInstalledApps().firstOrNull()?.firstOrNull { app ->
                    app.repoOwner.equals(owner, ignoreCase = true) &&
                        app.repoName.equals(repo, ignoreCase = true) &&
                        (app.sourceHost.orEmpty().equals(sourceHost.orEmpty(), ignoreCase = true))
                } ?: return@launch
            val installer = tweaksRepository?.getInstallerType()?.firstOrNull()?.name ?: "DEFAULT"
            _state.update {
                it.copy(
                    deviceEnvInfo =
                        DeviceEnvironmentInfo(
                            appName = matched.appName,
                            installedVersionName = matched.installedVersionName ?: matched.installedVersion,
                            installedVersionCode = matched.installedVersionCode,
                            abiVariant = matched.preferredAssetVariant ?: matched.systemArchitecture,
                            osApiLabel = "${getPlatform().name} ${getOsVersion()}",
                            installerType = installer,
                        ),
                )
            }
        }
    }

    @Suppress("CyclomaticComplexMethod")
    fun onAction(action: IssueDetailAction) {
        when (action) {
            IssueDetailAction.OnBackClick -> Unit
            is IssueDetailAction.OnCommentChange -> _state.update { it.copy(commentText = action.comment) }
            IssueDetailAction.OnPostComment -> postComment()
            is IssueDetailAction.OnReactComment -> reactToComment(action.id)
            IssueDetailAction.OnReactIssue -> reactToIssue()
            is IssueDetailAction.OnToggleReaction -> toggleEmojiReaction(action.kind)
            IssueDetailAction.OnRetryClick -> load()
            IssueDetailAction.OnTogglePreview -> _state.update { it.copy(isPreviewMode = !it.isPreviewMode) }
            IssueDetailAction.OnToggleCiExpanded -> _state.update { it.copy(ciExpanded = !it.ciExpanded) }
            IssueDetailAction.OnInsertDeviceEnvironment -> insertEnvironmentSummary()
            is IssueDetailAction.OnOpenLightbox -> _state.update { it.copy(lightboxImageUrl = action.url) }
            IssueDetailAction.OnDismissLightbox -> _state.update { it.copy(lightboxImageUrl = null) }
            is IssueDetailAction.OnAttachmentSelected -> uploadAttachment(action.payload, confirmedAssetsRepo = false)
            IssueDetailAction.OnConfirmCreateAssetsRepo -> confirmAssetsRepoAndUpload()
            IssueDetailAction.OnDismissAssetsRepoConfirm -> _state.update { it.copy(showAssetsRepoConfirm = false) }
            IssueDetailAction.OnRetryAttachmentUpload -> retryAttachment()
        }
    }

    private fun insertEnvironmentSummary() {
        val info = _state.value.deviceEnvInfo ?: return
        val block = DeviceEnvironmentSummaryBuilder.buildMarkdown(info)
        _state.update { st ->
            val sep = if (st.commentText.isBlank()) "" else "\n\n"
            st.copy(commentText = st.commentText + sep + block)
        }
    }

    private fun uploadAttachment(
        payload: AttachmentPayload,
        confirmedAssetsRepo: Boolean,
    ) {
        _state.update { it.copy(pendingAttachment = payload, attachmentError = null) }
        val host = sourceHost
        if (host != null) {
            val draft =
                _state.value.forgejoDraft?.copy(
                    bodyText = _state.value.commentText,
                    attachment = payload,
                ) ?: ForgejoAttachmentDraft(
                    sourceHost = host,
                    owner = owner,
                    repo = repo,
                    issueNumber = issueNumber,
                    bodyText = _state.value.commentText,
                    attachment = payload,
                )
            submitForgejoDraft(draft)
            return
        }
        uploadGithubAttachment(payload, confirmedAssetsRepo)
    }

    private fun uploadGithubAttachment(
        payload: AttachmentPayload,
        confirmedAssetsRepo: Boolean,
    ) {
        sceneScope.launch {
            val viewerLogin =
                userSessionRepository
                    .getUser()
                    .firstOrNull()
                    ?.username
                    .orEmpty()
            val outcome =
                repository.uploadGithubAttachment(
                    owner = owner,
                    repo = repo,
                    repoId = 0L,
                    viewerLogin = viewerLogin,
                    permissions = null,
                    attachment = payload,
                    confirmedAssetsRepo = confirmedAssetsRepo,
                )
            when (outcome) {
                is AttachmentUploadOutcome.Uploaded -> {
                    _state.update { st ->
                        val sep = if (st.commentText.isBlank()) "" else "\n"
                        st.copy(
                            commentText = st.commentText + sep + outcome.markdownSnippet,
                            pendingAttachment = null,
                            showAssetsRepoConfirm = false,
                            attachmentError = null,
                        )
                    }
                    _events.send(IssueDetailEvent.OnMessage("图片已上传并插入草稿"))
                }

                is AttachmentUploadOutcome.NeedsAssetsRepoConfirmation -> {
                    _state.update {
                        it.copy(
                            showAssetsRepoConfirm = true,
                            assetsRepoOwner = outcome.ownerLogin,
                        )
                    }
                }

                is AttachmentUploadOutcome.Failed -> {
                    _state.update { it.copy(attachmentError = outcome.message) }
                }
            }
        }
    }

    private fun confirmAssetsRepoAndUpload() {
        val payload = _state.value.pendingAttachment ?: return
        _state.update { it.copy(showAssetsRepoConfirm = false) }
        uploadAttachment(payload, confirmedAssetsRepo = true)
    }

    private fun retryAttachment() {
        val forgeDraft = _state.value.forgejoDraft
        if (forgeDraft != null) {
            submitForgejoDraft(forgeDraft)
            return
        }
        val payload = _state.value.pendingAttachment ?: return
        uploadAttachment(payload, confirmedAssetsRepo = false)
    }

    private fun submitForgejoDraft(draft: ForgejoAttachmentDraft) {
        sceneScope.launch {
            _state.update { it.copy(isPostingComment = true, attachmentError = null) }
            val result = repository.submitForgejoCommentWithAttachment(draft)
            val comment = result.comment
            if (result.isSuccess && comment != null) {
                _state.update { st ->
                    val detail = st.detail
                    st.copy(
                        isPostingComment = false,
                        commentText = "",
                        pendingAttachment = null,
                        forgejoDraft = null,
                        attachmentError = null,
                        detail = detail?.copy(comments = detail.comments + comment),
                    )
                }
                _events.send(IssueDetailEvent.OnMessage(getString(Res.string.repo_pages_comment_posted)))
            } else {
                _state.update {
                    it.copy(
                        isPostingComment = false,
                        forgejoDraft = result.updatedDraft,
                        attachmentError = result.errorMessage ?: "附件上传失败，草稿断点已保留",
                    )
                }
            }
        }
    }

    private fun toggleEmojiReaction(kind: ReactionKind) {
        sceneScope.launch {
            if (!userSessionRepository.isCurrentlyUserLoggedIn()) {
                _events.send(IssueDetailEvent.OnMessage(getString(Res.string.repo_pages_react_sign_in)))
                return@launch
            }
            val wasSelected = kind in _state.value.selectedReactions
            _state.update { st ->
                val count = (st.reactionCounts[kind] ?: 0) + if (wasSelected) -1 else 1
                st.copy(
                    selectedReactions = if (wasSelected) st.selectedReactions - kind else st.selectedReactions + kind,
                    reactionCounts = st.reactionCounts.putting(kind, count.coerceAtLeast(0)),
                )
            }
            repository
                .toggleReaction(
                    owner = owner,
                    repo = repo,
                    targetNodeId = null,
                    issueNumber = issueNumber,
                    commentId = null,
                    reaction = kind,
                    remove = wasSelected,
                    sourceHost = sourceHost,
                ).onFailure { e ->
                    _state.update { st ->
                        val reverted = (st.reactionCounts[kind] ?: 0) + if (wasSelected) 1 else -1
                        st.copy(
                            selectedReactions = if (wasSelected) st.selectedReactions + kind else st.selectedReactions - kind,
                            reactionCounts = st.reactionCounts.putting(kind, reverted.coerceAtLeast(0)),
                        )
                    }
                    _events.send(IssueDetailEvent.OnMessage(e.toUserMessage(Res.string.repo_pages_react_failed)))
                }
        }
    }

    private fun postComment() {
        val text = _state.value.commentText.trim()
        if (text.isEmpty() || _state.value.isPostingComment) return
        sceneScope.launch {
            if (!userSessionRepository.isCurrentlyUserLoggedIn()) {
                _events.send(IssueDetailEvent.OnMessage(getString(Res.string.repo_pages_comment_sign_in)))
                return@launch
            }
            _state.update { it.copy(isPostingComment = true) }
            repository
                .addIssueComment(owner = owner, repo = repo, number = issueNumber, body = text, sourceHost = sourceHost)
                .onSuccess { comment ->
                    _state.update { st ->
                        val detail = st.detail
                        st.copy(
                            isPostingComment = false,
                            commentText = "",
                            isPreviewMode = false,
                            detail = detail?.copy(comments = detail.comments + comment),
                        )
                    }
                    _events.send(IssueDetailEvent.OnMessage(getString(Res.string.repo_pages_comment_posted)))
                }.onFailure { e ->
                    _state.update { it.copy(isPostingComment = false) }
                    _events.send(IssueDetailEvent.OnMessage(e.toUserMessage(Res.string.repo_pages_comment_failed)))
                }
        }
    }

    private fun reactToIssue() {
        if (_state.value.isReactingIssue) return
        sceneScope.launch {
            if (!userSessionRepository.isCurrentlyUserLoggedIn()) {
                _events.send(IssueDetailEvent.OnMessage(getString(Res.string.repo_pages_react_sign_in)))
                return@launch
            }
            _state.update { st ->
                st.copy(
                    isReactingIssue = true,
                    detail = st.detail?.copy(reactionThumbsUp = st.detail.reactionThumbsUp + 1),
                )
            }
            repository
                .reactToIssue(owner = owner, repo = repo, number = issueNumber, sourceHost = sourceHost)
                .onFailure { e ->
                    _state.update { st ->
                        st.copy(
                            isReactingIssue = false,
                            detail = st.detail?.copy(reactionThumbsUp = (st.detail.reactionThumbsUp - 1).coerceAtLeast(0)),
                        )
                    }
                    _events.send(IssueDetailEvent.OnMessage(e.toUserMessage(Res.string.repo_pages_react_failed)))
                }.onSuccess { created ->
                    _state.update { st ->
                        st.copy(
                            isReactingIssue = false,
                            detail =
                                if (created) {
                                    st.detail
                                } else {
                                    st.detail?.copy(reactionThumbsUp = (st.detail.reactionThumbsUp - 1).coerceAtLeast(0))
                                },
                        )
                    }
                }
        }
    }

    private fun reactToComment(commentId: Long) {
        if (commentId in _state.value.reactingCommentIds) return
        sceneScope.launch {
            if (!userSessionRepository.isCurrentlyUserLoggedIn()) {
                _events.send(IssueDetailEvent.OnMessage(getString(Res.string.repo_pages_react_sign_in)))
                return@launch
            }
            _state.update { st ->
                st.copy(
                    reactingCommentIds = st.reactingCommentIds + commentId,
                    detail = st.detail?.bumpComment(commentId, +1),
                )
            }
            repository
                .reactToComment(owner, repo, commentId, sourceHost = sourceHost)
                .onFailure { e ->
                    _state.update { st ->
                        st.copy(
                            reactingCommentIds = st.reactingCommentIds - commentId,
                            detail = st.detail?.bumpComment(commentId, -1),
                        )
                    }
                    _events.send(IssueDetailEvent.OnMessage(e.toUserMessage(Res.string.repo_pages_react_failed)))
                }.onSuccess { created ->
                    _state.update { st ->
                        st.copy(
                            reactingCommentIds = st.reactingCommentIds - commentId,
                            detail = if (created) st.detail else st.detail?.bumpComment(commentId, -1),
                        )
                    }
                }
        }
    }

    private fun load() {
        sceneScope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null) }
            repository
                .getIssueDetail(owner, repo, issueNumber, sourceHost = sourceHost)
                .onSuccess { detail ->
                    _state.update {
                        it.copy(
                            isLoading = false,
                            detail = detail,
                            errorMessage = null,
                            issueNumber = issueNumber,
                        )
                    }
                    // Only pull requests with a real headSha query failed CI checks; plain issues skip it.
                    val sha = detail.headSha?.takeIf { it.isNotBlank() }
                    if (detail.isPullRequest && sha != null) {
                        repository
                            .getFailedCiChecks(owner, repo, commitSha = sha, sourceHost = sourceHost)
                            .onSuccess { failures ->
                                _state.update { it.copy(ciFailures = failures.toImmutableList()) }
                            }
                    }
                }.onFailure { e ->
                    _state.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = e.toUserMessage(Res.string.failed_to_load),
                        )
                    }
                }
        }
    }

    private fun RepoIssueDetail.bumpComment(
        commentId: Long,
        delta: Int,
    ): RepoIssueDetail =
        copy(
            comments =
                comments.map { c ->
                    if (c.id == commentId) c.copy(reactionThumbsUp = (c.reactionThumbsUp + delta).coerceAtLeast(0)) else c
                },
        )
}
