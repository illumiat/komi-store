package zed.rainxch.core.data.repository

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import zed.rainxch.core.data.cache.CacheManager
import zed.rainxch.core.data.local.db.dao.CacheDao
import zed.rainxch.core.data.local.db.entities.CacheEntryEntity
import zed.rainxch.core.data.services.DesktopFileLocationsProvider
import zed.rainxch.core.data.services.NonDownloadCacheDirectory
import zed.rainxch.core.domain.logging.KomiStoreLogger
import zed.rainxch.core.domain.model.system.Platform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CacheClearPreservesDownloadsTest {
    @Test
    fun clear_cache_preserves_completed_installers_and_active_partials_in_download_dirs() =
        runBlocking {
            val sandboxHome = Files.createTempDirectory("komi-cache-clear-green").toFile()
            val previousUserHome = System.getProperty("user.home")
            try {
                System.setProperty("user.home", sandboxHome.absolutePath)
                val locations = DesktopFileLocationsProvider(Platform.MACOS)
                val appFixtures = seedDownloadArtifacts(File(locations.appDownloadsDir()), "app-release.apk", "app")
                val userFixtures = seedDownloadArtifacts(File(locations.userDownloadsDir()), "Komi-Setup.dmg", "user")

                val cacheRoot = File(locations.cacheDir())
                val tempCacheFile = File(cacheRoot, "image-preview.tmp")
                val nestedCacheDir = File(cacheRoot, "nested").apply { mkdirs() }
                val nestedCacheFile = File(nestedCacheDir, "response-body.cache")
                val tempCacheBytes = "transient-temp-cache-data".encodeToByteArray()
                val nestedCacheBytes = "nested-transient-bytes".encodeToByteArray()
                tempCacheFile.writeBytes(tempCacheBytes)
                nestedCacheFile.writeBytes(nestedCacheBytes)

                val cacheDao = InMemoryCacheDao()
                val cacheManager = CacheManager(cacheDao)
                cacheManager.put("details:repo:demo", "cached-json", CacheManager.REPO_DETAILS)
                val repository = CacheRepositoryImpl(NoOpLogger, locations, cacheManager)

                val expectedCacheBytes = tempCacheBytes.size.toLong() + nestedCacheBytes.size.toLong()
                assertEquals(expectedCacheBytes, repository.observeCacheSize().first())

                repository.clearCache()

                assertDownloadArtifactsIntact(appFixtures)
                assertDownloadArtifactsIntact(userFixtures)
                assertTrue(cacheRoot.exists())
                assertFalse(tempCacheFile.exists())
                assertFalse(nestedCacheDir.exists())
                assertNull(cacheManager.get<String>("details:repo:demo"))
                assertTrue(cacheDao.rows.isEmpty())
                assertEquals(0L, repository.observeCacheSize().first())
            } finally {
                if (previousUserHome != null) {
                    System.setProperty("user.home", previousUserHome)
                }
                sandboxHome.deleteRecursively()
            }
        }

    @Test
    fun desktop_cache_clear_preserves_downloads_across_windows_macos_and_linux() =
        runBlocking {
            val platforms =
                listOf(
                    Platform.WINDOWS to "setup.exe",
                    Platform.MACOS to "installer.dmg",
                    Platform.LINUX to "app.AppImage",
                )

            platforms.forEach { (platform, installerName) ->
                verifyDesktopPlatform(platform, installerName)
            }
        }

    @Test
    fun shared_cache_guard_clears_isolated_cache_and_refuses_overlapping_download_dirs() {
        val root = Files.createTempDirectory("komi-android-layout").toFile()
        try {
            val downloadsDir = File(root, "files/downloads").apply { mkdirs() }
            val isolatedCacheDir = File(root, "cache/komi-cache").apply { mkdirs() }
            val downloadFixtures = seedDownloadArtifacts(downloadsDir, "release.apk", "android")

            val cacheItem = File(isolatedCacheDir, "sub/entry.dat").apply { parentFile.mkdirs() }
            val cacheBytes = "cache-entry-bytes".encodeToByteArray()
            cacheItem.writeBytes(cacheBytes)

            val protectedDirs = listOf(downloadsDir.absolutePath)

            assertEquals(
                cacheBytes.size.toLong(),
                NonDownloadCacheDirectory.sizeBytes(isolatedCacheDir.absolutePath, protectedDirs),
            )
            assertTrue(NonDownloadCacheDirectory.clearContents(isolatedCacheDir.absolutePath, protectedDirs))
            assertEquals(0L, NonDownloadCacheDirectory.sizeBytes(isolatedCacheDir.absolutePath, protectedDirs))
            assertFalse(cacheItem.exists())

            assertEquals(0L, NonDownloadCacheDirectory.sizeBytes(downloadsDir.absolutePath, protectedDirs))
            assertFalse(NonDownloadCacheDirectory.clearContents(downloadsDir.absolutePath, protectedDirs))

            val parentOfDownloads = File(root, "files")
            assertEquals(0L, NonDownloadCacheDirectory.sizeBytes(parentOfDownloads.absolutePath, protectedDirs))
            assertFalse(NonDownloadCacheDirectory.clearContents(parentOfDownloads.absolutePath, protectedDirs))

            val childOfDownloads = File(downloadsDir, "nested").apply { mkdirs() }
            val childFile = File(childOfDownloads, "keep.bin").apply { writeBytes(downloadFixtures.completedBytes) }
            assertEquals(0L, NonDownloadCacheDirectory.sizeBytes(childOfDownloads.absolutePath, protectedDirs))
            assertFalse(NonDownloadCacheDirectory.clearContents(childOfDownloads.absolutePath, protectedDirs))

            assertDownloadArtifactsIntact(downloadFixtures)
            assertContentEquals(downloadFixtures.completedBytes, childFile.readBytes())
        } finally {
            root.deleteRecursively()
        }
    }

    private fun verifyDesktopPlatform(
        platform: Platform,
        installerName: String,
    ) {
        val root = Files.createTempDirectory("komi-platform-$platform").toFile()
        try {
            val home = File(root, "home").apply { mkdirs() }
            val localAppData = File(root, "localappdata").apply { mkdirs() }
            val xdgCache = File(root, "xdgcache").apply { mkdirs() }
            val env =
                mapOf(
                    "LOCALAPPDATA" to localAppData.absolutePath,
                    "USERPROFILE" to home.absolutePath,
                    "XDG_CACHE_HOME" to xdgCache.absolutePath,
                )
            val locations =
                DesktopFileLocationsProvider(
                    platform = platform,
                    envProvider = env::get,
                    userHomeProvider = { home.absolutePath },
                )

            val appDownloads = File(locations.appDownloadsDir())
            val userDownloads = File(locations.userDownloadsDir())
            val cacheDir = File(locations.cacheDir())

            assertFalse(
                NonDownloadCacheDirectory.overlapsProtected(
                    cacheDir = cacheDir.absolutePath,
                    protectedDirs = listOf(appDownloads.absolutePath, userDownloads.absolutePath),
                ),
            )

            val appFixtures = seedDownloadArtifacts(appDownloads, installerName, "$platform-app")
            val userFixtures = seedDownloadArtifacts(userDownloads, installerName, "$platform-user")
            val cacheBlob = File(cacheDir, "transient.bin")
            val cachePayload = ByteArray(128) { 7 }
            cacheBlob.writeBytes(cachePayload)

            assertEquals(cachePayload.size.toLong(), locations.getCacheSizeBytes())
            assertTrue(locations.clearCacheFiles())
            assertEquals(0L, locations.getCacheSizeBytes())
            assertFalse(cacheBlob.exists())
            assertDownloadArtifactsIntact(appFixtures)
            assertDownloadArtifactsIntact(userFixtures)
        } finally {
            root.deleteRecursively()
        }
    }

    private fun seedDownloadArtifacts(
        dir: File,
        installerName: String,
        tag: String,
    ): DownloadFixtures {
        val completed = File(dir, installerName)
        val part = File(dir, "$installerName.part")
        val meta = File(dir, "$installerName.part.meta")
        val completedBytes = "completed-$tag".encodeToByteArray()
        val partBytes = "partial-$tag".encodeToByteArray()
        val metaBytes = """{"tag":"$tag"}""".encodeToByteArray()
        completed.writeBytes(completedBytes)
        part.writeBytes(partBytes)
        meta.writeBytes(metaBytes)
        return DownloadFixtures(completed, part, meta, completedBytes, partBytes, metaBytes)
    }

    private fun assertDownloadArtifactsIntact(fixtures: DownloadFixtures) {
        assertTrue(fixtures.completed.exists(), "Completed installer must survive clearCache")
        assertTrue(fixtures.part.exists(), "Active .part file must survive clearCache")
        assertTrue(fixtures.meta.exists(), "Active .part.meta file must survive clearCache")
        assertContentEquals(fixtures.completedBytes, fixtures.completed.readBytes())
        assertContentEquals(fixtures.partBytes, fixtures.part.readBytes())
        assertContentEquals(fixtures.metaBytes, fixtures.meta.readBytes())
    }

    private class DownloadFixtures(
        val completed: File,
        val part: File,
        val meta: File,
        val completedBytes: ByteArray,
        val partBytes: ByteArray,
        val metaBytes: ByteArray,
    )

    private object NoOpLogger : KomiStoreLogger {
        override fun debug(message: String) = Unit

        override fun info(message: String) = Unit

        override fun warn(
            message: String,
            throwable: Throwable?,
        ) = Unit

        override fun error(
            message: String,
            throwable: Throwable?,
        ) = Unit
    }

    private class InMemoryCacheDao : CacheDao {
        val rows = mutableMapOf<String, CacheEntryEntity>()

        override suspend fun getValid(
            key: String,
            now: Long,
        ): CacheEntryEntity? = rows[key]?.takeIf { it.expiresAt > now }

        override suspend fun getAny(key: String): CacheEntryEntity? = rows[key]

        override suspend fun getValidByPrefix(
            prefix: String,
            now: Long,
        ): List<CacheEntryEntity> = rows.values.filter { it.key.startsWith(prefix) && it.expiresAt > now }

        override suspend fun put(entry: CacheEntryEntity) {
            rows[entry.key] = entry
        }

        override suspend fun delete(key: String) {
            rows.remove(key)
        }

        override suspend fun deleteIfMatches(
            key: String,
            cachedAt: Long,
        ) {
            if (rows[key]?.cachedAt == cachedAt) rows.remove(key)
        }

        override suspend fun deleteByPrefix(prefix: String) {
            rows.keys.removeAll { it.startsWith(prefix) }
        }

        override suspend fun deleteExpired(now: Long) {
            rows.values.removeAll { it.expiresAt <= now }
        }

        override suspend fun deleteAll() {
            rows.clear()
        }
    }
}
