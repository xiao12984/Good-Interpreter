package com.example.data

import android.content.Context

/** Earlier pilot versions did not persist the source. Absent preference means live microphone. */
internal class CaptureSourcePreferences(context: Context) {
    private val preferences = context.getSharedPreferences("interpreter_input_preferences", Context.MODE_PRIVATE)

    fun isMic(): Boolean = preferences.getBoolean("mic", true)

    fun selectMicrophone(microphone: Boolean) {
        preferences.edit().putBoolean("mic", microphone).apply()
    }
}
