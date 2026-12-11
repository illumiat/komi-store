package zed.rainxch.core.data.scheduling

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import zed.rainxch.core.data.network.BackgroundRequest
import zed.rainxch.core.data.repository.NoopLogger
import zed.rainxch.core.domain.diagnostics.DiagnosticSeverity
import zed.rainxch.core.domain.model.update.UpdateAvailability
import zed.rainxch.core.domain.model.update.UpdateCheckResult
import zed.rainxch.core.domain.model.update.UpdateReason
import zed.rainxch.core.domain.scheduling.FailureCode
import zed.rainxch.core.domain.scheduling.SchedulingFallbackEvent
import zed.rainxch.core.domain.scheduling.TaskDemand
import zed.rainxch.core.domain.scheduling.TaskFailure
import zed.rainxch.core.domain.scheduling.TaskOutcome
import zed.rainxch.core.domain.scheduling.TaskStage
import zed.rainxch.core.domain.scheduling.UpdateSummary
import zed.rainxch.core.domain.scheduling.UpdateTaskOutcomeEvent
import zed.rainxch.core.domain.scheduling.UpdateTaskStopEvent
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdateTasksTest {
    @Test
    fun two_callers_for_the_same_package_share_one_execution() =
        withTasks { scope ->
            val release = CompletableDeferred<Unit>()
            val checker =
                RecordingChecker { req ->
                    release.await()
                    completed()
                }
            val tasks = newTasks(scope, checker, listOf(PackageTarget(PKG_A)))

            val first = tasks.checkWindow(PKG_A)
            val second = tasks.checkWindow(PKG_A)
            release.complete(Unit)

            assertTrue(first.await() is TaskOutcome.Completed)
            assertTrue(second.await() is TaskOutcome.Completed)
            assertEquals(listOf(PKG_A), checker.calls)
        }

    @Test
    fun cancelling_one_waiter_keeps_the_shared_run_alive() =
        withTasks { scope ->
            val release = CompletableDeferred<Unit>()
            val checker =
                RecordingChecker { req ->
                    release.await()
                    completed()
                }
            val tasks = newTasks(scope, checker, listOf(PackageTarget(PKG_A)))

            val first = tasks.checkWindow(PKG_A)
            val second = tasks.checkWindow(PKG_A)
            val firstWait = scope.launch { first.await() }
            delay(40)
            firstWait.cancelAndJoin()

            release.complete(Unit)

            assertTrue(second.await() is TaskOutcome.Completed)
            assertEquals(listOf(PKG_A), checker.calls)
        }

    @Test
    fun foreground_join_escalates_queued_stage() =
        withTasks { scope ->
            val releaseA = CompletableDeferred<Unit>()
            val aStarted = CompletableDeferred<Unit>()
            val checker =
                RecordingChecker { req ->
                    if (req.packageName == PKG_A) {
                        aStarted.complete(Unit)
                        releaseA.await()
                    }
                    completed()
                }
            val tasks = newTasks(scope, checker, listOf(PackageTarget(PKG_A), PackageTarget(PKG_B), PackageTarget(PKG_C)), inFlightCap = 1)

            val a = tasks.checkWindow(PKG_A, TaskDemand.NormalProgress)
            aStarted.await()
            val c = tasks.checkWindow(PKG_C, TaskDemand.NormalProgress)
            val b = tasks.checkWindow(PKG_B, TaskDemand.NormalProgress)
            val bForeground = tasks.checkWindow(PKG_B, TaskDemand.ForegroundNeeded)
            delay(50)
            releaseA.complete(Unit)

            a.await()
            b.await()
            bForeground.await()
            c.await()
            assertEquals(listOf(PKG_A, PKG_B, PKG_C), checker.calls)
        }

    @Test
    fun detaching_foreground_join_restores_remaining_demand_order() =
        withTasks { scope ->
            val releaseA = CompletableDeferred<Unit>()
            val aStarted = CompletableDeferred<Unit>()
            val checker =
                RecordingChecker { req ->
                    if (req.packageName == PKG_A) {
                        aStarted.complete(Unit)
                        releaseA.await()
                    }
                    completed()
                }
            val tasks = newTasks(scope, checker, listOf(PackageTarget(PKG_A), PackageTarget(PKG_B), PackageTarget(PKG_C)), inFlightCap = 1)

            val a = tasks.checkWindow(PKG_A, TaskDemand.NormalProgress)
            aStarted.await()
            val c = tasks.checkWindow(PKG_C, TaskDemand.NormalProgress)
            val b = tasks.checkWindow(PKG_B, TaskDemand.NormalProgress)
            val bFg = tasks.checkWindow(PKG_B, TaskDemand.ForegroundNeeded)
            delay(40)
            bFg.detachWait()
            releaseA.complete(Unit)

            a.await()
            b.await()
            c.await()
            assertEquals(listOf(PKG_A, PKG_C, PKG_B), checker.calls)
        }

    @Test
    fun background_demand_preserves_background_request_coroutine_context_while_foreground_does_not() =
        withTasks { scope ->
            val seenBackground = Collections.synchronizedMap(mutableMapOf<String, Boolean>())
            val checker =
                RecordingChecker { req ->
                    seenBackground[req.packageName] = currentCoroutineContext()[BackgroundRequest] != null
                    completed()
                }
            val tasks = newTasks(scope, checker, listOf(PackageTarget(PKG_A), PackageTarget(PKG_B)))

            tasks.checkWindow(PKG_A, TaskDemand.NormalProgress).await()
            tasks.checkWindow(PKG_B, TaskDemand.ForegroundNeeded).await()

            assertEquals(true, seenBackground[PKG_A])
            assertEquals(false, seenBackground[PKG_B])
        }

    @Test
    fun queued_cancel_executes_zero_times_and_rapid_cancel_never_hangs() =
        withTasks { scope ->
            val releaseA = CompletableDeferred<Unit>()
            val aStarted = CompletableDeferred<Unit>()
            val checker =
                RecordingChecker { req ->
                    if (req.packageName == PKG_A) {
                        aStarted.complete(Unit)
                        releaseA.await()
                    }
                    completed()
                }
            val tasks = newTasks(scope, checker, listOf(PackageTarget(PKG_A), PackageTarget(PKG_B)), inFlightCap = 1)

            val a = tasks.checkWindow(PKG_A, TaskDemand.NormalProgress)
            aStarted.await()
            val b = tasks.checkWindow(PKG_B, TaskDemand.NormalProgress)
            tasks.cancelWindow(PKG_B)

            assertIs<TaskOutcome.Cancelled>(withTimeout(1_000L) { b.await() })
            assertFalse(checker.calls.contains(PKG_B))

            // Rapid submit + immediate cancel loop proves no CoroutineStart.LAZY cancellation hang.
            repeat(20) { idx ->
                val pkg = "rapid.$idx"
                val handle = tasks.checkWindow(pkg, TaskDemand.NormalProgress)
                tasks.cancelWindow(pkg)
                val outcome = withTimeout(1_000L) { handle.await() }
                assertTrue(outcome is TaskOutcome.Cancelled || outcome is TaskOutcome.Completed)
            }

            releaseA.complete(Unit)
            assertIs<TaskOutcome.Completed<*>>(a.await())
        }

    @Test
    fun stop_timeout_reports_warn_keeps_stopping_and_same_key_l1_l2_recheck_returns_resource_stuck() =
        withTasks { scope ->
            val reporter = RecordingDiagnosticReporter()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val checker =
                RecordingChecker {
                    started.complete(Unit)
                    withContext(NonCancellable) { release.await() }
                    completed()
                }
            val tasks =
                newTasks(
                    scope = scope,
                    checker = checker,
                    packages = listOf(PackageTarget(PKG_A)),
                    stopTimeoutMs = 60L,
                    zombieL1Ms = 40L,
                    zombieL2Ms = 60L,
                    reporter = reporter,
                )

            val stuckHandle = tasks.checkWindow(PKG_A)
            started.await()
            tasks.cancelWindow(PKG_A)
            delay(120)

            // Must stay Stopping (never fabricate Terminal) and report WARN StopTimedOut.
            assertEquals(TaskStage.Stopping, stuckHandle.stage.value)
            assertTrue(
                reporter.events
                    .filterIsInstance<SchedulingFallbackEvent>()
                    .any { it.fallbackKind == "StopTimedOut" && it.severity == DiagnosticSeverity.WARN },
            )
            assertTrue(
                reporter.events
                    .filterIsInstance<UpdateTaskStopEvent>()
                    .any { it.outcome == "stopWaitTimedOut" && it.severity == DiagnosticSeverity.WARN },
            )

            // New same-key request waits L1 + L2 without occupying a slot, then reports WARN ZombieResourceStuck -> ResourceStuck!
            val replacement = tasks.checkWindow(PKG_A)
            val repOutcome = withTimeout(2_000L) { replacement.await() }
            val failed = assertIs<TaskOutcome.Failed>(repOutcome)
            assertEquals(FailureCode.ResourceStuck, failed.error.code)
            assertTrue(
                reporter.events
                    .filterIsInstance<SchedulingFallbackEvent>()
                    .any { it.fallbackKind == "ZombieResourceStuck" && it.severity == DiagnosticSeverity.WARN },
            )

            // When the uncooperative task eventually finishes, it settles Cancelled cleanly.
            release.complete(Unit)
            assertIs<TaskOutcome.Cancelled>(withTimeout(1_000L) { stuckHandle.await() })
        }

    @Test
    fun pump_skips_deferred_or_blocked_candidate_and_slow_heartbeat_recovers_missed_wakeup() =
        withTasks { scope ->
            val clock = FakeMonotonicClock(initialMonotonicMs = 1_000L)
            val reporter = RecordingDiagnosticReporter()
            val aAttempts = AtomicInteger(0)
            val checker =
                RecordingChecker { req ->
                    if (req.packageName == PKG_A && aAttempts.incrementAndGet() == 1) {
                        WindowCheckOutcome.WaitSignal(bucketId = "host:a", reason = "host:a:1/1")
                    } else {
                        completed()
                    }
                }
            val tasks =
                newTasks(
                    scope = scope,
                    checker = checker,
                    packages = listOf(PackageTarget(PKG_A), PackageTarget(PKG_B)),
                    inFlightCap = 1,
                    slowHeartbeatMs = 80L,
                    clock = clock,
                    reporter = reporter,
                )

            val a = tasks.checkWindow(PKG_A, TaskDemand.NormalProgress)
            val b = tasks.checkWindow(PKG_B, TaskDemand.NormalProgress)

            // B must complete immediately while A is skipped on WaitSignal!
            assertIs<TaskOutcome.Completed<*>>(withTimeout(1_000L) { b.await() })
            // No gateway signal is fired (simulating a missed wakeup); slow heartbeat recovers A + reports WARN!
            assertIs<TaskOutcome.Completed<*>>(withTimeout(2_000L) { a.await() })
            assertEquals(listOf(PKG_A, PKG_B, PKG_A), checker.calls)
            assertTrue(
                reporter.events
                    .filterIsInstance<SchedulingFallbackEvent>()
                    .any { it.fallbackKind == "MissedWakeupRecovered" && it.severity == DiagnosticSeverity.WARN },
            )
        }

    @Test
    fun check_all_cancel_detaches_shared_single_package_immediately_without_waiting_for_it() =
        withTasks { scope ->
            val sharedStarted = CompletableDeferred<Unit>()
            val sharedRelease = CompletableDeferred<Unit>()
            val checker =
                RecordingChecker { req ->
                    if (req.packageName == PKG_A) {
                        sharedStarted.complete(Unit)
                        sharedRelease.await()
                    }
                    completed()
                }
            val tasks =
                newTasks(
                    scope = scope,
                    checker = checker,
                    packages = listOf(PackageTarget(PKG_A), PackageTarget(PKG_B)),
                )

            // Details screen starts a standalone check on PKG_A that stays blocked.
            val detailsHandle = tasks.checkWindow(PKG_A, TaskDemand.ForegroundNeeded)
            sharedStarted.await()

            // Library starts checkAll which joins PKG_A.
            val checkAllHandle = tasks.checkAll(TaskDemand.ForegroundNeeded, userInitiated = true)
            delay(40)

            // Cancel checkAll while PKG_A is STILL blocked: checkAll MUST immediately settle Cancelled!
            tasks.cancelAll()
            val allOutcome = withTimeout(500L) { checkAllHandle.await() }
            assertIs<TaskOutcome.Cancelled>(allOutcome)

            // Details' shared check on PKG_A MUST still be alive and complete once released!
            assertFalse(detailsHandle.stage.value is TaskStage.Terminal)
            sharedRelease.complete(Unit)
            assertIs<TaskOutcome.Completed<*>>(withTimeout(1_000L) { detailsHandle.await() })
            assertEquals(1, checker.calls.count { it == PKG_A })
        }

    @Test
    fun check_all_join_reconciles_mid_flight_added_packages_without_duplicates_and_never_stacks_second_round() =
        withTasks { scope ->
            val currentPackages = mutableListOf(PackageTarget(PKG_A))
            val firstStarted = CompletableDeferred<Unit>()
            val firstRelease = CompletableDeferred<Unit>()
            val checker =
                RecordingChecker { req ->
                    if (req.packageName == PKG_A) {
                        firstStarted.complete(Unit)
                        firstRelease.await()
                    }
                    completed()
                }
            val tasks =
                UpdateTasksImpl(
                    scope = scope,
                    checker = checker,
                    enabledPackages = { synchronized(currentPackages) { currentPackages.toList() } },
                    logger = NoopLogger,
                    monotonicClock = FakeMonotonicClock(),
                    deferJitterMs = { 0L },
                )

            val firstRun = tasks.checkAll(TaskDemand.NormalProgress, userInitiated = false)
            firstStarted.await()

            // New package installed mid-flight; second caller Joins checkAll -> delta PKG_B is reconciled!
            synchronized(currentPackages) { currentPackages += PackageTarget(PKG_B) }
            val joinedRun = tasks.checkAll(TaskDemand.ForegroundNeeded, userInitiated = true)
            delay(40)
            firstRelease.complete(Unit)

            val summary1 = assertIs<TaskOutcome.Completed<UpdateSummary>>(withTimeout(2_000L) { firstRun.await() }).value
            val summary2 = assertIs<TaskOutcome.Completed<UpdateSummary>>(withTimeout(2_000L) { joinedRun.await() }).value
            assertEquals(summary1, summary2)
            assertEquals(setOf(PKG_A, PKG_B), summary1.results.map { it.packageName }.toSet())
            assertEquals(1, checker.calls.count { it == PKG_A })
            assertEquals(1, checker.calls.count { it == PKG_B })
        }

    @Test
    fun check_all_cooldowns_start_strictly_after_terminal_and_reset_soft_state_clears_them() =
        withTasks { scope ->
            val clock = FakeMonotonicClock(initialMonotonicMs = 1_000L)
            var failAll = false
            val checker =
                RecordingChecker { req ->
                    // Simulate slow scan advancing the clock while running.
                    clock.advanceMs(10_000L)
                    if (failAll) {
                        WindowCheckOutcome.Failed(TaskFailure(FailureCode.NetworkUnreachable))
                    } else {
                        completed()
                    }
                }
            val tasks =
                newTasks(
                    scope = scope,
                    checker = checker,
                    packages = listOf(PackageTarget(PKG_A)),
                    clock = clock,
                )

            // Manual run starts at t=1_000 and ends at t=11_000 -> manual 4s cooldown ends at t=15_000.
            assertIs<TaskOutcome.Completed<*>>(tasks.checkAll(TaskDemand.ForegroundNeeded, userInitiated = true).await())
            clock.advanceMs(2_000L) // t=13_000 < 15_000
            val manualBlocked =
                assertIs<TaskOutcome.Failed>(
                    tasks.checkAll(TaskDemand.ForegroundNeeded, userInitiated = true).await(),
                )
            assertEquals(FailureCode.CooldownActive, manualBlocked.error.code)
            assertEquals(2_000L, manualBlocked.error.retryAfterMs)

            // Past 4s -> allowed; now fail all to trigger 3m automatic failure backoff!
            clock.advanceMs(2_000L) // t=15_000
            failAll = true
            val failedSummary =
                assertIs<TaskOutcome.Completed<UpdateSummary>>(
                    tasks.checkAll(TaskDemand.NormalProgress, userInitiated = false).await(),
                ).value
            assertEquals(0, failedSummary.completed)
            assertEquals(1, failedSummary.failed)

            // Auto check within 3m (180_000ms) is blocked.
            clock.advanceMs(60_000L)
            val autoBlocked =
                assertIs<TaskOutcome.Failed>(
                    tasks.checkAll(TaskDemand.NormalProgress, userInitiated = false).await(),
                )
            assertEquals(FailureCode.CooldownActive, autoBlocked.error.code)

            // resetSoftState clears cooldowns immediately.
            tasks.resetSoftState()
            failAll = false
            val afterReset = tasks.checkAll(TaskDemand.NormalProgress, userInitiated = false).await()
            assertIs<TaskOutcome.Completed<*>>(afterReset)
        }

    @Test
    fun zero_progress_watchdog_reports_warn_and_terminates_stalled_check_all() =
        withTasks { scope ->
            val reporter = RecordingDiagnosticReporter()
            val checker = RecordingChecker { awaitCancellation() }
            val tasks =
                newTasks(
                    scope = scope,
                    checker = checker,
                    packages = listOf(PackageTarget(PKG_A)),
                    zeroProgressTimeoutMs = 80L,
                    reporter = reporter,
                )

            val outcome = withTimeout(2_000L) { tasks.checkAll().await() }
            val failed = assertIs<TaskOutcome.Failed>(outcome)
            assertEquals(FailureCode.ResourceStuck, failed.error.code)
            assertTrue(
                reporter.events
                    .filterIsInstance<SchedulingFallbackEvent>()
                    .any { it.fallbackKind == "ZeroProgressWatchdog" && it.severity == DiagnosticSeverity.WARN },
            )
        }

    @Test
    fun check_all_propagates_parent_operation_id_to_child_windows_and_events() =
        withTasks { scope ->
            val reporter = RecordingDiagnosticReporter()
            val seenParents = Collections.synchronizedMap(mutableMapOf<String, String?>())
            val checker =
                RecordingChecker { req ->
                    seenParents[req.packageName] = req.parentOperationId
                    completed()
                }
            val tasks =
                newTasks(
                    scope = scope,
                    checker = checker,
                    packages = listOf(PackageTarget(PKG_A), PackageTarget(PKG_B)),
                    reporter = reporter,
                )

            assertIs<TaskOutcome.Completed<*>>(tasks.checkAll().await())

            val checkAllEvent =
                reporter.events
                    .filterIsInstance<UpdateTaskOutcomeEvent>()
                    .single { it.taskKey == "update-check-all" }
            assertNull(checkAllEvent.parentOperationId)
            val windowEvents =
                reporter.events
                    .filterIsInstance<UpdateTaskOutcomeEvent>()
                    .filter { it.taskKey.startsWith("update-window:") }
            assertEquals(2, windowEvents.size)
            for (event in windowEvents) {
                assertEquals(checkAllEvent.operationId, event.parentOperationId)
            }
            assertEquals(checkAllEvent.operationId, seenParents[PKG_A])
            assertEquals(checkAllEvent.operationId, seenParents[PKG_B])
            assertNotNull(checkAllEvent.operationId)
        }

    @Test
    fun zombie_exit_race_promotes_pending_atomically_so_third_caller_joins_without_duplicate_run() =
        withTasks { scope ->
            val firstStarted = CompletableDeferred<Unit>()
            val allowFirstExit = CompletableDeferred<Unit>()
            val secondStarted = CompletableDeferred<Unit>()
            val allowSecondFinish = CompletableDeferred<Unit>()
            val attemptCounter = AtomicInteger(0)

            val checker =
                RecordingChecker {
                    when (attemptCounter.incrementAndGet()) {
                        1 -> {
                            firstStarted.complete(Unit)
                            withContext(NonCancellable) { allowFirstExit.await() }
                            completed()
                        }

                        else -> {
                            secondStarted.complete(Unit)
                            allowSecondFinish.await()
                            completed(updateAvailable = true)
                        }
                    }
                }
            val tasks =
                newTasks(
                    scope = scope,
                    checker = checker,
                    packages = listOf(PackageTarget(PKG_A)),
                    stopTimeoutMs = 40L,
                    zombieL1Ms = 300L,
                    zombieL2Ms = 300L,
                )

            val first = tasks.checkWindow(PKG_A, TaskDemand.NormalProgress)
            firstStarted.await()
            tasks.cancelWindow(PKG_A)
            delay(20)

            // Replacement queues behind stopping op1.
            val second = tasks.checkWindow(PKG_A, TaskDemand.ForegroundNeeded)
            delay(20)

            // Release op1 and immediately race a 3rd caller on the same key: must Join replacement, never double-run.
            allowFirstExit.complete(Unit)
            val third = tasks.checkWindow(PKG_A, TaskDemand.ForegroundNeeded)

            withTimeout(1_000L) { secondStarted.await() }
            delay(40)
            allowSecondFinish.complete(Unit)

            val secondOut = assertIs<TaskOutcome.Completed<UpdateCheckResult>>(withTimeout(1_000L) { second.await() })
            val thirdOut = assertIs<TaskOutcome.Completed<UpdateCheckResult>>(withTimeout(1_000L) { third.await() })
            assertIs<TaskOutcome.Cancelled>(withTimeout(1_000L) { first.await() })
            assertEquals(secondOut.value, thirdOut.value)
            assertEquals(1, checker.maxRunning)
            assertEquals(2, checker.calls.count { it == PKG_A })
        }

    @Test
    fun hop_zero_stop_timeout_reports_zombie_plus_one_and_minus_one_on_real_gateway() =
        withTasks { scope ->
            val clock = FakeMonotonicClock(initialMonotonicMs = 1_000L)
            val reporter = RecordingDiagnosticReporter()
            val tracker = CredentialGenerationTracker(FakeTokenStore(), FakeHostTokenRepository())
            val cooldownSource = DefaultEgressCooldownSource(FakeRateLimitRepository(), tracker, clock)
            val realGateway =
                DefaultNetworkGateway(
                    cooldownSource = cooldownSource,
                    monotonicClock = clock,
                    reporter = reporter,
                    scope = scope,
                )

            val started = CompletableDeferred<Unit>()
            val releaseZombie = CompletableDeferred<Unit>()
            val checker =
                RecordingChecker { req ->
                    req.onHostSelected("codeberg.org")
                    started.complete(Unit)
                    withContext(NonCancellable) { releaseZombie.await() }
                    completed()
                }
            val tasks =
                newTasks(
                    scope = scope,
                    checker = checker,
                    packages = listOf(PackageTarget(PKG_A, sourceHost = "codeberg.org")),
                    stopTimeoutMs = 50L,
                    clock = clock,
                    reporter = reporter,
                    gateway = realGateway,
                )

            val handle = tasks.checkWindow(PKG_A, TaskDemand.ForegroundNeeded)
            started.await()
            tasks.cancelWindow(PKG_A)

            withTimeout(2_000L) {
                while (realGateway.channelSnapshot("codeberg.org").activeZombies != 1) delay(15)
            }
            assertEquals(1, realGateway.channelSnapshot("codeberg.org").activeZombies)
            assertTrue(
                reporter.events
                    .filterIsInstance<SchedulingFallbackEvent>()
                    .any { it.fallbackKind == "StopTimedOut" && it.host == "codeberg.org" },
            )

            releaseZombie.complete(Unit)
            assertIs<TaskOutcome.Cancelled>(withTimeout(2_000L) { handle.await() })
            withTimeout(2_000L) {
                while (realGateway.channelSnapshot("codeberg.org").activeZombies != 0) delay(15)
            }
            assertEquals(0, realGateway.channelSnapshot("codeberg.org").activeZombies)
        }

    @Test
    fun check_all_trailing_delta_package_is_protected_by_zero_progress_watchdog() =
        withTasks { scope ->
            val reporter = RecordingDiagnosticReporter()
            val currentPackages = mutableListOf(PackageTarget(PKG_A))
            val firstStarted = CompletableDeferred<Unit>()
            val allowFirstFinish = CompletableDeferred<Unit>()
            val checker =
                RecordingChecker { req ->
                    if (req.packageName == PKG_A) {
                        firstStarted.complete(Unit)
                        allowFirstFinish.await()
                        completed()
                    } else {
                        awaitCancellation()
                    }
                }
            val tasks =
                UpdateTasksImpl(
                    scope = scope,
                    checker = checker,
                    enabledPackages = { synchronized(currentPackages) { currentPackages.toList() } },
                    logger = NoopLogger,
                    monotonicClock = FakeMonotonicClock(),
                    reporter = reporter,
                    inFlightCap = 1,
                    zeroProgressTimeoutMs = 80L,
                    deferJitterMs = { 0L },
                )

            val firstRun = tasks.checkAll(TaskDemand.NormalProgress, userInitiated = false)
            firstStarted.await()
            synchronized(currentPackages) { currentPackages += PackageTarget(PKG_B) }
            val joinedRun = tasks.checkAll(TaskDemand.ForegroundNeeded, userInitiated = true)
            delay(20)
            // Release PKG_A so the trailing delta package PKG_B becomes the sole active tail under watchdog.
            allowFirstFinish.complete(Unit)

            val outcome = withTimeout(2_000L) { firstRun.await() }
            assertEquals(outcome, withTimeout(2_000L) { joinedRun.await() })
            val failed = assertIs<TaskOutcome.Failed>(outcome)
            assertEquals(FailureCode.ResourceStuck, failed.error.code)
            assertTrue(
                reporter.events
                    .filterIsInstance<SchedulingFallbackEvent>()
                    .any { it.fallbackKind == "ZeroProgressWatchdog" && it.severity == DiagnosticSeverity.WARN },
            )
        }

    private fun withTasks(block: suspend (CoroutineScope) -> Unit) =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                block(scope)
            } finally {
                scope.cancel()
            }
        }

    @Suppress("LongParameterList")
    private fun newTasks(
        scope: CoroutineScope,
        checker: UpdateWindowChecker,
        packages: List<PackageTarget>,
        inFlightCap: Int = 6,
        stopTimeoutMs: Long = 5_000L,
        zombieL1Ms: Long = 2_000L,
        zombieL2Ms: Long = 6_000L,
        slowHeartbeatMs: Long = 2_000L,
        zeroProgressTimeoutMs: Long = 45_000L,
        clock: MonotonicClock = FakeMonotonicClock(),
        reporter: RecordingDiagnosticReporter = RecordingDiagnosticReporter(),
        gateway: NetworkGateway? = null,
    ): UpdateTasksImpl =
        UpdateTasksImpl(
            scope = scope,
            checker = checker,
            enabledPackages = { packages },
            logger = NoopLogger,
            monotonicClock = clock,
            gateway = gateway,
            reporter = reporter,
            inFlightCap = inFlightCap,
            stopConfirmTimeoutMs = stopTimeoutMs,
            zombieL1WaitMs = zombieL1Ms,
            zombieL2WaitMs = zombieL2Ms,
            slowHeartbeatIntervalMs = slowHeartbeatMs,
            zeroProgressTimeoutMs = zeroProgressTimeoutMs,
            deferJitterMs = { 0L },
        )

    private fun completed(updateAvailable: Boolean = false): WindowCheckOutcome =
        WindowCheckOutcome.Completed(
            UpdateCheckResult(
                availability = if (updateAvailable) UpdateAvailability.UpdateAvailable else UpdateAvailability.UpToDate,
                reason = if (updateAvailable) UpdateReason.VERSION_ADVANCED else UpdateReason.UP_TO_DATE,
            ),
        )

    private class RecordingChecker(
        private val behavior: suspend (WindowCheckRequest) -> WindowCheckOutcome,
    ) : UpdateWindowChecker {
        private val mutex = Mutex()
        private val running = AtomicInteger(0)
        val calls = mutableListOf<String>()

        @Volatile
        var maxRunning: Int = 0

        override suspend fun check(request: WindowCheckRequest): WindowCheckOutcome {
            val concurrent = running.incrementAndGet()
            if (concurrent > maxRunning) maxRunning = concurrent
            mutex.withLock { calls += request.packageName }
            return try {
                behavior(request)
            } finally {
                running.decrementAndGet()
            }
        }
    }

    private companion object {
        const val PKG_A = "com.example.a"
        const val PKG_B = "com.example.b"
        const val PKG_C = "com.example.c"
    }
}
