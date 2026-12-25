package zed.rainxch.repopages.data.repository

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import zed.rainxch.core.data.network.ForgejoApiClient
import zed.rainxch.core.data.network.ForgejoClientRegistry
import zed.rainxch.core.data.network.GatewayNetworkRunner
import zed.rainxch.core.data.network.GitHubClientProvider
import zed.rainxch.core.domain.logging.KomiStoreLogger
import zed.rainxch.core.domain.model.account.HostToken
import zed.rainxch.core.domain.model.account.TokenValidation
import zed.rainxch.core.domain.model.account.github.RepoPermissions
import zed.rainxch.core.domain.model.settings.ProxyConfig
import zed.rainxch.core.domain.repository.HostTokenRepository
import zed.rainxch.repopages.domain.model.AttachmentPayload
import zed.rainxch.repopages.domain.model.AttachmentUploadOutcome
import zed.rainxch.repopages.domain.model.DeviceEnvironmentInfo
import zed.rainxch.repopages.domain.model.ForgejoAttachmentDraft
import zed.rainxch.repopages.domain.model.ReactionKind
import zed.rainxch.repopages.domain.model.RepoFileContentStatus
import zed.rainxch.repopages.domain.utils.DeviceEnvironmentSummaryBuilder
import zed.rainxch.repopages.domain.utils.UnifiedDiffParser
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class RepoCodeCompareAndDiscussionTest {
    @Test
    fun unified_diff_parser_encodes_compare_spec_parses_quoted_paths_and_extracts_manifest_permissions() {
        assertEquals("release%2Fv1.0...release%2Fv2.0%20beta", UnifiedDiffParser.buildCompareSpec("release/v1.0", "release/v2.0 beta"))
        assertTrue(UnifiedDiffParser.parseRawDiff("").isEmpty())

        val files = UnifiedDiffParser.parseRawDiff(SAMPLE_MULTI_FILE_DIFF)
        assertEquals(2, files.size)
        assertEquals("app/src/main/AndroidManifest.xml", files[0].path)
        assertEquals("docs/my guide.md", files[1].path)

        val delta = UnifiedDiffParser.extractManifestPermissionDelta(files)
        assertEquals(listOf("android.permission.CAMERA"), delta.addedPermissions)
        assertEquals(listOf("android.permission.READ_CONTACTS"), delta.removedPermissions)
    }

    @Test
    fun device_environment_summary_redacts_paths_and_tokens() {
        val md =
            DeviceEnvironmentSummaryBuilder.buildMarkdown(
                DeviceEnvironmentInfo(
                    appName = "Komi Store",
                    installedVersionName = "1.2.3",
                    installedVersionCode = 123L,
                    abiVariant = "arm64-v8a",
                    osApiLabel = "Android 15 (API 35) /data/local/tmp/leak gho_secret123",
                    installerType = "SessionInstaller C:\\Users\\alice\\secret",
                ),
            )
        assertTrue(md.contains("<details>"))
        assertFalse(md.contains("gho_secret123"))
        assertFalse(md.contains("/data/local/tmp"))
        assertFalse(md.contains("C:\\Users\\alice"))
    }

    @Test
    fun code_fetcher_guards_large_and_binary_files_and_ci_fetches_failed_steps_in_one_job_call() =
        runBlocking<Unit> {
            val client = mockGithubCodeAndCiClient()
            val runner = GatewayNetworkRunner(null)
            val codeFetcher = RepoCodeAndCompareFetcher({ client }, { client }, null, runner, null)
            val ciClient = RepoDiscussionAndCiClient({ client }, null, runner, null)
            try {
                val large = codeFetcher.getFileContent("o", "r", "big.bin", "main", null, isPrivateRepo = false).getOrThrow()
                assertEquals(RepoFileContentStatus.TOO_LARGE, large.status)

                val binary = codeFetcher.getFileContent("o", "r", "icon.png", "main", null, isPrivateRepo = false).getOrThrow()
                assertEquals(RepoFileContentStatus.BINARY, binary.status)

                val failed = ciClient.getFailedCiChecks("o", "r", "abcdef123456", null).getOrThrow()
                assertEquals(1, failed.size)
                assertEquals(777L, failed.single().jobId)
                assertEquals(listOf("Run Detekt"), failed.single().failedSteps)

                val reacted = ciClient.toggleReaction("o", "r", "NODE_1", null, null, ReactionKind.ROCKET, false, null).getOrThrow()
                assertTrue(reacted)
            } finally {
                client.close()
            }
        }

    @Test
    fun github_track_a_and_b_and_forgejo_three_step_checkpoint_retry_avoid_duplicate_comments() =
        runBlocking<Unit> {
            val ghClient = mockGithubUploadClient()
            val step1Count = AtomicInteger(0)
            val step2Attempt = AtomicInteger(0)
            val step3Attempt = AtomicInteger(0)
            val fjBase = mockForgejoCheckpointClient(step1Count, step2Attempt, step3Attempt)
            val hostTokens = EmptyHostTokenRepo()
            val registry =
                ForgejoClientRegistry(
                    proxyConfigFlow = MutableStateFlow(ProxyConfig.None),
                    hostTokenRepository = hostTokens,
                    clientFactory = { host, _ -> ForgejoApiClient.createForTesting(host, fjBase, hostTokens) },
                )
            val coordinator = AttachmentUploadCoordinator({ ghClient }, registry, GatewayNetworkRunner(null), null)
            val png = AttachmentPayload("shot.png", "image/png", byteArrayOf(1, 2, 3, 4))
            try {
                val trackA = coordinator.uploadGithubAttachment(42L, "alice", RepoPermissions(push = true), png, false)
                assertIs<AttachmentUploadOutcome.Uploaded>(trackA)
                assertEquals("https://github.com/user-attachments/assets/a1", trackA.imageUrl)

                val needsConfirm = coordinator.uploadGithubAttachment(42L, "alice", RepoPermissions(push = false), png, false)
                assertIs<AttachmentUploadOutcome.NeedsAssetsRepoConfirmation>(needsConfirm)

                val trackB = coordinator.uploadGithubAttachment(42L, "alice", RepoPermissions(push = false), png, true)
                assertIs<AttachmentUploadOutcome.Uploaded>(trackB)
                assertTrue(trackB.imageUrl.contains("komi-assets"))

                val initialDraft = ForgejoAttachmentDraft("codeberg.org", "alice", "app", 5, "Bug log", png)
                val failAtStep2 = coordinator.submitForgejoCommentWithAttachment(initialDraft)
                assertFalse(failAtStep2.isSuccess)
                assertEquals(501L, failAtStep2.updatedDraft.pendingCommentId)
                assertEquals(1, step1Count.get())

                val failAtStep3 = coordinator.submitForgejoCommentWithAttachment(failAtStep2.updatedDraft)
                assertFalse(failAtStep3.isSuccess)
                assertEquals(1, step1Count.get(), "Retry after step 2 failure must NOT create duplicate comment")
                assertEquals("https://codeberg.org/attachments/img.png", failAtStep3.updatedDraft.uploadedImageUrl)

                val finalSuccess = coordinator.submitForgejoCommentWithAttachment(failAtStep3.updatedDraft)
                assertTrue(finalSuccess.isSuccess)
                assertEquals(1, step1Count.get(), "Retry after step 3 failure must jump straight to PATCH")
                assertTrue(
                    finalSuccess.comment
                        ?.bodyMarkdown
                        .orEmpty()
                        .contains("https://codeberg.org/attachments/img.png"),
                )
            } finally {
                registry.close()
                fjBase.close()
                ghClient.close()
            }
        }

    @Test
    fun forgejo_public_file_never_hits_github_raw_client_and_track_b_422_is_idempotent() =
        runBlocking<Unit> {
            val rawClientCalls = AtomicInteger(0)
            val rawClient =
                HttpClient(
                    MockEngine {
                        rawClientCalls.incrementAndGet()
                        respond("no", HttpStatusCode.InternalServerError)
                    },
                )
            val fjBase = mockForgejoPublicFileClient()
            val gh422Client =
                HttpClient(
                    MockEngine { request ->
                        val body = if (request.url.encodedPath.endsWith("/user/repos")) "{}" else """{"message":"sha"}"""
                        respond(body, HttpStatusCode.UnprocessableEntity, jsonHeaders())
                    },
                )
            val hostTokens = EmptyHostTokenRepo()
            val registry =
                ForgejoClientRegistry(
                    proxyConfigFlow = MutableStateFlow(ProxyConfig.None),
                    hostTokenRepository = hostTokens,
                    clientFactory = { host, _ -> ForgejoApiClient.createForTesting(host, fjBase, hostTokens) },
                )
            try {
                val fetcher = RepoCodeAndCompareFetcher({ gh422Client }, { rawClient }, registry, GatewayNetworkRunner(null), null)
                val file = fetcher.getFileContent("a", "b", "README.md", "main", "codeberg.org", isPrivateRepo = false).getOrThrow()
                assertEquals(0, rawClientCalls.get(), "Forgejo public file must not hit GitHub raw client")
                assertEquals("hello forge", file.text)

                val coordinator = AttachmentUploadCoordinator({ gh422Client }, registry, GatewayNetworkRunner(null), null)
                val png = AttachmentPayload("dup.png", "image/png", byteArrayOf(7, 8, 9))
                val outcome =
                    coordinator.uploadGithubAttachment(
                        1L,
                        "alice",
                        RepoPermissions(push = false),
                        png,
                        confirmedAssetsRepo = true,
                    )
                assertIs<AttachmentUploadOutcome.Uploaded>(outcome)
                assertTrue(outcome.imageUrl.startsWith("https://raw.githubusercontent.com/alice/komi-assets/main/uploads/"))
            } finally {
                registry.close()
                fjBase.close()
                rawClient.close()
                gh422Client.close()
            }
        }

    @Test
    fun upload_resolves_repo_meta_for_track_a_and_issue_detail_only_fetches_pr_head_sha() =
        runBlocking {
            val pullsRequests = AtomicInteger(0)
            val uploadsHostHits = AtomicInteger(0)
            val client = mockRepoMetaAndIssueClient(pullsRequests, uploadsHostHits)
            try {
                val repo = RepoPagesRepositoryImpl(GitHubClientProvider.fixed(client), NoOpRepoPagesLogger)
                val outcome =
                    repo.uploadGithubAttachment(
                        owner = "acme",
                        repo = "komi",
                        repoId = 0L,
                        viewerLogin = "alice",
                        permissions = null,
                        attachment = AttachmentPayload("shot.png", "image/png", byteArrayOf(1, 2, 3)),
                        confirmedAssetsRepo = false,
                    )
                assertIs<AttachmentUploadOutcome.Uploaded>(outcome)
                assertEquals(1, uploadsHostHits.get(), "Push-enabled repo must resolve real meta and hit Track A")

                val plainIssue = repo.getIssueDetail("acme", "komi", 1).getOrThrow()
                assertFalse(plainIssue.isPullRequest)
                assertEquals(null, plainIssue.headSha)
                assertEquals(0, pullsRequests.get(), "Plain issue must not request /pulls/")

                val prDetail = repo.getIssueDetail("acme", "komi", 2).getOrThrow()
                assertTrue(prDetail.isPullRequest)
                assertEquals("deadbeef123", prDetail.headSha)
                assertEquals(1, pullsRequests.get())
            } finally {
                client.close()
            }
        }

    private fun mockRepoMetaAndIssueClient(
        pullsRequests: AtomicInteger,
        uploadsHostHits: AtomicInteger,
    ): HttpClient =
        HttpClient(
            MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    request.url.host == "uploads.github.com" -> {
                        uploadsHostHits.incrementAndGet()
                        val body = """{"url":"https://github.com/user-attachments/assets/a1"}"""
                        respond(body, HttpStatusCode.Created, jsonHeaders())
                    }

                    path == "/repos/acme/komi" -> {
                        respond("""{"id":4242,"permissions":{"push":true,"pull":true}}""", HttpStatusCode.OK, jsonHeaders())
                    }

                    path == "/repos/acme/komi/issues/1" -> {
                        respond("""{"number":1,"title":"Plain issue","state":"open"}""", HttpStatusCode.OK, jsonHeaders())
                    }

                    path == "/repos/acme/komi/issues/2" -> {
                        val prUrl = "https://api.github.com/repos/acme/komi/pulls/2"
                        respond(
                            """{"number":2,"title":"PR","state":"open","pull_request":{"url":"$prUrl"}}""",
                            HttpStatusCode.OK,
                            jsonHeaders(),
                        )
                    }

                    path == "/repos/acme/komi/pulls/2" -> {
                        pullsRequests.incrementAndGet()
                        respond("""{"head":{"sha":"deadbeef123"}}""", HttpStatusCode.OK, jsonHeaders())
                    }

                    path.endsWith("/comments") -> {
                        respond("[]", HttpStatusCode.OK, jsonHeaders())
                    }

                    else -> {
                        respond("{}", HttpStatusCode.OK, jsonHeaders())
                    }
                }
            },
        ) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }

    private fun mockForgejoPublicFileClient(): HttpClient =
        HttpClient(
            MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/contents/README.md") -> {
                        val dl = "https://codeberg.org/a/b/raw/branch/main/README.md"
                        respond("""{"size":11,"download_url":"$dl"}""", HttpStatusCode.OK, jsonHeaders())
                    }

                    path.endsWith("/raw/README.md") -> {
                        respond("hello forge", HttpStatusCode.OK)
                    }

                    else -> {
                        respond("{}", HttpStatusCode.OK, jsonHeaders())
                    }
                }
            },
        )

    private fun mockGithubCodeAndCiClient(): HttpClient =
        HttpClient(
            MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/contents/big.bin") -> {
                        respond(
                            """{"size":600000,"download_url":"https://raw.githubusercontent.com/o/r/main/big.bin"}""",
                            HttpStatusCode.OK,
                            jsonHeaders(),
                        )
                    }

                    path.endsWith("/contents/icon.png") -> {
                        respond(
                            """{"size":4,"download_url":"https://raw.githubusercontent.com/o/r/main/icon.png"}""",
                            HttpStatusCode.OK,
                            jsonHeaders(),
                        )
                    }

                    path.endsWith("/icon.png") -> {
                        respond(byteArrayOf(0x89.toByte(), 0x50, 0x00, 0x4E), HttpStatusCode.OK)
                    }

                    path.endsWith("/check-runs") -> {
                        respond(CHECK_RUNS_JSON, HttpStatusCode.OK, jsonHeaders())
                    }

                    path.endsWith("/actions/jobs/777") -> {
                        respond(JOB_STEPS_JSON, HttpStatusCode.OK, jsonHeaders())
                    }

                    path.endsWith("/graphql") -> {
                        respond("""{"data":{"addReaction":{"reaction":{"content":"ROCKET"}}}}""", HttpStatusCode.OK, jsonHeaders())
                    }

                    else -> {
                        respond("{}", HttpStatusCode.OK, jsonHeaders())
                    }
                }
            },
        ) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }

    private fun mockGithubUploadClient(): HttpClient =
        HttpClient(
            MockEngine { request ->
                when {
                    request.url.host == "uploads.github.com" -> {
                        respond("""{"url":"https://github.com/user-attachments/assets/a1"}""", HttpStatusCode.Created, jsonHeaders())
                    }

                    request.url.encodedPath.endsWith("/user/repos") -> {
                        respond("""{"id":999}""", HttpStatusCode.Created, jsonHeaders())
                    }

                    request.url.encodedPath.contains("/komi-assets/contents/") -> {
                        val rawUrl = "https://raw.githubusercontent.com/alice/komi-assets/main/uploads/202612/abc.png"
                        respond("""{"content":{"download_url":"$rawUrl"}}""", HttpStatusCode.Created, jsonHeaders())
                    }

                    else -> {
                        respond("{}", HttpStatusCode.OK, jsonHeaders())
                    }
                }
            },
        )

    private fun mockForgejoCheckpointClient(
        step1Count: AtomicInteger,
        step2Attempt: AtomicInteger,
        step3Attempt: AtomicInteger,
    ): HttpClient =
        HttpClient(
            MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    request.method == HttpMethod.Post && path.endsWith("/issues/5/comments") -> {
                        step1Count.incrementAndGet()
                        respond(
                            """{"id":501,"body":"Bug log","created_at":"2026-12-24T00:00:00Z"}""",
                            HttpStatusCode.Created,
                            jsonHeaders(),
                        )
                    }

                    request.method == HttpMethod.Post && path.endsWith("/issues/comments/501/assets") -> {
                        if (step2Attempt.incrementAndGet() == 1) {
                            respond("error", HttpStatusCode.InternalServerError)
                        } else {
                            respond(
                                """{"browser_download_url":"https://codeberg.org/attachments/img.png"}""",
                                HttpStatusCode.Created,
                                jsonHeaders(),
                            )
                        }
                    }

                    request.method == HttpMethod.Patch && path.endsWith("/issues/comments/501") -> {
                        if (step3Attempt.incrementAndGet() == 1) {
                            respond("error", HttpStatusCode.ServiceUnavailable)
                        } else {
                            val imgUrl = "https://codeberg.org/attachments/img.png"
                            val bodyJson =
                                """{"id":501,"body":"Bug log\n\n![shot.png]($imgUrl)","created_at":"2026-12-24T00:00:00Z"}"""
                            respond(bodyJson, HttpStatusCode.OK, jsonHeaders())
                        }
                    }

                    else -> {
                        respond("{}", HttpStatusCode.OK, jsonHeaders())
                    }
                }
            },
        )

    private fun jsonHeaders() = headersOf(HttpHeaders.ContentType, "application/json")

    private companion object {
        const val SAMPLE_MULTI_FILE_DIFF =
            """diff --git a/app/src/main/AndroidManifest.xml b/app/src/main/AndroidManifest.xml
index 111..222 100644
--- a/app/src/main/AndroidManifest.xml
+++ b/app/src/main/AndroidManifest.xml
@@ -1,4 +1,4 @@
 <manifest>
-    <uses-permission android:name="android.permission.READ_CONTACTS" />
+    <uses-permission android:name="android.permission.CAMERA" />
 </manifest>
diff --git "a/docs/my guide.md" "b/docs/my guide.md"
new file mode 100644
--- /dev/null
+++ "b/docs/my guide.md"
@@ -0,0 +1 @@
+Hello
"""

        const val CHECK_RUNS_JSON =
            """{"check_runs":[{"id":777,"name":"Build","conclusion":"failure",""" +
                """"app":{"slug":"github-actions"},"html_url":"https://github.com/o/r/runs/777"}]}"""

        const val JOB_STEPS_JSON =
            """{"id":777,"steps":[{"name":"Checkout","conclusion":"success"},{"name":"Run Detekt","conclusion":"failure"}]}"""
    }
}

private class EmptyHostTokenRepo : HostTokenRepository {
    override fun observeAll(): Flow<List<HostToken>> = MutableStateFlow(emptyList())

    override suspend fun get(host: String): HostToken? = null

    override suspend fun set(
        host: String,
        token: String,
        displayName: String?,
    ) = Unit

    override suspend fun delete(host: String) = Unit

    override suspend fun validate(
        host: String,
        token: String,
    ): Result<TokenValidation> = Result.success(TokenValidation(null, emptyList(), null))
}

private object NoOpRepoPagesLogger : KomiStoreLogger {
    override fun debug(message: String) = Unit

    override fun info(message: String) = Unit

    override fun warn(
        message: String,
        throwable: Throwable?,
    ) = Unit

    override fun error(
        message: String,
        throwable: Throwable?,
    ) = Unit
}
