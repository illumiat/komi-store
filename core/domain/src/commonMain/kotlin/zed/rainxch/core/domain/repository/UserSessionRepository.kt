package zed.rainxch.core.domain.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import zed.rainxch.core.domain.model.account.SessionSnapshot
import zed.rainxch.core.domain.model.account.UserProfile
import zed.rainxch.core.domain.model.account.github.GithubRepoSummary
import zed.rainxch.core.domain.model.account.github.GithubUser

@Suppress("TooManyFunctions")
interface UserSessionRepository {
    fun isUserLoggedIn(): Flow<Boolean>

    fun getUser(): Flow<UserProfile?>

    suspend fun isCurrentlyUserLoggedIn(): Boolean

    val lastKnownSession: SessionSnapshot?

    suspend fun primeSession()

    fun clearLastKnownSession()

    val sessionExpiredEvent: SharedFlow<Unit>

    suspend fun notifySessionExpired(tokenKey: String?)

    suspend fun notifyRequestSucceeded(tokenKey: String?)

    suspend fun logout()

    suspend fun getUserRepositories(
        sourceHost: String? = null,
        page: Int = 1,
        perPage: Int = DEFAULT_SOCIAL_PAGE_SIZE,
    ): Result<List<GithubRepoSummary>> = Result.success(emptyList())

    suspend fun getUserFollowers(
        sourceHost: String? = null,
        page: Int = 1,
        perPage: Int = DEFAULT_SOCIAL_PAGE_SIZE,
    ): Result<List<GithubUser>> = Result.success(emptyList())

    suspend fun getUserFollowing(
        sourceHost: String? = null,
        page: Int = 1,
        perPage: Int = DEFAULT_SOCIAL_PAGE_SIZE,
    ): Result<List<GithubUser>> = Result.success(emptyList())

    companion object {
        const val DEFAULT_SOCIAL_PAGE_SIZE = 30
    }
}
