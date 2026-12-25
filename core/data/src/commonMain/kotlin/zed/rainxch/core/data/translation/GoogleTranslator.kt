package zed.rainxch.core.data.translation

import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Parameters
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import zed.rainxch.core.domain.translation.TranslationResult

internal class GoogleTranslator(
    private val httpClient: () -> HttpClient,
    private val json: Json,
) : Translator {
    override val maxChunkSize: Int = MAX_CHUNK_SIZE

    override suspend fun translate(
        text: String,
        targetLanguage: String,
        sourceLanguage: String,
    ): TranslationResult {
        val body =
            httpClient()
                .submitForm(
                    url = ENDPOINT_URL,
                    formParameters =
                        Parameters.build {
                            append("client", "gtx")
                            append("sl", sourceLanguage)
                            append("tl", targetLanguage)
                            append("dt", "t")
                            append("q", text)
                        },
                ).bodyAsText()

        val root = json.parseToJsonElement(body).jsonArray
        val segments = root[0].jsonArray
        val translated =
            segments.joinToString("") { segment ->
                segment.jsonArray[0].jsonPrimitive.content
            }
        val detected = runCatching { root[2].jsonPrimitive.content }.getOrNull()

        return TranslationResult(
            translatedText = translated,
            detectedSourceLanguage = detected,
        )
    }

    private companion object {
        const val MAX_CHUNK_SIZE = 4_500
        const val ENDPOINT_URL = "https://translate.googleapis.com/translate_a/single"
    }
}
