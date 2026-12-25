package zed.rainxch.core.presentation.code

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import dev.snipme.highlights.Highlights
import dev.snipme.highlights.model.ColorHighlight
import dev.snipme.highlights.model.SyntaxLanguage
import dev.snipme.highlights.model.SyntaxThemes

enum class DiffLineKind {
    CONTEXT,
    ADDITION,
    DELETION,
    HUNK_HEADER,
    FILE_HEADER,
}

object KomiCodeHighlighter {
    private const val RED_SHIFT = 16
    private const val GREEN_SHIFT = 8
    private const val BYTE_MASK = 0xFF
    private const val MAX_HIGHLIGHT_CHARS = 64 * 1024

    private val EXTENSION_LANGUAGE_MAP: Map<String, String> =
        mapOf(
            "kt" to "KOTLIN",
            "kts" to "KOTLIN",
            "java" to "JAVA",
            "js" to "JAVASCRIPT",
            "mjs" to "JAVASCRIPT",
            "cjs" to "JAVASCRIPT",
            "ts" to "TYPESCRIPT",
            "tsx" to "TYPESCRIPT",
            "py" to "PYTHON",
            "rs" to "RUST",
            "go" to "GO",
            "c" to "C",
            "h" to "C",
            "cpp" to "CPP",
            "cc" to "CPP",
            "cxx" to "CPP",
            "hpp" to "CPP",
            "cs" to "CSHARP",
            "swift" to "SWIFT",
            "dart" to "DART",
            "rb" to "RUBY",
            "sh" to "SHELL",
            "bash" to "SHELL",
            "zsh" to "SHELL",
            "sql" to "SQL",
            "pl" to "PERL",
        )

    fun resolveLanguage(filePath: String?): SyntaxLanguage {
        val ext =
            filePath
                ?.substringAfterLast('/')
                ?.substringAfterLast('.', missingDelimiterValue = "")
                ?.lowercase()
                .orEmpty()
        val mappedName = EXTENSION_LANGUAGE_MAP[ext] ?: return SyntaxLanguage.DEFAULT
        return SyntaxLanguage.getByName(mappedName) ?: SyntaxLanguage.DEFAULT
    }

    fun highlightCode(
        code: String,
        filePath: String?,
        isDark: Boolean,
    ): AnnotatedString {
        if (code.isEmpty() || code.length > MAX_HIGHLIGHT_CHARS) {
            return AnnotatedString(code)
        }
        val language = resolveLanguage(filePath)
        val highlights =
            runCatching {
                Highlights
                    .Builder()
                    .code(code)
                    .language(language)
                    .theme(SyntaxThemes.default(darkMode = isDark))
                    .build()
                    .getHighlights()
            }.getOrDefault(emptyList())

        return buildAnnotatedString {
            append(code)
            for (item in highlights) {
                if (item is ColorHighlight) {
                    val start = item.location.start.coerceIn(0, code.length)
                    val end = item.location.end.coerceIn(start, code.length)
                    if (end > start) {
                        addStyle(
                            style = SpanStyle(color = rgbToColor(item.rgb)),
                            start = start,
                            end = end,
                        )
                    }
                }
            }
        }
    }

    fun highlightLines(
        code: String,
        filePath: String?,
        isDark: Boolean,
    ): List<AnnotatedString> {
        val highlighted = highlightCode(code, filePath, isDark)
        if (code.isEmpty()) return emptyList()
        val result = ArrayList<AnnotatedString>()
        var lineStart = 0
        for (idx in code.indices) {
            if (code[idx] == '\n') {
                result += highlighted.subSequence(lineStart, idx)
                lineStart = idx + 1
            }
        }
        if (lineStart <= code.length) {
            result += highlighted.subSequence(lineStart, code.length)
        }
        return result
    }

    fun classifyDiffLine(line: String): DiffLineKind =
        when {
            line.startsWith("diff --git ") || line.startsWith("+++ ") || line.startsWith("--- ") -> {
                DiffLineKind.FILE_HEADER
            }

            line.startsWith("@@") -> {
                DiffLineKind.HUNK_HEADER
            }

            line.startsWith("+") -> {
                DiffLineKind.ADDITION
            }

            line.startsWith("-") -> {
                DiffLineKind.DELETION
            }

            else -> {
                DiffLineKind.CONTEXT
            }
        }

    fun diffLineBackground(
        kind: DiffLineKind,
        colorScheme: ColorScheme,
    ): Color =
        when (kind) {
            DiffLineKind.ADDITION -> colorScheme.tertiaryContainer
            DiffLineKind.DELETION -> colorScheme.errorContainer
            DiffLineKind.HUNK_HEADER -> colorScheme.secondaryContainer
            DiffLineKind.FILE_HEADER -> colorScheme.surfaceContainerHighest
            DiffLineKind.CONTEXT -> Color.Transparent
        }

    fun diffLineContentColor(
        kind: DiffLineKind,
        colorScheme: ColorScheme,
    ): Color =
        when (kind) {
            DiffLineKind.ADDITION -> colorScheme.onTertiaryContainer
            DiffLineKind.DELETION -> colorScheme.onErrorContainer
            DiffLineKind.HUNK_HEADER -> colorScheme.onSecondaryContainer
            DiffLineKind.FILE_HEADER -> colorScheme.onSurfaceVariant
            DiffLineKind.CONTEXT -> colorScheme.onSurface
        }

    private fun rgbToColor(rgb: Int): Color =
        Color(
            red = (rgb shr RED_SHIFT) and BYTE_MASK,
            green = (rgb shr GREEN_SHIFT) and BYTE_MASK,
            blue = rgb and BYTE_MASK,
        )
}
