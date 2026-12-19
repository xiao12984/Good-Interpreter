package com.example.translate

import android.content.Context
import android.util.Log
import com.example.service.NotificationHelper
import com.example.text.WritingSystem
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentificationOptions
import com.google.mlkit.nl.languageid.LanguageIdentifier
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale


data class SupportedLanguage(
    val code: String,
    val displayName: String,
    val flagEmoji: String,
    val isAutoDetect: Boolean = false
)

data class TranslationResult(
    val originalText: String,
    val translatedText: String,
    val sourceLangCode: String,
    val targetLangCode: String,
    val detectedSourceLanguage: String? = null,
    val isFinal: Boolean = true,
    val utteranceId: Long = 0L,
    val timestamp: Long = System.currentTimeMillis(),
    // TRANSLATED unless translatedText is a status message (pack missing, failed, ...)
    val status: TranslationStatus = TranslationStatus.TRANSLATED,
    val sessionId: String? = null
)

/** Every language ML Kit can translate, sorted by English name. */
fun allTranslatableLanguages(): List<SupportedLanguage> =
    TranslateLanguage.getAllLanguages()
        .map { code -> SupportedLanguage(code, languageDisplayName(code), flagFor(code)) }
        .sortedBy { it.displayName }

/**
 * English name of a language code, as shown in the dropdowns. Also used to match the speech
 * model catalog's language names, so a few names newer Java versions changed are pinned here.
 */
fun languageDisplayName(code: String): String = when (code) {
    TranslateLanguage.CHINESE -> "Chinese"
    TranslateLanguage.BENGALI -> "Bengali"
    TranslateLanguage.HAITIAN_CREOLE -> "Haitian Creole"
    TranslateLanguage.TAGALOG -> "Tagalog (Filipino)"
    else -> Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH).ifBlank { code }
}

// A country commonly linked to each language, for the flag shown next to it
private val LANGUAGE_COUNTRY = mapOf(
    "af" to "ZA", "ar" to "SA", "be" to "BY", "bg" to "BG", "bn" to "BD", "ca" to "AD", "cs" to "CZ",
    "cy" to "GB", "da" to "DK", "de" to "DE", "el" to "GR", "en" to "US", "es" to "ES", "et" to "EE",
    "fa" to "IR", "fi" to "FI", "fr" to "FR", "ga" to "IE", "gl" to "ES", "gu" to "IN", "he" to "IL",
    "hi" to "IN", "hr" to "HR", "ht" to "HT", "hu" to "HU", "id" to "ID", "is" to "IS", "it" to "IT",
    "ja" to "JP", "ka" to "GE", "kn" to "IN", "ko" to "KR", "lt" to "LT", "lv" to "LV", "mk" to "MK",
    "mr" to "IN", "ms" to "MY", "mt" to "MT", "nl" to "NL", "no" to "NO", "pl" to "PL", "pt" to "BR",
    "ro" to "RO", "ru" to "RU", "sk" to "SK", "sl" to "SI", "sq" to "AL", "sv" to "SE", "sw" to "KE",
    "ta" to "IN", "te" to "IN", "th" to "TH", "tl" to "PH", "tr" to "TR", "uk" to "UA", "ur" to "PK",
    "vi" to "VN", "zh" to "CN"
)

/** Flag emoji for a language (a globe when no single country fits, e.g. Esperanto). */
fun flagFor(code: String): String {
    val country = LANGUAGE_COUNTRY[code] ?: return "🌐"
    return country.map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")
}

class LocalTranslatorEngine(private val context: Context) {

    companion object {
        // A translation that takes longer than this is abandoned and the offline fallback is used.
        const val TRANSLATE_TIMEOUT_MS = 5_000L
        const val LANGUAGE_ID_TIMEOUT_MS = 1_000L
        private const val PACK_DOWNLOAD_TIMEOUT_MS = 240_000L
        private const val LANGUAGE_PREFS = "translator_languages"
        private const val KEY_SOURCE_LANGUAGE = "source_language"
        private const val KEY_TARGET_LANGUAGE = "target_language"
        private const val KEY_AUTO_BILINGUAL = "auto_bilingual"
    }

    private val TAG = "LocalTranslatorEngine"
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val modelManager = try {
        RemoteModelManager.getInstance()
    } catch (e: Exception) {
        Log.w(TAG, "RemoteModelManager unavailable: ${e.message}")
        null
    }
    val autoDetectLanguage = SupportedLanguage("auto", "Auto-Detect", "🌐", isAutoDetect = true)

