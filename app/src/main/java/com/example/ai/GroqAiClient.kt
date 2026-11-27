package com.example.ai

import com.example.data.AiSettings
import com.example.data.ChatMessage
import com.example.data.ChatSender
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AiActionCommand(
    val reply: String,
    val action: String,
    val x: Int,
    val y: Int,
    val x2: Int,
    val y2: Int,
    val text: String,
)

class GroqAiClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun requestScreenAction(
        settings: AiSettings,
        userCommand: String,
        screenElementsSummary: String,
        screenWidth: Int,
        screenHeight: Int,
        recentHistory: List<ChatMessage>,
    ): Result<AiActionCommand> = withContext(Dispatchers.IO) {
        if (settings.apiKey.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("API Key Groq belum diisi. Buka pengaturan di aplikasi utama."),
            )
        }

        val systemPrompt = """
            Anda adalah asisten kontrol layar Android bernama ScreenBubbleAI.
            Tugas Anda: pahami perintah pengguna, baca daftar elemen UI pada layar aktif saat ini (resolusi ${screenWidth}x${screenHeight}), lalu balas HANYA dengan satu objek JSON valid tanpa teks tambahan atau markdown.

            Format JSON WAJIB:
            {
              "reply": "pesan singkat ramah dalam Bahasa Indonesia untuk ditampilkan di chat bubble",
              "action": "tap|swipe|input|back|home|none",
              "x": 0,
              "y": 0,
              "x2": 0,
              "y2": 0,
              "text": ""
            }

            Aturan penting:
            - Gunakan "tap" dengan koordinat center (x, y) elemen yang paling cocok saat pengguna meminta menekan tombol, membuka item, atau memilih menu.
            - Gunakan "input" dengan koordinat (x, y) kolom teks/EditText dan isi "text" saat pengguna meminta mengetik atau mengisi sesuatu.
            - Gunakan "swipe" dengan (x, y) ke (x2, y2) saat pengguna meminta scroll/geser layar (contoh scroll ke bawah: dari y=1600 ke y2=500 pada x=540 sesuai resolusi layar).
            - Gunakan "back" untuk kembali atau "home" untuk ke layar utama.
            - Gunakan "none" jika perintah hanya berupa pertanyaan/obrolan biasa atau elemen target tidak ditemukan di layar.
            - Jawaban "reply" harus singkat, jelas, maksimal 2 kalimat.
        """.trimIndent()

        val messagesArray = JSONArray().apply {
            put(
                JSONObject().apply {
                    put("role", "system")
                    put("content", systemPrompt)
                },
            )

            recentHistory
                .filter { it.sender == ChatSender.USER || it.sender == ChatSender.AI }
                .takeLast(6)
                .forEach { msg ->
                    put(
                        JSONObject().apply {
                            put("role", if (msg.sender == ChatSender.USER) "user" else "assistant")
                            put("content", msg.text)
                        },
                    )
                }

            val userPrompt = buildString {
                append("Perintah pengguna: $userCommand\n\n")
                append("Daftar elemen layar aktif saat ini:\n")
                append(screenElementsSummary)
            }
            put(
                JSONObject().apply {
                    put("role", "user")
                    put("content", userPrompt)
                },
            )
        }

        val payload = JSONObject().apply {
            put("model", settings.modelName.ifBlank { AiSettings.DEFAULT_MODEL_NAME })
            put("temperature", 0.2)
            put("max_tokens", 350)
            put("response_format", JSONObject().apply { put("type", "json_object") })
            put("messages", messagesArray)
        }

        val endpoint = settings.baseUrl.ifBlank { AiSettings.DEFAULT_BASE_URL }

        runCatching {
            val requestBody = payload.toString().toRequestBody(JSON_MEDIA_TYPE)
            val request = Request.Builder()
                .url(endpoint)
                .addHeader("Authorization", "Bearer ${settings.apiKey}")
                .addHeader("Content-Type", "application/json")
                .post(requestBody)
                .build()

            client.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val errorMsg = extractApiError(rawBody, response.code)
                    throw IllegalStateException(errorMsg)
                }

                val rootJson = JSONObject(rawBody)
                val choices = rootJson.optJSONArray("choices")
                    ?: throw IllegalStateException("Respons AI kosong (tidak ada choices).")
                if (choices.length() == 0) {
                    throw IllegalStateException("Respons AI tidak memiliki pilihan jawaban.")
                }

                val content = choices.getJSONObject(0)
                    .getJSONObject("message")
                    .getString("content")

                parseActionJson(content)
            }
        }
    }

    internal fun parseActionJson(rawContent: String): AiActionCommand {
        val cleaned = rawContent
            .trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        val json = JSONObject(cleaned)
        val rawAction = json.optString("action", "none").trim().lowercase()
        val normalizedAction = if (rawAction in VALID_ACTIONS) rawAction else "none"

        return AiActionCommand(
            reply = json.optString("reply", "Perintah diproses.").ifBlank { "Perintah diproses." },
            action = normalizedAction,
            x = json.optInt("x", 0),
            y = json.optInt("y", 0),
            x2 = json.optInt("x2", 0),
            y2 = json.optInt("y2", 0),
            text = json.optString("text", ""),
        )
    }

    private fun extractApiError(rawBody: String, statusCode: Int): String {
        return try {
            val errObj = JSONObject(rawBody).optJSONObject("error")
            val msg = errObj?.optString("message").orEmpty()
            if (msg.isNotEmpty()) "API Error ($statusCode): $msg" else "HTTP $statusCode dari server AI"
        } catch (_: Exception) {
            "HTTP $statusCode dari server AI"
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val VALID_ACTIONS = setOf("tap", "swipe", "input", "back", "home", "none")
    }
}
