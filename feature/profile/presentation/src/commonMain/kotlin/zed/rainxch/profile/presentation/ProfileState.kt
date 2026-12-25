package zed.rainxch.profile.presentation

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import zed.rainxch.core.domain.model.account.UserProfile
import zed.rainxch.core.domain.model.account.github.GithubRepoSummary
import zed.rainxch.core.domain.model.account.github.GithubUser

sealed interface ProfileSession {
    data object Loading : ProfileSession

    data object SignedOut : ProfileSession

    data class SignedIn(
        val profile: UserProfile,
    ) : ProfileSession
}

enum class ProfileSocialTab {
    REPOSITORIES,
    FOLLOWERS,
    FOLLOWING,
}

enum class ProfileWorkspaceSection {
    INBOX,
    STARS,
    FAVOURITES,
    RECENTLY_VIEWED,
    ANNOUNCEMENTS,
    WHATS_NEW,
}

data class ProfileState(
    val session: ProfileSession = ProfileSession.SignedOut,
    val isLogoutDialogVisible: Boolean = false,
    val isAccountSheetVisible: Boolean = false,
    val isAboutSheetVisible: Boolean = false,
    val activeSocialTab: ProfileSocialTab? = null,
    val isSocialLoading: Boolean = false,
    val socialError: String? = null,
    val socialRepos: ImmutableList<GithubRepoSummary> = persistentListOf(),
    val socialUsers: ImmutableList<GithubUser> = persistentListOf(),
    val activeWorkspace: ProfileWorkspaceSection = ProfileWorkspaceSection.ANNOUNCEMENTS,
) {
    val isUserLoggedIn: Boolean get() = session !is ProfileSession.SignedOut

    val userProfile: UserProfile? get() = (session as? ProfileSession.SignedIn)?.profile
}
