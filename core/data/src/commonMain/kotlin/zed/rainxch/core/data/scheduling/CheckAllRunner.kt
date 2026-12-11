package zed.rainxch.core.data.scheduling

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import zed.rainxch.core.domain.diagnostics.DiagnosticReporter
import zed.rainxch.core.domain.diagnostics.DiagnosticSeverity
import zed.rainxch.core.domain.model.update.UpdateCheckResult
import zed.rainxch.core.domain.scheduling.FailureCode
import zed.rainxch.core.domain.scheduling.PackageCheckResult
import zed.rainxch.core.domain.scheduling.TaskFailure
import zed.rainxch.core.domain.scheduling.TaskHandle
import zed.rainxch.core.domain.scheduling.TaskOutcome
import zed.rainxch.core.domain.scheduling.TaskStage
import zed.rainxch.core.domain.scheduling.UpdateSummary

// Runs a single checkAll round over a cross-sourceHost interleaved bounded active window,
// reconciling mid-flight Join deltas, enforcing the 45s zero-progress watchdog, and immediately
// calling detachWait() on all active children upon cancellation so shared checks stay undisturbed.
internal class CheckAllRunner(
    private val inFlightCap: Int,
    private val zeroProgressTimeoutMs: Long,
    private val enabledPackages: suspend () -> List<PackageTarget>,
    private val reporter: DiagnosticReporter,
) {
    @Suppress("ReturnCount")
    suspend fun run(
        operationId: String,
        isStopRequested: () -> Boolean,
        refreshPackagesSignal: Channel<Unit>,
        onStageChange: (TaskStage) -> Unit,
        registerChild: suspend (String) -> TaskHandle<UpdateCheckResult>,
    ): TaskOutcome<UpdateSummary> {
        val ctx = RunContext(operationId, isStopRequested, refreshPackagesSignal, onStageChange, registerChild)
        val state = RunState(currentCoroutineContext()[Job])
        try {
            state.enqueueDelta(enabledPackages())
            if (state.scheduledPackages.isEmpty()) return TaskOutcome.Completed(UpdateSummary(emptyList()))
            ctx.onStageChange(TaskStage.Running(0, state.scheduledPackages.size))
            refillWindow(state, ctx)
            armWatchdog(state)

            driveSelectLoop(state, ctx)?.let { return it }

            val ordered = state.scheduledPackages.mapNotNull { state.resultsByPackage[it] }
            return TaskOutcome.Completed(UpdateSummary(ordered))
        } finally {
            state.closeAndDetach()
        }
    }

    @Suppress("ReturnCount")
    private suspend fun driveSelectLoop(
        state: RunState,
        ctx: RunContext,
    ): TaskOutcome<UpdateSummary>? {
        while (true) {
            if (ctx.isStopRequested()) return TaskOutcome.Cancelled
            drainRefreshSignals(state, ctx)
            if (state.activeHandles.isEmpty()) {
                if (state.pendingTargets.isEmpty()) return null
                refillWindow(state, ctx)
                if (state.activeHandles.isEmpty()) return null
            }
            if (state.watchdogJob?.isActive != true) armWatchdog(state)

            val event =
                select<LoopEvent> {
                    state.completedEvents.onReceive { LoopEvent.PackageDone(it) }
                    ctx.refreshPackagesSignal.onReceive { LoopEvent.RefreshPackages }
                    state.watchdogExpired.onReceive { LoopEvent.WatchdogExpired }
                }
            handleLoopEvent(event, state, ctx)?.let { return it }
        }
    }

    private suspend fun handleLoopEvent(
        event: LoopEvent,
        state: RunState,
        ctx: RunContext,
    ): TaskOutcome<UpdateSummary>? =
        when (event) {
            is LoopEvent.PackageDone -> {
                state.recordCompletion(event.result)
                ctx.onStageChange(TaskStage.Running(state.resultsByPackage.size, state.scheduledPackages.size))
                refillWindow(state, ctx)
                if (state.activeHandles.isNotEmpty()) {
                    armWatchdog(state)
                } else {
                    state.watchdogJob?.cancel()
                    state.watchdogJob = null
                }
                null
            }

            LoopEvent.RefreshPackages -> {
                state.enqueueDelta(enabledPackages())
                ctx.onStageChange(TaskStage.Running(state.resultsByPackage.size, state.scheduledPackages.size))
                refillWindow(state, ctx)
                null
            }

            LoopEvent.WatchdogExpired -> {
                UpdateTasksDiagnostics.reportFallback(
                    reporter = reporter,
                    fallbackKind = "ZeroProgressWatchdog",
                    severity = DiagnosticSeverity.WARN,
                    taskKey = CHECK_ALL_TASK_KEY,
                    operationId = ctx.operationId,
                    detailCode = FailureCode.ResourceStuck.wireName,
                    outcome = "failed",
                    stage = "running",
                    extraData =
                        mapOf(
                            "completed" to state.resultsByPackage.size.toString(),
                            "total" to state.scheduledPackages.size.toString(),
                            "timeoutMs" to zeroProgressTimeoutMs.toString(),
                        ),
                )
                TaskOutcome.Failed(TaskFailure(FailureCode.ResourceStuck, detail = "zeroProgressWatchdog"))
            }
        }

    private suspend fun drainRefreshSignals(
        state: RunState,
        ctx: RunContext,
    ) {
        while (ctx.refreshPackagesSignal.tryReceive().isSuccess) {
            state.enqueueDelta(enabledPackages())
            ctx.onStageChange(TaskStage.Running(state.resultsByPackage.size, state.scheduledPackages.size))
            refillWindow(state, ctx)
        }
    }

    private suspend fun refillWindow(
        state: RunState,
        ctx: RunContext,
    ) {
        while (state.activeHandles.size < inFlightCap && state.pendingTargets.isNotEmpty()) {
            if (ctx.isStopRequested()) return
            val target = state.pendingTargets.removeFirst()
            val handle = ctx.registerChild(target.packageName)
            state.activeHandles[target.packageName] = handle
            state.watcherJobs[target.packageName] =
                state.childrenScope.launch {
                    val outcome = handle.await()
                    state.completedEvents.trySend(PackageCheckResult(target.packageName, outcome))
                }
        }
    }

    private fun armWatchdog(state: RunState) {
        state.watchdogJob?.cancel()
        state.watchdogJob =
            state.childrenScope.launch {
                delay(zeroProgressTimeoutMs)
                state.watchdogExpired.trySend(Unit)
            }
    }

    private class RunContext(
        val operationId: String,
        val isStopRequested: () -> Boolean,
        val refreshPackagesSignal: Channel<Unit>,
        val onStageChange: (TaskStage) -> Unit,
        val registerChild: suspend (String) -> TaskHandle<UpdateCheckResult>,
    )

    private sealed interface LoopEvent {
        data class PackageDone(
            val result: PackageCheckResult,
        ) : LoopEvent

        data object RefreshPackages : LoopEvent

        data object WatchdogExpired : LoopEvent
    }

    private class RunState(
        parentJob: Job?,
    ) {
        val scheduledPackages = LinkedHashSet<String>()
        val pendingTargets = ArrayDeque<PackageTarget>()
        val activeHandles = LinkedHashMap<String, TaskHandle<UpdateCheckResult>>()
        val watcherJobs = LinkedHashMap<String, Job>()
        val resultsByPackage = LinkedHashMap<String, PackageCheckResult>()
        val completedEvents = Channel<PackageCheckResult>(Channel.UNLIMITED)
        val watchdogExpired = Channel<Unit>(Channel.CONFLATED)
        private val childrenSupervisor = SupervisorJob(parentJob)
        val childrenScope = CoroutineScope(childrenSupervisor)
        var watchdogJob: Job? = null

        fun enqueueDelta(targets: List<PackageTarget>) {
            val newTargets = targets.filter { it.packageName !in scheduledPackages }
            for (target in interleaveBySourceHost(newTargets)) {
                scheduledPackages.add(target.packageName)
                pendingTargets.addLast(target)
            }
        }

        fun recordCompletion(result: PackageCheckResult) {
            activeHandles.remove(result.packageName)
            watcherJobs.remove(result.packageName)
            resultsByPackage[result.packageName] = result
        }

        fun closeAndDetach() {
            watchdogJob?.cancel()
            for (handle in activeHandles.values) handle.detachWait()
            for (job in watcherJobs.values) job.cancel()
            childrenSupervisor.cancel()
            completedEvents.close()
            watchdogExpired.close()
        }
    }

    private companion object {
        const val CHECK_ALL_TASK_KEY = "update-check-all"
    }
}
