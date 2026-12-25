package zed.rainxch.core.data.repository

import eu.anifantakis.lib.ksafe.KSafe
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import zed.rainxch.core.data.secure.KSafeMigrationGate
import zed.rainxch.core.data.secure.safeDelete
import zed.rainxch.core.data.secure.safeGetFlow
import zed.rainxch.core.data.secure.safePut
import zed.rainxch.core.domain.model.appearance.AppMotionPreference
import zed.rainxch.core.domain.model.appearance.ChromePlacement
import zed.rainxch.core.domain.model.installation.InstallerAttribution
import zed.rainxch.core.domain.model.installation.PresetKey

internal class TweaksExtraPreferences(
    private val ksafe: KSafe,
    private val migrationGate: KSafeMigrationGate,
) {
    fun getDiagnosticVerboseUntilEpochMs(): Flow<Long?> =
        ksafe
            .gatedGetFlow<Long?>(migrationGate, K_DIAG_VERBOSE_UNTIL_EPOCH_MS, null)
            .map { value -> value?.takeIf { it > 0L } }

    suspend fun setDiagnosticVerboseUntilEpochMs(untilEpochMs: Long?) {
        migrationGate.await()
        if (untilEpochMs == null || untilEpochMs <= 0L) {
            ksafe.safeDelete(K_DIAG_VERBOSE_UNTIL_EPOCH_MS)
        } else {
            ksafe.safePut(K_DIAG_VERBOSE_UNTIL_EPOCH_MS, untilEpochMs)
        }
    }

    fun getLastReportedCrashFile(): Flow<String?> =
        ksafe
            .gatedGetFlow<String?>(migrationGate, K_LAST_REPORTED_CRASH_FILE, null)
            .map { raw -> raw?.trim()?.takeIf(String::isNotEmpty) }

    suspend fun setLastReportedCrashFile(fileName: String) {
        migrationGate.await()
        val normalized = fileName.trim()
        if (normalized.isEmpty()) {
            ksafe.safeDelete(K_LAST_REPORTED_CRASH_FILE)
        } else {
            ksafe.safePut(K_LAST_REPORTED_CRASH_FILE, normalized)
        }
    }

    fun getMotionPreference(): Flow<AppMotionPreference> =
        ksafe
            .gatedGetFlow(migrationGate, K_MOTION_PREFERENCE, "")
            .map { raw -> AppMotionPreference.fromName(raw.ifEmpty { null }) }

    suspend fun setMotionPreference(pref: AppMotionPreference) {
        migrationGate.await()
        ksafe.safePut(K_MOTION_PREFERENCE, pref.name)
    }

    fun getAutoTranslateRepoCards(): Flow<Boolean> = ksafe.gatedGetFlow(migrationGate, K_AUTO_TRANSLATE_REPO_CARDS, false)

    suspend fun setAutoTranslateRepoCards(enabled: Boolean) {
        migrationGate.await()
        ksafe.safePut(K_AUTO_TRANSLATE_REPO_CARDS, enabled)
    }

    fun getChromePlacement(): Flow<ChromePlacement> =
        ksafe
            .gatedGetFlow(migrationGate, K_CHROME_PLACEMENT, "")
            .map { raw -> ChromePlacement.fromName(raw.ifEmpty { null }) }

    suspend fun setChromePlacement(placement: ChromePlacement) {
        migrationGate.await()
        ksafe.safePut(K_CHROME_PLACEMENT, placement.name)
    }

    private companion object {
        const val K_DIAG_VERBOSE_UNTIL_EPOCH_MS = "diagnostic_verbose_until_epoch_ms"
        const val K_LAST_REPORTED_CRASH_FILE = "last_reported_crash_file"
        const val K_MOTION_PREFERENCE = "app_motion_preference"
        const val K_AUTO_TRANSLATE_REPO_CARDS = "auto_translate_repo_cards"
        const val K_CHROME_PLACEMENT = "chrome_placement"
    }
}

private inline fun <reified T> KSafe.gatedGetFlow(
    migrationGate: KSafeMigrationGate,
    key: String,
    default: T,
): Flow<T> =
    flow {
        migrationGate.await()
        emitAll(safeGetFlow(key, default))
    }

internal fun decodeInstallerAttributionPreference(raw: String?): InstallerAttribution {
    if (raw.isNullOrBlank()) return InstallerAttribution.SystemDefault
    val parts = raw.split(":", limit = 2)
    return when (parts[0]) {
        "preset" -> {
            val key = parts.getOrNull(1)?.let(PresetKey::fromName)
            if (key != null) InstallerAttribution.Preset(key) else InstallerAttribution.SystemDefault
        }

        "custom" -> {
            val name = parts.getOrNull(1).orEmpty()
            if (name.isNotBlank()) InstallerAttribution.Custom(name) else InstallerAttribution.SystemDefault
        }

        else -> {
            InstallerAttribution.SystemDefault
        }
    }
}

internal fun encodeInstallerAttributionPreference(attribution: InstallerAttribution): String =
    when (attribution) {
        InstallerAttribution.SystemDefault -> ""
        is InstallerAttribution.Preset -> "preset:${attribution.key.name}"
        is InstallerAttribution.Custom -> "custom:${attribution.packageName.trim()}"
    }
