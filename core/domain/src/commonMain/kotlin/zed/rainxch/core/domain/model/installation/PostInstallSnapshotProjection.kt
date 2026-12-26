package zed.rainxch.core.domain.model.installation

import zed.rainxch.core.domain.update.VersionCoordinate
import zed.rainxch.core.domain.utils.VersionMath

// Projects an InstalledApp's update flag and stored latest* snapshot after a local install or
// external install is observed. Strictly decoupled from core.domain.settlement.

internal fun InstalledApp.alignStaleLatestDigestBeforeProjection(
    settledReleaseId: Long?,
    settledAssetId: Long?,
    provenDigest: String?,
): InstalledApp {
    val provenCanonical = ArtifactDigest.canonical(provenDigest) ?: return this
    val sameRelease = latestReleaseId != null && settledReleaseId != null && latestReleaseId == settledReleaseId
    val assetNotNewer = latestAssetId == null || (settledAssetId != null && settledAssetId >= latestAssetId)
    val latestStaleOrEmpty =
        latestAssetDigest == null || ArtifactDigest.matches(pendingInstallAssetDigest, latestAssetDigest)
    return if (sameRelease && assetNotNewer && latestStaleOrEmpty) {
        copy(latestAssetDigest = provenCanonical)
    } else {
        this
    }
}

@Suppress("LongParameterList")
internal fun InstalledApp.resolvePostInstallUpdateAvailable(
    landedTag: String,
    landedReleaseId: Long?,
    landedAssetId: Long?,
    landedDigest: String?,
    landedReleasePublishedAt: String?,
    landedVersionCode: Long,
): Boolean {
    val targetTag = latestVersion?.takeIf { it.isNotBlank() }
    val rebuildStillPending =
        sameTagRebuildStillPending(
            landedTag = landedTag,
            landedReleaseId = landedReleaseId,
            landedAssetId = landedAssetId,
            landedDigest = landedDigest,
        )
    val latestCode = latestVersionCode ?: 0L
    return when {
        targetTag == null -> {
            false
        }

        VersionMath.isExactSameVersion(targetTag, skippedReleaseTag) -> {
            false
        }

        landedMatchesOrSupersedesLatestAsset(landedReleaseId, landedAssetId, landedDigest) -> {
            false
        }

        latestCode > 0L && landedVersionCode > 0L -> {
            landedVersionCode < latestCode ||
                (landedVersionCode == latestCode && rebuildStillPending)
        }

        VersionMath.isExactSameVersion(landedTag, targetTag) -> {
            rebuildStillPending
        }

        else -> {
            val coordCmp =
                VersionCoordinate.compareSameSystem(
                    VersionCoordinate.classify(targetTag),
                    VersionCoordinate.classify(landedTag),
                )
            if (coordCmp != null) {
                coordCmp > 0
            } else {
                VersionMath.isPublishedAtAfter(latestReleasePublishedAt, landedReleasePublishedAt)
            }
        }
    }
}

@Suppress("LongParameterList")
internal fun InstalledApp.withAdvancedLatestAssetIfLanded(
    updateStillAvailable: Boolean,
    landedReleaseId: Long?,
    landedAssetId: Long?,
    landedDigest: String?,
    landedAssetName: String?,
    landedAssetUrl: String?,
): InstalledApp {
    val advance =
        !updateStillAvailable &&
            landedReleaseId != null &&
            latestReleaseId == landedReleaseId &&
            (latestAssetId == null || (landedAssetId != null && landedAssetId >= latestAssetId))
    return if (advance) {
        copy(
            latestAssetId = landedAssetId ?: latestAssetId,
            latestAssetDigest = landedDigest ?: latestAssetDigest,
            latestAssetName = landedAssetName ?: latestAssetName,
            latestAssetUrl = landedAssetUrl ?: latestAssetUrl,
        )
    } else {
        this
    }
}

internal fun InstalledApp.updateFlagAgainstSnapshot(
    installedCode: Long,
    installedVersion: String?,
): Boolean {
    val skippedMatch = !latestVersion.isNullOrBlank() && VersionMath.isExactSameVersion(latestVersion, skippedReleaseTag)
    val digestMatchesLatest = ArtifactDigest.matches(installedAssetDigest, latestAssetDigest)
    val snapshotCode = latestVersionCode
    return when {
        skippedMatch || digestMatchesLatest -> false
        snapshotCode != null && snapshotCode > 0L && installedCode > 0L -> snapshotCode > installedCode
        latestVersion.isNullOrBlank() || installedVersion.isNullOrBlank() -> isUpdateAvailable
        VersionMath.versionsReconcilable(installedVersion, latestVersion) -> VersionMath.isVersionNewer(latestVersion, installedVersion)
        else -> isUpdateAvailable
    }
}

