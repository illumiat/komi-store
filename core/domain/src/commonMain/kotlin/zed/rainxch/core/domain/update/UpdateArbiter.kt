package zed.rainxch.core.domain.update

import zed.rainxch.core.domain.model.installation.ArtifactDigest
import zed.rainxch.core.domain.model.installation.hasPendingIdentity
import zed.rainxch.core.domain.model.update.EvidenceField
import zed.rainxch.core.domain.model.update.EvidenceGap
import zed.rainxch.core.domain.model.update.UpdateAvailability
import zed.rainxch.core.domain.model.update.UpdateCheckResult
import zed.rainxch.core.domain.model.update.UpdateReason
import zed.rainxch.core.domain.utils.VersionMath

object UpdateArbiter {
    fun decide(
        narrowed: NarrowedContext,
        state: UpdateEvaluationInput,
        localProbe: LocalProbeResult? = null,
    ): ArbiterDecision {
        val (effectiveState, effectiveProbe) = promoteInMemoryLocalDigest(narrowed, state, localProbe)
        val matched = narrowed.matchedTarget
        val preDecisionProbe = resolvePreDecisionProbe(narrowed, matched, effectiveState, effectiveProbe)
        return when {
            preDecisionProbe != null -> {
                preDecisionProbe
            }

            matched == null -> {
                buildEmptyTargetDecision(narrowed, effectiveState, effectiveProbe)
            }

            else -> {
                val signal = evaluateLayers(narrowed, matched, effectiveState, effectiveProbe)
                if (signal is JudgeSignal.NeedsLocalProbe) {
                    buildLocalProbeDecision(narrowed, matched)
                } else {
                    buildFinalDecision(narrowed, matched, effectiveState, effectiveProbe, signal)
                }
            }
        }
    }

    fun findInMemoryDigestClaim(
        narrowed: NarrowedContext,
        localDigest: String,
        isInstallable: (String) -> Boolean = { true },
    ): Pair<ReleaseCandidate, AssetCandidate>? {
        val canonical = ArtifactDigest.canonical(localDigest) ?: return null
        val ordered = mergeUniqueReleases(narrowed.matchedTarget?.release, narrowed.appOwnedReleases, narrowed.batch.releases)
        return ordered.firstNotNullOfOrNull { release ->
            release.assets
                .firstOrNull { asset -> isInstallable(asset.name) && ArtifactDigest.matches(canonical, asset.artifactDigest) }
                ?.let { asset -> release to asset }
        }
    }

    private fun buildLocalProbeDecision(
        narrowed: NarrowedContext,
        matched: SelectedAssetMatch,
    ): ArbiterDecision.NeedsLocalProbe =
        ArbiterDecision.NeedsLocalProbe(
            LocalProbeRequest(
                targetRelease = matched.release,
                targetAsset = matched.asset,
                searchReleases =
                    mergeUniqueReleases(matched.release, narrowed.appOwnedReleases, narrowed.batch.releases),
                hasRealMatchedTarget = true,
            ),
        )

    fun detectLocalAheadAdvisory(
        narrowed: NarrowedContext,
        state: UpdateEvaluationInput,
        isUpdateAvailable: Boolean,
    ): UpdateAdvisory? = LocalAheadDetector.detect(narrowed, state, isUpdateAvailable)

    private fun evaluateLayers(
        narrowed: NarrowedContext,
        matched: SelectedAssetMatch,
        state: UpdateEvaluationInput,
        localProbe: LocalProbeResult?,
    ): JudgeSignal {
        val idsMonotonic = narrowed.batch.sourceProfile.idsAreMonotonic
        val layers =
            listOf(
                { AtomicJudges.judgePolicyAndSkip(matched, state) },
                { AtomicJudges.judgeContentDigest(matched, state, localProbe) },
                { AtomicJudges.judgeSameReleaseAssetRegression(matched, state, idsMonotonic) },
                { AtomicJudges.judgeVersionCodeAndSigner(matched, state, localProbe) },
                { AtomicJudges.judgeVersionStringOrder(narrowed, matched, state) },
                { AtomicJudges.judgeSameSlotRebuild(narrowed, matched, state, localProbe) },
                { AtomicJudges.judgePublishTimeline(narrowed, matched, state) },
            )
        for (layer in layers) {
            val signal = layer()
            if (signal !is JudgeSignal.Abstain) return signal
        }
        return JudgeSignal.Veto(VetoKind.OLDER_TIMELINE)
    }

