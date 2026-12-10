package zed.rainxch.core.data.scheduling

// Whole-document concurrency caps; invalid values cause the entire update to be rejected.
data class NetworkGatewayConfig(
    val controlPoolMaxConcurrent: Int = DEFAULT_CONTROL_POOL_MAX,
    val globalMaxConcurrent: Int = DEFAULT_GLOBAL_MAX,
    val hostMaxConcurrent: Int = DEFAULT_HOST_MAX,
    val credentialGroupMaxConcurrent: Int = DEFAULT_CREDENTIAL_GROUP_MAX,
    val trafficClassMaxConcurrent: Int = DEFAULT_TRAFFIC_CLASS_MAX,
    val sourceMaxConcurrent: Int = DEFAULT_SOURCE_MAX,
    val hostOverrides: Map<String, Int> = emptyMap(),
    val credentialGroupOverrides: Map<String, Int> = emptyMap(),
    val trafficClassOverrides: Map<NetworkTrafficClass, Int> = emptyMap(),
    val sourceOverrides: Map<NetworkSource, Int> = emptyMap(),
    val requestsPerWindow: Int = DEFAULT_REQUESTS_PER_WINDOW,
    val requestWindowMs: Long = DEFAULT_REQUEST_WINDOW_MS,
    val authFreezeDefaultTimeoutMs: Long = DEFAULT_AUTH_FREEZE_TIMEOUT_MS,
    val version: Int = 1,
) {
    fun hostCap(host: String): Int = hostOverrides[host] ?: hostMaxConcurrent

    fun credentialGroupCap(group: String): Int = credentialGroupOverrides[group] ?: credentialGroupMaxConcurrent

    fun trafficClassCap(trafficClass: NetworkTrafficClass): Int = trafficClassOverrides[trafficClass] ?: trafficClassMaxConcurrent

    fun sourceCap(source: NetworkSource): Int = sourceOverrides[source] ?: sourceMaxConcurrent

    fun validated(): NetworkGatewayConfig? {
        val dataCaps =
            listOf(
                globalMaxConcurrent,
                hostMaxConcurrent,
                credentialGroupMaxConcurrent,
                trafficClassMaxConcurrent,
                sourceMaxConcurrent,
            )
        val validControl = controlPoolMaxConcurrent in 1..MAX_CONTROL_POOL_CAP
        val validDataCaps = dataCaps.all { it in 1..MAX_CONCURRENCY_CAP }
        val validOverrides =
            hostOverrides.values.all { it in 1..MAX_CONCURRENCY_CAP } &&
                credentialGroupOverrides.values.all { it in 1..MAX_CONCURRENCY_CAP } &&
                trafficClassOverrides.values.all { it in 1..MAX_CONCURRENCY_CAP } &&
                sourceOverrides.values.all { it in 1..MAX_CONCURRENCY_CAP }
        val validWindow =
            requestsPerWindow in 1..MAX_REQUESTS_PER_WINDOW &&
                requestWindowMs in 1L..MAX_REQUEST_WINDOW_MS
        val validFreeze = authFreezeDefaultTimeoutMs in 1L..MAX_AUTH_FREEZE_TIMEOUT_MS
        val validVersion = version >= 1
        val validCaps = validControl && validDataCaps && validOverrides
        val validMeta = validWindow && validFreeze && validVersion
        return if (validCaps && validMeta) this else null
    }

    companion object {
        const val DEFAULT_CONTROL_POOL_MAX = 2
        const val DEFAULT_GLOBAL_MAX = 6
        const val DEFAULT_HOST_MAX = 3
        const val DEFAULT_CREDENTIAL_GROUP_MAX = 4
        const val DEFAULT_TRAFFIC_CLASS_MAX = 4
        const val DEFAULT_SOURCE_MAX = 4
        const val DEFAULT_REQUESTS_PER_WINDOW = 60
        const val DEFAULT_REQUEST_WINDOW_MS = 60_000L
        const val DEFAULT_AUTH_FREEZE_TIMEOUT_MS = 60_000L

        private const val MAX_CONTROL_POOL_CAP = 32
        private const val MAX_CONCURRENCY_CAP = 64
        private const val MAX_REQUESTS_PER_WINDOW = 10_000
        private const val MAX_REQUEST_WINDOW_MS = 86_400_000L
        private const val MAX_AUTH_FREEZE_TIMEOUT_MS = 600_000L
    }
}
