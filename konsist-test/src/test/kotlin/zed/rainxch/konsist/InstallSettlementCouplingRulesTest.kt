package zed.rainxch.konsist

import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import kotlin.test.Test
import kotlin.test.assertTrue

class InstallSettlementCouplingRulesTest {
    private val production = appProduction

    private val kernelFiles: List<KoFileDeclaration> by lazy {
        production.files.filter { it.packagee?.name == SETTLEMENT_KERNEL_PACKAGE }
    }

    @Test
    fun settlement_kernel_is_pure_and_decoupled_from_installed_app_and_update_verdict() {
        assertTrue(kernelFiles.isNotEmpty(), "Expected files in $SETTLEMENT_KERNEL_PACKAGE")

        val violations = mutableListOf<String>()
        for (file in kernelFiles) {
            val isDedicatedPortFile = file.nameWithExtension.endsWith("Port.kt")
            file.imports
                .filter { imp -> FORBIDDEN_DECOUPLING_IMPORTS.any { imp.name == it || imp.name.startsWith(it) } }
                .forEach { imp -> violations += "${file.relativePath}: forbidden coupling import '${imp.name}'" }

            if (!isDedicatedPortFile) {
                file.imports
                    .filter { imp -> FORBIDDEN_KERNEL_IMPORTS.any { imp.name.startsWith(it) } }
                    .forEach { imp -> violations += "${file.relativePath}: forbidden IO/framework import '${imp.name}'" }
            }

            val portInterfaceNames =
                file
                    .interfaces(includeNested = true)
                    .filter { it.name.endsWith("Port") }
                    .map { it.name }
                    .toSet()

            file
                .functions(includeNested = true)
                .filter { fn -> fn.hasSuspendModifier }
                .filterNot { fn ->
                    isDedicatedPortFile ||
                        portInterfaceNames.any { portName -> fn.containingDeclaration.toString().contains(portName) }
                }.forEach { fn ->
                    violations += "${file.relativePath}: suspend function '${fn.name}' outside *Port interface"
                }

            val stripped = stripCommentsAndStrings(file.text)
            FORBIDDEN_WALL_CLOCK_TOKENS
                .filter { token -> stripped.contains(token) }
                .forEach { token ->
                    violations += "${file.relativePath}: wall-clock call '$token' is forbidden in pure settlement kernel"
                }
        }

        assertTrue(
            violations.isEmpty(),
            "Install settlement kernel purity/decoupling violations:\n${violations.joinToString("\n")}",
        )
    }

    @Test
    fun settlement_kernel_enforces_unidirectional_dag() {
        val unranked = kernelFiles.filterNot { it.nameWithExtension in DAG_RANKS }
        assertTrue(
            unranked.isEmpty(),
            "Assign a DAG rank in InstallSettlementCouplingRulesTest for new $SETTLEMENT_KERNEL_PACKAGE files: " +
                unranked.joinToString { it.nameWithExtension },
        )

        val declarationsByRank: Map<Int, Set<String>> =
            kernelFiles
                .groupBy { DAG_RANKS.getValue(it.nameWithExtension) }
                .mapValues { (_, filesAtRank) ->
                    buildSet {
                        filesAtRank.forEach { file ->
                            file.classes(includeNested = false).forEach { add(it.name) }
                            file.objects(includeNested = false).forEach { add(it.name) }
                            file.interfaces(includeNested = false).forEach { add(it.name) }
                        }
                    }
                }

        val violations = mutableListOf<String>()
        for (file in kernelFiles) {
            val rank = DAG_RANKS.getValue(file.nameWithExtension)
            val stripped = stripCommentsAndStrings(file.text)
            for ((higherRank, higherSymbols) in declarationsByRank) {
                if (higherRank <= rank) continue
                for (symbol in higherSymbols) {
                    val pattern = Regex("""\b${Regex.escape(symbol)}\b""")
                    if (pattern.containsMatchIn(stripped)) {
                        violations +=
                            "${file.relativePath} (L$rank) references higher-layer symbol '$symbol' (L$higherRank)"
                    }
                }
            }
        }

        assertTrue(
            violations.isEmpty(),
            "Install settlement DAG upward reference violations:\n${violations.joinToString("\n")}",
        )
    }

