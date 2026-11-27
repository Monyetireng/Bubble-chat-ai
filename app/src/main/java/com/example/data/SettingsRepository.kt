package com.example.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AiSettings(
    val apiKey: String = "",
    val baseUrl: String = DEFAULT_BASE_URL,
    val modelName: String = DEFAULT_MODEL_NAME,
) {
    companion object {
        const val DEFAULT_BASE_URL = "https://api.groq.com/openai/v1/chat/completions"
        const val DEFAULT_MODEL_NAME = "llama-3.3-70b-versatile"
    }
}

class SettingsRepository(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(readFromPrefs())
    val settings: StateFlow<AiSettings> = _settings.asStateFlow()

    fun getCurrentSettings(): AiSettings = readFromPrefs()

    fun saveSettings(apiKey: String, baseUrl: String, modelName: String): AiSettings {
        val cleanKey = apiKey.trim()
        val cleanUrl = baseUrl.trim().ifEmpty { AiSettings.DEFAULT_BASE_URL }
        val cleanModel = modelName.trim().ifEmpty { AiSettings.DEFAULT_MODEL_NAME }

        prefs.edit()
            .putString(KEY_API_KEY, cleanKey)
            .putString(KEY_BASE_URL, cleanUrl)
            .putString(KEY_MODEL_NAME, cleanModel)
            .apply()

        val updated = AiSettings(
            apiKey = cleanKey,
            baseUrl = cleanUrl,
            modelName = cleanModel,
        )
        _settings.value = updated
        return updated
    }

    fun resetDefaults(): AiSettings {
        val currentKey = prefs.getString(KEY_API_KEY, "").orEmpty()
        return saveSettings(
            apiKey = currentKey,
            baseUrl = AiSettings.DEFAULT_BASE_URL,
            modelName = AiSettings.DEFAULT_MODEL_NAME,
        )
    }

    private fun readFromPrefs(): AiSettings {
        return AiSettings(
            apiKey = prefs.getString(KEY_API_KEY, "").orEmpty(),
            baseUrl = prefs.getString(KEY_BASE_URL, AiSettings.DEFAULT_BASE_URL)
                ?.ifBlank { AiSettings.DEFAULT_BASE_URL }
                ?: AiSettings.DEFAULT_BASE_URL,
            modelName = prefs.getString(KEY_MODEL_NAME, AiSettings.DEFAULT_MODEL_NAME)
                ?.ifBlank { AiSettings.DEFAULT_MODEL_NAME }
                ?: AiSettings.DEFAULT_MODEL_NAME,
        )
    }

    companion object {
        private const val PREFS_NAME = "screen_bubble_ai_prefs"
        private const val KEY_API_KEY = "groq_api_key"
        private const val KEY_BASE_URL = "groq_base_url"
        private const val KEY_MODEL_NAME = "groq_model_name"
    }
}
