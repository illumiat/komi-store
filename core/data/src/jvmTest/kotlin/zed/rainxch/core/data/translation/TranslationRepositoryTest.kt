package zed.rainxch.core.data.translation

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import zed.rainxch.core.data.local.db.DatabaseTestFixtures.inMemoryDatabase
import zed.rainxch.core.data.network.TranslationClientProvider
import zed.rainxch.core.data.services.LocalizationManager
import zed.rainxch.core.domain.model.settings.ProxyConfig
import zed.rainxch.core.domain.model.settings.TranslationProvider
import zed.rainxch.core.domain.repository.TweaksRepository
import zed.rainxch.core.domain.translation.TranslationResult
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TranslationRepositoryTest {
    @Test
    fun single_translate_persists_to_room_and_clear_cache_wipes_both_tiers() =
        runBlocking<Unit> {
            val db = inMemoryDatabase()
            val calls = AtomicInteger(0)
            val provider = TranslationClientProvider(MutableStateFlow(ProxyConfig.None))
            try {
                val repo = buildTestRepo(provider, db.translationCacheDao, prefix = "ZH:", calls = calls)
                assertEquals("ZH:Hello world", repo.translate("Hello world", "zh-CN").translatedText)
                assertEquals("ZH:Hello world", repo.translate("Hello world", "zh-CN").translatedText)
                assertEquals(1, calls.get())

                // Fresh repository instance hits Room cache without calling network.
                val secondRepo = buildTestRepo(provider, db.translationCacheDao, prefix = "FRESH:", calls = calls)
                assertEquals("ZH:Hello world", secondRepo.translate("Hello world", "zh-CN").translatedText)
                assertEquals(1, calls.get())

                secondRepo.clearCache()
                val hash = TranslationTextSupport.sha256Hex("Hello world")
                assertNull(db.translationCacheDao.get(hash, "zh-CN", TranslationProvider.GOOGLE.name))
                assertEquals("FRESH:Hello world", secondRepo.translate("Hello world", "zh-CN").translatedText)
                assertEquals(2, calls.get())
            } finally {
                provider.close()
                db.close()
            }
        }

    private fun buildTestRepo(
        provider: TranslationClientProvider,
        dao: zed.rainxch.core.data.local.db.dao.TranslationCacheDao,
        prefix: String,
        calls: AtomicInteger,
    ): TranslationRepositoryImpl =
        TranslationRepositoryImpl(
            localizationManager = StubLocalizationManager,
            clientProvider = provider,
            tweaksRepository = stubTweaksRepository(TranslationProvider.GOOGLE),
            translationCacheDao = dao,
            gateway = null,
            translatorFactoryOverride = {
                object : Translator {
                    override val maxChunkSize: Int = 2_000

                    override suspend fun translate(
                        text: String,
                        targetLanguage: String,
                        sourceLanguage: String,
                    ): TranslationResult {
                        calls.incrementAndGet()
                        return TranslationResult("$prefix$text", "en")
                    }
                }
            },
        )

    @Test
    fun translate_short_batch_falls_back_per_item_when_delimiter_corrupted_without_misalignment() =
        runBlocking<Unit> {
            val db = inMemoryDatabase()
            val provider = TranslationClientProvider(MutableStateFlow(ProxyConfig.None))
            val calls = AtomicInteger(0)
            try {
                val repo =
                    TranslationRepositoryImpl(
                        localizationManager = StubLocalizationManager,
                        clientProvider = provider,
                        tweaksRepository = stubTweaksRepository(TranslationProvider.GOOGLE),
                        translationCacheDao = db.translationCacheDao,
                        gateway = null,
                        translatorFactoryOverride = {
                            object : Translator {
                                override val maxChunkSize: Int = 2_000

                                override suspend fun translate(
                                    text: String,
                                    targetLanguage: String,
                                    sourceLanguage: String,
                                ): TranslationResult {
                                    calls.incrementAndGet()
                                    val output =
                                        if (text.contains("KM_TR_SEP")) {
                                            "corrupted single merged blob without delimiter"
                                        } else {
                                            "TR[$text]"
                                        }
                                    return TranslationResult(output, "en")
                                }
                            }
                        },
                    )

                val result =
                    repo.translateShortBatch(
                        textsByKey =
                            linkedMapOf(
                                "repo-1" to "Fast Kotlin HTTP client",
                                "repo-2" to "Lightweight media player",
                                "repo-zh" to "这是一个中文开源项目描述",
                            ),
                        targetLanguage = "zh-CN",
                    )

                assertEquals(2, result.size)
                assertEquals("TR[Fast Kotlin HTTP client]", result["repo-1"])
                assertEquals("TR[Lightweight media player]", result["repo-2"])
                assertTrue("repo-zh" !in result, "Same-language Chinese text should be fast-skipped")
                // 1 corrupted batch attempt + 2 individual fallback calls = 3 total calls.
                assertEquals(3, calls.get())

                // Second call serves directly from cache with 0 extra translator calls.
                val cached =
                    repo.translateShortBatch(
                        textsByKey = mapOf("repo-1" to "Fast Kotlin HTTP client", "repo-2" to "Lightweight media player"),
                        targetLanguage = "zh-CN",
                    )
                assertEquals(result, cached)
                assertEquals(3, calls.get())
            } finally {
                provider.close()
                db.close()
            }
        }

    @Test
    fun translators_throw_typed_exceptions_on_missing_config_or_http_error() =
        runBlocking<Unit> {
            val json = Json { ignoreUnknownKeys = true }
            val errorClient =
                HttpClient(
                    MockEngine {
                        respond(
                            content = """{"message":"quota exceeded"}""",
                            status = HttpStatusCode.TooManyRequests,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    },
                )
            try {
                assertFailsWith<TranslationProviderNotConfiguredException> {
                    DeeplTranslator({ errorClient }, json, authKey = "").translate("hi", "zh-CN", "auto")
                }
                assertFailsWith<TranslationRequestException> {
                    DeeplTranslator({ errorClient }, json, authKey = "key:fx").translate("hi", "zh-CN", "auto")
                }
                assertFailsWith<TranslationProviderNotConfiguredException> {
                    MicrosoftTranslator(
                        { errorClient },
                        json,
                        subscriptionKey = "",
                        subscriptionRegion = "",
                    ).translate("hi", "zh-CN", "auto")
                }
                assertFailsWith<TranslationProviderNotConfiguredException> {
                    YoudaoTranslator({ errorClient }, json, appKey = "", appSecret = "").translate("hi", "zh-CN", "auto")
                }
                assertFailsWith<TranslationRequestException> {
                    LibreTranslator({ errorClient }, json, baseUrl = "https://libre.test", apiKey = null)
                        .translate("hi", "auto", "auto")
                }
            } finally {
                errorClient.close()
            }
        }

    @Test
    fun extract_url_host_supports_custom_ports_and_ipv6() {
        assertEquals("libre.internal", extractUrlHost("https://libre.internal:8443/translate"))
        assertEquals("::1", extractUrlHost("http://[::1]:5000/translate"))
    }
}

private object StubLocalizationManager : LocalizationManager {
    override fun getPrimaryLanguageCode(): String = "en"

    override fun getCurrentLanguageCode(): String = "en-US"

    override fun setActiveLanguageTag(tag: String?) = Unit
}

private fun stubTweaksRepository(provider: TranslationProvider): TweaksRepository =
    Proxy.newProxyInstance(
        TweaksRepository::class.java.classLoader,
        arrayOf(TweaksRepository::class.java),
    ) { _, method, _ ->
        when (method.name) {
            "getTranslationProvider" -> MutableStateFlow(provider)

            "getYoudaoAppKey",
            "getYoudaoAppSecret",
            "getLibreTranslateBaseUrl",
            "getLibreTranslateApiKey",
            "getDeeplAuthKey",
            "getMicrosoftTranslatorKey",
            "getMicrosoftTranslatorRegion",
            -> MutableStateFlow("")

            else -> error("Unexpected TweaksRepository method: ${method.name}")
        }
    } as TweaksRepository
