@file:Suppress("MatchingDeclarationName")

package zed.rainxch.details.presentation

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.toImmutableList
import zed.rainxch.core.domain.model.account.github.GithubAsset
import zed.rainxch.core.domain.model.account.github.GithubRelease
import zed.rainxch.core.domain.model.account.github.isEffectivelyPreRelease
import zed.rainxch.core.domain.model.installation.InstalledApp
import zed.rainxch.core.domain.model.repository.DiscoveryPlatform
import zed.rainxch.core.domain.model.reviews.Review
import zed.rainxch.core.domain.utils.PlatformRelease
import zed.rainxch.core.domain.utils.VersionMath
import zed.rainxch.core.domain.utils.newestReleasePerPlatform
import zed.rainxch.core.presentation.components.reviews.ReviewUi
import zed.rainxch.core.presentation.components.reviews.toUi
import zed.rainxch.details.domain.model.ReleaseCategory
import zed.rainxch.details.presentation.model.InstallLogItem
import zed.rainxch.details.presentation.model.TranslationState
import zed.rainxch.details.presentation.utils.releaseLineLabel

// Memoizes release-list projections across high-frequency RawDetailsState emissions
// (progress ticks, favourite/star toggles, stats/readme arrival) without introducing threads.
internal class DetailsViewMapper {
    @Suppress("LongParameterList")
    private class ReleaseProjectionCache(
        val allReleases: List<GithubRelease>,
        val selectedReleaseCategory: ReleaseCategory,
        val releasePlatforms: ImmutableMap<Long, Set<DiscoveryPlatform>>,
        val devicePlatform: DiscoveryPlatform,
        val deviceBuildReleaseIds: ImmutableSet<Long>,
        val releaseLines: ImmutableMap<Long, String>,
        val selectedRelease: GithubRelease?,
        val showAllPlatforms: Boolean,
        val allReleasesImmutable: ImmutableList<GithubRelease>,
        val filteredReleases: ImmutableList<GithubRelease>,
        val latestStableRelease: GithubRelease?,
        val platformReleases: ImmutableList<PlatformRelease>,
        val selectedHasDeviceBuild: Boolean,
        val newerReleasesLackDeviceBuild: Boolean,
        val deviceBuildTarget: GithubRelease?,
        val selectedLine: String?,
    ) {
        fun matches(raw: RawDetailsState): Boolean =
            allReleases === raw.allReleases &&
                selectedReleaseCategory == raw.selectedReleaseCategory &&
                releasePlatforms === raw.releasePlatforms &&
                devicePlatform == raw.devicePlatform &&
                deviceBuildReleaseIds === raw.deviceBuildReleaseIds &&
                releaseLines === raw.releaseLines &&
                selectedRelease === raw.selectedRelease &&
                showAllPlatforms == raw.showAllPlatforms
    }

    private var releaseCache: ReleaseProjectionCache? = null
    private var lastAssetsIn: List<GithubAsset>? = null
    private var lastAssetsOut: ImmutableList<GithubAsset>? = null
    private var lastLogsIn: List<InstallLogItem>? = null
    private var lastLogsOut: ImmutableList<InstallLogItem>? = null
    private var lastInstalledIn: List<InstalledApp>? = null
    private var lastInstalledOut: ImmutableList<InstalledApp>? = null
    private var lastReviewsIn: List<Review>? = null
    private var lastReviewsOut: ImmutableList<ReviewUi>? = null

