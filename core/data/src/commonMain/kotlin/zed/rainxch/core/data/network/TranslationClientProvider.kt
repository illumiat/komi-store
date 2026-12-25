package zed.rainxch.core.data.network

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import kotlinx.coroutines.flow.StateFlow
import zed.rainxch.core.domain.model.settings.ProxyConfig

class TranslationClientProvider(
    proxyConfigFlow: StateFlow<ProxyConfig>,
) {
    private val boundClient =
        ProxyBoundHttpClient(
            proxyConfigFlow = proxyConfigFlow,
            buildClient = ::buildClient,
        )

    val client: HttpClient get() = boundClient.client

    fun close() {
        boundClient.close()
    }

    private fun buildClient(config: ProxyConfig): HttpClient =
        createPlatformHttpClient(config).config {
            install(HttpTimeout) {
                requestTimeoutMillis = TRANSLATION_REQUEST_TIMEOUT_MS
                connectTimeoutMillis = TRANSLATION_CONNECT_TIMEOUT_MS
                socketTimeoutMillis = TRANSLATION_REQUEST_TIMEOUT_MS
            }
        }

    private companion object {
        const val TRANSLATION_REQUEST_TIMEOUT_MS = 180_000L
        const val TRANSLATION_CONNECT_TIMEOUT_MS = 15_000L
    }
}