    // Auto-Detect, then every language ML Kit can translate (Tamil, Telugu, Bengali, ...).
    // Speech models understand fewer; the main screen says when the chosen one can't.
    val availableLanguages: List<SupportedLanguage> = listOf(autoDetectLanguage) + allTranslatableLanguages()

    // Language list excluding Auto-Detect for target language selection
    val targetAvailableLanguages = availableLanguages.filter { !it.isAutoDetect }

    // Minimum language-ID confidence for auto-detect to switch the source language.
    @Volatile var confidenceThreshold: Float = 0.55f

    private val languagePrefs = context.getSharedPreferences(LANGUAGE_PREFS, Context.MODE_PRIVATE)

    private val _sourceLanguage = MutableStateFlow(savedLanguage(KEY_SOURCE_LANGUAGE, availableLanguages) ?: availableLanguages.first { it.code == TranslateLanguage.ENGLISH })
    val sourceLanguage: StateFlow<SupportedLanguage> = _sourceLanguage.asStateFlow()

    private val _targetLanguage = MutableStateFlow(
        savedLanguage(KEY_TARGET_LANGUAGE, targetAvailableLanguages)
            ?: targetAvailableLanguages.first { it.code == TranslateLanguage.CHINESE }
    )
    val targetLanguage: StateFlow<SupportedLanguage> = _targetLanguage.asStateFlow()

    // Lightweight state flag indicating if any required language model is currently missing on disk
    private val _autoBilingual = MutableStateFlow(languagePrefs.getBoolean(KEY_AUTO_BILINGUAL,
        !languagePrefs.contains(KEY_SOURCE_LANGUAGE) && !languagePrefs.contains(KEY_TARGET_LANGUAGE)))
    val autoBilingual = _autoBilingual.asStateFlow()
    private val directionRouter = UtteranceDirectionRouter()

    fun directionSnapshot() = InterpretationDirection(_sourceLanguage.value.code, _targetLanguage.value.code, _autoBilingual.value)

    fun setAutoBilingual(enabled: Boolean) {
        _autoBilingual.value = enabled
        languagePrefs.edit().putBoolean(KEY_AUTO_BILINGUAL, enabled).apply()
        scope.launch { checkAndPrepareTranslator() }
    }

    private val _isModelMissing = MutableStateFlow(false)
    val isModelMissing: StateFlow<Boolean> = _isModelMissing.asStateFlow()

    private val _lastDetectedLanguage = MutableStateFlow<String?>(null)
    val lastDetectedLanguage: StateFlow<String?> = _lastDetectedLanguage.asStateFlow()

    // Downloaded language codes for individual pack management
    private val _downloadedLanguages = MutableStateFlow<Set<String>>(emptySet())
    val downloadedLanguages: StateFlow<Set<String>> = _downloadedLanguages.asStateFlow()

    // Map of currently downloading language packs and their progress percentage
    private val _downloadingPacks = MutableStateFlow<Map<String, Int>>(emptyMap())
    val downloadingPacks: StateFlow<Map<String, Int>> = _downloadingPacks.asStateFlow()

    // Emits completed translation pairs in real-time
    private val _translationFlow = MutableSharedFlow<TranslationResult>(extraBufferCapacity = 64)
    val translationFlow: SharedFlow<TranslationResult> = _translationFlow.asSharedFlow()


    // Latest translation result as a StateFlow for immediate state sync
    private val _latestTranslation = MutableStateFlow<TranslationResult?>(null)
    val latestTranslation: StateFlow<TranslationResult?> = _latestTranslation.asStateFlow()

