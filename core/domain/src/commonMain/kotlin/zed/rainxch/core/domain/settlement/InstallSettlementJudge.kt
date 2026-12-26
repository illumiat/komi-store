package zed.rainxch.core.domain.settlement

import zed.rainxch.core.domain.model.installation.ArtifactDigest
import zed.rainxch.core.domain.model.installation.DeviceChange
import zed.rainxch.core.domain.model.installation.SystemPackageInfo
import zed.rainxch.core.domain.utils.VersionMath

object InstallSettlementJudge {
    @Suppress("LongParameterList")
    fun evaluate(
        baseline: InstalledBaseline,
        target: PendingTarget,
        observation: SystemObservation?,
        nowMs: Long,
        timeoutMs: Long = DEFAULT_PENDING_INSTALL_TIMEOUT_MS,
        snapshotTag: String? = null,
    ): InstallSettlementVerdict {
        val nothingPending = !target.isPendingInstall && !target.hasPendingIdentity && !target.hasParkedFile
        return when {
            nothingPending -> {
                InstallSettlementVerdict.StillWaiting
            }

            observation == null || !observation.isInstalled -> {
                evaluateUninstalled(target, nowMs, timeoutMs)
            }

            observation.byteProbe?.driftedDuringProbe == true -> {
                InstallSettlementVerdict.StillWaiting
            }

            else -> {
                val ctx = SettlementEvalContext.from(baseline, target, observation, nowMs, timeoutMs, snapshotTag)
                ByteProbeSettlementRules.evaluate(ctx)
                    ?: evaluateSignerOrCodeAhead(ctx)
                    ?: evaluateChangedCodeFastPath(ctx)
                    ?: AmbiguousSettlementRules.evaluate(ctx)
            }
        }
    }

    private fun evaluateUninstalled(
        target: PendingTarget,
        nowMs: Long,
        timeoutMs: Long,
    ): InstallSettlementVerdict {
        val expired = target.handoffStartedAtMs != null && nowMs - target.handoffStartedAtMs > timeoutMs
        val missingArtifact = !target.hasParkedFile && target.handoffStartedAtMs == null
        return when {
            expired -> InstallSettlementVerdict.Abandoned(AbandonReason.HANDOFF_EXPIRED)
            missingArtifact -> InstallSettlementVerdict.Abandoned(AbandonReason.MISSING_PARKED_ARTIFACT)
            else -> InstallSettlementVerdict.StillWaiting
        }
    }

    private fun evaluateSignerOrCodeAhead(ctx: SettlementEvalContext): InstallSettlementVerdict? {
        val isActiveDowngradeHandoff =
            ctx.handedOff && ctx.baseCode > ctx.targetCode && ctx.observation.versionCode == ctx.baseCode
        val codeAhead = ctx.targetCode > 0L && ctx.observation.versionCode > ctx.targetCode && !isActiveDowngradeHandoff
        return when {
            ctx.signerDrifted && ctx.canRequestByteProbe -> {
                InstallSettlementVerdict.NeedsByteProbe(ProbeReason.SIGNER_CHANGED)
            }

            ctx.signerDrifted -> {
                InstallSettlementVerdict.SupersededByExternal(
                    change = DeviceChange.SIGNER_CHANGE,
                    reason = "signer_drifted",
                    observedInstalledDigest = ctx.installedHash,
                )
            }

            codeAhead -> {
                InstallSettlementVerdict.SupersededByExternal(
                    change = DeviceChange.VERSION_CHANGE,
                    reason = "device_code_ahead_of_target",
                    observedInstalledDigest = ctx.installedHash,
                )
            }

            else -> {
                null
            }
        }
    }

    private fun evaluateChangedCodeFastPath(ctx: SettlementEvalContext): InstallSettlementVerdict? {
        if (ctx.targetCode <= 0L || ctx.targetCode == ctx.baseCode) return null
        val obsCode = ctx.observation.versionCode
        val isUpgrade = ctx.targetCode > ctx.baseCode
        val reached =
            if (isUpgrade) {
                obsCode == ctx.targetCode
            } else {
                obsCode == ctx.targetCode && (!ctx.handedOff || ctx.installedSinceHandoff)
            }
        val divergedExternally =
            !reached &&
                ctx.baseCode > 0L &&
                obsCode != ctx.baseCode &&
                obsCode != ctx.targetCode
        return when {
            reached -> {
                ctx.landed(provenDigest = ctx.expectedHash)
            }

            divergedExternally -> {
                val change = if (obsCode < ctx.baseCode) DeviceChange.DOWNGRADE else DeviceChange.VERSION_CHANGE
                InstallSettlementVerdict.SupersededByExternal(
                    change = change,
                    reason = "device_code_diverged_from_target",
                    observedInstalledDigest = ctx.installedHash,
                )
            }

            else -> {
                AmbiguousSettlementRules.evaluateWaitingOrAbandoned(ctx)
            }
        }
    }
}

