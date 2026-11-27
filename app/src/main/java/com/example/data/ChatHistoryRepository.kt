package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class ChatHistoryRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id),
        ),
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Pengguna harus masuk dengan Google sebelum mengakses Firestore.")
    }

    fun observeUserProfile(userId: String): Flow<UserProfileRecord?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "User ID mismatch saat membaca profil." }
        val docRef = db.collection("users").document(userId)
        emitAll(
            docRef.snapshots()
                .map { snapshot ->
                    snapshot.toObject(
                        UserProfileRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, docRef.path)
                    }
                    throw error
                },
        )
    }

    fun observeChatMessages(userId: String, limit: Long = 60L): Flow<List<ChatMessage>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "User ID mismatch saat membaca riwayat chat." }
        val colRef = db.collection("users").document(userId).collection("chatMessages")
        emitAll(
            colRef
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .limitToLast(limit)
                .snapshots()
                .map { snapshot ->
                    val records = snapshot.toObjects(
                        ChatMessageRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    )
                    records.map { rec ->
                        val senderEnum = runCatching { ChatSender.valueOf(rec.sender) }
                            .getOrDefault(ChatSender.AI)
                        val tsMillis = (rec.createdAt ?: Timestamp.now()).toDate().time
                        ChatMessage(
                            id = rec.id,
                            sender = senderEnum,
                            text = rec.text,
                            actionBadge = rec.actionBadge.ifBlank { null },
                            timestampMs = tsMillis,
                        )
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, colRef.path)
                    }
                    throw error
                },
        )
    }

    suspend fun syncUserProfile(user: FirebaseUser): Result<Unit> {
        val docPath = "users/${user.uid}"
        return try {
            val uid = requireUserId()
            check(uid == user.uid) { "Signed-in user mismatch." }
            val docRef = db.collection("users").document(uid)
            val existing = docRef.get().await()
            val displayName = user.displayName?.trim().orEmpty().ifBlank {
                user.email?.substringBefore('@').orEmpty().ifBlank { "Pengguna ScreenBubbleAI" }
            }.take(100)
            val email = user.email.orEmpty().take(160)
            val photoUrl = user.photoUrl?.toString().orEmpty().take(500)

            if (!existing.exists()) {
                val createPayload = mapOf(
                    "displayName" to displayName,
                    "email" to email,
                    "photoUrl" to photoUrl,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                docRef.set(createPayload).await()
            } else {
                val updatePayload = mapOf(
                    "displayName" to displayName,
                    "email" to email,
                    "photoUrl" to photoUrl,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                docRef.update(updatePayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addChatMessage(
        sender: ChatSender,
        text: String,
        actionBadge: String? = null,
        source: String = "APP",
    ): Result<Unit> {
        val cleanText = text.trim().take(4000)
        if (cleanText.isEmpty()) return Result.success(Unit)

        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/chatMessages"
        return try {
            val uid = requireUserId()
            val colRef = db.collection("users").document(uid).collection("chatMessages")
            docPath = colRef.path
            val normalizedSource = if (source in setOf("APP", "OVERLAY", "SHARE")) source else "APP"
            val payload = mapOf(
                "userId" to uid,
                "sender" to sender.name,
                "text" to cleanText,
                "actionBadge" to actionBadge.orEmpty().trim().take(300),
                "source" to normalizedSource,
                "createdAt" to FieldValue.serverTimestamp(),
            )
            colRef.add(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun clearChatHistory(userId: String): Result<Unit> {
        val colPath = "users/$userId/chatMessages"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch saat menghapus riwayat." }
            val snapshot = db.collection("users")
                .document(uid)
                .collection("chatMessages")
                .get()
                .await()

            val docs = snapshot.documents
            for (chunk in docs.chunked(450)) {
                val batch = db.batch()
                chunk.forEach { doc -> batch.delete(doc.reference) }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, colPath)
            Result.failure(e)
        }
    }
}
