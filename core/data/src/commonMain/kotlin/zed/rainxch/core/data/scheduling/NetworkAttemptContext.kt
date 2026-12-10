package zed.rainxch.core.data.scheduling

import zed.rainxch.core.domain.scheduling.TaskDemand

data class NetworkAttemptContext(
    val operationId: String,
    val owner: String,
    val attemptId: String? = null,
    val parentOperationId: String? = null,
    val demand: TaskDemand = TaskDemand.NormalProgress,
    val userInitiated: Boolean = false,
    val hasNextHop: Boolean = false,
) {
    val isComplete: Boolean
        get() = operationId.isNotBlank() && owner.isNotBlank()
}
