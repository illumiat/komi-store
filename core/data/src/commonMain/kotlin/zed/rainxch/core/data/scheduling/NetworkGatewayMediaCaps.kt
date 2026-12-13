package zed.rainxch.core.data.scheduling

// Static media CDN hosts get a wider per-host lane than API hosts; they are still bounded by the
// MediaProbe pool and the user's global channel cap, so a wall of avatars cannot starve other sources.
internal fun NetworkGatewayConfig.effectiveHostCap(
    host: String,
    trafficClass: NetworkTrafficClass,
): Int =
    hostOverrides[host]
        ?: if (NetworkGatewayConfig.isStaticMediaCdnRequest(host, trafficClass)) {
            maxOf(hostMaxConcurrent, NetworkGatewayConfig.DEFAULT_MEDIA_CDN_HOST_MAX)
        } else {
            hostMaxConcurrent
        }

internal fun NetworkGatewayConfig.effectiveCredentialGroupCap(
    group: String,
    host: String,
    trafficClass: NetworkTrafficClass,
): Int =
    credentialGroupOverrides[group]
        ?: if (NetworkGatewayConfig.isStaticMediaCdnRequest(host, trafficClass)) {
            maxOf(credentialGroupMaxConcurrent, NetworkGatewayConfig.DEFAULT_MEDIA_CDN_HOST_MAX)
        } else {
            credentialGroupMaxConcurrent
        }

internal fun NetworkGatewayConfig.effectiveSourceKeyCap(
    sourceKey: String,
    host: String,
    trafficClass: NetworkTrafficClass,
): Int =
    sourceKeyOverrides[sourceKey]
        ?: if (NetworkGatewayConfig.isStaticMediaCdnRequest(host, trafficClass)) {
            maxOf(sourceMaxConcurrent, NetworkGatewayConfig.DEFAULT_MEDIA_CDN_HOST_MAX)
        } else {
            sourceMaxConcurrent
        }
