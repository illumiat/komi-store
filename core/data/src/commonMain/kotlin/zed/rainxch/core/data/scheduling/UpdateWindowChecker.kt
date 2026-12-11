package zed.rainxch.core.data.scheduling

import zed.rainxch.core.domain.model.update.UpdateCheckResult
import zed.rainxch.core.domain.scheduling.TaskDemand
import zed.rainxch.core.domain.scheduling.TaskFailure

internal data class WindowCheckRequest(
    val packageName: String,
    val operationId: String,
    val parentOperationId: String? = null,
    val hopIndex: Int = 0,
    val demand: TaskDemand = TaskDemand.NormalProgress,
    val userInitiated: Boolean = false,
    val onHostSelected: (String) -> Unit = {},
)

internal fun interface UpdateWindowChecker {
    suspend fun check(request: WindowCheckRequest): WindowCheckOutcome
}

internal sealed interface WindowCheckOutcome {
    data class Completed(
        val result: UpdateCheckResult,
    ) : WindowCheckOutcome

    data object PackageNotTracked : WindowCheckOutcome

    data object CheckDisabled : WindowCheckOutcome

    data class AdvanceHop(
        val nextHopIndex: Int,
        val host: String? = null,
    ) : WindowCheckOutcome

    data class DeferUntil(
        val monotonicAtMs: Long,
        val reason: String,
    ) : WindowCheckOutcome

    data class WaitSignal(
        val bucketId: String,
        val reason: String,
    ) : WindowCheckOutcome

    data class Failed(
        val failure: TaskFailure,
    ) : WindowCheckOutcome
}
