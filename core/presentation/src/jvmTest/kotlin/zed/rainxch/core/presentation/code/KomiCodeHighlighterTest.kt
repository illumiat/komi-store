package zed.rainxch.core.presentation.code

import dev.snipme.highlights.model.SyntaxLanguage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KomiCodeHighlighterTest {
    @Test
    fun maps_extensions_highlights_lines_and_classifies_unified_diff() {
        assertEquals(SyntaxLanguage.KOTLIN, KomiCodeHighlighter.resolveLanguage("app/src/Main.kt"))
        assertEquals(SyntaxLanguage.DEFAULT, KomiCodeHighlighter.resolveLanguage("README.unknown"))

        val lines =
            KomiCodeHighlighter.highlightLines(
                code = "fun main() {\n    val count = 1\n}",
                filePath = "Main.kt",
                isDark = true,
            )
        assertEquals(3, lines.size)
        assertTrue(lines.first().text.contains("fun main"))

        assertEquals(DiffLineKind.FILE_HEADER, KomiCodeHighlighter.classifyDiffLine("diff --git a/a.kt b/a.kt"))
        assertEquals(DiffLineKind.FILE_HEADER, KomiCodeHighlighter.classifyDiffLine("+++ b/a.kt"))
        assertEquals(DiffLineKind.FILE_HEADER, KomiCodeHighlighter.classifyDiffLine("--- a/a.kt"))
        assertEquals(DiffLineKind.HUNK_HEADER, KomiCodeHighlighter.classifyDiffLine("@@ -1,2 +1,3 @@"))
        assertEquals(DiffLineKind.ADDITION, KomiCodeHighlighter.classifyDiffLine("+val added = true"))
        assertEquals(DiffLineKind.DELETION, KomiCodeHighlighter.classifyDiffLine("-val removed = false"))
        assertEquals(DiffLineKind.CONTEXT, KomiCodeHighlighter.classifyDiffLine(" val unchanged = 1"))
    }
}
