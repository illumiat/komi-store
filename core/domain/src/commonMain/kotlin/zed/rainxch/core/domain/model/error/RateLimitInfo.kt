package zed.rainxch.core.domain.model.error

import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

enum class RateLimitResource {
    CORE,
    SEARCH,
    GRAPHQL,
    BACKEND,
    OTHER,
    ;

    companion object {
        fun fromWire(raw: String?): RateLimitResource =
            when (raw?.trim()?.lowercase()) {
                null, "", "core" -> CORE
                "search" -> SEARCH
                "graphql" -> GRAPHQL
                "backend" -> BACKEND
                else -> OTHER
            }
    }
}

data class RateLimitInfo(
    val limit: Int,
    val remaining: Int,
    val resetTimestamp: Long,
    val resource: String = "core",
    val retryAfterSeconds: Long? = null,
    val serverDateHeader: String? = null,
    val retryAfterHeader: String? = null,
) {
    val resourceBucket: RateLimitResource
        get() = RateLimitResource.fromWire(resource)

    val isExhausted: Boolean
        get() = remaining == 0

    fun timeUntilReset(): Duration =
        when {
            resetTimestamp > 0L -> {
                (Instant.fromEpochSeconds(resetTimestamp) - Clock.System.now()).coerceAtLeast(Duration.ZERO)
            }

            retryAfterSeconds != null -> {
                retryAfterSeconds.coerceAtLeast(0L).seconds
            }

            else -> {
                Duration.ZERO
            }
        }

    fun isCurrentlyLimited(): Boolean = isExhausted && timeUntilReset() > Duration.ZERO
}
