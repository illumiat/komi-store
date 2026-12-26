package zed.rainxch.core.domain.model.installation

import zed.rainxch.core.domain.settlement.InstallSettlementVerdict
import zed.rainxch.core.domain.settlement.InstalledBaseline
import zed.rainxch.core.domain.settlement.PendingTarget
import zed.rainxch.core.domain.utils.VersionMath
import kotlin.time.Clock

// Narrow mapping bridge between InstalledApp rows and the decoupled core.domain.settlement kernel.

fun InstalledApp.toInstalledBaseline(): InstalledBaseline =
    InstalledBaseline(
        installedTag = installedVersion,
        versionName = installedVersionName,
        versionCode = installedVersionCode,
        signingFingerprint = signingFingerprint,
        boundAtMs = boundAt,
        releaseId = installedReleaseId,
        assetId = installedAssetId,
        installedDigest = ArtifactDigest.canonical(installedAssetDigest),
    )

fun InstalledApp.toPendingTarget(): PendingTarget {
    val sameTagSnapshotDigest =
        ArtifactDigest.canonical(latestAssetDigest).takeIf {
            pendingInstallVersion == null || VersionMath.isExactSameVersion(pendingInstallVersion, latestVersion)
        }
    return PendingTarget(
        isPendingInstall = isPendingInstall,
        releaseTag = pendingInstallVersion,
        releaseId = pendingInstallReleaseId,
        assetId = pendingInstallAssetId,
        expectedDigest = ArtifactDigest.canonical(pendingInstallAssetDigest),
        sameTagSnapshotDigest = sameTagSnapshotDigest,
        targetVersionCode = pendingInstallVersionCode ?: latestVersionCode,
        handoffStartedAtMs = pendingInstallStartedAt,
        hasParkedFile = !pendingInstallFilePath.isNullOrBlank(),
    )
}

// Commits a verified Landed verdict to the row while keeping pendingInstallFilePath intact so
// out-of-lock ParkedFileCleanup can safely delete the file and clear the path via CAS.
fun InstalledApp.applySettlementLanded(
    verdict: InstallSettlementVerdict.Landed,
    at: Long = verdict.settledAtMs,
): InstalledApp {
    val settled = withSettledInstallIdentity(verdict.versionCode, verdict.resolvedTag, verdict.provenDigest)
    val aligned =
        alignStaleLatestDigestBeforeProjection(
            settledReleaseId = settled.installedReleaseId,
            settledAssetId = settled.installedAssetId,
            provenDigest = verdict.provenDigest,
        )
    val finalUpdateAvailable =
        aligned.resolvePostInstallUpdateAvailable(
            landedTag = verdict.resolvedTag,
            landedReleaseId = settled.installedReleaseId,
            landedAssetId = settled.installedAssetId,
            landedDigest = settled.installedAssetDigest,
            landedReleasePublishedAt = settled.installedReleasePublishedAt,
            landedVersionCode = verdict.versionCode,
        )
    return settled
        .copy(
            isPendingInstall = false,
            pendingInstallVersion = null,
            pendingInstallAssetName = null,
            installedVersion = verdict.resolvedTag,
            installedVersionName = verdict.versionName,
            installedVersionCode = verdict.versionCode,
            latestAssetDigest = aligned.latestAssetDigest,
            isUpdateAvailable = finalUpdateAvailable,
            lastUpdatedAt = at,
            boundAt = at,
            advisory = null,
        ).withAdvancedLatestAssetIfLanded(
            updateStillAvailable = finalUpdateAvailable,
            landedReleaseId = settled.installedReleaseId,
            landedAssetId = settled.installedAssetId,
            landedDigest = ArtifactDigest.canonical(settled.installedAssetDigest),
            landedAssetName = settled.installedAssetName,
            landedAssetUrl = settled.installedAssetUrl,
        )
}