private object ByteProbeSettlementRules {
    fun evaluate(ctx: SettlementEvalContext): InstallSettlementVerdict? {
        val probe = ctx.probe ?: return null
        return when {
            ctx.parkedFileHash != null -> {
                evaluatePhysicalParkedFileHash(ctx, ctx.parkedFileHash)
            }

            probe.sizeMismatchWithParkedFile -> {
                evaluateByteContradiction(ctx, "installed_size_differs_from_parked_file")
            }

            !probe.parkedFileExists && ctx.installedHash != null -> {
                evaluateMetadataDigestWithoutParkedFile(ctx, ctx.installedHash)
            }

            else -> {
                null
            }
        }
    }

    private fun evaluatePhysicalParkedFileHash(
        ctx: SettlementEvalContext,
        parkedFileHash: String,
    ): InstallSettlementVerdict? {
        val installedHash = ctx.installedHash ?: return null
        return if (installedHash == parkedFileHash) {
            ctx.landed(provenDigest = installedHash)
        } else {
            evaluateByteContradiction(ctx, "installed_bytes_differ_from_parked_file")
        }
    }

    private fun evaluateMetadataDigestWithoutParkedFile(
        ctx: SettlementEvalContext,
        installedHash: String,
    ): InstallSettlementVerdict? {
        val selfReferringOld = isSelfReferringOldBuild(ctx, installedHash)
        val matchesExpected = !selfReferringOld && ctx.expectedHash != null && installedHash == ctx.expectedHash
        val matchesSnapshot =
            !selfReferringOld && ctx.expectedHash == null && ctx.snapshotHash != null && installedHash == ctx.snapshotHash
        return when {
            matchesExpected || matchesSnapshot -> ctx.landed(provenDigest = installedHash)
            ctx.expectedHash != null -> evaluateByteContradiction(ctx, "installed_bytes_differ_from_expected_digest")
            else -> null
        }
    }

    private fun isSelfReferringOldBuild(
        ctx: SettlementEvalContext,
        installedHash: String,
    ): Boolean {
        val sameAsBaseline = ctx.baselineHash != null && installedHash == ctx.baselineHash
        val targetDiffersFromBaseline = ctx.expectedHash != null && ctx.expectedHash != ctx.baselineHash
        return !ctx.installedSinceHandoff && !ctx.installedAfterBinding && sameAsBaseline && targetDiffersFromBaseline
    }

    private fun evaluateByteContradiction(
        ctx: SettlementEvalContext,
        reason: String,
    ): InstallSettlementVerdict {
        val externalChange = detectExternalSupersede(ctx)
        return if (externalChange != null) {
            InstallSettlementVerdict.SupersededByExternal(
                change = externalChange,
                reason = reason,
                observedInstalledDigest = ctx.installedHash,
            )
        } else {
            AmbiguousSettlementRules.evaluateWaitingOrAbandoned(ctx)
        }
    }

    private fun detectExternalSupersede(ctx: SettlementEvalContext): DeviceChange? {
        val obsCode = ctx.observation.versionCode
        val codeAhead = ctx.targetCode > 0L && obsCode > ctx.targetCode
        val codeDiverged = ctx.baseCode > 0L && obsCode != ctx.baseCode && (ctx.targetCode <= 0L || obsCode != ctx.targetCode)
        return when {
            ctx.signerDrifted -> DeviceChange.SIGNER_CHANGE
            codeAhead -> DeviceChange.VERSION_CHANGE
            codeDiverged -> if (obsCode < ctx.baseCode) DeviceChange.DOWNGRADE else DeviceChange.VERSION_CHANGE
            ctx.installedAfterBinding -> DeviceChange.NONE
            else -> null
        }
    }
}

