package zed.rainxch.core.presentation.components.markdown

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.unit.dp
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.network.httpHeaders
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.mikepenz.markdown.compose.Markdown
import com.mikepenz.markdown.compose.components.MarkdownComponents
import com.mikepenz.markdown.model.ImageTransformer
import com.mikepenz.markdown.model.MarkdownColors
import com.mikepenz.markdown.model.MarkdownTypography
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.parser.CancellationToken
import org.intellij.markdown.parser.MarkdownParser
import zed.rainxch.core.presentation.locals.LocalSceneTicket

const val IMAGE_WALL_MIN_ITEMS = 2
const val IMAGE_WALL_MAX_SLICE_ITEMS = 24
const val IMAGE_WALL_MAX_WIDTH_DP = 128

private const val IMAGE_WALL_MAX_COMPACT_HEIGHT_DP = 64
private const val MAX_INLINE_IMAGES_PER_TEXT_BLOCK = 8
private const val DEFAULT_AVATAR_DP = 48
private const val DEFAULT_BADGE_HEIGHT_DP = 24
private const val BADGE_WALL_MAX_WIDTH_DP = 220
private const val AVATAR_CORNER_DP = 6
private const val GROUP_LINKED_ALT = 1
private const val GROUP_LINKED_SRC = 2
private const val GROUP_LINKED_HREF = 3
private const val GROUP_PLAIN_ALT = 4
private const val GROUP_PLAIN_SRC = 5
private val WALL_SEPARATOR_CHARS = setOf('|', '\u00B7', '\u2022')
private val NON_WALL_BLOCK_PREFIXES = listOf("```", "~~~", "|")

private const val WALL_ALT_PATTERN = """(?:[^\[\]]|\[[^\[\]]*\])*"""
private const val WALL_URL_PATTERN = """(?:[^()\s]|\([^()]*\))+"""

private val WALL_TOKEN_REGEX =
    Regex(
        """\[!\[($WALL_ALT_PATTERN)\]\(($WALL_URL_PATTERN)\)\]\(($WALL_URL_PATTERN)\)|""" +
            """!\[($WALL_ALT_PATTERN)\]\(($WALL_URL_PATTERN)\)""",
    )

@Immutable
data class MarkdownWallItem(
    val imageUrl: String,
    val alt: String,
    val href: String?,
    val widthDp: Int?,
    val heightDp: Int?,
    val isBadgeLike: Boolean,
    val isAvatarHost: Boolean,
)

@Immutable
sealed interface MarkdownRenderBlock {
    @Immutable
    data class MarkdownText(
        val content: String,
    ) : MarkdownRenderBlock

    @Immutable
    data class ImageWall(
        val items: ImmutableList<MarkdownWallItem>,
    ) : MarkdownRenderBlock
}

fun splitMarkdownIntoRenderBlocks(markdown: String): ImmutableList<MarkdownRenderBlock> {
    if (markdown.isBlank()) return persistentListOf()
    val flavour = GFMFlavourDescriptor()
    val text: CharSequence = markdown
    val tree =
        MarkdownParser(flavour, cancellationToken = CancellationToken.NonCancellable)
            .buildMarkdownTreeFromString(text)
    val result = ArrayList<MarkdownRenderBlock>()
    for (node in tree.children) {
        val rawBlock = markdown.substring(node.startOffset, node.endOffset)
        if (rawBlock.isBlank()) continue
        CompactImageRunSplitter.appendBlocks(rawBlock, result)
    }
    return result.toImmutableList()
}

private object CompactImageRunSplitter {
    private data class CompactMatch(
        val range: IntRange,
        val item: MarkdownWallItem,
    )

    private data class CompactRun(
        val startOffset: Int,
        val endInclusive: Int,
        val items: List<MarkdownWallItem>,
    )

    fun appendBlocks(
        rawBlock: String,
        out: MutableList<MarkdownRenderBlock>,
    ) {
        val trimmed = rawBlock.trim()
        if (trimmed.isEmpty() || NON_WALL_BLOCK_PREFIXES.any { trimmed.startsWith(it) }) {
            out += MarkdownRenderBlock.MarkdownText(rawBlock)
            return
        }
        val runs = collectQualifyingRuns(rawBlock)
        if (runs.isEmpty()) {
            appendTextWithImageCap(rawBlock, out)
            return
        }
        var cursor = 0
        for (run in runs) {
            val prefix = rawBlock.substring(cursor, run.startOffset)
            if (prefix.isNotBlank() && !isWallSeparatorOnly(prefix)) {
                appendTextWithImageCap(prefix.trim(), out)
            }
            for (slice in run.items.chunked(IMAGE_WALL_MAX_SLICE_ITEMS)) {
                out += MarkdownRenderBlock.ImageWall(slice.toImmutableList())
            }
            cursor = run.endInclusive + 1
        }
        val suffix = rawBlock.substring(cursor)
        if (suffix.isNotBlank() && !isWallSeparatorOnly(suffix)) {
            appendTextWithImageCap(suffix.trim(), out)
        }
    }

