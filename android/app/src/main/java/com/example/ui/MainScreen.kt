package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.example.data.TranscriptEntity
import com.example.translate.SupportedLanguage
import com.example.ui.components.HistoryBottomSheet
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter

private enum class Destination(val title: String) {
    Home("同声传译"),
    Models("离线模型"),
    Settings("设置")
}

@Composable
fun MainScreen(
    viewModel: AudioTranslatorViewModel,
    onRequestCapturePermission: (isMic: Boolean) -> Unit,
    onRequestOverlayPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val isCapturing by viewModel.isCapturing.collectAsStateWithLifecycle()
    val isStarting by viewModel.isStarting.collectAsStateWithLifecycle()
    val history by viewModel.currentCaptions.collectAsStateWithLifecycle()
    val historySaveFailed by viewModel.historySaveFailed.collectAsStateWithLifecycle()
    val sessionId by viewModel.sessionId.collectAsStateWithLifecycle()
    val settings by viewModel.appSettings.collectAsStateWithLifecycle()
    var destination by rememberSaveable { mutableStateOf(Destination.Home) }
    var returnToSettings by rememberSaveable { mutableStateOf(false) }
    var showHistory by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.initializeSpeechRecognizer() }

    if (isCapturing || isStarting) {
        val listening by viewModel.isListening.collectAsStateWithLifecycle()
        val draft by viewModel.liveDraftPair.collectAsStateWithLifecycle()
        val notice by viewModel.captureNotice.collectAsStateWithLifecycle()
        key(sessionId) {
            CaptionFocusScreen(
                listening = listening && isCapturing,
                rows = if (isCapturing && listening) history.filter { it.sessionId == sessionId } else emptyList(),
                draft = draft?.takeIf { isCapturing && it.sessionId == sessionId },
                notice = if (historySaveFailed) "有字幕未能保存，仍可在本页阅读。" else notice,
                onStop = viewModel::stopCapture,
                modifier = modifier,
                captionFontSizeSp = settings.fontSizeSp
            )
        }
        return
    }

    val goBack = {
        destination = if (destination == Destination.Models && returnToSettings) Destination.Settings else Destination.Home
        returnToSettings = false
    }
    BackHandler(enabled = destination != Destination.Home && !showHistory, onBack = goBack)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            InterpreterTopBar(
                title = destination.title,
                onBack = goBack.takeIf { destination != Destination.Home },
                onHistory = { showHistory = true },
                onModels = { returnToSettings = false; destination = Destination.Models },
                onSettings = { destination = Destination.Settings }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(innerPadding)
        ) {
            if (errorMessage != null) {
                val message = errorMessage.orEmpty()
                val openModels = if (destination == Destination.Home &&
                    (message.contains("模型") || message.contains("翻译包"))) {
                    { returnToSettings = false; destination = Destination.Models }
                } else null
                IssueLine(message, viewModel::dismissError, openModels)
            }
            if (historySaveFailed && destination == Destination.Home) {
                Text("有字幕未能保存，仍可在本页阅读。", Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            when (destination) {
                Destination.Home -> InterpreterHomeRoute(
                    viewModel, history, onRequestCapturePermission,
                    captionFontSizeSp = settings.fontSizeSp,
                    onOpenModels = { returnToSettings = false; destination = Destination.Models }
                )
                Destination.Models -> ModelManagementScreen(viewModel)
                Destination.Settings -> SettingsScreen(
                    viewModel, onOpenModels = { returnToSettings = true; destination = Destination.Models },
                    onRequestOverlayPermission = onRequestOverlayPermission
                )
            }
        }
    }
    if (showHistory) {
        HistoryBottomSheet(viewModel = viewModel, onDismiss = { showHistory = false })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InterpreterTopBar(
    title: String,
    onBack: (() -> Unit)?,
    onHistory: () -> Unit,
    onModels: () -> Unit,
    onSettings: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    CenterAlignedTopAppBar(
        title = { Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("interpreter_back")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
            }
        },
        actions = {
            if (onBack == null) {
                IconButton(onClick = { expanded = true }, modifier = Modifier.testTag("interpreter_more")) {
                    Icon(Icons.Default.MoreVert, contentDescription = "更多")
                }
                DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                    DropdownMenuItem(text = { Text("历史记录") }, onClick = { expanded = false; onHistory() })
                    DropdownMenuItem(text = { Text("离线模型") }, onClick = { expanded = false; onModels() })
                    DropdownMenuItem(text = { Text("设置") }, onClick = { expanded = false; onSettings() })
                }
            }
        },
        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        expandedHeight = 48.dp
    )
}