    private fun buildEmptyTargetDecision(
        narrowed: NarrowedContext,
        state: UpdateEvaluationInput,
        localProbe: LocalProbeResult?,
    ): ArbiterDecision.Final {
        val ahead = detectLocalAheadAdvisory(narrowed, state, isUpdateAvailable = false)
        val probeTime = localProbe?.observedInstalledAt ?: state.systemLastUpdateTimeMs
        val claimedInstall = extractClaimedInstall(localProbe, probeTime)
        val validLocalOnlyDigest =
            if (claimedInstall == null && localProbe != null && !localProbe.driftedDuringProbe) {
                ArtifactDigest.canonical(localProbe.localDigest)
            } else {
                null
            }
        return ArbiterDecision.Final(
            result =
                UpdateCheckResult(
                    availability = UpdateAvailability.UpToDate,
                    reason = UpdateReason.UP_TO_DATE,
                    advisory = ahead,
                ),
            matchedTarget = null,
            claimedInstall = claimedInstall,
            localOnlyDigest = validLocalOnlyDigest,
            localOnlyInstalledAt = if (validLocalOnlyDigest != null) probeTime else null,
        )
    }

    private fun buildFinalDecision(
        narrowed: NarrowedContext,
        matched: SelectedAssetMatch,
        state: UpdateEvaluationInput,
        localProbe: LocalProbeResult?,
        signal: JudgeSignal,
    ): ArbiterDecision.Final {
        val checkResult = toCheckResult(narrowed, state, signal)
        val skipBecameStale = AtomicJudges.computeSkipBecameStale(matched, state)
        val probeTime = localProbe?.observedInstalledAt ?: state.systemLastUpdateTimeMs
        val claimedInstall = extractClaimedInstall(localProbe, probeTime)
        val validLocalOnlyDigest =
            if (claimedInstall == null && localProbe != null && !localProbe.driftedDuringProbe) {
                ArtifactDigest.canonical(localProbe.localDigest)
            } else {
                null
            }
        val backfilledPublishedAt = resolveBackfilledInstalledPublishedAt(narrowed, state)
        val codesMatch =
            signal is JudgeSignal.Veto &&
                signal.kind == VetoKind.SAME_VERSION_CODE &&
                state.app.installedVersion != matched.release.tagName
        return ArbiterDecision.Final(
            result = checkResult,
            matchedTarget = matched,
            skipBecameStale = skipBecameStale,
            claimedInstall = claimedInstall,
            adoptMatchedTag = codesMatch,
            localOnlyDigest = validLocalOnlyDigest,
            localOnlyInstalledAt = if (validLocalOnlyDigest != null) probeTime else null,
            backfilledInstalledPublishedAt = backfilledPublishedAt,
        )
    }

    private fun toCheckResult(
        narrowed: NarrowedContext,
        state: UpdateEvaluationInput,
        signal: JudgeSignal,
    ): UpdateCheckResult =
        when (signal) {
            is JudgeSignal.ProveUpdate -> {
                UpdateCheckResult(
                    availability = UpdateAvailability.UpdateAvailable,
                    reason = signal.reason,
                    advisory = signal.advisory,
                )
            }

            is JudgeSignal.Veto -> {
                if (signal.kind == VetoKind.INSUFFICIENT_EVIDENCE) {
                    UpdateCheckResult(
                        availability =
                            UpdateAvailability.Unknown(
                                listOf(EvidenceGap(EvidenceField.RELEASE_TIMESTAMP)),
                            ),
                        reason = UpdateReason.INSUFFICIENT_EVIDENCE,
                        advisory = null,
                    )
                } else {
                    val advisory =
                        signal.advisory ?: detectLocalAheadAdvisory(narrowed, state, isUpdateAvailable = false)
                    UpdateCheckResult(
                        availability = UpdateAvailability.UpToDate,
                        reason = UpdateReason.UP_TO_DATE,
                        advisory = advisory,
                    )
                }
            }

            JudgeSignal.NeedsLocalProbe,
            JudgeSignal.Abstain,
            -> {
                UpdateCheckResult(
                    availability = UpdateAvailability.UpToDate,
                    reason = UpdateReason.UP_TO_DATE,
                    advisory = detectLocalAheadAdvisory(narrowed, state, isUpdateAvailable = false),
                )
            }
        }

