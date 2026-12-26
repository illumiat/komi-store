package zed.rainxch.core.domain.use_cases

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import zed.rainxch.core.domain.logging.KomiStoreLogger
import zed.rainxch.core.domain.model.installation.BindingStatus
import zed.rainxch.core.domain.model.installation.DeviceChange
import zed.rainxch.core.domain.model.installation.InstalledApp
import zed.rainxch.core.domain.model.installation.ParkedInstallDisposal
import zed.rainxch.core.domain.model.installation.SystemPackageInfo
import zed.rainxch.core.domain.model.installation.bindingStatusAgainst
import zed.rainxch.core.domain.model.installation.deviceChangeAgainst
import zed.rainxch.core.domain.model.installation.hasInstallProvenance
import zed.rainxch.core.domain.model.installation.hasPendingIdentity
import zed.rainxch.core.domain.model.installation.isInstalledAfterBinding
import zed.rainxch.core.domain.model.installation.observeExternalInstall
import zed.rainxch.core.domain.model.installation.pendingInstallExpired
import zed.rainxch.core.domain.model.installation.toInstalledBaseline
import zed.rainxch.core.domain.model.installation.toPendingTarget
import zed.rainxch.core.domain.model.installation.withMigratedVersionInfo
import zed.rainxch.core.domain.model.system.Platform
import zed.rainxch.core.domain.repository.InstalledAppsRepository
import zed.rainxch.core.domain.settlement.DEFAULT_PENDING_INSTALL_TIMEOUT_MS
import zed.rainxch.core.domain.settlement.InstallSettlementJudge
import zed.rainxch.core.domain.settlement.InstallSettlementPort
import zed.rainxch.core.domain.settlement.InstallSettlementVerdict
import zed.rainxch.core.domain.settlement.SettlementByteProbe
import zed.rainxch.core.domain.settlement.SystemObservation
import zed.rainxch.core.domain.system.PackageMonitor
import kotlin.time.Clock

