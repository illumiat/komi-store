package zed.rainxch.repopages.domain.utils

internal fun parseGitHeaderPaths(rest: String): Pair<String, String> {
    val tokens = tokenizeHeaderPaths(rest.trim())
    val first = tokens.getOrNull(0).orEmpty().removePrefix("a/")
    val second = tokens.getOrNull(1).orEmpty().removePrefix("b/")
    return first to second
}

internal fun cleanMarkerPath(raw: String): String? {
    val unquoted = unquoteGitPath(raw)
    return when {
        unquoted == "/dev/null" -> null
        unquoted.startsWith("a/") -> unquoted.removePrefix("a/")
        unquoted.startsWith("b/") -> unquoted.removePrefix("b/")
        else -> unquoted
    }
}

internal fun unquoteGitPath(raw: String): String =
    if (raw.length >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
        raw.substring(1, raw.length - 1).replace("\\\"", "\"").replace("\\\\", "\\")
    } else {
        raw
    }

private fun tokenizeHeaderPaths(input: String): List<String> {
    if (!input.contains('"')) {
        val marker = input.indexOf(" b/")
        return if (marker > 0) {
            listOf(input.substring(0, marker), input.substring(marker + 1))
        } else {
            input.split(' ').filter { it.isNotEmpty() }
        }
    }
    val tokens = mutableListOf<String>()
    val current = StringBuilder()
    var inQuotes = false
    var escaped = false
    for (ch in input) {
        when {
            escaped -> {
                current.append(ch)
                escaped = false
            }

            ch == '\\' && inQuotes -> {
                escaped = true
            }

            ch == '"' -> {
                inQuotes = !inQuotes
            }

            ch == ' ' && !inQuotes -> {
                if (current.isNotEmpty()) {
                    tokens += current.toString()
                    current.clear()
                }
            }

            else -> {
                current.append(ch)
            }
        }
    }
    if (current.isNotEmpty()) tokens += current.toString()
    return tokens
}
