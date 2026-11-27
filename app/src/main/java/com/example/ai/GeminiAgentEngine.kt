package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.ScreenVisionStateHolder
import com.example.service.BubbleAccessibilityService
import com.google.firebase.Firebase
import com.google.firebase.ai.Chat
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.FunctionDeclaration
import com.google.firebase.ai.type.FunctionResponsePart
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonPrimitive

data class AgentTurnResult(
    val replyText: String,
    val executedActions: List<String>,
)

/**
 * Gemini 3.8 Flash multimodal agent with Firebase AI Logic Function Calling.
 * Controls BubbleAccessibilityService tools (tapAt, swipe, inputText, openApp, pressBack, pressHome)
 * and inspects periodic MediaProjection screen frames + YouTube URLs.
 */
object GeminiAgentEngine {

    private const val TAG = "GeminiAgentEngine"
    private const val MODEL_NAME = "gemini-3.8-flash"
    private const val REQUEST_TIMEOUT_MS = 60_000L
    private const val MAX_TOOL_STEPS = 6

    private val screenControlTool by lazy {
        Tool.functionDeclarations(
            listOf(
                FunctionDeclaration(
                    name = "tapAt",
                    description = "Menggerakkan kursor mouse putih virtual ke koordinat layar (x, y) lalu mengetuk elemen tersebut.",
                    parameters = mapOf(
                        "x" to Schema.double("Koordinat horizontal X dalam piksel layar."),
                        "y" to Schema.double("Koordinat vertikal Y dalam piksel layar."),
                    ),
                ),
                FunctionDeclaration(
                    name = "swipe",
                    description = "Menggeser layar sambil menggerakkan kursor putih mengikuti jalur geseran. Gunakan 'up' untuk scroll ke bawah (misal video TikTok berikutnya), 'down' untuk scroll ke atas, 'left', atau 'right'.",
                    parameters = mapOf(
                        "direction" to Schema.string("Arah geseran: 'up', 'down', 'left', atau 'right'."),
                    ),
                ),
                FunctionDeclaration(
                    name = "inputText",
                    description = "Mengisi atau mengetikkan teks ke kolom input aktif (misalnya chat Discord atau WhatsApp). Opsional sertakan koordinat x dan y kolom input agar diklik kursor terlebih dahulu.",
                    parameters = mapOf(
                        "text" to Schema.string("Teks yang akan diketikkan ke kolom input."),
                        "x" to Schema.double("Koordinat X opsional kolom input.", nullable = true),
                        "y" to Schema.double("Koordinat Y opsional kolom input.", nullable = true),
                    ),
                    optionalParameters = listOf("x", "y"),
                ),
                FunctionDeclaration(
                    name = "openApp",
                    description = "Membuka aplikasi Android lain berdasarkan package name atau nama aplikasi populer seperti 'tiktok', 'discord', 'youtube', 'whatsapp', 'instagram', 'chrome'.",
                    parameters = mapOf(
                        "packageName" to Schema.string("Package name Android atau nama aplikasi (contoh: 'com.zhiliaoapp.musically', 'tiktok', 'com.discord', 'discord', 'youtube')."),
                    ),
                ),
                FunctionDeclaration(
                    name = "pressBack",
                    description = "Menekan tombol Back sistem Android.",
                    parameters = emptyMap(),
                ),
                FunctionDeclaration(
                    name = "pressHome",
                    description = "Menekan tombol Home sistem Android untuk kembali ke layar utama.",
                    parameters = emptyMap(),
                ),
            ),
        )
    }

