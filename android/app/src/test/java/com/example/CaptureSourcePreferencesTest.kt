package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.CaptureSourcePreferences
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CaptureSourcePreferencesTest {
    @Test fun defaultsToMicThenPersistsExplicitChangesAcrossInstances() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("interpreter_input_preferences", Context.MODE_PRIVATE).edit().clear().commit()
        assertTrue(CaptureSourcePreferences(context).isMic())
        CaptureSourcePreferences(context).selectMicrophone(false)
        assertFalse(CaptureSourcePreferences(context).isMic())
        CaptureSourcePreferences(context).selectMicrophone(true)
        assertTrue(CaptureSourcePreferences(context).isMic())
    }
}
