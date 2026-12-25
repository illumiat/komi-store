package zed.rainxch.core.data.translation

import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Parameters
import io.ktor.http.isSuccess
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import zed.rainxch.core.domain.translation.TranslationResult

internal class LibreTranslator(
    private val httpClient: () -> HttpClient,
    private val json: Json,
    private val baseUrl: String,
    private val apiKey: String?,
) : Translator {
    override val maxChunkSize: Int = MAX_CHUNK_SIZE

    override suspend fun translate(
        text: String,
        targetLanguage: String,
        sourceLanguage: String,
    ): TranslationResult {
        if (baseUrl.isBlank()) {
            throw TranslationProviderNotConfiguredException("LibreTranslate instance URL not configured")
        }

        val target = requireTargetLanguageCode(targetLanguage)
        val source = mapSourceLanguageCode(sourceLanguage)
        val endpoint = baseUrl.trimEnd('/') + "/translate"

        val response =
            httpClient().submitForm(
                url = endpoint,
                formParameters =
                    Parameters.build {
                        append("q", text)
                        append("source", source)
                        append("target", target)
                        append("format", "text")
                        if (!apiKey.isNullOrBlank()) append("api_key", apiKey)
                    },
            )

        val body = response.bodyAsText()
        if (!response.status.isSuccess()) {
            throw TranslationRequestException(
                "LibreTranslate HTTP ${response.status.value}: ${extractError(body) ?: body.take(MAX_ERROR_SNIPPET)}",
            )
        }

        return parseResponse(parseJsonObject(body))
    }

    private fun requireTargetLanguageCode(targetLanguage: String): String =
        mapTargetLanguageCode(targetLanguage)
            ?: throw TranslationRequestException("LibreTranslate target language required (got '$targetLanguage')")

    private fun extractError(body: String): String? =
        runCatching {
            json
                .parseToJsonElement(body)
                .jsonObject["error"]
                ?.jsonPrimitive
                ?.content
        }.getOrNull()

    private fun parseJsonObject(body: String): JsonObject =
        try {
            json.parseToJsonElement(body).jsonObject
        } catch (e: SerializationException) {
            throw TranslationRequestException(
                "LibreTranslate returned non-JSON response: ${body.take(MAX_ERROR_SNIPPET)}",
                e,
            )
        }

    private fun parseResponse(root: JsonObject): TranslationResult {
        root["error"]?.jsonPrimitive?.content?.let { msg ->
            throw TranslationRequestException("LibreTranslate error: $msg")
        }
        val translation =
            root["translatedText"]?.jsonPrimitive?.content
                ?: throw TranslationRequestException("LibreTranslate response missing translatedText")
        val detected =
            root["detectedLanguage"]
                ?.jsonObject
                ?.get("language")
                ?.jsonPrimitive
                ?.content
                ?.takeIf { it.isNotBlank() }

        return TranslationResult(
            translatedText = translation,
            detectedSourceLanguage = detected,
        )
    }

    private fun mapSourceLanguageCode(code: String): String =
        when (code.lowercase()) {
            "", "auto" -> "auto"
            "zh-cn", "zh-hans" -> "zh"
            "zh-tw", "zh-hant" -> "zt"
            else -> code.lowercase().substringBefore('-')
        }

    private fun mapTargetLanguageCode(code: String): String? =
        when (code.lowercase()) {
            "", "auto" -> null
            "zh-cn", "zh-hans" -> "zh"
            "zh-tw", "zh-hant" -> "zt"
            else -> code.lowercase().substringBefore('-')
        }

    private companion object {
        const val MAX_CHUNK_SIZE = 2_000
        const val MAX_ERROR_SNIPPET = 200
    }
}
