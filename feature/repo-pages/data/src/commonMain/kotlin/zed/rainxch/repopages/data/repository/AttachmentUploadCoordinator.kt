package zed.rainxch.repopages.data.repository

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import zed.rainxch.core.data.network.ForgejoClientRegistry
import zed.rainxch.core.data.network.GatewayNetworkRunner
import zed.rainxch.core.data.scheduling.NetworkGateway
import zed.rainxch.core.data.scheduling.NetworkSource
import zed.rainxch.core.data.scheduling.NetworkTrafficClass
import zed.rainxch.core.domain.model.account.github.ForgeCapabilityGuard
import zed.rainxch.core.domain.model.account.github.RepoPermissions
import zed.rainxch.core.domain.scheduling.TaskDemand
import zed.rainxch.repopages.data.dto.CreateCommentRequest
import zed.rainxch.repopages.data.dto.IssueCommentDto
import zed.rainxch.repopages.data.mappers.toIssueComment
import zed.rainxch.repopages.domain.model.AttachmentPayload
import zed.rainxch.repopages.domain.model.AttachmentUploadOutcome
import zed.rainxch.repopages.domain.model.ForgejoAttachmentDraft
import zed.rainxch.repopages.domain.model.ForgejoAttachmentSubmitResult
import zed.rainxch.repopages.domain.model.IssueComment
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import kotlin.io.encoding.Base64
import kotlin.time.Clock

