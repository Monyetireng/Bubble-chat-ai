package com.example.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

enum class ChatSender {
    USER,
    AI,
    SYSTEM,
}

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val sender: ChatSender,
    val text: String,
    val actionBadge: String? = null,
    val timestampMs: Long = System.currentTimeMillis(),
)

object ChatStateHolder {
    private const val MAX_HISTORY = 50

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _partialSpeechText = MutableStateFlow("")
    val partialSpeechText: StateFlow<String> = _partialSpeechText.asStateFlow()

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isProcessingAi = MutableStateFlow(false)
    val isProcessingAi: StateFlow<Boolean> = _isProcessingAi.asStateFlow()

    private val _isOverlayRunning = MutableStateFlow(false)
    val isOverlayRunning: StateFlow<Boolean> = _isOverlayRunning.asStateFlow()

    private val _lastActionLabel = MutableStateFlow<String?>(null)
    val lastActionLabel: StateFlow<String?> = _lastActionLabel.asStateFlow()

    private val _speechStatusNote = MutableStateFlow<String?>(null)
    val speechStatusNote: StateFlow<String?> = _speechStatusNote.asStateFlow()

    fun addMessage(sender: ChatSender, text: String, actionBadge: String? = null) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        _messages.update { current ->
            (current + ChatMessage(sender = sender, text = clean, actionBadge = actionBadge))
                .takeLast(MAX_HISTORY)
        }
    }

    fun clearMessages() {
        _messages.value = emptyList()
        _lastActionLabel.value = null
    }

    fun setPartialSpeech(text: String) {
        _partialSpeechText.value = text
    }

    fun setListening(listening: Boolean) {
        _isListening.value = listening
        if (!listening) {
            _partialSpeechText.value = ""
        }
    }

    fun setProcessingAi(processing: Boolean) {
        _isProcessingAi.value = processing
    }

    fun setOverlayRunning(running: Boolean) {
        _isOverlayRunning.value = running
    }

    fun setLastActionLabel(label: String?) {
        _lastActionLabel.value = label
    }

    fun setSpeechStatusNote(note: String?) {
        _speechStatusNote.value = note
    }
}
