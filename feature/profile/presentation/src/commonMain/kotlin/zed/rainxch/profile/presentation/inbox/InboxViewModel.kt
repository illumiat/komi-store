package zed.rainxch.profile.presentation.inbox

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import zed.rainxch.core.domain.inbox.InboxRepository
import zed.rainxch.core.domain.inbox.InboxSyncStatus
import zed.rainxch.core.domain.inbox.InboxThread

sealed interface InboxEvent {
    data class Message(
        val text: String,
    ) : InboxEvent
}

class InboxViewModel(
    private val inboxRepository: InboxRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(InboxState())
    val state = _state.asStateFlow()

    private val _events = Channel<InboxEvent>(capacity = Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private var workItemsJob: Job? = null

    init {
        observeThreads()
        sync(force = false)
    }

    private fun observeThreads() {
        viewModelScope.launch {
            inboxRepository.observeActiveThreads().collect { threads ->
                _state.update { it.copy(activeThreads = threads.toImmutableList()) }
            }
        }
        viewModelScope.launch {
            inboxRepository.observeArchivedThreads().collect { threads ->
                _state.update { it.copy(archivedThreads = threads.toImmutableList()) }
            }
        }
        viewModelScope.launch {
            inboxRepository.observeUnreadCount().collect { count ->
                _state.update { it.copy(unreadCount = count) }
            }
        }
    }

    fun selectTab(tab: InboxTab) {
        _state.update { it.copy(selectedTab = tab, errorMessage = null) }
        val needsIssues = tab == InboxTab.MY_ISSUES && _state.value.myIssues.isEmpty()
        val needsPulls = tab == InboxTab.MY_PULLS && _state.value.myPulls.isEmpty()
        if (needsIssues || needsPulls) {
            loadWorkItems(tab)
        }
    }

    fun sync(force: Boolean = true) {
        if (_state.value.isSyncing) return
        viewModelScope.launch {
            _state.update { it.copy(isSyncing = true, errorMessage = null) }
            val result = inboxRepository.syncNotifications(force = force)
            _state.update {
                it.copy(
                    isSyncing = false,
                    syncStatus = result.status,
                    errorMessage = if (result.status == InboxSyncStatus.ERROR) result.errorMessage else null,
                )
            }
        }
    }

    fun archiveLocally(
        thread: InboxThread,
        archived: Boolean = true,
    ) {
        viewModelScope.launch {
            inboxRepository.archiveLocally(thread.host, thread.threadId, archived)
        }
    }

    fun toggleUnreadLocally(thread: InboxThread) {
        viewModelScope.launch {
            inboxRepository.toggleUnreadLocally(thread.host, thread.threadId, !thread.effectiveUnread)
        }
    }

    fun togglePinLocally(thread: InboxThread) {
        viewModelScope.launch {
            inboxRepository.togglePinLocally(thread.host, thread.threadId, !thread.localPinned)
        }
    }

    fun markDoneRemotely(thread: InboxThread) {
        viewModelScope.launch {
            inboxRepository
                .markDoneRemotely(thread.host, thread.threadId)
                .onSuccess { _events.send(InboxEvent.Message("已在云端标为已完成")) }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    _events.send(InboxEvent.Message(error.message ?: "云端标记失败"))
                }
        }
    }

    fun muteThreadRemotely(thread: InboxThread) {
        if (!thread.host.equals("github.com", ignoreCase = true)) return
        viewModelScope.launch {
            inboxRepository
                .muteThreadRemotely(thread.host, thread.threadId)
                .onSuccess { _events.send(InboxEvent.Message("已在云端静默该讨论")) }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    _events.send(InboxEvent.Message(error.message ?: "云端静默失败"))
                }
        }
    }

    private fun loadWorkItems(tab: InboxTab) {
        workItemsJob?.cancel()
        workItemsJob =
            viewModelScope.launch {
                _state.update { it.copy(isLoadingWorkItems = true, errorMessage = null) }
                val outcome =
                    if (tab == InboxTab.MY_PULLS) {
                        inboxRepository.getMyPullRequests()
                    } else {
                        inboxRepository.getMyIssues()
                    }
                outcome
                    .onSuccess { items ->
                        _state.update { current ->
                            if (tab == InboxTab.MY_PULLS) {
                                current.copy(isLoadingWorkItems = false, myPulls = items.toImmutableList())
                            } else {
                                current.copy(isLoadingWorkItems = false, myIssues = items.toImmutableList())
                            }
                        }
                    }.onFailure { error ->
                        if (error is CancellationException) throw error
                        _state.update { it.copy(isLoadingWorkItems = false, errorMessage = error.message ?: "加载失败") }
                    }
            }
    }
}
