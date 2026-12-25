package zed.rainxch.core.domain.repository

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import zed.rainxch.core.domain.model.error.RateLimitInfo
import zed.rainxch.core.domain.model.error.RateLimitResource

interface RateLimitRepository {
    val rateLimitState: StateFlow<RateLimitInfo?>
    val rateLimitByResource: StateFlow<Map<RateLimitResource, RateLimitInfo>>
        get() = MutableStateFlow(emptyMap())
    val rateLimitExhaustedEvent: SharedFlow<RateLimitInfo>

    fun updateRateLimit(
        rateLimitInfo: RateLimitInfo?,
        notifyExhausted: Boolean = rateLimitInfo?.isExhausted == true,
    )

    fun getCurrentRateLimit(): RateLimitInfo?

    fun getRateLimit(resource: RateLimitResource = RateLimitResource.CORE): RateLimitInfo? =
        getCurrentRateLimit()?.takeIf { it.resourceBucket == resource }

    fun isCurrentlyLimited(): Boolean

    fun isCurrentlyLimited(resource: RateLimitResource = RateLimitResource.CORE): Boolean =
        if (resource == RateLimitResource.CORE) {
            isCurrentlyLimited()
        } else {
            getRateLimit(resource)?.isCurrentlyLimited() == true
        }

    fun clear()

    fun clearResource(resource: RateLimitResource) {
        if (getCurrentRateLimit()?.resourceBucket == resource) {
            clear()
        }
    }
}