    @Suppress("LongMethod")
    fun map(raw: RawDetailsState): DetailsState {
        val proj = resolveReleaseProjection(raw)
        val canSwitchToStable = raw.computeCanSwitchToStable(proj.latestStableRelease)
        val isPendingInstallReady = raw.computeIsPendingInstallReady()
        val shownReadme = raw.aboutTranslation.visibleTranslation()
        val displayedReadme = shownReadme ?: raw.readmeMarkdown
        val displayedReadmeLanguage =
            if (shownReadme != null) {
                raw.aboutTranslation.targetLanguageDisplayName ?: raw.readmeLanguage
            } else {
                raw.readmeLanguage
            }
        val displayedWhatsNew =
            raw.whatsNewTranslation.visibleTranslation()?.let { translated ->
                raw.selectedRelease?.copy(description = translated)
            } ?: raw.selectedRelease

        return DetailsState(
            isLoading = raw.isLoading,
            areSectionsPending = raw.areSectionsPending,
            isCurrentUserOwner = raw.isCurrentUserOwner,
            isRefreshing = raw.isRefreshing,
            refreshCooldownUntilEpochMs = raw.refreshCooldownUntilEpochMs,
            errorMessage = raw.errorMessage,
            accessNotice = raw.accessNotice,
            userProfile = raw.userProfile,
            repository = raw.repository,
            primaryAsset = raw.primaryAsset,
            installableAssets = memoizeAssets(raw.installableAssets),
            selectedRelease = displayedWhatsNew,
            allReleases = proj.allReleasesImmutable,
            releasesLoadFailed = raw.releasesLoadFailed,
            isRetryingReleases = raw.isRetryingReleases,
            isReleaseSelectorVisible = raw.isReleaseSelectorVisible,
            selectedReleaseCategory = raw.selectedReleaseCategory,
            isVersionPickerVisible = raw.isVersionPickerVisible,
            stats = raw.stats,
            readmeMarkdown = displayedReadme,
            readmeLanguage = displayedReadmeLanguage,
            sectionsLoad = raw.sectionsLoad,
            installLogs = memoizeLogs(raw.installLogs),
            isDownloading = raw.isDownloading,
            downloadProgressPercent = raw.downloadProgressPercent,
            downloadedBytes = raw.downloadedBytes,
            totalBytes = raw.totalBytes,
            isInstalling = raw.isInstalling,
            downloadError = raw.downloadError,
            installError = raw.installError,
            downloadStage = raw.downloadStage,
            systemArchitecture = raw.systemArchitecture,
            isObtainiumAvailable = raw.isObtainiumAvailable,
            isObtainiumEnabled = raw.isObtainiumEnabled,
            isAppManagerAvailable = raw.isAppManagerAvailable,
            isAppManagerEnabled = raw.isAppManagerEnabled,
            installedApp = raw.installedApp,
            installedApps = memoizeInstalled(raw.installedApps),
            updateCheckIncomplete = raw.updateCheckIncomplete,
            isFavourite = raw.isFavourite,
            isStarred = raw.isStarred,
            isTrackingApp = raw.isTrackingApp,
            isAboutExpanded = raw.isAboutExpanded,
            isWhatsNewExpanded = raw.isWhatsNewExpanded,
            aboutMeasuredHeightPx = raw.aboutMeasuredHeightPx,
            whatsNewMeasuredHeightPx = raw.whatsNewMeasuredHeightPx,
            aboutTranslation = raw.aboutTranslation,
            whatsNewTranslation = raw.whatsNewTranslation,
            isLanguagePickerVisible = raw.isLanguagePickerVisible,
            languagePickerTarget = raw.languagePickerTarget,
            deviceLanguageCode = raw.deviceLanguageCode,
            isComingFromUpdate = raw.isComingFromUpdate,
            downgradeWarning = raw.downgradeWarning,
            signingKeyWarning = raw.signingKeyWarning,
            showExternalInstallerPrompt = raw.showExternalInstallerPrompt,
            pendingInstallFilePath = raw.pendingInstallFilePath,
            showUninstallConfirmation = raw.showUninstallConfirmation,
            showUnlinkConfirmation = raw.showUnlinkConfirmation,
            attestationStatus = raw.attestationStatus,
            stalledStableSinceDays = raw.stalledStableSinceDays,
            mergedChangelog = raw.mergedChangelog,
            mergedChangelogBaseTag = raw.mergedChangelogBaseTag,
            latestStableHasInstallableAsset = raw.latestStableHasInstallableAsset,
            apkInspection = raw.apkInspection,
            isApkInspectSheetVisible = raw.isApkInspectSheetVisible,
            isApkInspectLoading = raw.isApkInspectLoading,
            isApkInspectCoachmarkPending = raw.isApkInspectCoachmarkPending,
            isChannelChipCoachmarkPending = raw.isChannelChipCoachmarkPending,
            showAllPlatforms = raw.showAllPlatforms,
            filteredReleases = proj.filteredReleases,
            latestStableRelease = proj.latestStableRelease,
            canSwitchToStable = canSwitchToStable,
            isPendingInstallReady = isPendingInstallReady,
            devicePlatform = raw.devicePlatform,
            platformReleases = proj.platformReleases,
            releasePlatforms = raw.releasePlatforms,
            deviceBuildReleaseIds = raw.deviceBuildReleaseIds,
            selectedHasDeviceBuild = proj.selectedHasDeviceBuild,
            newerReleasesLackDeviceBuild = proj.newerReleasesLackDeviceBuild,
            deviceBuildTarget = proj.deviceBuildTarget,
            handoff = raw.handoffPlatform?.let { platform -> proj.platformReleases.firstOrNull { it.platform == platform } },
            releaseLines = raw.releaseLines,
            selectedAppLabel = proj.selectedLine?.let { releaseLineLabel(it, raw.repository?.name.orEmpty()) },
            reviewSummary = raw.reviewSummary?.toUi(),
            topReviews = memoizeReviews(raw.topReviews),
        )
    }

    private fun resolveReleaseProjection(raw: RawDetailsState): ReleaseProjectionCache {
        val existing = releaseCache
        if (existing != null && existing.matches(raw)) return existing
        val computed = computeReleaseProjection(raw)
        releaseCache = computed
        return computed
    }