    @Test
    fun installed_app_updates_stays_slim_and_projection_stays_decoupled_from_settlement() {
        val violations = mutableListOf<String>()

        val updatesFile =
            production.files.singleOrNull { it.nameWithExtension == "InstalledAppUpdates.kt" }
                ?: error("InstalledAppUpdates.kt not found")
        val lineCount = updatesFile.text.lines().size
        if (lineCount > MAX_INSTALLED_APP_UPDATES_LINES) {
            violations +=
                "${updatesFile.relativePath}: $lineCount lines exceeds anti-god-file cap ($MAX_INSTALLED_APP_UPDATES_LINES)"
        }

        val projectionFile =
            production.files.singleOrNull { it.nameWithExtension == "PostInstallSnapshotProjection.kt" }
                ?: error("PostInstallSnapshotProjection.kt not found")
        projectionFile.imports
            .filter { it.name.startsWith("$SETTLEMENT_KERNEL_PACKAGE.") }
            .forEach { imp ->
                violations += "${projectionFile.relativePath}: must not import settlement symbol '${imp.name}'"
            }

        assertTrue(
            violations.isEmpty(),
            "InstalledAppUpdates / PostInstallSnapshotProjection boundary violations:\n${violations.joinToString("\n")}",
        )
    }

    @Test
    fun app_and_feature_layers_never_implement_bespoke_apk_hash_settlement() {
        val violations = mutableListOf<String>()
        production.files
            .filter {
                it.relativePath.startsWith("androidApp/") ||
                    it.relativePath.startsWith("feature/") ||
                    it.relativePath.startsWith("composeApp/")
            }.forEach { file ->
                file.imports
                    .filter { imp ->
                        imp.name.startsWith("zed.rainxch.core.data.settlement.") ||
                            imp.name.endsWith(".ParkedInstallSettler") ||
                            imp.name.endsWith(".parkedBytesMatch")
                    }.forEach { imp ->
                        violations += "${file.relativePath}: forbidden direct settlement import '${imp.name}'"
                    }
            }

        assertTrue(
            violations.isEmpty(),
            "Bespoke settlement bypass violations:\n${violations.joinToString("\n")}",
        )
    }

    private fun stripCommentsAndStrings(source: String): String =
        source
            .replace(BLOCK_COMMENT_REGEX, " ")
            .replace(LINE_COMMENT_REGEX, " ")
            .replace(TRIPLE_QUOTED_STRING_REGEX, "\"\"")
            .replace(DOUBLE_QUOTED_STRING_REGEX, "\"\"")

    private companion object {
        const val SETTLEMENT_KERNEL_PACKAGE = "zed.rainxch.core.domain.settlement"
        const val MAX_INSTALLED_APP_UPDATES_LINES = 320

        val DAG_RANKS =
            mapOf(
                "SettlementModels.kt" to 0,
                "InstallSettlementJudge.kt" to 1,
                "InstallSettlementPort.kt" to 2,
            )

        val FORBIDDEN_DECOUPLING_IMPORTS =
            listOf(
                "zed.rainxch.core.domain.model.installation.InstalledApp",
                "zed.rainxch.core.data.local.db.entities.InstalledAppEntity",
                "zed.rainxch.core.domain.update.",
            )

        val FORBIDDEN_KERNEL_IMPORTS =
            listOf(
                "kotlinx.coroutines.",
                "io.ktor.",
                "okhttp3.",
                "okio.",
                "androidx.room.",
                "androidx.sqlite.",
                "androidx.compose.",
                "androidx.lifecycle.",
                "android.",
                "org.koin.",
                "java.io.",
                "java.nio.",
                "java.net.",
            )

        val FORBIDDEN_WALL_CLOCK_TOKENS =
            listOf(
                "System.currentTimeMillis",
                "System.nanoTime",
                "Clock.System.now",
            )

        val BLOCK_COMMENT_REGEX = Regex("""/\*[\s\S]*?\*/""")
        val LINE_COMMENT_REGEX = Regex("""//[^\r\n]*""")
        val TRIPLE_QUOTED_STRING_REGEX = Regex("""""\"[\s\S]*?""\"""")
        val DOUBLE_QUOTED_STRING_REGEX = Regex(""""(?:\\.|[^"\\\r\n])*"""")
    }
}
