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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ai.GeminiAgentEngine
import com.example.ai.configureAppCheck
import com.example.auth.AuthScreen
import com.example.auth.authStateFlow
import com.example.auth.signOut
import com.example.data.ChatHistoryRepository
import com.example.data.ChatStateHolder
import com.example.service.FloatingBubbleService
import com.example.service.ScreenCaptureService
import com.example.ui.MainScreen
import com.example.ui.theme.ScreenBubbleAITheme
import com.example.viewmodel.ChatHistoryViewModel
import com.example.viewmodel.MainViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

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
            val currentUser by Firebase.auth.authStateFlow()
                .collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

            ScreenBubbleAITheme {
                val user = currentUser
                if (user == null) {
                    AuthScreen(
                        onAuthSuccess = {
                            // authStateFlow updates automatically from FirebaseAuth.AuthStateListener
                        },
                    )
                } else {
                    key(user.uid) {
                        AuthenticatedMainContent(
                            user = user,
                            viewModel = viewModel,
                            launchIntentAction = intent?.action,
                            onRequestScreenCapture = { requestScreenCapturePermission() },
                            onOpenOverlayPermission = { openOverlayPermissionSettings() },
                            onOpenAccessibilitySettings = { openAccessibilitySettings() },
                            onStartOverlayIfPermitted = { startOverlayIfPermitted() },
                        )
                    }
                }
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

@Composable
private fun AuthenticatedMainContent(
    user: FirebaseUser,
    viewModel: MainViewModel,
    launchIntentAction: String?,
    onRequestScreenCapture: () -> Unit,
    onOpenOverlayPermission: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onStartOverlayIfPermitted: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val chatHistoryViewModel: ChatHistoryViewModel = viewModel(
        key = user.uid,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                ChatHistoryViewModel(
                    repository = ChatHistoryRepository(db),
                    currentUserId = user.uid,
                )
            }
        },
    )

    LaunchedEffect(user.uid) {
        chatHistoryViewModel.syncUserProfile(user)
    }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isOverlayRunning by viewModel.isOverlayRunning.collectAsStateWithLifecycle()
    val isScreenVisionActive by viewModel.isScreenVisionActive.collectAsStateWithLifecycle()
    val isCursorActive by viewModel.isCursorActive.collectAsStateWithLifecycle()
    val isListening by viewModel.isListening.collectAsStateWithLifecycle()
    val isProcessingAi by viewModel.isProcessingAi.collectAsStateWithLifecycle()
    val isAccessibilityConnected by viewModel.isAccessibilityConnected.collectAsStateWithLifecycle()
    val chatMessages by viewModel.chatMessages.collectAsStateWithLifecycle()
    val userProfile by chatHistoryViewModel.userProfile.collectAsStateWithLifecycle()
    val cloudMessagesState by chatHistoryViewModel.chatMessagesState.collectAsStateWithLifecycle()

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        viewModel.refreshSystemStates()
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        onStartOverlayIfPermitted()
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

    LaunchedEffect(launchIntentAction) {
        if (launchIntentAction == MainActivity.ACTION_REQUEST_SCREEN_CAPTURE) {
            onRequestScreenCapture()
        }
    }

    MainScreen(
        uiState = uiState,
        userDisplayName = userProfile?.displayName ?: user.displayName.orEmpty(),
        userEmail = userProfile?.email ?: user.email.orEmpty(),
        isOverlayRunning = isOverlayRunning,
        isScreenVisionActive = isScreenVisionActive,
        isCursorActive = isCursorActive,
        isListening = isListening,
        isProcessingAi = isProcessingAi,
        isAccessibilityConnected = isAccessibilityConnected,
        chatMessages = chatMessages,
        cloudMessagesState = cloudMessagesState,
        onOpenOverlayPermission = onOpenOverlayPermission,
        onOpenAccessibilitySettings = onOpenAccessibilitySettings,
        onToggleScreenVision = {
            if (ChatStateHolder.isScreenVisionActive.value) {
                ScreenCaptureService.stop(context)
            } else {
                onRequestScreenCapture()
            }
        },
        onRequestMicPermission = {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        },
        onToggleFloatingBubble = {
            if (isOverlayRunning) {
                FloatingBubbleService.stop(context)
            } else if (!Settings.canDrawOverlays(context)) {
                onOpenOverlayPermission()
            } else if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                onStartOverlayIfPermitted()
            }
        },
        onSendPrompt = { prompt -> viewModel.sendPromptToGemini(prompt) },
        onClearChat = {
            chatHistoryViewModel.clearCloudHistory()
            viewModel.clearChatHistory()
        },
        onSignOut = {
            FloatingBubbleService.stop(context)
            ScreenCaptureService.stop(context)
            ChatStateHolder.clearMessages()
            GeminiAgentEngine.resetSession()
            signOut(credentialManager = credentialManager, scope = scope)
        },
    )
}