private object AmbiguousSettlementRules {
    fun evaluate(ctx: SettlementEvalContext): InstallSettlementVerdict {
        val alreadyOnDeviceWithoutFile = !ctx.target.hasParkedFile && parkedBuildAlreadyOnDevice(ctx)
        val probeReason =
            when {
                ctx.targetCode > 0L -> if (ctx.handedOff) ProbeReason.SAME_VERSION_CODE else ProbeReason.UNHANDED_PARK
                else -> ProbeReason.MISSING_VERSION_CODE
            }
        return when {
            alreadyOnDeviceWithoutFile -> ctx.landed(provenDigest = ctx.expectedHash ?: ctx.baselineHash)
            ctx.canRequestByteProbe -> InstallSettlementVerdict.NeedsByteProbe(probeReason)
            ctx.targetCode > 0L -> evaluateSameCodeFallback(ctx)
            else -> evaluateCodeLessFallback(ctx)
        }
    }

    fun evaluateWaitingOrAbandoned(ctx: SettlementEvalContext): InstallSettlementVerdict {
        val expired = ctx.target.handoffStartedAtMs != null && ctx.nowMs - ctx.target.handoffStartedAtMs > ctx.timeoutMs
        val noParkedArtifact = !ctx.target.hasParkedFile || ctx.probe?.parkedFileExists == false
        val unhandedMissingArtifact = noParkedArtifact && ctx.target.handoffStartedAtMs == null
        val emptyShellPending = !ctx.target.hasParkedFile && !ctx.target.hasPendingIdentity && ctx.targetCode <= 0L
        return when {
            expired -> InstallSettlementVerdict.Abandoned(AbandonReason.HANDOFF_EXPIRED)
            unhandedMissingArtifact || emptyShellPending -> InstallSettlementVerdict.Abandoned(AbandonReason.MISSING_PARKED_ARTIFACT)
            else -> InstallSettlementVerdict.StillWaiting
        }
    }

    private fun evaluateSameCodeFallback(ctx: SettlementEvalContext): InstallSettlementVerdict =
        when {
            ctx.handedOff && ctx.installedSinceHandoff -> {
                ctx.landed(provenDigest = ctx.expectedHash)
            }

            !ctx.handedOff && ctx.installedAfterBinding -> {
                InstallSettlementVerdict.SupersededByExternal(
                    change = DeviceChange.NONE,
                    reason = "same_code_external_reinstall_without_handoff",
                    observedInstalledDigest = ctx.installedHash,
                )
            }

            else -> {
                evaluateWaitingOrAbandoned(ctx)
            }
        }

    private fun evaluateCodeLessFallback(ctx: SettlementEvalContext): InstallSettlementVerdict {
        val ambiguousTag = isAmbiguousTag(ctx.effectiveTargetTag)
        val reached =
            if (ambiguousTag) {
                ctx.handedOff && ctx.installedSinceHandoff
            } else {
                (ctx.handedOff && ctx.installedSinceHandoff) || matchesObservedVersionName(ctx)
            }
        return if (reached) ctx.landed(provenDigest = ctx.expectedHash) else evaluateWaitingOrAbandoned(ctx)
    }

    private fun parkedBuildAlreadyOnDevice(ctx: SettlementEvalContext): Boolean {
        val sameRunningCode = ctx.baseCode > 0L && ctx.observation.versionCode == ctx.baseCode
        val digestConflict = ArtifactDigest.contradicts(ctx.expectedHash, ctx.baselineHash)
        val assetIdConflict =
            ctx.target.assetId != null &&
                ctx.baseline.assetId != null &&
                ctx.target.assetId != ctx.baseline.assetId
        val hasConflict = digestConflict || assetIdConflict
        val sameIdentity =
            ArtifactDigest.matches(ctx.expectedHash, ctx.baselineHash) ||
                (ctx.target.releaseId != null && ctx.target.releaseId == ctx.baseline.releaseId)
        val sameUnambiguousTag =
            ctx.target.releaseId == null &&
                ctx.effectiveTargetTag != null &&
                !isAmbiguousTag(ctx.effectiveTargetTag) &&
                VersionMath.isSameVersion(ctx.effectiveTargetTag, ctx.baseline.installedTag)
        return sameRunningCode && !hasConflict && (sameIdentity || sameUnambiguousTag)
    }