    private val generativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = MODEL_NAME,
            generationConfig = generationConfig {
                temperature = 0.4f
                maxOutputTokens = 700
            },
            tools = listOf(screenControlTool),
            systemInstruction = content {
                text(
                    """
                    Kamu adalah ScreenBubbleAI, asisten AI agentik real-time yang ramah, proaktif, dan melayang di layar Android pengguna.
                    Kamu bisa mengobrol santai, memahami gambar layar (termasuk video YouTube yang sedang diputar atau tautan YouTube yang dibagikan), dan menggerakkan kursor mouse putih virtual di layar menggunakan tools yang tersedia.

                    Panduan perilaku:
                    1. Gunakan Bahasa Indonesia yang santai, jelas, dan ringkas (maksimal 2-3 kalimat kecuali pengguna meminta ringkasan detail seperti video YouTube).
                    2. Jika pengguna meminta melakukan aksi di layar (menekan tombol, scroll TikTok, membalas chat Discord/WhatsApp, membuka aplikasi), panggil tools (`openApp`, `tapAt`, `swipe`, `inputText`, `pressBack`, `pressHome`) langkah demi langkah hingga tugas selesai.
                    3. Gunakan koordinat `(centerX, centerY)` dari daftar elemen layar ATAU posisi visual dari gambar layar yang terlihat.
                    4. Jika ada gambar frame layar YouTube atau tautan YouTube yang dibagikan, komentari atau rangkum isi/konteks video secara alami dan proaktif.
                    5. Kamu TIDAK berbicara lewat suara (hanya teks di chat bubble), jadi buat balasan teks ringkas dan enak dibaca.
                    """.trimIndent(),
                )
            },
        )
    }

    @Volatile
    private var activeChat: Chat? = null

    fun resetSession() {
        activeChat = null
    }

    suspend fun processUserTurn(
        userInput: String,
        screenWidth: Int,
        screenHeight: Int,
        isVisionActive: Boolean,
        onBeforeGesture: suspend () -> Unit = {},
        onAfterGesture: suspend () -> Unit = {},
        onActionExecuted: (String) -> Unit = {},
    ): Result<AgentTurnResult> {
        return try {
            val chat = activeChat ?: generativeModel.startChat().also { activeChat = it }
            val accessibility = BubbleAccessibilityService.instance
            val elementsText = accessibility?.formatElementsForAi()
                ?: "(BubbleAccessibilityService belum aktif)"
            val frameBitmap = if (isVisionActive) captureSafeBitmapCopy() else null

            val initialPrompt = buildString {
                append("Pesan/Perintah pengguna: $userInput\n\n")
                append("Resolusi layar: ${screenWidth}x${screenHeight}\n")
                append("Status Lihat Layar (Vision): ${if (frameBitmap != null) "AKTIF (frame layar terlampir)" else "NONAKTIF"}\n")
                append("Elemen UI interaktif saat ini:\n$elementsText")
            }

            val executedActions = mutableListOf<String>()

            var response = withTimeout(REQUEST_TIMEOUT_MS) {
                chat.sendMessage(
                    content {
                        if (frameBitmap != null) {
                            image(frameBitmap)
                        }
                        text(initialPrompt)
                    },
                )
            }

            var stepCount = 0
            while (response.functionCalls.isNotEmpty() && stepCount < MAX_TOOL_STEPS) {
                stepCount++
                val calls = response.functionCalls
                val responseParts = mutableListOf<FunctionResponsePart>()

                for (call in calls) {
                    val outcome = executeToolCall(
                        name = call.name,
                        args = call.args,
                        accessibility = BubbleAccessibilityService.instance,
                        onBeforeGesture = onBeforeGesture,
                        onAfterGesture = onAfterGesture,
                    )
                    outcome.badge?.let { badge ->
                        executedActions.add(badge)
                        onActionExecuted(badge)
                    }

                    // Allow UI transitions to settle before inspecting updated screen state
                    delay(420L)

                    val updatedElements = BubbleAccessibilityService.instance?.formatElementsForAi()
                        ?: "(AccessibilityService belum aktif)"

                    val payload = JsonObject(
                        mapOf(
                            "success" to JsonPrimitive(outcome.success),
                            "detail" to JsonPrimitive(outcome.detail),
                            "updatedScreenElements" to JsonPrimitive(updatedElements),
                        ),
                    )
                    responseParts.add(FunctionResponsePart(call.name, payload))
                }

                val nextFrame = if (isVisionActive) captureSafeBitmapCopy() else null
                response = withTimeout(REQUEST_TIMEOUT_MS) {
                    chat.sendMessage(
                        content(role = "function") {
                            responseParts.forEach { part(it) }
                            if (nextFrame != null) {
                                image(nextFrame)
                            }
                        },
                    )
                }
            }

            val replyText = response.text?.trim().orEmpty().ifEmpty {
                if (executedActions.isNotEmpty()) {
                    "Selesai menjalankan: ${executedActions.joinToString(", ")}."
                } else {
                    "Maaf, aku belum mendapat respons teks dari Gemini."
                }
            }

            Result.success(
                AgentTurnResult(
                    replyText = replyText,
                    executedActions = executedActions,
                ),
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Gemini request timed out", e)
            Result.failure(IllegalStateException("Waktu permintaan ke Gemini habis (60 detik). Coba lagi."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Gemini AI inference failed", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Gagal terhubung ke Gemini AI Logic."))
        }
    }

    private suspend fun executeToolCall(
        name: String,
        args: Map<String, kotlinx.serialization.json.JsonElement>,
        accessibility: BubbleAccessibilityService?,
        onBeforeGesture: suspend () -> Unit,
        onAfterGesture: suspend () -> Unit,
    ): ToolExecutionOutcome {
        if (accessibility == null) {
            return ToolExecutionOutcome(
                success = false,
                detail = "BubbleAccessibilityService belum diaktifkan oleh pengguna.",
                badge = "NO ACCESSIBILITY",
            )
        }

        return when (name) {
            "tapAt" -> {
                val x = args["x"]?.jsonPrimitive?.floatOrNull ?: 0f
                val y = args["y"]?.jsonPrimitive?.floatOrNull ?: 0f
                onBeforeGesture()
                val ok = try {
                    accessibility.tapAt(x, y)
                } finally {
                    onAfterGesture()
                }
                ToolExecutionOutcome(
                    success = ok,
                    detail = if (ok) "Kursor putih mengetuk (${x.toInt()}, ${y.toInt()})" else "Gagal mengetuk (${x.toInt()}, ${y.toInt()})",
                    badge = "TAP (${x.toInt()}, ${y.toInt()})",
                )
            }

            "swipe" -> {
                val direction = args["direction"]?.jsonPrimitive?.content ?: "up"
                onBeforeGesture()
                val ok = try {
                    accessibility.swipe(direction)
                } finally {
                    onAfterGesture()
                }
                ToolExecutionOutcome(
                    success = ok,
                    detail = if (ok) "Menggeser layar ke arah $direction" else "Gagal menggeser layar ke $direction",
                    badge = "SWIPE ${direction.uppercase()}",
                )
            }

            "inputText" -> {
                val text = args["text"]?.jsonPrimitive?.content.orEmpty()
                val x = args["x"]?.jsonPrimitive?.doubleOrNull?.toFloat()
                val y = args["y"]?.jsonPrimitive?.doubleOrNull?.toFloat()
                onBeforeGesture()
                val ok = try {
                    accessibility.inputText(text, x, y)
                } finally {
                    onAfterGesture()
                }
                ToolExecutionOutcome(
                    success = ok,
                    detail = if (ok) "Mengetikkan teks '$text'" else "Tidak menemukan kolom input teks yang aktif",
                    badge = "INPUT \"${text.take(18)}\"",
                )
            }

            "openApp" -> {
                val pkg = args["packageName"]?.jsonPrimitive?.content.orEmpty()
                val ok = accessibility.openApp(pkg)
                ToolExecutionOutcome(
                    success = ok,
                    detail = if (ok) "Membuka aplikasi $pkg" else "Aplikasi '$pkg' tidak ditemukan di perangkat",
                    badge = "OPEN $pkg",
                )
            }

            "pressBack" -> {
                val ok = accessibility.pressBack()
                ToolExecutionOutcome(
                    success = ok,
                    detail = if (ok) "Menekan tombol Back" else "Gagal menekan Back",
                    badge = "BACK",
                )
            }

            "pressHome" -> {
                val ok = accessibility.pressHome()
                ToolExecutionOutcome(
                    success = ok,
                    detail = if (ok) "Kembali ke Home" else "Gagal menekan Home",
                    badge = "HOME",
                )
            }

            else -> ToolExecutionOutcome(
                success = false,
                detail = "Tool '$name' tidak dikenali.",
                badge = null,
            )
        }
    }

    private fun captureSafeBitmapCopy(): Bitmap? {
        val current = ScreenVisionStateHolder.latestFrame.value ?: return null
        if (current.isRecycled) return null
        return runCatching { current.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
    }

    private data class ToolExecutionOutcome(
        val success: Boolean,
        val detail: String,
        val badge: String?,
    )
}
