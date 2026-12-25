package zed.rainxch.core.domain.model.account.github

import kotlinx.serialization.Serializable

@Serializable
data class RepoPermissions(
    val admin: Boolean = false,
    val maintain: Boolean = false,
    val push: Boolean = false,
    val triage: Boolean = false,
    val pull: Boolean = true,
)

object ForgeCapabilityGuard {
    fun canCreateOrComment(
        isAuthenticated: Boolean,
        isArchived: Boolean = false,
        isLocked: Boolean = false,
    ): Boolean = isAuthenticated && !isArchived && !isLocked

    fun canToggleIssueState(
        authorLogin: String?,
        viewerLogin: String?,
        permissions: RepoPermissions? = null,
        isArchived: Boolean = false,
    ): Boolean {
        if (isArchived || viewerLogin.isNullOrBlank()) return false
        val isAuthor = !authorLogin.isNullOrBlank() && authorLogin.equals(viewerLogin, ignoreCase = true)
        val hasMaintainerAccess =
            permissions?.push == true ||
                permissions?.triage == true ||
                permissions?.maintain == true ||
                permissions?.admin == true
        return isAuthor || hasMaintainerAccess
    }

    fun canUploadDirectUserAttachment(permissions: RepoPermissions?): Boolean = permissions?.push == true
}
