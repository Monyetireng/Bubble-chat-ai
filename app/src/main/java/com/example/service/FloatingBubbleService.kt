package com.example.service

import android.Manifest
import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.MainActivity
import com.example.R
import com.example.ai.GeminiAgentEngine
import com.example.data.ChatHistoryRepository
import com.example.data.ChatSender
import com.example.data.ChatStateHolder
import com.example.speech.ContinuousSpeechController
import com.example.ui.theme.ScreenBubbleAITheme
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class FloatingBubbleService : Service(), LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedStateRegistryController.savedStateRegistry

    private lateinit var windowManager: WindowManager
    private lateinit var speechController: ContinuousSpeechController
    private val chatRepository by lazy { ChatHistoryRepository(applicationContext) }
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var overlayView: ComposeView? = null
    private var windowLayoutParams: WindowManager.LayoutParams? = null
    private var edgeSnapAnimator: ValueAnimator? = null

    private var isExpandedState by mutableStateOf(false)
    private var isGesturePassThroughState by mutableStateOf(false)
    private var savedFlagsBeforePassThrough: Int = 0

    private var dragStartWindowX = 0
    private var dragStartWindowY = 0
    private var bubbleSavedX = 24
    private var bubbleSavedY = 260

    override fun onCreate() {
        super.onCreate()
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        speechController = ContinuousSpeechController(
            context = this,
            onPartialResult = { partial -> ChatStateHolder.setPartialSpeech(partial) },
            onFinalResult = { finalText -> handleUserCommand(finalText) },
            onListeningStateChanged = { listening -> ChatStateHolder.setListening(listening) },
            onErrorNote = { note -> ChatStateHolder.setSpeechStatusNote(note) },
        )

        createNotificationChannel()
        startForegroundCompat()

        setupOverlayWindow()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        ChatStateHolder.setOverlayRunning(true)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_OVERLAY -> {
                closeOverlayService()
                return START_NOT_STICKY
            }

            ACTION_SUBMIT_PROMPT -> {
                val prompt = intent.getStringExtra(EXTRA_PROMPT).orEmpty()
                if (prompt.isNotBlank()) {
                    if (!isExpandedState) expandOverlay()
                    handleUserCommand(prompt)
                }
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        ChatStateHolder.setOverlayRunning(false)
        ChatStateHolder.setListening(false)
        ChatStateHolder.setProcessingAi(false)
        edgeSnapAnimator?.cancel()
        speechController.destroy()
        serviceScope.cancel()

        overlayView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        overlayView = null

        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        store.clear()
        super.onDestroy()
    }

    private fun startForegroundCompat() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notification_channel_desc)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, FloatingBubbleService::class.java).apply { action = ACTION_STOP_OVERLAY },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .addAction(0, getString(R.string.action_stop_overlay), stopIntent)
            .build()
    }

    private fun setupOverlayWindow() {
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = bubbleSavedX
            y = bubbleSavedY
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        windowLayoutParams = params

        val composeView = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(this@FloatingBubbleService)
            setViewTreeViewModelStoreOwner(this@FloatingBubbleService)
            setViewTreeSavedStateRegistryOwner(this@FloatingBubbleService)
            setContent {
                val messages by ChatStateHolder.messages.collectAsStateWithLifecycle()
                val partialSpeech by ChatStateHolder.partialSpeechText.collectAsStateWithLifecycle()
                val isListening by ChatStateHolder.isListening.collectAsStateWithLifecycle()
                val isScreenVisionActive by ChatStateHolder.isScreenVisionActive.collectAsStateWithLifecycle()
                val isCursorActive by ChatStateHolder.isCursorActive.collectAsStateWithLifecycle()
                val isProcessingAi by ChatStateHolder.isProcessingAi.collectAsStateWithLifecycle()
                val isAccessibilityConnected by BubbleAccessibilityService.isConnected.collectAsStateWithLifecycle()
                val speechNote by ChatStateHolder.speechStatusNote.collectAsStateWithLifecycle()

                ScreenBubbleAITheme(darkTheme = true) {
                    FloatingOverlayContent(
                        isExpanded = isExpandedState,
                        isGesturePassThrough = isGesturePassThroughState,
                        messages = messages,
                        partialSpeechText = partialSpeech,
                        isListening = isListening,
                        isScreenVisionActive = isScreenVisionActive,
                        isCursorActive = isCursorActive,
                        isProcessingAi = isProcessingAi,
                        isAccessibilityConnected = isAccessibilityConnected,
                        speechStatusNote = speechNote,
                        onBubbleTap = { expandOverlay() },
                        onBubbleDragStart = {
                            edgeSnapAnimator?.cancel()
                            val p = windowLayoutParams ?: return@FloatingOverlayContent
                            dragStartWindowX = p.x
                            dragStartWindowY = p.y
                        },
                        onBubbleDragDelta = { dx, dy ->
                            val p = windowLayoutParams ?: return@FloatingOverlayContent
                            val metrics = resources.displayMetrics
                            val maxX = (metrics.widthPixels - dpToPx(66)).coerceAtLeast(0)
                            val maxY = (metrics.heightPixels - dpToPx(66)).coerceAtLeast(0)
                            p.x = (dragStartWindowX + dx.toInt()).coerceIn(0, maxX)
                            p.y = (dragStartWindowY + dy.toInt()).coerceIn(0, maxY)
                            bubbleSavedX = p.x
                            bubbleSavedY = p.y
                            updateWindowLayoutSafe()
                        },
                        onBubbleDragEnd = { snapBubbleToNearestEdge() },
                        onHeaderDragStart = {
                            val p = windowLayoutParams ?: return@FloatingOverlayContent
                            dragStartWindowX = p.x
                            dragStartWindowY = p.y
                        },
                        onHeaderDragDelta = { dx, dy ->
                            val p = windowLayoutParams ?: return@FloatingOverlayContent
                            val metrics = resources.displayMetrics
                            val maxX = (metrics.widthPixels - dpToPx(326)).coerceAtLeast(0)
                            val maxY = (metrics.heightPixels - dpToPx(260)).coerceAtLeast(0)
                            p.x = (dragStartWindowX + dx.toInt()).coerceIn(0, maxX)
                            p.y = (dragStartWindowY + dy.toInt()).coerceIn(0, maxY)
                            updateWindowLayoutSafe()
                        },
                        onMinimize = { collapseToBubble() },
                        onCloseService = { closeOverlayService() },
                        onToggleMic = { toggleMicrophone() },
                        onToggleVision = { toggleScreenVision() },
                        onSendCommand = { command -> handleUserCommand(command) },
                    )
                }
            }
        }

        overlayView = composeView
        windowManager.addView(composeView, params)
    }

    private fun expandOverlay() {
        val p = windowLayoutParams ?: return
        bubbleSavedX = p.x
        bubbleSavedY = p.y
        isExpandedState = true

        val metrics = resources.displayMetrics
        val panelWidthPx = dpToPx(326)
        p.x = ((metrics.widthPixels - panelWidthPx) / 2).coerceAtLeast(dpToPx(8))
        p.y = p.y.coerceIn(dpToPx(48), (metrics.heightPixels - dpToPx(430)).coerceAtLeast(dpToPx(48)))
        p.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        updateWindowLayoutSafe()
    }

    private fun collapseToBubble() {
        val p = windowLayoutParams ?: return
        isGesturePassThroughState = false
        isExpandedState = false
        p.x = bubbleSavedX
        p.y = bubbleSavedY
        p.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        updateWindowLayoutSafe()
        snapBubbleToNearestEdge()
    }

    private fun closeOverlayService() {
        ChatStateHolder.setOverlayRunning(false)
        ChatStateHolder.setListening(false)
        ChatStateHolder.setProcessingAi(false)
        edgeSnapAnimator?.cancel()
        runCatching { speechController.stop() }
        overlayView?.let { view ->
            runCatching { windowManager.removeViewImmediate(view) }
        }
        overlayView = null
        stopSelf()
    }

    private fun snapBubbleToNearestEdge() {
        val p = windowLayoutParams ?: return
        val metrics = resources.displayMetrics
        val bubbleWidthPx = dpToPx(66)
        val marginPx = dpToPx(10)
        val midScreen = metrics.widthPixels / 2
        val targetX = if (p.x + bubbleWidthPx / 2 < midScreen) {
            marginPx
        } else {
            (metrics.widthPixels - bubbleWidthPx - marginPx).coerceAtLeast(marginPx)
        }

        edgeSnapAnimator?.cancel()
        edgeSnapAnimator = ValueAnimator.ofInt(p.x, targetX).apply {
            duration = 220L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val currentX = anim.animatedValue as Int
                windowLayoutParams?.let { lp ->
                    lp.x = currentX
                    bubbleSavedX = currentX
                    updateWindowLayoutSafe()
                }
            }
            start()
        }
    }

    private fun toggleMicrophone() {
        if (ChatStateHolder.isListening.value) {
            speechController.stop()
            return
        }

        val hasMicPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasMicPermission) {
            ChatStateHolder.addMessage(
                ChatSender.SYSTEM,
                "Izin mikrofon belum aktif. Ketuk tombol Izin Mikrofon di aplikasi utama ScreenBubbleAI.",
            )
            return
        }

        speechController.start()
    }

    private fun toggleScreenVision() {
        if (ChatStateHolder.isScreenVisionActive.value) {
            ScreenCaptureService.stop(this)
            ChatStateHolder.addMessage(ChatSender.SYSTEM, "Mode Lihat Layar dimatikan.")
            return
        }

        val requestIntent = Intent(this, MainActivity::class.java).apply {
            action = MainActivity.ACTION_REQUEST_SCREEN_CAPTURE
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(requestIntent)
    }

    private fun handleUserCommand(rawCommand: String) {
        val commandText = rawCommand.trim()
        if (commandText.isEmpty()) return

        ChatStateHolder.addMessage(ChatSender.USER, commandText)

        if (ChatStateHolder.isProcessingAi.value) {
            ChatStateHolder.addMessage(ChatSender.SYSTEM, "Gemini sedang memproses perintah sebelumnya...")
            return
        }

        serviceScope.launch {
            if (Firebase.auth.currentUser != null) {
                chatRepository.addChatMessage(
                    sender = ChatSender.USER,
                    text = commandText,
                    source = "OVERLAY",
                )
            }
            ChatStateHolder.setProcessingAi(true)
            try {
                val metrics = resources.displayMetrics
                val result = GeminiAgentEngine.processUserTurn(
                    userInput = commandText,
                    screenWidth = metrics.widthPixels,
                    screenHeight = metrics.heightPixels,
                    isVisionActive = ChatStateHolder.isScreenVisionActive.value,
                    onBeforeGesture = { enableTouchPassThrough() },
                    onAfterGesture = { restoreTouchability() },
                    onActionExecuted = { badge -> ChatStateHolder.setLastActionLabel(badge) },
                )

                result.fold(
                    onSuccess = { turn ->
                        val combinedBadge = turn.executedActions.takeIf { it.isNotEmpty() }?.joinToString(" • ")
                        ChatStateHolder.addMessage(
                            sender = ChatSender.AI,
                            text = turn.replyText,
                            actionBadge = combinedBadge,
                        )
                        if (Firebase.auth.currentUser != null) {
                            chatRepository.addChatMessage(
                                sender = ChatSender.AI,
                                text = turn.replyText,
                                actionBadge = combinedBadge,
                                source = "OVERLAY",
                            )
                        }
                    },
                    onFailure = { error ->
                        val errText = error.message ?: "Gagal menghubungi Gemini AI."
                        ChatStateHolder.addMessage(
                            sender = ChatSender.SYSTEM,
                            text = errText,
                        )
                        if (Firebase.auth.currentUser != null) {
                            chatRepository.addChatMessage(
                                sender = ChatSender.SYSTEM,
                                text = errText,
                                source = "OVERLAY",
                            )
                        }
                    },
                )
            } finally {
                restoreTouchability()
                ChatStateHolder.setProcessingAi(false)
            }
        }
    }

    private suspend fun enableTouchPassThrough() {
        val p = windowLayoutParams ?: return
        if (isExpandedState && !isGesturePassThroughState) {
            savedFlagsBeforePassThrough = p.flags
            isGesturePassThroughState = true
            p.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            updateWindowLayoutSafe()
            delay(50L)
        }
    }

    private fun restoreTouchability() {
        val p = windowLayoutParams ?: return
        if (isGesturePassThroughState) {
            p.flags = if (savedFlagsBeforePassThrough != 0) {
                savedFlagsBeforePassThrough
            } else {
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            }
            isGesturePassThroughState = false
            updateWindowLayoutSafe()
        }
    }

    private fun updateWindowLayoutSafe() {
        val view = overlayView ?: return
        val p = windowLayoutParams ?: return
        if (view.isAttachedToWindow) {
            runCatching { windowManager.updateViewLayout(view, p) }
        }
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * resources.displayMetrics.density).toInt()
    }

    companion object {
        private const val CHANNEL_ID = "screen_bubble_overlay_channel"
        private const val NOTIFICATION_ID = 1042
        const val ACTION_STOP_OVERLAY = "com.example.ACTION_STOP_OVERLAY"
        const val ACTION_SUBMIT_PROMPT = "com.example.ACTION_SUBMIT_PROMPT"
        const val EXTRA_PROMPT = "extra_prompt"

        fun start(context: Context) {
            val intent = Intent(context, FloatingBubbleService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun submitPrompt(context: Context, prompt: String) {
            val intent = Intent(context, FloatingBubbleService::class.java).apply {
                action = ACTION_SUBMIT_PROMPT
                putExtra(EXTRA_PROMPT, prompt)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FloatingBubbleService::class.java))
        }
    }
}
