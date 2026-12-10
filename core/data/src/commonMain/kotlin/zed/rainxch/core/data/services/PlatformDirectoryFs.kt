package zed.rainxch.core.data.services

internal expect object PlatformDirectoryFs {
    fun directoriesOverlap(
        cachePath: String,
        protectedPath: String,
    ): Boolean

    fun calculateDirSizeBytes(path: String): Long

    fun deleteDirectoryContents(path: String): Boolean
}
