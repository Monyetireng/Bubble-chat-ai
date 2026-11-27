package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.example.data.ChatStateHolder
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

data class ScreenElement(
    val index: Int,
    val viewType: String,
    val text: String,
    val contentDescription: String,
    val centerX: Int,
    val centerY: Int,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val resourceId: String = "",
)

class BubbleAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var virtualCursor: VirtualCursorOverlay? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
        virtualCursor = VirtualCursorOverlay(this).also { it.attach() }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Screen hierarchy is queried on-demand via getInteractiveElements()
    }

    override fun onInterrupt() {
        // Required override
    }

    override fun onUnbind(intent: Intent?): Boolean {
        cleanupService()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanupService()
        super.onDestroy()
    }

    private fun cleanupService() {
        virtualCursor?.detach()
        virtualCursor = null
        ChatStateHolder.setCursorActive(false)
        if (instance === this) {
            instance = null
        }
        _isConnected.value = false
    }

    fun getInteractiveElements(): List<ScreenElement> {
        val targetRoot = resolveTargetRootNode() ?: return emptyList()
        val results = mutableListOf<ScreenElement>()
        val bounds = Rect()

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > MAX_TREE_DEPTH || results.size >= MAX_ELEMENTS) return

            if (node.isVisibleToUser) {
                node.getBoundsInScreen(bounds)
                if (bounds.width() > 0 && bounds.height() > 0) {
                    val text = node.text?.toString()?.trim().orEmpty()
                    val desc = node.contentDescription?.toString()?.trim().orEmpty()
                    val clickable = node.isClickable
                    val editable = node.isEditable
                    val scrollable = node.isScrollable
                    val hasLabel = text.isNotEmpty() || desc.isNotEmpty()

                    if (clickable || editable || scrollable || hasLabel) {
                        val simpleType = node.className?.toString()
                            ?.substringAfterLast('.')
                            .orEmpty()
                            .ifEmpty { "View" }
                        val resId = node.viewIdResourceName
                            ?.substringAfterLast('/')
                            .orEmpty()

                        results.add(
                            ScreenElement(
                                index = results.size + 1,
                                viewType = simpleType,
                                text = text.take(120),
                                contentDescription = desc.take(120),
                                centerX = bounds.centerX(),
                                centerY = bounds.centerY(),
                                clickable = clickable,
                                editable = editable,
                                scrollable = scrollable,
                                resourceId = resId,
                            ),
                        )
                    }
                }
            }

            val childCount = node.childCount
            for (i in 0 until childCount) {
                if (results.size >= MAX_ELEMENTS) break
                traverse(node.getChild(i), depth + 1)
            }
        }

        traverse(targetRoot, 0)
        return results
    }

    fun formatElementsForAi(elements: List<ScreenElement> = getInteractiveElements()): String {
        if (elements.isEmpty()) {
            return "(Tidak ada elemen UI yang terbaca di layar saat ini)"
        }
        return buildString {
            elements.forEach { el ->
                val flags = buildList {
                    if (el.clickable) add("clickable")
                    if (el.editable) add("editable")
                    if (el.scrollable) add("scrollable")
                }.joinToString(",")
                append("[${el.index}] ${el.viewType}")
                if (el.text.isNotEmpty()) append(" text=\"${el.text.replace("\n", " ")}\"")
                if (el.contentDescription.isNotEmpty()) {
                    append(" desc=\"${el.contentDescription.replace("\n", " ")}\"")
                }
                if (el.resourceId.isNotEmpty()) append(" id=${el.resourceId}")
                if (flags.isNotEmpty()) append(" ($flags)")
                append(" center=(${el.centerX},${el.centerY})\n")
            }
        }.trimEnd()
    }

    /**
     * Moves the autonomous white cursor smoothly to (x, y), shows a click ripple,
     * and dispatches an Accessibility tap gesture.
     */
    suspend fun tapAt(x: Float, y: Float): Boolean {
        val safeX = x.coerceAtLeast(1f)
        val safeY = y.coerceAtLeast(1f)

        virtualCursor?.moveAndTap(
            targetX = safeX,
            targetY = safeY,
            durationMs = 380L,
            onStateChanged = { ChatStateHolder.setCursorActive(it) },
        )

        return dispatchTapGesture(safeX, safeY)
    }

    /**
     * Moves the autonomous white cursor along the swipe path while performing a screen swipe.
     * Supports "up", "down", "left", "right" (and Indonesian equivalents).
     */
    suspend fun swipe(direction: String): Boolean {
        val metrics = resources.displayMetrics
        val w = metrics.widthPixels.toFloat()
        val h = metrics.heightPixels.toFloat()

        val (x1, y1, x2, y2) = when (direction.trim().lowercase()) {
            "up", "atas", "scroll_down" -> arrayOf(w * 0.5f, h * 0.78f, w * 0.5f, h * 0.24f)
            "down", "bawah", "scroll_up" -> arrayOf(w * 0.5f, h * 0.28f, w * 0.5f, h * 0.80f)
            "left", "kiri" -> arrayOf(w * 0.85f, h * 0.5f, w * 0.15f, h * 0.5f)
            "right", "kanan" -> arrayOf(w * 0.15f, h * 0.5f, w * 0.85f, h * 0.5f)
            else -> arrayOf(w * 0.5f, h * 0.75f, w * 0.5f, h * 0.25f)
        }

        val swipeDuration = 400L
        var gestureDispatched = false

        val cursor = virtualCursor
        if (cursor != null) {
            cursor.animateSwipe(
                startX = x1,
                startY = y1,
                endX = x2,
                endY = y2,
                moveToStartDurationMs = 260L,
                swipeDurationMs = swipeDuration,
                onStateChanged = { ChatStateHolder.setCursorActive(it) },
                onDispatchSwipe = {
                    val path = Path().apply {
                        moveTo(x1, y1)
                        lineTo(x2, y2)
                    }
                    val stroke = GestureDescription.StrokeDescription(path, 0L, swipeDuration)
                    val gesture = GestureDescription.Builder().addStroke(stroke).build()
                    gestureDispatched = dispatchGesture(gesture, null, mainHandler)
                },
            )
            return gestureDispatched
        }

        return dispatchSwipeGesture(x1, y1, x2, y2, swipeDuration)
    }

    /**
     * Moves cursor to the input field (either at given coordinates or the active/first editable field),
     * taps it if needed, and sets the requested text via ACTION_SET_TEXT.
     */
    suspend fun inputText(text: String, x: Float? = null, y: Float? = null): Boolean {
        val root = resolveTargetRootNode()
        val targetNode = when {
            x != null && y != null -> root?.let { findEditableNodeAt(it, x.toInt(), y.toInt()) }
            else -> root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                ?: root?.let { findFirstEditableNode(it) }
        }

        val tapPoint: Pair<Float, Float>? = when {
            x != null && y != null -> x to y
            targetNode != null -> {
                val rect = Rect()
                targetNode.getBoundsInScreen(rect)
                if (rect.width() > 0 && rect.height() > 0) {
                    rect.centerX().toFloat() to rect.centerY().toFloat()
                } else {
                    null
                }
            }
            else -> null
        }

        if (tapPoint != null) {
            tapAt(tapPoint.first, tapPoint.second)
            delay(260L)
        }

        val refreshedRoot = resolveTargetRootNode() ?: return false
        val activeNode = refreshedRoot.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: tapPoint?.let { findEditableNodeAt(refreshedRoot, it.first.toInt(), it.second.toInt()) }
            ?: findFirstEditableNode(refreshedRoot)
            ?: return false

        return applyTextToNode(activeNode, text)
    }

    /**
     * Opens another Android app by package name or friendly app alias (e.g., TikTok, Discord, YouTube).
     */
    fun openApp(packageNameOrAlias: String): Boolean {
        val query = packageNameOrAlias.trim()
        if (query.isEmpty()) return false

        val candidatePackages = buildList {
            add(query)
            when (query.lowercase()) {
                "tiktok", "tik tok" -> {
                    add("com.zhiliaoapp.musically")
                    add("com.ss.android.ugc.trill")
                }
                "discord" -> add("com.discord")
                "youtube", "yt" -> add("com.google.android.youtube")
                "whatsapp", "wa" -> add("com.whatsapp")
                "instagram", "ig" -> add("com.instagram.android")
                "chrome" -> add("com.android.chrome")
                "spotify" -> add("com.spotify.music")
                "telegram" -> add("org.telegram.messenger")
                "settings", "pengaturan" -> add("com.android.settings")
            }
        }

        for (pkg in candidatePackages) {
            val launchIntent = packageManager.getLaunchIntentForPackage(pkg)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(launchIntent)
                return true
            }
        }

        // Fallback: search installed launcher activities by display label
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = packageManager.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
        val matched = activities.firstOrNull { resolveInfo ->
            val label = resolveInfo.loadLabel(packageManager).toString()
            label.equals(query, ignoreCase = true) ||
                label.contains(query, ignoreCase = true) ||
                resolveInfo.activityInfo.packageName.contains(query, ignoreCase = true)
        } ?: return false

        val intent = packageManager.getLaunchIntentForPackage(matched.activityInfo.packageName)
            ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
        return true
    }

    fun pressBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun pressHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    private suspend fun dispatchTapGesture(x: Float, y: Float): Boolean =
        suspendCancellableCoroutine { cont ->
            val path = Path().apply { moveTo(x, y) }
            val stroke = GestureDescription.StrokeDescription(path, 0L, 90L)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            val accepted = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
                mainHandler,
            )
            if (!accepted && cont.isActive) {
                cont.resume(false)
            }
        }

    private suspend fun dispatchSwipeGesture(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long,
    ): Boolean = suspendCancellableCoroutine { cont ->
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val accepted = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    if (cont.isActive) cont.resume(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    if (cont.isActive) cont.resume(false)
                }
            },
            mainHandler,
        )
        if (!accepted && cont.isActive) {
            cont.resume(false)
        }
    }

    private fun resolveTargetRootNode(): AccessibilityNodeInfo? {
        val activeRoot = rootInActiveWindow
        if (activeRoot != null && activeRoot.packageName?.toString() != packageName) {
            return activeRoot
        }

        val appWindows = windows
            ?.filter { win ->
                win.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                    win.root != null &&
                    win.root?.packageName?.toString() != packageName
            }
            ?.sortedByDescending { it.layer }

        return appWindows?.firstOrNull()?.root ?: activeRoot
    }

    private fun findEditableNodeAt(
        root: AccessibilityNodeInfo,
        x: Int,
        y: Int,
    ): AccessibilityNodeInfo? {
        val candidates = mutableListOf<Pair<AccessibilityNodeInfo, Int>>()
        val rect = Rect()

        fun scan(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > MAX_TREE_DEPTH) return
            if (node.isVisibleToUser && node.isEditable) {
                node.getBoundsInScreen(rect)
                if (rect.contains(x, y)) {
                    candidates.add(node to (rect.width() * rect.height()))
                }
            }
            for (i in 0 until node.childCount) {
                scan(node.getChild(i), depth + 1)
            }
        }

        scan(root, 0)
        return candidates.minByOrNull { it.second }?.first
    }

    private fun findFirstEditableNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        fun scan(node: AccessibilityNodeInfo?, depth: Int): AccessibilityNodeInfo? {
            if (node == null || depth > MAX_TREE_DEPTH) return null
            if (node.isVisibleToUser && node.isEditable) return node
            for (i in 0 until node.childCount) {
                val found = scan(node.getChild(i), depth + 1)
                if (found != null) return found
            }
            return null
        }
        return scan(root, 0)
    }

    private fun applyTextToNode(node: AccessibilityNodeInfo, text: String): Boolean {
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    companion object {
        private const val MAX_TREE_DEPTH = 30
        private const val MAX_ELEMENTS = 85

        @Volatile
        var instance: BubbleAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()
    }
}
