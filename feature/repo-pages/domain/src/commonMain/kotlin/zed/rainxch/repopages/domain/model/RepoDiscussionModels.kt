package zed.rainxch.repopages.domain.model

enum class ReactionKind(
    val restValue: String,
    val graphqlContent: String,
    val emoji: String,
) {
    THUMBS_UP("+1", "THUMBS_UP", "\uD83D\uDC4D"),
    THUMBS_DOWN("-1", "THUMBS_DOWN", "\uD83D\uDC4E"),
    LAUGH("laugh", "LAUGH", "\uD83D\uDE04"),
    HOORAY("hooray", "HOORAY", "\uD83C\uDF89"),
    CONFUSED("confused", "CONFUSED", "\uD83D\uDE15"),
    HEART("heart", "HEART", "\u2764\uFE0F"),
    ROCKET("rocket", "ROCKET", "\uD83D\uDE80"),
    EYES("eyes", "EYES", "\uD83D\uDC40"),
    ;

    companion object {
        fun fromWire(raw: String): ReactionKind? =
            entries.firstOrNull {
                it.restValue.equals(raw, ignoreCase = true) ||
                    it.graphqlContent.equals(raw, ignoreCase = true)
            }
    }
}

data class CiFailureSummary(
    val checkName: String,
    val jobId: Long?,
    val conclusion: String,
    val failedSteps: List<String> = emptyList(),
    val htmlUrl: String? = null,
)

data class DeviceEnvironmentInfo(
    val appName: String,
    val installedVersionName: String,
    val installedVersionCode: Long,
    val abiVariant: String,
    val osApiLabel: String,
    val installerType: String,
)

data class AttachmentPayload(
    val fileName: String,
    val mimeType: String,
    val bytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AttachmentPayload) return false
        return fileName == other.fileName && mimeType == other.mimeType && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = fileName.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + bytes.contentHashCode()
        return result
    }
}

data class ForgejoAttachmentDraft(
    val sourceHost: String,
    val owner: String,
    val repo: String,
    val issueNumber: Int,
    val bodyText: String,
    val attachment: AttachmentPayload,
    val pendingCommentId: Long? = null,
    val uploadedImageUrl: String? = null,
)

sealed interface AttachmentUploadOutcome {
    data class Uploaded(
        val imageUrl: String,
        val markdownSnippet: String,
    ) : AttachmentUploadOutcome

    data class NeedsAssetsRepoConfirmation(
        val ownerLogin: String,
        val repoName: String = DEFAULT_ASSETS_REPO_NAME,
    ) : AttachmentUploadOutcome

    data class Failed(
        val message: String,
    ) : AttachmentUploadOutcome

    companion object {
        const val DEFAULT_ASSETS_REPO_NAME = "komi-assets"
    }
}

data class ForgejoAttachmentSubmitResult(
    val comment: IssueComment?,
    val updatedDraft: ForgejoAttachmentDraft,
    val errorMessage: String? = null,
) {
    val isSuccess: Boolean
        get() = comment != null && errorMessage == null
}
