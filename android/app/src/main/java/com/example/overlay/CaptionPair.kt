package com.example.overlay

data class CaptionRow(val text: String, val isTranslation: Boolean)

fun bilingualCaptionRows(
    original: String,
    translation: String,
    sourceCode: String,
    targetCode: String,
    showOriginal: Boolean = true
): List<CaptionRow> {
    val source = CaptionRow(original, false)
    val target = CaptionRow(translation, true)
    if (!showOriginal) return listOf(target).filter { it.text.isNotBlank() }
    if (sourceCode == targetCode && original == translation) return listOf(source).filter { it.text.isNotBlank() }
    val originalFirst = sourceCode.substringBefore('-') == "zh" && targetCode.substringBefore('-') != "zh"
    return (if (originalFirst) listOf(source, target) else listOf(target, source)).filter { it.text.isNotBlank() }
}