    private fun extractClaimedInstall(
        localProbe: LocalProbeResult?,
        boundAt: Long?,
    ): ClaimedInstall? {
        val valid = localProbe?.takeUnless { it.driftedDuringProbe }
        val release = valid?.claimedRelease
        val asset = valid?.claimedAsset
        return if (release != null && asset != null) {
            ClaimedInstall(
                release = release,
                asset = asset,
                localDigest = valid.localDigest,
                claimedVariant = valid.claimedVariant,
                boundAt = boundAt,
            )
        } else {
            null
        }
    }
}

private object LocalAheadDetector {
    fun detect(
        narrowed: NarrowedContext,
        state: UpdateEvaluationInput,
        isUpdateAvailable: Boolean,
    ): UpdateAdvisory? {
        val app = state.app
        val instCoord = VersionCoordinate.classify(app.installedVersion)
        val basicGate =
            !isUpdateAvailable &&
                app.updateCheckEnabled &&
                !app.isPendingInstall &&
                !instCoord.hasCommitSnapshotLineage &&
                narrowed.appOwnedReleases.isNotEmpty() &&
                (app.includePreReleases || !narrowed.installedIsPreRelease) &&
                narrowed.installedAnchor == null
        if (!basicGate) return null
        val provenAhead =
            when (val binding = state.binding) {
                is InstallBindingState.VerifiedBound -> {
                    isVerifiedBoundAhead(narrowed, state, binding, instCoord)
                }

                is InstallBindingState.LocalDigestOnly,
                InstallBindingState.Unbound,
                -> {
                    isUnboundAhead(narrowed, state, instCoord)
                }
            }
        return if (provenAhead) UpdateAdvisory.LOCAL_AHEAD_OF_REMOTE else null
    }

    private fun isVerifiedBoundAhead(
        narrowed: NarrowedContext,
        state: UpdateEvaluationInput,
        binding: InstallBindingState.VerifiedBound,
        instCoord: VersionCoordinate,
    ): Boolean {
        val matchedCode = narrowed.matchedTarget?.asset?.versionCode ?: 0L
        val codeAhead = state.systemVersionCode > 0L && matchedCode > 0L && state.systemVersionCode > matchedCode
        val ownedIds = narrowed.appOwnedReleases.mapNotNull { it.id }
        val maxOwnedId = ownedIds.maxOrNull()
        val idAhead =
            narrowed.batch.sourceProfile.idsAreMonotonic &&
                binding.releaseId != null &&
                maxOwnedId != null &&
                binding.releaseId > maxOwnedId
        val allSameSystemStrictlySmaller =
            allSameSystemOwnedCoresStrictlySmaller(narrowed.appOwnedReleases, instCoord)
        return codeAhead || (idAhead && allSameSystemStrictlySmaller)
    }

    private fun isUnboundAhead(
        narrowed: NarrowedContext,
        state: UpdateEvaluationInput,
        instCoord: VersionCoordinate,
    ): Boolean {
        val maxOwnedCode =
            narrowed.appOwnedReleases
                .flatMap { it.assets }
                .mapNotNull { it.versionCode }
                .maxOrNull() ?: 0L
        val codeAhead = state.systemVersionCode > 0L && maxOwnedCode > 0L && state.systemVersionCode > maxOwnedCode
        val (sameSystem, otherSystem) =
            narrowed.appOwnedReleases.partition {
                VersionCoordinate.sameSystem(instCoord, VersionCoordinate.classify(it.tagName))
            }
        val sameSystemStrictlySmaller =
            sameSystem.isNotEmpty() &&
                sameSystem.all { release ->
                    val cmp = VersionCoordinate.compareCore(instCoord, VersionCoordinate.classify(release.tagName))
                    cmp != null && cmp > 0
                }
        return codeAhead || (otherSystem.isEmpty() && sameSystemStrictlySmaller)
    }

