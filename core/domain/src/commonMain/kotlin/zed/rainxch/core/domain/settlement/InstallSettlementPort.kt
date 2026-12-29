package zed.rainxch.core.domain.settlement

import zed.rainxch.core.domain.model.installation.SystemPackageInfo

interface InstallSettlementPort {
    suspend fun reconcile(
        packageName: String,
        systemInfo: SystemPackageInfo? = null,
        expireStaleHandoff: Boolean = true,
    ): ReconcileOutcome

    suspend fun reconcileExternalPackageChange(
        packageName: String,
        preReadSystemInfo: SystemPackageInfo? = null,
    ): ExternalChangeReconcileOutcome
}
