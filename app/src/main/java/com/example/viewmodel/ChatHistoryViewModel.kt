package com.example.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ChatHistoryRepository
import com.example.data.ChatMessage
import com.example.data.ChatStateHolder
import com.example.data.UserProfileRecord
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface FirestoreUiState<out T> {
    data object Loading : FirestoreUiState<Nothing>
    data class Success<T>(val data: T) : FirestoreUiState<T>
    data class Error(val message: String) : FirestoreUiState<Nothing>
}

class ChatHistoryViewModel(
    private val repository: ChatHistoryRepository,
    private val currentUserId: String,
) : ViewModel() {

    val userProfile: StateFlow<UserProfileRecord?> = repository.observeUserProfile(currentUserId)
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing user profile", firestoreError ?: error)
            emit(null)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = null,
        )

    val chatMessagesState: StateFlow<FirestoreUiState<List<ChatMessage>>> = repository
        .observeChatMessages(currentUserId)
        .onEach { messages ->
            ChatStateHolder.replaceMessagesFromCloud(messages)
        }
        .map<List<ChatMessage>, FirestoreUiState<List<ChatMessage>>> {
            FirestoreUiState.Success(it)
        }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing chat messages", rootError)
            emit(FirestoreUiState.Error(rootError.message ?: "Gagal memuat riwayat chat cloud"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = FirestoreUiState.Loading,
        )

    fun syncUserProfile(user: FirebaseUser) {
        viewModelScope.launch {
            repository.syncUserProfile(user)
        }
    }

    fun clearCloudHistory() {
        viewModelScope.launch {
            repository.clearChatHistory(currentUserId)
        }
    }

    private companion object {
        const val TAG = "ChatHistoryVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