    // Translators live only in translatorCache (created on first use by getOrCreateTranslator),
    // so one is never closed while the cache still hands it out
    private val maxCacheSize = 3
    private val cacheLock = Any()
    // LRU cache bounded to max 3 translators (each holds ~30-50MB native RAM).
    // Automatically invokes .close() on evicted instances to prevent native memory leaks and OutOfMemoryError.
    private val translatorCache = object : LinkedHashMap<String, Translator>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Translator>?): Boolean {
            if (size > maxCacheSize) {
                try {
                    eldest?.value?.close()
                    Log.d(TAG, "Evicted translator for ${eldest?.key} from LRU cache to reclaim native RAM")
                } catch (e: Exception) {
                    Log.w(TAG, "Failed closing evicted translator: ${e.message}")
                }
                return true
            }
            return false
        }
    }

    // True once _downloadedLanguages has been read from ML Kit at least once.
    @Volatile private var downloadedLanguagesLoaded = false
    private val _hasCheckedDownloadedPacks = MutableStateFlow(false)
    val hasCheckedDownloadedPacks = _hasCheckedDownloadedPacks.asStateFlow()

    private val languageDetectionGate = LanguageDetectionGate()

    // Low client-side threshold: all candidates are returned and confidenceThreshold is applied
    // per call, so changing the setting takes effect without rebuilding the client.
    private val languageIdentifier: LanguageIdentifier? by lazy {
        try {
            LanguageIdentification.getClient(
                LanguageIdentificationOptions.Builder().setConfidenceThreshold(0.01f).build()
            )
        } catch (e: Exception) {
            Log.w(TAG, "Language ID unavailable: ${e.message}")
            null
        }
    }

    // All translation requests go through this queue: one consumer, in order.
    private val translationQueue = TranslationQueue(
        scope = scope,
        process = { request ->
            processTranslation(request).also { result ->
                if (request.isFinal) {
                    Log.d(TAG, "Final [${result.sourceLangCode}] (${result.status})")
                }
            }
        },
        emit = { result -> emitTranslation(result) }
    )

    init {
        scope.launch {
            refreshDownloadedLanguages()
            checkAndPrepareTranslator()
        }
    }

    suspend fun refreshDownloadedLanguages() = withContext(Dispatchers.IO) {
        try {
            val mm = modelManager ?: return@withContext
            val models = mm.getDownloadedModels(TranslateRemoteModel::class.java).await()
            val codes = models.map { it.language }.toSet()
            _downloadedLanguages.value = codes
            downloadedLanguagesLoaded = true
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load downloaded models: ${e.message}")
        } finally {
            _hasCheckedDownloadedPacks.value = true
        }
    }

    fun setManualDirection(source: SupportedLanguage, target: SupportedLanguage) {
        require(source.code != target.code && !source.isAutoDetect && !target.isAutoDetect)
        _sourceLanguage.value = source
        _targetLanguage.value = target
        _autoBilingual.value = false
        languageDetectionGate.reset()
        languagePrefs.edit().putString(KEY_SOURCE_LANGUAGE, source.code)
            .putString(KEY_TARGET_LANGUAGE, target.code)
            .putBoolean(KEY_AUTO_BILINGUAL, false).apply()
        scope.launch { checkAndPrepareTranslator() }
    }

    fun setSourceLanguage(language: SupportedLanguage) {
        if (_sourceLanguage.value != language) {
            _sourceLanguage.value = language
            languageDetectionGate.reset()
            saveLanguages()
            scope.launch { checkAndPrepareTranslator() }
        }
    }

    fun setTargetLanguage(language: SupportedLanguage) {
        if (_targetLanguage.value != language && !language.isAutoDetect) {
            _targetLanguage.value = language
            languageDetectionGate.reset()
            saveLanguages()
            scope.launch { checkAndPrepareTranslator() }
        }
    }

    fun swapLanguages() {
        val src = _sourceLanguage.value
        val tgt = _targetLanguage.value
        if (!src.isAutoDetect) {
            _sourceLanguage.value = tgt
            _targetLanguage.value = src
            languageDetectionGate.reset()
            saveLanguages()
            scope.launch { checkAndPrepareTranslator() }
        }
    }

    private fun savedLanguage(key: String, choices: List<SupportedLanguage>): SupportedLanguage? {
        val code = languagePrefs.getString(key, null) ?: return null
        return choices.firstOrNull { it.code == code }
    }

    private fun saveLanguages() {
        languagePrefs.edit()
            .putString(KEY_SOURCE_LANGUAGE, _sourceLanguage.value.code)
            .putString(KEY_TARGET_LANGUAGE, _targetLanguage.value.code)
            .apply()
    }

    /** English is built into ML Kit; only non-English model packs are managed remotely. */
    fun getRequiredLanguageCodes(srcCode: String, tgtCode: String): Set<String> =
        InterpretationDirection(srcCode, tgtCode).requiredPacks

    /**
     * Validates whether a specific language pack is downloaded on disk using RemoteModelManager.isModelDownloaded().
     */
    suspend fun isModelDownloadedOnDisk(langCode: String): Boolean = withContext(Dispatchers.IO) {
        if (langCode == TranslateLanguage.ENGLISH) return@withContext true
        val mm = modelManager ?: return@withContext _downloadedLanguages.value.contains(langCode)
        try {
            val model = TranslateRemoteModel.Builder(langCode).build()
            val isDownloaded = mm.isModelDownloaded(model).await()
            if (isDownloaded && !_downloadedLanguages.value.contains(langCode)) {
                _downloadedLanguages.value = _downloadedLanguages.value + langCode
            }
            isDownloaded
        } catch (e: Exception) {
            Log.w(TAG, "isModelDownloaded check failed for $langCode: ${e.message}")
            _downloadedLanguages.value.contains(langCode)
        }
    }

    /**
     * Checks whether the packs for the chosen languages are downloaded and updates [isModelMissing].
     * The translator itself is created on first use (getOrCreateTranslator).
     */
    suspend fun checkAndPrepareTranslator() = withContext(Dispatchers.IO) {
        try {
            val srcLang = _sourceLanguage.value
            val tgtLang = _targetLanguage.value

            refreshDownloadedLanguages()

            val required = directionSnapshot().requiredPacks
            val available = required.all { isModelDownloadedOnDisk(it) }
            _isModelMissing.value = !available
            if (available) {
                if (_autoBilingual.value) {
                    warmUpTranslator("en", "zh")
                    warmUpTranslator("zh", "en")
                } else if (srcLang.code != tgtLang.code) {
                    warmUpTranslator(srcLang.code, tgtLang.code)
                }
            }
        } catch (e: Exception) {
            val error = "Language model check error: ${e.localizedMessage}"
            Log.e(TAG, error, e)
            NotificationHelper.showErrorNotification(context, "Translation Engine Error", error)
        }
    }

    /**
     * Downloads an individual language pack upon explicit user action (e.g., from Model Management Screen).
     */
    suspend fun downloadSingleLanguagePack(langCode: String, maxRetries: Int = 2): Boolean = withContext(Dispatchers.IO) {
        if (langCode == TranslateLanguage.ENGLISH) return@withContext true
        val mm = modelManager
        if (mm == null) {
            Log.w(TAG, "Cannot download language pack: RemoteModelManager is null. Offline fallback will be used.")
            return@withContext false
        }
        // Always a new map through update { }: changing the map held by the StateFlow in place
        // hides the change from collectors, and a stale copy would undo other downloads' progress
        _downloadingPacks.update { it + (langCode to 20) }

        val model = TranslateRemoteModel.Builder(langCode).build()
        val conditions = DownloadConditions.Builder().build()

        var lastException: Exception? = null
        try {
            for (attempt in 0 until maxRetries) {
                try {
                    _downloadingPacks.update { it + (langCode to (20 + attempt * 15)) }

                    val download = mm.download(model, conditions)
                    val finished = withTimeoutOrNull(PACK_DOWNLOAD_TIMEOUT_MS) {
                        download.await()
                        true
                    } ?: false
                    if (!finished) {
                        lastException = java.io.IOException("No progress after ${PACK_DOWNLOAD_TIMEOUT_MS / 60_000} minutes")
                        Log.w(TAG, "Download of $langCode timed out")
                        download.addOnSuccessListener {
                            Log.i(TAG, "The $langCode pack finished downloading after the time limit")
                            scope.launch {
                                refreshDownloadedLanguages()
                                checkAndPrepareTranslator()
                            }
                        }
                        break
                    }

                    _downloadingPacks.update { it + (langCode to 100) }
                    delay(300)
                    _downloadingPacks.update { it - langCode }

                    refreshDownloadedLanguages()
                    checkAndPrepareTranslator()
                    return@withContext true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastException = e
                    Log.w(TAG, "Download attempt ${attempt + 1}/$maxRetries for $langCode failed: ${e.message}")
                    if (attempt < maxRetries - 1) {
                        delay(1500L * (attempt + 1)) // exponential backoff: 1.5s, 3s, ...
                    }
                }
            }
        } finally {
            _downloadingPacks.update { it - langCode }
        }

        Log.e(TAG, "Download failed for $langCode", lastException)
        NotificationHelper.showErrorNotification(
            context,
            "Language pack not downloaded",
            "The ${languageDisplayName(langCode)} pack didn't download (${lastException?.localizedMessage}). " +
                "Packs come from Google's servers, so the phone must be able to reach them. Tap Download to try again."
        )
        false
    }

    private fun warmUpTranslator(srcCode: String, tgtCode: String) {
        scope.launch {
            try {
                val startedMs = android.os.SystemClock.elapsedRealtime()
                getOrCreateTranslator(srcCode, tgtCode)?.translate(if (srcCode == "zh") "你好" else "Hello")?.await()
                Log.d(TAG, "Translator ${srcCode}_$tgtCode ready in ${android.os.SystemClock.elapsedRealtime() - startedMs} ms")
            } catch (e: Exception) {
                Log.w(TAG, "Could not prepare the ${srcCode}_$tgtCode translator: ${e.message}")
            }
        }
    }

    fun startLanguagePackDownload(langCode: String) {
        if (langCode == TranslateLanguage.ENGLISH) return
        scope.launch { downloadSingleLanguagePack(langCode) }
    }

    /**
     * Deletes a language model to free space.
     */
    suspend fun deleteLanguageModel(langCode: String): Boolean = withContext(Dispatchers.IO) {
        if (langCode == TranslateLanguage.ENGLISH) return@withContext false
        try {
            val mm = modelManager ?: return@withContext false
            val model = TranslateRemoteModel.Builder(langCode).build()
            mm.deleteDownloadedModel(model).await()
            synchronized(cacheLock) {
                val iterator = translatorCache.entries.iterator()
                while (iterator.hasNext()) {
                    val entry = iterator.next()
                    if (entry.key.startsWith("${langCode}_") || entry.key.endsWith("_$langCode")) {
                        try {
                            entry.value.close()
                        } catch (_: Exception) {}
                        iterator.remove()
                    }
                }
            }
            refreshDownloadedLanguages()
            checkAndPrepareTranslator()
            true
        } catch (e: Exception) {
            Log.e(TAG, "Error deleting model $langCode", e)
            false
        }
    }

    /**
     * Gets or creates a Translator client for a given source and target code.
     */
    private suspend fun getOrCreateTranslator(srcCode: String, tgtCode: String): Translator? = withContext(Dispatchers.IO) {
        val key = "${srcCode}_$tgtCode"
        synchronized(cacheLock) {
            translatorCache[key]?.let { return@withContext it }
        }

        try {
            val options = TranslatorOptions.Builder()
                .setSourceLanguage(srcCode)
                .setTargetLanguage(tgtCode)
                .build()
            val translator = Translation.getClient(options)
            synchronized(cacheLock) {
                translatorCache[key] = translator
            }
            translator
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get translator for $key: ${e.message}")
            null
        }
    }

    /**
     * Queues a translation request. Requests are translated one at a time, in order; only the
     * newest partial is kept, and a partial is dropped once a final for its utterance is queued.
     */
    /**
     * [languageHint] is the language the speech model heard (Accuracy mode). With Auto-Detect it
     * is used instead of guessing from the text, which tells Japanese and Chinese apart reliably.
     */
    fun translateText(originalText: String, isFinal: Boolean = true, utteranceId: Long = 0L, languageHint: String? = null, session: InterpretationSession? = null, timestamp: Long = System.currentTimeMillis()) {
        val trimmed = originalText.trim()
        if (trimmed.isEmpty()) return
        translationQueue.submit(TranslationRequest(trimmed, isFinal, utteranceId, languageHint, session, timestamp))
    }

    /**
     * Identifies the language of [text] with ML Kit Language ID, choosing only among languages
     * that can be translated. Returns the best of those whose confidence reaches
     * [confidenceThreshold], else the last confidently detected one, else null. A line that is
     * confidently in a language without a pack returns that language (so it is reported as
     * missing) without changing the remembered language.
     */
    private suspend fun detectSourceLanguage(text: String): String? {
        val candidates = try {
            val identifier = languageIdentifier
            if (identifier == null) {
                emptyList()
            } else {
                withTimeoutOrNull(LANGUAGE_ID_TIMEOUT_MS) {
                    identifier.identifyPossibleLanguages(text).await()
                }.orEmpty().mapNotNull { identified ->
                    val code = toTranslateLanguage(identified.languageTag) ?: return@mapNotNull null
                    code to identified.confidence
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Language identification failed: ${e.message}")
            emptyList()
        }

        // Only languages that can actually be translated: pack downloaded, or the target itself
        if (!downloadedLanguagesLoaded) refreshDownloadedLanguages()
        val tgtCode = _targetLanguage.value.code
        val downloaded = _downloadedLanguages.value
        return languageDetectionGate.resolveAmong(candidates, confidenceThreshold, text) { code ->
            code == tgtCode || code in downloaded
        }
    }

    // Maps an ML Kit Language ID tag to a translatable language code. Romanized variants
    // (e.g. "ja-Latn") and "und" (undetermined) are not usable as a translation source.
    private fun toTranslateLanguage(tag: String): String? {
        if (tag == "und" || tag.contains("-Latn", ignoreCase = true)) return null
        return TranslateLanguage.fromLanguageTag(tag.substringBefore('-'))
    }

    private fun languageName(code: String): String =
        availableLanguages.find { it.code == code }?.displayName ?: code

    /**
     * Checks the pack status from the cached set of downloaded languages. The cache is refreshed
     * on language change, after downloads and after deletes, not once per translation.
     */
    private suspend fun hasRequiredPacks(srcCode: String, tgtCode: String): Boolean {
        if (!downloadedLanguagesLoaded) refreshDownloadedLanguages()
        val downloaded = _downloadedLanguages.value
        return getRequiredLanguageCodes(srcCode, tgtCode).all { it in downloaded }
    }

    private suspend fun processTranslation(request: TranslationRequest): TranslationResult {
        val text = request.text
        val selection = request.session?.direction ?: directionSnapshot()
        val evidence = chineseEnglishEvidence(text, request.languageHint)
        val detectedCode = if (selection.automatic) {
            directionRouter.resolve(request.session?.id, request.utteranceId, text, request.languageHint, request.isFinal)
        } else selection.source
        val tgtCode = if (selection.automatic) when (detectedCode) {
            "zh" -> "en"
            "en" -> "zh"
            else -> ""
        } else selection.target
        fun result(translated: String, status: TranslationStatus, srcCode: String, detectedName: String?) =
            TranslationResult(
                originalText = text,
                translatedText = translated,
                sourceLangCode = srcCode,
                targetLangCode = tgtCode,
                detectedSourceLanguage = detectedName,
                isFinal = request.isFinal,
                utteranceId = request.utteranceId,
                timestamp = request.timestamp,
                status = status,
                sessionId = request.session?.id
            )

        if (detectedCode == null) return result("", TranslationStatus.LANGUAGE_UNKNOWN, "", null)
        // Do not silently use the opposite direction of an explicit selection. Latin script
        // alone cannot distinguish English from Afrikaans; avoid that false warning.
        val mismatch = when (detectedCode) {
            "en", "af" -> evidence == "zh"
            "zh" -> evidence == "en"
            else -> false
        }
        if (!selection.automatic && mismatch) {
            return result("", TranslationStatus.WRONG_INPUT, detectedCode, evidence)
        }
        _lastDetectedLanguage.value = detectedCode
        val detectedName = languageName(detectedCode)
        val srcCodeForEmission = detectedCode
        if (detectedCode == tgtCode) return result("", TranslationStatus.UNCHANGED, detectedCode, detectedCode)

        if (!hasRequiredPacks(detectedCode, tgtCode)) {
            _isModelMissing.value = true
            val message = "Language pack not downloaded ($detectedName → ${languageName(tgtCode)})"
            return result(message, TranslationStatus.PACK_MISSING, srcCodeForEmission, detectedName)
        }

        _isModelMissing.value = false
        val key = "${detectedCode}_$tgtCode"
        val translator = synchronized(cacheLock) { translatorCache[key] } ?: getOrCreateTranslator(detectedCode, tgtCode)

        val (translated, status) = translateWithFallback(
            timeoutMs = TRANSLATE_TIMEOUT_MS,
            translate = {
                translator?.translate(text)?.await() ?: throw IllegalStateException("No translator for $key")
            },
            fallback = {
                fallbackOfflineTranslate(text, detectedCode, tgtCode).takeIf { it != text }
            }
        )
        if (status != TranslationStatus.TRANSLATED) {
            Log.w(TAG, "ML Kit translation failed or timed out (limit ${TRANSLATE_TIMEOUT_MS}ms, $key); status=$status")
        }
        if (translated != null && sameCaptionText(text, translated)) {
            return result("", TranslationStatus.UNCHANGED, srcCodeForEmission, detectedCode)
        }
        if (translated != null && when (tgtCode) {
            "en", "af" -> chineseEnglishEvidence(translated) == "zh"
            "zh" -> chineseEnglishEvidence(translated) == "en"
            else -> false
        }) return result("", TranslationStatus.FAILED, srcCodeForEmission, detectedCode)
        return result(translated ?: "暂未生成译文", status, srcCodeForEmission, detectedCode)
    }

    /**
     * Self-contained offline dictionary fallback when Google Play Services / ML Kit
     * are unavailable on device.
     */
    fun fallbackOfflineTranslate(text: String, sourceLang: String, targetLang: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return ""
        val lower = trimmed.lowercase()

        val jaToEn = mapOf(
            "こんにちは" to "Hello",
            "ありがとう" to "Thank you",
            "ありがとうございます" to "Thank you very much",
            "さようなら" to "Goodbye",
            "はい" to "Yes",
            "いいえ" to "No",
            "おはよう" to "Good morning",
            "こんばんは" to "Good evening"
        )
        val esToEn = mapOf(
            "gracias" to "Thank you",
            "muchas gracias" to "Thank you very much",
            "hola" to "Hello",
            "adiós" to "Goodbye",
            "adios" to "Goodbye",
            "si" to "Yes",
            "sí" to "Yes",
            "no" to "No",
            "buenos días" to "Good morning",
            "buenas noches" to "Good night"
        )
        val frToEn = mapOf(
            "bonjour" to "Hello",
            "merci" to "Thank you",
            "au revoir" to "Goodbye",
            "oui" to "Yes",
            "non" to "No",
            "salut" to "Hi"
        )
        val deToEn = mapOf(
            "hallo" to "Hello",
            "danke" to "Thank you",
            "auf wiedersehen" to "Goodbye",
            "ja" to "Yes",
            "nein" to "No",
            "guten tag" to "Good day"
        )
        val zhToEn = mapOf(
            "你好" to "Hello",
            "谢谢" to "Thank you",
            "再见" to "Goodbye"
        )

        // Accept the "auto (ja)" label used for Auto-Detect results: use the code inside, not "au"
        val normalizedSource = if (sourceLang.startsWith("auto (", ignoreCase = true)) {
            sourceLang.substringAfter("(").substringBefore(")").trim()
        } else {
            sourceLang.trim()
        }
        val srcCode = normalizedSource.lowercase().take(2)
        val tgtCode = targetLang.trim().lowercase().take(2)

        if (srcCode == tgtCode) return trimmed

        val match = when (srcCode) {
            "ja" -> jaToEn[trimmed] ?: jaToEn[lower]
            "es" -> esToEn[trimmed] ?: esToEn[lower]
            "fr" -> frToEn[trimmed] ?: frToEn[lower]
            "de" -> deToEn[trimmed] ?: deToEn[lower]
            "zh" -> zhToEn[trimmed] ?: zhToEn[lower]
            else -> null
        }

        if (match != null && tgtCode == "en") {
            return match
        }

        val enToOthers = mapOf(
            "hello" to mapOf("es" to "Hola", "ja" to "こんにちは", "fr" to "Bonjour", "de" to "Hallo", "zh" to "你好"),
            "thank you" to mapOf("es" to "Gracias", "ja" to "ありがとう", "fr" to "Merci", "de" to "Danke", "zh" to "谢谢"),
            "goodbye" to mapOf("es" to "Adiós", "ja" to "さようなら", "fr" to "Au revoir", "de" to "Auf Wiedersehen", "zh" to "再见")
        )
        if (srcCode == "en") {
            val tgtMap = enToOthers[lower]
            if (tgtMap != null && tgtMap.containsKey(tgtCode)) {
                return tgtMap[tgtCode] ?: trimmed
            }
        }

        return trimmed
    }

    private val translationLock = Any()

    // Called only by the translation queue's single consumer, so results are emitted in order.
    private suspend fun emitTranslation(result: TranslationResult) {
        synchronized(translationLock) {
            _latestTranslation.value = result
        }
        _translationFlow.emit(result)
    }

    fun release() {
        try {
            scope.cancel()
            languageIdentifier?.close()
            synchronized(cacheLock) {
                translatorCache.values.forEach { 
                    try { it.close() } catch (_: Exception) {}
                }
                translatorCache.clear()
            }
        } catch (_: Exception) {}
    }
}
