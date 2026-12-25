package zed.rainxch.profile.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import zed.rainxch.core.domain.model.account.SessionSnapshot
import zed.rainxch.core.domain.repository.UserSessionRepository

class ProfileViewModel(
    private val userSessionRepository: UserSessionRepository,
) : ViewModel() {
    private var userProfileJob: Job? = null
    private var socialJob: Job? = null

    private val _state =
        MutableStateFlow(
            ProfileState(session = sessionFrom(userSessionRepository.lastKnownSession)),
        )

    val state = _state.asStateFlow()

    private val _events = Channel<ProfileEvent>(capacity = Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    init {
        observeLoggedInStatus()
    }

    private fun setSession(session: ProfileSession) {
        _state.update { it.copy(session = session) }
    }

    private fun observeLoggedInStatus() {
        viewModelScope.launch {
            userSessionRepository
                .isUserLoggedIn()
                .collect { isLoggedIn ->
                    if (isLoggedIn) {
                        if (_state.value.session !is ProfileSession.SignedIn) {
                            setSession(ProfileSession.Loading)
                        }
                        loadUserProfile()
                    } else {
                        clearSignedInState()
                    }
                }
        }
    }

    private fun clearSignedInState() {
        userProfileJob?.cancel()
        socialJob?.cancel()
        userSessionRepository.clearLastKnownSession()
        _state.update {
            it.copy(
                session = ProfileSession.SignedOut,
                activeSocialTab = null,
                isSocialLoading = false,
                socialError = null,
                socialRepos = persistentListOf(),
                socialUsers = persistentListOf(),
            )
        }
    }

    private fun loadUserProfile() {
        userProfileJob?.cancel()
        userProfileJob =
            viewModelScope.launch {
                userSessionRepository.getUser().collect { profile ->
                    if (profile != null) {
                        setSession(ProfileSession.SignedIn(profile))
                    }
                }
            }
    }

    private fun loadSocialTab(tab: ProfileSocialTab) {
        socialJob?.cancel()
        _state.update {
            it.copy(
                activeSocialTab = tab,
                isSocialLoading = true,
                socialError = null,
                socialRepos = persistentListOf(),
                socialUsers = persistentListOf(),
            )
        }
        socialJob =
            viewModelScope.launch {
                fetchSocialTab(tab)
            }
    }

    private suspend fun fetchSocialTab(tab: ProfileSocialTab) {
        when (tab) {
            ProfileSocialTab.REPOSITORIES -> {
                userSessionRepository
                    .getUserRepositories()
                    .onSuccess { repos -> _state.update { it.copy(isSocialLoading = false, socialRepos = repos.toImmutableList()) } }
                    .onFailure { handleSocialError(it) }
            }

            ProfileSocialTab.FOLLOWERS -> {
                userSessionRepository
                    .getUserFollowers()
                    .onSuccess { users -> _state.update { it.copy(isSocialLoading = false, socialUsers = users.toImmutableList()) } }
                    .onFailure { handleSocialError(it) }
            }

            ProfileSocialTab.FOLLOWING -> {
                userSessionRepository
                    .getUserFollowing()
                    .onSuccess { users -> _state.update { it.copy(isSocialLoading = false, socialUsers = users.toImmutableList()) } }
                    .onFailure { handleSocialError(it) }
            }
        }
    }

    private fun handleSocialError(error: Throwable) {
        if (error is CancellationException) throw error
        _state.update { it.copy(isSocialLoading = false, socialError = error.message ?: "load_failed") }
    }

    private fun confirmLogout() {
        viewModelScope.launch {
            runCatching {
                userSessionRepository.logout()
            }.onSuccess {
                _state.update { it.copy(isLogoutDialogVisible = false) }
                setSession(ProfileSession.SignedOut)
                _events.send(ProfileEvent.OnLogoutSuccessful)
            }.onFailure { error ->
                if (error is CancellationException) throw error
                _state.update { it.copy(isLogoutDialogVisible = false) }
                error.message?.let { _events.send(ProfileEvent.OnLogoutError(it)) }
            }
        }
    }

    fun onAction(action: ProfileAction) {
        when (action) {
            ProfileAction.OnLogoutClick -> {
                _state.update { it.copy(isAccountSheetVisible = false, isLogoutDialogVisible = true) }
            }

            ProfileAction.OnLogoutConfirmClick -> {
                confirmLogout()
            }

            ProfileAction.OnLogoutDismiss -> {
                _state.update { it.copy(isLogoutDialogVisible = false) }
            }

            ProfileAction.OnAccountSheetOpen -> {
                _state.update { it.copy(isAccountSheetVisible = true) }
            }

            ProfileAction.OnAccountSheetDismiss -> {
                _state.update { it.copy(isAccountSheetVisible = false) }
            }

            ProfileAction.OnAboutSheetOpen -> {
                _state.update { it.copy(isAboutSheetVisible = true) }
            }

            ProfileAction.OnAboutSheetDismiss -> {
                _state.update { it.copy(isAboutSheetVisible = false) }
            }

            is ProfileAction.OnSocialTabClick -> {
                loadSocialTab(action.tab)
            }

            ProfileAction.OnSocialSheetDismiss -> {
                socialJob?.cancel()
                _state.update { it.copy(activeSocialTab = null, isSocialLoading = false, socialError = null) }
            }

            is ProfileAction.OnWorkspaceSelected -> {
                _state.update { it.copy(activeWorkspace = action.section) }
            }

            else -> {}
        }
    }
}

private fun sessionFrom(snapshot: SessionSnapshot?): ProfileSession {
    if (snapshot == null || !snapshot.isLoggedIn) return ProfileSession.SignedOut
    val profile = snapshot.profile
    return if (profile != null) ProfileSession.SignedIn(profile) else ProfileSession.Loading
}
