package zed.rainxch.core.data.translation

import io.ktor.client.HttpClient
import io.ktor.http.Url
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import zed.rainxch.core.data.local.db.dao.TranslationCacheDao
import zed.rainxch.core.data.local.db.entities.TranslationCacheEntity
import zed.rainxch.core.data.network.TranslationClientProvider
import zed.rainxch.core.data.scheduling.GatewayHttpExecutor
import zed.rainxch.core.data.scheduling.NetworkAttemptContext
import zed.rainxch.core.data.scheduling.NetworkEgress
import zed.rainxch.core.data.scheduling.NetworkGateway
import zed.rainxch.core.data.scheduling.NetworkSource
import zed.rainxch.core.data.scheduling.NetworkTrafficClass
import zed.rainxch.core.data.services.LocalizationManager
import zed.rainxch.core.domain.model.settings.OpenAiCompatibleDefaults
import zed.rainxch.core.domain.model.settings.TranslationProvider
import zed.rainxch.core.domain.repository.TweaksRepository
import zed.rainxch.core.domain.scheduling.RequestResidency
import zed.rainxch.core.domain.scheduling.TaskDemand
import zed.rainxch.core.domain.translation.TranslationRepository
import zed.rainxch.core.domain.translation.TranslationResult
import kotlin.time.Clock