    private fun collectQualifyingRuns(rawBlock: String): List<CompactRun> {
        val compactMatches =
            WALL_TOKEN_REGEX
                .findAll(rawBlock)
                .mapNotNull { match -> toWallItem(match)?.let { CompactMatch(match.range, it) } }
                .toList()
        if (compactMatches.size < IMAGE_WALL_MIN_ITEMS) return emptyList()

        val runs = ArrayList<CompactRun>()
        var runStart = compactMatches.first().range.first
        var runEnd = compactMatches.first().range.last
        var currentItems = ArrayList<MarkdownWallItem>().apply { add(compactMatches.first().item) }

        for (index in 1 until compactMatches.size) {
            val next = compactMatches[index]
            val gap = rawBlock.substring(runEnd + 1, next.range.first)
            if (isWallSeparatorOnly(gap)) {
                runEnd = next.range.last
                currentItems += next.item
            } else {
                if (currentItems.size >= IMAGE_WALL_MIN_ITEMS) {
                    runs += CompactRun(runStart, runEnd, currentItems)
                }
                runStart = next.range.first
                runEnd = next.range.last
                currentItems = ArrayList<MarkdownWallItem>().apply { add(next.item) }
            }
        }
        if (currentItems.size >= IMAGE_WALL_MIN_ITEMS) {
            runs += CompactRun(runStart, runEnd, currentItems)
        }
        return runs
    }

    private fun appendTextWithImageCap(
        textBlock: String,
        out: MutableList<MarkdownRenderBlock>,
    ) {
        val totalImages = WALL_TOKEN_REGEX.findAll(textBlock).count()
        if (totalImages <= MAX_INLINE_IMAGES_PER_TEXT_BLOCK || '\n' !in textBlock) {
            out += MarkdownRenderBlock.MarkdownText(textBlock)
            return
        }
        val lines = textBlock.split('\n')
        val chunk = ArrayList<String>()
        var chunkImageCount = 0
        for (line in lines) {
            val lineImages = WALL_TOKEN_REGEX.findAll(line).count()
            if (chunk.isNotEmpty() && chunkImageCount + lineImages > MAX_INLINE_IMAGES_PER_TEXT_BLOCK) {
                val joined = chunk.joinToString("\n").trim()
                if (joined.isNotEmpty()) out += MarkdownRenderBlock.MarkdownText(joined)
                chunk.clear()
                chunkImageCount = 0
            }
            chunk += line
            chunkImageCount += lineImages
        }
        val remainder = chunk.joinToString("\n").trim()
        if (remainder.isNotEmpty()) out += MarkdownRenderBlock.MarkdownText(remainder)
    }
}

private fun isWallSeparatorOnly(text: String): Boolean = text.all { it.isWhitespace() || it in WALL_SEPARATOR_CHARS }

private fun toWallItem(match: MatchResult): MarkdownWallItem? {
    val isLinked = match.groupValues[GROUP_LINKED_SRC].isNotEmpty()
    val alt = if (isLinked) match.groupValues[GROUP_LINKED_ALT] else match.groupValues[GROUP_PLAIN_ALT]
    val rawSrc = if (isLinked) match.groupValues[GROUP_LINKED_SRC] else match.groupValues[GROUP_PLAIN_SRC]
    val href = if (isLinked) match.groupValues[GROUP_LINKED_HREF].trim().takeIf { it.isNotEmpty() } else null
    val parsed = MarkdownImageTransformer.parseMarkdownImageUrl(rawSrc)
    val isCompactEligible =
        parsed != null &&
            (
                parsed.isAvatarHost ||
                    parsed.isBadgeLike ||
                    (parsed.widthDp != null && parsed.widthDp <= IMAGE_WALL_MAX_WIDTH_DP) ||
                    (parsed.heightDp != null && parsed.heightDp <= IMAGE_WALL_MAX_COMPACT_HEIGHT_DP)
            )
    return if (isCompactEligible) {
        MarkdownWallItem(
            imageUrl = parsed.cleanUrl,
            alt = alt,
            href = href,
            widthDp = parsed.widthDp,
            heightDp = parsed.heightDp,
            isBadgeLike = parsed.isBadgeLike,
            isAvatarHost = parsed.isAvatarHost,
        )
    } else {
        null
    }
}

