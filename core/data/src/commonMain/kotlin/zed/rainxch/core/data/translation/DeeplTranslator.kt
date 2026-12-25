package zed.rainxch.core.data.translation

import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import io.ktor.http.isSuccess
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import zed.rainxch.core.domain.translation.TranslationResult

internal class DeeplTranslator(
    private val httpClient: () -> HttpClient,
    private val json: Json,
    private val authKey: String,
) : Translator {
    override val maxChunkSize: Int = MAX_CHUNK_SIZE

    override suspend fun translate(
        text: String,
        targetLanguage: String,
        sourceLanguage: String,
    ): TranslationResult {
        if (authKey.isBlank()) {
            throw TranslationProviderNotConfiguredException("DeepL auth key not configured")
        }

        val host = if (authKey.endsWith(":fx")) FREE_HOST else PAID_HOST
        val target = mapLanguageCode(targetLanguage)
        val source = mapSourceLanguageCode(sourceLanguage)

        val response =
            httpClient().submitForm(
                url = "$host/v2/translate",
                formParameters =
                    Parameters.build {
                        append("text", text)
                        append("target_lang", target)
                        if (source != null) append("source_lang", source)
                        append("preserve_formatting", "1")
                    },
            ) {
                header(HttpHeaders.Authorization, "DeepL-Auth-Key $authKey")
            }

        val body = response.bodyAsText()
        if (!response.status.isSuccess()) {
            throw TranslationRequestException(
                "DeepL HTTP ${response.status.value}: ${extractErrorMessage(body) ?: body.take(MAX_ERROR_SNIPPET)}",
            )
        }

        return parseResponse(parseJsonObject(body))
    }

    private fun extractErrorMessage(body: String): String? =
        runCatching {
            json
                .parseToJsonElement(body)
                .jsonObject["message"]
                ?.jsonPrimitive
                ?.content
        }.getOrNull()

    private fun parseJsonObject(body: String): JsonObject =
        try {
            json.parseToJsonElement(body).jsonObject
        } catch (e: SerializationException) {
            throw TranslationRequestException("DeepL returned non-JSON response: ${body.take(MAX_ERROR_SNIPPET)}", e)
        }

    private fun parseResponse(root: JsonObject): TranslationResult {
        val translations = root["translations"]?.jsonArray
        val errorMessage = root["message"]?.jsonPrimitive?.content
        val first =
            translations?.firstOrNull()?.jsonObject
                ?: throw TranslationRequestException(
                    "DeepL ${errorMessage?.let { "error: $it" } ?: "response missing translations"}",
                )
        val translation =
            first["text"]?.jsonPrimitive?.content
                ?: throw TranslationRequestException("DeepL response missing translation text")
        val detected =
            first["detected_source_language"]
                ?.jsonPrimitive
                ?.content
                ?.lowercase()
                ?.takeIf { it.isNotBlank() }

        return TranslationResult(
            translatedText = translation,
            detectedSourceLanguage = detected,
        )
    }

    private fun mapLanguageCode(code: String): String =
        when (code.lowercase()) {
            "en" -> "EN-US"
            "pt" -> "PT-PT"
            "pt-br" -> "PT-BR"
            "zh", "zh-cn", "zh-hans" -> "ZH-HANS"
            "zh-tw", "zh-hant" -> "ZH-HANT"
            else -> code.uppercase()
        }

    private fun mapSourceLanguageCode(code: String): String? =
        when (code.lowercase()) {
            "", "auto" -> null
            "zh", "zh-cn", "zh-hans", "zh-tw", "zh-hant" -> "ZH"
            "pt-br", "pt" -> "PT"
            else -> code.uppercase().substringBefore('-')
        }

    private companion object {
        const val MAX_CHUNK_SIZE = 30_000
        const val MAX_ERROR_SNIPPET = 200
        const val FREE_HOST = "https://api-free.deepl.com"
        const val PAID_HOST = "https://api.deepl.com"
    }
}
