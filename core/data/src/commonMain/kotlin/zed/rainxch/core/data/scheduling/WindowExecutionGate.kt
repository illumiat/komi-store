package zed.rainxch.core.data.scheduling

import zed.rainxch.core.domain.scheduling.TaskDemand

// Single-entry sequential candidate selector backing UpdateTasksImpl's pump. Selects the highest
// demand ready entry while skipping entries still deferred or waiting on an unchanged signal epoch.
internal class WindowExecutionGate<T>(
    private val capacity: Int,
) {
    private val queue = mutableListOf<Entry<T>>()
    private var activeCount = 0
    private var nextSequence = 0L

    val active: Int get() = activeCount
    val pendingSize: Int get() = queue.size

    fun enqueue(
        item: T,
        demandProvider: () -> TaskDemand,
        readyAtMonotonicMs: Long? = null,
        blockedSignalEpoch: Long? = null,
    ) {
        if (queue.any { it.item === item }) return
        queue.add(
            Entry(
                item = item,
                sequence = nextSequence++,
                demandProvider = demandProvider,
                readyAtMonotonicMs = readyAtMonotonicMs,
                blockedSignalEpoch = blockedSignalEpoch,
            ),
        )
    }

    fun remove(item: T): Boolean = queue.removeAll { it.item === item }

    fun clearBlockedEpoch() {
        for (entry in queue) {
            entry.blockedSignalEpoch = null
        }
    }

    fun markTimeReady(item: T) {
        queue.firstOrNull { it.item === item }?.readyAtMonotonicMs = null
    }

    fun pollNextReady(
        nowMonotonicMs: Long,
        currentSignalEpoch: Long,
    ): T? {
        val chosen =
            if (activeCount >= capacity || queue.isEmpty()) {
                null
            } else {
                queue
                    .asSequence()
                    .filter { entry ->
                        val timeReady = entry.readyAtMonotonicMs == null || nowMonotonicMs >= entry.readyAtMonotonicMs!!
                        val signalReady = entry.blockedSignalEpoch == null || entry.blockedSignalEpoch!! < currentSignalEpoch
                        timeReady && signalReady
                    }.sortedWith(
                        compareByDescending<Entry<T>> { it.demandProvider().priority }
                            .thenBy { it.sequence },
                    ).firstOrNull()
            }
        return chosen
            ?.also {
                queue.remove(it)
                activeCount += 1
            }?.item
    }

    fun firstStalledCandidate(nowMonotonicMs: Long): T? {
        if (activeCount > 0 || queue.isEmpty()) return null
        return queue
            .firstOrNull { entry ->
                entry.readyAtMonotonicMs == null || nowMonotonicMs >= entry.readyAtMonotonicMs!!
            }?.item
    }

    fun releaseActive() {
        activeCount = maxOf(0, activeCount - 1)
    }

    private class Entry<T>(
        val item: T,
        val sequence: Long,
        val demandProvider: () -> TaskDemand,
        var readyAtMonotonicMs: Long?,
        var blockedSignalEpoch: Long?,
    )
}
