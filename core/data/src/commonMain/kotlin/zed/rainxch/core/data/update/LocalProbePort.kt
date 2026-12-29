package zed.rainxch.core.data.update

import zed.rainxch.core.domain.diagnostics.DiagnosticReporter
import zed.rainxch.core.domain.diagnostics.DiagnosticSeverity
import zed.rainxch.core.domain.diagnostics.NoOpDiagnosticReporter
import zed.rainxch.core.domain.diagnostics.UpdatePortOutcome
import zed.rainxch.core.domain.logging.KomiStoreLogger
import zed.rainxch.core.domain.model.installation.ArtifactDigest
import zed.rainxch.core.domain.model.installation.InstalledApp
import zed.rainxch.core.domain.model.installation.SystemPackageInfo
import zed.rainxch.core.domain.model.installation.hasPendingIdentity
import zed.rainxch.core.domain.network.DigestVerifier
import zed.rainxch.core.domain.system.PackageMonitor
import zed.rainxch.core.domain.update.AssetCandidate
import zed.rainxch.core.domain.update.AssetPlatformMatcher
import zed.rainxch.core.domain.update.LocalProbeRequest
import zed.rainxch.core.domain.update.LocalProbeResult
import zed.rainxch.core.domain.update.ReleaseCandidate
import zed.rainxch.core.domain.utils.AssetVariant
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

