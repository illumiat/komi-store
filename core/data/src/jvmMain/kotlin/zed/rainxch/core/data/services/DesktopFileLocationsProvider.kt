package zed.rainxch.core.data.services

import co.touchlab.kermit.Logger
import zed.rainxch.core.domain.model.system.Platform
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission

class DesktopFileLocationsProvider internal constructor(
    private val platform: Platform,
    private val envProvider: (String) -> String? = System::getenv,
    private val userHomeProvider: () -> String = { System.getProperty("user.home") },
    private val appDownloadsDirOverride: File? = null,
    private val userDownloadsDirOverride: File? = null,
    private val tempCacheDirOverride: File? = null,
) : FileLocationsProvider {
    constructor(platform: Platform) : this(
        platform = platform,
        envProvider = System::getenv,
        userHomeProvider = { System.getProperty("user.home") },
    )

    override fun appDownloadsDir(): String {
        val baseDir =
            appDownloadsDirOverride ?: when (platform) {
                Platform.WINDOWS -> {
                    val appData =
                        envProvider("LOCALAPPDATA")
                            ?: (userHomeProvider() + "\\AppData\\Local")
                    File(appData, "GithubStore\\Downloads")
                }

                Platform.MACOS -> {
                    val home = userHomeProvider()
                    File(home, "Library/Caches/GithubStore/Downloads")
                }

                Platform.LINUX -> {
                    val cacheHome =
                        envProvider("XDG_CACHE_HOME")
                            ?: (userHomeProvider() + "/.cache")
                    File(cacheHome, "githubstore/downloads")
                }

                else -> {
                    File(userHomeProvider(), ".githubstore/downloads")
                }
            }

        if (!baseDir.exists()) {
            baseDir.mkdirs()
        }

        return baseDir.absolutePath
    }

    override fun setExecutableIfNeeded(path: String) {
        if (platform == Platform.LINUX || platform == Platform.MACOS) {
            try {
                val file = File(path)
                val filePath = file.toPath()

                val perms = Files.getPosixFilePermissions(filePath).toMutableSet()

                perms.add(PosixFilePermission.OWNER_EXECUTE)
                perms.add(PosixFilePermission.GROUP_EXECUTE)
                perms.add(PosixFilePermission.OTHERS_EXECUTE)

                Files.setPosixFilePermissions(filePath, perms)
            } catch (e: Exception) {
                try {
                    Runtime.getRuntime().exec(arrayOf("chmod", "+x", path)).waitFor()
                } catch (e2: Exception) {
                    println("Warning: Could not set executable permission on $path")
                }
            }
        }
    }

    override fun userDownloadsDir(): String {
        val appSubdirName = "Komi Store Downloads"
        val downloadsDir =
            userDownloadsDirOverride ?: when (platform) {
                Platform.WINDOWS -> {
                    val userProfile =
                        envProvider("USERPROFILE")
                            ?: userHomeProvider()
                    File(userProfile, "Downloads").resolve(appSubdirName)
                }

                Platform.MACOS -> {
                    val home = userHomeProvider()
                    File(home, "Downloads").resolve(appSubdirName)
                }

                Platform.LINUX -> {
                    val xdgDownloads = getXdgDownloadsDir()
                    val baseDir =
                        if (xdgDownloads != null) {
                            File(xdgDownloads)
                        } else {
                            val home = userHomeProvider()
                            File(home, "Downloads")
                        }
                    baseDir.resolve(appSubdirName)
                }

                else -> {
                    File(userHomeProvider(), "Downloads").resolve(appSubdirName)
                }
            }

        if (!downloadsDir.exists()) {
            downloadsDir.mkdirs()
        }

        return downloadsDir.absolutePath
    }

    override fun cacheDir(): String {
        val baseDir =
            tempCacheDirOverride ?: when (platform) {
                Platform.WINDOWS -> {
                    val appData =
                        envProvider("LOCALAPPDATA")
                            ?: (userHomeProvider() + "\\AppData\\Local")
                    File(appData, "GithubStore\\Cache")
                }

                Platform.MACOS -> {
                    val home = userHomeProvider()
                    File(home, "Library/Caches/GithubStore/Cache")
                }

                Platform.LINUX -> {
                    val cacheHome =
                        envProvider("XDG_CACHE_HOME")
                            ?: (userHomeProvider() + "/.cache")
                    File(cacheHome, "githubstore/cache")
                }

                else -> {
                    File(userHomeProvider(), ".githubstore/cache")
                }
            }

        if (!baseDir.exists()) {
            baseDir.mkdirs()
        }

        return baseDir.absolutePath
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

    private fun getXdgDownloadsDir(): String? {
        return try {
            val userDirsFile =
                File(
                    userHomeProvider(),
                    ".config/user-dirs.dirs",
                )

            if (userDirsFile.exists()) {
                userDirsFile.readLines().forEach { line ->
                    if (line.trim().startsWith("XDG_DOWNLOAD_DIR=")) {
                        val path =
                            line
                                .substringAfter("=")
                                .trim()
                                .removeSurrounding("\"")
                                .replace("\$HOME", userHomeProvider())
                        return path
                    }
                }
            }
            null
        } catch (e: Exception) {
            Logger.w { "Failed to read XDG user dirs: ${e.message}" }
            null
        }
    }
}
