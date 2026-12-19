package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.room.withTransaction
import androidx.lifecycle.viewModelScope
import android.util.Log
import com.example.asr.AsrModelConfig
import com.example.asr.ModelDownloadState
import com.example.asr.ModelManager
import com.example.asr.SpeechRecognizerEngine
import com.example.asr.SpeechValidator
import com.example.data.AppDatabase
import com.example.data.TranscriptEntity
import com.example.overlay.FloatingSubtitleService
import com.example.service.AudioCaptureService
import com.example.translate.LocalTranslatorEngine
import com.example.translate.SubtitleOrderGate
import com.example.translate.SupportedLanguage
import com.example.translate.TranslationResult
import com.example.translate.TranslationStatus
import com.example.translate.InterpretationDirection
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AudioTranslatorViewModel(application: Application) : AndroidViewModel(application) {

    private val context: Context get() = getApplication()
    val modelManager: ModelManager = AudioCaptureService.getModelManager(context)
    val voskModelStore: com.example.asr.VoskModelStore = AudioCaptureService.getVoskModelStore(context)
    val speechEngine: SpeechRecognizerEngine = AudioCaptureService.getSpeechEngine(context)
    val translatorEngine: LocalTranslatorEngine = AudioCaptureService.getTranslatorEngine(context)
    private val transcriptDao = AppDatabase.getInstance(context).transcriptDao()
    val settingsRepository = com.example.data.SettingsRepository(context)

    // Persistent App Settings Flow
    val appSettings: StateFlow<com.example.data.AppSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.example.data.AppSettings())

    // Service capture state
    val isCapturing: StateFlow<Boolean> = AudioCaptureService.isServiceRunning
    val isListening = AudioCaptureService.isListening
    val sessionId = AudioCaptureService.currentSessionId
    private val _isStarting = MutableStateFlow(false)
    val isStarting = _isStarting.asStateFlow()
    private var startTimeout: Job? = null
    private val captureStartAttempt = CaptureStartAttempt()
    internal val startAttemptId get() = captureStartAttempt.current
    internal fun isStartAttemptCurrent(id: Long?) = captureStartAttempt.matches(id)

    internal fun showAuthorizationPending() {
        showError("请先结束安卓的收音授权窗口，再点开始。")
    }

    fun beginStarting(): Boolean {
        if (_isStarting.value || isCapturing.value) return false
        if (isPreparingOffline.value) {
            showError("正在准备离线组件，完成后就可以开始。")
            return false
        }
        captureBlockReason()?.let { showError(it); return false }
        if (!captureStartAttempt.begin()) return false
        dismissError()
        _liveDraftPair.value = null
        _captureNotice.value = null
        _isStarting.value = true
        return true
    }

    fun cancelStarting(message: String? = null) {
        startTimeout?.cancel()
        _isStarting.value = false
        captureStartAttempt.clear()
        if (message != null) showError(message)
    }

    private fun dispatchStart(intent: Intent) {
        if (!captureStartAttempt.dispatch()) return
        try {
            ContextCompat.startForegroundService(context, intent)
            startTimeout?.cancel()
            startTimeout = viewModelScope.launch {
                delay(7000)
                if (!isCapturing.value) cancelStarting("收音没有启动，请重试。")
            }
        } catch (_: Exception) {
            cancelStarting("无法启动收音，请检查权限并重试。")
        }
    }
    val audioLevelDb: StateFlow<Float> = AudioCaptureService.liveAudioDb

    // ASR model state
    val asrDownloadState: StateFlow<ModelDownloadState> = modelManager.downloadState
    val selectedAsrModel: StateFlow<AsrModelConfig> = modelManager.selectedModel
    val activeAsrDownloadId: StateFlow<String?> = modelManager.activeDownloadId
    val availableAsrModels: List<AsrModelConfig> = modelManager.availableModels
    // The model each latency uses, and the model of the latest download attempt
    val chosenAsrModelIds: StateFlow<Map<com.example.asr.RecognitionMode, String>> = modelManager.chosenModelIds
    val lastAsrDownloadId: StateFlow<String?> = modelManager.lastDownloadId

    // False once the startup scan has run and the selected model is not on disk.
    // Starts true so the "no model installed" hint does not flash before the scan finishes.
    val isSelectedAsrModelInstalled: StateFlow<Boolean> = combine(
        modelManager.hasScannedModels,
        modelManager.readyModelIds,
        modelManager.selectedModel,
        voskModelStore.selectedId
    ) { scanned, ready, selected, voskId -> voskId != null || !scanned || selected.id in ready }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val selectedSpeechModelName: StateFlow<String> = combine(
        modelManager.selectedModel,
        voskModelStore.models,
        voskModelStore.selectedId
    ) { sherpa, voskModels, voskId ->
        voskModels.firstOrNull { it.id == voskId }?.name ?: sherpa.name
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), modelManager.selectedModel.value.name)

    fun initializeSpeechRecognizer() {
        viewModelScope.launch(Dispatchers.IO) {
            // Accuracy-mode models can be locked to the chosen spoken language
            speechEngine.spokenLanguageHint = sourceLanguage.value.code.takeUnless { translatorEngine.autoBilingual.value }
            if (voskModelStore.selected() == null && !modelManager.isSelectedModelReady()) {
                Log.w("AudioTranslatorViewModel", "Cannot initialize speech recognizer: selected model ${modelManager.selectedModel.value.id} is not installed")
                return@launch
            }
            // Single-flight; a no-op if this model is already loaded or a capture is running.
            speechEngine.initEngine()
        }
    }

    // Translation engine state
    val sourceLanguage: StateFlow<SupportedLanguage> = translatorEngine.sourceLanguage
    val targetLanguage: StateFlow<SupportedLanguage> = translatorEngine.targetLanguage
    val autoBilingual = translatorEngine.autoBilingual
    fun setAutoBilingual(enabled: Boolean) {
        if (isCapturing.value || isStarting.value) return
        translatorEngine.setAutoBilingual(enabled)
        initializeSpeechRecognizer()
    }
    fun setManualDirection(source: SupportedLanguage, target: SupportedLanguage) {
        if (isCapturing.value || isStarting.value || isPreparingOffline.value || source.code == target.code) return
        _packMissingMessage.value = null
        translatorEngine.setManualDirection(source, target)
        initializeSpeechRecognizer()
    }
    // Read the current choice at tap time, so repeated swaps never reuse a stale composed value.
    private fun currentHomePair(): Pair<SupportedLanguage, SupportedLanguage> =
        if (autoBilingual.value) {
            availableLanguages.first { it.code == "en" } to targetAvailableLanguages.first { it.code == "zh" }
        } else sourceLanguage.value to targetLanguage.value

    fun swapHomeDirection() {
        val (source, target) = currentHomePair()
        setManualDirection(target, source)
    }

    fun chooseHomeSourceLanguage(language: SupportedLanguage) {
        val (source, target) = currentHomePair()
        setManualDirection(language, if (language.code == target.code) source else target)
    }

    fun chooseHomeTargetLanguage(language: SupportedLanguage) {
        val (source, target) = currentHomePair()
        setManualDirection(if (language.code == source.code) target else source, language)
    }

    private val pilotLanguageCodes = listOf("en", "zh", "af")
    val availableLanguages: List<SupportedLanguage> = pilotLanguageCodes.mapNotNull { code ->
        translatorEngine.availableLanguages.firstOrNull { it.code == code }
    }
    val targetAvailableLanguages: List<SupportedLanguage> = availableLanguages
    private val _isPreparingOffline = MutableStateFlow(false)
    val isPreparingOffline: StateFlow<Boolean> = _isPreparingOffline.asStateFlow()

    fun requiredOfflinePackCodes(source: String, target: String, auto: Boolean = autoBilingual.value): Set<String> =
        InterpretationDirection(source, target, auto).requiredPacks

    fun modelMatchesDirection(model: AsrModelConfig, voskId: String?, source: String, auto: Boolean): Boolean =
        if (auto) voskId == null && model.understands("en") == true && model.understands("zh") == true
        else voskId != null || (model.understands(source) != false && (source != "af" || model.understands(source) == true))

    fun prepareSelectedOfflinePair() {
        if (isCapturing.value || !_isPreparingOffline.compareAndSet(false, true)) return
        val source = sourceLanguage.value.code
        val target = targetLanguage.value.code
        viewModelScope.launch {
            try {
                dismissError()
                val preferred = if (!autoBilingual.value && source == "af") ModelManager.AFRIKAANS_MODEL_ID
                    else ModelManager.RECOMMENDED_ZH_EN_MODEL_ID
                val chosen = selectedAsrModel.value
                val model = if (modelMatchesDirection(chosen, voskModelStore.selectedId.value, source, autoBilingual.value) &&
                    voskModelStore.selectedId.value == null && modelManager.isSelectedModelReady()) chosen else availableAsrModels.first { it.id == preferred }
                if (model.id != chosen.id || voskModelStore.selectedId.value != null) {
                    voskModelStore.select(null)
                    modelManager.selectModel(model)
                }
                if (!modelManager.isSelectedModelReady()) {
                    modelManager.downloadModelInBackground(model).join()
                    if (!modelManager.isSelectedModelReady()) {
                        val detail = (modelManager.downloadState.value as? ModelDownloadState.Error)?.errorMsg
                        showError("语音模型未准备好：" + (detail ?: "请联网后到「模型」页重试。"))
                        return@launch
                    }
                }
                for (code in requiredOfflinePackCodes(source, target)) {
                    if (!translatorEngine.isModelDownloadedOnDisk(code) && !translatorEngine.downloadSingleLanguagePack(code)) {
                        val name = availableLanguages.firstOrNull { it.code == code }?.displayName ?: code
                        showError("$name 离线翻译包未下载。请检查网络后重试。")
                        return@launch
                    }
                }
                initializeSpeechRecognizer()
            } finally {
                _isPreparingOffline.value = false
            }
        }
    }

    val hasScannedSpeechModels = modelManager.hasScannedModels
    val hasCheckedTranslationPacks = translatorEngine.hasCheckedDownloadedPacks

    fun refreshOfflineReadiness() {
        viewModelScope.launch { translatorEngine.refreshDownloadedLanguages() }
    }

    fun captureBlockReason(): String? {
        val source = sourceLanguage.value.code
        val required = requiredOfflinePackCodes(source, targetLanguage.value.code)
        return OfflineReadiness(
            recognizerInstalled = isSelectedAsrModelInstalled.value,
            recognizerCompatible = modelMatchesDirection(selectedAsrModel.value, voskModelStore.selectedId.value, source, autoBilingual.value),
            requiredPacks = required,
            installedPacks = downloadedLanguages.value,
            checking = !hasScannedSpeechModels.value || (required.isNotEmpty() && !hasCheckedTranslationPacks.value)
        ).blockedReason
    }
    val downloadedLanguages: StateFlow<Set<String>> = translatorEngine.downloadedLanguages
    val downloadingPacks: StateFlow<Map<String, Int>> = translatorEngine.downloadingPacks
    val lastDetectedLanguage: StateFlow<String?> = translatorEngine.lastDetectedLanguage

    // Offloaded storage and readiness state flows (prevent Choreographer frame drops)
    val availableStorageMb: StateFlow<Long> = modelManager.availableStorageMb
    val readyModelIds: StateFlow<Set<String>> = modelManager.readyModelIds

    fun getAvailableStorageMb(): Long = modelManager.getAvailableStorageMb()

    fun downloadSingleLanguagePack(langCode: String) {
        val availableMb = getAvailableStorageMb()
        if (availableMb < 50L) {
            val error = "Insufficient storage: At least 50MB of free space is required to download this language pack (Available: ${availableMb}MB)."
            showError(error)
            return
        }
        translatorEngine.startLanguagePackDownload(langCode)
    }

    fun deleteLanguageModel(langCode: String) {
        viewModelScope.launch {
            translatorEngine.deleteLanguageModel(langCode)
        }
    }

    // Translation of the sentence still being spoken (empty once that sentence is final)
    private val _liveDraftTranslation = MutableStateFlow("")
    val liveDraftTranslation: StateFlow<String> = _liveDraftTranslation.asStateFlow()
    private val _liveDraftPair = MutableStateFlow<TranslationResult?>(null)
    val liveDraftPair: StateFlow<TranslationResult?> = _liveDraftPair.asStateFlow()
    private val _captureNotice = MutableStateFlow<String?>(null)
    val captureNotice = _captureNotice.asStateFlow()

    val currentCaptions = AudioCaptureService.liveSession.map { it.rows }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val historySaveFailed = AudioCaptureService.liveSession.map { it.historySaveFailed }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    val historySessions = transcriptDao.observeSessions()
    val legacyCaptions = transcriptDao.observeLegacyCaptions()
    internal fun exportSessionSrt(id: String, track: com.example.data.ExportCaptionTrack, destination: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val message = try {
                val (session, rows) = AppDatabase.getInstance(context).withTransaction {
                    val session = transcriptDao.getExportSession(id) ?: error("Missing session")
                    session to transcriptDao.getExportRows(id)
                }
                val text = com.example.data.SessionSrt.encode(session, rows, track)
                check(text.isNotBlank())
                val stream = context.contentResolver.openOutputStream(destination, "wt") ?: error("No output")
                stream.bufferedWriter(Charsets.UTF_8).use { it.write(text) }
                "已导出字幕"
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                "字幕未能导出，请重试。"
            }
            withContext(Dispatchers.Main) {
                android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
    fun historyDetail(id: String) = transcriptDao.observeSession(id)
    fun deleteHistorySession(id: String) {
        viewModelScope.launch(Dispatchers.IO) { transcriptDao.deleteSession(id) }
    }


    val livePartialSpeech: StateFlow<String> = speechEngine.partialTextFlow

    // The chosen phrase model can't keep up on this phone (shown as a warning while capturing)
    val isSpeechModelTooSlow: StateFlow<Boolean> = speechEngine.isFallingBehind

    // Floating overlay window state
    val isFloatingOverlayActive: StateFlow<Boolean> = com.example.overlay.FloatingSubtitleService.isOverlayActive

    // Capture mode toggle (Internal Media vs Microphone)
    // 0.1.1 kept audio source only in memory; there is no prior explicit choice to migrate.
    private val inputPrefs = com.example.data.CaptureSourcePreferences(context)
    private val _isMicMode = MutableStateFlow(inputPrefs.isMic())
    val isMicMode: StateFlow<Boolean> = _isMicMode.asStateFlow()

    // In-app error banner
    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    // "Language pack not downloaded (Japanese → English)" from the latest result, shown as a
    // banner while a pack is still missing. Subtitles never show it (it is not a translation).
    private val _packMissingMessage = MutableStateFlow<String?>(null)
    val translationPackWarning: StateFlow<String?> = combine(_packMissingMessage, translatorEngine.isModelMissing) { message, missing ->
        message.takeIf { missing }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    // Rejects translation results that are older than what is shown, or a partial arriving
    // after the final of the same utterance.
    private val subtitleOrderGate = SubtitleOrderGate()

    // Persisted transcript history from Room (strictly validated to prevent non-speech status items)
    val transcriptHistory: StateFlow<List<TranscriptEntity>> = transcriptDao.getAllTranscripts()
        .map { list ->
            list.filter { item ->
                SpeechValidator.isGenuineSpeech(item.originalText) &&
                SpeechValidator.isGenuineSpeech(item.translatedText)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launch { settingsRepository.applyTunedDefaultsOnce() }

        // Recognized speech is shown from speechEngine.partialTextFlow and translated by the
        // capture service's process-wide pipeline (AudioCaptureService.ensurePipeline).

        // Collect completed translations for live UI display. Only real translations are shown
        // as translated text; status results ("Detecting language…", "Translation unavailable",
        // a missing pack) never are. A missing pack is reported in a banner instead.
        viewModelScope.launch {
            isCapturing.collect { running -> if (running) cancelStarting() }
        }
        viewModelScope.launch {
            translatorEngine.translationFlow.collect { result ->
                if (result.sessionId == null || result.sessionId != sessionId.value ||
                    !SpeechValidator.isGenuineSpeech(result.originalText) || !subtitleOrderGate.accept(result)) return@collect
                _captureNotice.value = when (result.status) {
                    TranslationStatus.WRONG_INPUT -> "听到的语言与手动方向不符。停止后可选「中英自动」。"
                    TranslationStatus.PACK_MISSING -> "缺少离线语言包。"
                    TranslationStatus.FAILED -> "这句未生成译文。"
                    TranslationStatus.LANGUAGE_UNKNOWN -> _captureNotice.value
                    else -> null
                }
                _packMissingMessage.value = if (result.status == TranslationStatus.PACK_MISSING) "缺少离线语言包。" else null
                _liveDraftTranslation.value = result.translatedText.takeIf {
                    result.status.isTranslation && !result.isFinal
                }.orEmpty()
                _liveDraftPair.value = result.takeUnless { it.isFinal }
            }
        }

        // Collect speech recognizer engine states to show in-app error banners (e.g. uninitialized ASR model)
        viewModelScope.launch {
            speechEngine.engineState.collect { state ->
                when (state) {
                    is com.example.asr.RecognizerState.Error -> {
                        _errorMessage.value = state.message
                    }
                    else -> {
                        if (_errorMessage.value?.contains("ASR") == true) {
                            _errorMessage.value = null
                        }
                    }
                }
            }
        }

        // Collect service-level error messages to show in-app error banners
        viewModelScope.launch {
            com.example.service.AudioCaptureService.serviceErrorMessage.collect { error ->
                if (error != null) {
                    _errorMessage.value = error
                }
            }
        }

        // Keep local engines and floating overlay settings synchronized with persisted AppSettings
        viewModelScope.launch {
            settingsRepository.settingsFlow.collect { settings ->
                speechEngine.silenceEndpointDelay = settings.silenceEndpointDelay
                speechEngine.maxUtteranceWindow = settings.maxUtteranceWindow
                speechEngine.noSpeechRestartDelay = settings.noSpeechRestartDelay
                speechEngine.minSentenceLength = settings.minSentenceLength
                speechEngine.singleCharacterMode = settings.singleCharacterMode
                speechEngine.joinSentencePieces = settings.isSentenceJoiningEnabled
                speechEngine.filterNoiseText = settings.isNoiseTextFilterEnabled
                speechEngine.isAntiFreezeWatchdogEnabled = settings.isAntiFreezeWatchdogEnabled
                translatorEngine.confidenceThreshold = settings.languageIdConfidence

                val currentFloating = FloatingSubtitleService.currentSettings.value
                val updatedFloating = currentFloating.copy(
                    fontSizeSp = settings.fontSizeSp,
                    opacity = settings.overlayOpacity,
                    maxSubtitleLines = settings.maxDisplayLines,
                    maxLines = settings.maxDisplayLines,
                    showOriginal = settings.showOriginalSpeech,
                    lingerTimeSeconds = settings.subtitleLingerTimeSeconds,
                    isTextOutlineShadowEnabled = settings.isTextOutlineShadowEnabled,
                    textShadowRadius = settings.textShadowRadius,
                    style = com.example.overlay.SubtitleStyle.fromCode(settings.subtitleStyle),
                    widthDp = settings.overlayWidthDp,
                    rollUpHistory = settings.rollUpHistory,
                    alignment = com.example.overlay.SubtitleAlignment.fromCode(settings.subtitleAlignment)
                )
                FloatingSubtitleService.updateSettings(updatedFloating)
            }
        }
    }

    fun toggleMicMode(enabled: Boolean) {
        if (!isCapturing.value && !isStarting.value) {
            inputPrefs.selectMicrophone(enabled)
            _isMicMode.value = enabled
        }
    }

    fun startInternalCapture(resultCode: Int, data: Intent) {
        _liveDraftPair.value = null
        val intent = Intent(context, AudioCaptureService::class.java).apply {
            action = AudioCaptureService.ACTION_START_INTERNAL_CAPTURE
            putExtra(AudioCaptureService.EXTRA_RESULT_CODE, resultCode)
            putExtra(AudioCaptureService.EXTRA_RESULT_DATA, data)
            putExtra(AudioCaptureService.EXTRA_MEDIA_PROJECTION_DATA, data)
        }
        dispatchStart(intent)
    }

    fun startMicCapture() {
        _liveDraftPair.value = null
        val intent = Intent(context, AudioCaptureService::class.java).apply {
            action = AudioCaptureService.ACTION_START_MIC_CAPTURE
        }
        dispatchStart(intent)
    }

    fun stopCapture() {
        if (_isStarting.value && !isCapturing.value) {
            val mustStopService = captureStartAttempt.dispatched
            cancelStarting()
            if (!mustStopService) return
        }
        val intent = Intent(context, AudioCaptureService::class.java).apply {
            action = AudioCaptureService.ACTION_STOP_CAPTURE
        }
        // A plain start: a stop never calls startForeground(), so startForegroundService() would
        // crash the app if the service was not already in the foreground (e.g. a second tap)
        context.startService(intent)
        // The overlay opened with Start closes with Stop
        if (isFloatingOverlayActive.value) {
            stopFloatingOverlay()
        }
    }

    fun downloadAsrModel(model: AsrModelConfig) {
        val availableMb = modelManager.getAvailableStorageMb()
        if (availableMb < 150L) {
            val error = "Insufficient storage: At least 150MB of free space is required to download offline models (Available: ${availableMb}MB)."
            showError(error)
            return
        }
        viewModelScope.launch {
            modelManager.downloadModelInBackground(model).join()
            // Load it now if it is the selected model
            initializeSpeechRecognizer()
        }
    }

    fun deleteAsrModel(model: AsrModelConfig) {
        viewModelScope.launch {
            modelManager.deleteModel(model)
            withContext(Dispatchers.IO) { speechEngine.onModelDeleted(model.id) }
            // deleteModel may have switched the selection to another installed model
            initializeSpeechRecognizer()
        }
    }

    // Speed (streaming, word by word) or Accuracy (whole phrases). Each remembers its own model.
    val recognitionMode: StateFlow<com.example.asr.RecognitionMode> = modelManager.mode

    fun setRecognitionMode(mode: com.example.asr.RecognitionMode) {
        voskModelStore.select(null)
        modelManager.setMode(mode)
        // Load that mode's model now if installed (no-op during capture; applies on next start)
        initializeSpeechRecognizer()
    }

    fun selectAsrModel(model: AsrModelConfig) {
        voskModelStore.select(null)
        modelManager.selectModel(model)
        // Load the new selection now if it is installed (no-op during capture; it then
        // takes effect on the next start).
        initializeSpeechRecognizer()
    }


    fun importVoskModel(uri: android.net.Uri, fileName: String?) {
        viewModelScope.launch {
            val imported = voskModelStore.importZip(uri, fileName)
            if (imported) initializeSpeechRecognizer()
        }
    }

    fun selectVoskModel(modelId: String?) {
        voskModelStore.select(modelId)
        initializeSpeechRecognizer()
    }

    fun deleteVoskModel(modelId: String) {
        viewModelScope.launch {
            voskModelStore.delete(modelId)
            if (voskModelStore.selectedId.value == null) initializeSpeechRecognizer()
        }
    }

    fun setSourceLanguage(lang: SupportedLanguage) {
        _packMissingMessage.value = null
        translatorEngine.setSourceLanguage(lang)
        // Re-lock Accuracy-mode models to the new spoken language (rebuilt only if it changed)
        initializeSpeechRecognizer()
    }

    fun setTargetLanguage(lang: SupportedLanguage) {
        _packMissingMessage.value = null
        translatorEngine.setTargetLanguage(lang)
    }

    fun swapLanguages() {
        _packMissingMessage.value = null
        translatorEngine.swapLanguages()
        // The spoken language changed: re-lock phrase models to it, as setSourceLanguage does
        initializeSpeechRecognizer()
    }

    fun clearHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            transcriptDao.clearAll()
        }
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            transcriptDao.deleteById(id)
        }
    }

    fun restoreHistoryItem(item: com.example.data.TranscriptEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            transcriptDao.insert(item)
        }
    }

    fun startFloatingOverlay() {
        val intent = Intent(context, com.example.overlay.FloatingSubtitleService::class.java).apply {
            action = com.example.overlay.FloatingSubtitleService.ACTION_START_OVERLAY
        }
        context.startService(intent)
    }

    fun stopFloatingOverlay() {
        val intent = Intent(context, com.example.overlay.FloatingSubtitleService::class.java).apply {
            action = com.example.overlay.FloatingSubtitleService.ACTION_STOP_OVERLAY
        }
        context.startService(intent)
    }

    fun dismissError() {
        _errorMessage.value = null
    }

    fun showError(message: String) {
        _errorMessage.value = message
    }
}
