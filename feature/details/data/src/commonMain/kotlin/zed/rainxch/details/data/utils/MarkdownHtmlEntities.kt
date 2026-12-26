package zed.rainxch.details.data.utils

private val ALT_NEWLINE_REGEX = Regex("""[\r\n]+""")

internal fun sanitizeImageAlt(alt: String): String =
    alt
        .replace('[', '(')
        .replace(']', ')')
        .replace(ALT_NEWLINE_REGEX, " ")
        .trim()

internal fun hasUnclosedImageAlt(
    text: String,
    lineStart: Int,
    offset: Int,
): Boolean {
    var depth = 0
    var inImgAlt = false
    var i = lineStart
    while (i < offset) {
        val ch = text[i]
        when {
            !inImgAlt && ch == '!' && i + 1 < offset && text[i + 1] == '[' -> {
                inImgAlt = true
                depth = 1
                i += 2
                continue
            }

            inImgAlt && ch == '[' -> {
                depth++
            }

            inImgAlt && ch == ']' -> {
                depth--
                if (depth == 0) inImgAlt = false
            }
        }
        i++
    }
    return inImgAlt
}

internal object HtmlCommentStripper {
    private const val COMMENT_OPEN = "<!--"
    private const val COMMENT_CLOSE = "-->"
    private const val MIN_FENCE_LEN = 3
    private const val MAX_FENCE_INDENT = 3

    fun stripOutsideCodeFences(markdown: String): String {
        if (!markdown.contains(COMMENT_OPEN)) return markdown
        val lines = markdown.split('\n')
        val out = ArrayList<String>(lines.size)
        var openFenceChar: Char? = null
        var openFenceLen = 0
        var inComment = false

        for (rawLine in lines) {
            val line = rawLine.trimEnd('\r')
            val startedFence = if (openFenceChar == null && !inComment) parseOpeningFence(line) else null
            if (openFenceChar != null) {
                out += line
                if (isClosingFence(line, openFenceChar, openFenceLen)) {
                    openFenceChar = null
                    openFenceLen = 0
                }
            } else if (startedFence != null) {
                openFenceChar = startedFence.first
                openFenceLen = startedFence.second
                out += line
            } else {
                val (cleaned, nextInComment, dropLine) = stripLine(line, inComment)
                inComment = nextInComment
                if (!dropLine) out += cleaned
            }
        }
        return out.joinToString("\n")
    }

    private fun parseOpeningFence(line: String): Pair<Char, Int>? {
        var indent = 0
        while (indent < line.length && indent <= MAX_FENCE_INDENT && line[indent] == ' ') indent++
        val validStart = indent <= MAX_FENCE_INDENT && indent < line.length
        val ch = if (validStart) line[indent] else '\u0000'
        if (!validStart || (ch != '`' && ch != '~')) return null
        var len = 0
        while (indent + len < line.length && line[indent + len] == ch) len++
        val infoPart = line.substring(indent + len)
        val valid = len >= MIN_FENCE_LEN && (ch != '`' || '`' !in infoPart)
        return if (valid) ch to len else null
    }

    private fun isClosingFence(
        line: String,
        fenceChar: Char,
        fenceLen: Int,
    ): Boolean {
        var indent = 0
        while (indent < line.length && indent <= MAX_FENCE_INDENT && line[indent] == ' ') indent++
        if (indent > MAX_FENCE_INDENT || indent >= line.length) return false
        var len = 0
        while (indent + len < line.length && line[indent + len] == fenceChar) len++
        return len >= fenceLen && line.substring(indent + len).isBlank()
    }

    private fun stripLine(
        line: String,
        startInComment: Boolean,
    ): Triple<String, Boolean, Boolean> {
        val sb = StringBuilder(line.length)
        var inComment = startInComment
        var hadComment = startInComment
        var i = 0
        while (i < line.length) {
            if (inComment) {
                val closeIdx = line.indexOf(COMMENT_CLOSE, i)
                if (closeIdx < 0) {
                    i = line.length
                } else {
                    i = closeIdx + COMMENT_CLOSE.length
                    inComment = false
                }
            } else if (line[i] == '`') {
                val spanEnd = findInlineCodeSpanEnd(line, i)
                sb.append(line, i, spanEnd)
                i = spanEnd
            } else if (line.startsWith(COMMENT_OPEN, i)) {
                inComment = true
                hadComment = true
                i += COMMENT_OPEN.length
            } else {
                sb.append(line[i])
                i++
            }
        }
        val cleaned = sb.toString()
        val dropLine = hadComment && cleaned.isBlank()
        return Triple(cleaned, inComment, dropLine)
    }

