package zed.rainxch.repopages.domain.model

enum class RepoRefKind {
    BRANCH,
    TAG,
}

data class RepoRefItem(
    val name: String,
    val commitSha: String,
    val kind: RepoRefKind,
)

enum class RepoTreeEntryType {
    FILE,
    DIR,
    SYMLINK,
    SUBMODULE,
}

data class RepoTreeEntry(
    val name: String,
    val path: String,
    val type: RepoTreeEntryType,
    val sizeBytes: Long = 0L,
    val downloadUrl: String? = null,
    val sha: String = "",
)

enum class RepoFileContentStatus {
    TEXT,
    TOO_LARGE,
    BINARY,
}

data class RepoFileContent(
    val path: String,
    val ref: String,
    val sizeBytes: Long,
    val status: RepoFileContentStatus,
    val text: String? = null,
    val downloadUrl: String? = null,
)

data class UnifiedDiffFile(
    val path: String,
    val previousPath: String? = null,
    val status: String = "modified",
    val additions: Int = 0,
    val deletions: Int = 0,
    val patch: String = "",
)

data class PermissionDelta(
    val addedPermissions: List<String> = emptyList(),
    val removedPermissions: List<String> = emptyList(),
) {
    val hasChanges: Boolean
        get() = addedPermissions.isNotEmpty() || removedPermissions.isNotEmpty()
}

data class RepoCompareResult(
    val baseRef: String,
    val headRef: String,
    val aheadBy: Int = 0,
    val behindBy: Int = 0,
    val totalCommits: Int = 0,
    val files: List<UnifiedDiffFile> = emptyList(),
    val permissionDelta: PermissionDelta = PermissionDelta(),
)
