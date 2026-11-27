package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.RemoveRedEye
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.ChatMessage
import com.example.data.ChatSender
import com.example.ui.theme.AmberPending
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldActive
import com.example.ui.theme.IndigoAccent
import com.example.viewmodel.FirestoreUiState
import com.example.viewmodel.MainUiState

private val GEMINI_TOOL_NAMES = listOf(
    "tapAt(x, y)",
    "swipe(direction)",
    "inputText(text)",
    "openApp(pkg)",
    "pressBack()",
    "pressHome()",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MainScreen(
    uiState: MainUiState,
    userDisplayName: String,
    userEmail: String,
    isOverlayRunning: Boolean,
    isScreenVisionActive: Boolean,
    isCursorActive: Boolean,
    isListening: Boolean,
    isProcessingAi: Boolean,
    isAccessibilityConnected: Boolean,
    chatMessages: List<ChatMessage>,
    cloudMessagesState: FirestoreUiState<List<ChatMessage>>,
    onOpenOverlayPermission: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onToggleScreenVision: () -> Unit,
    onRequestMicPermission: () -> Unit,
    onToggleFloatingBubble: () -> Unit,
    onSendPrompt: (String) -> Unit,
    onClearChat: () -> Unit,
    onSignOut: () -> Unit,
) {
    val accessibilityActive = uiState.isAccessibilityEnabled || isAccessibilityConnected
    var promptDraft by remember { mutableStateOf("") }
    val displayedMessages = when (cloudMessagesState) {
        is FirestoreUiState.Success -> {
            if (cloudMessagesState.data.isNotEmpty() || chatMessages.isEmpty()) {
                cloudMessagesState.data
            } else {
                chatMessages
            }
        }
        else -> chatMessages
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Box(
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp),
            ) {
                // 0. Signed-in Account & Firestore Sync Strip
                item {
                    AccountSyncStrip(
                        displayName = userDisplayName,
                        email = userEmail,
                        isCloudSynced = cloudMessagesState is FirestoreUiState.Success,
                        onSignOut = onSignOut,
                    )
                }

                // 1. Hero Launch & Live Agent Status Card
                item {
                    HeroControlCard(
                        isOverlayRunning = isOverlayRunning,
                        hasOverlayPermission = uiState.hasOverlayPermission,
                        accessibilityActive = accessibilityActive,
                        isScreenVisionActive = isScreenVisionActive,
                        isCursorActive = isCursorActive,
                        isListening = isListening,
                        hasMicPermission = uiState.hasMicPermission,
                        onToggleFloatingBubble = onToggleFloatingBubble,
                        onToggleScreenVision = onToggleScreenVision,
                    )
                }

                // 2. Permissions & Services Card
                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = "Izin & Layanan Agentik",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Aktifkan izin Overlay, Accessibility (untuk kursor putih virtual & sentuhan), serta Mode Lihat Layar agar Gemini bisa melihat layar dan YouTube secara langsung.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            PermissionShortcutRow(
                                icon = Icons.Rounded.Layers,
                                title = "Izin Floating Overlay",
                                subtitle = "SYSTEM_ALERT_WINDOW di atas semua aplikasi",
                                isGranted = uiState.hasOverlayPermission,
                                buttonLabel = if (uiState.hasOverlayPermission) "Kelola" else "Izinkan",
                                buttonTestTag = "btn_grant_overlay",
                                onClick = onOpenOverlayPermission,
                            )

                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                            PermissionShortcutRow(
                                icon = Icons.Rounded.AccessibilityNew,
                                title = "BubbleAccessibilityService",
                                subtitle = "Kursor mouse putih virtual + kontrol klik/swipe/ketik",
                                isGranted = accessibilityActive,
                                buttonLabel = if (accessibilityActive) "Terhubung" else "Aktifkan",
                                buttonTestTag = "btn_open_accessibility",
                                onClick = onOpenAccessibilitySettings,
                            )

                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                            PermissionShortcutRow(
                                icon = Icons.Rounded.RemoveRedEye,
                                title = "Mode Lihat Layar (Vision)",
                                subtitle = "MediaProjection 1 frame / 1,5 detik untuk layar & YouTube",
                                isGranted = isScreenVisionActive,
                                buttonLabel = if (isScreenVisionActive) "Matikan" else "Aktifkan",
                                buttonTestTag = "btn_toggle_vision",
                                onClick = onToggleScreenVision,
                            )

                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                            PermissionShortcutRow(
                                icon = Icons.Rounded.Mic,
                                title = "Izin Mikrofon (STT)",
                                subtitle = "SpeechRecognizer real-time saat bubble aktif",
                                isGranted = uiState.hasMicPermission,
                                buttonLabel = if (uiState.hasMicPermission) "Aktif" else "Izinkan",
                                buttonTestTag = "btn_grant_mic",
                                onClick = onRequestMicPermission,
                            )
                        }
                    }
                }

                // 3. Gemini Multimodal & YouTube Share Card
                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayCircleOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = "Gemini Multimodal & YouTube Vision",
                                    style = MaterialTheme.typography.titleLarge,
                                )
                            }

                            Text(
                                text = "Bagikan tautan video dari YouTube ke ScreenBubbleAI (Share -> ScreenBubbleAI), atau tempel URL/perintah langsung di bawah untuk dianalisis oleh Gemini 3.8 Flash.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            AnimatedVisibility(visible = !uiState.sharedYoutubeUrl.isNullOrBlank()) {
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = ElectricCyan.copy(alpha = 0.12f),
                                    border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.4f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = "Tautan YouTube terakhir: ${uiState.sharedYoutubeUrl}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                            }

                            AnimatedVisibility(visible = !uiState.statusNotice.isNullOrBlank()) {
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = AmberPending.copy(alpha = 0.14f),
                                    border = BorderStroke(1.dp, AmberPending.copy(alpha = 0.45f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = uiState.statusNotice.orEmpty(),
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = promptDraft,
                                onValueChange = { promptDraft = it },
                                label = { Text("Tanya Gemini atau tempel link YouTube") },
                                placeholder = { Text("https://youtube.com/... atau 'Apa yang ada di layar?'") },
                                singleLine = false,
                                maxLines = 3,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("input_youtube_or_prompt"),
                            )

                            Button(
                                onClick = {
                                    val text = promptDraft.trim()
                                    if (text.isNotEmpty()) {
                                        promptDraft = ""
                                        onSendPrompt(text)
                                    }
                                },
                                enabled = promptDraft.isNotBlank() && !isProcessingAi,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("btn_analyze_youtube"),
                            ) {
                                if (isProcessingAi) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Gemini Memproses...")
                                } else {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.Send,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Kirim ke Gemini")
                                }
                            }
                        }
                    }
                }

                // 4. Function Calling Tools & Live Activity Log
                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "Gemini Tools & Log Agen",
                                    style = MaterialTheme.typography.titleLarge,
                                )
                                if (displayedMessages.isNotEmpty()) {
                                    TextButton(
                                        onClick = onClearChat,
                                        modifier = Modifier.testTag("btn_clear_chat"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Reset")
                                    }
                                }
                            }

                            if (cloudMessagesState is FirestoreUiState.Error) {
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = CoralAlert.copy(alpha = 0.14f),
                                    border = BorderStroke(1.dp, CoralAlert.copy(alpha = 0.45f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = "Sinkronisasi cloud: ${cloudMessagesState.message}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = CoralAlert,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                GEMINI_TOOL_NAMES.forEach { toolName ->
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                    ) {
                                        Text(
                                            text = toolName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }

                            if (cloudMessagesState is FirestoreUiState.Loading && displayedMessages.isEmpty()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                    Text(
                                        text = "Memuat riwayat chat dari Firestore...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            } else if (displayedMessages.isEmpty()) {
                                Text(
                                    text = "Belum ada riwayat aksi. Aktifkan Floating Bubble dan beri perintah seperti \"Buka TikTok lalu scroll ke atas\" atau \"Lihat video YouTube ini dan jelaskan\".",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    displayedMessages.takeLast(6).forEach { msg ->
                                        val prefix = when (msg.sender) {
                                            ChatSender.USER -> "Anda"
                                            ChatSender.AI -> "Gemini"
                                            ChatSender.SYSTEM -> "Info"
                                        }
                                        Surface(
                                            shape = MaterialTheme.shapes.small,
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Column(modifier = Modifier.padding(10.dp)) {
                                                Text(
                                                    text = "$prefix: ${msg.text}",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    maxLines = 4,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (!msg.actionBadge.isNullOrBlank()) {
                                                    Spacer(modifier = Modifier.height(4.dp))
                                                    Text(
                                                        text = msg.actionBadge,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.primary,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountSyncStrip(
    displayName: String,
    email: String,
    isCloudSynced: Boolean,
    onSignOut: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(ElectricCyan.copy(alpha = 0.14f)),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AccountCircle,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(24.dp),
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = displayName.ifBlank { "Akun Google" },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isCloudSynced) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDone,
                            contentDescription = "Sinkronisasi Firestore aktif",
                            tint = EmeraldActive,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                if (email.isNotBlank()) {
                    Text(
                        text = email,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            OutlinedButton(
                onClick = onSignOut,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("btn_sign_out"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Logout,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Keluar",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun HeroControlCard(
    isOverlayRunning: Boolean,
    hasOverlayPermission: Boolean,
    accessibilityActive: Boolean,
    isScreenVisionActive: Boolean,
    isCursorActive: Boolean,
    isListening: Boolean,
    hasMicPermission: Boolean,
    onToggleFloatingBubble: () -> Unit,
    onToggleScreenVision: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = Color(0xFF10182F),
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.linearGradient(
                listOf(ElectricCyan.copy(alpha = 0.55f), IndigoAccent.copy(alpha = 0.45f)),
            ),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Canvas(modifier = Modifier.matchParentSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(ElectricCyan.copy(alpha = 0.18f), Color.Transparent),
                        center = Offset(size.width * 0.9f, size.height * 0.15f),
                        radius = size.width * 0.55f,
                    ),
                    radius = size.width * 0.55f,
                    center = Offset(size.width * 0.9f, size.height * 0.15f),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(ElectricCyan, IndigoAccent))),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = Color(0xFF0B1020),
                            modifier = Modifier.size(26.dp),
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "ScreenBubbleAI",
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color(0xFFF8FAFC),
                        )
                        Text(
                            text = "Asisten agentik Gemini Multimodal + Kursor Putih Otonom",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFF94A3B8),
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    ReadinessPill("Overlay", hasOverlayPermission, ElectricCyan, Modifier.weight(1f))
                    ReadinessPill("Kursor", accessibilityActive || isCursorActive, Color.White, Modifier.weight(1f))
                    ReadinessPill("Vision", isScreenVisionActive, EmeraldActive, Modifier.weight(1f))
                    ReadinessPill("Mic", hasMicPermission || isListening, CoralAlert, Modifier.weight(1f))
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Button(
                        onClick = onToggleFloatingBubble,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isOverlayRunning) CoralAlert else ElectricCyan,
                            contentColor = if (isOverlayRunning) Color.White else Color(0xFF0B1020),
                        ),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("toggle_bubble_button"),
                    ) {
                        Icon(
                            imageVector = if (isOverlayRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isOverlayRunning) "Hentikan Bubble" else "Aktifkan Bubble",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    OutlinedButton(
                        onClick = onToggleScreenVision,
                        border = BorderStroke(
                            1.dp,
                            if (isScreenVisionActive) EmeraldActive else ElectricCyan.copy(alpha = 0.5f),
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = if (isScreenVisionActive) EmeraldActive else Color(0xFFF1F5F9),
                        ),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .height(52.dp)
                            .testTag("hero_vision_button"),
                    ) {
                        Icon(
                            imageVector = if (isScreenVisionActive) Icons.Rounded.RemoveRedEye else Icons.Rounded.Mouse,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isScreenVisionActive) "Vision ON" else "Lihat Layar",
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReadinessPill(
    label: String,
    ready: Boolean,
    activeTint: Color,
    modifier: Modifier = Modifier,
) {
    val tint = if (ready) activeTint else AmberPending
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = tint.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.4f)),
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(tint),
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFFF1F5F9),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PermissionShortcutRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    isGranted: Boolean,
    buttonLabel: String,
    buttonTestTag: String,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    (if (isGranted) EmeraldActive else MaterialTheme.colorScheme.primary).copy(alpha = 0.14f),
                ),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isGranted) EmeraldActive else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    imageVector = if (isGranted) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = if (isGranted) EmeraldActive else AmberPending,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        OutlinedButton(
            onClick = onClick,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            modifier = Modifier
                .height(48.dp)
                .testTag(buttonTestTag),
        ) {
            Text(
                text = buttonLabel,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