    private fun allSameSystemOwnedCoresStrictlySmaller(
        ownedReleases: List<ReleaseCandidate>,
        instCoord: VersionCoordinate,
    ): Boolean {
        val sameSystemReleases =
            ownedReleases.filter { VersionCoordinate.sameSystem(instCoord, VersionCoordinate.classify(it.tagName)) }
        return sameSystemReleases.all { release ->
            val cmp = VersionCoordinate.compareCore(instCoord, VersionCoordinate.classify(release.tagName))
            cmp != null && cmp > 0
        }
    }
}

private fun promoteInMemoryLocalDigest(
    narrowed: NarrowedContext,
    state: UpdateEvaluationInput,
    localProbe: LocalProbeResult?,
): Pair<UpdateEvaluationInput, LocalProbeResult?> {
    val binding = state.binding as? InstallBindingState.LocalDigestOnly
    val claimed =
        if (binding != null && localProbe == null) {
            UpdateArbiter.findInMemoryDigestClaim(narrowed, binding.localDigest)
        } else {
            null
        }
    return if (binding == null || claimed == null) {
        state to localProbe
    } else {
        val (claimedRelease, claimedAsset) = claimed
        val boundAt = state.app.boundAt ?: state.systemLastUpdateTimeMs
        val effectivePublishedAt = ScopeNarrower.effectiveSortTime(claimedRelease, claimedAsset).first
        val upgradedState =
            state.copy(
                app =
                    state.app.copy(
                        installedAssetName = claimedAsset.name,
                        includePreReleases = state.app.includePreReleases || claimedRelease.isEffectivelyPreRelease,
                    ),
                binding =
                    InstallBindingState.VerifiedBound(
                        releaseId = claimedRelease.id,
                        assetId = claimedAsset.id,
                        assetDigest = binding.localDigest,
                        releasePublishedAt = effectivePublishedAt,
                        boundAt = boundAt,
                    ),
            )
        val syntheticProbe =
            LocalProbeResult(
                localDigest = binding.localDigest,
                localSize = binding.localSize,
                claimedRelease = claimedRelease,
                claimedAsset = claimedAsset,
                bytesProvenDifferent =
                    narrowed.matchedTarget?.let { ArtifactDigest.contradicts(binding.localDigest, it.asset.artifactDigest) } ?: false,
                observedInstalledAt = boundAt,
            )
        upgradedState to syntheticProbe
    }
}

private fun resolvePreDecisionProbe(
    narrowed: NarrowedContext,
    matched: SelectedAssetMatch?,
    state: UpdateEvaluationInput,
    localProbe: LocalProbeResult?,
): ArbiterDecision.NeedsLocalProbe? {
    val eligible =
        localProbe == null &&
            state.canReadInstalledFile &&
            !state.app.isPendingInstall &&
            !state.app.hasPendingIdentity
    if (!eligible) return null
    return if (matched == null) {
        if (state.binding is InstallBindingState.Unbound && shouldProbeUnbound(narrowed)) {
            buildUnmatchedLocalProbeDecision(narrowed)
        } else {
            null
        }
    } else if (shouldProbeForBindingOrLegacyDigest(narrowed, matched, state)) {
        ArbiterDecision.NeedsLocalProbe(
            LocalProbeRequest(
                targetRelease = matched.release,
                targetAsset = matched.asset,
                searchReleases =
                    mergeUniqueReleases(matched.release, narrowed.appOwnedReleases, narrowed.batch.releases),
                hasRealMatchedTarget = true,
            ),
        )
    } else {
        null
    }
}

