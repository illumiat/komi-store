package zed.rainxch.core.data.translation

import java.security.MessageDigest

internal object TranslationTextSupport {
    const val BATCH_DELIMITER = "\n<<<KM_TR_SEP>>>\n"
    private const val CJK_THRESHOLD = 0.30f
    private const val JAPANESE_KANA_THRESHOLD = 0.15f
    private const val HANGUL_THRESHOLD = 0.25f
    private const val CYRILLIC_THRESHOLD = 0.30f
    private const val ASCII_LATIN_THRESHOLD = 0.85f
    private const val HEX_MASK = 0xff
    private const val HEX_TWO_DIGIT_MIN = 0x10
    private const val HEX_RADIX = 16
    private const val MAX_BATCH_ITEMS = 12

    private val FENCED_CODE_REGEX = Regex("```[\\s\\S]*?```", RegexOption.MULTILINE)
    private val SELF_CLOSING_TAG_REGEX = Regex("<[^/!][a-zA-Z0-9]*[^>]*?/>")
    private val MEDIA_BLOCK_REGEX =
        Regex("<(a|img|picture|source|video|audio|svg)\\b[^>]*>[\\s\\S]*?</\\1>", RegexOption.IGNORE_CASE)
    private val IMG_TAG_REGEX = Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val MARKDOWN_LINK_URL_REGEX = Regex("\\]\\(([^)]+)\\)")
    private val RAW_URL_REGEX = Regex("https?://[^\\s<>\")]+")
    private val GFM_ALERT_REGEX = Regex("\\[!(?:NOTE|TIP|IMPORTANT|WARNING|CAUTION)\\]", RegexOption.IGNORE_CASE)
    private val BATCH_SPLIT_REGEX = Regex("""\s*<<<\s*KM_TR_SEP\s*>>>\s*""")

    data class TranslationProtection(
        val maskedText: String,
        val spans: List<String>,
    )

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.encodeToByteArray())
        return buildString(digest.size * 2) {
            for (byte in digest) {
                val value = byte.toInt() and HEX_MASK
                if (value < HEX_TWO_DIGIT_MIN) append('0')
                append(value.toString(HEX_RADIX))
            }
        }
    }

    fun protectFromTranslation(text: String): TranslationProtection {
        val spans = mutableListOf<String>()
        var masked = FENCED_CODE_REGEX.replace(text) { replaceWithMarker(spans, it.value) }
        masked = SELF_CLOSING_TAG_REGEX.replace(masked) { replaceWithMarker(spans, it.value) }
        masked = MEDIA_BLOCK_REGEX.replace(masked) { replaceWithMarker(spans, it.value) }
        masked = IMG_TAG_REGEX.replace(masked) { replaceWithMarker(spans, it.value) }
        masked =
            MARKDOWN_LINK_URL_REGEX.replace(masked) { match ->
                "](" + replaceWithMarker(spans, match.groupValues[1]) + ")"
            }
        masked = RAW_URL_REGEX.replace(masked) { replaceWithMarker(spans, it.value) }
        masked = GFM_ALERT_REGEX.replace(masked) { replaceWithMarker(spans, it.value) }
        return TranslationProtection(masked, spans)
    }

    fun restoreProtectedSpans(
        translated: String,
        spans: List<String>,
    ): String {
        if (spans.isEmpty()) return translated
        var result = translated
        spans.forEachIndexed { index, original ->
            val pattern = Regex("⟦\\s*TR_\\s*${index}\\s*_END\\s*⟧")
            result = pattern.replaceFirst(result, Regex.escapeReplacement(original))
        }
        return result
    }

    fun chunkText(
        text: String,
        maxChunkSize: Int,
    ): List<Pair<String, String>> {
        val paragraphs = text.split("\n\n")
        val chunks = mutableListOf<Pair<String, String>>()
        val currentChunk = StringBuilder()

        for (paragraph in paragraphs) {
            if (paragraph.length > maxChunkSize) {
                if (currentChunk.isNotEmpty()) {
                    chunks.add(Pair(currentChunk.toString(), "\n\n"))
                    currentChunk.clear()
                }
                chunkLargeParagraph(paragraph, chunks, maxChunkSize)
            } else if (currentChunk.length + paragraph.length + 2 > maxChunkSize) {
                chunks.add(Pair(currentChunk.toString(), "\n\n"))
                currentChunk.clear()
                currentChunk.append(paragraph)
            } else {
                if (currentChunk.isNotEmpty()) currentChunk.append("\n\n")
                currentChunk.append(paragraph)
            }
        }

        if (currentChunk.isNotEmpty()) {
            chunks.add(Pair(currentChunk.toString(), "\n\n"))
        }
        return chunks
    }

    fun splitBatchOutput(
        translatedBatch: String,
        expectedCount: Int,
    ): List<String>? {
        val parts = translatedBatch.split(BATCH_SPLIT_REGEX).map { it.trim() }
        return if (parts.size == expectedCount && parts.all { it.isNotEmpty() }) parts else null
    }

    fun packShortBatches(
        entries: List<Pair<String, String>>,
        maxChunkSize: Int,
    ): List<List<Pair<String, String>>> {
        if (entries.isEmpty()) return emptyList()
        val batches = mutableListOf<List<Pair<String, String>>>()
        var current = mutableListOf<Pair<String, String>>()
        var currentChars = 0

        for (entry in entries) {
            val added = entry.second.length + BATCH_DELIMITER.length
            val exceedsChars = current.isNotEmpty() && currentChars + added > maxChunkSize
            val exceedsCount = current.size >= MAX_BATCH_ITEMS
            if (exceedsChars || exceedsCount) {
                batches += current
                current = mutableListOf()
                currentChars = 0
            }
            current += entry
            currentChars += added
        }
        if (current.isNotEmpty()) batches += current
        return batches
    }

    fun looksLikeTargetLanguage(
        text: String,
        targetLanguage: String,
    ): Boolean {
        val letters = text.filter { it.isLetter() }
        if (letters.isEmpty()) return true
        val primary = targetLanguage.lowercase().substringBefore('-')
        val total = letters.length.toFloat()
        return when (primary) {
            "zh" -> letters.count(::isCjkIdeograph) / total >= CJK_THRESHOLD
            "ja" -> letters.count(::isJapaneseKana) / total >= JAPANESE_KANA_THRESHOLD
            "ko" -> letters.count(::isHangul) / total >= HANGUL_THRESHOLD
            "ru", "uk" -> letters.count(::isCyrillic) / total >= CYRILLIC_THRESHOLD
            "en" -> letters.count(::isAsciiLatin) / total >= ASCII_LATIN_THRESHOLD
            else -> false
        }
    }
}

