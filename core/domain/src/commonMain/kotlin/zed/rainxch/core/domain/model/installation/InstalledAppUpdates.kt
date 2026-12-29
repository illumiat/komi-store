package zed.rainxch.core.domain.model.installation

import zed.rainxch.core.domain.utils.VersionMath

@Suppress("LongParameterList")
fun InstalledApp.confirmInstall(
    tag: String,
    releaseId: Long? = null,
    assetId: Long? = null,
    assetDigest: String? = null,
    releasePublishedAt: String? = null,
    assetName: String?,
    assetUrl: String?,
    versionName: String,
    versionCode: Long,
    signingFingerprint: String?,
    at: Long,
): InstalledApp {
    val timestampTrackedTag = VersionMath.isTimestampTrackedTag(tag)
    val previousSnapshotCode = latestVersionCode
    val canonicalDigest = ArtifactDigest.canonical(assetDigest)
    val finalUpdateAvailable =
        resolvePostInstallUpdateAvailable(tag, releaseId, assetId, canonicalDigest, releasePublishedAt, versionCode)
    val installedLandedOnLatest = latestVersion == null || VersionMath.isExactSameVersion(tag, latestVersion)

    return clearInstall()
        .copy(
            installedVersion = tag,
            installedAssetName = assetName,
            installedAssetUrl = assetUrl,
            installedVersionName = versionName,
            installedVersionCode = versionCode,
            installedReleaseId = releaseId,
            installedAssetId = assetId,
            installedAssetDigest = canonicalDigest,
            installedReleasePublishedAt = releasePublishedAt,
            boundAt = at,
            isUpdateAvailable = finalUpdateAvailable,
            latestVersionCode =
                if (!timestampTrackedTag && !finalUpdateAvailable && installedLandedOnLatest) {
                    versionCode
                } else {
                    previousSnapshotCode
                },
            lastUpdatedAt = at,
            lastCheckedAt = at,
            signingFingerprint = signingFingerprint ?: this.signingFingerprint,
            pendingInstallFilePath = null,
            pendingInstallVersion = null,
            pendingInstallAssetName = null,
            advisory = null,
        ).withAdvancedLatestAssetIfLanded(finalUpdateAvailable, releaseId, assetId, canonicalDigest, assetName, assetUrl)
}

fun InstalledApp.isInstalledAfterPark(info: SystemPackageInfo?): Boolean {
    val startedAt = pendingInstallStartedAt
    val updatedAt = info?.lastUpdateTime
    return startedAt != null && updatedAt != null && updatedAt >= startedAt
}

fun InstalledApp.pendingInstallExpired(
    now: Long,
    timeoutMs: Long,
): Boolean = pendingInstallStartedAt?.let { now - it > timeoutMs } ?: false

val InstalledApp.hasPendingIdentity: Boolean
    get() =
        pendingInstallReleaseId != null ||
            pendingInstallAssetId != null ||
            ArtifactDigest.canonical(pendingInstallAssetDigest) != null

val InstalledApp.hasInstallProvenance: Boolean
    get() =
        installedReleaseId != null ||
            installedAssetId != null ||
            ArtifactDigest.canonical(installedAssetDigest) != null

fun InstalledApp.isInstalledAfterBinding(info: SystemPackageInfo?): Boolean {
    val bound = boundAt
    val updatedAt = info?.lastUpdateTime
    return bound != null && updatedAt != null && updatedAt > bound
}

fun InstalledApp.normalizeInstalledTag(
    tag: String,
    isUpdateAvailable: Boolean,
): InstalledApp = copy(installedVersion = tag, isUpdateAvailable = isUpdateAvailable)

