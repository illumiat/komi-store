package zed.rainxch.core.presentation.components.markdown

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import com.mikepenz.markdown.model.ImageWidth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MarkdownImageTransformerTest {
    @Test
    fun parseMarkdownImageUrlExtractsDimensionsAndStripsSyntheticFragmentCleanly() {
        val parsed =
            assertNotNull(
                MarkdownImageTransformer.parseMarkdownImageUrl(
                    "https://avatars.githubusercontent.com/u/101?v=4&s=48#ghs-wh=48x48",
                ),
            )
        assertEquals("https://avatars.githubusercontent.com/u/101?v=4&s=48", parsed.cleanUrl)
        assertEquals(48, parsed.widthDp)
        assertEquals(48, parsed.heightDp)
        assertTrue(parsed.isAvatarHost)
        assertFalse(parsed.isBadgeLike)

        val withExistingHash =
            assertNotNull(
                MarkdownImageTransformer.parseMarkdownImageUrl(
                    "https://example.com/icon.png#section&ghs-wh=64x32",
                ),
            )
        assertEquals("https://example.com/icon.png#section", withExistingHash.cleanUrl)
        assertEquals(64, withExistingHash.widthDp)
        assertEquals(32, withExistingHash.heightDp)

        val percentBanner =
            assertNotNull(
                MarkdownImageTransformer.parseMarkdownImageUrl("https://example.com/banner.png"),
            )
        assertNull(percentBanner.widthDp)
        assertNull(percentBanner.heightDp)
    }

    @Test
    fun parseMarkdownImageUrlReadsAvatarSizeParamWhenNoSyntheticFragmentExists() {
        val parsed =
            assertNotNull(
                MarkdownImageTransformer.parseMarkdownImageUrl(
                    "https://avatars.githubusercontent.com/u/42?v=4&s=48",
                ),
            )
        assertEquals("https://avatars.githubusercontent.com/u/42?v=4&s=48", parsed.cleanUrl)
        assertEquals(48, parsed.widthDp)
        assertEquals(48, parsed.heightDp)
        assertTrue(parsed.isAvatarHost)
    }

    @Test
    fun twoOrThreeTopBadgesAggregateIntoOneHorizontalImageWall() {
        val markdown =
            """
            [![CI](https://img.shields.io/github/actions/workflow/status/acme/app/ci.yml)](https://github.com/acme/app/actions)
            [![License](https://img.shields.io/badge/license-MIT-blue)](https://github.com/acme/app/blob/main/LICENSE)
            [![Release](https://img.shields.io/github/v/release/acme/app)](https://github.com/acme/app/releases)
            """.trimIndent()

        val blocks = splitMarkdownIntoRenderBlocks(markdown)
        assertEquals(1, blocks.size)
        val wall = assertIs<MarkdownRenderBlock.ImageWall>(blocks.single())
        assertEquals(3, wall.items.size)
        assertTrue(wall.items.all { it.isBadgeLike })
        assertEquals("https://github.com/acme/app/actions", wall.items[0].href)
    }

    @Test
    fun openClaw648AvatarWallWithBotsBareImagesAndMixedIntroSplitsInto27SlicesOf24() {
        val avatarBase = "https://avatars.githubusercontent.com"
        val tokens =
            (1..648).map { idx ->
                when (idx) {
                    58 -> {
                        "[![github-actions[bot]]($avatarBase/in/15368?v=4&s=48#ghs-wh=48x48)]" +
                            "(https://github.com/apps/github-actions)"
                    }

                    145 -> {
                        "![graysurf]($avatarBase/u/10785178?v=4&s=48#ghs-wh=48x48)"
                    }

                    204 -> {
                        "![Mrseenz]($avatarBase/u/101962919?v=4&s=48#ghs-wh=48x48)"
                    }

                    400 -> {
                        "[![clawdinator[bot]]($avatarBase/in/999?v=4&s=48#ghs-wh=48x48)]" +
                            "(https://github.com/apps/clawdinator)"
                    }

                    512 -> {
                        "[![google-labs-jules[bot]]($avatarBase/in/777?v=4&s=48#ghs-wh=48x48)]" +
                            "(https://github.com/apps/google-labs-jules)"
                    }

                    else -> {
                        "[![u$idx]($avatarBase/u/$idx?v=4&s=48#ghs-wh=48x48)](https://github.com/u$idx)"
                    }
                }
            }
        val avatarLines =
            "Thanks to all clawtributors:\n" +
                tokens.chunked(10).joinToString("\n") { it.joinToString(" ") }
        val header =
            """
            # OpenClaw

            ```kotlin
            val keep = "code fence must stay intact"
            ```

            | ColA | ColB |
            | --- | --- |
            | v1 | v2 |
            """.trimIndent()
        val markdown = "$header\n\n$avatarLines"

        val blocks = splitMarkdownIntoRenderBlocks(markdown)
        val walls = blocks.filterIsInstance<MarkdownRenderBlock.ImageWall>()
        val texts = blocks.filterIsInstance<MarkdownRenderBlock.MarkdownText>()

        assertEquals(27, walls.size, "648 avatars must split into 27 slices of at most 24 items")
        assertTrue(walls.all { it.items.size == 24 })
        assertEquals(648, walls.sumOf { it.items.size })
        assertTrue(texts.any { it.content.contains("Thanks to all clawtributors:") })
        assertTrue(texts.any { it.content.contains("code fence must stay intact") })
        assertTrue(texts.any { it.content.contains("| ColA | ColB |") })
        val inlineImageRegex = Regex("""!\[[^\]]*\]\([^)]+\)""")
        assertTrue(
            texts.all { inlineImageRegex.findAll(it.content).count() <= 2 },
            "No MarkdownText block may retain an inline image burst",
        )
    }

    @Test
    fun singleInlineBadgeDoesNotSplitSurroundingSentence() {
        val markdown = "Build [![CI](https://img.shields.io/badge/ci-ok-green)](https://example.com) passes cleanly."

        val blocks = splitMarkdownIntoRenderBlocks(markdown)

        assertEquals(1, blocks.size)
        val text = assertIs<MarkdownRenderBlock.MarkdownText>(blocks.single())
        assertEquals(markdown, text.content)
    }

    @Test
    fun heightOnlyCompactLogosFormWallAndLockPlaceholderHeightWithoutFullWidthStretch() {
        val sponsorRow =
            "[![Blacksmith](https://example.com/blacksmith.png#ghs-wh=0x28)](https://blacksmith.sh/) " +
                "[![Convex](https://example.com/convex.png#ghs-wh=0x24)](https://convex.dev/)"
        val blocks = splitMarkdownIntoRenderBlocks(sponsorRow)
        val wall = assertIs<MarkdownRenderBlock.ImageWall>(blocks.single())
        assertEquals(2, wall.items.size)
        assertEquals(28, wall.items[0].heightDp)
        assertNull(wall.items[0].widthDp)

        val transformer = MarkdownImageTransformer()
        val density = Density(density = 2f, fontScale = 1f)
        val container = Size(width = 1080f, height = 2400f)
        val svgLink = "https://raw.githubusercontent.com/openclaw/openclaw/main/docs/assets/sponsors/nvidia-dark.svg#ghs-wh=0x28"

        val beforeDecode =
            transformer.placeholderConfig(
                link = svgLink,
                density = density,
                containerSize = container,
                imageWidth = ImageWidth.IMAGE_WIDTH,
                imageSize = Size.Unspecified,
                imageSizeChanged = null,
            )
        assertEquals(28f, beforeDecode.size.height)
        assertTrue(beforeDecode.size.width <= 220f)

        val afterDecode =
            transformer.placeholderConfig(
                link = svgLink,
                density = density,
                containerSize = container,
                imageWidth = ImageWidth.IMAGE_WIDTH,
                imageSize = Size(width = 1000f, height = 200f),
                imageSizeChanged = null,
            )
        assertEquals(28f, afterDecode.size.height)
        assertEquals(140f, afterDecode.size.width)
    }
}
