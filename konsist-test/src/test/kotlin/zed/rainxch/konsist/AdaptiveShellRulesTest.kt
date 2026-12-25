package zed.rainxch.konsist

import kotlin.test.Test
import kotlin.test.assertTrue

class AdaptiveShellRulesTest {
    private val production = appProduction

    @Test
    fun no_removed_legacy_shell_or_placeholder_symbols() {
        val forbidden =
            listOf(
                "EmptyDetailPlaceholder",
                "HandToTabCard",
                "HorizontalFloatingToolbar",
            )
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
}
