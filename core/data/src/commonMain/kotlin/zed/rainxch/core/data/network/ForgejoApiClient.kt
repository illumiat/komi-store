package zed.rainxch.core.data.network

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.HttpRedirect
import io.ktor.client.plugins.HttpSend
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.plugin
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.url
import io.ktor.http.HttpHeaders
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import zed.rainxch.core.data.dto.ForgejoRepoNetworkModel
import zed.rainxch.core.data.dto.ForgejoSearchResponse
import zed.rainxch.core.data.dto.GithubOwnerNetworkModel
import zed.rainxch.core.data.dto.GithubReadmeResponseDto
import zed.rainxch.core.data.dto.ReleaseNetwork
import zed.rainxch.core.data.network.interceptor.HostTokenInterceptor
import zed.rainxch.core.domain.model.settings.ProxyConfig
import zed.rainxch.core.domain.repository.HostTokenRepository
import zed.rainxch.core.domain.repository.RateLimitRepository

class ForgejoApiClient private constructor(
    internal val apiBaseUrl: String,
    internal val httpClient: HttpClient,
) {
    constructor(
        host: String,
        proxyConfig: ProxyConfig = ProxyConfig.System,
        hostTokenRepository: HostTokenRepository,
    ) : this(
        apiBaseUrl = baseUrlFor(host),
        httpClient = buildForgejoClient(baseUrlFor(host), proxyConfig, hostTokenRepository),
    )

    suspend fun getRepository(
        owner: String,
        repo: String,
    ): Result<ForgejoRepoNetworkModel> =
        httpClient.executeRequest {
            get("$apiBaseUrl/repos/$owner/$repo")
        }

    suspend fun getReleases(
        owner: String,
        repo: String,
        perPage: Int = 50,
        page: Int = 1,
    ): Result<List<ReleaseNetwork>> =
        httpClient.executeRequest {
            get("$apiBaseUrl/repos/$owner/$repo/releases") {
                parameter("limit", perPage)
                parameter("page", page)
            }
        }

    suspend fun getLatestRelease(
        owner: String,
        repo: String,
    ): Result<ReleaseNetwork> =
        httpClient.executeRequest {
            get("$apiBaseUrl/repos/$owner/$repo/releases/latest")
        }

    suspend fun searchRepositories(
        query: String,
        page: Int = 1,
        limit: Int = 30,
    ): Result<ForgejoSearchResponse> =
        httpClient.executeRequest {
            get("$apiBaseUrl/repos/search") {
                parameter("q", query)
                parameter("page", page)
                parameter("limit", limit)
            }
        }

    suspend fun getContentsFile(
        owner: String,
        repo: String,
        filepath: String,
        ref: String,
    ): Result<GithubReadmeResponseDto> =
        httpClient.executeRequest {
            get("$apiBaseUrl/repos/$owner/$repo/contents/$filepath") {
                parameter("ref", ref)
            }
        }

    suspend fun listContentsRoot(
        owner: String,
        repo: String,
        ref: String,
    ): Result<List<GithubReadmeResponseDto>> =
        httpClient.executeRequest {
            get("$apiBaseUrl/repos/$owner/$repo/contents") {
                parameter("ref", ref)
            }
        }

    fun close() {
        val _ = runCatching { httpClient.close() }
    }

    companion object {
        private val JSON =
            Json {
                ignoreUnknownKeys = true
                isLenient = true
            }

        private fun baseUrlFor(host: String): String = "https://$host/api/v1"

        private fun buildForgejoClient(
            baseUrl: String,
            proxyConfig: ProxyConfig,
            hostTokenRepository: HostTokenRepository,
        ): HttpClient {
            val configuredHost =
                baseUrl
                    .removePrefix("https://")
                    .removePrefix("http://")
                    .substringBefore('/')
            return createPlatformHttpClient(proxyConfig)
                .config {
                    configureForgejoClient(baseUrl, hostTokenRepository)
                }.also { installForgejoRedirectAuthStrip(it, configuredHost) }
        }

        fun createForTesting(
            host: String,
            baseClient: HttpClient,
            hostTokenRepository: HostTokenRepository,
            @Suppress("UNUSED_PARAMETER") rateLimitRepository: RateLimitRepository? = null,
        ): ForgejoApiClient {
            val baseUrl = baseUrlFor(host)
            val configured =
                baseClient
                    .config {
                        configureForgejoClient(baseUrl, hostTokenRepository)
                    }.also { installForgejoRedirectAuthStrip(it, host) }
            return ForgejoApiClient(apiBaseUrl = baseUrl, httpClient = configured)
        }

        // Installed after HttpRedirect (inner HttpSend) so every redirect hop to external S3/CDN
        // or same-host MinIO presigned URLs strips Authorization and Cookie headers.
        private fun installForgejoRedirectAuthStrip(
            client: HttpClient,
            configuredHost: String,
        ) {
            client.plugin(HttpSend).intercept { request ->
                if (!GithubAssetAuth.shouldAttachForgejoToken(request.url.build(), configuredHost)) {
                    request.headers.remove(HttpHeaders.Authorization)
                    request.headers.remove(HttpHeaders.Cookie)
                }
                execute(request)
            }
        }

        // No Ktor-level retry: gateway routing owns all re-admission and re-attempts.
        private fun HttpClientConfig<*>.configureForgejoClient(
            baseUrl: String,
            hostTokenRepository: HostTokenRepository,
        ) {
            install(ContentNegotiation) {
                json(JSON)
            }
            install(HttpTimeout) {
                requestTimeoutMillis = REQUEST_TIMEOUT_MS
                connectTimeoutMillis = CONNECT_TIMEOUT_MS
                socketTimeoutMillis = SOCKET_TIMEOUT_MS
            }
            install(HttpRedirect) { checkHttpMethod = false }
            install(HostTokenInterceptor) { repository = hostTokenRepository }
            expectSuccess = false
            defaultRequest {
                url(baseUrl)
                header(HttpHeaders.Accept, "application/json")
                header(HttpHeaders.UserAgent, "GithubStore/1.0 (KMP)")
            }
        }

        private const val REQUEST_TIMEOUT_MS = 60_000L
        private const val CONNECT_TIMEOUT_MS = 30_000L
        private const val SOCKET_TIMEOUT_MS = 30_000L
    }
}

suspend fun ForgejoApiClient.getUserStarred(
    page: Int = 1,
    limit: Int = 30,
): Result<List<ForgejoRepoNetworkModel>> =
    httpClient.executeRequest {
        get("$apiBaseUrl/user/starred") {
            parameter("page", page)
            parameter("limit", limit)
        }
    }

suspend fun ForgejoApiClient.getUserRepos(
    page: Int = 1,
    limit: Int = 30,
): Result<List<ForgejoRepoNetworkModel>> =
    httpClient.executeRequest {
        get("$apiBaseUrl/user/repos") {
            parameter("page", page)
            parameter("limit", limit)
        }
    }

suspend fun ForgejoApiClient.getUserFollowers(
    page: Int = 1,
    limit: Int = 30,
): Result<List<GithubOwnerNetworkModel>> =
    httpClient.executeRequest {
        get("$apiBaseUrl/user/followers") {
            parameter("page", page)
            parameter("limit", limit)
        }
    }

suspend fun ForgejoApiClient.getUserFollowing(
    page: Int = 1,
    limit: Int = 30,
): Result<List<GithubOwnerNetworkModel>> =
    httpClient.executeRequest {
        get("$apiBaseUrl/user/following") {
            parameter("page", page)
            parameter("limit", limit)
        }
    }