@Suppress("LongParameterList")
fun InstalledApp.reparentIfRepoChanged(
    targetRepoId: Long,
    targetRepoName: String,
    targetRepoOwner: String,
    targetRepoOwnerAvatarUrl: String,
    targetRepoDescription: String?,
    targetPrimaryLanguage: String?,
    targetRepoUrl: String,
    targetSourceHost: String?,
): InstalledApp {
    val sameHost = targetSourceHost.orEmpty().equals(sourceHost.orEmpty(), ignoreCase = true)
    if (targetRepoId == repoId && sameHost) return this
    return copy(
        repoId = targetRepoId,
        repoName = targetRepoName,
        repoOwner = targetRepoOwner,
        repoOwnerAvatarUrl = targetRepoOwnerAvatarUrl,
        repoDescription = targetRepoDescription,
        primaryLanguage = targetPrimaryLanguage,
        repoUrl = targetRepoUrl,
        sourceHost = targetSourceHost,
        latestVersion = null,
        latestReleaseId = null,
        latestAssetId = null,
        latestAssetDigest = null,
        latestAssetName = null,
        latestAssetUrl = null,
        latestAssetSize = null,
        latestVersionName = null,
        latestVersionCode = null,
        latestReleasePublishedAt = null,
        isUpdateAvailable = false,
        skippedReleaseTag = null,
        advisory = null,
        installedReleaseId = null,
        installedAssetId = null,
        installedReleasePublishedAt = null,
        installedAssetName = null,
        installedAssetUrl = null,
        preferredAssetVariant = null,
        preferredAssetTokens = null,
        assetGlobPattern = null,
        pickedAssetIndex = null,
        pickedAssetSiblingCount = null,
        preferredVariantStale = false,
    )
}

fun InstalledApp.withMigratedVersionInfo(
    versionName: String?,
    versionCode: Long,
): InstalledApp =
    copy(
        installedVersionName = versionName,
        installedVersionCode = versionCode,
        latestVersionName = if (versionCode > 0L) versionName else latestVersionName,
        latestVersionCode = if (versionCode > 0L) versionCode else latestVersionCode,
    )

fun InstalledApp.deviceChangeAgainst(local: SystemPackageInfo): DeviceChange {
    val signerDrifted = signerDiffersFrom(local)
    val versionMatches =
        local.versionCode == installedVersionCode && local.versionName == installedVersionName
    return when {
        versionMatches && !signerDrifted -> DeviceChange.NONE
        local.versionCode < installedVersionCode -> DeviceChange.DOWNGRADE
        versionMatches -> DeviceChange.SIGNER_CHANGE
        else -> DeviceChange.VERSION_CHANGE
    }
}

fun InstalledApp.bindingStatusAgainst(local: SystemPackageInfo): BindingStatus =
    when {
        local.packageName != packageName -> {
            BindingStatus.Broken(BindingStatus.BreakReason.PACKAGE_NAME)
        }

        local.versionCode > 0L && installedVersionCode > 0L && local.versionCode != installedVersionCode -> {
            BindingStatus.Broken(BindingStatus.BreakReason.VERSION_CODE)
        }

        local.versionName.isNotBlank() && !installedVersionName.isNullOrBlank() && local.versionName != installedVersionName -> {
            BindingStatus.Broken(BindingStatus.BreakReason.VERSION_NAME)
        }

        signerDiffersFrom(local) -> {
            BindingStatus.Broken(BindingStatus.BreakReason.SIGNING_FINGERPRINT)
        }

        else -> {
            BindingStatus.Intact
        }
    }

// Atomically drops cloud binding and pending install identity (preserving pendingInstallFilePath
// for out-of-lock ParkedFileCleanup) while retaining any verified local-only SHA-256 digest.
fun InstalledApp.observeExternalInstall(
    versionName: String?,
    versionCode: Long,
    signingFingerprint: String? = null,
    installedAt: Long? = null,
    localOnlyDigest: String? = null,
): InstalledApp {
    val unbound =
        clearInstall().copy(
            pendingInstallVersion = null,
            pendingInstallAssetName = null,
            installedReleaseId = null,
            installedAssetId = null,
            installedAssetDigest = ArtifactDigest.canonical(localOnlyDigest),
            installedReleasePublishedAt = null,
            installedAssetName = null,
            installedAssetUrl = null,
            boundAt = installedAt,
        )
    val adoptedTag = unbound.tagForObservedBuild(versionName, versionCode)
    return unbound.copy(
        installedVersion = adoptedTag,
        installedVersionName = versionName,
        installedVersionCode = versionCode,
        signingFingerprint = signingFingerprint ?: this.signingFingerprint,
        isUpdateAvailable = unbound.updateFlagAgainstSnapshot(versionCode, versionName ?: adoptedTag),
        advisory = null,
    )
}

