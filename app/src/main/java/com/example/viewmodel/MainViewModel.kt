package com.example.viewmodel

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.GeminiAgentEngine
import com.example.data.ChatHistoryRepository
import com.example.data.ChatSender
import com.example.data.ChatStateHolder
import com.example.service.BubbleAccessibilityService
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MainUiState(
    val hasOverlayPermission: Boolean = false,
    val hasMicPermission: Boolean = false,
    val isAccessibilityEnabled: Boolean = false,
    val sharedYoutubeUrl: String? = null,
    val statusNotice: String? = null,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val chatRepository by lazy { ChatHistoryRepository(application) }

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    val isOverlayRunning = ChatStateHolder.isOverlayRunning
    val isScreenVisionActive = ChatStateHolder.isScreenVisionActive
    val isCursorActive = ChatStateHolder.isCursorActive
    val isListening = ChatStateHolder.isListening
    val isProcessingAi = ChatStateHolder.isProcessingAi
    val isAccessibilityConnected = BubbleAccessibilityService.isConnected
    val chatMessages = ChatStateHolder.messages

    init {
        refreshSystemStates()
    }

    fun refreshSystemStates() {
        val app = getApplication<Application>()
        val overlayGranted = Settings.canDrawOverlays(app)
        val micGranted = ContextCompat.checkSelfPermission(
            app,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        val accessibilityOn =
            BubbleAccessibilityService.isConnected.value || isAccessibilityEnabledInSettings(app)

        _uiState.update {
            it.copy(
                hasOverlayPermission = overlayGranted,
                hasMicPermission = micGranted,
                isAccessibilityEnabled = accessibilityOn,
            )
        }
    }

    fun setStatusNotice(message: String?) {
        _uiState.update { it.copy(statusNotice = message) }
    }

    fun handleSharedText(sharedText: String, subject: String? = null) {
        val cleanText = sharedText.trim()
        if (cleanText.isEmpty()) return

        _uiState.update {
            it.copy(
                sharedYoutubeUrl = cleanText,
                statusNotice = "Tautan dibagikan diterima, mengirim ke Gemini...",
            )
        }

        val prompt = buildString {
            append("Pengguna baru saja membagikan konten/tautan ini ke ScreenBubbleAI:\n")
            if (!subject.isNullOrBlank()) {
                append("Judul/Subjek: $subject\n")
            }
            append("Tautan/Teks: $cleanText\n\n")
            append("Tolong analisis, jelaskan konteksnya, atau rangkum video YouTube ini secara ringkas dan menarik.")
        }

        sendPromptToGemini(
            prompt = prompt,
            displayUserMessage = "Bagikan: $cleanText",
            source = "SHARE",
        )
    }

    fun sendPromptToGemini(
        prompt: String,
        displayUserMessage: String = prompt,
        source: String = "APP",
    ) {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isEmpty()) return

        ChatStateHolder.addMessage(ChatSender.USER, displayUserMessage)

        viewModelScope.launch {
            if (Firebase.auth.currentUser != null) {
                chatRepository.addChatMessage(
                    sender = ChatSender.USER,
                    text = displayUserMessage,
                    source = source,
                )
            }
            ChatStateHolder.setProcessingAi(true)
            try {
                val metrics = getApplication<Application>().resources.displayMetrics
                val result = GeminiAgentEngine.processUserTurn(
                    userInput = cleanPrompt,
                    screenWidth = metrics.widthPixels,
                    screenHeight = metrics.heightPixels,
                    isVisionActive = ChatStateHolder.isScreenVisionActive.value,
                    onActionExecuted = { badge -> ChatStateHolder.setLastActionLabel(badge) },
                )

                result.fold(
                    onSuccess = { turn ->
                        val badge = turn.executedActions.takeIf { it.isNotEmpty() }?.joinToString(" • ")
                        ChatStateHolder.addMessage(
                            sender = ChatSender.AI,
                            text = turn.replyText,
                            actionBadge = badge,
                        )
                        if (Firebase.auth.currentUser != null) {
                            chatRepository.addChatMessage(
                                sender = ChatSender.AI,
                                text = turn.replyText,
                                actionBadge = badge,
                                source = source,
                            )
                        }
                        _uiState.update { it.copy(statusNotice = null) }
                    },
                    onFailure = { error ->
                        val msg = error.message ?: "Gagal menghubungi Gemini AI."
                        ChatStateHolder.addMessage(ChatSender.SYSTEM, msg)
                        if (Firebase.auth.currentUser != null) {
                            chatRepository.addChatMessage(
                                sender = ChatSender.SYSTEM,
                                text = msg,
                                source = source,
                            )
                        }
                        _uiState.update { it.copy(statusNotice = msg) }
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error running Gemini turn from MainViewModel", e)
                val msg = e.localizedMessage ?: "Terjadi kesalahan saat memanggil Gemini."
                ChatStateHolder.addMessage(ChatSender.SYSTEM, msg)
                if (Firebase.auth.currentUser != null) {
                    chatRepository.addChatMessage(
                        sender = ChatSender.SYSTEM,
                        text = msg,
                        source = source,
                    )
                }
                _uiState.update { it.copy(statusNotice = msg) }
            } finally {
                ChatStateHolder.setProcessingAi(false)
            }
        }
    }

    fun clearChatHistory() {
        ChatStateHolder.clearMessages()
        GeminiAgentEngine.resetSession()
        _uiState.update { it.copy(sharedYoutubeUrl = null, statusNotice = null) }
    }

    private fun isAccessibilityEnabledInSettings(app: Application): Boolean {
        val expectedComponent = ComponentName(app, BubbleAccessibilityService::class.java)
        val enabledServices = Settings.Secure.getString(
            app.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false

        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabledServices)
        while (splitter.hasNext()) {
            val componentStr = splitter.next()
            val enabledComponent = ComponentName.unflattenFromString(componentStr)
            if (enabledComponent != null && enabledComponent == expectedComponent) {
                return true
            }
        }
        return false
    }

    companion object {
        private const val TAG = "MainViewModel"
    }
}