    @Suppress("CyclomaticComplexMethod")
    private fun computeReleaseProjection(raw: RawDetailsState): ReleaseProjectionCache {
        val filteredReleases =
            when (raw.selectedReleaseCategory) {
                ReleaseCategory.STABLE -> raw.allReleases.filter { !it.isEffectivelyPreRelease() }
                ReleaseCategory.PRE_RELEASE -> raw.allReleases.filter { it.isEffectivelyPreRelease() }
                ReleaseCategory.ALL -> raw.allReleases
            }.toImmutableList()
        val latestStableRelease = raw.latestStableRelease()
        val selectedLine = raw.selectedRelease?.let { raw.releaseLines[it.id] }
        val appReleases =
            if (selectedLine == null) filteredReleases else filteredReleases.filter { raw.releaseLines[it.id] == selectedLine }
        val platformReleases =
            newestReleasePerPlatform(
                releases = appReleases,
                releasePlatforms = { raw.releasePlatforms[it.id].orEmpty() },
                devicePlatform = raw.devicePlatform,
            ).toImmutableList()
        val selectedHasDeviceBuild = raw.selectedRelease?.let { it.id in raw.deviceBuildReleaseIds } ?: true
        val selectedIndex =
            raw.selectedRelease?.let { selected ->
                appReleases.indexOfFirst { it.id == selected.id }
            } ?: -1
        val newerReleasesLackDeviceBuild =
            selectedHasDeviceBuild &&
                selectedIndex > 0 &&
                appReleases.subList(0, selectedIndex).none { it.id in raw.deviceBuildReleaseIds }
        val deviceBuildTarget =
            if (selectedHasDeviceBuild) {
                null
            } else {
                appReleases.firstOrNull { it.id in raw.deviceBuildReleaseIds }
                    ?: raw.allReleases.firstOrNull {
                        it.id in raw.deviceBuildReleaseIds && (selectedLine == null || raw.releaseLines[it.id] == selectedLine)
                    }
            }
        return ReleaseProjectionCache(
            allReleases = raw.allReleases,
            selectedReleaseCategory = raw.selectedReleaseCategory,
            releasePlatforms = raw.releasePlatforms,
            devicePlatform = raw.devicePlatform,
            deviceBuildReleaseIds = raw.deviceBuildReleaseIds,
            releaseLines = raw.releaseLines,
            selectedRelease = raw.selectedRelease,
            showAllPlatforms = raw.showAllPlatforms,
            allReleasesImmutable = raw.allReleases.toImmutableList(),
            filteredReleases = filteredReleases,
            latestStableRelease = latestStableRelease,
            platformReleases = platformReleases,
            selectedHasDeviceBuild = selectedHasDeviceBuild,
            newerReleasesLackDeviceBuild = newerReleasesLackDeviceBuild,
            deviceBuildTarget = deviceBuildTarget,
            selectedLine = selectedLine,
        )
    }

    private fun memoizeAssets(items: List<GithubAsset>): ImmutableList<GithubAsset> {
        val cached = lastAssetsOut
        if (cached != null && lastAssetsIn === items) return cached
        val next = items.toImmutableList()
        lastAssetsIn = items
        lastAssetsOut = next
        return next
    }

    private fun memoizeLogs(items: List<InstallLogItem>): ImmutableList<InstallLogItem> {
        val cached = lastLogsOut
        if (cached != null && lastLogsIn === items) return cached
        val next = items.toImmutableList()
        lastLogsIn = items
        lastLogsOut = next
        return next
    }

    private fun memoizeInstalled(items: List<InstalledApp>): ImmutableList<InstalledApp> {
        val cached = lastInstalledOut
        if (cached != null && lastInstalledIn === items) return cached
        val next = items.toImmutableList()
        lastInstalledIn = items
        lastInstalledOut = next
        return next
    }

    private fun memoizeReviews(items: List<Review>): ImmutableList<ReviewUi> {
        val cached = lastReviewsOut
        if (cached != null && lastReviewsIn === items) return cached
        val next = items.map { it.toUi(viewerId = null, votes = emptyMap()) }.toImmutableList()
        lastReviewsIn = items
        lastReviewsOut = next
        return next
    }
}

internal fun RawDetailsState.toView(): DetailsState = DetailsViewMapper().map(this)

internal fun RawDetailsState.latestStableRelease(): GithubRelease? =
    allReleases
        .filter { !it.isEffectivelyPreRelease() }
        .maxByOrNull { it.publishedAt }

private fun RawDetailsState.computeCanSwitchToStable(latestStable: GithubRelease?): Boolean {
    val app = installedApp ?: return false
    val stable = latestStable ?: return false
    if (!latestStableHasInstallableAsset) return false
    val installedIsPreRelease =
        allReleases
            .firstOrNull { VersionMath.isSameVersion(it.tagName, app.installedVersion) }
            ?.isEffectivelyPreRelease() == true
    if (!installedIsPreRelease) return false
    return !VersionMath.isSameVersion(stable.tagName, app.installedVersion)
}

private fun RawDetailsState.computeIsPendingInstallReady(): Boolean {
    val app = installedApp ?: return false
    val parkedVersion = app.pendingInstallVersion ?: return false
    val parkedAsset = app.pendingInstallAssetName ?: return false
    if (app.pendingInstallFilePath.isNullOrBlank()) return false
    val tag = selectedRelease?.tagName ?: return false
    val assetName = primaryAsset?.name ?: return false
    return parkedVersion == tag && parkedAsset == assetName
}

private fun TranslationState.visibleTranslation(): String? =
    if (isShowingTranslation) {
        translatedText?.takeIf { it.isNotBlank() }
    } else {
        null
    }
