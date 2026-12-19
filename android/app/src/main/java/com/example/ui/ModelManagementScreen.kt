package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.asr.AsrModelConfig
import com.example.asr.ModelDownloadState
import com.example.asr.RecognitionMode
import com.example.translate.SupportedLanguage

@Composable
private fun modelScreenChinese() = LocalConfiguration.current.locales[0].language == "zh"

private fun modelCopy(zh: Boolean, en: String, cn: String) = if (zh) cn else en

private class DeleteRequest(val title: String, val message: String, val onConfirm: () -> Unit)

@Composable
fun ModelManagementScreen(
    viewModel: AudioTranslatorViewModel,
    modifier: Modifier = Modifier
) {
    val zh = modelScreenChinese()
    val downloadState by viewModel.asrDownloadState.collectAsStateWithLifecycle()
    val activeDownloadId by viewModel.activeAsrDownloadId.collectAsStateWithLifecycle()
    val selectedAsrModel by viewModel.selectedAsrModel.collectAsStateWithLifecycle()
    val readyModelIds by viewModel.readyModelIds.collectAsStateWithLifecycle()
    val mode by viewModel.recognitionMode.collectAsStateWithLifecycle()
    val chosenModelIds by viewModel.chosenAsrModelIds.collectAsStateWithLifecycle()
    val lastDownloadId by viewModel.lastAsrDownloadId.collectAsStateWithLifecycle()
    val availableStorageMb by viewModel.availableStorageMb.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val voskModels by viewModel.voskModelStore.models.collectAsStateWithLifecycle()
    val selectedVoskId by viewModel.voskModelStore.selectedId.collectAsStateWithLifecycle()
    val voskImporting by viewModel.voskModelStore.importing.collectAsStateWithLifecycle()
    val voskImportError by viewModel.voskModelStore.error.collectAsStateWithLifecycle()
    val voskZipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val fileName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            viewModel.importVoskModel(uri, fileName)
        }
    }
    val isCapturing by viewModel.isCapturing.collectAsStateWithLifecycle()

    val packLanguages = viewModel.targetAvailableLanguages
    val spokenLanguage by viewModel.sourceLanguage.collectAsStateWithLifecycle()
    var showOther by rememberSaveable { mutableStateOf(false) }
    val primaryIds = setOf("xasr_zh_en", selectedAsrModel.id) +
        if (spokenLanguage.code == "af") setOf("whisper_base") else emptySet()
    val shownModels = if (showOther) viewModel.availableAsrModels else viewModel.availableAsrModels.filter { it.id in primaryIds }
    val downloadedLanguages by viewModel.downloadedLanguages.collectAsStateWithLifecycle()
    val downloadingPacks by viewModel.downloadingPacks.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<DeleteRequest?>(null) }

    pendingDelete?.let { request ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(request.title) },
            text = { Text(request.message) },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    request.onConfirm()
                }) { Text(modelCopy(zh, "Delete", "删除"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text(modelCopy(zh, "Cancel", "取消")) } }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .testTag("model_management_screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(4.dp))
            StorageSummary(freeMb = availableStorageMb)
        }

        item {
            SectionHeader(
                icon = Icons.Default.Mic,
                title = modelCopy(zh, "Speech recognition", "语音识别模型"),
                subtitle = modelCopy(zh, "One recognizer at a time. Use Whisper Base for spoken Afrikaans.", "一次使用一个语音识别模型。中英选 X-ASR；听南非荷兰语时选 Whisper Base，再在首页手动选方向。")
            )
        }

        // Both kinds are listed; using a model of the other kind also switches the latency
        listOf(
            RecognitionMode.SPEED to modelCopy(zh, "Streaming speech recognition", "流式识别（边说边更新）"),
            RecognitionMode.ACCURACY to modelCopy(zh, "Phrase recognition (speed varies by phone)", "分段识别（速度取决于手机）")
        ).filter { (groupMode, _) -> shownModels.any { it.mode == groupMode } }.forEach { (groupMode, groupTitle) ->
        item(key = "group_${groupMode.name}") {
            Column(modifier = Modifier.padding(top = 6.dp, start = 4.dp)) {
                Text(
                    text = groupTitle + if (groupMode == mode) modelCopy(zh, "  ·  your latency", " · 当前识别方式") else "",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (groupMode == mode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (groupMode != mode) {
                    Text(
                        text = modelCopy(zh, "Using one of these also switches Preferred latency to ${latencyLabel(groupMode)}.", "启用下列模型会切换识别方式。"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        items(shownModels.filter { it.mode == groupMode }, key = { it.id }) { model ->
            val isDownloadingThis = activeDownloadId == model.id
            val isInstalled = model.id in readyModelIds
            val isChosenForItsLatency = chosenModelIds[model.mode] == model.id
            // A download error belongs to the model that was being downloaded
            val errorModelId = lastDownloadId ?: selectedAsrModel.id
            SpeechModelCard(
                model = model,
                isInUse = selectedVoskId == null && isInstalled && model.mode == mode && model.id == selectedAsrModel.id,
                pickedForOtherLatency = if (isInstalled && isChosenForItsLatency && model.mode != mode) latencyLabel(model.mode) else null,
                switchesLatencyTo = if (model.mode != mode) latencyLabel(model.mode) else null,
                isInstalled = isInstalled,
                downloadState = if (isDownloadingThis) downloadState else null,
                errorMessage = (downloadState as? ModelDownloadState.Error)?.errorMsg
                    ?.takeIf { model.id == errorModelId && !isDownloadingThis },
                isDownloadingThis = isDownloadingThis,
                anotherDownloadRunning = activeDownloadId != null && !isDownloadingThis,
                onSelect = {
                    viewModel.selectAsrModel(model)
                    android.widget.Toast.makeText(
                        context,
                        if (isCapturing) modelCopy(zh, "${model.name} · ${latencyLabel(model.mode)} will be used the next time you press Start", "下次开始时将启用 ${catalogTitle(model, zh)}")
                        else modelCopy(zh, "Now transcribing with ${model.name} · ${latencyLabel(model.mode)}", "已选用 ${catalogTitle(model, zh)}"),
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                },
                onDownload = { viewModel.downloadAsrModel(model) },
                onDelete = {
                    pendingDelete = DeleteRequest(
                        title = modelCopy(zh, "Delete ${model.name}?", "删除 ${catalogTitle(model, zh)}？"),
                        message = modelCopy(zh, "It is removed from this phone. To use it again you have to download it again.", "从此手机删除识别模型。再次使用时需要重新下载。")
                    ) { viewModel.deleteAsrModel(model) }
                }
            )
        }
        }

        item {
            TextButton(onClick = { showOther = !showOther }, modifier = Modifier.testTag("other_asr_options")) {
                Text(if (showOther) modelCopy(zh, "Hide other speech models", "收起其他识别模型")
                    else modelCopy(zh, "Other speech models", "其他识别模型"))
            }
        }
        if (showOther) item {
            VoskModelsCard(voskModels, selectedVoskId, voskImporting, voskImportError,
                onImport = { voskZipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
                onSelect = { viewModel.selectVoskModel(it) },
                onDelete = { id ->
                    val name = voskModels.firstOrNull { it.id == id }?.name ?: modelCopy(zh, "this Vosk model", "这个 Vosk 模型")
                    pendingDelete = DeleteRequest(
                        title = modelCopy(zh, "Delete $name?", "删除 $name？"),
                        message = modelCopy(zh, "LiveSub can't download it again. To use it later, import its ZIP file again.", "从此手机删除。再次使用时需要重新导入 ZIP 文件。")
                    ) { viewModel.deleteVoskModel(id) }
                })
        }
        item {
            SectionHeader(
                icon = Icons.Default.Translate,
                title = modelCopy(zh, "Translation packs", "翻译语言包"),
                subtitle = modelCopy(zh, "Google ML Kit, about 30 MB each. Download the language you listen to and the one you read.", "英语已内置。中文、南非荷兰语需各下载一次；每个约 30 MB。")
            )
        }

        items(packLanguages, key = { it.code }) { lang ->
            LanguagePackRow(
                language = lang,
                isDownloaded = lang.code == "en" || lang.code in downloadedLanguages,
                downloadProgress = downloadingPacks[lang.code],
                onDownload = { viewModel.downloadSingleLanguagePack(lang.code) },
                onDelete = {
                    pendingDelete = DeleteRequest(
                        title = modelCopy(zh, "Delete the ${lang.displayName} pack?", "删除${packLanguageName(lang.code, zh)}翻译包？"),
                        message = modelCopy(zh, "Lines in this language can't be translated until you download it again (about 30 MB).", "删除后暂时无法翻译该语言，重新下载即可恢复。")
                    ) { viewModel.deleteLanguageModel(lang.code) }
                }
            )
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
}

/**
 * modelCopy(zh, "Preferred latency", "识别方式"): how soon subtitles appear. Instant uses a streaming model (words appear
 * while spoken); about 1 second uses a whole-phrase model (text appears when the speaker pauses,
 * with punctuation and far fewer mistakes). Shows the model used for the chosen latency.
 */
@Composable
fun LatencyPreference(
    mode: RecognitionMode,
    modelName: String,
    isModelInstalled: Boolean,
    onSelect: (RecognitionMode) -> Unit,
    onOpenModels: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val zh = modelScreenChinese()
    Column(modifier = modifier.fillMaxWidth()) {
        Text(modelCopy(zh, "Preferred latency", "识别方式"), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        Spacer(modifier = Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(
                RecognitionMode.SPEED to "流式识别",
                RecognitionMode.ACCURACY to "分段识别"
            ).forEach { (option, label) ->
                androidx.compose.material3.FilterChip(
                    selected = mode == option,
                    onClick = { onSelect(option) },
                    label = { Text(label) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("latency_${option.name.lowercase()}")
                )
            }
        }
        Text(
            text = if (mode == RecognitionMode.SPEED) {
                modelCopy(zh, "Words appear while they are spoken. Quickest, but mishears more.", "说话时同步更新，速度快，偶尔会听错。")
            } else {
                modelCopy(zh, "Text appears sentence by sentence, usually within a few seconds, with punctuation and far fewer mistakes.", "按片段识别，通常几秒更新，速度取决于手机。")
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp)
        )
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
            Icon(
                imageVector = if (isModelInstalled) Icons.Default.CheckCircle else Icons.Default.CloudDownload,
                contentDescription = null,
                tint = if (isModelInstalled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (isModelInstalled) modelCopy(zh, "Model: $modelName", "识别模型：$modelName") else modelCopy(zh, "Model: $modelName (not downloaded)", "识别模型：$modelName（未下载）"),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f)
            )
            if (!isModelInstalled && onOpenModels != null) {
                androidx.compose.material3.TextButton(onClick = onOpenModels) { Text(modelCopy(zh, "Get it", "去下载")) }
            }
        }
    }
}

@Composable
private fun VoskModelsCard(models: List<com.example.asr.VoskLocalModel>, selectedId: String?, isImporting: Boolean, errorMessage: String?, onImport: () -> Unit, onSelect: (String?) -> Unit, onDelete: (String) -> Unit) {
    val zh = modelScreenChinese()
    Card(modifier = Modifier.fillMaxWidth().testTag("vosk_models_card"), shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(modelCopy(zh, "Vosk models", "本地 Vosk 模型"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(modelCopy(zh, "Import a downloaded ZIP model from your device. Runs fully offline.", "从手机选择 Vosk ZIP 文件。导入后可离线识别。"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(10.dp))
            if (models.isEmpty()) Text(modelCopy(zh, "No local Vosk models imported yet.", "还未导入 Vosk 模型。"), style = MaterialTheme.typography.bodyMedium)
            models.forEach { model ->
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(model.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        Text(if (selectedId == model.id) modelCopy(zh, "In use", "使用中") else modelCopy(zh, "Imported locally", "已导入"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    if (selectedId != model.id) OutlinedButton(onClick = { onSelect(model.id) }) { Text(modelCopy(zh, "Use", "启用")) }
                    IconButton(onClick = { onDelete(model.id) }) { Icon(Icons.Default.DeleteOutline, contentDescription = modelCopy(zh, "Delete Vosk model", "删除 Vosk 模型"), tint = MaterialTheme.colorScheme.error) }
                }
            }
            if (selectedId != null) OutlinedButton(onClick = { onSelect(null) }, modifier = Modifier.fillMaxWidth()) { Text(modelCopy(zh, "Switch back to Sherpa-ONNX models", "切回内置识别模型")) }
            Button(onClick = onImport, enabled = !isImporting, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                if (isImporting) { CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(modifier = Modifier.width(8.dp)); Text(modelCopy(zh, "Importing ZIP…", "正在导入…")) } else Text(modelCopy(zh, "Import Vosk ZIP model", "导入 Vosk ZIP 模型"))
            }
            if (errorMessage != null) Text(modelCopy(zh, errorMessage, "未能导入 Vosk 模型。请确认 ZIP 文件完整后重试。"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
        }
    }
}
@Composable
private fun StorageSummary(freeMb: Long) {
    val zh = modelScreenChinese()
    val low = freeMb in 1 until 500
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("storage_overview_card")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Storage,
                contentDescription = null,
                tint = if (low) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = if (freeMb > 0) modelCopy(zh, "${formatMb(freeMb)} free on this device", "手机剩余 ${formatMb(freeMb)}") else modelCopy(zh, "Checking free space…", "正在检查剩余空间…"),
                style = MaterialTheme.typography.bodyMedium,
                color = if (low) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun SectionHeader(icon: ImageVector, title: String, subtitle: String) {
    Column(modifier = Modifier.padding(top = 12.dp, bottom = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp, start = 28.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpeechModelCard(
    model: AsrModelConfig,
    // The model transcribing right now
    isInUse: Boolean,
    // Latency name when this is the model kept for the other latency, else null
    pickedForOtherLatency: String?,
    // Latency name when using this model also switches the latency, else null
    switchesLatencyTo: String?,
    isInstalled: Boolean,
    downloadState: ModelDownloadState?,
    errorMessage: String?,
    isDownloadingThis: Boolean,
    anotherDownloadRunning: Boolean,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit
) {
    val zh = modelScreenChinese()
    val isActive = isInUse
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("asr_card_${model.id}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(
            width = if (isActive) 1.5.dp else 1.dp,
            color = if (isActive) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LanguageBadge(text = if (model.isMultilingual) modelCopy(zh, "ALL", "多语") else model.languageCode.uppercase())
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = catalogTitle(model, zh),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        if (isActive) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Pill(text = modelCopy(zh, "In use", "使用中"), container = MaterialTheme.colorScheme.primary, content = MaterialTheme.colorScheme.onPrimary)
                        } else if (pickedForOtherLatency != null) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Pill(
                                text = modelCopy(zh, "Kept for $pickedForOtherLatency", "另一种识别方式已选用"),
                                container = MaterialTheme.colorScheme.secondaryContainer,
                                content = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                    Text(
                        text = model.languages.joinToString(" · ") { catalogLanguage(it, zh) },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Text(
                text = catalogDescription(model, zh),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(top = 8.dp)
            ) {
                InfoChip(modelCopy(zh, "Download ${formatMb(model.totalSizeBytes / (1024L * 1024L))}", "下载 ${formatMb(model.totalSizeBytes / (1024L * 1024L))}"))
                InfoChip(modelCopy(zh, "~${model.memoryMb} MB memory", "约 ${model.memoryMb} MB 内存"))
                if (model.hasPunctuation) InfoChip(modelCopy(zh, "Punctuation", "带标点"))
                if (model.license != "Apache-2.0") InfoChip(model.license)
            }

            // Status and actions
            when {
                isDownloadingThis && downloadState is ModelDownloadState.Downloading -> {
                    ProgressBlock(
                        progress = downloadState.progress,
                        left = "${downloadState.bytesDownloaded / (1024 * 1024)} of ${downloadState.totalBytes / (1024 * 1024)} MB",
                        right = "${(downloadState.progress * 100).toInt()}%"
                    )
                }
                isDownloadingThis && downloadState is ModelDownloadState.Extracting -> {
                    ProgressBlock(
                        progress = downloadState.progress,
                        left = modelCopy(zh, "Unpacking… big models can take a few minutes", "正在解压，大模型可能需要几分钟"),
                        right = "${(downloadState.progress * 100).toInt()}%"
                    )
                }
                isInstalled -> Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isActive) modelCopy(zh, "Installed · transcribing with this model", "已安装 · 使用中") else modelCopy(zh, "Installed", "已安装"),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("delete_asr_${model.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = modelCopy(zh, "Delete ${model.name} model", "删除 ${catalogTitle(model, zh)}"),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    if (!isActive) {
                        OutlinedButton(
                            onClick = onSelect,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("select_asr_${model.id}")
                        ) {
                            Text(
                                if (switchesLatencyTo != null) modelCopy(zh, "Use this model (switches to $switchesLatencyTo)", "启用此模型并切换识别方式")
                                else modelCopy(zh, "Use this model", "启用此模型")
                            )
                        }
                    }
                }
                else -> {
                    Button(
                        onClick = onDownload,
                        enabled = !anotherDownloadRunning,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .testTag("download_asr_${model.id}"),
                        contentPadding = ButtonDefaults.ButtonWithIconContentPadding
                    ) {
                        Icon(
                            imageVector = Icons.Default.CloudDownload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (anotherDownloadRunning) modelCopy(zh, "Another download is running", "正在下载另一个模型") else modelCopy(zh, "Not downloaded · Download", "未下载 · 下载"))
                    }
                }
            }

            if (errorMessage != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = modelCopy(zh, errorMessage, "模型下载或安装未完成，请重试。"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }
    }
}

@Composable
private fun LanguagePackRow(
    language: SupportedLanguage,
    isDownloaded: Boolean,
    downloadProgress: Int?,
    onDownload: () -> Unit,
    onDelete: () -> Unit
) {
    val zh = modelScreenChinese()
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("lang_pack_${language.code}")
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = language.flagEmoji, fontSize = 22.sp)
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = packLanguageName(language.code, zh),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                when {
                    language.code == "en" -> Text(modelCopy(zh, "Built in", "内置"), style = MaterialTheme.typography.labelLarge)
                    downloadProgress != null -> CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp
                    )
                    isDownloaded -> {
                        Text(
                            text = modelCopy(zh, "Installed", "已安装"),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("delete_lang_${language.code}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = modelCopy(zh, "Delete ${language.displayName} pack", "删除${packLanguageName(language.code, zh)}翻译包"),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    else -> OutlinedButton(
                        onClick = onDownload,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("download_lang_${language.code}")
                    ) { Text(modelCopy(zh, "Not downloaded · Download", "未下载 · 下载")) }
                }
            }
            if (downloadProgress != null) {
                LinearProgressIndicator(
                    progress = { (downloadProgress / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 2.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                )
            }
        }
    }
}

@Composable
private fun LanguageBadge(text: String) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun Pill(text: String, container: Color, content: Color) {
    Surface(shape = RoundedCornerShape(50), color = container) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = content,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun InfoChip(text: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun ProgressBlock(progress: Float?, left: String, right: String) {
    Column(modifier = Modifier.padding(top = 10.dp)) {
        if (progress != null) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(left, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(right, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        }
    }
}

private fun formatMb(mb: Long): String =
    if (mb >= 1024) String.format(java.util.Locale.US, "%.1f GB", mb / 1024f) else "$mb MB"
