package com.example.service

import android.view.MotionEvent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.RemoveRedEye
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.ChatMessage
import com.example.data.ChatSender
import com.example.ui.theme.AmberPending
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldActive
import com.example.ui.theme.IndigoAccent
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PlusJakartaSansFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily
import kotlin.math.abs

@Composable
fun FloatingOverlayContent(
    isExpanded: Boolean,
    isGesturePassThrough: Boolean,
    messages: List<ChatMessage>,
    partialSpeechText: String,
    isListening: Boolean,
    isScreenVisionActive: Boolean,
    isCursorActive: Boolean,
    isProcessingAi: Boolean,
    isAccessibilityConnected: Boolean,
    speechStatusNote: String?,
    onBubbleTap: () -> Unit,
    onBubbleDragStart: () -> Unit,
    onBubbleDragDelta: (dx: Float, dy: Float) -> Unit,
    onBubbleDragEnd: () -> Unit,
    onHeaderDragStart: () -> Unit,
    onHeaderDragDelta: (dx: Float, dy: Float) -> Unit,
    onMinimize: () -> Unit,
    onCloseService: () -> Unit,
    onToggleMic: () -> Unit,
    onToggleVision: () -> Unit,
    onSendCommand: (String) -> Unit,
) {
    if (!isExpanded) {
        FloatingBubbleOrb(
            isListening = isListening,
            isScreenVisionActive = isScreenVisionActive,
            isCursorActive = isCursorActive,
            isProcessingAi = isProcessingAi,
            onTap = onBubbleTap,
            onDragStart = onBubbleDragStart,
            onDragDelta = onBubbleDragDelta,
            onDragEnd = onBubbleDragEnd,
        )
    } else {
        ExpandedMiniChatOverlay(
            isGesturePassThrough = isGesturePassThrough,
            messages = messages,
            partialSpeechText = partialSpeechText,
            isListening = isListening,
            isScreenVisionActive = isScreenVisionActive,
            isCursorActive = isCursorActive,
            isProcessingAi = isProcessingAi,
            isAccessibilityConnected = isAccessibilityConnected,
            speechStatusNote = speechStatusNote,
            onHeaderDragStart = onHeaderDragStart,
            onHeaderDragDelta = onHeaderDragDelta,
            onMinimize = onMinimize,
            onCloseService = onCloseService,
            onToggleMic = onToggleMic,
            onToggleVision = onToggleVision,
            onSendCommand = onSendCommand,
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun FloatingBubbleOrb(
    isListening: Boolean,
    isScreenVisionActive: Boolean,
    isCursorActive: Boolean,
    isProcessingAi: Boolean,
    onTap: () -> Unit,
    onDragStart: () -> Unit,
    onDragDelta: (dx: Float, dy: Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "bubble_pulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(850, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse_alpha",
    )

    var downRawX by remember { mutableFloatStateOf(0f) }
    var downRawY by remember { mutableFloatStateOf(0f) }
    var hasDragged by remember { mutableStateOf(false) }

    val borderBrush = when {
        isCursorActive -> Brush.linearGradient(listOf(Color.White, ElectricCyan))
        isListening -> Brush.linearGradient(listOf(CoralAlert, ElectricCyan))
        isScreenVisionActive -> Brush.linearGradient(listOf(EmeraldActive, ElectricCyan))
        else -> Brush.linearGradient(listOf(ElectricCyan.copy(alpha = 0.85f), IndigoAccent))
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(66.dp)
            .padding(4.dp)
            .shadow(elevation = 10.dp, shape = CircleShape, spotColor = ElectricCyan)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF1A284C), DeepNavy),
                ),
            )
            .border(width = 2.2.dp, brush = borderBrush, shape = CircleShape)
            .pointerInteropFilter { event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawX = event.rawX
                        downRawY = event.rawY
                        hasDragged = false
                        onDragStart()
                        true
                    }

                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - downRawX
                        val dy = event.rawY - downRawY
                        if (!hasDragged && (abs(dx) > 12f || abs(dy) > 12f)) {
                            hasDragged = true
                        }
                        if (hasDragged) {
                            onDragDelta(dx, dy)
                        }
                        true
                    }

                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (hasDragged) {
                            onDragEnd()
                        } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                            onTap()
                        }
                        true
                    }

                    else -> false
                }
            }
            .testTag("floating_bubble_orb"),
    ) {
        when {
            isProcessingAi -> CircularProgressIndicator(
                modifier = Modifier.size(30.dp),
                strokeWidth = 2.5.dp,
                color = ElectricCyan,
            )

            isCursorActive -> Icon(
                imageVector = Icons.Rounded.Mouse,
                contentDescription = stringResource(R.string.cd_bubble_icon),
                tint = Color.White,
                modifier = Modifier.size(26.dp),
            )

            isListening -> Icon(
                imageVector = Icons.Rounded.Mic,
                contentDescription = stringResource(R.string.cd_bubble_icon),
                tint = CoralAlert,
                modifier = Modifier.size(26.dp),
            )

            else -> Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = stringResource(R.string.cd_bubble_icon),
                tint = ElectricCyan,
                modifier = Modifier.size(26.dp),
            )
        }

        // Corner indicator dots for active modes (Vision = emerald, Mic = coral, Cursor = white)
        if (isScreenVisionActive || isListening || isCursorActive) {
            val dotColor = when {
                isCursorActive -> Color.White
                isListening -> CoralAlert
                else -> EmeraldActive
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dotColor.copy(alpha = pulseAlpha)),
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ExpandedMiniChatOverlay(
    isGesturePassThrough: Boolean,
    messages: List<ChatMessage>,
    partialSpeechText: String,
    isListening: Boolean,
    isScreenVisionActive: Boolean,
    isCursorActive: Boolean,
    isProcessingAi: Boolean,
    isAccessibilityConnected: Boolean,
    speechStatusNote: String?,
    onHeaderDragStart: () -> Unit,
    onHeaderDragDelta: (dx: Float, dy: Float) -> Unit,
    onMinimize: () -> Unit,
    onCloseService: () -> Unit,
    onToggleMic: () -> Unit,
    onToggleVision: () -> Unit,
    onSendCommand: (String) -> Unit,
) {
    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size, partialSpeechText) {
        val totalItems = messages.size + if (partialSpeechText.isNotBlank()) 1 else 0
        if (totalItems > 0) {
            listState.animateScrollToItem(totalItems - 1)
        }
    }

    var headerDownRawX by remember { mutableFloatStateOf(0f) }
    var headerDownRawY by remember { mutableFloatStateOf(0f) }

    val panelAlpha = if (isGesturePassThrough) 0.36f else 0.89f

    Surface(
        modifier = Modifier
            .width(326.dp)
            .heightIn(min = 290.dp, max = 420.dp)
            .testTag("expanded_overlay_window"),
        shape = RoundedCornerShape(22.dp),
        color = Color(0xFF0E1528).copy(alpha = panelAlpha),
        border = BorderStroke(
            width = 1.2.dp,
            brush = Brush.linearGradient(
                listOf(
                    ElectricCyan.copy(alpha = 0.6f),
                    IndigoAccent.copy(alpha = 0.5f),
                ),
            ),
        ),
        shadowElevation = 14.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Draggable Header Bar (drag handle isolated from Minimize & Close buttons)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF16203C).copy(alpha = 0.94f))
                    .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .pointerInteropFilter { event ->
                            when (event.actionMasked) {
                                MotionEvent.ACTION_DOWN -> {
                                    headerDownRawX = event.rawX
                                    headerDownRawY = event.rawY
                                    onHeaderDragStart()
                                    true
                                }

                                MotionEvent.ACTION_MOVE -> {
                                    onHeaderDragDelta(
                                        event.rawX - headerDownRawX,
                                        event.rawY - headerDownRawY,
                                    )
                                    true
                                }

                                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> true

                                else -> false
                            }
                        }
                        .padding(vertical = 4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DragIndicator,
                        contentDescription = null,
                        tint = Color(0xFF64748B),
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                if (isAccessibilityConnected) EmeraldActive else AmberPending,
                            ),
                    )
                    Spacer(modifier = Modifier.width(7.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "ScreenBubbleAI",
                            color = Color(0xFFF1F5F9),
                            fontFamily = SpaceGroteskFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = when {
                                isCursorActive -> "Menggerakkan Kursor..."
                                isProcessingAi -> "Gemini sedang berpikir..."
                                isListening -> "Mendengarkan suara..."
                                isScreenVisionActive -> "Melihat Layar aktif"
                                isAccessibilityConnected -> "Gemini & Kursor siap"
                                else -> "Aksesibilitas belum aktif"
                            },
                            color = when {
                                isCursorActive -> Color.White
                                isProcessingAi -> ElectricCyan
                                isListening -> CoralAlert
                                isScreenVisionActive -> EmeraldActive
                                isAccessibilityConnected -> EmeraldActive
                                else -> AmberPending
                            },
                            fontFamily = PlusJakartaSansFontFamily,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                IconButton(
                    onClick = onMinimize,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("overlay_minimize_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloseFullscreen,
                        contentDescription = stringResource(R.string.cd_minimize_overlay),
                        tint = Color(0xFFCBD5E1),
                        modifier = Modifier.size(20.dp),
                    )
                }

                IconButton(
                    onClick = onCloseService,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("overlay_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_close_overlay),
                        tint = Color(0xFF94A3B8),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // Live Status Indicator Strip + Quick "Lihat Layar" Toggle
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF10182E).copy(alpha = 0.9f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                OverlayStatusChip(
                    label = "Dengar",
                    active = isListening,
                    activeColor = CoralAlert,
                )
                OverlayStatusChip(
                    label = "Lihat Layar",
                    active = isScreenVisionActive,
                    activeColor = EmeraldActive,
                )
                OverlayStatusChip(
                    label = "Kursor",
                    active = isCursorActive,
                    activeColor = Color.White,
                )

                Spacer(modifier = Modifier.weight(1f))

                // Quick Toggle Button for "Lihat Layar" (MediaProjection)
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isScreenVisionActive) EmeraldActive.copy(alpha = 0.2f) else Color(0xFF1E294A),
                    border = BorderStroke(
                        1.dp,
                        if (isScreenVisionActive) EmeraldActive else ElectricCyan.copy(alpha = 0.35f),
                    ),
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onToggleVision)
                        .testTag("overlay_vision_toggle"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                    ) {
                        Icon(
                            imageVector = if (isScreenVisionActive) {
                                Icons.Rounded.RemoveRedEye
                            } else {
                                Icons.Rounded.VisibilityOff
                            },
                            contentDescription = stringResource(R.string.cd_vision_toggle),
                            tint = if (isScreenVisionActive) EmeraldActive else Color(0xFF94A3B8),
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isScreenVisionActive) "Vision ON" else "Vision OFF",
                            color = if (isScreenVisionActive) EmeraldActive else Color(0xFFCBD5E1),
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            if (!speechStatusNote.isNullOrBlank()) {
                Text(
                    text = speechStatusNote,
                    color = AmberPending,
                    fontSize = 11.sp,
                    fontFamily = PlusJakartaSansFontFamily,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AmberPending.copy(alpha = 0.12f))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }

            // Real-time Chat History
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = true)
                    .heightIn(min = 135.dp, max = 235.dp),
            ) {
                if (messages.isEmpty() && partialSpeechText.isBlank()) {
                    item {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 20.dp, horizontal = 10.dp),
                        ) {
                            Text(
                                text = "Aktifkan 'Vision ON' untuk melihat layar/YouTube, lalu ketuk mikrofon atau ketik perintah (misal: \"Scroll TikTok\", \"Buka Discord & balas halo\").",
                                color = Color(0xFF94A3B8),
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                fontFamily = PlusJakartaSansFontFamily,
                            )
                        }
                    }
                }

                items(messages, key = { it.id }) { msg ->
                    OverlayChatBubble(message = msg)
                }

                if (partialSpeechText.isNotBlank()) {
                    item(key = "partial_live_speech") {
                        Row(
                            horizontalArrangement = Arrangement.End,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(14.dp, 4.dp, 14.dp, 14.dp),
                                color = IndigoAccent.copy(alpha = 0.35f),
                                border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.5f)),
                            ) {
                                Text(
                                    text = "$partialSpeechText ...",
                                    color = Color(0xFFE0F2FE),
                                    fontSize = 12.sp,
                                    fontStyle = FontStyle.Italic,
                                    fontFamily = PlusJakartaSansFontFamily,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Bottom Input & Mic Control Bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF131B33).copy(alpha = 0.94f))
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            ) {
                val micBg by animateColorAsState(
                    targetValue = if (isListening) CoralAlert else Color(0xFF1E294A),
                    label = "mic_bg",
                )

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(micBg)
                        .border(
                            width = 1.dp,
                            color = if (isListening) CoralAlert else ElectricCyan.copy(alpha = 0.4f),
                            shape = CircleShape,
                        )
                        .clickable(onClick = onToggleMic)
                        .testTag("overlay_mic_toggle"),
                ) {
                    Icon(
                        imageVector = if (isListening) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                        contentDescription = stringResource(R.string.cd_mic_toggle),
                        tint = if (isListening) Color.White else ElectricCyan,
                        modifier = Modifier.size(22.dp),
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Box(
                    contentAlignment = Alignment.CenterStart,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF0A0F1F).copy(alpha = 0.85f))
                        .border(1.dp, Color(0xFF2B3960), RoundedCornerShape(16.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    if (inputText.isEmpty()) {
                        Text(
                            text = "Ngobrol atau perintah layar...",
                            color = Color(0xFF64748B),
                            fontSize = 12.sp,
                            fontFamily = PlusJakartaSansFontFamily,
                        )
                    }
                    BasicTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = Color(0xFFF8FAFC),
                            fontSize = 13.sp,
                            fontFamily = PlusJakartaSansFontFamily,
                        ),
                        cursorBrush = SolidColor(ElectricCyan),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                val trimmed = inputText.trim()
                                if (trimmed.isNotEmpty() && !isProcessingAi) {
                                    inputText = ""
                                    onSendCommand(trimmed)
                                }
                            },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("overlay_text_input"),
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(
                            if (inputText.isNotBlank() && !isProcessingAi) ElectricCyan else Color(0xFF1E294A),
                        )
                        .clickable(enabled = inputText.isNotBlank() && !isProcessingAi) {
                            val trimmed = inputText.trim()
                            if (trimmed.isNotEmpty()) {
                                inputText = ""
                                onSendCommand(trimmed)
                            }
                        }
                        .testTag("overlay_send_button"),
                ) {
                    if (isProcessingAi) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = ElectricCyan,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = stringResource(R.string.cd_send_message),
                            tint = if (inputText.isNotBlank()) DeepNavy else Color(0xFF64748B),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OverlayStatusChip(
    label: String,
    active: Boolean,
    activeColor: Color,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) activeColor.copy(alpha = 0.16f) else Color(0xFF18223D))
            .padding(horizontal = 6.dp, vertical = 3.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (active) activeColor else Color(0xFF475569)),
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            color = if (active) Color(0xFFF8FAFC) else Color(0xFF64748B),
            fontFamily = PlusJakartaSansFontFamily,
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun OverlayChatBubble(message: ChatMessage) {
    val isUser = message.sender == ChatSender.USER
    val isSystem = message.sender == ChatSender.SYSTEM

    Row(
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Surface(
            shape = if (isUser) {
                RoundedCornerShape(14.dp, 4.dp, 14.dp, 14.dp)
            } else {
                RoundedCornerShape(4.dp, 14.dp, 14.dp, 14.dp)
            },
            color = when {
                isUser -> IndigoAccent.copy(alpha = 0.85f)
                isSystem -> CoralAlert.copy(alpha = 0.18f)
                else -> Color(0xFF192442).copy(alpha = 0.92f)
            },
            border = when {
                isSystem -> BorderStroke(1.dp, CoralAlert.copy(alpha = 0.45f))
                !isUser -> BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.25f))
                else -> null
            },
            modifier = Modifier.width(256.dp),
        ) {
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                Text(
                    text = message.text,
                    color = if (isSystem) Color(0xFFFECDD3) else Color(0xFFF8FAFC),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontFamily = PlusJakartaSansFontFamily,
                )
                if (!message.actionBadge.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = message.actionBadge,
                        color = ElectricCyan,
                        fontSize = 10.sp,
                        fontFamily = JetBrainsMonoFontFamily,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(ElectricCyan.copy(alpha = 0.12f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}