// Non-scrolling Column renderer for parent containers that already provide vertical scrolling.
@Composable
fun SegmentedMarkdownColumn(
    content: String,
    colors: MarkdownColors,
    typography: MarkdownTypography,
    imageTransformer: ImageTransformer,
    components: MarkdownComponents,
    modifier: Modifier = Modifier,
) {
    val blocks = remember(content) { splitMarkdownIntoRenderBlocks(content) }
    val flavour = remember { GFMFlavourDescriptor() }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        blocks.forEachIndexed { index, block ->
            androidx.compose.runtime.key(index, block) {
                when (block) {
                    is MarkdownRenderBlock.MarkdownText -> {
                        Markdown(
                            content = block.content,
                            colors = colors,
                            typography = typography,
                            flavour = flavour,
                            imageTransformer = imageTransformer,
                            components = components,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    is MarkdownRenderBlock.ImageWall -> {
                        MarkdownImageWall(
                            items = block.items,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MarkdownImageWall(
    items: ImmutableList<MarkdownWallItem>,
    modifier: Modifier = Modifier,
) {
    val uriHandler = LocalUriHandler.current
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items.forEachIndexed { index, item ->
            androidx.compose.runtime.key(item.imageUrl, item.href, index) {
                MarkdownWallTile(
                    item = item,
                    uriHandler = uriHandler,
                )
            }
        }
    }
}

@Composable
private fun MarkdownWallTile(
    item: MarkdownWallItem,
    uriHandler: UriHandler,
) {
    val context = LocalPlatformContext.current
    val density = LocalDensity.current
    val sceneTicket = LocalSceneTicket.current
    val (resolvedW, resolvedH) = resolveWallTileDp(item)
    val requestWidthDp = resolvedW ?: if (item.isAvatarHost) DEFAULT_AVATAR_DP else BADGE_WALL_MAX_WIDTH_DP
    val requestHeightDp = resolvedH ?: if (item.isAvatarHost) DEFAULT_AVATAR_DP else DEFAULT_BADGE_HEIGHT_DP
    val widthPx = with(density) { requestWidthDp.dp.roundToPx() }
    val heightPx = with(density) { requestHeightDp.dp.roundToPx() }
    val request =
        remember(item.imageUrl, widthPx, heightPx, sceneTicket, context) {
            buildWallImageRequest(context, item.imageUrl, widthPx, heightPx, sceneTicket)
        }
    val painter = rememberAsyncImagePainter(model = request)
    val tileModifier = buildWallTileModifier(item, resolvedW, resolvedH, uriHandler)
    Image(
        painter = painter,
        contentDescription = item.alt.ifBlank { null },
        modifier = tileModifier,
        contentScale = if (item.isAvatarHost) ContentScale.Crop else ContentScale.Fit,
    )
}

private fun resolveWallTileDp(item: MarkdownWallItem): Pair<Int?, Int?> {
    val widthDp = item.widthDp ?: if (item.isAvatarHost) DEFAULT_AVATAR_DP else null
    val heightDp =
        item.heightDp ?: when {
            item.isAvatarHost -> DEFAULT_AVATAR_DP
            item.isBadgeLike -> DEFAULT_BADGE_HEIGHT_DP
            else -> null
        }
    return widthDp to heightDp
}

private fun buildWallImageRequest(
    context: coil3.PlatformContext,
    imageUrl: String,
    widthPx: Int,
    heightPx: Int,
    sceneTicket: zed.rainxch.core.domain.scheduling.SceneTicket?,
): ImageRequest =
    ImageRequest
        .Builder(context)
        .data(imageUrl)
        .httpHeaders(MarkdownImageTransformer.buildMarkdownImageHeaders(sceneTicket))
        .size(widthPx, heightPx)
        .crossfade(false)
        .memoryCacheKey(imageUrl)
        .diskCacheKey(imageUrl)
        .memoryCachePolicy(CachePolicy.ENABLED)
        .diskCachePolicy(CachePolicy.ENABLED)
        .build()

private fun buildWallTileModifier(
    item: MarkdownWallItem,
    resolvedW: Int?,
    resolvedH: Int?,
    uriHandler: UriHandler,
): Modifier {
    val baseModifier =
        when {
            resolvedW != null && resolvedH != null -> {
                Modifier.size(resolvedW.dp, resolvedH.dp).let { mod ->
                    if (item.isAvatarHost) mod.clip(RoundedCornerShape(AVATAR_CORNER_DP.dp)) else mod
                }
            }

            resolvedW != null -> {
                Modifier.width(resolvedW.dp).heightIn(max = IMAGE_WALL_MAX_WIDTH_DP.dp)
            }

            resolvedH != null -> {
                Modifier.height(resolvedH.dp).widthIn(max = BADGE_WALL_MAX_WIDTH_DP.dp)
            }

            else -> {
                Modifier.heightIn(max = DEFAULT_BADGE_HEIGHT_DP.dp).widthIn(max = BADGE_WALL_MAX_WIDTH_DP.dp)
            }
        }
    return if (item.href != null) {
        baseModifier.clickable { openWallLinkSafely(uriHandler, item.href) }
    } else {
        baseModifier
    }
}

@Suppress("TooGenericExceptionCaught")
private fun openWallLinkSafely(
    uriHandler: UriHandler,
    href: String,
) {
    try {
        uriHandler.openUri(href)
    } catch (_: Exception) {
        return
    }
}
