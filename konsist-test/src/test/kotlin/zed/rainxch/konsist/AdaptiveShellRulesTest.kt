package zed.rainxch.konsist

import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AdaptiveShellRulesTest {
    private val production = appProduction

    @Test
    fun no_removed_legacy_shell_or_placeholder_symbols() {
        val forbidden = listOf("EmptyDetailPlaceholder", "DetailsCollapsedLeadingPill")
        val violations = mutableListOf<String>()
        production.files
            .filter { it.relativePath.endsWith(".kt") }
            .forEach { file ->
                forbidden.forEach { symbol ->
                    if (file.text.contains(symbol)) {
                        violations.add("${file.relativePath}: $symbol")
                    }
                }
            }
        assertTrue(
            violations.isEmpty(),
            "Removed adaptive shell symbols must not reappear: ${violations.joinToString()}",
        )
    }

    @Test
    fun horizontal_floating_toolbar_is_confined_to_komi_action_bar() {
        val violations =
            production.files
                .filter { it.relativePath.endsWith(".kt") }
                .filter { it.text.contains("HorizontalFloatingToolbar") }
                .filterNot { it.relativePath.endsWith("KomiActionBar.kt") }
                .map { it.relativePath }
        assertTrue(
            violations.isEmpty(),
            "HorizontalFloatingToolbar must only be used inside KomiActionBar.kt: ${violations.joinToString()}",
        )
    }

    @Test
    fun adaptive_shell_isolates_rail_from_ime_and_safe_drawing_insets() {
        val file =
            production.files.firstOrNull { it.relativePath.endsWith("KomiAdaptiveShell.kt") }
        assertNotNull(file, "KomiAdaptiveShell.kt must exist")
        assertTrue(
            !file.text.contains("safeDrawing") && !file.text.contains("WindowInsets.ime"),
            "KomiAdaptiveShell must consume systemBars union displayCutout instead of safeDrawing/ime.",
        )
    }

    @Test
    fun root_app_navigation_does_not_subscribe_to_full_apps_state() {
        val file =
            production.files.firstOrNull { it.relativePath.endsWith("AppNavigation.kt") }
        assertNotNull(file, "AppNavigation.kt must exist")
        val rootBody = file.text.substringAfter("fun AppNavigation(").substringBefore("private fun AppNavHost")
        assertTrue(
            !rootBody.contains("AppsViewModel") && !rootBody.contains("appsState"),
            "Root AppNavigation must not collect AppsViewModel/appsState; project hasUpdates via InstalledAppsRepository.",
        )
    }

    @Test
    fun komi_tab_card_maintains_single_spring_owner_without_animate_content_size() {
        val file =
            production.files.firstOrNull { it.relativePath.endsWith("KomiTabCard.kt") }
        assertNotNull(file, "KomiTabCard.kt must exist")
        assertTrue(
            !file.text.contains("animateContentSize"),
            "KomiTabCard must not combine animateContentSize with AnimatedVisibility.",
        )
    }

    @Test
    fun low_pressure_image_pipeline_avoids_subcompose_and_wave_spinners_with_bounded_decoder() {
        val subcomposeViolations =
            production.files
                .filter { it.relativePath.endsWith(".kt") }
                .filter { it.text.contains("SubcomposeAsyncImage") }
                .map { it.relativePath }
        assertTrue(
            subcomposeViolations.isEmpty(),
            "Do not use SubcomposeAsyncImage in production code: ${subcomposeViolations.joinToString()}",
        )

        val imageFile = production.files.firstOrNull { it.relativePath.endsWith("GitHubStoreImage.kt") }
        assertNotNull(imageFile, "GitHubStoreImage.kt must exist")
        assertTrue(
            !imageFile.text.contains("CircularWavyProgressIndicator"),
            "GitHubStoreImage must not run concurrent CircularWavyProgressIndicator animations in lists.",
        )

        val loaderFile = production.files.firstOrNull { it.relativePath.endsWith("KomiImageLoaderFactory.kt") }
        assertNotNull(loaderFile, "KomiImageLoaderFactory.kt must exist")
        val parallelism =
            Regex("""MAX_COIL_DECODE_PARALLELISM\s*=\s*(\d+)""")
                .find(loaderFile.text)
                ?.groupValues
                ?.get(1)
                ?.toIntOrNull()
        assertTrue(
            parallelism != null && parallelism <= 3,
            "MAX_COIL_DECODE_PARALLELISM must be <= 3, was $parallelism",
        )
        assertTrue(
            loaderFile.text.contains("memoryCache") && loaderFile.text.contains("diskCache"),
            "KomiImageLoaderFactory must configure explicit bounded memoryCache and diskCache.",
        )
    }

    @Test
    fun feature_modules_do_not_hardcode_underdamped_springs() {
        val underdampedSpring = Regex("""spring\s*\([^)]*dampingRatio\s*=\s*0\.""")
        val violations =
            production.files
                .filter { it.relativePath.startsWith("feature/") && it.relativePath.endsWith(".kt") }
                .filter { underdampedSpring.containsMatchIn(it.text) }
                .map { it.relativePath }
        assertTrue(
            violations.isEmpty(),
            "Use PersonalityMotion tokens instead of hardcoded underdamped spring(): ${violations.joinToString()}",
        )
    }

    @Test
    fun core_secondary_list_screens_use_without_bottom_for_edge_to_edge_scroll() {
        val requiredScreens =
            listOf(
                "DetailsRoot.kt",
                "DiagnosticsScreen.kt",
                "InboxScreen.kt",
                "IssuesRoot.kt",
                "PullsRoot.kt",
                "SecurityRoot.kt",
                "StarredReposRoot.kt",
                "FavouritesRoot.kt",
                "RecentlyViewedRoot.kt",
                "DeveloperProfileRoot.kt",
            )
        val missing =
            requiredScreens.filter { fileName ->
                val file = production.files.firstOrNull { it.relativePath.endsWith(fileName) }
                file == null || !file.text.contains(".withoutBottom()")
            }
        assertTrue(
            missing.isEmpty(),
            "Secondary list screens must consume innerPadding.withoutBottom() for edge-to-edge scroll: " +
                missing.joinToString(),
        )
    }
}