private fun buildUnmatchedLocalProbeDecision(narrowed: NarrowedContext): ArbiterDecision.NeedsLocalProbe? {
    val searchReleases = mergeUniqueReleases(null, narrowed.appOwnedReleases, narrowed.batch.releases)
    val placeholder =
        searchReleases.firstNotNullOfOrNull { release ->
            release.assets
                .firstOrNull { it.artifactDigest != null }
                ?.let { asset -> release to asset }
        } ?: return null
    return ArbiterDecision.NeedsLocalProbe(
        LocalProbeRequest(
            targetRelease = placeholder.first,
            targetAsset = placeholder.second,
            searchReleases = searchReleases,
            hasRealMatchedTarget = false,
        ),
    )
}

private fun shouldProbeForBindingOrLegacyDigest(
    narrowed: NarrowedContext,
    matched: SelectedAssetMatch,
    state: UpdateEvaluationInput,
): Boolean =
    when (val binding = state.binding) {
        InstallBindingState.Unbound -> shouldProbeUnbound(narrowed)
        is InstallBindingState.VerifiedBound -> shouldProbeLegacyVerifiedBound(binding, matched, state)
        is InstallBindingState.LocalDigestOnly -> false
    }

private fun mergeUniqueReleases(
    matchedRelease: ReleaseCandidate?,
    appOwnedReleases: List<ReleaseCandidate>,
    batchReleases: List<ReleaseCandidate>,
): List<ReleaseCandidate> {
    val seen = LinkedHashSet<String>()
    val ordered = ArrayList<ReleaseCandidate>()

    fun addIfNew(release: ReleaseCandidate) {
        val key = "${release.id ?: -1L}:${release.tagName}"
        if (seen.add(key)) ordered += release
    }
    matchedRelease?.let(::addIfNew)
    appOwnedReleases.forEach(::addIfNew)
    batchReleases.forEach(::addIfNew)
    return ordered
}

private fun shouldProbeUnbound(narrowed: NarrowedContext): Boolean =
    mergeUniqueReleases(narrowed.matchedTarget?.release, narrowed.appOwnedReleases, narrowed.batch.releases)
        .any { release -> release.assets.any { it.artifactDigest != null } }

private fun shouldProbeLegacyVerifiedBound(
    binding: InstallBindingState.VerifiedBound,
    matched: SelectedAssetMatch,
    state: UpdateEvaluationInput,
): Boolean {
    val legacyWithoutDigest =
        ArtifactDigest.canonical(binding.assetDigest) == null &&
            binding.assetId != null &&
            matched.asset.artifactDigest != null
    val sameTag = VersionMath.isExactSameVersion(matched.release.tagName, state.app.installedVersion)
    val timeMoved = VersionMath.isPublishedAtAfter(matched.effectiveSortTimeIso, binding.releasePublishedAt)
    val assetMoved =
        state.app.detectAssetRebuildsInRelease &&
            matched.asset.id != null &&
            matched.asset.id != binding.assetId
    return legacyWithoutDigest && sameTag && (timeMoved || assetMoved)
}

private fun resolveBackfilledInstalledPublishedAt(
    narrowed: NarrowedContext,
    state: UpdateEvaluationInput,
): String? {
    val bound = state.binding as? InstallBindingState.VerifiedBound
    val boundRelease =
        if (state.app.installedReleasePublishedAt.isNullOrBlank() && bound?.releaseId != null) {
            narrowed.batch.releases.firstOrNull { it.id == bound.releaseId }
        } else {
            null
        }
    return boundRelease?.let { release ->
        val boundDigest = ArtifactDigest.canonical(bound?.assetDigest)
        val boundAsset =
            release.assets.firstOrNull { asset ->
                val idMatches = bound?.assetId != null && asset.id == bound.assetId
                val digestMatches = boundDigest != null && ArtifactDigest.matches(boundDigest, asset.artifactDigest)
                idMatches || digestMatches
            }
        when {
            boundAsset != null -> {
                ScopeNarrower.effectiveSortTime(release, boundAsset).first
            }

            VersionCoordinate.classify(release.tagName) !is VersionCoordinate.OpaqueOrRolling -> {
                release.effectivePublishedAt
            }

            else -> {
                null
            }
        }
    }
}
