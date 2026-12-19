package com.example.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import com.example.data.TranscriptEntity
import com.example.overlay.bilingualCaptionRows
import com.example.translate.TranslationResult
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first

@Composable
internal fun CaptionFocusScreen(
    listening: Boolean,
    rows: List<TranscriptEntity>,
    draft: TranslationResult?,
    notice: String?,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    captionFontSizeSp: Float = DEFAULT_CAPTION_FONT_SIZE_SP
) {
    val state = rememberLazyListState()
    // A final and its draft can briefly arrive on separate state streams. Share the item key
    // and remove its draft once the final is present, instead of showing both.
    val shownDraft = draft?.takeUnless { pending -> rows.any { it.id == pending.utteranceId } }
    var followTail by remember { mutableStateOf(true) }
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.drop(1).filter { !it }
            .collect { followTail = !state.canScrollForward }
    }
    Surface(modifier = modifier.fillMaxSize().testTag("caption_focus_screen")) {
        Column(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (listening) "正在听" else "正在连接…",
                    modifier = Modifier.weight(1f).testTag("capture_status"),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                TextButton(onClick = onStop, modifier = Modifier.testTag("focus_stop_button")) { Text("停止") }
            }
            if (notice != null) {
                Text(notice, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("capture_notice"),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (rows.isEmpty() && shownDraft == null) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text(if (listening) "等一句话，字幕会显示在这里" else "正在准备收音",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                    val gap = 14.dp
                    val lineHeight = captionStyle(MaterialTheme.typography.titleLarge, captionFontSizeSp).lineHeight
                    val line = with(LocalDensity.current) { lineHeight.toDp() }
                    // Keep the newest pair above the lower edge, even on a tall phone.
                    // Cap the gap in landscape or a small split-screen window.
                    val space = (line * 3f).coerceAtLeast(maxHeight * 0.15f).coerceAtMost(maxHeight * 0.26f)
                    val tailIndex = rows.size + if (shownDraft == null) 0 else 1
                    LaunchedEffect(rows.lastOrNull()?.id, shownDraft?.utteranceId, shownDraft?.originalText,
                        shownDraft?.translatedText, space) {
                        // Wait for new content to be measured, and avoid requesting a scroll on
                        // every draft update if the visible line-height hasn't actually changed.
                        if (!followTail) return@LaunchedEffect
                        snapshotFlow { state.layoutInfo.totalItemsCount }.first { it > tailIndex }
                        withFrameNanos { }
                        if (followTail && !state.isScrollInProgress && state.canScrollForward) state.scrollToItem(tailIndex)
                    }
                    LazyColumn(
                        state = state, modifier = Modifier.fillMaxSize().testTag("focus_caption_list"),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        items(rows, key = { it.id }) { row ->
                            FocusCaptionPair(row.originalText, row.translatedText, row.sourceLanguage, row.targetLanguage, captionFontSizeSp)
                        }
                        shownDraft?.let { current ->
                            item(key = current.utteranceId.takeIf { it > 0 } ?: "draft") {
                                FocusCaptionPair(current.originalText, current.translatedText.takeIf { current.status.isTranslation }.orEmpty(),
                                    current.sourceLangCode, current.targetLangCode, captionFontSizeSp)
                            }
                        }
                        item(key = "caption-tail") { Spacer(Modifier.height((space - gap).coerceAtLeast(1.dp))) }
                    }
                }
            }
        }
    }
}

internal const val DEFAULT_CAPTION_FONT_SIZE_SP = 18f
internal val CAPTION_FONT_SIZE_RANGE = 12f..30f

internal fun captionStyle(base: TextStyle, sizeSp: Float): TextStyle {
    val size = sizeSp.takeIf { it.isFinite() } ?: DEFAULT_CAPTION_FONT_SIZE_SP
    val scale = size.coerceIn(CAPTION_FONT_SIZE_RANGE) / DEFAULT_CAPTION_FONT_SIZE_SP
    return base.copy(fontSize = (base.fontSize.value * scale).sp, lineHeight = (base.lineHeight.value * scale).sp)
}

@Composable
internal fun FocusCaptionPair(
    original: String,
    translated: String,
    source: String,
    target: String,
    captionFontSizeSp: Float = DEFAULT_CAPTION_FONT_SIZE_SP
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        bilingualCaptionRows(original, translated, source, target).forEach { line ->
            Text(
                line.text,
                style = captionStyle(
                    if (line.isTranslation) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyMedium,
                    captionFontSizeSp
                ),
                fontWeight = if (line.isTranslation) FontWeight.SemiBold else FontWeight.Normal,
                color = if (line.isTranslation) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag(if (line.isTranslation) "translated_caption" else "original_caption")
            )
        }
    }
}
