package zed.rainxch.konsist

import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class UiMotionSlotRulesTest {
    private val production = appProduction

    @Test
    fun feature_modules_must_use_core_motion_slots_instead_of_raw_animation_apis() {
        val forbiddenImportsOrCalls =
            listOf(
                Regex("""\bAnimatedVisibility\b"""),
                Regex("""\bAnimatedContent\b"""),
                Regex("""\bCrossfade\b"""),
                Regex("""\banimateContentSize\b"""),
                Regex("""\btween\s*\("""),
                Regex("""\bspring\s*\("""),
                Regex("""\bkeyframes\s*\("""),
            )
        val violations = mutableListOf<String>()
        production.files
            .filter { it.relativePath.startsWith("feature/") && it.relativePath.endsWith(".kt") }
            .forEach { file ->
                file.text.lines().forEachIndexed { index, rawLine ->
                    val line = rawLine.trim()
                    if (line.startsWith("//") || line.startsWith("*")) return@forEachIndexed
                    forbiddenImportsOrCalls.forEach { pattern ->
                        if (pattern.containsMatchIn(line)) {
                            violations.add("${file.relativePath}:${index + 1}: ${pattern.pattern}")
                        }
                    }
                }
            }
        assertTrue(
            violations.isEmpty(),
            "feature/* must route animations through :core:presentation motion slots: ${violations.joinToString()}",
        )
    }

    @Test
    fun overlay_hosts_provide_or_delegate_local_overlay_dismiss() {
        val sheetFile = production.files.firstOrNull { it.relativePath.endsWith("KomiSheet.kt") }
        val dialogFile = production.files.firstOrNull { it.relativePath.endsWith("KomiDialog.kt") }
        val adaptiveOverlayFile =
            production.files.firstOrNull { it.relativePath.endsWith("KomiAdaptiveOverlay.kt") }
        val dropdownFile = production.files.firstOrNull { it.relativePath.endsWith("KomiDropdown.kt") }
        val localDismissFile =
            production.files.firstOrNull { it.relativePath.endsWith("LocalOverlayDismiss.kt") }

        assertNotNull(sheetFile, "KomiSheet.kt must exist")
        assertNotNull(dialogFile, "KomiDialog.kt must exist")
        assertNotNull(adaptiveOverlayFile, "KomiAdaptiveOverlay.kt must exist")
        assertNotNull(dropdownFile, "KomiDropdown.kt must exist")
        assertNotNull(localDismissFile, "LocalOverlayDismiss.kt must exist")

        assertTrue(
            localDismissFile.text.contains("val LocalOverlayDismiss =") &&
                localDismissFile.text.contains("val LocalOverlayDismissWithAction ="),
            "LocalOverlayDismiss.kt must define both LocalOverlayDismiss and LocalOverlayDismissWithAction.",
        )
        assertTrue(
            sheetFile.text.contains("LocalOverlayDismiss provides"),
            "KomiSheet.kt must provide LocalOverlayDismiss.",
        )
        assertTrue(
            dialogFile.text.contains("OverlayDialogTransitionHost"),
            "KomiDialog.kt must host dialogs inside OverlayDialogTransitionHost.",
        )
        assertTrue(
            adaptiveOverlayFile.text.contains("LocalOverlayDismiss provides") &&
                adaptiveOverlayFile.text.contains("OverlayDialogTransitionHost"),
            "KomiAdaptiveOverlay.kt must provide LocalOverlayDismiss across sheet and dialog paths.",
        )
        assertTrue(
            dropdownFile.text.contains("rememberOverlayDismiss"),
            "KomiDropdown.kt compact sheet branch must dismiss via rememberOverlayDismiss.",
        )
    }

    @Test
    fun segmented_switch_caps_pixel_offset_instead_of_viewport_percentage() {
        val specsFile = production.files.firstOrNull { it.relativePath.endsWith("KomiMotionSpecs.kt") }
        assertNotNull(specsFile, "KomiMotionSpecs.kt must exist")
        val body =
            specsFile.text
                .substringAfter("fun segmentedSwitch(")
                .substringBefore("fun drillInEnter(")
        assertTrue(
            !body.contains("fullWidth *"),
            "KomiMotionSpecs.segmentedSwitch must cap fixed pixel travel instead of multiplying fullWidth.",
        )
        assertTrue(
            body.contains("SEGMENT_MAX_SLIDE_PX"),
            "KomiMotionSpecs.segmentedSwitch must reference SEGMENT_MAX_SLIDE_PX.",
        )
    }

    @Test
    fun predictive_back_frame_interpolates_corner_radius_continuously() {
        val backFrameFile =
            production.files.firstOrNull { it.relativePath.endsWith("KomiPredictiveBackFrame.kt") }
        assertNotNull(backFrameFile, "KomiPredictiveBackFrame.kt must exist")
        assertTrue(
            backFrameFile.text.contains("lerp(0.dp, maxCorner"),
            "KomiPredictiveBackFrame.kt must continuously lerp corner radius from 0.dp to maxCorner.",
        )
    }
}