fun InstalledApp.stageInstall(
    releaseId: Long?,
    assetId: Long?,
    assetDigest: String?,
    releasePublishedAt: String? = null,
    startedAt: Long? = null,
    pendingInstallVersionCode: Long? = null,
): InstalledApp =
    copy(
        isPendingInstall = true,
        pendingInstallReleaseId = releaseId,
        pendingInstallAssetId = assetId,
        pendingInstallAssetDigest = ArtifactDigest.canonical(assetDigest),
        pendingInstallReleasePublishedAt = releasePublishedAt,
        pendingInstallStartedAt = startedAt,
        pendingInstallVersionCode = pendingInstallVersionCode,
    )

fun InstalledApp.clearInstall(): InstalledApp =
    copy(
        isPendingInstall = false,
        pendingInstallReleaseId = null,
        pendingInstallAssetId = null,
        pendingInstallAssetDigest = null,
        pendingInstallReleasePublishedAt = null,
        pendingInstallStartedAt = null,
        pendingInstallVersionCode = null,
    )

fun InstalledApp.stageDownloadedArtifact(artifact: DownloadedArtifact): InstalledApp {
    val relId = artifact.releaseId?.takeIf { it > 0L }
    val assetId = artifact.assetId?.takeIf { it > 0L }
    val digest = resolveDownloadedDigest(artifact)
    val sameRelease = matchesExistingLatestRelease(relId, artifact.releaseTag)
    val publishedAt = artifact.releasePublishedAt ?: latestReleasePublishedAt.takeIf { sameRelease }
    val validCode = artifact.versionCode?.takeIf { it > 0L }
    return stageInstall(relId, assetId, digest, publishedAt, artifact.startedAt, validCode ?: pendingInstallVersionCode)
        .copy(
            pendingInstallFilePath = artifact.filePath,
            pendingInstallVersion = artifact.releaseTag,
            pendingInstallAssetName = artifact.assetName,
            latestVersion = artifact.releaseTag,
            latestAssetName = artifact.assetName ?: latestAssetName,
            latestAssetUrl = artifact.assetUrl ?: latestAssetUrl,
            latestAssetSize = artifact.assetSize?.takeIf { it > 0L } ?: latestAssetSize,
            latestVersionName = artifact.versionName ?: artifact.releaseTag,
            latestVersionCode = validCode ?: latestVersionCode,
            latestReleasePublishedAt = publishedAt,
        ).applyDownloadedLatestIds(sameRelease, relId, assetId, digest)
}

private fun InstalledApp.resolveDownloadedDigest(artifact: DownloadedArtifact): String? =
    ArtifactDigest.canonical(artifact.assetDigest)
        ?: ArtifactDigest.canonical(pendingInstallAssetDigest).takeIf {
            artifact.filePath != null && pendingInstallFilePath == artifact.filePath
        }

private fun InstalledApp.matchesExistingLatestRelease(
    resolvedReleaseId: Long?,
    releaseTag: String,
): Boolean =
    (resolvedReleaseId != null && latestReleaseId == resolvedReleaseId) ||
        (resolvedReleaseId == null && latestReleaseId == null && VersionMath.isExactSameVersion(releaseTag, latestVersion))

private fun InstalledApp.applyDownloadedLatestIds(
    matchedExistingRelease: Boolean,
    resolvedReleaseId: Long?,
    resolvedAssetId: Long?,
    resolvedDigest: String?,
): InstalledApp {
    val canUpdate =
        !matchedExistingRelease ||
            latestAssetId == null ||
            (resolvedAssetId != null && resolvedAssetId >= latestAssetId)
    return if (canUpdate) {
        copy(
            latestReleaseId = resolvedReleaseId ?: latestReleaseId.takeIf { matchedExistingRelease },
            latestAssetId = resolvedAssetId ?: latestAssetId.takeIf { matchedExistingRelease },
            latestAssetDigest = resolvedDigest ?: latestAssetDigest.takeIf { matchedExistingRelease },
        )
    } else {
        this
    }
}

private fun InstalledApp.signerDiffersFrom(local: SystemPackageInfo): Boolean {
    val localSign = local.signingFingerprint
    return !localSign.isNullOrBlank() &&
        !signingFingerprint.isNullOrBlank() &&
        !localSign.equals(signingFingerprint, ignoreCase = true)
}
