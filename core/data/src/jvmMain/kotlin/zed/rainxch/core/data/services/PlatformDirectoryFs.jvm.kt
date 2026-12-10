package zed.rainxch.core.data.services

import java.io.File
import java.io.IOException
import java.nio.file.Files

internal actual object PlatformDirectoryFs {
    actual fun directoriesOverlap(
        cachePath: String,
        protectedPath: String,
    ): Boolean {
        val cache = canonicalOrAbsolute(File(cachePath))
        val protectedDir = canonicalOrAbsolute(File(protectedPath))
        return isSameOrAncestor(cache, protectedDir) || isSameOrAncestor(protectedDir, cache)
    }

    actual fun calculateDirSizeBytes(path: String): Long = calculateDirSize(File(path))

    actual fun deleteDirectoryContents(path: String): Boolean = deleteChildren(File(path))

    private fun canonicalOrAbsolute(file: File): File =
        try {
            file.canonicalFile
        } catch (_: IOException) {
            file.absoluteFile
        }

    private fun isSameOrAncestor(
        ancestor: File,
        descendant: File,
    ): Boolean {
        var current: File? = descendant
        while (current != null) {
            if (current == ancestor) return true
            current = current.parentFile
        }
        return false
    }

    private fun calculateDirSize(dir: File): Long {
        if (!dir.exists() || !dir.isDirectory) return 0L
        var size = 0L
        dir.listFiles()?.forEach { file ->
            if (!Files.isSymbolicLink(file.toPath())) {
                size += if (file.isDirectory) calculateDirSize(file) else file.length()
            }
        }
        return size
    }

    private fun deleteChildren(dir: File): Boolean =
        when {
            !dir.exists() -> true
            !dir.isDirectory -> false
            else -> dir.listFiles().orEmpty().fold(true) { ok, file -> deleteEntry(file) && ok }
        }

    private fun deleteEntry(file: File): Boolean {
        val childrenCleared =
            if (!Files.isSymbolicLink(file.toPath()) && file.isDirectory) {
                deleteChildren(file)
            } else {
                true
            }
        val deleted = file.delete()
        return childrenCleared && deleted
    }
}
