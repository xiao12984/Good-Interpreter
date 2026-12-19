package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.example.ui.AudioTranslatorViewModel
import com.example.ui.MainScreen
import com.example.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {
    private val viewModel: AudioTranslatorViewModel by viewModels()
    private var pendingMicCapture = false
    private var pendingRecordAttempt: Long? = null
    private var pendingMediaAttempt: Long? = null

    private val mediaProjectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val attempt = pendingMediaAttempt
        pendingMediaAttempt = null
        val data = result.data
        if (viewModel.isStartAttemptCurrent(attempt)) {
            if (result.resultCode == Activity.RESULT_OK && data != null) viewModel.startInternalCapture(result.resultCode, data)
            else viewModel.cancelStarting("已取消媒体声音授权。")
        }
    }

    private val recordPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        val attempt = pendingRecordAttempt
        pendingRecordAttempt = null
        if (viewModel.isStartAttemptCurrent(attempt)) {
            if (allowed) startAuthorizedCapture()
            else viewModel.cancelStarting("需要安卓麦克风权限才能收音。")
        }
    }

    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (Settings.canDrawOverlays(this)) showFloatingSubtitles()
        else overlayFeedback("未开启悬浮显示。应用内字幕不受影响。")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingMicCapture = savedInstanceState?.getBoolean(STATE_PENDING_MIC_CAPTURE) ?: false
        pendingRecordAttempt = savedInstanceState?.getLong("record_attempt", 0L)?.takeIf { it != 0L }
        pendingMediaAttempt = savedInstanceState?.getLong("media_attempt", 0L)?.takeIf { it != 0L }
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                MainScreen(
                    viewModel = viewModel,
                    onRequestCapturePermission = ::startCaptureFromButton,
                    onRequestOverlayPermission = ::enableFloatingSubtitlesFromButton
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_PENDING_MIC_CAPTURE, pendingMicCapture)
        outState.putLong("record_attempt", pendingRecordAttempt ?: 0L)
        outState.putLong("media_attempt", pendingMediaAttempt ?: 0L)
    }

    private fun startCaptureFromButton(isMic: Boolean) {
        if (pendingRecordAttempt != null || pendingMediaAttempt != null) {
            viewModel.showAuthorizationPending()
            return
        }
        if (!viewModel.beginStarting()) return
        pendingMicCapture = isMic
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startAuthorizedCapture()
        } else {
            pendingRecordAttempt = viewModel.startAttemptId
            try {
                recordPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            } catch (_: RuntimeException) {
                pendingRecordAttempt = null
                viewModel.cancelStarting("无法打开麦克风授权。请回到应用后重试。")
            }
        }
    }

    private fun startAuthorizedCapture() {
        if (pendingMicCapture) {
            viewModel.startMicCapture()
        } else {
            try {
                val manager = getSystemService(MediaProjectionManager::class.java)
                if (manager == null) viewModel.cancelStarting("这台手机无法采集媒体声音。")
                else {
                    pendingMediaAttempt = viewModel.startAttemptId
                    mediaProjectionLauncher.launch(manager.createScreenCaptureIntent())
                }
            } catch (_: Exception) {
                pendingMediaAttempt = null
                viewModel.cancelStarting("无法打开媒体声音授权。请试试现场声音。")
            }
        }
    }

    // Only this direct Settings gesture can ask for the optional overlay permission.
    private fun enableFloatingSubtitlesFromButton() {
        if (Settings.canDrawOverlays(this)) {
            showFloatingSubtitles()
            return
        }
        try {
            overlayPermissionLauncher.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            overlayFeedback("无法打开悬浮显示设置。应用内字幕不受影响。")
        }
    }

    private fun showFloatingSubtitles() {
        try {
            viewModel.startFloatingOverlay()
        } catch (_: Exception) {
            overlayFeedback("无法打开悬浮字幕。应用内字幕不受影响。")
        }
    }

    private fun overlayFeedback(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private companion object { const val STATE_PENDING_MIC_CAPTURE = "pending_mic_capture" }
}