private fun replaceWithMarker(
    spans: MutableList<String>,
    value: String,
): String {
    val index = spans.size
    spans += value
    return "⟦TR_${index}_END⟧"
}

private fun chunkLargeParagraph(
    paragraph: String,
    chunks: MutableList<Pair<String, String>>,
    maxChunkSize: Int,
) {
    val lines = paragraph.split("\n")
    val currentChunk = StringBuilder()

    for (line in lines) {
        if (line.length > maxChunkSize) {
            if (currentChunk.isNotEmpty()) {
                chunks.add(Pair(currentChunk.toString(), "\n"))
                currentChunk.clear()
            }
            var start = 0
            while (start < line.length) {
                val end = minOf(start + maxChunkSize, line.length)
                chunks.add(Pair(line.substring(start, end), ""))
                start = end
            }
        } else if (currentChunk.length + line.length + 1 > maxChunkSize) {
            chunks.add(Pair(currentChunk.toString(), "\n"))
            currentChunk.clear()
            currentChunk.append(line)
        } else {
            if (currentChunk.isNotEmpty()) currentChunk.append("\n")
            currentChunk.append(line)
        }
    }

    if (currentChunk.isNotEmpty()) {
        chunks.add(Pair(currentChunk.toString(), "\n"))
    }
}

private fun isCjkIdeograph(ch: Char): Boolean = ch in '\u4E00'..'\u9FFF' || ch in '\u3400'..'\u4DBF'

private fun isJapaneseKana(ch: Char): Boolean = ch in '\u3040'..'\u309F' || ch in '\u30A0'..'\u30FF'

private fun isHangul(ch: Char): Boolean = ch in '\uAC00'..'\uD7AF'

private fun isCyrillic(ch: Char): Boolean = ch in '\u0400'..'\u04FF'

private fun isAsciiLatin(ch: Char): Boolean = ch in 'a'..'z' || ch in 'A'..'Z'

internal fun sha256Hex(input: String): String = TranslationTextSupport.sha256Hex(input)