fun InstalledApp.settleInstallFromEvent(
    tag: String,
    versionName: String,
    versionCode: Long,
    at: Long = Clock.System.now().toEpochMilliseconds(),
    provenDigest: String? = null,
): InstalledApp =
    applySettlementLanded(
        verdict =
            InstallSettlementVerdict.Landed(
                resolvedTag = tag,
                versionName = versionName,
                versionCode = versionCode,
                settledAtMs = at,
                provenDigest = provenDigest,
            ),
        at = at,
    )

fun InstalledApp.withSettledInstallIdentity(
    versionCode: Long,
    resolvedTag: String = pendingInstallVersion ?: latestVersion ?: installedVersion,
    provenDigest: String? = null,
): InstalledApp {
    val targetCode = pendingInstallVersionCode ?: latestVersionCode ?: 0L
    val targetTag = pendingInstallVersion ?: latestVersion
    val targetVersionLanded =
        if (targetCode > 0L) {
            versionCode == targetCode
        } else {
            targetTag != null &&
                (VersionMath.isExactSameVersion(resolvedTag, targetTag) || VersionMath.isSameVersion(resolvedTag, targetTag))
        }
    val parkedBuildLanded = hasPendingIdentity && targetVersionLanded
    val recordedBuildStands = !parkedBuildLanded && versionCode == installedVersionCode
    val matchesLatestTag =
        latestVersion != null &&
            (VersionMath.isExactSameVersion(resolvedTag, latestVersion) || VersionMath.isSameVersion(resolvedTag, latestVersion))
    val authoritativeDigest =
        ArtifactDigest.canonical(provenDigest)
            ?: ArtifactDigest.canonical(
                resolveSettledField(parkedBuildLanded, recordedBuildStands, pendingInstallAssetDigest, installedAssetDigest),
            )
    return copy(
        installedReleaseId = resolveSettledField(parkedBuildLanded, recordedBuildStands, pendingInstallReleaseId, installedReleaseId),
        installedAssetId = resolveSettledField(parkedBuildLanded, recordedBuildStands, pendingInstallAssetId, installedAssetId),
        installedAssetDigest = authoritativeDigest,
        installedAssetName = resolveSettledAssetName(targetVersionLanded, recordedBuildStands, matchesLatestTag),
        installedAssetUrl = resolveSettledAssetUrl(targetVersionLanded, recordedBuildStands, matchesLatestTag),
        installedReleasePublishedAt =
            resolveSettledField(parkedBuildLanded, recordedBuildStands, pendingInstallReleasePublishedAt, installedReleasePublishedAt),
        pendingInstallReleaseId = null,
        pendingInstallAssetId = null,
        pendingInstallAssetDigest = null,
        pendingInstallReleasePublishedAt = null,
        pendingInstallStartedAt = null,
        pendingInstallVersionCode = null,
    )
}

private fun <T> resolveSettledField(
    parkedBuildLanded: Boolean,
    recordedBuildStands: Boolean,
    pendingValue: T?,
    installedValue: T?,
): T? =
    when {
        parkedBuildLanded -> pendingValue
        recordedBuildStands -> installedValue
        else -> null
    }

private fun InstalledApp.resolveSettledAssetName(
    targetVersionLanded: Boolean,
    recordedBuildStands: Boolean,
    matchesLatestTag: Boolean,
): String? =
    when {
        targetVersionLanded -> pendingInstallAssetName ?: latestAssetName.takeIf { matchesLatestTag } ?: installedAssetName
        recordedBuildStands -> installedAssetName
        else -> null
    }

private fun InstalledApp.resolveSettledAssetUrl(
    targetVersionLanded: Boolean,
    recordedBuildStands: Boolean,
    matchesLatestTag: Boolean,
): String? =
    when {
        targetVersionLanded && latestAssetUrl != null && matchesLatestTag -> latestAssetUrl
        recordedBuildStands -> installedAssetUrl
        else -> null
    }