@Composable
private fun IssueLine(message: String, onDismiss: () -> Unit, onOpenModels: (() -> Unit)?) {
    Row(
        modifier = Modifier.fillMaxWidth().testTag("error_banner").padding(start = 18.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(message, modifier = Modifier.weight(1f).heightIn(max = 100.dp).verticalScroll(rememberScrollState()),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        if (onOpenModels != null) TextButton(onClick = onOpenModels) { Text("离线模型") }
        IconButton(onClick = onDismiss) {
            Icon(Icons.Default.Close, contentDescription = "关闭提示")
        }
    }
}

@Composable
private fun InterpreterHomeRoute(
    viewModel: AudioTranslatorViewModel,
    rows: List<TranscriptEntity>,
    onRequestCapturePermission: (Boolean) -> Unit,
    captionFontSizeSp: Float,
    onOpenModels: () -> Unit
) {
    val source by viewModel.sourceLanguage.collectAsStateWithLifecycle()
    val target by viewModel.targetLanguage.collectAsStateWithLifecycle()
    val automatic by viewModel.autoBilingual.collectAsStateWithLifecycle()
    val mic by viewModel.isMicMode.collectAsStateWithLifecycle()
    val preparing by viewModel.isPreparingOffline.collectAsStateWithLifecycle()
    val installed by viewModel.isSelectedAsrModelInstalled.collectAsStateWithLifecycle()
    val packs by viewModel.downloadedLanguages.collectAsStateWithLifecycle()
    val model by viewModel.selectedAsrModel.collectAsStateWithLifecycle()
    val vosk by viewModel.voskModelStore.selectedId.collectAsStateWithLifecycle()
    val scanned by viewModel.hasScannedSpeechModels.collectAsStateWithLifecycle()
    val checkedPacks by viewModel.hasCheckedTranslationPacks.collectAsStateWithLifecycle()
    val required = viewModel.requiredOfflinePackCodes(source.code, target.code, automatic)
    val readiness = OfflineReadiness(
        installed, viewModel.modelMatchesDirection(model, vosk, source.code, automatic),
        required, packs, !scanned || (required.isNotEmpty() && !checkedPacks)
    )
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshOfflineReadiness()
        onPauseOrDispose { }
    }
    InterpreterHome(
        rows = rows,
        sourceLabel = if (automatic) "英语" else interpreterLanguageName(source),
        targetLabel = if (automatic) "中文" else interpreterLanguageName(target),
        automatic = automatic,
        languages = viewModel.availableLanguages,
        onAutomatic = { viewModel.setAutoBilingual(true) },
        onSpokenLanguage = viewModel::chooseHomeSourceLanguage,
        onTranslatedLanguage = viewModel::chooseHomeTargetLanguage,
        onSwap = viewModel::swapHomeDirection,
        showMediaSource = !mic,
        preparing = preparing,
        ready = readiness.ready,
        setupSpeech = readiness.speechStatus,
        setupPacks = readiness.packStatus,
        checkingSetup = readiness.checking,
        onOpenModels = onOpenModels,
        onPrepare = viewModel::prepareSelectedOfflinePair,
        onStart = { onRequestCapturePermission(mic) },
        captionFontSizeSp = captionFontSizeSp
    )
}

@Composable
internal fun InterpreterHome(
    rows: List<TranscriptEntity>,
    sourceLabel: String,
    targetLabel: String,
    automatic: Boolean,
    languages: List<SupportedLanguage>,
    onAutomatic: () -> Unit,
    onSpokenLanguage: (SupportedLanguage) -> Unit,
    onTranslatedLanguage: (SupportedLanguage) -> Unit,
    onSwap: () -> Unit,
    showMediaSource: Boolean,
    preparing: Boolean,
    ready: Boolean,
    onOpenModels: () -> Unit,
    onPrepare: () -> Unit,
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
    setupSpeech: String = "",
    setupPacks: String = "",
    checkingSetup: Boolean = false,
    captionFontSizeSp: Float = DEFAULT_CAPTION_FONT_SIZE_SP
) {
    Column(modifier.fillMaxSize().padding(horizontal = 18.dp).testTag("subtitle_first_home")) {
        val listState = rememberLazyListState()
        var followTail by remember { mutableStateOf(true) }
        LaunchedEffect(listState) {
            snapshotFlow { listState.isScrollInProgress }
                .drop(1).filter { !it }
                .collect { followTail = !listState.canScrollForward }
        }
        LaunchedEffect(rows.lastOrNull()?.id) {
            if (followTail && !listState.isScrollInProgress && rows.isNotEmpty()) {
                listState.scrollToItem(rows.lastIndex)
            }
        }
        if (rows.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f).testTag("home_caption_area"), contentAlignment = Alignment.Center) {
                Text("译文会显示在这里", style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().weight(1f).testTag("home_caption_area"),
                contentPadding = PaddingValues(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(rows, key = { it.id }) { row ->
                    SelectionContainer {
                        FocusCaptionPair(row.originalText, row.translatedText, row.sourceLanguage, row.targetLanguage, captionFontSizeSp)
                    }
                }
            }
        }

        // Keep Start reachable even with large system fonts, narrow split-screen or landscape.
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // In portrait the footer can use up to 46% of the *screen* height. With less space,
            // keep the main action visible and scroll only its optional setup and choice controls.
            val footerLimit = (maxHeight * 0.46f).coerceIn(54.dp, 210.dp)
            Column {
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .heightIn(max = footerLimit)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (!ready || preparing) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(start = 4.dp).testTag("home_setup_status")) {
                                val style = MaterialTheme.typography.bodySmall
                                val muted = MaterialTheme.colorScheme.onSurfaceVariant
                                if (preparing || checkingSetup) {
                                    Text(if (preparing) "正在准备离线组件…" else "正在检查离线组件…", style = style, color = muted)
                                } else {
                                    Text(setupSpeech, style = style, color = muted)
                                    Text(setupPacks, style = style, color = muted)
                                }
                            }
                            if (!checkingSetup || preparing) {
                                TextButton(onClick = if (preparing) onOpenModels else onPrepare,
                                    modifier = Modifier.testTag("home_prepare")) { Text(if (preparing) "查看" else "准备") }
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().testTag("home_language_row"),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HomeChoice(
                            if (automatic) "$sourceLabel · 自动" else sourceLabel,
                            "source_language_button", "原声语言", !preparing, Modifier.weight(1f)
                        ) { close ->
                            DropdownMenuItem(text = { Text("自动识别中英") },
                                onClick = { close(); onAutomatic() })
                            languages.forEach { language ->
                                DropdownMenuItem(text = { Text(interpreterLanguageName(language)) },
                                    onClick = { close(); onSpokenLanguage(language) })
                            }
                        }
                        IconButton(
                            onClick = onSwap, enabled = !preparing,
                            modifier = Modifier.testTag("swap_languages_button")
                        ) {
                            Icon(Icons.Default.SwapHoriz, contentDescription = if (automatic) "交换方向并切为手动" else "交换方向")
                        }
                        HomeChoice(targetLabel, "target_language_button", "译文语言", !preparing, Modifier.weight(1f)) { close ->
                            languages.forEach { language ->
                                DropdownMenuItem(text = { Text(interpreterLanguageName(language)) },
                                    onClick = { close(); onTranslatedLanguage(language) })
                            }
                        }
                    }
                    if (showMediaSource) {
                        Text("媒体声音", Modifier.fillMaxWidth().padding(bottom = 3.dp).testTag("media_source_status"),
                            style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                StartCaptionsButton(true, onStart)
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun HomeChoice(
    label: String,
    tag: String,
    purpose: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    options: @Composable ColumnScope.(() -> Unit) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        TextButton(
            onClick = { expanded = true },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag)
                .semantics { contentDescription = "$purpose：$label" },
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
        ) {
            Text(label, Modifier.weight(1f, fill = false), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
            Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded && enabled, onDismissRequest = { expanded = false }) {
            options { expanded = false }
        }
    }
}

private fun interpreterLanguageName(language: SupportedLanguage): String = when (language.code) {
    "en" -> "英语"
    "zh" -> "中文"
    "af" -> "南非荷兰语"
    else -> language.displayName
}

@Composable
internal fun StartCaptionsButton(enabled: Boolean, onStart: () -> Unit) {
    Button(
        onClick = onStart,
        enabled = enabled,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("start_capture_button")
    ) {
        Icon(Icons.Default.PlayArrow, contentDescription = null)
        Spacer(Modifier.width(6.dp))
        Text("开始翻译", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}