    private fun findInlineCodeSpanEnd(
        line: String,
        start: Int,
    ): Int {
        var tickCount = 0
        while (start + tickCount < line.length && line[start + tickCount] == '`') tickCount++
        var i = start + tickCount
        while (i < line.length) {
            if (line[i] == '`') {
                var closeCount = 0
                while (i + closeCount < line.length && line[i + closeCount] == '`') closeCount++
                if (closeCount == tickCount) return i + closeCount
                i += closeCount
            } else {
                i++
            }
        }
        return start + tickCount
    }
}

internal val HTML_ENTITIES: Map<String, String> =
    mapOf(
        "&amp;" to "&",
        "&lt;" to "<",
        "&gt;" to ">",
        "&quot;" to "\"",
        "&apos;" to "'",
        "&#39;" to "'",
        "&nbsp;" to " ",
        "&ensp;" to " ",
        "&emsp;" to " ",
        "&thinsp;" to " ",
        "&hellip;" to "\u2026",
        "&mdash;" to "\u2014",
        "&ndash;" to "\u2013",
        "&laquo;" to "\u00AB",
        "&raquo;" to "\u00BB",
        "&ldquo;" to "\u201C",
        "&rdquo;" to "\u201D",
        "&lsquo;" to "\u2018",
        "&rsquo;" to "\u2019",
        "&sbquo;" to "\u201A",
        "&bdquo;" to "\u201E",
        "&bull;" to "\u2022",
        "&middot;" to "\u00B7",
        "&sect;" to "\u00A7",
        "&para;" to "\u00B6",
        "&times;" to "\u00D7",
        "&divide;" to "\u00F7",
        "&plusmn;" to "\u00B1",
        "&deg;" to "\u00B0",
        "&micro;" to "\u00B5",
        "&fnof;" to "\u0192",
        "&infin;" to "\u221E",
        "&asymp;" to "\u2248",
        "&ne;" to "\u2260",
        "&le;" to "\u2264",
        "&ge;" to "\u2265",
        "&larr;" to "\u2190",
        "&rarr;" to "\u2192",
        "&uarr;" to "\u2191",
        "&darr;" to "\u2193",
        "&harr;" to "\u2194",
        "&lArr;" to "\u21D0",
        "&rArr;" to "\u21D2",
        "&copy;" to "\u00A9",
        "&reg;" to "\u00AE",
        "&trade;" to "\u2122",
        "&euro;" to "\u20AC",
        "&pound;" to "\u00A3",
        "&yen;" to "\u00A5",
        "&cent;" to "\u00A2",
    )

internal val SUPERSCRIPTS: Map<Char, Char> =
    mapOf(
        '0' to '\u2070',
        '1' to '\u00B9',
        '2' to '\u00B2',
        '3' to '\u00B3',
        '4' to '\u2074',
        '5' to '\u2075',
        '6' to '\u2076',
        '7' to '\u2077',
        '8' to '\u2078',
        '9' to '\u2079',
        '+' to '\u207A',
        '-' to '\u207B',
        '=' to '\u207C',
        '(' to '\u207D',
        ')' to '\u207E',
        'n' to '\u207F',
        'i' to '\u2071',
    )

internal val SUBSCRIPTS: Map<Char, Char> =
    mapOf(
        '0' to '\u2080',
        '1' to '\u2081',
        '2' to '\u2082',
        '3' to '\u2083',
        '4' to '\u2084',
        '5' to '\u2085',
        '6' to '\u2086',
        '7' to '\u2087',
        '8' to '\u2088',
        '9' to '\u2089',
        '+' to '\u208A',
        '-' to '\u208B',
        '=' to '\u208C',
        '(' to '\u208D',
        ')' to '\u208E',
        'a' to '\u2090',
        'e' to '\u2091',
        'o' to '\u2092',
        'x' to '\u2093',
        'h' to '\u2095',
        'k' to '\u2096',
        'l' to '\u2097',
        'm' to '\u2098',
        'n' to '\u2099',
        'p' to '\u209A',
        's' to '\u209B',
        't' to '\u209C',
    )
