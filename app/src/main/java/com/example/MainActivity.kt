package com.example

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ai.configureAppCheck
import com.example.data.ChatStateHolder
import com.example.service.FloatingBubbleService
import com.example.service.ScreenCaptureService
import com.example.ui.MainScreen
import com.example.ui.theme.ScreenBubbleAITheme
import com.example.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private lateinit var screenCaptureLauncher: ActivityResultLauncher<Intent>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before UI, ViewModels, or AI calls
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        screenCaptureLauncher = registerForActivityResult(
            ActivityResultContracts.StartActivityForResult(),
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                ScreenCaptureService.start(this, result.resultCode, result.data!!)
                viewModel.setStatusNotice("Mode Lihat Layar (Vision) aktif!")
            } else {
                viewModel.setStatusNotice("Izin perekaman layar dibatalkan.")
            }
        }

        handleIncomingIntent(intent)

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val isOverlayRunning by viewModel.isOverlayRunning.collectAsStateWithLifecycle()
            val isScreenVisionActive by viewModel.isScreenVisionActive.collectAsStateWithLifecycle()
            val isCursorActive by viewModel.isCursorActive.collectAsStateWithLifecycle()
            val isListening by viewModel.isListening.collectAsStateWithLifecycle()
            val isProcessingAi by viewModel.isProcessingAi.collectAsStateWithLifecycle()
            val isAccessibilityConnected by viewModel.isAccessibilityConnected.collectAsStateWithLifecycle()
            val chatMessages by viewModel.chatMessages.collectAsStateWithLifecycle()

            val micPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
            ) {
                viewModel.refreshSystemStates()
            }

            val notificationPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
            ) {
                startOverlayIfPermitted()
            }

            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        viewModel.refreshSystemStates()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            LaunchedEffect(Unit) {
                if (intent?.action == ACTION_REQUEST_SCREEN_CAPTURE) {
                    requestScreenCapturePermission()
                }
            }

            ScreenBubbleAITheme {
                MainScreen(
                    uiState = uiState,
                    isOverlayRunning = isOverlayRunning,
                    isScreenVisionActive = isScreenVisionActive,
                    isCursorActive = isCursorActive,
                    isListening = isListening,
                    isProcessingAi = isProcessingAi,
                    isAccessibilityConnected = isAccessibilityConnected,
                    chatMessages = chatMessages,
                    onOpenOverlayPermission = { openOverlayPermissionSettings() },
                    onOpenAccessibilitySettings = { openAccessibilitySettings() },
                    onToggleScreenVision = {
                        if (ChatStateHolder.isScreenVisionActive.value) {
                            ScreenCaptureService.stop(this)
                        } else {
                            requestScreenCapturePermission()
                        }
                    },
                    onRequestMicPermission = {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    onToggleFloatingBubble = {
                        if (isOverlayRunning) {
                            FloatingBubbleService.stop(this)
                        } else if (!Settings.canDrawOverlays(this)) {
                            openOverlayPermissionSettings()
                        } else if (
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(
                                this,
                                Manifest.permission.POST_NOTIFICATIONS,
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            startOverlayIfPermitted()
                        }
                    },
                    onSendPrompt = { prompt -> viewModel.sendPromptToGemini(prompt) },
                    onClearChat = viewModel::clearChatHistory,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
        if (intent.action == ACTION_REQUEST_SCREEN_CAPTURE) {
            requestScreenCapturePermission()
        }
    }

    private fun handleIncomingIntent(incoming: Intent?) {
        if (incoming?.action == Intent.ACTION_SEND && incoming.type == "text/plain") {
            val sharedText = incoming.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            val subject = incoming.getStringExtra(Intent.EXTRA_SUBJECT)
            if (sharedText.isNotBlank()) {
                if (Settings.canDrawOverlays(this)) {
                    FloatingBubbleService.start(this)
                }
                viewModel.handleSharedText(sharedText, subject)
                incoming.action = null
            }
        }
    }

    private fun requestScreenCapturePermission() {
        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenCaptureLauncher.launch(projectionManager.createScreenCaptureIntent())
    }

    private fun startOverlayIfPermitted() {
        if (Settings.canDrawOverlays(this)) {
            FloatingBubbleService.start(this)
        } else {
            openOverlayPermissionSettings()
        }
    }

    private fun openOverlayPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName"),
        )
        startActivity(intent)
    }

    private fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        startActivity(intent)
    }

    companion object {
        const val ACTION_REQUEST_SCREEN_CAPTURE = "com.example.ACTION_REQUEST_SCREEN_CAPTURE"
    }
}
