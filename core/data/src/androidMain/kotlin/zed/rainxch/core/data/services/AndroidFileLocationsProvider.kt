package zed.rainxch.core.data.services

import android.content.Context
import android.os.Environment
import android.util.Log
import java.io.File

class AndroidFileLocationsProvider(
    private val context: Context,
) : zed.rainxch.core.data.services.FileLocationsProvider {
    @Volatile
    private var _cachedDownloadsDir: String? = null

    override fun appDownloadsDir(): String {
        _cachedDownloadsDir?.let { return it }
        synchronized(this) {
            _cachedDownloadsDir?.let { return it }
            val resolved = resolveDownloadsDir()
            _cachedDownloadsDir = resolved
            return resolved
        }
    }

    private fun resolveDownloadsDir(): String {
        val candidates =
            listOf(
                { runCatching { context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) }.getOrNull() },
                { runCatching { context.getExternalFilesDir(null)?.let { File(it, "downloads") } }.getOrNull() },
                { File(context.filesDir, "downloads") },
            )
        for (factory in candidates) {
            val dir = factory.invoke() ?: continue
            val ready = ensureUsable(dir)
            if (ready != null) {
                if (dir != context.filesDir) {
                    Log.i(TAG, "Downloads dir resolved: ${ready.absolutePath}")
                }
                return ready.absolutePath
            }
            Log.w(TAG, "Downloads dir candidate unusable: ${dir.absolutePath}")
        }

        val fallback = File(context.filesDir, "downloads")
        fallback.mkdirs()
        return fallback.absolutePath
    }

    private fun ensureUsable(dir: File): File? {
        return try {
            if (!dir.exists() && !dir.mkdirs() && !dir.exists()) {
                return null
            }
            if (!dir.canWrite()) return null
            dir
        } catch (t: Throwable) {
            Log.w(TAG, "Failed probing ${dir.absolutePath}: ${t.message}")
            null
        }
    }

    override fun userDownloadsDir(): String {
        return appDownloadsDir()
    }

    override fun cacheDir(): String {
        val dir = File(context.cacheDir, CACHE_DIR_NAME)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir.absolutePath
    }

    override fun setExecutableIfNeeded(path: String) {

    }

    override fun getCacheSizeBytes(): Long =
        NonDownloadCacheDirectory.sizeBytes(
            cacheDir = cacheDir(),
            protectedDirs = listOf(appDownloadsDir(), userDownloadsDir()),
        )

    override fun clearCacheFiles(): Boolean =
        NonDownloadCacheDirectory.clearContents(
            cacheDir = cacheDir(),
            protectedDirs = listOf(appDownloadsDir(), userDownloadsDir()),
        )

    private companion object {
        const val TAG = "AndroidFileLocations"
        const val CACHE_DIR_NAME = "komi-cache"
    }
}