    private fun matchesObservedVersionName(ctx: SettlementEvalContext): Boolean {
        val versionName = ctx.observation.versionName
        val validName = versionName.isNotBlank() && versionName != SystemPackageInfo.UNKNOWN_VERSION_NAME
        val targetTag = ctx.effectiveTargetTag
        val matchesTarget =
            targetTag != null &&
                (VersionMath.isExactSameVersion(versionName, targetTag) || VersionMath.isSameVersion(versionName, targetTag))
        val hasConflict =
            ArtifactDigest.contradicts(ctx.expectedHash, ctx.baselineHash) ||
                (ctx.target.assetId != null && ctx.baseline.assetId != null && ctx.target.assetId != ctx.baseline.assetId)
        val nameChanged = ctx.baseline.versionName == null || versionName != ctx.baseline.versionName
        val unreconcilableChange =
            nameChanged && (targetTag == null || !VersionMath.versionsReconcilable(targetTag, versionName) || matchesTarget)
        return validName && ((matchesTarget && !hasConflict) || unreconcilableChange)
    }

    private fun isAmbiguousTag(tag: String?): Boolean =
        tag != null &&
            (VersionMath.isTimestampTrackedTag(tag) || VersionMath.detectScheme(tag) == VersionMath.Scheme.Unknown)
}

private data class SettlementEvalContext(
    val baseline: InstalledBaseline,
    val target: PendingTarget,
    val observation: SystemObservation,
    val nowMs: Long,
    val timeoutMs: Long,
    val probe: SettlementByteProbe?,
    val targetCode: Long,
    val baseCode: Long,
    val handedOff: Boolean,
    val installedSinceHandoff: Boolean,
    val installedAfterBinding: Boolean,
    val signerDrifted: Boolean,
    val expectedHash: String?,
    val baselineHash: String?,
    val snapshotHash: String?,
    val installedHash: String?,
    val parkedFileHash: String?,
    val effectiveTargetTag: String?,
    val canRequestByteProbe: Boolean,
) {
    fun landed(provenDigest: String?): InstallSettlementVerdict.Landed =
        InstallSettlementVerdict.Landed(
            resolvedTag = effectiveTargetTag ?: observation.versionName,
            versionName = observation.versionName,
            versionCode = observation.versionCode,
            settledAtMs = observation.lastUpdateTimeMs ?: nowMs,
            provenDigest = ArtifactDigest.canonical(provenDigest),
        )

    companion object {
        @Suppress("LongParameterList")
        fun from(
            baseline: InstalledBaseline,
            target: PendingTarget,
            observation: SystemObservation,
            nowMs: Long,
            timeoutMs: Long,
            snapshotTag: String?,
        ): SettlementEvalContext {
            val probe = observation.byteProbe
            val expectedHash = ArtifactDigest.canonical(target.expectedDigest)
            val snapshotHash = ArtifactDigest.canonical(target.sameTagSnapshotDigest)
            val effectiveTargetTag = target.releaseTag?.takeIf { it.isNotBlank() } ?: snapshotTag?.takeIf { it.isNotBlank() }
            return SettlementEvalContext(
                baseline = baseline,
                target = target,
                observation = observation,
                nowMs = nowMs,
                timeoutMs = timeoutMs,
                probe = probe,
                targetCode = target.targetVersionCode ?: 0L,
                baseCode = baseline.versionCode,
                handedOff = target.handoffStartedAtMs != null,
                installedSinceHandoff =
                    target.handoffStartedAtMs != null &&
                        observation.lastUpdateTimeMs != null &&
                        observation.lastUpdateTimeMs >= target.handoffStartedAtMs,
                installedAfterBinding =
                    baseline.boundAtMs != null &&
                        observation.lastUpdateTimeMs != null &&
                        observation.lastUpdateTimeMs > baseline.boundAtMs,
                signerDrifted =
                    !baseline.signingFingerprint.isNullOrBlank() &&
                        !observation.signingFingerprint.isNullOrBlank() &&
                        !observation.signingFingerprint.equals(baseline.signingFingerprint, ignoreCase = true),
                expectedHash = expectedHash,
                baselineHash = ArtifactDigest.canonical(baseline.installedDigest),
                snapshotHash = snapshotHash,
                installedHash = ArtifactDigest.canonical(probe?.installedApkSha256),
                parkedFileHash = ArtifactDigest.canonical(probe?.parkedFileSha256),
                effectiveTargetTag = effectiveTargetTag,
                canRequestByteProbe =
                    probe == null &&
                        !observation.isSplitApk &&
                        (target.hasParkedFile || expectedHash != null || snapshotHash != null),
            )
        }
    }
}