@Suppress("TooGenericExceptionCaught")
internal class AttachmentUploadCoordinator(
    private val githubClientProvider: () -> HttpClient,
    private val forgejoClientRegistry: ForgejoClientRegistry?,
    private val networkRunner: GatewayNetworkRunner,
    private val gateway: NetworkGateway?,
) {
    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

    @Suppress("LongParameterList", "ReturnCount")
    suspend fun uploadGithubAttachment(
        repoId: Long,
        viewerLogin: String,
        permissions: RepoPermissions?,
        attachment: AttachmentPayload,
        confirmedAssetsRepo: Boolean,
    ): AttachmentUploadOutcome {
        if (attachment.bytes.isEmpty() || attachment.bytes.size > MAX_ATTACHMENT_BYTES) {
            return AttachmentUploadOutcome.Failed("Attachment must be between 1 byte and 5 MB")
        }
        return try {
            if (ForgeCapabilityGuard.canUploadDirectUserAttachment(permissions)) {
                uploadGithubTrackA(repoId, attachment)
            } else if (!confirmedAssetsRepo) {
                AttachmentUploadOutcome.NeedsAssetsRepoConfirmation(
                    ownerLogin = viewerLogin,
                    repoName = AttachmentUploadOutcome.DEFAULT_ASSETS_REPO_NAME,
                )
            } else {
                uploadGithubTrackB(viewerLogin, attachment)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AttachmentUploadOutcome.Failed(e.message ?: "Attachment upload failed")
        }
    }

    @Suppress("ReturnCount")
    suspend fun submitForgejoCommentWithAttachment(draft: ForgejoAttachmentDraft): ForgejoAttachmentSubmitResult {
        if (draft.attachment.bytes.isEmpty() || draft.attachment.bytes.size > MAX_ATTACHMENT_BYTES) {
            return ForgejoAttachmentSubmitResult(null, draft, "Attachment must be between 1 byte and 5 MB")
        }
        val host =
            normalizeForgejoHost(draft.sourceHost)
                ?: return ForgejoAttachmentSubmitResult(null, draft, "Invalid Forgejo host")
        val registry =
            forgejoClientRegistry
                ?: return ForgejoAttachmentSubmitResult(null, draft, "Forgejo client registry unavailable")

        var checkpoint = draft
        return try {
            // Step 1: Create comment only when checkpoint has no pendingCommentId (prevents duplicate comments on retry).
            val commentId =
                checkpoint.pendingCommentId
                    ?: createForgejoPlaceholderComment(registry, host, checkpoint).also { createdId ->
                        checkpoint = checkpoint.copy(pendingCommentId = createdId)
                    }

            // Step 2: Upload attachment only when checkpoint has no uploadedImageUrl yet.
            val imageUrl =
                checkpoint.uploadedImageUrl
                    ?: uploadForgejoCommentAsset(registry, host, checkpoint, commentId).also { uploaded ->
                        checkpoint = checkpoint.copy(uploadedImageUrl = uploaded)
                    }

            // Step 3: Patch comment body with final Markdown image link.
            val finalBody = appendMarkdownImage(checkpoint.bodyText, checkpoint.attachment.fileName, imageUrl)
            val updated = patchForgejoComment(registry, host, checkpoint, commentId, finalBody)
            ForgejoAttachmentSubmitResult(comment = updated, updatedDraft = checkpoint)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ForgejoAttachmentSubmitResult(
                comment = null,
                updatedDraft = checkpoint,
                errorMessage = e.message ?: "Forgejo attachment submission failed",
            )
        }
    }

    private suspend fun uploadGithubTrackA(
        repoId: Long,
        attachment: AttachmentPayload,
    ): AttachmentUploadOutcome {
        val safeName = sanitizeFileName(attachment.fileName)
        val url =
            networkRunner.runGithubHttp(
                owner = OWNER,
                operationId = "upload-gh-track-a:$repoId",
                source = NetworkSource.Details,
                trafficClass = NetworkTrafficClass.InteractiveUi,
                demand = TaskDemand.ForegroundNeeded,
                userInitiated = true,
                request = {
                    githubClientProvider().post("https://uploads.github.com/user-attachments/assets") {
                        parameter("name", safeName)
                        parameter("repository_id", repoId)
                        contentType(ContentType.parse(attachment.mimeType))
                        setBody(attachment.bytes)
                    }
                },
                decode = { response ->
                    if (!response.status.isSuccess()) error("Track A upload HTTP ${response.status.value}")
                    val obj = json.parseToJsonElement(response.bodyAsText()) as? JsonObject
                    obj?.optUploadString("url")
                        ?: obj?.optUploadString("browser_download_url")
                        ?: error("Upload response missing asset URL")
                },
            )
        return AttachmentUploadOutcome.Uploaded(url, "![$safeName]($url)")
    }

    private suspend fun uploadGithubTrackB(
        viewerLogin: String,
        attachment: AttachmentPayload,
    ): AttachmentUploadOutcome {
        val owner = viewerLogin.trim()
        require(owner.isNotEmpty()) { "Authenticated username required for assets repository" }
        val repoName = AttachmentUploadOutcome.DEFAULT_ASSETS_REPO_NAME
        ensureAssetsRepositoryExists(repoName)

        val nowUtc = Instant.ofEpochMilli(Clock.System.now().toEpochMilliseconds()).atOffset(ZoneOffset.UTC)
        val yyyyMM = "${nowUtc.year}${nowUtc.monthValue.toString().padStart(2, '0')}"
        val ext =
            attachment.fileName
                .substringAfterLast('.', "png")
                .lowercase()
                .filter { it.isLetterOrDigit() }
                .ifEmpty { "png" }
        val hash12 = sha256Prefix12(attachment.bytes)
        val repoPath = "uploads/$yyyyMM/$hash12.$ext"
        val putPayload =
            buildJsonObject {
                put("message", "Upload attachment $hash12.$ext")
                put("content", Base64.encode(attachment.bytes))
            }.toString()

        val imageUrl =
            networkRunner.runGithubHttp(
                owner = OWNER,
                operationId = "upload-gh-track-b:$hash12",
                source = NetworkSource.Details,
                trafficClass = NetworkTrafficClass.InteractiveUi,
                demand = TaskDemand.ForegroundNeeded,
                userInitiated = true,
                request = {
                    githubClientProvider().put("https://api.github.com/repos/$owner/$repoName/contents/$repoPath") {
                        contentType(ContentType.Application.Json)
                        setBody(putPayload)
                    }
                },
                decode = { response ->
                    val deterministicUrl = "https://raw.githubusercontent.com/$owner/$repoName/main/$repoPath"
                    when {
                        response.status == HttpStatusCode.UnprocessableEntity -> {
                            // Content-addressed path already exists in the assets repo: reuse idempotently.
                            deterministicUrl
                        }

                        !response.status.isSuccess() -> {
                            error("Track B upload HTTP ${response.status.value}")
                        }

                        else -> {
                            val root = json.parseToJsonElement(response.bodyAsText()) as? JsonObject
                            val contentObj = root?.get("content") as? JsonObject
                            contentObj?.optUploadString("download_url") ?: deterministicUrl
                        }
                    }
                },
            )
        val safeName = sanitizeFileName(attachment.fileName)
        return AttachmentUploadOutcome.Uploaded(imageUrl, "![$safeName]($imageUrl)")
    }

    private suspend fun ensureAssetsRepositoryExists(repoName: String) {
        val createPayload =
            buildJsonObject {
                put("name", repoName)
                put("private", false)
                put("auto_init", true)
                put("description", "Public image assets uploaded from Komi Store")
            }.toString()
        networkRunner.runGithubHttp(
            owner = OWNER,
            operationId = "upload-gh-create-assets-repo",
            source = NetworkSource.Details,
            trafficClass = NetworkTrafficClass.InteractiveUi,
            demand = TaskDemand.ForegroundNeeded,
            userInitiated = true,
            request = {
                githubClientProvider().post("https://api.github.com/user/repos") {
                    contentType(ContentType.Application.Json)
                    setBody(createPayload)
                }
            },
            decode = { response ->
                // 422 UnprocessableEntity means the assets repo already exists; continue safely.
                val existsOrCreated = response.status.isSuccess() || response.status == HttpStatusCode.UnprocessableEntity
                if (!existsOrCreated) error("Create assets repo HTTP ${response.status.value}")
            },
        )
    }

    private suspend fun createForgejoPlaceholderComment(
        registry: ForgejoClientRegistry,
        host: String,
        draft: ForgejoAttachmentDraft,
    ): Long =
        networkRunner.runHostHttp(
            host = host,
            credentialGroup = gateway?.forgejoCredentialGroup(host) ?: "forgejo:$host:anon",
            sourceKey = host,
            owner = OWNER,
            operationId = "upload-fj-step1:$host:${draft.issueNumber}",
            source = NetworkSource.Details,
            trafficClass = NetworkTrafficClass.InteractiveUi,
            demand = TaskDemand.ForegroundNeeded,
            userInitiated = true,
            request = {
                val client = registry.clientFor(host)
                client.httpClient.post("${client.apiBaseUrl}/repos/${draft.owner}/${draft.repo}/issues/${draft.issueNumber}/comments") {
                    contentType(ContentType.Application.Json)
                    setBody(CreateCommentRequest(body = draft.bodyText.ifBlank { "Uploading attachment..." }))
                }
            },
            decode = { response ->
                if (!response.status.isSuccess()) error("Forgejo step 1 comment HTTP ${response.status.value}")
                response.body<IssueCommentDto>().id
            },
        )

    private suspend fun uploadForgejoCommentAsset(
        registry: ForgejoClientRegistry,
        host: String,
        draft: ForgejoAttachmentDraft,
        commentId: Long,
    ): String {
        val safeName = sanitizeFileName(draft.attachment.fileName)
        return networkRunner.runHostHttp(
            host = host,
            credentialGroup = gateway?.forgejoCredentialGroup(host) ?: "forgejo:$host:anon",
            sourceKey = host,
            owner = OWNER,
            operationId = "upload-fj-step2:$host:$commentId",
            source = NetworkSource.Details,
            trafficClass = NetworkTrafficClass.InteractiveUi,
            demand = TaskDemand.ForegroundNeeded,
            userInitiated = true,
            request = {
                val client = registry.clientFor(host)
                client.httpClient.post("${client.apiBaseUrl}/repos/${draft.owner}/${draft.repo}/issues/comments/$commentId/assets") {
                    setBody(
                        MultiPartFormDataContent(
                            formData {
                                append(
                                    key = "attachment",
                                    value = draft.attachment.bytes,
                                    headers =
                                        Headers.build {
                                            append(HttpHeaders.ContentType, draft.attachment.mimeType)
                                            append(HttpHeaders.ContentDisposition, "filename=\"$safeName\"")
                                        },
                                )
                            },
                        ),
                    )
                }
            },
            decode = { response ->
                if (!response.status.isSuccess()) error("Forgejo step 2 asset HTTP ${response.status.value}")
                val obj = json.parseToJsonElement(response.bodyAsText()) as? JsonObject
                obj?.optUploadString("browser_download_url") ?: error("Forgejo asset response missing browser_download_url")
            },
        )
    }

    private suspend fun patchForgejoComment(
        registry: ForgejoClientRegistry,
        host: String,
        draft: ForgejoAttachmentDraft,
        commentId: Long,
        finalBody: String,
    ): IssueComment =
        networkRunner.runHostHttp(
            host = host,
            credentialGroup = gateway?.forgejoCredentialGroup(host) ?: "forgejo:$host:anon",
            sourceKey = host,
            owner = OWNER,
            operationId = "upload-fj-step3:$host:$commentId",
            source = NetworkSource.Details,
            trafficClass = NetworkTrafficClass.InteractiveUi,
            demand = TaskDemand.ForegroundNeeded,
            userInitiated = true,
            request = {
                val client = registry.clientFor(host)
                client.httpClient.patch("${client.apiBaseUrl}/repos/${draft.owner}/${draft.repo}/issues/comments/$commentId") {
                    contentType(ContentType.Application.Json)
                    setBody(CreateCommentRequest(body = finalBody))
                }
            },
            decode = { response ->
                if (!response.status.isSuccess()) error("Forgejo step 3 patch HTTP ${response.status.value}")
                response.body<IssueCommentDto>().toIssueComment()
            },
        )

    private companion object {
        const val OWNER = "AttachmentUpload"
        const val MAX_ATTACHMENT_BYTES = 5 * 1024 * 1024
    }
}

private const val SHA_PREFIX_HEX_LEN = 12
private const val HEX_MASK = 0xFF
private const val HEX_RADIX = 16
private const val TWO_DIGIT_MIN = 0x10

private fun appendMarkdownImage(
    bodyText: String,
    fileName: String,
    imageUrl: String,
): String {
    val snippet = "![${sanitizeFileName(fileName)}]($imageUrl)"
    return if (bodyText.isBlank()) snippet else "${bodyText.trimEnd()}\n\n$snippet"
}

private fun sanitizeFileName(raw: String): String =
    raw
        .substringAfterLast('/')
        .substringAfterLast('\\')
        .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
        .ifBlank { "attachment.png" }

private fun sha256Prefix12(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
    return buildString(SHA_PREFIX_HEX_LEN) {
        for (byte in digest) {
            if (length >= SHA_PREFIX_HEX_LEN) break
            val value = byte.toInt() and HEX_MASK
            if (value < TWO_DIGIT_MIN) append('0')
            append(value.toString(HEX_RADIX))
        }
    }
}

private fun JsonObject.optUploadString(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
