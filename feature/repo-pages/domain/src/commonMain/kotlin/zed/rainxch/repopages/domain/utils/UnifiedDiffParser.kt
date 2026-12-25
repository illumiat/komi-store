package zed.rainxch.repopages.domain.utils

import zed.rainxch.repopages.domain.model.PermissionDelta
import zed.rainxch.repopages.domain.model.UnifiedDiffFile

object UnifiedDiffParser {
    private const val DIFF_PREFIX = "diff --git "
    private const val HEX_UPPER_CHARS = "0123456789ABCDEF"
    private const val HIGH_NIBBLE_SHIFT = 4
    private const val LOW_NIBBLE_MASK = 0x0F
    private const val BYTE_MASK = 0xFF
    private val PERMISSION_ATTR_REGEX = Regex("""android:name\s*=\s*["']([^"']+)["']""")

    fun encodeCompareSegment(ref: String): String =
        buildString(ref.length) {
            for (byte in ref.encodeToByteArray()) {
                val ch = byte.toInt().toChar()
                if (isUnreserved(ch)) {
                    append(ch)
                } else {
                    val unsigned = byte.toInt() and BYTE_MASK
                    append('%')
                    append(HEX_UPPER_CHARS[unsigned ushr HIGH_NIBBLE_SHIFT])
                    append(HEX_UPPER_CHARS[unsigned and LOW_NIBBLE_MASK])
                }
            }
        }

    fun buildCompareSpec(
        baseRef: String,
        headRef: String,
    ): String = "${encodeCompareSegment(baseRef)}...${encodeCompareSegment(headRef)}"

    fun parseRawDiff(rawDiff: String): List<UnifiedDiffFile> {
        if (rawDiff.isBlank()) return emptyList()
        val lines = rawDiff.replace("\r\n", "\n").split('\n')
        return splitDiffSections(lines).mapNotNull(::parseSection)
    }

    fun extractManifestPermissionDelta(files: List<UnifiedDiffFile>): PermissionDelta {
        val added = LinkedHashSet<String>()
        val removed = LinkedHashSet<String>()
        for (file in files) {
            if (file.path.endsWith("AndroidManifest.xml", ignoreCase = true)) {
                scanManifestPatch(file.patch, added, removed)
            }
        }
        return PermissionDelta(
            addedPermissions = added.filterNot { it in removed },
            removedPermissions = removed.filterNot { it in added },
        )
    }

    private fun scanManifestPatch(
        patch: String,
        added: MutableSet<String>,
        removed: MutableSet<String>,
    ) {
        patch
            .lineSequence()
            .filter { line -> !line.startsWith("+++ ") && !line.startsWith("--- ") && line.contains("<uses-permission") }
            .forEach { line ->
                val permissionName = PERMISSION_ATTR_REGEX.find(line)?.groupValues?.getOrNull(1)
                if (permissionName != null) {
                    when {
                        line.startsWith("+") -> added += permissionName
                        line.startsWith("-") -> removed += permissionName
                    }
                }
            }
    }

    private fun splitDiffSections(lines: List<String>): List<List<String>> {
        val sections = mutableListOf<List<String>>()
        var current = mutableListOf<String>()
        for (line in lines) {
            if (line.startsWith(DIFF_PREFIX) && current.isNotEmpty()) {
                sections += current
                current = mutableListOf()
            }
            if (line.startsWith(DIFF_PREFIX) || current.isNotEmpty()) {
                current += line
            }
        }
        if (current.isNotEmpty()) sections += current
        return sections
    }

    private fun parseSection(sectionLines: List<String>): UnifiedDiffFile? {
        val header = sectionLines.firstOrNull()?.takeIf { it.startsWith(DIFF_PREFIX) } ?: return null
        val (headerOld, headerNew) = parseGitHeaderPaths(header.removePrefix(DIFF_PREFIX))
        val acc = SectionAccumulator(oldPath = headerOld, newPath = headerNew)
        sectionLines.drop(1).forEach(acc::acceptLine)
        return acc.build()
    }

    private class SectionAccumulator(
        var oldPath: String,
        var newPath: String,
    ) {
        private var status: String = "modified"
        private var additions: Int = 0
        private var deletions: Int = 0
        private var inPatchBody: Boolean = false
        private val patchLines = mutableListOf<String>()

        fun acceptLine(line: String) {
            if (inPatchBody) {
                patchLines += line
                if (line.startsWith("+") && !line.startsWith("+++ ")) additions += 1
                if (line.startsWith("-") && !line.startsWith("--- ")) deletions += 1
            } else {
                acceptHeaderLine(line)
            }
        }

        private fun acceptHeaderLine(line: String) {
            when {
                line.startsWith("new file mode ") -> {
                    status = "added"
                }

                line.startsWith("deleted file mode ") -> {
                    status = "removed"
                }

                line.startsWith("rename from ") -> {
                    status = "renamed"
                    oldPath = unquoteGitPath(line.removePrefix("rename from ").trim())
                }

                line.startsWith("rename to ") -> {
                    newPath = unquoteGitPath(line.removePrefix("rename to ").trim())
                }

                line.startsWith("--- ") -> {
                    cleanMarkerPath(line.removePrefix("--- ").trim())?.let { oldPath = it }
                }

                line.startsWith("+++ ") -> {
                    cleanMarkerPath(line.removePrefix("+++ ").trim())?.let { newPath = it }
                }

                line.startsWith("@@") -> {
                    inPatchBody = true
                    patchLines += line
                }
            }
        }

        fun build(): UnifiedDiffFile? {
            val resolvedPath = newPath.ifBlank { oldPath }
            return resolvedPath.takeIf { it.isNotBlank() }?.let { path ->
                UnifiedDiffFile(
                    path = path,
                    previousPath = oldPath.takeIf { it.isNotBlank() && it != path },
                    status = status,
                    additions = additions,
                    deletions = deletions,
                    patch = patchLines.joinToString("\n"),
                )
            }
        }
    }
}

private fun isUnreserved(ch: Char): Boolean =
    ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == '-' || ch == '_' || ch == '.' || ch == '~'
