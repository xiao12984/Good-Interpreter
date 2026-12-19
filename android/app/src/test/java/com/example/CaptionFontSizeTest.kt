package com.example

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import com.example.ui.captionStyle
import org.junit.Assert.assertEquals
import org.junit.Test

class CaptionFontSizeTest {
    private val translation = TextStyle(fontSize = 22.sp, lineHeight = 28.sp)
    private val original = TextStyle(fontSize = 14.sp, lineHeight = 20.sp)

    @Test fun defaultPreservesThePreviousLayout() {
        assertEquals(translation, captionStyle(translation, 18f))
        assertEquals(original, captionStyle(original, 18f))
    }

    @Test fun largestSettingScalesBothLinesAndTheirLineHeights() {
        for (style in listOf(translation, original)) {
            val scaled = captionStyle(style, 30f)
            assertEquals(style.fontSize.value * 30f / 18f, scaled.fontSize.value, 0.001f)
            assertEquals(style.lineHeight.value * 30f / 18f, scaled.lineHeight.value, 0.001f)
        }
    }

    @Test fun invalidSettingsFallBackOrStayWithinTheSliderRange() {
        assertEquals(translation, captionStyle(translation, Float.NaN))
        assertEquals(captionStyle(translation, 12f), captionStyle(translation, 0f))
        assertEquals(captionStyle(translation, 30f), captionStyle(translation, 100f))
    }
}
