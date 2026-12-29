package zed.rainxch.core.domain.settlement

import zed.rainxch.core.domain.model.installation.DeviceChange

const val DEFAULT_PENDING_INSTALL_TIMEOUT_MS: Long = 24L * 60L * 60L * 1000L

data class InstalledBaseline(
    val installedTag: String,
    val versionName: String?,
    val versionCode: Long,
    val signingFingerprint: String?,
    val boundAtMs: Long?,
    val releaseId: Long?,
    val assetId: Long?,
    val installedDigest: String?,
)

data class PendingTarget(
    val isPendingInstall: Boolean,
    val releaseTag: String?,
    val releaseId: Long?,
    val assetId: Long?,
    val expectedDigest: String?,
    val sameTagSnapshotDigest: String?,
    val targetVersionCode: Long?,
    val handoffStartedAtMs: Long?,
    val hasParkedFile: Boolean,
) {
    val hasPendingIdentity: Boolean
        get() = releaseId != null || assetId != null || !expectedDigest.isNullOrBlank()
}

data class SettlementByteProbe(
    val installedApkSha256: String? = null,
    val parkedFileExists: Boolean = false,
    val parkedFileLength: Long? = null,
    val parkedFileSha256: String? = null,
    val sizeMismatchWithParkedFile: Boolean = false,
    val driftedDuringProbe: Boolean = false,
)

data class SystemObservation(
    val isInstalled: Boolean,
    val versionName: String,
    val versionCode: Long,
    val signingFingerprint: String?,
    val lastUpdateTimeMs: Long? = null,
    val isArchived: Boolean = false,
    val isSplitApk: Boolean = false,
    val apkSizeBytes: Long? = null,
    val byteProbe: SettlementByteProbe? = null,
)

enum class ProbeReason {
    SAME_VERSION_CODE,
    MISSING_VERSION_CODE,
    UNHANDED_PARK,
    SIGNER_CHANGED,
}

enum class AbandonReason {
    HANDOFF_EXPIRED,
    MISSING_PARKED_ARTIFACT,
}

sealed interface InstallSettlementVerdict {
    data class Landed(
        val resolvedTag: String,
        val versionName: String,
        val versionCode: Long,
        val settledAtMs: Long,
        val provenDigest: String? = null,
    ) : InstallSettlementVerdict

    data class NeedsByteProbe(
        val reason: ProbeReason,
    ) : InstallSettlementVerdict

    data class SupersededByExternal(
        val change: DeviceChange,
        val reason: String,
        val observedInstalledDigest: String? = null,
    ) : InstallSettlementVerdict

    data class Abandoned(
        val reason: AbandonReason,
    ) : InstallSettlementVerdict

    data object StillWaiting : InstallSettlementVerdict
}

sealed interface ReconcileOutcome {
    data object NoPendingInstall : ReconcileOutcome

    data class Settled(
        val verdict: InstallSettlementVerdict.Landed,
    ) : ReconcileOutcome

    data class SupersededByExternal(
        val verdict: InstallSettlementVerdict.SupersededByExternal,
    ) : ReconcileOutcome

    data class Abandoned(
        val verdict: InstallSettlementVerdict.Abandoned,
    ) : ReconcileOutcome

    data object StillWaiting : ReconcileOutcome
}

sealed interface ExternalChangeReconcileOutcome {
    data object SkippedPendingOrMissing : ExternalChangeReconcileOutcome

    data object Unchanged : ExternalChangeReconcileOutcome

    data object BindingPreservedTimestampAdvanced : ExternalChangeReconcileOutcome

    data object ReboundAsExternal : ExternalChangeReconcileOutcome
}
