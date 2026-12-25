package zed.rainxch.core.data.network

import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.authority
import kotlinx.coroutines.CancellationException
import zed.rainxch.core.data.data_source.TokenStore
import zed.rainxch.core.domain.model.account.HostNames
import zed.rainxch.core.domain.repository.HostTokenRepository

object GithubAssetAuth {
    private val BEARER_ALLOWED_HOSTS: Set<String> =
        setOf(
            "api.github.com",
            "github.com",
            "uploads.github.com",
        )

    private val PRESIGNED_QUERY_KEYS: Set<String> =
        setOf(
            "x-amz-signature",
            "x-amz-credential",
            "x-amz-algorithm",
            "sig",
        )

    fun hostOf(url: String): String? {
        if (!url.contains("://")) return null
        return runCatching { Url(url).host }
            .getOrNull()
            ?.removeSurrounding("[", "]")
            ?.lowercase()
            ?.ifEmpty { null }
    }

    fun isGithubHost(url: String): Boolean {
        if (!url.startsWith("https://", ignoreCase = true)) return false
        val host = hostOf(url) ?: return false
        return host == "github.com" ||
            host == "api.github.com" ||
            host == "codeload.github.com" ||
            host.endsWith(".githubusercontent.com")
    }

    fun hasPresignedQuery(url: Url): Boolean =
        url.parameters.names().any { name ->
            val lower = name.lowercase()
            lower in PRESIGNED_QUERY_KEYS || lower.startsWith("x-amz-")
        }

    fun hasPresignedQuery(url: String): Boolean {
        val parsed = runCatching { Url(url) }.getOrNull() ?: return false
        return hasPresignedQuery(parsed)
    }

    fun shouldAttachGithubBearer(url: Url): Boolean {
        if (url.protocol != URLProtocol.HTTPS) return false
        val normalizedHost = url.host.removeSurrounding("[", "]").lowercase()
        return normalizedHost in BEARER_ALLOWED_HOSTS && !hasPresignedQuery(url)
    }

    fun shouldAttachGithubBearer(url: String): Boolean =
        url.startsWith("https://", ignoreCase = true) &&
            runCatching { Url(url) }.getOrNull()?.let(::shouldAttachGithubBearer) == true

    fun shouldAttachForgejoToken(
        url: Url,
        configuredHost: String,
    ): Boolean {
        val trimmed = configuredHost.trim()
        val expectedUrl =
            if (trimmed.isEmpty()) {
                null
            } else {
                val candidate = if (trimmed.contains("://")) trimmed else "https://$trimmed"
                runCatching { Url(candidate) }.getOrNull()
            }
        val expectedHost =
            expectedUrl
                ?.host
                ?.removeSurrounding("[", "]")
                ?.lowercase()
                .orEmpty()
        val actualHost = url.host.removeSurrounding("[", "]").lowercase()
        return url.protocol == URLProtocol.HTTPS &&
            expectedUrl != null &&
            expectedHost.isNotEmpty() &&
            actualHost == expectedHost &&
            url.port == expectedUrl.port &&
            !hasPresignedQuery(url)
    }

    fun isGithubApiHost(url: String): Boolean = hostOf(url) == "api.github.com"

    fun assetApiUrl(
        owner: String,
        repo: String,
        assetId: Long,
    ): String = "https://api.github.com/repos/$owner/$repo/releases/assets/$assetId"
}

@Suppress("TooGenericExceptionCaught")
internal suspend fun applyMediaHopAuthHeaders(
    request: HttpRequestBuilder,
    tokenStore: TokenStore?,
    hostTokenRepository: HostTokenRepository?,
) {
    val builtUrl = request.url.build()
    val headerValue =
        when {
            GithubAssetAuth.shouldAttachGithubBearer(builtUrl) -> {
                readTokenSafe {
                    tokenStore
                        ?.currentToken()
                        ?.accessToken
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                }?.let { "Bearer $it" }
            }

            builtUrl.protocol == URLProtocol.HTTPS && !GithubAssetAuth.hasPresignedQuery(builtUrl) -> {
                val host = HostNames.apiHostToTokenHost(builtUrl.authority)
                if (host.isNotEmpty() && hostTokenRepository != null) {
                    readTokenSafe {
                        hostTokenRepository
                            .get(host)
                            ?.token
                            ?.trim()
                            ?.takeIf { it.isNotEmpty() }
                    }?.let { "token $it" }
                } else {
                    null
                }
            }

            else -> {
                null
            }
        }
    if (headerValue != null) {
        request.headers.remove(HttpHeaders.Authorization)
        request.header(HttpHeaders.Authorization, headerValue)
    } else {
        request.headers.remove(HttpHeaders.Authorization)
        request.headers.remove(HttpHeaders.Cookie)
    }
}

@Suppress("TooGenericExceptionCaught")
private suspend inline fun readTokenSafe(block: suspend () -> String?): String? =
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
