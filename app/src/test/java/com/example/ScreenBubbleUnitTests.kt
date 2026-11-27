package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ai.GroqAiClient
import com.example.data.AiSettings
import com.example.data.SettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScreenBubbleUnitTests {

    @Test
    fun `settings repository persists and resets defaults`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SettingsRepository(context)

        val initial = repo.getCurrentSettings()
        assertEquals(AiSettings.DEFAULT_BASE_URL, initial.baseUrl)
        assertEquals(AiSettings.DEFAULT_MODEL_NAME, initial.modelName)

        repo.saveSettings(
            apiKey = "gsk_test_123",
            baseUrl = "https://custom.endpoint/v1/chat/completions",
            modelName = "llama-3.1-8b-instant",
        )
        val reloaded = repo.getCurrentSettings()
        assertEquals("gsk_test_123", reloaded.apiKey)
        assertEquals("https://custom.endpoint/v1/chat/completions", reloaded.baseUrl)
        assertEquals("llama-3.1-8b-instant", reloaded.modelName)

        val reset = repo.resetDefaults()
        assertEquals("gsk_test_123", reset.apiKey)
        assertEquals(AiSettings.DEFAULT_BASE_URL, reset.baseUrl)
        assertEquals(AiSettings.DEFAULT_MODEL_NAME, reset.modelName)
    }

    @Test
    fun `groq client parses strict and fenced json action responses`() {
        val client = GroqAiClient()
        val tapCmd = client.parseActionJson(
            """{"reply":"Mengetuk tombol Masuk","action":"tap","x":540,"y":1120,"x2":0,"y2":0,"text":""}""",
        )
        assertEquals("Mengetuk tombol Masuk", tapCmd.reply)
        assertEquals("tap", tapCmd.action)
        assertEquals(540, tapCmd.x)
        assertEquals(1120, tapCmd.y)

        val fencedInput = client.parseActionJson(
            """
            ```json
            {"reply":"Mengisi pencarian","action":"input","x":300,"y":200,"x2":0,"y2":0,"text":"cuaca jakarta"}
            ```
            """.trimIndent(),
        )
        assertEquals("input", fencedInput.action)
        assertEquals("cuaca jakarta", fencedInput.text)
    }
}
