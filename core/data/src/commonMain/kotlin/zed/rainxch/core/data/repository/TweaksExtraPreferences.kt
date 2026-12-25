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
import zed.rainxch.core.domain.model.settings.OpenAiCompatibleDefaults
import zed.rainxch.core.domain.model.settings.OpenAiTranslationPrompt

@Suppress("TooManyFunctions")
internal class TweaksExtraPreferences(
    private val ksafe: KSafe,
    private val migrationGate: KSafeMigrationGate,
) {
    private inline fun <reified T> gatedGetFlow(
        key: String,
        default: T,
    ): Flow<T> =
        flow {
            migrationGate.await()
            emitAll(ksafe.safeGetFlow(key, default))
        }

    private suspend inline fun <reified T> gatedPut(
        key: String,
        value: T,
    ) {
        migrationGate.await()
        ksafe.safePut(key, value)
    }

    private suspend fun gatedPutTrimmedOrDelete(
        key: String,
        value: String,
    ) {
        migrationGate.await()
        val trimmed = value.trim()
        if (trimmed.isEmpty()) ksafe.safeDelete(key) else ksafe.safePut(key, trimmed)
    }

    fun getDiagnosticVerboseUntilEpochMs(): Flow<Long?> =
        gatedGetFlow<Long?>(K_DIAG_VERBOSE_UNTIL_EPOCH_MS, null)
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
        gatedGetFlow<String?>(K_LAST_REPORTED_CRASH_FILE, null)
            .map { raw -> raw?.trim()?.takeIf(String::isNotEmpty) }

    suspend fun setLastReportedCrashFile(fileName: String) {
        gatedPutTrimmedOrDelete(K_LAST_REPORTED_CRASH_FILE, fileName)
    }

    fun getMotionPreference(): Flow<AppMotionPreference> =
        gatedGetFlow(K_MOTION_PREFERENCE, "")
            .map { raw -> AppMotionPreference.fromName(raw.ifEmpty { null }) }

    suspend fun setMotionPreference(pref: AppMotionPreference) = gatedPut(K_MOTION_PREFERENCE, pref.name)

    fun getAutoTranslateRepoCards(): Flow<Boolean> = gatedGetFlow(K_AUTO_TRANSLATE_REPO_CARDS, false)

    suspend fun setAutoTranslateRepoCards(enabled: Boolean) = gatedPut(K_AUTO_TRANSLATE_REPO_CARDS, enabled)

    fun getBaiduAppId(): Flow<String> = gatedGetFlow(K_BAIDU_APP_ID, "")

    suspend fun setBaiduAppId(appId: String) = gatedPutTrimmedOrDelete(K_BAIDU_APP_ID, appId)

    fun getBaiduAppSecret(): Flow<String> = gatedGetFlow(K_BAIDU_APP_SECRET, "")

    suspend fun setBaiduAppSecret(appSecret: String) = gatedPutTrimmedOrDelete(K_BAIDU_APP_SECRET, appSecret)

    fun getOpenAiBaseUrl(): Flow<String> = gatedGetFlow(K_OPENAI_BASE_URL, OpenAiCompatibleDefaults.BASE_URL)

    suspend fun setOpenAiBaseUrl(url: String) = gatedPutTrimmedOrDelete(K_OPENAI_BASE_URL, url)

    fun getOpenAiModel(): Flow<String> = gatedGetFlow(K_OPENAI_MODEL, "")

    suspend fun setOpenAiModel(model: String) = gatedPutTrimmedOrDelete(K_OPENAI_MODEL, model)

    fun getOpenAiApiKey(): Flow<String> = gatedGetFlow(K_OPENAI_API_KEY, "")

    suspend fun setOpenAiApiKey(apiKey: String) = gatedPutTrimmedOrDelete(K_OPENAI_API_KEY, apiKey)

    fun getOpenAiPrompt(): Flow<String> = gatedGetFlow(K_OPENAI_PROMPT, OpenAiTranslationPrompt.DEFAULT)

    suspend fun setOpenAiPrompt(prompt: String) {
        migrationGate.await()
        if (prompt.isBlank()) ksafe.safeDelete(K_OPENAI_PROMPT) else ksafe.safePut(K_OPENAI_PROMPT, prompt)
    }

    fun getAllowInsecureHttp(): Flow<Boolean> = gatedGetFlow(K_ALLOW_INSECURE_HTTP, false)

    suspend fun setAllowInsecureHttp(enabled: Boolean) = gatedPut(K_ALLOW_INSECURE_HTTP, enabled)

    fun getChromePlacement(): Flow<ChromePlacement> =
        gatedGetFlow(K_CHROME_PLACEMENT, "")
            .map { raw -> ChromePlacement.fromName(raw.ifEmpty { null }) }

    suspend fun setChromePlacement(placement: ChromePlacement) = gatedPut(K_CHROME_PLACEMENT, placement.name)

    private companion object {
        const val K_DIAG_VERBOSE_UNTIL_EPOCH_MS = "diagnostic_verbose_until_epoch_ms"
        const val K_LAST_REPORTED_CRASH_FILE = "last_reported_crash_file"
        const val K_MOTION_PREFERENCE = "app_motion_preference"
        const val K_AUTO_TRANSLATE_REPO_CARDS = "auto_translate_repo_cards"
        const val K_BAIDU_APP_ID = "baidu_app_id"
        const val K_BAIDU_APP_SECRET = "baidu_app_secret"
        const val K_OPENAI_BASE_URL = "openai_compatible_base_url"
        const val K_OPENAI_MODEL = "openai_compatible_model"
        const val K_OPENAI_API_KEY = "openai_compatible_api_key"
        const val K_OPENAI_PROMPT = "openai_compatible_prompt"
        const val K_ALLOW_INSECURE_HTTP = "allow_insecure_http"
        const val K_CHROME_PLACEMENT = "chrome_placement"
    }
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
