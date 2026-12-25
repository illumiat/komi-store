package zed.rainxch.core.data.repository

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import zed.rainxch.core.domain.model.error.RateLimitInfo
import zed.rainxch.core.domain.model.error.RateLimitResource
import zed.rainxch.core.domain.repository.RateLimitRepository
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

class RateLimitRepositoryImpl(
    private val timeSource: TimeSource = TimeSource.Monotonic,
) : RateLimitRepository {
    private val lock = Any()
    private val activeWindows = HashMap<RateLimitResource, ActiveWindow>()
    private val infoByResource = HashMap<RateLimitResource, RateLimitInfo>()
    private var retryWindowSeq = 0L

    private val _rateLimitState = MutableStateFlow<RateLimitInfo?>(null)
    override val rateLimitState: StateFlow<RateLimitInfo?> = _rateLimitState.asStateFlow()

    private val _rateLimitByResource = MutableStateFlow<Map<RateLimitResource, RateLimitInfo>>(emptyMap())
    override val rateLimitByResource: StateFlow<Map<RateLimitResource, RateLimitInfo>> = _rateLimitByResource.asStateFlow()

    private val _rateLimitExhaustedEvent = MutableSharedFlow<RateLimitInfo>(extraBufferCapacity = EVENT_BUFFER_CAPACITY)
    override val rateLimitExhaustedEvent: SharedFlow<RateLimitInfo> = _rateLimitExhaustedEvent

    override fun updateRateLimit(
        rateLimitInfo: RateLimitInfo?,
        notifyExhausted: Boolean,
    ) {
        val shouldEmit =
            synchronized(lock) {
                if (rateLimitInfo == null) {
                    infoByResource.remove(RateLimitResource.CORE)
                    activeWindows.remove(RateLimitResource.CORE)
                    publishSnapshotsLocked()
                    false
                } else {
                    val bucket = rateLimitInfo.resourceBucket
                    infoByResource[bucket] = rateLimitInfo
                    val emit =
                        if (!rateLimitInfo.isExhausted) {
                            activeWindows.remove(bucket)
                            false
                        } else {
                            recordExhaustedWindowLocked(bucket, rateLimitInfo, notifyExhausted)
                        }
                    publishSnapshotsLocked()
                    emit
                }
            }
        if (shouldEmit && rateLimitInfo != null) {
            _rateLimitExhaustedEvent.tryEmit(rateLimitInfo)
        }
    }

    override fun getCurrentRateLimit(): RateLimitInfo? = getRateLimit(RateLimitResource.CORE)

    override fun getRateLimit(resource: RateLimitResource): RateLimitInfo? = synchronized(lock) { infoByResource[resource] }

    override fun isCurrentlyLimited(): Boolean = isCurrentlyLimited(RateLimitResource.CORE)

    override fun isCurrentlyLimited(resource: RateLimitResource): Boolean =
        synchronized(lock) {
            val info = infoByResource[resource]
            when {
                info == null || !info.isExhausted -> false
                info.resetTimestamp > 0L -> info.isCurrentlyLimited()
                else -> activeWindows[resource]?.retryAfterDeadline?.hasNotPassedNow() == true
            }
        }

    override fun clear() {
        synchronized(lock) {
            activeWindows.clear()
            infoByResource.clear()
            publishSnapshotsLocked()
        }
    }

    override fun clearResource(resource: RateLimitResource) {
        synchronized(lock) {
            activeWindows.remove(resource)
            infoByResource.remove(resource)
            publishSnapshotsLocked()
        }
    }

    private fun publishSnapshotsLocked() {
        _rateLimitByResource.value = infoByResource.toMap()
        _rateLimitState.value = infoByResource[RateLimitResource.CORE]
    }

    private fun recordExhaustedWindowLocked(
        bucket: RateLimitResource,
        info: RateLimitInfo,
        notifyExhausted: Boolean,
    ): Boolean {
        val existing = activeWindows[bucket]
        val nextWindow =
            if (info.resetTimestamp > 0L) {
                ActiveWindow(
                    windowKey = "${bucket.name}:reset:${info.resetTimestamp}",
                    retryAfterDeadline = null,
                )
            } else {
                val seconds = (info.retryAfterSeconds ?: DEFAULT_RETRY_AFTER_SECONDS).coerceAtLeast(1L)
                val newDeadline = timeSource.markNow() + seconds.seconds
                val key =
                    if (existing?.retryAfterDeadline?.hasNotPassedNow() == true) {
                        existing.windowKey
                    } else {
                        retryWindowSeq += 1L
                        "${bucket.name}:retry:$retryWindowSeq"
                    }
                ActiveWindow(windowKey = key, retryAfterDeadline = newDeadline)
            }
        activeWindows[bucket] = nextWindow
        return notifyExhausted && nextWindow.windowKey != existing?.windowKey
    }

    private data class ActiveWindow(
        val windowKey: String,
        val retryAfterDeadline: TimeMark?,
    )

    private companion object {
        const val DEFAULT_RETRY_AFTER_SECONDS = 60L
        const val EVENT_BUFFER_CAPACITY = 4
    }
}
