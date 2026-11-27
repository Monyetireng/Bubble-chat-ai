package com.example.viewmodel

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import android.provider.Settings
import android.text.TextUtils
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import com.example.data.AiSettings
import com.example.data.ChatStateHolder
import com.example.data.SettingsRepository
import com.example.service.ScreenControlService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class MainUiState(
    val apiKey: String = "",
    val baseUrl: String = AiSettings.DEFAULT_BASE_URL,
    val modelName: String = AiSettings.DEFAULT_MODEL_NAME,
    val hasOverlayPermission: Boolean = false,
    val hasMicPermission: Boolean = false,
    val isAccessibilityEnabled: Boolean = false,
    val saveBannerMessage: String? = null,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepository = SettingsRepository(application)

    private val _uiState = MutableStateFlow(
        settingsRepository.getCurrentSettings().let { saved ->
            MainUiState(
                apiKey = saved.apiKey,
                baseUrl = saved.baseUrl,
                modelName = saved.modelName,
            )
        },
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    val isOverlayRunning = ChatStateHolder.isOverlayRunning
    val isAccessibilityConnected = ScreenControlService.isConnected
    val chatMessages = ChatStateHolder.messages

    init {
        refreshSystemStates()
    }

    fun onApiKeyChanged(value: String) {
        _uiState.update { it.copy(apiKey = value, saveBannerMessage = null) }
    }

    fun onBaseUrlChanged(value: String) {
        _uiState.update { it.copy(baseUrl = value, saveBannerMessage = null) }
    }

    fun onModelNameChanged(value: String) {
        _uiState.update { it.copy(modelName = value, saveBannerMessage = null) }
    }

    fun selectModelPreset(model: String) {
        _uiState.update { it.copy(modelName = model, saveBannerMessage = null) }
    }

    fun saveSettings() {
        val current = _uiState.value
        val saved = settingsRepository.saveSettings(
            apiKey = current.apiKey,
            baseUrl = current.baseUrl,
            modelName = current.modelName,
        )
        _uiState.update {
            it.copy(
                apiKey = saved.apiKey,
                baseUrl = saved.baseUrl,
                modelName = saved.modelName,
                saveBannerMessage = "Pengaturan AI tersimpan ke SharedPreferences.",
            )
        }
    }

    fun resetDefaults() {
        val saved = settingsRepository.resetDefaults()
        _uiState.update {
            it.copy(
                apiKey = saved.apiKey,
                baseUrl = saved.baseUrl,
                modelName = saved.modelName,
                saveBannerMessage = "Base URL & Model dikembalikan ke default Groq.",
            )
        }
    }

    fun dismissBanner() {
        _uiState.update { it.copy(saveBannerMessage = null) }
    }

    fun clearChatHistory() {
        ChatStateHolder.clearMessages()
    }

    fun refreshSystemStates() {
        val app = getApplication<Application>()
        val overlayGranted = Settings.canDrawOverlays(app)
        val micGranted = ContextCompat.checkSelfPermission(
            app,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        val accessibilityOn = ScreenControlService.isConnected.value || isAccessibilityEnabledInSettings(app)

        _uiState.update {
            it.copy(
                hasOverlayPermission = overlayGranted,
                hasMicPermission = micGranted,
                isAccessibilityEnabled = accessibilityOn,
            )
        }
    }

    private fun isAccessibilityEnabledInSettings(app: Application): Boolean {
        val expectedComponent = ComponentName(app, ScreenControlService::class.java)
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
}
