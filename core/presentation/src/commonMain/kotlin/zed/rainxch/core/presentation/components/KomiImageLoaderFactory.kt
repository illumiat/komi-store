package zed.rainxch.core.presentation.components

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.maxBitmapSize
import coil3.size.Size
import coil3.svg.SvgDecoder
import io.ktor.client.HttpClient
import kotlinx.coroutines.Dispatchers
import okio.Path.Companion.toPath

private const val MAX_COIL_DECODE_PARALLELISM = 3
private const val MAX_COIL_BITMAP_SIDE_PX = 2048
private const val MEMORY_CACHE_MAX_PERCENT = 0.15
private const val DISK_CACHE_MAX_BYTES = 128L * 1024L * 1024L

fun createKomiImageLoader(
    context: PlatformContext,
    httpClientProvider: () -> HttpClient,
    diskCacheDir: String? = null,
): ImageLoader =
    ImageLoader
        .Builder(context)
        .components {
            add(KtorNetworkFetcherFactory(httpClient = httpClientProvider))
            add(SvgDecoder.Factory())
            addPlatformCoilComponents()
        }.memoryCache {
            MemoryCache
                .Builder()
                .maxSizePercent(context, MEMORY_CACHE_MAX_PERCENT)
                .build()
        }.apply {
            diskCacheDir?.takeIf { it.isNotBlank() }?.let { dir ->
                diskCache {
                    DiskCache
                        .Builder()
                        .directory(dir.toPath())
                        .maxSizeBytes(DISK_CACHE_MAX_BYTES)
                        .build()
                }
            }
        }.decoderCoroutineContext(Dispatchers.IO.limitedParallelism(MAX_COIL_DECODE_PARALLELISM))
        .maxBitmapSize(Size(MAX_COIL_BITMAP_SIDE_PX, MAX_COIL_BITMAP_SIDE_PX))
        .build()
