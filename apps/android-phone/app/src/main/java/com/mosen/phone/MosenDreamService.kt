package com.mosen.phone

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.service.dreams.DreamService
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Pure-black OLED living standby screensaver (Android DreamService) for Mosen Phone.
 * Renders frameless glowing white Mosen eyes directly on true OLED #000000 so bezels disappear,
 * with slow anti-burn-in pixel drift, natural blink, and live active task / call status.
 */
class MosenDreamService : DreamService() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var contentBox: LinearLayout? = null
    private var faceView: DreamEyesView? = null
    private var clockView: TextView? = null
    private var statusView: TextView? = null
    private var tickRunnable: Runnable? = null
    private var phase = 0.0

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = true
        isFullscreen = true
        isScreenBright = false

        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density + 0.5f).toInt()

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            setOnClickListener { wakeUp() }
        }

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val screenMin = min(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        val faceW = (screenMin * 0.72f).toInt().coerceIn(dp(160), dp(290))
        val faceH = (faceW * 0.52f).toInt()

        val face = DreamEyesView(this)
        box.addView(face, LinearLayout.LayoutParams(faceW, faceH))

        val clock = TextView(this).apply {
            setTextColor(Color.argb(180, 248, 250, 252))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            gravity = Gravity.CENTER
            letterSpacing = 0.08f
        }
        box.addView(
            clock,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(26) },
        )

        val status = TextView(this).apply {
            setTextColor(Color.argb(115, 148, 163, 184))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
        }
        box.addView(
            status,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(6) },
        )

        root.addView(
            box,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ),
        )

        contentBox = box
        faceView = face
        clockView = clock
        statusView = status
        setContentView(root)
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val density = resources.displayMetrics.density
        val driftRadiusPx = 14f * density

        val tick = object : Runnable {
            override fun run() {
                phase += 0.08
                contentBox?.translationX = (cos(phase * 0.15) * driftRadiusPx).toFloat()
                contentBox?.translationY = (sin(phase * 0.11) * driftRadiusPx).toFloat()

                clockView?.text = timeFmt.format(Date())
                val ui = PhoneTerminalEngine.get(applicationContext).state.value
                val busyCount = ui.bots.count { it.isBusy }
                statusView?.text = when {
                    ui.activeCall != null -> "通话中 · ${ui.activeCall.phoneNumber}"
                    ui.shellState.virtualDisplayActive ->
                        ui.shellState.virtualDisplayAppLabel ?: "后台操作中"
                    busyCount > 0 -> "$busyCount 个 Bot 正在干活"
                    ui.connected -> ""
                    else -> "等待连接"
                }
                faceView?.stepAmbient(
                    active = ui.activeCall != null || ui.shellState.virtualDisplayActive || busyCount > 0,
                )
                mainHandler.postDelayed(this, 1_000L)
            }
        }
        tickRunnable = tick
        mainHandler.post(tick)
    }

    override fun onDreamingStopped() {
        tickRunnable?.let { mainHandler.removeCallbacks(it) }
        tickRunnable = null
        super.onDreamingStopped()
    }

    private class DreamEyesView(context: Context) : View(context) {
        private val eyeRect = RectF()
        private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        private var blinkClosed = false
        private var tickCount = 0
        private var activeMood = false

        init {
            setLayerType(LAYER_TYPE_SOFTWARE, null)
        }

        fun stepAmbient(active: Boolean) {
            activeMood = active
            tickCount += 1
            if (tickCount % 4 == 0) {
                blinkClosed = true
                invalidate()
                postDelayed({
                    blinkClosed = false
                    invalidate()
                }, 130L)
            } else {
                invalidate()
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            val hScale = if (blinkClosed) 0.14f else 1f
            // Pure flat-matte crisp white Mosen eyes on pure OLED black (no glow haze)
            drawEye(canvas, cx = w * 0.31f, cy = h * 0.52f, ew = w * 0.28f, eh = h * 0.42f * hScale, deg = -3.7f)
            drawEye(canvas, cx = w * 0.69f, cy = h * 0.48f, ew = w * 0.268f, eh = h * 0.395f * hScale, deg = -3.3f)
        }

        private fun drawEye(canvas: Canvas, cx: Float, cy: Float, ew: Float, eh: Float, deg: Float) {
            val r = min(ew, eh) * 0.26f
            canvas.save()
            canvas.translate(cx, cy)
            canvas.rotate(deg)
            eyeRect.set(-ew / 2f, -eh / 2f, ew / 2f, eh / 2f)
            canvas.drawRoundRect(eyeRect, r, r, eyePaint)
            canvas.restore()
        }
    }
}