// Single local inspection port encapsulating PackageMonitor, Split APK exemption, O(1) stat()
// size pre-filtering, on-demand single SHA-256 computation, and post-hash drift re-verification.
internal class LocalProbePort(
    private val packageMonitor: PackageMonitor,
    private val digestVerifier: DigestVerifier,
    private val logger: KomiStoreLogger? = null,
    private val reporter: DiagnosticReporter = NoOpDiagnosticReporter,
) {
    @Suppress("TooGenericExceptionCaught")
    suspend fun readSystemInfo(
        packageName: String,
        operationId: String? = null,
    ): SystemPackageInfo? =
        try {
            packageMonitor.getInstalledPackageInfo(packageName)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            reportLocalProbeFailure("packageMonitorSecurityDenied", "local-probe-system", operationId, e)
            logger?.debug("PackageMonitor denied access for $packageName: ${e::class.simpleName}")
            null
        } catch (e: IOException) {
            reportLocalProbeFailure("packageMonitorIoFailed", "local-probe-system", operationId, e)
            logger?.debug("PackageMonitor IO failure for $packageName: ${e::class.simpleName}")
            null
        } catch (e: Exception) {
            reportLocalProbeFailure(
                e::class.simpleName ?: "packageMonitorFailed",
                "local-probe-system",
                operationId,
                e,
            )
            logger?.debug("PackageMonitor lookup failed for $packageName: ${e::class.simpleName}")
            null
        }

    suspend fun probe(
        app: InstalledApp,
        request: LocalProbeRequest,
        matcher: AssetPlatformMatcher,
        operationId: String? = null,
    ): LocalProbeResult {
        val before =
            if (app.isPendingInstall || app.hasPendingIdentity) {
                null
            } else {
                readSystemInfo(app.packageName, operationId)
            }
        val apkPath = before?.apkPath?.takeIf { it.isNotBlank() }
        return when {
            before == null -> {
                LocalProbeResult()
            }

            before.isSplitApk -> {
                LocalProbeResult(isSplitApk = true, observedInstalledAt = before.lastUpdateTime)
            }

            apkPath == null -> {
                LocalProbeResult(observedInstalledAt = before.lastUpdateTime)
            }

            else -> {
                probeSingleApk(app.packageName, before, apkPath, request, matcher, operationId)
            }
        }
    }

    @Suppress("LongParameterList")
    private suspend fun probeSingleApk(
        packageName: String,
        before: SystemPackageInfo,
        apkPath: String,
        request: LocalProbeRequest,
        matcher: AssetPlatformMatcher,
        operationId: String?,
    ): LocalProbeResult {
        val localSize = before.apkSizeBytes?.takeIf { it > 0L }
        val candidates = collectSizeMatchingCandidates(request, matcher, localSize)
        if (candidates.isEmpty()) {
            val targetSize = request.targetAsset.artifactSize
            val targetSizeDiffers =
                request.hasRealMatchedTarget &&
                    localSize != null &&
                    targetSize != null &&
                    targetSize > 0L &&
                    localSize != targetSize
            return LocalProbeResult(
                localSize = localSize,
                bytesProvenDifferent = targetSizeDiffers,
                observedInstalledAt = before.lastUpdateTime,
            )
        }
        val localDigest = computeDigestSafely(packageName, apkPath, operationId)
        val after = readSystemInfo(packageName, operationId)
        val drifted =
            after == null ||
                after.lastUpdateTime != before.lastUpdateTime ||
                after.versionCode != before.versionCode
        return when {
            drifted -> {
                reporter.report(
                    UpdatePortOutcome(
                        port = "localProbe",
                        outcome = "drifted",
                        severity = DiagnosticSeverity.WARN,
                        operationId = operationId,
                        reasonCode = "driftedDuringProbe",
                        stage = "local-probe-drift",
                    ),
                )
                LocalProbeResult(driftedDuringProbe = true)
            }

            localDigest == null -> {
                LocalProbeResult(localSize = localSize, observedInstalledAt = before.lastUpdateTime)
            }

            else -> {
                resolveDigestMatch(localDigest, localSize, before.lastUpdateTime, candidates, request, matcher)
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun computeDigestSafely(
        packageName: String,
        apkPath: String,
        operationId: String?,
    ): String? =
        try {
            ArtifactDigest.canonical(digestVerifier.computeSha256(apkPath))
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            reportLocalProbeFailure("apkDigestSecurityDenied", "local-probe-digest", operationId, e)
            logger?.debug("Cannot read installed APK for $packageName: ${e::class.simpleName}")
            null
        } catch (e: IOException) {
            reportLocalProbeFailure("apkDigestIoFailed", "local-probe-digest", operationId, e)
            logger?.debug("Failed reading installed APK for $packageName: ${e::class.simpleName}")
            null
        } catch (e: Exception) {
            reportLocalProbeFailure(
                e::class.simpleName ?: "apkDigestFailed",
                "local-probe-digest",
                operationId,
                e,
            )
            logger?.debug("Failed hashing installed APK for $packageName: ${e::class.simpleName}")
            null
        }

    private fun reportLocalProbeFailure(
        reasonCode: String,
        stage: String,
        operationId: String?,
        error: Throwable,
    ) {
        reporter.report(
            UpdatePortOutcome(
                port = "localProbe",
                outcome = "failed",
                severity = DiagnosticSeverity.WARN,
                operationId = operationId,
                reasonCode = reasonCode,
                stage = stage,
                extraData = mapOf("exceptionClass" to (error::class.simpleName ?: "Exception")),
            ),
        )
    }

    private fun collectSizeMatchingCandidates(
        request: LocalProbeRequest,
        matcher: AssetPlatformMatcher,
        localSize: Long?,
    ): List<Pair<ReleaseCandidate, AssetCandidate>> {
        val orderedReleases = buildOrderedReleases(request)
        val result = ArrayList<Pair<ReleaseCandidate, AssetCandidate>>()
        for (release in orderedReleases) {
            for (asset in release.assets) {
                val hasDigest = asset.artifactDigest != null
                val installable = matcher.isInstallable(asset.name)
                val sizeCompatible = localSize == null || asset.artifactSize == null || asset.artifactSize == localSize
                if (hasDigest && installable && sizeCompatible) {
                    result += release to asset
                }
            }
        }
        return result
    }

    private fun buildOrderedReleases(request: LocalProbeRequest): List<ReleaseCandidate> {
        val seen = LinkedHashSet<String>()
        val ordered = ArrayList<ReleaseCandidate>()

        fun addIfNew(release: ReleaseCandidate) {
            val key = "${release.id ?: -1L}:${release.tagName}"
            if (seen.add(key)) ordered += release
        }
        addIfNew(request.targetRelease)
        request.searchReleases.forEach(::addIfNew)
        return ordered
    }

    @Suppress("LongParameterList")
    private fun resolveDigestMatch(
        localDigest: String,
        localSize: Long?,
        observedAt: Long?,
        candidates: List<Pair<ReleaseCandidate, AssetCandidate>>,
        request: LocalProbeRequest,
        matcher: AssetPlatformMatcher,
    ): LocalProbeResult {
        val matched = candidates.firstOrNull { (_, asset) -> ArtifactDigest.matches(localDigest, asset.artifactDigest) }
        val claimedVariant =
            matched?.let { (release, asset) ->
                val siblingCount = release.assets.count { matcher.isInstallable(it.name) }
                AssetVariant.deriveFromPickedAsset(
                    pickedAssetName = asset.name,
                    siblingAssetCount = siblingCount,
                    releaseTag = release.tagName,
                )
            }
        val bytesDifferFromTarget =
            request.hasRealMatchedTarget &&
                ArtifactDigest.contradicts(localDigest, request.targetAsset.artifactDigest)
        return LocalProbeResult(
            localDigest = localDigest,
            localSize = localSize,
            claimedRelease = matched?.first,
            claimedAsset = matched?.second,
            claimedVariant = claimedVariant,
            bytesProvenDifferent = bytesDifferFromTarget,
            observedInstalledAt = observedAt,
        )
    }

    companion object {
        fun deriveVariantPin(
            release: ReleaseCandidate,
            asset: AssetCandidate,
            matcher: AssetPlatformMatcher,
        ): ClaimedVariantPin? {
            val installable = release.assets.filter { matcher.isInstallable(it.name) }
            val siblingCount = installable.size
            val pickedIndex = installable.indexOfFirst { it.name == asset.name }.takeIf { it >= 0 }
            val fingerprint =
                AssetVariant.fingerprintFromPickedAsset(
                    pickedAssetName = asset.name,
                    siblingAssetCount = siblingCount,
                    releaseTag = release.tagName,
                )
            return fingerprint?.let {
                ClaimedVariantPin(
                    variant = it.variant,
                    tokens = AssetVariant.serializeTokens(it.tokens),
                    glob = it.glob,
                    pickedIndex = pickedIndex,
                    siblingCount = siblingCount.takeIf { c -> c > 0 },
                )
            }
        }
    }
}
