package com.alisalah.mind.data.agent

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

enum class OrbVisualState { IDLE, LISTENING, THINKING, ACTING, DONE, ERROR }

/**
 * Floating Yazan orb + live dynamic pill + animated gesture pointer/ripple/trail overlay.
 * Rendered via TYPE_ACCESSIBILITY_OVERLAY (zero SYSTEM_ALERT_WINDOW permission prompt).
 */
class FloatingOrbOverlay(
    private val context: Context,
    private val windowManager: WindowManager,
    private val onOrbTapped: () -> Unit,
    private val onOrbLongPressed: () -> Unit,
    private val onStopTapped: () -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val density = context.resources.displayMetrics.density

    private var orbRoot: FrameLayout? = null
    private var orbView: GlowingOrbView? = null
    private var orbParams: WindowManager.LayoutParams? = null

    private var pillRoot: LinearLayout? = null
    private var pillText: TextView? = null
    private var pillStopBtn: TextView? = null
    private var pillParams: WindowManager.LayoutParams? = null

    private var pointerView: ActionPointerOverlayView? = null
    private var pointerParams: WindowManager.LayoutParams? = null

    private var isAttached = false
    private var attachedToRightEdge = true
    private var currentState = OrbVisualState.IDLE
    private var pillAutoHideRunnable = Runnable { hidePill() }

    private fun dp(value: Float): Int = (value * density).toInt()

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        mainHandler.post {
            if (isAttached) return@post
            val dm = context.resources.displayMetrics
            val orbSize = dp(56f)

            // 1) Non-touchable full-screen animated pointer/ripple/trail canvas
            val pView = ActionPointerOverlayView(context)
            val pParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            )

            // 2) Live status pill + stop button
            val pill = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(22f).toFloat()
                    setColor(Color.argb(235, 18, 20, 26))
                    setStroke(dp(1f), Color.argb(120, 72, 160, 255))
                }
                visibility = View.GONE
            }
            val label = TextView(context).apply {
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                maxLines = 2
                maxWidth = dp(220f)
                ellipsize = TextUtils.TruncateAt.END
                text = "جاهز"
            }
            val stopBtn = TextView(context).apply {
                text = " ■ "
                setTextColor(Color.rgb(255, 92, 92))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setPadding(dp(10f), dp(4f), dp(6f), dp(4f))
                setOnClickListener { onStopTapped() }
                visibility = View.GONE
            }
            pill.addView(label)
            pill.addView(stopBtn)

            val pillLp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = dm.widthPixels - orbSize - dp(210f)
                y = (dm.heightPixels * 0.42f).toInt()
            }

            // 3) Floating Draggable Galaxy/One UI Orb
            val container = FrameLayout(context)
            val glowOrb = GlowingOrbView(context)
            container.addView(glowOrb, FrameLayout.LayoutParams(orbSize, orbSize))

            val lp = WindowManager.LayoutParams(
                orbSize,
                orbSize,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = dm.widthPixels - orbSize - dp(6f)
                y = (dm.heightPixels * 0.42f).toInt()
            }

            var initialX = 0
            var initialY = 0
            var touchStartX = 0f
            var touchStartY = 0f
            var moved = false
            var longPressTriggered = false
            val longPressRunnable = Runnable {
                if (!moved) {
                    longPressTriggered = true
                    onOrbLongPressed()
                }
            }

            container.setOnTouchListener { _, ev ->
                when (ev.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = lp.x
                        initialY = lp.y
                        touchStartX = ev.rawX
                        touchStartY = ev.rawY
                        moved = false
                        longPressTriggered = false
                        mainHandler.postDelayed(longPressRunnable, 550L)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (ev.rawX - touchStartX).toInt()
                        val dy = (ev.rawY - touchStartY).toInt()
                        if (abs(dx) > dp(8f) || abs(dy) > dp(8f)) {
                            moved = true
                            mainHandler.removeCallbacks(longPressRunnable)
                        }
                        if (moved) {
                            val maxX = context.resources.displayMetrics.widthPixels - orbSize
                            val maxY = context.resources.displayMetrics.heightPixels - orbSize - dp(40f)
                            lp.x = (initialX + dx).coerceIn(0, maxX.coerceAtLeast(0))
                            lp.y = (initialY + dy).coerceIn(dp(36f), maxY.coerceAtLeast(dp(36f)))
                            runCatching { windowManager.updateViewLayout(container, lp) }
                            repositionPill()
                        }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        mainHandler.removeCallbacks(longPressRunnable)
                        if (moved) {
                            snapOrbToNearestEdge()
                        } else if (!longPressTriggered) {
                            onOrbTapped()
                        }
                        true
                    }
                    else -> false
                }
            }

            runCatching {
                windowManager.addView(pView, pParams)
                windowManager.addView(pill, pillLp)
                windowManager.addView(container, lp)
                pointerView = pView
                pointerParams = pParams
                pillRoot = pill
                pillText = label
                pillStopBtn = stopBtn
                pillParams = pillLp
                orbRoot = container
                orbView = glowOrb
                orbParams = lp
                isAttached = true
            }
        }
    }

    fun hide() {
        mainHandler.post {
            mainHandler.removeCallbacks(pillAutoHideRunnable)
            if (!isAttached) return@post
            runCatching { orbRoot?.let { windowManager.removeView(it) } }
            runCatching { pillRoot?.let { windowManager.removeView(it) } }
            runCatching { pointerView?.let { windowManager.removeView(it) } }
            orbRoot = null
            orbView = null
            orbParams = null
            pillRoot = null
            pillText = null
            pillStopBtn = null
            pillParams = null
            pointerView = null
            pointerParams = null
            isAttached = false
        }
    }

    fun setChromeVisibleForScreenshot(visible: Boolean) {
        val v = if (visible) View.VISIBLE else View.INVISIBLE
        mainHandler.post {
            orbRoot?.visibility = v
            if (!visible) {
                pillRoot?.visibility = View.INVISIBLE
                pointerView?.visibility = View.INVISIBLE
            } else {
                pointerView?.visibility = View.VISIBLE
                if (currentState != OrbVisualState.IDLE) {
                    pillRoot?.visibility = View.VISIBLE
                }
            }
        }
    }

    fun updateState(state: OrbVisualState, statusMessage: String? = null, autoHideMs: Long? = null) {
        mainHandler.post {
            currentState = state
            orbView?.setVisualState(state)
            mainHandler.removeCallbacks(pillAutoHideRunnable)
            val pill = pillRoot ?: return@post
            val text = pillText ?: return@post
            val stop = pillStopBtn ?: return@post

            if (state == OrbVisualState.IDLE && statusMessage.isNullOrBlank()) {
                pill.visibility = View.GONE
                stop.visibility = View.GONE
                return@post
            }
            if (!statusMessage.isNullOrBlank()) {
                text.text = statusMessage
            }
            val showStop = state == OrbVisualState.LISTENING ||
                state == OrbVisualState.THINKING ||
                state == OrbVisualState.ACTING
            stop.visibility = if (showStop) View.VISIBLE else View.GONE
            pill.visibility = View.VISIBLE
            repositionPill()
            if (autoHideMs != null && autoHideMs > 0L) {
                mainHandler.postDelayed(pillAutoHideRunnable, autoHideMs)
            }
        }
    }

    fun setMicAmplitude(amplitude: Float) {
        mainHandler.post { orbView?.setAmplitude(amplitude) }
    }

    fun animateTap(x: Float, y: Float) {
        mainHandler.post { pointerView?.showTap(x, y) }
    }

    fun animateSwipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long) {
        mainHandler.post { pointerView?.showPath(listOf(x1 to y1, x2 to y2), durationMs) }
    }

    fun animatePath(points: List<Pair<Float, Float>>, durationMs: Long) {
        mainHandler.post { pointerView?.showPath(points, durationMs) }
    }

    private fun hidePill() {
        pillRoot?.visibility = View.GONE
        pillStopBtn?.visibility = View.GONE
        if (currentState == OrbVisualState.DONE || currentState == OrbVisualState.ERROR) {
            currentState = OrbVisualState.IDLE
            orbView?.setVisualState(OrbVisualState.IDLE)
        }
    }

    private fun snapOrbToNearestEdge() {
        val container = orbRoot ?: return
        val lp = orbParams ?: return
        val screenW = context.resources.displayMetrics.widthPixels
        val orbSize = dp(56f)
        val targetX = if (lp.x + orbSize / 2 < screenW / 2) {
            attachedToRightEdge = false
            dp(6f)
        } else {
            attachedToRightEdge = true
            screenW - orbSize - dp(6f)
        }
        val anim = ValueAnimator.ofInt(lp.x, targetX).apply {
            duration = 190L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                lp.x = it.animatedValue as Int
                runCatching { windowManager.updateViewLayout(container, lp) }
                repositionPill()
            }
        }
        anim.start()
    }

    private fun repositionPill() {
        val pill = pillRoot ?: return
        val pLp = pillParams ?: return
        val oLp = orbParams ?: return
        val orbSize = dp(56f)
        pill.measure(
            View.MeasureSpec.makeMeasureSpec(dp(260f), View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(dp(80f), View.MeasureSpec.AT_MOST)
        )
        val pillW = pill.measuredWidth.coerceAtLeast(dp(64f))
        val pillH = pill.measuredHeight.coerceAtLeast(dp(36f))
        val screenW = context.resources.displayMetrics.widthPixels

        pLp.x = if (attachedToRightEdge) {
            (oLp.x - pillW - dp(8f)).coerceAtLeast(dp(8f))
        } else {
            (oLp.x + orbSize + dp(8f)).coerceAtMost((screenW - pillW - dp(8f)).coerceAtLeast(dp(8f)))
        }
        pLp.y = oLp.y + (orbSize - pillH) / 2
        runCatching { windowManager.updateViewLayout(pill, pLp) }
    }

    private class GlowingOrbView(context: Context) : View(context) {
        private var state = OrbVisualState.IDLE
        private var pulsePhase = 0f
        private var amplitude = 0f
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1350L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            addUpdateListener {
                pulsePhase = it.animatedValue as Float
                invalidate()
            }
        }

        init {
            animator.start()
        }

        fun setVisualState(newState: OrbVisualState) {
            state = newState
            if (newState == OrbVisualState.IDLE) amplitude = 0f
            invalidate()
        }

        fun setAmplitude(amp: Float) {
            amplitude = amp.coerceIn(0f, 1f)
            invalidate()
        }

        override fun onDetachedFromWindow() {
            animator.cancel()
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val baseR = minOf(width, height) * 0.36f
            val extra = when (state) {
                OrbVisualState.LISTENING -> baseR * (0.14f * pulsePhase + 0.28f * amplitude)
                OrbVisualState.THINKING, OrbVisualState.ACTING -> baseR * (0.16f * pulsePhase)
                else -> baseR * 0.04f * pulsePhase
            }
            val (c1, c2, glow) = when (state) {
                OrbVisualState.IDLE -> Triple(Color.rgb(24, 118, 255), Color.rgb(112, 82, 255), Color.argb(110, 48, 130, 255))
                OrbVisualState.LISTENING -> Triple(Color.rgb(0, 200, 255), Color.rgb(34, 134, 255), Color.argb(175, 0, 210, 255))
                OrbVisualState.THINKING -> Triple(Color.rgb(138, 86, 255), Color.rgb(66, 133, 255), Color.argb(165, 138, 86, 255))
                OrbVisualState.ACTING -> Triple(Color.rgb(255, 128, 36), Color.rgb(255, 58, 72), Color.argb(185, 255, 110, 40))
                OrbVisualState.DONE -> Triple(Color.rgb(19, 178, 96), Color.rgb(0, 148, 120), Color.argb(150, 19, 178, 96))
                OrbVisualState.ERROR -> Triple(Color.rgb(235, 68, 68), Color.rgb(185, 38, 52), Color.argb(160, 235, 68, 68))
            }

            // Outer soft glow halo
            ringPaint.shader = RadialGradient(cx, cy, baseR + extra + baseR * 0.42f, glow, Color.TRANSPARENT, Shader.TileMode.CLAMP)
            canvas.drawCircle(cx, cy, baseR + extra + baseR * 0.35f, ringPaint)

            // Main glossy sphere
            corePaint.shader = LinearGradient(cx - baseR, cy - baseR, cx + baseR, cy + baseR, c1, c2, Shader.TileMode.CLAMP)
            canvas.drawCircle(cx, cy, baseR + extra * 0.35f, corePaint)

            // Minimal Galaxy-style 4-point sparkle in center
            val sr = baseR * (0.42f + 0.08f * pulsePhase)
            val star = Path().apply {
                moveTo(cx, cy - sr)
                quadTo(cx, cy, cx + sr, cy)
                quadTo(cx, cy, cx, cy + sr)
                quadTo(cx, cy, cx - sr, cy)
                quadTo(cx, cy, cx, cy - sr)
                close()
            }
            canvas.drawPath(star, iconPaint)
        }
    }

    private class ActionPointerOverlayView(context: Context) : View(context) {
        private var tapX = -1f
        private var tapY = -1f
        private var tapProgress = 1f
        private var activePath: Path? = null
        private var trailProgress = 1f
        private var cursorX = -1f
        private var cursorY = -1f

        private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 9f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        fun showTap(x: Float, y: Float) {
            tapX = x
            tapY = y
            tapProgress = 0f
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 420L
                addUpdateListener {
                    tapProgress = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun showPath(points: List<Pair<Float, Float>>, durationMs: Long) {
            if (points.size < 2) return
            val path = Path().apply {
                moveTo(points.first().first, points.first().second)
                for (i in 1 until points.size) {
                    lineTo(points[i].first, points[i].second)
                }
            }
            activePath = path
            trailProgress = 0f
            val measure = android.graphics.PathMeasure(path, false)
            val pos = FloatArray(2)
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = durationMs.coerceIn(180L, 1_800L)
                addUpdateListener {
                    trailProgress = it.animatedValue as Float
                    measure.getPosTan(measure.length * trailProgress, pos, null)
                    cursorX = pos[0]
                    cursorY = pos[1]
                    invalidate()
                }
                start()
            }
        }

        override fun onDraw(canvas: Canvas) {
            if (tapProgress < 1f && tapX >= 0f) {
                val alpha = ((1f - tapProgress) * 235).toInt().coerceIn(0, 255)
                val radius = 16f + 56f * tapProgress
                ripplePaint.color = Color.argb(alpha, 0, 210, 255)
                canvas.drawCircle(tapX, tapY, radius, ripplePaint)
                dotPaint.color = Color.argb(alpha, 255, 255, 255)
                canvas.drawCircle(tapX, tapY, 12f * (1f - tapProgress * 0.4f), dotPaint)
            }
            val p = activePath
            if (p != null && trailProgress < 1f) {
                val alpha = ((1f - trailProgress * 0.7f) * 220).toInt().coerceIn(0, 255)
                trailPaint.color = Color.argb(alpha, 255, 110, 48)
                canvas.drawPath(p, trailPaint)
                if (cursorX >= 0f) {
                    dotPaint.color = Color.argb(alpha, 255, 255, 255)
                    canvas.drawCircle(cursorX, cursorY, 14f, dotPaint)
                }
            }
        }
    }
}
