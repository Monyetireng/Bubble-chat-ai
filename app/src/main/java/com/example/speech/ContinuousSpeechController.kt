package com.example.speech

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale

/**
 * Continuous Speech-to-Text controller built on Android's native SpeechRecognizer.
 * Uses EXTRA_PARTIAL_RESULTS for live transcript streaming. Never invokes TextToSpeech.
 */
class ContinuousSpeechController(
    private val context: Context,
    private val onPartialResult: (String) -> Unit,
    private val onFinalResult: (String) -> Unit,
    private val onListeningStateChanged: (Boolean) -> Unit,
    private val onErrorNote: (String?) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var shouldKeepListening = false
    private var isDestroyed = false
    private var lastPartialText = ""

    private val restartRunnable = Runnable {
        if (shouldKeepListening && !isDestroyed) {
            beginRecognitionSession()
        }
    }

    fun start() {
        mainHandler.post {
            if (isDestroyed) return@post
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                shouldKeepListening = false
                onListeningStateChanged(false)
                onErrorNote("Layanan SpeechRecognizer tidak tersedia di perangkat ini.")
                return@post
            }
            shouldKeepListening = true
            onListeningStateChanged(true)
            onErrorNote(null)
            beginRecognitionSession()
        }
    }

    fun stop() {
        mainHandler.post {
            shouldKeepListening = false
            mainHandler.removeCallbacks(restartRunnable)
            lastPartialText = ""
            onPartialResult("")
            onListeningStateChanged(false)
            onErrorNote(null)
            runCatching { speechRecognizer?.stopListening() }
            runCatching { speechRecognizer?.cancel() }
        }
    }

    fun destroy() {
        mainHandler.post {
            isDestroyed = true
            shouldKeepListening = false
            mainHandler.removeCallbacks(restartRunnable)
            runCatching { speechRecognizer?.destroy() }
            speechRecognizer = null
        }
    }

    private fun ensureRecognizer(): SpeechRecognizer {
        val existing = speechRecognizer
        if (existing != null) return existing
        return SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(listener)
            speechRecognizer = this
        }
    }

    private fun beginRecognitionSession() {
        if (!shouldKeepListening || isDestroyed) return
        mainHandler.removeCallbacks(restartRunnable)
        lastPartialText = ""

        val recognizer = ensureRecognizer()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
        }

        try {
            recognizer.startListening(intent)
        } catch (_: Exception) {
            scheduleRestart(500L)
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        if (!shouldKeepListening || isDestroyed) return
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            onErrorNote(null)
        }

        override fun onBeginningOfSpeech() {}

        override fun onRmsChanged(rmsdB: Float) {}

        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {}

        override fun onError(error: Int) {
            if (!shouldKeepListening || isDestroyed) return

            when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    shouldKeepListening = false
                    onListeningStateChanged(false)
                    onErrorNote("Izin mikrofon diperlukan untuk mendengarkan suara.")
                }

                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                    runCatching { speechRecognizer?.cancel() }
                    scheduleRestart(500L)
                }

                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    val fallback = lastPartialText.trim()
                    if (fallback.isNotEmpty()) {
                        lastPartialText = ""
                        onPartialResult("")
                        onFinalResult(fallback)
                    }
                    scheduleRestart(180L)
                }

                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                    onErrorNote("Koneksi jaringan STT terganggu, mencoba ulang...")
                    scheduleRestart(900L)
                }

                else -> {
                    scheduleRestart(400L)
                }
            }
        }

        override fun onResults(results: Bundle?) {
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val best = matches?.firstOrNull()?.trim().orEmpty()
            lastPartialText = ""
            onPartialResult("")
            if (best.isNotEmpty()) {
                onFinalResult(best)
            }
            if (shouldKeepListening && !isDestroyed) {
                scheduleRestart(220L)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (!shouldKeepListening || isDestroyed) return
            val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val partial = matches?.firstOrNull()?.trim().orEmpty()
            if (partial.isNotEmpty()) {
                lastPartialText = partial
                onPartialResult(partial)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }
}
