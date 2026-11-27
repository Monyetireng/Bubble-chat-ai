package com.example.service

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Autonomous white mouse pointer overlay rendered via TYPE_ACCESSIBILITY_OVERLAY.
 * Non-touchable and non-focusable so genuine user touches pass right through.
 */
class VirtualCursorOverlay(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val density = context.resources.displayMetrics.density

    private val cursorView = VirtualCursorView(context)
    private val windowParams = WindowManager.LayoutParams(
        dpToPx(72),
        dpToPx(72),
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = 0
        y = 0
    }

    private var isAttached = false
    private var moveAnimator: ValueAnimator? = null
    private var currentTipX = 0f
    private var currentTipY = 0f

    private val idleParkRunnable = Runnable {
        parkToEdge()
    }

    fun attach() {
        mainHandler.post {
            if (isAttached) return@post
            val metrics = context.resources.displayMetrics
            currentTipX = (metrics.widthPixels - dpToPx(24)).toFloat()
            currentTipY = (metrics.heightPixels * 0.45f)
            updateWindowPosition(currentTipX, currentTipY)
            cursorView.alpha = 0f
            cursorView.visibility = View.GONE
            runCatching {
                windowManager.addView(cursorView, windowParams)
                isAttached = true
            }
        }
    }

    fun detach() {
        mainHandler.post {
            mainHandler.removeCallbacks(idleParkRunnable)
            moveAnimator?.cancel()
            cursorView.cancelAnimations()
            if (isAttached) {
                runCatching { windowManager.removeView(cursorView) }
                isAttached = false
            }
        }
    }

    suspend fun moveAndTap(
        targetX: Float,
        targetY: Float,
        durationMs: Long = 380L,
        onStateChanged: (Boolean) -> Unit = {},
    ) {
        onStateChanged(true)
        try {
            animateCursorPosition(targetX, targetY, durationMs)
            triggerClickRippleOnMain()
            // Brief visual beat so the user sees the click ripple on the target
            suspendDelay(140L)
            scheduleIdlePark()
        } finally {
            onStateChanged(false)
        }
    }

    suspend fun animateSwipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        moveToStartDurationMs: Long = 280L,
        swipeDurationMs: Long = 420L,
        onStateChanged: (Boolean) -> Unit = {},
        onDispatchSwipe: () -> Unit,
    ) {
        onStateChanged(true)
        try {
            animateCursorPosition(startX, startY, moveToStartDurationMs)
            triggerClickRippleOnMain()
            onDispatchSwipe()
            animateCursorPosition(endX, endY, swipeDurationMs)
            scheduleIdlePark()
        } finally {
            onStateChanged(false)
        }
    }

    private suspend fun animateCursorPosition(
        targetX: Float,
        targetY: Float,
        durationMs: Long,
    ) = suspendCancellableCoroutine { cont ->
        mainHandler.post {
            if (!isAttached) {
                if (cont.isActive) cont.resume(Unit)
                return@post
            }

            mainHandler.removeCallbacks(idleParkRunnable)
            moveAnimator?.cancel()

            if (cursorView.visibility != View.VISIBLE || cursorView.alpha < 0.95f) {
                cursorView.visibility = View.VISIBLE
                cursorView.animate().cancel()
                cursorView.animate().alpha(1f).setDuration(140L).start()
            }

            val startX = currentTipX
            val startY = currentTipY

            val animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = durationMs.coerceIn(120L, 900L)
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener { anim ->
                    val fraction = anim.animatedValue as Float
                    val nx = startX + (targetX - startX) * fraction
                    val ny = startY + (targetY - startY) * fraction
                    currentTipX = nx
                    currentTipY = ny
                    updateWindowPosition(nx, ny)
                }
                addListener(
                    object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            currentTipX = targetX
                            currentTipY = targetY
                            updateWindowPosition(targetX, targetY)
                            if (cont.isActive) cont.resume(Unit)
                        }

                        override fun onAnimationCancel(animation: Animator) {
                            if (cont.isActive) cont.resume(Unit)
                        }
                    },
                )
            }
            moveAnimator = animator
            animator.start()

            cont.invokeOnCancellation {
                mainHandler.post { animator.cancel() }
            }
        }
    }

    private fun triggerClickRippleOnMain() {
        mainHandler.post {
            if (isAttached) {
                cursorView.playClickRipple()
            }
        }
    }

    private fun scheduleIdlePark() {
        mainHandler.removeCallbacks(idleParkRunnable)
        mainHandler.postDelayed(idleParkRunnable, IDLE_PARK_DELAY_MS)
    }

    private fun parkToEdge() {
        if (!isAttached) return
        val metrics = context.resources.displayMetrics
        val targetX = (metrics.widthPixels - dpToPx(10)).toFloat()
        val startX = currentTipX
        val startY = currentTipY

        moveAnimator?.cancel()
        moveAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 320L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                currentTipX = startX + (targetX - startX) * f
                currentTipY = startY
                updateWindowPosition(currentTipX, currentTipY)
            }
            addListener(
                object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        cursorView.animate()
                            .alpha(0f)
                            .setDuration(240L)
                            .withEndAction {
                                cursorView.visibility = View.GONE
                            }
                            .start()
                    }
                },
            )
            start()
        }
    }

    private fun updateWindowPosition(tipX: Float, tipY: Float) {
        if (!isAttached) return
        val hotspotOffset = cursorView.hotspotOffsetPx
        windowParams.x = (tipX - hotspotOffset).toInt()
        windowParams.y = (tipY - hotspotOffset).toInt()
        runCatching {
            windowManager.updateViewLayout(cursorView, windowParams)
        }
    }

    private suspend fun suspendDelay(ms: Long) = suspendCancellableCoroutine<Unit> { cont ->
        val r = Runnable { if (cont.isActive) cont.resume(Unit) }
        mainHandler.postDelayed(r, ms)
        cont.invokeOnCancellation { mainHandler.removeCallbacks(r) }
    }

    private fun dpToPx(dp: Int): Int = (dp * density).toInt()

    companion object {
        private const val IDLE_PARK_DELAY_MS = 2600L
    }
}