fun InstalledApp.snapshotStillNamesNewerBuild(
    installedCode: Long,
    installedVersion: String?,
): Boolean = updateFlagAgainstSnapshot(installedCode, installedVersion)

fun InstalledApp.tagForObservedBuild(
    versionName: String?,
    versionCode: Long,
): String {
    val snapshotTag = latestVersion?.takeIf { it.isNotBlank() }
    val rollingSnapshot = snapshotTag != null && VersionCoordinate.classify(snapshotTag) is VersionCoordinate.OpaqueOrRolling
    val digestContradicts = ArtifactDigest.contradicts(installedAssetDigest, latestAssetDigest)
    val codeProvesSnapshot =
        latestVersionCode != null && latestVersionCode > 0L && versionCode == latestVersionCode
    val nameProvesSnapshot =
        snapshotTag != null &&
            versionName != null &&
            VersionMath.versionsReconcilable(versionName, snapshotTag) &&
            VersionMath.isSameVersion(versionName, snapshotTag)
    return when {
        snapshotTag == null || rollingSnapshot || digestContradicts -> installedVersion
        codeProvesSnapshot || nameProvesSnapshot -> snapshotTag
        else -> installedVersion
    }
}

private fun InstalledApp.landedMatchesOrSupersedesLatestAsset(
    landedReleaseId: Long?,
    landedAssetId: Long?,
    landedDigest: String?,
): Boolean {
    val landedCanonical = ArtifactDigest.canonical(landedDigest)
    val latestCanonical = ArtifactDigest.canonical(latestAssetDigest)
    val validLandedId = landedAssetId?.takeIf { it > 0L }
    val latestId = latestAssetId?.takeIf { it > 0L }
    val sameRelease = landedReleaseId != null && landedReleaseId > 0L && latestReleaseId == landedReleaseId
    val idsComparable = validLandedId != null && latestId != null
    val superseded = sameRelease && idsComparable && validLandedId >= latestId
    return when {
        landedCanonical != null && latestCanonical != null -> landedCanonical == latestCanonical
        validLandedId == null -> false
        else -> validLandedId == latestId || superseded
    }
}

private fun InstalledApp.sameTagRebuildStillPending(
    landedTag: String,
    landedReleaseId: Long?,
    landedAssetId: Long?,
    landedDigest: String?,
): Boolean {
    val eligible =
        detectAssetRebuildsInRelease &&
            !VersionMath.isExactSameVersion(latestVersion, skippedReleaseTag) &&
            VersionMath.isExactSameVersion(landedTag, latestVersion)
    val assetIdDelta = if (eligible) sameReleaseAssetIdDelta(landedReleaseId, landedAssetId) else null
    val regressed = assetIdDelta != null && assetIdDelta < 0L
    return if (!eligible || regressed) {
        false
    } else {
        evaluatePendingRebuildDifference(landedReleaseId, landedAssetId, landedDigest, assetIdDelta)
    }
}

private fun InstalledApp.evaluatePendingRebuildDifference(
    landedReleaseId: Long?,
    landedAssetId: Long?,
    landedDigest: String?,
    assetIdDelta: Long?,
): Boolean {
    val landedCanonical = ArtifactDigest.canonical(landedDigest)
    val latestCanonical = ArtifactDigest.canonical(latestAssetDigest)
    return when {
        landedCanonical != null && latestCanonical != null -> {
            landedCanonical != latestCanonical
        }

        assetIdDelta != null -> {
            assetIdDelta > 0L
        }

        latestVersionCode == null || latestVersionCode <= 0L -> {
            VersionMath.assetBuildChanged(
                latestReleaseId,
                latestAssetId,
                latestCanonical,
                latestAssetSize,
                landedReleaseId,
                landedAssetId,
                landedCanonical,
                null,
            )
        }

        else -> {
            false
        }
    }
}

private fun InstalledApp.sameReleaseAssetIdDelta(
    landedReleaseId: Long?,
    landedAssetId: Long?,
): Long? {
    val sameRelease = latestReleaseId != null && landedReleaseId == latestReleaseId
    val latestId = latestAssetId?.takeIf { it > 0L }
    val landedId = landedAssetId?.takeIf { it > 0L }
    return if (sameRelease && latestId != null && landedId != null) latestId - landedId else null
}
