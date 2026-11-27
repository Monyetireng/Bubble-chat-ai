package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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

class ScreenControlService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Screen elements are read on-demand via getScreenElements() when commands arrive.
    }

    override fun onInterrupt() {
        // Required override; no-op.
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        _isConnected.value = false
        super.onDestroy()
    }

    /**
     * Reads interactive and informational UI elements from the currently active target window,
     * excluding this app's floating overlay window when another app is active underneath.
     */
    fun getScreenElements(): List<ScreenElement> {
        val targetRoot = resolveTargetRootNode() ?: return emptyList()
        val results = mutableListOf<ScreenElement>()
        val bounds = Rect()

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > MAX_TREE_DEPTH || results.size >= MAX_ELEMENTS) return

            if (node.isVisibleToUser) {
                node.getBoundsInScreen(bounds)
                val width = bounds.width()
                val height = bounds.height()
                if (width > 0 && height > 0) {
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

    fun formatElementsForPrompt(elements: List<ScreenElement>): String {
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

    fun tap(x: Int, y: Int, onResult: ((Boolean) -> Unit)? = null): Boolean {
        val safeX = x.coerceAtLeast(1).toFloat()
        val safeY = y.coerceAtLeast(1).toFloat()
        val path = Path().apply { moveTo(safeX, safeY) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 90L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    onResult?.invoke(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    onResult?.invoke(false)
                }
            },
            mainHandler,
        )
    }

    fun swipe(
        x1: Int,
        y1: Int,
        x2: Int,
        y2: Int,
        duration: Long = 350L,
        onResult: ((Boolean) -> Unit)? = null,
    ): Boolean {
        val safeX1 = x1.coerceAtLeast(1).toFloat()
        val safeY1 = y1.coerceAtLeast(1).toFloat()
        val safeX2 = x2.coerceAtLeast(1).toFloat()
        val safeY2 = y2.coerceAtLeast(1).toFloat()
        val safeDuration = duration.coerceIn(60L, 2000L)

        val path = Path().apply {
            moveTo(safeX1, safeY1)
            lineTo(safeX2, safeY2)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, safeDuration)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    onResult?.invoke(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    onResult?.invoke(false)
                }
            },
            mainHandler,
        )
    }

    fun inputText(x: Int, y: Int, text: String, onResult: ((Boolean) -> Unit)? = null) {
        val root = resolveTargetRootNode()
        val directNode = root?.let { findEditableNodeAt(it, x, y) }

        if (directNode != null) {
            val ok = applyTextToNode(directNode, text)
            if (ok) {
                onResult?.invoke(true)
                return
            }
        }

        // Tap first to focus the field, then set text once focused.
        tap(x, y) { tapped ->
            if (!tapped) {
                onResult?.invoke(false)
                return@tap
            }
            mainHandler.postDelayed({
                val refreshedRoot = resolveTargetRootNode()
                val focused = refreshedRoot?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                    ?: refreshedRoot?.let { findEditableNodeAt(it, x, y) }
                val applied = focused != null && applyTextToNode(focused, text)
                onResult?.invoke(applied)
            }, 300L)
        }
    }

    fun pressBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun pressHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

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
                    val area = rect.width() * rect.height()
                    candidates.add(node to area)
                }
            }
            for (i in 0 until node.childCount) {
                scan(node.getChild(i), depth + 1)
            }
        }

        scan(root, 0)
        return candidates.minByOrNull { it.second }?.first
            ?: root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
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
        var instance: ScreenControlService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()
    }
}
