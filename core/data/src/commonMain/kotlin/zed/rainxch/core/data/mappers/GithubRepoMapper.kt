package zed.rainxch.core.data.mappers

import zed.rainxch.core.data.dto.ForgejoRepoNetworkModel
import zed.rainxch.core.data.dto.GithubOwnerNetworkModel
import zed.rainxch.core.data.dto.GithubRepoNetworkModel
import zed.rainxch.core.domain.model.account.github.GithubRepoSummary
import zed.rainxch.core.domain.model.account.github.GithubUser

fun GithubOwnerNetworkModel.toGithubUser(): GithubUser =
    GithubUser(
        id = id,
        login = login,
        avatarUrl = avatarUrl,
        htmlUrl = htmlUrl,
    )

fun GithubRepoNetworkModel.toSummary(): GithubRepoSummary =
    GithubRepoSummary(
        id = id,
        name = name,
        fullName = fullName,
        owner = owner.toGithubUser(),
        description = description,
        htmlUrl = htmlUrl,
        stargazersCount = stargazersCount,
        forksCount = forksCount,
        language = language,
        topics = topics,
        releasesUrl = releasesUrl,
        updatedAt = updatedAt,
        defaultBranch = defaultBranch,
        isFork = fork,
    )

fun ForgejoRepoNetworkModel.toSummary(sourceHost: String): GithubRepoSummary {
    val normalizedHost = sourceHost.trim().lowercase()
    val resolvedFullName = fullName?.takeIf { it.isNotBlank() } ?: "${owner.login}/$name"
    return GithubRepoSummary(
        id = id,
        name = name,
        fullName = resolvedFullName,
        owner = owner.toGithubUser(),
        description = description,
        defaultBranch = defaultBranch?.takeIf { it.isNotBlank() } ?: "main",
        htmlUrl = htmlUrl,
        stargazersCount = starsCount,
        forksCount = forksCount,
        language = language,
        topics = null,
        releasesUrl = "https://$normalizedHost/api/v1/repos/$resolvedFullName/releases",
        updatedAt = updatedAt.orEmpty(),
        pushedAt = pushedAt,
        sourceHost = normalizedHost,
    )
}