private class VirtualCursorView(context: Context) : View(context) {

    private val density = context.resources.displayMetrics.density
    val hotspotOffsetPx: Float = 16f * density

    private var rippleProgress = 0f
    private var isRippling = false
    private var rippleAnimator: ValueAnimator? = null

    private val pointerPath = Path()

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(95, 0, 0, 0)
        style = Paint.Style.FILL
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeWidth = 2.0f * density
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }

    private val rippleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
    }

    private val rippleOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(140, 0, 0, 0)
        style = Paint.Style.STROKE
        strokeWidth = 4.2f * density
    }

    private val tipDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        buildArrowPath()
    }

    private fun buildArrowPath() {
        val ox = hotspotOffsetPx
        val oy = hotspotOffsetPx
        val s = density
        pointerPath.reset()
        pointerPath.moveTo(ox, oy)
        pointerPath.lineTo(ox, oy + 23f * s)
        pointerPath.lineTo(ox + 5.8f * s, oy + 17.8f * s)
        pointerPath.lineTo(ox + 10.6f * s, oy + 26.5f * s)
        pointerPath.lineTo(ox + 14.4f * s, oy + 24.6f * s)
        pointerPath.lineTo(ox + 9.6f * s, oy + 16.0f * s)
        pointerPath.lineTo(ox + 17.5f * s, oy + 15.6f * s)
        pointerPath.close()
    }

    fun playClickRipple() {
        rippleAnimator?.cancel()
        isRippling = true
        rippleProgress = 0f
        rippleAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 340L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                rippleProgress = anim.animatedValue as Float
                invalidate()
            }
            addListener(
                object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        isRippling = false
                        invalidate()
                    }
                },
            )
            start()
        }
    }

    fun cancelAnimations() {
        rippleAnimator?.cancel()
        isRippling = false
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        if (isRippling) {
            val radius = (4f + 16f * rippleProgress) * density
            val alpha = ((1f - rippleProgress) * 235f).toInt().coerceIn(0, 255)
            rippleOutlinePaint.alpha = (alpha * 0.55f).toInt()
            rippleStrokePaint.alpha = alpha
            tipDotPaint.alpha = alpha

            canvas.drawCircle(hotspotOffsetPx, hotspotOffsetPx, radius, rippleOutlinePaint)
            canvas.drawCircle(hotspotOffsetPx, hotspotOffsetPx, radius, rippleStrokePaint)
            canvas.drawCircle(hotspotOffsetPx, hotspotOffsetPx, 3.5f * density, tipDotPaint)
        }

        // Subtle drop shadow offset
        canvas.save()
        canvas.translate(1.8f * density, 2.2f * density)
        canvas.drawPath(pointerPath, shadowPaint)
        canvas.restore()

        // Crisp white pointer + black outline
        canvas.drawPath(pointerPath, fillPaint)
        canvas.drawPath(pointerPath, strokePaint)
    }
}
