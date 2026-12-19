package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.ui.semantics.Role
import com.example.data.ExportCaptionTrack
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.TranscriptEntity
import com.example.ui.AudioTranslatorViewModel
import com.example.ui.FocusCaptionPair
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryBottomSheet(viewModel: AudioTranslatorViewModel, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val settings by viewModel.appSettings.collectAsStateWithLifecycle()
    val sessions by viewModel.historySessions.collectAsStateWithLifecycle(emptyList())
    val legacy by viewModel.legacyCaptions.collectAsStateWithLifecycle(emptyList())
    val date = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var showLegacy by rememberSaveable { mutableStateOf(false) }
    var deleteSession by remember { mutableStateOf<String?>(null) }
    var deleteLine by remember { mutableStateOf<Long?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var showExport by rememberSaveable { mutableStateOf(false) }
    var exportTrack by rememberSaveable { mutableStateOf(ExportCaptionTrack.BILINGUAL) }
    var pendingExportId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingExportTrack by rememberSaveable { mutableStateOf(ExportCaptionTrack.BILINGUAL) }
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-subrip")) { uri ->
        val session = pendingExportId
        val track = pendingExportTrack
        pendingExportId = null
        if (uri != null && session != null) viewModel.exportSessionSrt(session, track, uri)
    }
    val details = selected
    val isDetail = details != null || showLegacy
    val title = when {
        details != null -> "本次翻译"
        showLegacy -> "旧版历史"
        else -> "翻译历史"
    }
    val back = { if (isDetail) { selected = null; showLegacy = false } else onDismiss() }

    if (showExport && details != null) {
        AlertDialog(
            onDismissRequest = { showExport = false },
            title = { Text("导出字幕（SRT）") },
            text = {
                Column(Modifier.selectableGroup()) {
                    Text("按说话先后导出目前已保存的字幕，时间为估算。刚停止的话，可等最后几句保存后再导出。")
                    for ((track, label) in listOf(ExportCaptionTrack.BILINGUAL to "双语",
                        ExportCaptionTrack.ORIGINAL to "原文", ExportCaptionTrack.TRANSLATION to "译文")) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(selected = exportTrack == track, onClick = { exportTrack = track }, role = Role.RadioButton),
                            verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = exportTrack == track, onClick = null)
                            Text(label, Modifier.padding(start = 8.dp))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingExportId = details
                    pendingExportTrack = exportTrack
                    showExport = false
                    try {
                        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT)
                            .format(Date(sessions.firstOrNull { it.id == details }?.startedAt ?: System.currentTimeMillis()))
                        picker.launch("同声传译-$stamp.srt")
                    } catch (_: RuntimeException) {
                        pendingExportId = null
                        Toast.makeText(context, "无法打开文件保存窗口。", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("选择保存位置") }
            },
            dismissButton = { TextButton(onClick = { showExport = false }) { Text("取消") } }
        )
    }

    if (confirmClear || deleteSession != null || deleteLine != null) {
        fun clearDialog() { confirmClear = false; deleteSession = null; deleteLine = null }
        AlertDialog(
            onDismissRequest = { clearDialog() },
            title = { Text(if (confirmClear) "清空翻译历史？" else if (deleteLine != null) "删除这条记录？" else "删除这次翻译？") },
            text = { Text("此操作无法撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    when {
                        confirmClear -> viewModel.clearHistory()
                        deleteSession != null -> {
                            viewModel.deleteHistorySession(deleteSession!!)
                            if (deleteSession == selected) selected = null
                        }
                        deleteLine != null -> viewModel.deleteHistoryItem(deleteLine!!)
                    }
                    clearDialog()
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { clearDialog() }) { Text("取消") } }
        )
    }

    ModalBottomSheet(
        onDismissRequest = back,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = modifier.testTag("history_bottom_sheet")
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f).padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                if (isDetail) TextButton(onClick = back) { Text("返回") }
                Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (!isDetail && (sessions.isNotEmpty() || legacy.isNotEmpty())) {
                    TextButton(onClick = { confirmClear = true }) { Text("清空") }
                } else if (details != null) {
                    TextButton(
                        onClick = { exportTrack = ExportCaptionTrack.BILINGUAL; showExport = true },
                        enabled = pendingExportId == null && sessions.any { it.id == details && it.captionCount > 0 },
                        modifier = Modifier.testTag("history_export_srt")
                    ) { Text("导出") }
                    IconButton(onClick = { deleteSession = details }) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "删除本次翻译")
                    }
                }
            }
            when {
                details != null -> {
                    val rows by remember(details) { viewModel.historyDetail(details) }.collectAsStateWithLifecycle(emptyList())
                    SessionLines(rows, settings.fontSizeSp)
                }
                showLegacy -> {
                    Text("旧版本没有记录场次，以下逐条保留，不猜测归属。", style = MaterialTheme.typography.bodySmall)
                    SessionLines(legacy.asReversed(), settings.fontSizeSp, onDelete = { deleteLine = it })
                }
                sessions.isEmpty() && legacy.isEmpty() -> Text("还没有保存的翻译。", Modifier.padding(vertical = 24.dp))
                else -> LazyColumn(
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.testTag("history_session_list")
                ) {
                    items(sessions, key = { it.id }) { session ->
                        OutlinedCard(
                            onClick = { selected = session.id },
                            modifier = Modifier.fillMaxWidth().testTag("history_session_entry")
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text(date.format(Date(session.startedAt)), style = MaterialTheme.typography.titleMedium)
                                val seconds = session.endedAt?.let { ((it - session.startedAt).coerceAtLeast(0) / 1000) }
                                val duration = if (seconds == null) "" else " · ${seconds / 60} 分 ${seconds % 60} 秒"
                                Text("${session.captionCount} 条字幕$duration", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    if (legacy.isNotEmpty()) item(key = "__legacy__") {
                        TextButton(onClick = { showLegacy = true }) { Text("查看旧版逐条记录（${legacy.size}）") }
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionLines(rows: List<TranscriptEntity>, captionFontSizeSp: Float, onDelete: ((Long) -> Unit)? = null) {
    val context = LocalContext.current
    if (rows.isEmpty()) Text("这次没有保存到字幕。", Modifier.padding(vertical = 16.dp))
    else LazyColumn(
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth().testTag("history_session_lines")
    ) {
        items(rows, key = { it.id }) { line ->
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    FocusCaptionPair(line.originalText, line.translatedText, line.sourceLanguage, line.targetLanguage, captionFontSizeSp)
                    TextButton(onClick = {
                        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
                            ClipData.newPlainText("字幕", listOf(line.originalText, line.translatedText).filter(String::isNotBlank).joinToString("\n"))
                        )
                        Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                    }) { Text("复制") }
                }
                onDelete?.let { remove -> TextButton(onClick = { remove(line.id) }) { Text("删除") } }
            }
        }
    }
}
