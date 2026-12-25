package zed.rainxch.core.data.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import zed.rainxch.core.data.scheduling.CredentialGenerationTracker
import zed.rainxch.core.data.scheduling.DefaultEgressCooldownSource
import zed.rainxch.core.data.scheduling.DefaultNetworkGateway
import zed.rainxch.core.data.scheduling.FakeHostTokenRepository
import zed.rainxch.core.data.scheduling.FakeMonotonicClock
import zed.rainxch.core.data.scheduling.FakeRateLimitRepository
import zed.rainxch.core.data.scheduling.FakeTokenStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RedirectAuthStripTest {
    @Test
    fun github_bearer_policy_blocks_githubusercontent_and_presigned_urls() {
        assertTrue(GithubAssetAuth.shouldAttachGithubBearer("https://api.github.com/repos/a/b"))
        assertTrue(GithubAssetAuth.shouldAttachGithubBearer("https://github.com/user-attachments/assets/123"))
        assertTrue(GithubAssetAuth.shouldAttachGithubBearer("https://uploads.github.com/user-attachments/assets"))

        assertFalse(GithubAssetAuth.shouldAttachGithubBearer("https://raw.githubusercontent.com/a/b/main/README.md"))
        assertFalse(GithubAssetAuth.shouldAttachGithubBearer("https://objects.githubusercontent.com/foo"))
        assertFalse(GithubAssetAuth.shouldAttachGithubBearer("https://s3.amazonaws.com/bucket/key"))
        assertFalse(
            GithubAssetAuth.shouldAttachGithubBearer(
                "https://github.com/user-attachments/assets/123?X-Amz-Signature=deadbeef",
            ),
        )
        assertFalse(GithubAssetAuth.shouldAttachGithubBearer("http://api.github.com/repos/a/b"))
    }

    @Test
    fun github_client_strips_authorization_and_cookie_on_302_to_s3() =
        runBlocking<Unit> {
            val captured = mutableListOf<CapturedHop>()
            val baseClient =
                HttpClient(
                    MockEngine { request ->
                        captured +=
                            CapturedHop(
                                url = request.url.toString(),
                                authorization = request.headers[HttpHeaders.Authorization],
                                cookie = request.headers[HttpHeaders.Cookie],
                            )
                        if (request.url.host == "github.com") {
                            respond(
                                content = "",
                                status = HttpStatusCode.Found,
                                headers =
                                    headersOf(
                                        HttpHeaders.Location,
                                        "https://s3.amazonaws.com/private-bucket/img.png?X-Amz-Signature=abc",
                                    ),
                            )
                        } else {
                            respond(content = "ok", status = HttpStatusCode.OK)
                        }
                    },
                )
            val client =
                createGitHubHttpClientForTesting(
                    baseClient = baseClient,
                    tokenStore = FakeTokenStore("gho_secret_token"),
                    rateLimitRepository = FakeRateLimitRepository(),
                )
            try {
                val response =
                    client.get("https://github.com/user-attachments/assets/abc") {
                        header(HttpHeaders.Cookie, "session=sensitive")
                    }
                assertEquals(HttpStatusCode.OK, response.status)
                assertEquals(2, captured.size)
                assertEquals("Bearer gho_secret_token", captured[0].authorization)
                assertNull(captured[1].authorization)
                assertNull(captured[1].cookie)
            } finally {
                client.close()
                baseClient.close()
            }
        }

    @Test
    fun forgejo_client_strips_auth_on_same_host_minio_presigned_redirect() =
        runBlocking<Unit> {
            val captured = mutableListOf<CapturedHop>()
            val hostTokens = FakeHostTokenRepository()
            hostTokens.set("codeberg.org", "fj_secret", "Codeberg")
            val baseClient =
                HttpClient(
                    MockEngine { request ->
                        captured +=
                            CapturedHop(
                                url = request.url.toString(),
                                authorization = request.headers[HttpHeaders.Authorization],
                                cookie = request.headers[HttpHeaders.Cookie],
                            )
                        if (request.url.parameters["X-Amz-Signature"] == null) {
                            respond(
                                content = "",
                                status = HttpStatusCode.Found,
                                headers =
                                    headersOf(
                                        HttpHeaders.Location,
                                        "https://codeberg.org/minio/attachments/pic.png?X-Amz-Signature=xyz",
                                    ),
                            )
                        } else {
                            respond(content = "{}", status = HttpStatusCode.OK)
                        }
                    },
                )
            val forgejo = ForgejoApiClient.createForTesting("codeberg.org", baseClient, hostTokens)
            try {
                val response =
                    forgejo.httpClient.get("https://codeberg.org/api/v1/repos/a/b/attachments/1") {
                        header(HttpHeaders.Cookie, "i_like_gitea=secret")
                    }
                assertEquals(HttpStatusCode.OK, response.status)
                assertEquals(2, captured.size)
                assertEquals("token fj_secret", captured[0].authorization)
                assertNull(captured[1].authorization)
                assertNull(captured[1].cookie)
            } finally {
                forgejo.close()
                baseClient.close()
            }
        }

    @Test
    fun coil_client_attaches_token_on_first_hop_and_strips_on_s3_redirect() =
        runBlocking<Unit> {
            val captured = mutableListOf<CapturedHop>()
            val baseClient =
                mockRedirectClient(captured, "github.com", "https://s3.amazonaws.com/github-assets/photo.png?X-Amz-Algorithm=AWS4")
            val provider = buildTestCoilProvider(baseClient, "gho_media_token")
            try {
                val response =
                    provider.client.get("https://github.com/user-attachments/assets/photo-1") {
                        header(HttpHeaders.Cookie, "user_session=abc")
                    }
                assertEquals(HttpStatusCode.OK, response.status)
                assertEquals(2, captured.size)
                assertEquals("Bearer gho_media_token", captured[0].authorization)
                assertNull(captured[1].authorization)
                assertNull(captured[1].cookie)
            } finally {
                provider.close()
                baseClient.close()
            }
        }

    @Test
    fun forgejo_custom_port_preserves_auth_on_first_hop_and_strips_on_cross_port_redirect() =
        runBlocking<Unit> {
            assertTrue(GithubAssetAuth.shouldAttachForgejoToken(Url("https://git.local:3000/api/v1/user"), "git.local:3000"))
            assertTrue(GithubAssetAuth.shouldAttachForgejoToken(Url("https://[::1]:3000/api/v1/user"), "[::1]:3000"))
            assertFalse(GithubAssetAuth.shouldAttachForgejoToken(Url("https://git.local:9000/bucket/a.png"), "git.local:3000"))

            val captured = mutableListOf<CapturedHop>()
            val hostTokens = FakeHostTokenRepository()
            hostTokens.set("git.local:3000", "fj_port_token", "Local Forgejo")
            val baseClient =
                HttpClient(
                    MockEngine { request ->
                        captured +=
                            CapturedHop(
                                url = request.url.toString(),
                                authorization = request.headers[HttpHeaders.Authorization],
                                cookie = request.headers[HttpHeaders.Cookie],
                            )
                        if (request.url.port == 3000) {
                            respond(
                                content = "",
                                status = HttpStatusCode.Found,
                                headers = headersOf(HttpHeaders.Location, "https://git.local:9000/minio/pic.png"),
                            )
                        } else {
                            respond(content = "ok", status = HttpStatusCode.OK)
                        }
                    },
                )
            val forgejo = ForgejoApiClient.createForTesting("git.local:3000", baseClient, hostTokens)
            try {
                val response =
                    forgejo.httpClient.get("https://git.local:3000/api/v1/repos/a/b/attachments/1") {
                        header(HttpHeaders.Cookie, "sid=secret")
                    }
                assertEquals(HttpStatusCode.OK, response.status)
                assertEquals(2, captured.size)
                assertEquals("token fj_port_token", captured[0].authorization)
                assertNull(captured[1].authorization)
                assertNull(captured[1].cookie)
            } finally {
                forgejo.close()
                baseClient.close()
            }
        }

    private fun mockRedirectClient(
        captured: MutableList<CapturedHop>,
        sourceHost: String,
        redirectTarget: String,
    ): HttpClient =
        HttpClient(
            MockEngine { request ->
                captured +=
                    CapturedHop(
                        url = request.url.toString(),
                        authorization = request.headers[HttpHeaders.Authorization],
                        cookie = request.headers[HttpHeaders.Cookie],
                    )
                if (request.url.host == sourceHost) {
                    respond(content = "", status = HttpStatusCode.Found, headers = headersOf(HttpHeaders.Location, redirectTarget))
                } else {
                    respond(content = "PNGDATA", status = HttpStatusCode.OK, headers = headersOf(HttpHeaders.ContentType, "image/png"))
                }
            },
        )

    private fun buildTestCoilProvider(
        baseClient: HttpClient,
        githubToken: String,
    ): CoilHttpClientProvider {
        val clock = FakeMonotonicClock()
        val tokenStore = FakeTokenStore(githubToken)
        val hostTokens = FakeHostTokenRepository()
        val gateway =
            DefaultNetworkGateway(
                cooldownSource =
                    DefaultEgressCooldownSource(
                        rateLimitRepository = FakeRateLimitRepository(),
                        credentialTracker = CredentialGenerationTracker(tokenStore, hostTokens),
                        monotonicClock = clock,
                    ),
                monotonicClock = clock,
            )
        return CoilHttpClientProvider.createForTesting(baseClient, gateway, tokenStore = tokenStore, hostTokenRepository = hostTokens)
    }

    private data class CapturedHop(
        val url: String,
        val authorization: String?,
        val cookie: String?,
    )
}
