package zed.rainxch.core.data.settlement

import zed.rainxch.core.data.local.db.dao.InstalledAppDao
import zed.rainxch.core.data.local.db.dao.UpdateHistoryDao
import zed.rainxch.core.data.mappers.toDomain
import zed.rainxch.core.data.mappers.toEntity
import zed.rainxch.core.data.repository.ParkedFileCleanup
import zed.rainxch.core.data.repository.settlePendingInstallRow
import zed.rainxch.core.data.update.UpdateStore
import zed.rainxch.core.domain.logging.KomiStoreLogger
import zed.rainxch.core.domain.model.installation.ArtifactDigest
import zed.rainxch.core.domain.model.installation.BindingStatus
import zed.rainxch.core.domain.model.installation.DeviceChange
import zed.rainxch.core.domain.model.installation.InstalledApp
import zed.rainxch.core.domain.model.installation.ParkedInstallDisposal
import zed.rainxch.core.domain.model.installation.SystemPackageInfo
import zed.rainxch.core.domain.model.installation.bindingStatusAgainst
import zed.rainxch.core.domain.model.installation.clearInstall
import zed.rainxch.core.domain.model.installation.deviceChangeAgainst
import zed.rainxch.core.domain.model.installation.hasInstallProvenance
import zed.rainxch.core.domain.model.installation.hasPendingIdentity
import zed.rainxch.core.domain.model.installation.isInstalledAfterBinding
import zed.rainxch.core.domain.model.installation.observeExternalInstall
import zed.rainxch.core.domain.model.installation.toInstalledBaseline
import zed.rainxch.core.domain.model.installation.toPendingTarget
import zed.rainxch.core.domain.network.DigestVerifier
import zed.rainxch.core.domain.settlement.DEFAULT_PENDING_INSTALL_TIMEOUT_MS
import zed.rainxch.core.domain.settlement.ExternalChangeReconcileOutcome
import zed.rainxch.core.domain.settlement.InstallSettlementJudge
import zed.rainxch.core.domain.settlement.InstallSettlementPort
import zed.rainxch.core.domain.settlement.InstallSettlementVerdict
import zed.rainxch.core.domain.settlement.ReconcileOutcome
import zed.rainxch.core.domain.settlement.SettlementByteProbe
import zed.rainxch.core.domain.settlement.SystemObservation
import zed.rainxch.core.domain.system.PackageMonitor
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock

// Single IO coordinator for pending install reconciliation: enforces orphan-file isolation,
// out-of-lock O(1) size pre-filtering + on-demand SHA-256 probing, and UpdateStore commits.
@Suppress("LongParameterList", "TooGenericExceptionCaught", "TooManyFunctions")
internal class InstallSettlementCoordinator(
    private val installedAppsDao: InstalledAppDao,
    private val packageMonitor: PackageMonitor,
    private val digestVerifier: DigestVerifier,
    private val updateStore: UpdateStore,
    private val logger: KomiStoreLogger,
    private val historyDao: UpdateHistoryDao? = null,
    private val timeoutMs: Long = DEFAULT_PENDING_INSTALL_TIMEOUT_MS,
    private val nowMsProvider: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : InstallSettlementPort {
    override suspend fun reconcile(
        packageName: String,
        systemInfo: SystemPackageInfo?,
        expireStaleHandoff: Boolean,
    ): ReconcileOutcome {
        val entity = installedAppsDao.getAppByPackage(packageName) ?: return ReconcileOutcome.NoPendingInstall
        val domain = entity.toDomain()
        val hasPending = domain.isPendingInstall || domain.hasPendingIdentity
        return if (!hasPending) {
            entity.pendingInstallFilePath?.takeIf { it.isNotBlank() }?.let { orphanPath ->
                discardParkedFileBestEffort(packageName, orphanPath)
            }
            ReconcileOutcome.NoPendingInstall
        } else {
            val effectiveTimeoutMs = if (expireStaleHandoff) timeoutMs else Long.MAX_VALUE
            reconcileActivePending(packageName, entity.pendingInstallFilePath, domain, systemInfo, effectiveTimeoutMs)
        }
    }

    override suspend fun reconcileExternalPackageChange(
        packageName: String,
        preReadSystemInfo: SystemPackageInfo?,
    ): ExternalChangeReconcileOutcome {
        val domain = installedAppsDao.getAppByPackage(packageName)?.toDomain()
        val pendingOrMissing = domain == null || domain.isPendingInstall || domain.hasPendingIdentity
        val local = if (pendingOrMissing) null else preReadSystemInfo ?: readSystemInfoSafely(packageName)
        return when {
            pendingOrMissing -> {
                ExternalChangeReconcileOutcome.SkippedPendingOrMissing
            }

            local == null -> {
                ExternalChangeReconcileOutcome.Unchanged
            }

            isIntactUnchangedExternalState(domain, local) -> {
                if (!local.isArchived && domain.boundAt == null && !domain.hasInstallProvenance) {
                    local.lastUpdateTime?.let { updateStore.anchorInstallTimestampIfUnset(packageName, it) }
                }
                ExternalChangeReconcileOutcome.Unchanged
            }

            else -> {
                probeAndCommitExternalChange(packageName, local)
            }
        }
    }

    private fun isIntactUnchangedExternalState(
        domain: InstalledApp,
        local: SystemPackageInfo,
    ): Boolean {
        val intactAndSame =
            domain.bindingStatusAgainst(local) is BindingStatus.Intact &&
                domain.deviceChangeAgainst(local) == DeviceChange.NONE
        val noNewInstall = local.isArchived || !domain.isInstalledAfterBinding(local)
        return intactAndSame && noNewInstall
    }

    private suspend fun probeAndCommitExternalChange(
        packageName: String,
        local: SystemPackageInfo,
    ): ExternalChangeReconcileOutcome {
        val apkPath = local.apkPath?.takeIf { it.isNotBlank() && !local.isSplitApk }
        val actualDigest =
            if (apkPath != null) {
                val computed = hashOrNull(apkPath)
                val after = readSystemInfoSafely(packageName)
                val drifted =
                    after == null ||
                        after.lastUpdateTime != local.lastUpdateTime ||
                        after.versionCode != local.versionCode
                if (drifted) {
                    logger.info("External change probe drifted for $packageName; skipping write")
                    return ExternalChangeReconcileOutcome.Unchanged
                }
                computed
            } else {
                null
            }
        return commitExternalChangeRow(packageName, local, actualDigest)
    }

    private suspend fun commitExternalChangeRow(
        packageName: String,
        local: SystemPackageInfo,
        actualDigest: String?,
    ): ExternalChangeReconcileOutcome {
        var outcome: ExternalChangeReconcileOutcome = ExternalChangeReconcileOutcome.SkippedPendingOrMissing
        val _ =
            updateStore.rewriteRow(packageName) { current ->
                val currentDomain = current.toDomain()
                if (currentDomain.isPendingInstall || currentDomain.hasPendingIdentity) {
                    outcome = ExternalChangeReconcileOutcome.SkippedPendingOrMissing
                    return@rewriteRow current
                }
                val currentBinding = currentDomain.bindingStatusAgainst(local)
                val currentChange = currentDomain.deviceChangeAgainst(local)
                val storedDigest = ArtifactDigest.canonical(current.installedAssetDigest)
                val samePhysicalBytes =
                    currentChange == DeviceChange.NONE &&
                        currentBinding is BindingStatus.Intact &&
                        storedDigest != null &&
                        actualDigest != null &&
                        actualDigest == storedDigest
                if (samePhysicalBytes) {
                    outcome = ExternalChangeReconcileOutcome.BindingPreservedTimestampAdvanced
                    current.copy(boundAt = local.lastUpdateTime ?: current.boundAt)
                } else {
                    outcome = ExternalChangeReconcileOutcome.ReboundAsExternal
                    currentDomain
                        .observeExternalInstall(
                            versionName = local.versionName,
                            versionCode = local.versionCode,
                            signingFingerprint = local.signingFingerprint,
                            installedAt = local.lastUpdateTime,
                            localOnlyDigest = actualDigest,
                        ).toEntity()
                }
            }
        logExternalReconcileOutcome(packageName, local, outcome)
        return outcome
    }

    private fun logExternalReconcileOutcome(
        packageName: String,
        local: SystemPackageInfo,
        outcome: ExternalChangeReconcileOutcome,
    ) {
        when (outcome) {
            ExternalChangeReconcileOutcome.BindingPreservedTimestampAdvanced -> {
                logger.info(
                    "Preserved binding for $packageName: physical APK bytes match stored digest " +
                        "(advanced boundAt=${local.lastUpdateTime})",
                )
            }

            ExternalChangeReconcileOutcome.ReboundAsExternal -> {
                logger.info(
                    "Rebound external install for $packageName " +
                        "(v${local.versionName}, code=${local.versionCode}, boundAt=${local.lastUpdateTime})",
                )
            }

            ExternalChangeReconcileOutcome.SkippedPendingOrMissing,
            ExternalChangeReconcileOutcome.Unchanged,
            -> {}
        }
    }

    private suspend fun reconcileActivePending(
        packageName: String,
        parkedFilePath: String?,
        domain: InstalledApp,
        systemInfo: SystemPackageInfo?,
        effectiveTimeoutMs: Long,
    ): ReconcileOutcome {
        val observedSysInfo = systemInfo ?: readSystemInfoSafely(packageName)
        val nowMs = nowMsProvider()
        val baseline = domain.toInstalledBaseline()
        val target = domain.toPendingTarget()
        val firstVerdict =
            InstallSettlementJudge.evaluate(
                baseline = baseline,
                target = target,
                observation = observedSysInfo?.toObservation(),
                nowMs = nowMs,
                timeoutMs = effectiveTimeoutMs,
                snapshotTag = domain.latestVersion,
            )
        val finalVerdict =
            if (firstVerdict is InstallSettlementVerdict.NeedsByteProbe && observedSysInfo != null) {
                val probe = runByteProbeOutsideLock(domain, observedSysInfo, parkedFilePath)
                InstallSettlementJudge.evaluate(
                    baseline = baseline,
                    target = target,
                    observation = observedSysInfo.toObservation(probe),
                    nowMs = nowMs,
                    timeoutMs = effectiveTimeoutMs,
                    snapshotTag = domain.latestVersion,
                )
            } else {
                firstVerdict
            }
        return commitVerdict(packageName, parkedFilePath, observedSysInfo, finalVerdict)
    }

    private suspend fun commitVerdict(
        packageName: String,
        parkedFilePath: String?,
        observedSysInfo: SystemPackageInfo?,
        verdict: InstallSettlementVerdict,
    ): ReconcileOutcome =
        when (verdict) {
            is InstallSettlementVerdict.Landed -> {
                settlePendingInstallRow(
                    packageName = packageName,
                    verdict = verdict,
                    at = verdict.settledAtMs,
                    rewriteRow = updateStore::rewriteRow,
                    historyDao = historyDao,
                )
                discardParkedFileBestEffort(packageName, parkedFilePath)
                logger.info(
                    "Install settlement landed for $packageName " +
                        "(v${verdict.versionName}, code=${verdict.versionCode}, tag=${verdict.resolvedTag})",
                )
                ReconcileOutcome.Settled(verdict)
            }

            is InstallSettlementVerdict.SupersededByExternal -> {
                if (observedSysInfo != null) {
                    val _ =
                        updateStore.rewriteRow(packageName) { current ->
                            current
                                .toDomain()
                                .observeExternalInstall(
                                    versionName = observedSysInfo.versionName,
                                    versionCode = observedSysInfo.versionCode,
                                    signingFingerprint = observedSysInfo.signingFingerprint,
                                    installedAt = observedSysInfo.lastUpdateTime,
                                    localOnlyDigest = verdict.observedInstalledDigest,
                                ).toEntity()
                        }
                }
                discardParkedFileBestEffort(packageName, parkedFilePath)
                logger.info("Install settlement superseded for $packageName: ${verdict.reason}")
                ReconcileOutcome.SupersededByExternal(verdict)
            }

            is InstallSettlementVerdict.Abandoned -> {
                val _ =
                    updateStore.rewriteRow(packageName) { current ->
                        current
                            .toDomain()
                            .clearInstall()
                            .copy(pendingInstallVersion = null, pendingInstallAssetName = null)
                            .toEntity()
                    }
                discardParkedFileBestEffort(packageName, parkedFilePath)
                logger.info("Install settlement abandoned for $packageName: ${verdict.reason}")
                ReconcileOutcome.Abandoned(verdict)
            }

            InstallSettlementVerdict.StillWaiting,
            is InstallSettlementVerdict.NeedsByteProbe,
            -> {
                ReconcileOutcome.StillWaiting
            }
        }

    private suspend fun runByteProbeOutsideLock(
        app: InstalledApp,
        before: SystemPackageInfo,
        parkedFilePath: String?,
    ): SettlementByteProbe {
        val parkedPath = parkedFilePath?.takeIf { it.isNotBlank() }
        val parkedFile = parkedPath?.let(::File)
        val parkedExists = parkedFile?.exists() == true
        val parkedLength = if (parkedExists) parkedFile.length().takeIf { it > 0L } else null
        val apkPath = before.apkPath?.takeIf { it.isNotBlank() }
        val installedLength = resolveInstalledApkLength(before, apkPath)
        val sizeMismatch =
            !before.isSplitApk &&
                parkedExists &&
                installedLength != null &&
                parkedLength != null &&
                installedLength != parkedLength

        return when {
            before.isSplitApk || apkPath == null -> {
                SettlementByteProbe(parkedFileExists = parkedExists, parkedFileLength = parkedLength)
            }

            sizeMismatch && !hasExternalChangeSignal(app, before) -> {
                SettlementByteProbe(
                    parkedFileExists = true,
                    parkedFileLength = parkedLength,
                    sizeMismatchWithParkedFile = true,
                )
            }

            else -> {
                computeHashesAndDrift(app.packageName, before, apkPath, parkedPath, parkedExists, parkedLength, sizeMismatch)
            }
        }
    }

    private fun resolveInstalledApkLength(
        before: SystemPackageInfo,
        apkPath: String?,
    ): Long? =
        before.apkSizeBytes?.takeIf { it > 0L }
            ?: apkPath?.let { File(it).length().takeIf { len -> len > 0L } }

    @Suppress("LongParameterList")
    private suspend fun computeHashesAndDrift(
        packageName: String,
        before: SystemPackageInfo,
        apkPath: String,
        parkedPath: String?,
        parkedExists: Boolean,
        parkedLength: Long?,
        sizeMismatch: Boolean,
    ): SettlementByteProbe {
        val installedHash = hashOrNull(apkPath)
        val parkedFileHash = if (parkedExists && !sizeMismatch && parkedPath != null) hashOrNull(parkedPath) else null
        val after = readSystemInfoSafely(packageName)
        val drifted =
            after == null ||
                after.lastUpdateTime != before.lastUpdateTime ||
                after.versionCode != before.versionCode
        return SettlementByteProbe(
            installedApkSha256 = installedHash.takeUnless { drifted },
            parkedFileExists = parkedExists,
            parkedFileLength = parkedLength,
            parkedFileSha256 = parkedFileHash.takeUnless { drifted },
            sizeMismatchWithParkedFile = sizeMismatch,
            driftedDuringProbe = drifted,
        )
    }

    private fun hasExternalChangeSignal(
        app: InstalledApp,
        sysInfo: SystemPackageInfo,
    ): Boolean {
        val targetCode = app.pendingInstallVersionCode ?: app.latestVersionCode ?: 0L
        val signerDrifted =
            !app.signingFingerprint.isNullOrBlank() &&
                !sysInfo.signingFingerprint.isNullOrBlank() &&
                !sysInfo.signingFingerprint.equals(app.signingFingerprint, ignoreCase = true)
        val codeDiverged =
            (targetCode > 0L && sysInfo.versionCode > targetCode) ||
                (app.installedVersionCode > 0L && sysInfo.versionCode != app.installedVersionCode)
        return signerDrifted || codeDiverged || app.isInstalledAfterBinding(sysInfo)
    }

    private suspend fun discardParkedFileBestEffort(
        packageName: String,
        expectedPath: String?,
    ) {
        try {
            val disposal =
                ParkedFileCleanup.discardParkedInstallRow(
                    packageName = packageName,
                    expectedPath = expectedPath,
                    installedAppsDao = installedAppsDao,
                    updateStore = updateStore,
                    logger = logger,
                )
            if (disposal == ParkedInstallDisposal.Retained) {
                logger.warn("Parked file for $packageName retained; next reconcile will retry discard")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("Could not discard parked file for $packageName: ${e.message}")
        }
    }

    private suspend fun readSystemInfoSafely(packageName: String): SystemPackageInfo? =
        try {
            packageMonitor.getInstalledPackageInfo(packageName)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("PackageMonitor lookup failed for $packageName: ${e.message}")
            null
        }

    private suspend fun hashOrNull(path: String): String? =
        try {
            ArtifactDigest.canonical(digestVerifier.computeSha256(path))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("Could not hash $path: ${e.message}")
            null
        }
}

private fun SystemPackageInfo.toObservation(byteProbe: SettlementByteProbe? = null): SystemObservation =
    SystemObservation(
        isInstalled = isInstalled,
        versionName = versionName,
        versionCode = versionCode,
        signingFingerprint = signingFingerprint,
        lastUpdateTimeMs = lastUpdateTime,
        isArchived = isArchived,
        isSplitApk = isSplitApk,
        apkSizeBytes = apkSizeBytes,
        byteProbe = byteProbe,
    )