@Suppress("TooManyFunctions", "TooGenericExceptionCaught")
class SyncInstalledAppsUseCase(
    private val packageMonitor: PackageMonitor,
    private val installedAppsRepository: InstalledAppsRepository,
    private val platform: Platform,
    private val logger: KomiStoreLogger,
    private val installSettlementPort: InstallSettlementPort? = null,
) {
    companion object {
        private const val PENDING_INSTALL_TIMEOUT_MS = DEFAULT_PENDING_INSTALL_TIMEOUT_MS
        private const val MIN_PLAUSIBLE_SCAN_SIZE = 20
    }

    suspend operator fun invoke(): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val appsInDb = installedAppsRepository.getAllInstalledApps().first()
                if (appsInDb.isEmpty()) return@withContext Result.success(Unit)

                if (packageMonitor.canEnumerateInstalledPackages()) {
                    reconcileEnumerable(appsInDb)
                } else {
                    resolveUntrackablePending(appsInDb)
                }

                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error("Sync failed: ${e.message}")
                Result.failure(e)
            }
        }

    private suspend fun resolveUntrackablePending(appsInDb: List<InstalledApp>) {
        val orphanPending =
            appsInDb.filter { it.isPendingInstall && it.pendingInstallFilePath == null }
        if (orphanPending.isEmpty()) {
            logger.info("Sync (no enumeration): nothing to resolve, 0 deleted")
            return
        }
        installedAppsRepository.executeInTransaction {
            orphanPending.forEach { app ->
                try {
                    installedAppsRepository.updatePendingStatus(app.packageName, false)
                    logger.info("Resolved un-confirmable pending install: ${app.packageName}")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.error("Failed to resolve pending ${app.packageName}: ${e.message}")
                }
            }
        }
        logger.info("Sync (no enumeration): ${orphanPending.size} pending resolved, 0 deleted")
    }

    @Suppress("LongMethod", "CyclomaticComplexMethod")
    private suspend fun reconcileEnumerable(appsInDb: List<InstalledApp>) {
        val installedPackageNames = packageMonitor.getAllInstalledPackageNames()
        val now = Clock.System.now().toEpochMilliseconds()

        val deleteCandidates = mutableListOf<InstalledApp>()
        val staleCandidates = mutableListOf<InstalledApp>()
        val toReconcilePending = mutableListOf<InstalledApp>()
        val toMigrate = mutableListOf<Pair<String, MigrationResult>>()
        val toSyncVersionPackages = mutableListOf<String>()

        appsInDb.forEach { app ->
            val isOnSystem = installedPackageNames.contains(app.packageName)
            when {
                app.isPendingInstall -> {
                    if (isOnSystem) {
                        toReconcilePending.add(app)
                    } else if (app.pendingInstallExpired(now, PENDING_INSTALL_TIMEOUT_MS)) {
                        staleCandidates.add(app)
                    }
                }

                !isOnSystem -> {
                    deleteCandidates.add(app)
                }

                app.installedVersionName == null -> {
                    toMigrate.add(app.packageName to determineMigrationData(app))
                }

                platform == Platform.ANDROID -> {
                    toSyncVersionPackages.add(app.packageName)
                }
            }
            val hasResidualPending = app.hasPendingIdentity || app.pendingInstallFilePath != null
            if (isOnSystem && !app.isPendingInstall && hasResidualPending) {
                toReconcilePending.add(app)
            }
        }

        guardUntrustworthyScan(appsInDb, installedPackageNames, deleteCandidates, staleCandidates)

        val confirmedDeletes =
            deleteCandidates.filter { app ->
                val absent = presenceOf(app.packageName) is Presence.Absent
                if (!absent) {
                    logger.info("Kept ${app.packageName}: not positively absent (installed, hidden, or lookup failed)")
                }
                absent
            }
        val confirmedStaleDeletes = mutableListOf<InstalledApp>()
        staleCandidates.forEach { app ->
            when (presenceOf(app.packageName)) {
                is Presence.Absent -> confirmedStaleDeletes.add(app)
                is Presence.Present -> toReconcilePending.add(app)
                is Presence.Unknown -> Unit
            }
        }

        val uniqueReconcilePending = toReconcilePending.distinctBy { it.packageName }
        val systemInfoByPackage =
            (uniqueReconcilePending.map { it.packageName } + toSyncVersionPackages)
                .toSet()
                .associateWith { (presenceOf(it) as? Presence.Present)?.info }

        val parkedCleanups = mutableListOf<ParkedCleanup>()
        confirmedDeletes.forEach {
            parkedCleanups += ParkedCleanup(it.packageName, it.pendingInstallFilePath, deleteRow = true, reason = "uninstalled app")
        }
        confirmedStaleDeletes.forEach {
            parkedCleanups +=
                ParkedCleanup(it.packageName, it.pendingInstallFilePath, deleteRow = true, reason = "stale pending install (>24h)")
        }

        // Reconcile pending installs outside the Room immediateTransaction write lock so byte
        // probing never stalls concurrent writers.
        uniqueReconcilePending.forEach { app ->
            reconcilePendingOutsideLock(app, systemInfoByPackage[app.packageName], now, parkedCleanups)
        }

        installedAppsRepository.executeInTransaction {
            toMigrate.forEach { (packageName, result) -> migrateFreshRow(packageName, result) }
            toSyncVersionPackages.forEach { packageName ->
                val fresh = installedAppsRepository.getAppByPackage(packageName) ?: return@forEach
                syncVersion(fresh, systemInfoByPackage[packageName])
            }
        }

        val droppedRows = executeParkedCleanups(parkedCleanups)
        logger.info(
            "Sync completed: $droppedRows rows dropped " +
                "(${confirmedDeletes.size} uninstalled + ${confirmedStaleDeletes.size} stale pending " +
                "candidates), ${uniqueReconcilePending.size} pending reconciled, ${toMigrate.size} migrated, " +
                "${toSyncVersionPackages.size} version-checked",
        )
    }

    private suspend fun reconcilePendingOutsideLock(
        app: InstalledApp,
        systemInfo: SystemPackageInfo?,
        now: Long,
        parkedCleanups: MutableList<ParkedCleanup>,
    ) {
        try {
            val port = installSettlementPort
            if (port != null) {
                val _ = port.reconcile(app.packageName, systemInfo)
                return
            }
            reconcileWithoutCoordinator(app, systemInfo, now, parkedCleanups)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error("Failed to reconcile pending ${app.packageName}: ${e.message}")
        }
    }

    // Pure domain fallback used only by unit tests that instantiate SyncInstalledAppsUseCase
    // without InstallSettlementCoordinator; production DI always supplies InstallSettlementPort.
    private suspend fun reconcileWithoutCoordinator(
        app: InstalledApp,
        systemInfo: SystemPackageInfo?,
        now: Long,
        parkedCleanups: MutableList<ParkedCleanup>,
    ) {
        if (!app.isPendingInstall && !app.hasPendingIdentity) {
            reconcileUnflaggedParkedFile(app, systemInfo, now, parkedCleanups)
            return
        }
        val verdict = evaluateWithoutDiskProbe(app, systemInfo, now)
        applyFallbackVerdict(app, systemInfo, verdict, parkedCleanups)
    }

    private fun reconcileUnflaggedParkedFile(
        app: InstalledApp,
        systemInfo: SystemPackageInfo?,
        now: Long,
        parkedCleanups: MutableList<ParkedCleanup>,
    ) {
        val path = app.pendingInstallFilePath?.takeIf { it.isNotBlank() } ?: return
        val shouldDiscard =
            app.boundAt != null ||
                evaluateWithoutDiskProbe(app, systemInfo, now).let { verdict ->
                    verdict !is InstallSettlementVerdict.StillWaiting &&
                        verdict !is InstallSettlementVerdict.NeedsByteProbe
                }
        if (shouldDiscard) {
            parkedCleanups += ParkedCleanup(app.packageName, path, deleteRow = false, reason = "stale parked file")
        }
    }

    private fun evaluateWithoutDiskProbe(
        app: InstalledApp,
        systemInfo: SystemPackageInfo?,
        now: Long,
    ): InstallSettlementVerdict {
        val baseObservation = systemInfo?.toSettlementObservation()
        val first =
            InstallSettlementJudge.evaluate(
                baseline = app.toInstalledBaseline(),
                target = app.toPendingTarget(),
                observation = baseObservation,
                nowMs = now,
                timeoutMs = PENDING_INSTALL_TIMEOUT_MS,
                snapshotTag = app.latestVersion,
            )
        return if (first is InstallSettlementVerdict.NeedsByteProbe && baseObservation != null) {
            val noDiskProbe = SettlementByteProbe(parkedFileExists = !app.pendingInstallFilePath.isNullOrBlank())
            InstallSettlementJudge.evaluate(
                baseline = app.toInstalledBaseline(),
                target = app.toPendingTarget(),
                observation = baseObservation.copy(byteProbe = noDiskProbe),
                nowMs = now,
                timeoutMs = PENDING_INSTALL_TIMEOUT_MS,
                snapshotTag = app.latestVersion,
            )
        } else {
            first
        }
    }

    private suspend fun applyFallbackVerdict(
        app: InstalledApp,
        systemInfo: SystemPackageInfo?,
        verdict: InstallSettlementVerdict,
        parkedCleanups: MutableList<ParkedCleanup>,
    ) {
        when (verdict) {
            is InstallSettlementVerdict.Landed -> {
                installedAppsRepository.settleInstallFromEvent(
                    packageName = app.packageName,
                    tag = verdict.resolvedTag,
                    versionName = verdict.versionName,
                    versionCode = verdict.versionCode,
                    at = verdict.settledAtMs,
                    provenDigest = verdict.provenDigest,
                )
                queueParkedCleanupIfPresent(app, "resolved pending install", parkedCleanups)
            }

            is InstallSettlementVerdict.SupersededByExternal -> {
                if (systemInfo != null) {
                    val fresh = installedAppsRepository.getAppByPackage(app.packageName) ?: app
                    val needsRowWrite =
                        fresh.deviceChangeAgainst(systemInfo) != DeviceChange.NONE ||
                            fresh.hasInstallProvenance ||
                            verdict.observedInstalledDigest != null
                    if (needsRowWrite) {
                        installedAppsRepository.updateApp(
                            fresh.observeExternalInstall(
                                versionName = systemInfo.versionName,
                                versionCode = systemInfo.versionCode,
                                signingFingerprint = systemInfo.signingFingerprint,
                                installedAt = systemInfo.lastUpdateTime,
                                localOnlyDigest = verdict.observedInstalledDigest,
                            ),
                        )
                    }
                }
                queueParkedCleanupIfPresent(app, "superseded pending install", parkedCleanups)
            }

            is InstallSettlementVerdict.Abandoned -> {
                installedAppsRepository.updatePendingStatus(app.packageName, false)
                queueParkedCleanupIfPresent(app, "abandoned pending install", parkedCleanups)
            }

            InstallSettlementVerdict.StillWaiting,
            is InstallSettlementVerdict.NeedsByteProbe,
            -> {
                logger.info("Kept parked install awaiting confirmation: ${app.packageName}")
            }
        }
    }

    private fun queueParkedCleanupIfPresent(
        app: InstalledApp,
        reason: String,
        parkedCleanups: MutableList<ParkedCleanup>,
    ) {
        val path = app.pendingInstallFilePath?.takeIf { it.isNotBlank() } ?: return
        parkedCleanups += ParkedCleanup(app.packageName, path, deleteRow = false, reason = reason)
    }

    private suspend fun executeParkedCleanups(parkedCleanups: List<ParkedCleanup>): Int {
        var droppedRows = 0
        parkedCleanups.forEach { cleanup ->
            if (executeSingleParkedCleanup(cleanup)) droppedRows += 1
        }
        return droppedRows
    }

    private suspend fun executeSingleParkedCleanup(cleanup: ParkedCleanup): Boolean =
        try {
            val disposal = installedAppsRepository.discardParkedInstall(cleanup.packageName, cleanup.expectedPath)
            if (cleanup.deleteRow && disposal == ParkedInstallDisposal.Discarded) {
                installedAppsRepository.deleteInstalledApp(cleanup.packageName)
                logger.info("Removed ${cleanup.reason}: ${cleanup.packageName}")
                true
            } else {
                if (cleanup.deleteRow && disposal == ParkedInstallDisposal.Retained) {
                    logger.info(
                        "Kept ${cleanup.packageName}: something is still parked for it, " +
                            "so its row stays for the next sync",
                    )
                }
                false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error("Failed to clean up the parked install for ${cleanup.packageName}: ${e.message}")
            false
        }

    private fun guardUntrustworthyScan(
        appsInDb: List<InstalledApp>,
        installedPackageNames: Set<String>,
        deleteCandidates: MutableList<InstalledApp>,
        staleCandidates: MutableList<InstalledApp>,
    ) {
        val nonPendingCount = appsInDb.count { !it.isPendingInstall }
        val recognizedCount =
            appsInDb.count { !it.isPendingInstall && installedPackageNames.contains(it.packageName) }

        val scanUntrustworthy =
            installedPackageNames.size < MIN_PLAUSIBLE_SCAN_SIZE ||
                (nonPendingCount >= 1 && recognizedCount * 2 < nonPendingCount)
        if (scanUntrustworthy) {
            logger.error(
                "Installed-apps sync: package scan untrustworthy (recognised $recognizedCount of " +
                    "$nonPendingCount tracked, scanSize=${installedPackageNames.size}). Skipping " +
                    "${deleteCandidates.size} deletions + ${staleCandidates.size} stale-pending " +
                    "removals to avoid wiping the library (GH#748).",
            )
            deleteCandidates.clear()
            staleCandidates.clear()
        }
    }

    private suspend fun migrateFreshRow(
        packageName: String,
        migrationResult: MigrationResult,
    ) {
        try {
            val app = installedAppsRepository.getAppByPackage(packageName) ?: return
            installedAppsRepository.updateApp(
                app.withMigratedVersionInfo(
                    versionName = migrationResult.versionName,
                    versionCode = migrationResult.versionCode,
                ),
            )
            logger.info(
                "Migrated $packageName: ${migrationResult.source} " +
                    "(versionName=${migrationResult.versionName}, code=${migrationResult.versionCode})",
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error("Failed to migrate $packageName: ${e.message}")
        }
    }

    private suspend fun syncVersion(
        app: InstalledApp,
        systemInfo: SystemPackageInfo?,
    ) {
        try {
            val local = systemInfo ?: return
            val hasPending = app.isPendingInstall || app.hasPendingIdentity
            val binding = app.bindingStatusAgainst(local)
            val change = app.deviceChangeAgainst(local)
            val installedAfterBinding = !hasPending && app.isInstalledAfterBinding(local)

            if (shouldPreserveUnchangedBinding(local, binding, change, installedAfterBinding)) {
                if (!local.isArchived) {
                    installedAppsRepository.anchorUnboundRowIfNeeded(app, local, hasPending)
                }
                logger.debug("Binding intact and unchanged for ${app.packageName}; no write")
                return
            }

            if (binding is BindingStatus.Broken) {
                logger.warn(
                    "Install binding broken for ${app.packageName}: ${binding.reason} " +
                        "(DB v${app.installedVersionName}(${app.installedVersionCode}) vs " +
                        "System v${local.versionName}(${local.versionCode}))",
                )
            }

            if (installedAfterBinding || change != DeviceChange.NONE) {
                installedAppsRepository.applyObservedExternalChange(app, local, binding, change, logger)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error("Failed to sync version for ${app.packageName}: ${e.message}")
        }
    }

    private suspend fun presenceOf(packageName: String): Presence =
        try {
            val info = packageMonitor.getInstalledPackageInfo(packageName)
            if (info == null) Presence.Absent else Presence.Present(info)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("Package lookup failed for $packageName; treated as unknown: ${e.message}")
            Presence.Unknown
        }

    private sealed interface Presence {
        data object Absent : Presence

        data class Present(
            val info: SystemPackageInfo,
        ) : Presence

        data object Unknown : Presence
    }

    private suspend fun determineMigrationData(app: InstalledApp): MigrationResult =
        if (platform == Platform.ANDROID) {
            val systemInfo = (presenceOf(app.packageName) as? Presence.Present)?.info
            if (systemInfo != null) {
                MigrationResult(
                    versionName = systemInfo.versionName,
                    versionCode = systemInfo.versionCode,
                    source = "system package manager",
                )
            } else {
                MigrationResult(
                    versionName = app.installedVersion,
                    versionCode = 0L,
                    source = "fallback to release tag",
                )
            }
        } else {
            MigrationResult(
                versionName = app.installedVersion,
                versionCode = 0L,
                source = "desktop fallback to release tag",
            )
        }

    private data class MigrationResult(
        val versionName: String,
        val versionCode: Long,
        val source: String,
    )

    private data class ParkedCleanup(
        val packageName: String,
        val expectedPath: String?,
        val deleteRow: Boolean,
        val reason: String,
    )
}

private fun SystemPackageInfo.toSettlementObservation(): SystemObservation =
    SystemObservation(
        isInstalled = isInstalled,
        versionName = versionName,
        versionCode = versionCode,
        signingFingerprint = signingFingerprint,
        lastUpdateTimeMs = lastUpdateTime,
        isArchived = isArchived,
        isSplitApk = isSplitApk,
        apkSizeBytes = apkSizeBytes,
    )

private fun shouldPreserveUnchangedBinding(
    local: SystemPackageInfo,
    binding: BindingStatus,
    change: DeviceChange,
    installedAfterBinding: Boolean,
): Boolean =
    binding is BindingStatus.Intact &&
        change == DeviceChange.NONE &&
        (local.isArchived || !installedAfterBinding)

private suspend fun InstalledAppsRepository.anchorUnboundRowIfNeeded(
    app: InstalledApp,
    local: SystemPackageInfo,
    hasPending: Boolean,
) {
    val installedAt = local.lastUpdateTime ?: return
    if (!hasPending && app.boundAt == null && !app.hasInstallProvenance) {
        anchorInstallTimestampIfUnset(app.packageName, installedAt)
    }
}

private suspend fun InstalledAppsRepository.applyObservedExternalChange(
    app: InstalledApp,
    local: SystemPackageInfo,
    binding: BindingStatus,
    change: DeviceChange,
    logger: KomiStoreLogger,
) {
    val observed =
        app.observeExternalInstall(
            versionName = local.versionName,
            versionCode = local.versionCode,
            signingFingerprint = local.signingFingerprint,
            installedAt = local.lastUpdateTime,
        )
    updateApp(observed)
    val action =
        when (change) {
            DeviceChange.DOWNGRADE -> "downgrade"
            DeviceChange.SIGNER_CHANGE -> "signer change (stored=${app.signingFingerprint} now=${local.signingFingerprint})"
            DeviceChange.NONE -> "same-version external reinstall"
            DeviceChange.VERSION_CHANGE -> "external update"
        }
    logger.info(
        "Detected $action for ${app.packageName}: " +
            "DB v${app.installedVersionName}(${app.installedVersionCode}) -> " +
            "System v${local.versionName}(${local.versionCode}), " +
            "binding=${binding::class.simpleName}, updateAvailable=${observed.isUpdateAvailable}",
    )
}
