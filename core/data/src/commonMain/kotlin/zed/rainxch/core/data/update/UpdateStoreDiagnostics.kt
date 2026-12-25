package zed.rainxch.core.data.update

import zed.rainxch.core.data.local.db.entities.InstalledAppEntity
import zed.rainxch.core.domain.diagnostics.DbWriteOutcome
import zed.rainxch.core.domain.diagnostics.DiagnosticReporter
import zed.rainxch.core.domain.diagnostics.DiagnosticSeverity
import zed.rainxch.core.domain.diagnostics.UpdateApplyOutcome
import zed.rainxch.core.domain.model.account.github.GithubAsset
import zed.rainxch.core.domain.model.account.github.GithubRelease
import zed.rainxch.core.domain.model.update.UpdateAvailability
import zed.rainxch.core.domain.model.update.UpdateCheckResult
import zed.rainxch.core.domain.model.update.UpdateReason
import zed.rainxch.core.domain.update.UpdateAdvisory
import zed.rainxch.core.domain.utils.VersionMath
import kotlin.random.Random

internal object UpdateStoreDiagnostics {
    data class DirectMutationResult(
        val applied: Boolean,
        val affectedRows: Long = if (applied) 1L else 0L,
        val updateFlagBefore: Boolean? = null,
        val updateFlagAfter: Boolean? = null,
        val fenceAdvanced: Boolean = applied,
    )
}

internal typealias DirectMutationResult = UpdateStoreDiagnostics.DirectMutationResult

internal fun newUpdateStoreOperationId(): String = Random.nextLong().toHexString()

@Suppress("LongParameterList")
internal fun DiagnosticReporter.reportCommitWrite(
    operationId: String,
    attemptId: String,
    stage: String,
    writeKind: String,
    commitStatus: String,
    reasonCode: String?,
    applied: Boolean,
    severity: DiagnosticSeverity,
    updateFlagBefore: Boolean?,
    updateFlagAfter: Boolean?,
    fenceAdvanced: Boolean,
) {
    report(
        DbWriteOutcome(
            outcome =
                when {
                    severity == DiagnosticSeverity.ERROR -> "failed"
                    applied -> "committed"
                    else -> "noWrite"
                },
            severity = severity,
            writeKind = writeKind,
            commitStatus = commitStatus,
            operationId = operationId,
            reasonCode = reasonCode,
            affectedRows = if (applied) 1L else 0L,
            updateFlagBefore = updateFlagBefore,
            updateFlagAfter = updateFlagAfter,
            fenceAdvanced = fenceAdvanced,
            stage = stage,
            attemptId = attemptId,
        ),
    )
    report(
        UpdateApplyOutcome(
            outcome =
                when {
                    severity == DiagnosticSeverity.ERROR -> "failed"
                    applied -> "applied"
                    commitStatus == "casMiss" -> "superseded"
                    else -> "notApplied"
                },
            severity = severity,
            applyKind = writeKind,
            writeStatus = commitStatus,
            operationId = operationId,
            stage = stage,
            attemptId = attemptId,
            reasonCode = reasonCode,
        ),
    )
}

@Suppress("LongParameterList")
internal fun DiagnosticReporter.reportDirectMutation(
    writeKind: String,
    stage: String,
    result: DirectMutationResult,
    emitApplyOutcome: Boolean = false,
    operationId: String = newUpdateStoreOperationId(),
) {
    val commitStatus = if (result.applied) "committed" else "noWrite"
    report(
        DbWriteOutcome(
            outcome = commitStatus,
            severity = DiagnosticSeverity.INFO,
            writeKind = writeKind,
            commitStatus = commitStatus,
            operationId = operationId,
            affectedRows = result.affectedRows,
            updateFlagBefore = result.updateFlagBefore,
            updateFlagAfter = result.updateFlagAfter,
            fenceAdvanced = result.fenceAdvanced,
            stage = stage,
        ),
    )
    if (emitApplyOutcome) {
        report(
            UpdateApplyOutcome(
                outcome = if (result.applied) "applied" else "notApplied",
                severity = DiagnosticSeverity.INFO,
                applyKind = writeKind,
                writeStatus = commitStatus,
                operationId = operationId,
                stage = stage,
            ),
        )
    }
}

internal fun resolvedUpdateFlagAfter(
    write: UpdateWrite,
    before: Boolean,
    applied: Boolean,
): Boolean? =
    if (!applied) {
        null
    } else {
        when (write) {
            is UpdateWrite.Known -> write.isUpdateAvailable
            is UpdateWrite.Unverified -> before
            is UpdateWrite.Unmatched -> false
        }
    }

internal fun resolveRewrittenMetadata(
    current: InstalledAppEntity,
    next: InstalledAppEntity,
    explicitAdvisory: UpdateAdvisory?,
    clearMetadata: Boolean,
): String? =
    when {
        explicitAdvisory != null -> {
            val availability =
                if (next.isUpdateAvailable) {
                    UpdateAvailability.UpdateAvailable
                } else {
                    UpdateAvailability.UpToDate
                }
            UpdateCheckMetadataCodec.encode(
                UpdateCheckResult(
                    availability = availability,
                    reason = UpdateReason.UP_TO_DATE,
                    advisory = explicitAdvisory,
                ),
                current.updateCheckMetadataJson,
            )
        }

        clearMetadata -> {
            null
        }

        next.updateCheckMetadataJson != null -> {
            next.updateCheckMetadataJson
        }

        identityAndUpdateStatusUnchanged(current, next) -> {
            current.updateCheckMetadataJson
        }

        else -> {
            null
        }
    }

internal fun identityAndUpdateStatusUnchanged(
    current: InstalledAppEntity,
    next: InstalledAppEntity,
): Boolean =
    current.isUpdateAvailable == next.isUpdateAvailable &&
        current.installedVersion == next.installedVersion &&
        current.installedVersionCode == next.installedVersionCode &&
        current.installedAssetDigest == next.installedAssetDigest &&
        current.boundAt == next.boundAt &&
        current.signingFingerprint == next.signingFingerprint

internal fun resolveLatestVersionCode(
    app: InstalledAppEntity,
    matchedRelease: GithubRelease,
    matchedAsset: GithubAsset,
    canonicalMatchedDigest: String?,
): Long? {
    val assetChanged =
        VersionMath.assetBuildChanged(
            matchedReleaseId = matchedRelease.id,
            matchedAssetId = matchedAsset.id,
            matchedDigest = canonicalMatchedDigest,
            matchedSize = matchedAsset.size,
            storedReleaseId = app.latestReleaseId,
            storedAssetId = app.latestAssetId,
            storedDigest = app.latestAssetDigest,
            storedSize = app.latestAssetSize,
        )
    return if (matchedRelease.tagName == app.latestVersion && !assetChanged) app.latestVersionCode else null
}

internal fun resolveEffectivePublishedAt(
    release: GithubRelease,
    asset: GithubAsset,
): String =
    VersionMath.resolveEffectivePublishedAt(
        tagName = release.tagName,
        releasePublishedAt = release.publishedAt,
        assetUpdatedAt = asset.updatedAt,
        assetCreatedAt = asset.createdAt,
    ) ?: release.publishedAt

internal fun hasNoStoredIdentity(
    app: InstalledAppEntity,
    storedInstalledDigest: String?,
): Boolean = app.installedAssetId == null && storedInstalledDigest == null && app.installedReleaseId == null