@Suppress("TooManyFunctions")
class TranslationRepositoryImpl internal constructor(
    private val localizationManager: LocalizationManager,
    private val clientProvider: TranslationClientProvider,
    private val tweaksRepository: TweaksRepository,
    private val translationCacheDao: TranslationCacheDao? = null,
    gateway: NetworkGateway? = null,
    private val translatorFactoryOverride: ((TranslationProvider) -> Translator)? = null,
) : TranslationRepository {
    constructor(
        localizationManager: LocalizationManager,
        clientProvider: TranslationClientProvider,
        tweaksRepository: TweaksRepository,
        translationCacheDao: TranslationCacheDao? = null,
        gateway: NetworkGateway? = null,
    ) : this(
        localizationManager = localizationManager,
        clientProvider = clientProvider,
        tweaksRepository = tweaksRepository,
        translationCacheDao = translationCacheDao,
        gateway = gateway,
        translatorFactoryOverride = null,
    )

    private val httpClient: HttpClient get() = clientProvider.client
    private val gatewayExecutor: GatewayHttpExecutor? = gateway?.let { GatewayHttpExecutor(it) }
    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }
    private val googleTranslator = GoogleTranslator(httpClient = { httpClient }, json = json)
    private val indexTranslateTranslator =
        OpenAiCompatibleTranslator(
            httpClient = { httpClient },
            json = json,
            endpoint = INDEX_TRANSLATE_ENDPOINT,
            model = INDEX_TRANSLATE_MODEL,
            userAgent = INDEX_TRANSLATE_USER_AGENT,
        )

    private val cacheMutex = Mutex()
    private val memoryCache = LinkedHashMap<CacheKey, CachedTranslation>(MAX_MEMORY_CACHE_SIZE, CACHE_LOAD_FACTOR, true)

    override suspend fun translate(
        text: String,
        targetLanguage: String,
        sourceLanguage: String,
    ): TranslationResult {
        val provider = tweaksRepository.getTranslationProvider().first()
        val providerKey = cacheProviderKey(provider)
        val textHash = TranslationTextSupport.sha256Hex(text)
        val cacheKey = CacheKey(textHash, targetLanguage, providerKey, sourceLanguage)
        readCachedTranslation(cacheKey, sourceLanguage == AUTO_SOURCE)?.let { return it }

        val protection = TranslationTextSupport.protectFromTranslation(text)
        val translator = resolveTranslator(provider)
        val providerHost = resolveProviderHost(provider)
        val chunks = TranslationTextSupport.chunkText(protection.maskedText, translator.maxChunkSize)
        val translatedParts = mutableListOf<Pair<String, String>>()
        var detectedLang: String? = null

        for ((index, chunk) in chunks.withIndex()) {
            val (chunkText, delimiter) = chunk
            val response =
                executeTranslatedChunk(
                    provider = provider,
                    host = providerHost,
                    chunkIndex = index,
                    demand = TaskDemand.ForegroundNeeded,
                    userInitiated = true,
                    residency = RequestResidency.Unspecified,
                ) {
                    translator.translate(chunkText, targetLanguage, sourceLanguage)
                }
            translatedParts.add(response.translatedText to delimiter)
            if (detectedLang == null) {
                detectedLang = response.detectedSourceLanguage
            }
        }

        val joined =
            translatedParts
                .dropLast(1)
                .joinToString("") { (partText, delim) -> partText + delim } +
                translatedParts.lastOrNull()?.first.orEmpty()
        val result =
            TranslationResult(
                translatedText = TranslationTextSupport.restoreProtectedSpans(joined, protection.spans),
                detectedSourceLanguage = detectedLang,
            )
        writeCachedTranslation(cacheKey, result, persistToDb = sourceLanguage == AUTO_SOURCE)
        return result
    }

    override suspend fun translateShortBatch(
        textsByKey: Map<String, String>,
        targetLanguage: String,
        residency: RequestResidency,
    ): Map<String, String> {
        val candidates =
            textsByKey
                .mapValues { it.value.trim() }
                .filterValues { it.isNotEmpty() && !TranslationTextSupport.looksLikeTargetLanguage(it, targetLanguage) }
        if (candidates.isEmpty()) return emptyMap()

        val provider = tweaksRepository.getTranslationProvider().first()
        val providerKey = cacheProviderKey(provider)
        val hashByKey = candidates.mapValues { TranslationTextSupport.sha256Hex(it.value) }
        val resolved = LinkedHashMap<String, String>()
        val missing = resolveShortBatchFromCaches(candidates, hashByKey, targetLanguage, providerKey, resolved)
        if (missing.isNotEmpty()) {
            val translator = resolveTranslator(provider)
            val providerHost = resolveProviderHost(provider)
            val batches = TranslationTextSupport.packShortBatches(missing, translator.maxChunkSize)
            val toPersist = mutableListOf<TranslationCacheEntity>()
            val nowMs = Clock.System.now().toEpochMilliseconds()

            for ((batchIndex, batch) in batches.withIndex()) {
                val translatedEntries =
                    translateShortBatchGroup(
                        batch = batch,
                        batchIndex = batchIndex,
                        targetLanguage = targetLanguage,
                        provider = provider,
                        providerHost = providerHost,
                        translator = translator,
                        residency = residency,
                    )
                translatedEntries.forEach { (key, translatedText) ->
                    val textHash = hashByKey.getValue(key)
                    resolved[key] = translatedText
                    val result = TranslationResult(translatedText = translatedText, detectedSourceLanguage = null)
                    putMemoryCache(CacheKey(textHash, targetLanguage, providerKey, AUTO_SOURCE), result)
                    toPersist +=
                        TranslationCacheEntity(
                            textHash = textHash,
                            targetLang = targetLanguage,
                            provider = providerKey,
                            translatedText = translatedText,
                            detectedSourceLang = null,
                            updatedAt = nowMs,
                        )
                }
            }

            if (toPersist.isNotEmpty()) {
                persistBatchSafe(toPersist)
            }
        }
        return resolved
    }

    override suspend fun clearCache() {
        cacheMutex.withLock { memoryCache.clear() }
        val dao = translationCacheDao ?: return
        try {
            dao.clearAll()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    override fun getDeviceLanguageCode(): String = localizationManager.getPrimaryLanguageCode()

    private suspend fun cacheProviderKey(provider: TranslationProvider): String =
        when (provider) {
            TranslationProvider.OPENAI_COMPATIBLE -> {
                val baseUrl =
                    tweaksRepository
                        .getOpenAiBaseUrl()
                        .first()
                        .ifBlank { OpenAiCompatibleDefaults.BASE_URL }
                val model = tweaksRepository.getOpenAiModel().first()
                val prompt = tweaksRepository.getOpenAiPrompt().first()
                val allowInsecureHttp = tweaksRepository.getAllowInsecureHttp().first()
                val configHash =
                    TranslationTextSupport
                        .sha256Hex("$baseUrl|$model|$prompt|$allowInsecureHttp")
                        .take(CONFIG_HASH_PREFIX_LEN)
                "${provider.name}:$configHash"
            }

            else -> {
                provider.name
            }
        }

    private suspend fun resolveShortBatchFromCaches(
        candidates: Map<String, String>,
        hashByKey: Map<String, String>,
        targetLanguage: String,
        providerName: String,
        resolvedOut: MutableMap<String, String>,
    ): List<Pair<String, String>> {
        val remainingAfterMem = mutableListOf<Pair<String, String>>()
        cacheMutex.withLock {
            for ((key, text) in candidates) {
                val memKey = CacheKey(hashByKey.getValue(key), targetLanguage, providerName, AUTO_SOURCE)
                val cached = memoryCache[memKey]
                if (cached != null && !cached.isExpired()) {
                    resolvedOut[key] = cached.result.translatedText
                } else {
                    if (cached != null) memoryCache.remove(memKey)
                    remainingAfterMem += key to text
                }
            }
        }
        if (remainingAfterMem.isEmpty() || translationCacheDao == null) return remainingAfterMem

        val dbRows = readDbBatchSafe(remainingAfterMem.map { hashByKey.getValue(it.first) }.distinct(), targetLanguage, providerName)
        val dbByHash = dbRows.associateBy { it.textHash }
        val missing = mutableListOf<Pair<String, String>>()
        for ((key, text) in remainingAfterMem) {
            val hash = hashByKey.getValue(key)
            val row = dbByHash[hash]
            if (row != null) {
                resolvedOut[key] = row.translatedText
                putMemoryCache(
                    CacheKey(hash, targetLanguage, providerName, AUTO_SOURCE),
                    TranslationResult(row.translatedText, row.detectedSourceLang),
                )
            } else {
                missing += key to text
            }
        }
        return missing
    }

    @Suppress("LongParameterList", "TooGenericExceptionCaught")
    private suspend fun translateShortBatchGroup(
        batch: List<Pair<String, String>>,
        batchIndex: Int,
        targetLanguage: String,
        provider: TranslationProvider,
        providerHost: String,
        translator: Translator,
        residency: RequestResidency,
    ): List<Pair<String, String>> {
        if (batch.size == 1) {
            val (key, text) = batch.single()
            val single = translateSingleShort(text, targetLanguage, provider, providerHost, translator, residency, batchIndex)
            return if (single != null) listOf(key to single) else emptyList()
        }
        val joined = batch.joinToString(TranslationTextSupport.BATCH_DELIMITER) { it.second }
        val combined =
            try {
                executeTranslatedChunk(
                    provider = provider,
                    host = providerHost,
                    chunkIndex = batchIndex,
                    demand = TaskDemand.NormalProgress,
                    userInitiated = false,
                    residency = residency,
                ) {
                    translator.translate(joined, targetLanguage, AUTO_SOURCE)
                }.translatedText
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        val split = combined?.let { TranslationTextSupport.splitBatchOutput(it, batch.size) }
        return if (split != null) {
            batch.indices.map { idx -> batch[idx].first to split[idx] }
        } else {
            translateShortBatchIndividually(batch, targetLanguage, provider, providerHost, translator, residency)
        }
    }

    @Suppress("LongParameterList")
    private suspend fun translateShortBatchIndividually(
        batch: List<Pair<String, String>>,
        targetLanguage: String,
        provider: TranslationProvider,
        providerHost: String,
        translator: Translator,
        residency: RequestResidency,
    ): List<Pair<String, String>> {
        val gate = Semaphore(FALLBACK_MAX_CONCURRENCY)
        return coroutineScope {
            batch
                .mapIndexed { idx, (key, text) ->
                    async {
                        gate.withPermit {
                            translateSingleShort(text, targetLanguage, provider, providerHost, translator, residency, idx)
                                ?.let { key to it }
                        }
                    }
                }.awaitAll()
                .filterNotNull()
        }
    }

    @Suppress("LongParameterList", "TooGenericExceptionCaught")
    private suspend fun translateSingleShort(
        text: String,
        targetLanguage: String,
        provider: TranslationProvider,
        providerHost: String,
        translator: Translator,
        residency: RequestResidency,
        index: Int,
    ): String? =
        try {
            executeTranslatedChunk(
                provider = provider,
                host = providerHost,
                chunkIndex = index,
                demand = TaskDemand.NormalProgress,
                userInitiated = false,
                residency = residency,
            ) {
                translator.translate(text, targetLanguage, AUTO_SOURCE)
            }.translatedText
                .trim()
                .takeIf { it.isNotEmpty() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    private suspend fun readCachedTranslation(
        cacheKey: CacheKey,
        checkDb: Boolean,
    ): TranslationResult? {
        val fromMemory =
            cacheMutex.withLock {
                val cached = memoryCache[cacheKey]
                if (cached != null && !cached.isExpired()) {
                    cached.result
                } else {
                    if (cached != null) memoryCache.remove(cacheKey)
                    null
                }
            }
        return fromMemory
            ?: if (checkDb && translationCacheDao != null) {
                readDbSingleSafe(cacheKey.textHash, cacheKey.targetLanguage, cacheKey.provider)?.let { entity ->
                    TranslationResult(entity.translatedText, entity.detectedSourceLang).also {
                        putMemoryCache(cacheKey, it)
                    }
                }
            } else {
                null
            }
    }

    private suspend fun writeCachedTranslation(
        cacheKey: CacheKey,
        result: TranslationResult,
        persistToDb: Boolean,
    ) {
        putMemoryCache(cacheKey, result)
        if (!persistToDb || translationCacheDao == null) return
        val entity =
            TranslationCacheEntity(
                textHash = cacheKey.textHash,
                targetLang = cacheKey.targetLanguage,
                provider = cacheKey.provider,
                translatedText = result.translatedText,
                detectedSourceLang = result.detectedSourceLanguage,
                updatedAt = Clock.System.now().toEpochMilliseconds(),
            )
        persistBatchSafe(listOf(entity))
    }

    private suspend fun putMemoryCache(
        cacheKey: CacheKey,
        result: TranslationResult,
    ) {
        cacheMutex.withLock {
            if (memoryCache.size >= MAX_MEMORY_CACHE_SIZE) {
                val firstKey = memoryCache.keys.firstOrNull()
                if (firstKey != null) memoryCache.remove(firstKey)
            }
            memoryCache[cacheKey] = CachedTranslation(result)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun readDbSingleSafe(
        hash: String,
        targetLanguage: String,
        providerName: String,
    ): TranslationCacheEntity? =
        try {
            translationCacheDao?.get(hash, targetLanguage, providerName)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun readDbBatchSafe(
        hashes: List<String>,
        targetLanguage: String,
        providerName: String,
    ): List<TranslationCacheEntity> =
        if (hashes.isEmpty()) {
            emptyList()
        } else {
            try {
                translationCacheDao?.getBatch(hashes, targetLanguage, providerName).orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
        }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun persistBatchSafe(entities: List<TranslationCacheEntity>) {
        val dao = translationCacheDao ?: return
        try {
            dao.upsertAll(entities)
            dao.trimToMaxEntries(TranslationCacheDao.DEFAULT_MAX_ENTRIES)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    @Suppress("LongParameterList")
    private suspend fun executeTranslatedChunk(
        provider: TranslationProvider,
        host: String,
        chunkIndex: Int,
        demand: TaskDemand,
        userInitiated: Boolean,
        residency: RequestResidency,
        block: suspend () -> TranslationResult,
    ): TranslationResult {
        val executor = gatewayExecutor ?: return block()
        val egress =
            NetworkEgress(
                host = host,
                credentialGroup = "translation:${provider.name.lowercase()}",
                trafficClass = NetworkTrafficClass.InteractiveUi,
                source = NetworkSource.Details,
                sourceKey = "translation:${provider.name.lowercase()}",
            )
        val context =
            NetworkAttemptContext(
                operationId = "translate:${provider.name.lowercase()}:$chunkIndex",
                owner = "TranslationRepository",
                demand = demand,
                userInitiated = userInitiated,
                residency = residency,
            )
        return when (val exec = executor.execute(egress, context, block = block)) {
            is GatewayHttpExecutor.Execution.Completed -> exec.value
            is GatewayHttpExecutor.Execution.Failed -> throw exec.error
            is GatewayHttpExecutor.Execution.Refused -> error("Translation refused by gateway: ${exec.admission}")
        }
    }

    private suspend fun resolveProviderHost(provider: TranslationProvider): String =
        when (provider) {
            TranslationProvider.INDEX_TRANSLATE -> {
                "index-translate.bilibili.com"
            }

            TranslationProvider.OPENAI_COMPATIBLE -> {
                val baseUrl =
                    tweaksRepository
                        .getOpenAiBaseUrl()
                        .first()
                        .ifBlank { OpenAiCompatibleDefaults.BASE_URL }
                extractUrlHost(baseUrl) ?: "api.openai.com"
            }

            TranslationProvider.BAIDU -> {
                "fanyi-api.baidu.com"
            }

            TranslationProvider.GOOGLE -> {
                "translate.googleapis.com"
            }

            TranslationProvider.YOUDAO -> {
                "openapi.youdao.com"
            }

            TranslationProvider.DEEPL -> {
                "api-free.deepl.com"
            }

            TranslationProvider.MICROSOFT -> {
                "api.cognitive.microsofttranslator.com"
            }

            TranslationProvider.LIBRE_TRANSLATE -> {
                val configured = tweaksRepository.getLibreTranslateBaseUrl().first()
                val baseUrl = configured.takeIf { it.isNotBlank() } ?: LIBRE_TRANSLATE_DEFAULT_URL
                extractUrlHost(baseUrl) ?: "translate.disroot.org"
            }
        }

    private suspend fun resolveTranslator(provider: TranslationProvider): Translator {
        translatorFactoryOverride?.let { return it(provider) }
        return when (provider) {
            TranslationProvider.INDEX_TRANSLATE -> {
                indexTranslateTranslator
            }

            TranslationProvider.OPENAI_COMPATIBLE -> {
                buildOpenAiCompatibleTranslator()
            }

            TranslationProvider.BAIDU -> {
                BaiduTranslator(
                    httpClient = { httpClient },
                    json = json,
                    appId = tweaksRepository.getBaiduAppId().first(),
                    appSecret = tweaksRepository.getBaiduAppSecret().first(),
                )
            }

            TranslationProvider.GOOGLE -> {
                googleTranslator
            }

            TranslationProvider.YOUDAO -> {
                YoudaoTranslator(
                    httpClient = { httpClient },
                    json = json,
                    appKey = tweaksRepository.getYoudaoAppKey().first(),
                    appSecret = tweaksRepository.getYoudaoAppSecret().first(),
                )
            }

            TranslationProvider.LIBRE_TRANSLATE -> {
                val configured = tweaksRepository.getLibreTranslateBaseUrl().first()
                LibreTranslator(
                    httpClient = { httpClient },
                    json = json,
                    baseUrl = configured.takeIf { it.isNotBlank() } ?: LIBRE_TRANSLATE_DEFAULT_URL,
                    apiKey = tweaksRepository.getLibreTranslateApiKey().first().takeIf { it.isNotBlank() },
                )
            }

            TranslationProvider.DEEPL -> {
                DeeplTranslator(
                    httpClient = { httpClient },
                    json = json,
                    authKey = tweaksRepository.getDeeplAuthKey().first(),
                )
            }

            TranslationProvider.MICROSOFT -> {
                MicrosoftTranslator(
                    httpClient = { httpClient },
                    json = json,
                    subscriptionKey = tweaksRepository.getMicrosoftTranslatorKey().first(),
                    subscriptionRegion = tweaksRepository.getMicrosoftTranslatorRegion().first(),
                )
            }
        }
    }

    private suspend fun buildOpenAiCompatibleTranslator(): OpenAiCompatibleTranslator {
        val baseUrl =
            tweaksRepository
                .getOpenAiBaseUrl()
                .first()
                .ifBlank { OpenAiCompatibleDefaults.BASE_URL }
                .trimEnd('/')
        val endpoint =
            if (baseUrl.endsWith("/chat/completions")) {
                baseUrl
            } else {
                "$baseUrl/chat/completions"
            }
        return OpenAiCompatibleTranslator(
            httpClient = { httpClient },
            json = json,
            endpoint = endpoint,
            model = tweaksRepository.getOpenAiModel().first(),
            apiKey = tweaksRepository.getOpenAiApiKey().first().takeIf { it.isNotBlank() },
            promptTemplate = tweaksRepository.getOpenAiPrompt().first(),
            allowInsecureHttp = tweaksRepository.getAllowInsecureHttp().first(),
        )
    }

    private class CachedTranslation(
        val result: TranslationResult,
        private val timestamp: Long = Clock.System.now().toEpochMilliseconds(),
    ) {
        fun isExpired(): Boolean = Clock.System.now().toEpochMilliseconds() - timestamp > CACHE_TTL_MS
    }

    private data class CacheKey(
        val textHash: String,
        val targetLanguage: String,
        val provider: String,
        val sourceLanguage: String,
    )

    private companion object {
        const val AUTO_SOURCE = "auto"
        const val MAX_MEMORY_CACHE_SIZE = 50
        const val CACHE_LOAD_FACTOR = 0.75f
        const val CACHE_TTL_MS = 30 * 60 * 1000L
        const val FALLBACK_MAX_CONCURRENCY = 3
        const val CONFIG_HASH_PREFIX_LEN = 12
        const val LIBRE_TRANSLATE_DEFAULT_URL = "https://translate.disroot.org"
        const val INDEX_TRANSLATE_ENDPOINT = "https://index-translate.bilibili.com/v1/chat/completions"
        const val INDEX_TRANSLATE_MODEL = "Index-Translate-35B-A3B"
        const val INDEX_TRANSLATE_USER_AGENT = "Index-Translate-Client/1.0"
    }
}

internal fun extractUrlHost(rawUrl: String): String? =
    runCatching { Url(rawUrl.trim()).host.removeSurrounding("[", "]") }
        .getOrNull()
        ?.takeIf { it.isNotBlank() }
