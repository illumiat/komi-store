package zed.rainxch.core.data.services

internal object NonDownloadCacheDirectory {
    fun sizeBytes(
        cacheDir: String,
        protectedDirs: List<String>,
    ): Long {
        if (overlapsProtected(cacheDir, protectedDirs)) return 0L
        return PlatformDirectoryFs.calculateDirSizeBytes(cacheDir)
    }

    fun clearContents(
        cacheDir: String,
        protectedDirs: List<String>,
    ): Boolean {
        if (overlapsProtected(cacheDir, protectedDirs)) return false
        return PlatformDirectoryFs.deleteDirectoryContents(cacheDir)
    }

    internal fun overlapsProtected(
        cacheDir: String,
        protectedDirs: List<String>,
    ): Boolean {
        if (cacheDir.isBlank()) return true
        return protectedDirs.any { protectedDir ->
            protectedDir.isNotBlank() && PlatformDirectoryFs.directoriesOverlap(cacheDir, protectedDir)
        }
    }
}
