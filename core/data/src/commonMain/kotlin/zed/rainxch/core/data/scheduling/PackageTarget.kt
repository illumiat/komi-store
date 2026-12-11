package zed.rainxch.core.data.scheduling

internal data class PackageTarget(
    val packageName: String,
    val sourceHost: String? = null,
) {
    val channelKey: String
        get() = sourceHost?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: DEFAULT_CHANNEL_KEY

    private companion object {
        const val DEFAULT_CHANNEL_KEY = "github"
    }
}

// Round-robin interleaves targets across sourceHost channels so a slow host never head-of-line blocks others.
internal fun interleaveBySourceHost(targets: List<PackageTarget>): List<PackageTarget> {
    if (targets.size <= 1) return targets
    val queues = LinkedHashMap<String, ArrayDeque<PackageTarget>>()
    for (target in targets) {
        queues.getOrPut(target.channelKey) { ArrayDeque() }.addLast(target)
    }
    val ordered = ArrayList<PackageTarget>(targets.size)
    while (ordered.size < targets.size) {
        val iterator = queues.values.iterator()
        while (iterator.hasNext()) {
            val queue = iterator.next()
            if (queue.isEmpty()) {
                iterator.remove()
            } else {
                ordered.add(queue.removeFirst())
            }
        }
    }
    return ordered
}
