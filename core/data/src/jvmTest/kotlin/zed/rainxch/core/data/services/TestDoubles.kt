package zed.rainxch.core.data.services

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import zed.rainxch.core.data.data_source.TokenStore
import zed.rainxch.core.data.dto.GithubDeviceTokenSuccessDto
import java.io.File

internal class FakeFileLocations(
    private val dir: File,
    private val cacheDirectory: File = File(dir.parentFile ?: dir, "${dir.name}-cache"),
) : FileLocationsProvider {
    override fun appDownloadsDir(): String = dir.absolutePath

    override fun userDownloadsDir(): String = dir.absolutePath

    override fun cacheDir(): String {
        if (!cacheDirectory.exists()) {
            cacheDirectory.mkdirs()
        }
        return cacheDirectory.absolutePath
    }

    override fun setExecutableIfNeeded(path: String) = Unit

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
}

internal class FakeTokenStore : TokenStore {
    override fun tokenFlow(): Flow<GithubDeviceTokenSuccessDto?> = emptyFlow()

    override suspend fun currentToken(): GithubDeviceTokenSuccessDto? = null

    override fun blockingCurrentToken(): GithubDeviceTokenSuccessDto? = null

    override suspend fun save(token: GithubDeviceTokenSuccessDto) = Unit

    override suspend fun clear() = Unit

    override suspend fun isTokenExpired(): Boolean = false
}
