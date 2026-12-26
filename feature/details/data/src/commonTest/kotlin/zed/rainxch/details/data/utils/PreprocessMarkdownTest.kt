package zed.rainxch.details.data.utils

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PreprocessMarkdownTest {
    private val baseUrl = "https://raw.githubusercontent.com/komi-store/komi-store/main/"
    private val linkBaseUrl = "https://github.com/komi-store/komi-store/blob/main/"

    @Test
    fun an_html_table_becomes_plain_blocks_without_code_indentation() {
        val readme =
            """
            <table align="center">
              <tr>
                <td align="center">
                  <a href="https://github.com/rainxchzed"><b>rainxchzed</b></a>
                  <br />
                  <img src="https://img.shields.io/badge/Creator-3D4654?style=flat-square" alt="Creator" />
                </td>
              </tr>
            </table>
            """.trimIndent()

        assertEquals(
            "[**rainxchzed**](https://github.com/rainxchzed)\n\n**Creator**",
            preprocessMarkdown(readme, baseUrl, linkBaseUrl),
        )
    }

    @Test
    fun indented_code_outside_a_table_keeps_its_indentation() {
        val readme = "Run it:\n\n    ./gradlew run"

        assertEquals(readme, preprocessMarkdown(readme, baseUrl))
    }

    @Test
    fun linked_html_img_preserves_outer_link_and_pixel_dimensions_without_truncation() {
        val readme =
            """<a href="docs/user.md"><img src="assets/avatar.png" width="48" height="48" alt="Alice"></a>"""

        assertEquals(
            "[![Alice](https://raw.githubusercontent.com/komi-store/komi-store/main/assets/avatar.png#ghs-wh=48x48)]" +
                "(https://github.com/komi-store/komi-store/blob/main/docs/user.md)",
            preprocessMarkdown(readme, baseUrl, linkBaseUrl),
        )
    }

    @Test
    fun percentage_width_banner_does_not_inject_fixed_pixel_dimensions() {
        val readme = """<img src="assets/banner.png" width="100%" alt="Banner" />"""

        assertEquals(
            "![Banner](https://raw.githubusercontent.com/komi-store/komi-store/main/assets/banner.png)",
            preprocessMarkdown(readme, baseUrl, linkBaseUrl),
        )
    }

    @Test
    fun linked_markdown_image_resolves_inner_and_outer_relative_urls_cleanly() {
        val readme = "[![Badge](assets/icon.png)](docs/guide.md)"

        assertEquals(
            "[![Badge](https://raw.githubusercontent.com/komi-store/komi-store/main/assets/icon.png)]" +
                "(https://github.com/komi-store/komi-store/blob/main/docs/guide.md)",
            preprocessMarkdown(readme, baseUrl, linkBaseUrl),
        )
    }

    @Test
    fun openclaw_bot_brackets_bare_avatars_parenthesized_urls_and_sponsor_table_stay_intact() {
        val sponsorSrc = "https://raw.githubusercontent.com/openclaw/openclaw/main/docs/assets/sponsors/nvidia-dark.svg"
        val avatars = "https://avatars.githubusercontent.com"
        val botA =
            """<a href="https://github.com/apps/github-actions">""" +
                """<img src="$avatars/in/15368?v=4&s=48" width="48" height="48" alt="github-actions[bot]"></a>"""
        val botB =
            """<a href="https://github.com/apps/clawdinator">""" +
                """<img src="$avatars/in/999?v=4&s=48" width="48" height="48" alt="clawdinator[bot]"></a>"""
        val botC =
            """<a href="https://github.com/apps/google-labs-jules">""" +
                """<img src="$avatars/in/777?v=4&s=48" width="48" height="48" alt="google-labs-jules[bot]"></a>"""
        val bare = """<img src="$avatars/u/10785178?v=4&s=48" width="48" height="48" alt="graysurf">"""
        val sponsorCell =
            """<td align="center"><a href="https://www.nvidia.com/"><picture>""" +
                """<source media="(prefers-color-scheme: light)" srcset="docs/nvidia.svg">""" +
                """<img src="$sponsorSrc" alt="NVIDIA" height="28"></picture></a></td>"""
        val readme =
            """
            <table>
              <tr>
                $sponsorCell
              </tr>
            </table>

            $botA $botB $botC $bare

            [![native[bot]](assets/icon_(1).png)](docs/user_(1).md)
            """.trimIndent()

        val result = preprocessMarkdown(readme, baseUrl, linkBaseUrl)

        assertTrue(
            result.contains(
                "[![github-actions(bot)]($avatars/in/15368?v=4&s=48#ghs-wh=48x48)]" +
                    "(https://github.com/apps/github-actions)",
            ),
        )
        assertTrue(
            result.contains(
                "[![clawdinator(bot)]($avatars/in/999?v=4&s=48#ghs-wh=48x48)]" +
                    "(https://github.com/apps/clawdinator)",
            ),
        )
        assertTrue(
            result.contains(
                "[![google-labs-jules(bot)]($avatars/in/777?v=4&s=48#ghs-wh=48x48)]" +
                    "(https://github.com/apps/google-labs-jules)",
            ),
        )
        assertTrue(result.contains("![graysurf]($avatars/u/10785178?v=4&s=48#ghs-wh=48x48)"))
        assertTrue(
            result.contains(
                "[![native(bot)](https://raw.githubusercontent.com/komi-store/komi-store/main/assets/icon_(1).png)]" +
                    "(https://github.com/komi-store/komi-store/blob/main/docs/user_(1).md)",
            ),
        )
        assertTrue(result.contains("[![NVIDIA]($sponsorSrc#ghs-wh=0x28)](https://www.nvidia.com/)"))
        assertFalse(result.contains("[bot]("), "plain link regex must never tear image alt brackets")
    }

    @Test
    fun html_comments_are_stripped_outside_fences_but_preserved_inside_nested_fences_and_inline_code() {
        val readme =
            """
            Intro <!-- strip-inline --> line with `<!-- keep-inline -->` code.

            <!-- clawtributors:hidden:start
            huge hidden contributor list
            line 2
            clawtributors:hidden:end -->

            ````markdown
            ```html
            <!-- keep-in-nested-fence -->
            ```
            <!-- keep-after-inner-3-backticks -->
            ````
            """.trimIndent()

        val result = preprocessMarkdown(readme, baseUrl, linkBaseUrl)

        assertFalse(result.contains("strip-inline"))
        assertFalse(result.contains("huge hidden contributor list"))
        assertTrue(result.contains("`<!-- keep-inline -->`"))
        assertTrue(result.contains("<!-- keep-in-nested-fence -->"))
        assertTrue(result.contains("<!-- keep-after-inner-3-backticks -->"))
    }
}
