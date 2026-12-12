package com.mosen.phone

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.mosen.phone.shell.ShellHelperClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Draggable, non-focus-stealing floating mini preview window ("旁边小窗预览") showing Mosen's
 * background Virtual Display in real time while the user continues using their main screen.
 *
 * Supports one-tap collapse to an edge badge, one-tap "接管" (moves the virtual-display app straight
 * onto the main screen), and one-tap "关闭" (destroys the virtual display).
 */
class VirtualDisplayOverlay(private val appContext: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager

    @Volatile private var showing = false
    @Volatile private var collapsed = false
    @Volatile private var currentTitle = "虚拟屏"

    private var rootView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var expandedCard: View? = null
    private var collapsedPill: View? = null
    private var titleView: TextView? = null
    private var previewImage: ImageView? = null
    private var placeholderText: TextView? = null
    private var liveDotView: View? = null
    private var cardBgView: View? = null
    private var pollJob: Job? = null
    @Volatile private var currentBitmap: android.graphics.Bitmap? = null
    @Volatile private var lastFrameSeq: Long = 0L
    @Volatile private var alertTakeover: Boolean = false

    fun show(appLabel: String? = null) {
        if (!appLabel.isNullOrBlank()) {
            currentTitle = appLabel
        }
        scope.launch {
            if (!ensureOverlayPermission()) {
                Log.w(TAG, "SYSTEM_ALERT_WINDOW permission not granted; skipping floating preview")
                return@launch
            }
            mainHandler.post {
                if (showing) {
                    updateTitleOnMain(currentTitle)
                    if (collapsed) {
                        setCollapsedOnMain(false)
                    }
                    ensurePolling()
                    return@post
                }
                attachOverlayOnMain()
            }
        }
    }

    fun updateTitle(appLabel: String?) {
        if (appLabel.isNullOrBlank()) return
        currentTitle = appLabel
        mainHandler.post { updateTitleOnMain(appLabel) }
    }

    fun setAlertState(needsTakeover: Boolean, hint: String? = null) {
        alertTakeover = needsTakeover
        if (!hint.isNullOrBlank()) currentTitle = hint
        mainHandler.post {
            titleView?.text = currentTitle
            val density = appContext.resources.displayMetrics.density
            fun dp(v: Int): Int = (v * density + 0.5f).toInt()
            cardBgView?.background = GradientDrawable().apply {
                setColor(Color.parseColor("#EE0B111C"))
                cornerRadius = dp(20).toFloat()
                setStroke(
                    dp(if (needsTakeover) 2 else 1),
                    Color.parseColor(if (needsTakeover) "#F59E0B" else "#2A364B"),
                )
            }
            liveDotView?.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor(if (needsTakeover) "#F59E0B" else "#22C55E"))
            }
            if (needsTakeover && collapsed) {
                setCollapsedOnMain(false)
            }
        }
    }

    fun dismiss() {
        pollJob?.cancel()
        pollJob = null
        lastFrameSeq = 0L
        alertTakeover = false
        mainHandler.post {
            val view = rootView
            if (view != null) {
                runCatching { windowManager?.removeViewImmediate(view) }
            }
            previewImage?.setImageDrawable(null)
            currentBitmap?.let { bmp -> runCatching { if (!bmp.isRecycled) bmp.recycle() } }
            currentBitmap = null
            rootView = null
            layoutParams = null
            expandedCard = null
            collapsedPill = null
            titleView = null
            previewImage = null
            placeholderText = null
            liveDotView = null
            cardBgView = null
            showing = false
            collapsed = false
        }
    }

    private fun ensureOverlayPermission(): Boolean {
        if (Settings.canDrawOverlays(appContext)) return true
        // Auto-grant cleanly via UID 2000 shell helper when active so zero manual settings steps are needed.
        if (ShellHelperClient.isVirtualDisplayReady()) {
            ShellHelperClient.runShellCommand(
                "appops set ${appContext.packageName} SYSTEM_ALERT_WINDOW allow",
            )
            if (Settings.canDrawOverlays(appContext)) return true
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachOverlayOnMain() {
        val wm = windowManager ?: return
        val dm = appContext.resources.displayMetrics
        val density = dm.density

        fun dp(v: Int): Int = (v * density + 0.5f).toInt()

        val container = FrameLayout(appContext)

        // 1. Expanded dark glass mini preview card
        val card = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EE0B111C"))
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), Color.parseColor("#2A364B"))
            }
            elevation = dp(14).toFloat()
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }

        // Top drag handle bar: live green dot + app label + collapse icon
        val header = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(2), dp(2), dp(6))
        }

        val liveDot = View(appContext).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#22C55E"))
            }
        }
        header.addView(liveDot, LinearLayout.LayoutParams(dp(7), dp(7)).apply {
            marginEnd = dp(6)
        })

        val tvTitle = TextView(appContext).apply {
            text = currentTitle
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        header.addView(tvTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val collapseBtn = TextView(appContext).apply {
            text = "—"
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#182131"))
                cornerRadius = dp(99).toFloat()
            }
            setOnClickListener { setCollapsedOnMain(true) }
        }
        header.addView(collapseBtn, LinearLayout.LayoutParams(dp(22), dp(22)).apply {
            marginStart = dp(4)
        })
        card.addView(
            header,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT),
        )

        // Live 9:20 virtual screen frame container
        val frameBox = FrameLayout(appContext).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#06090F"))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor("#1D2638"))
            }
            clipToOutline = true
        }

        val ivPreview = ImageView(appContext).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        frameBox.addView(
            ivPreview,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
        )

        val tvPlaceholder = TextView(appContext).apply {
            text = "虚拟屏画面加载中…"
            setTextColor(Color.parseColor("#64748B"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            gravity = Gravity.CENTER
        }
        frameBox.addView(
            tvPlaceholder,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
        )

        card.addView(frameBox, LinearLayout.LayoutParams(dp(132), dp(236)))

        // Bottom 2-button bar: 接管 (primary) + 关闭 (secondary)
        val actions = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }

        val takeoverBtn = TextView(appContext).apply {
            text = "接管"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0D6EFD"))
                cornerRadius = dp(10).toFloat()
            }
            setOnClickListener {
                scope.launch {
                    ShellHelperClient.virtualDisplayAction("takeover")
                }
                dismiss()
            }
        }
        actions.addView(takeoverBtn, LinearLayout.LayoutParams(0, dp(30), 1f).apply {
            marginEnd = dp(6)
        })

        val closeBtn = TextView(appContext).apply {
            text = "关闭"
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1A2233"))
                cornerRadius = dp(10).toFloat()
            }
            setOnClickListener {
                scope.launch {
                    ShellHelperClient.virtualDisplayAction("close")
                }
                dismiss()
            }
        }
        actions.addView(closeBtn, LinearLayout.LayoutParams(0, dp(30), 1f))
        card.addView(
            actions,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT),
        )

        container.addView(
            card,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT),
        )

        // 2. Collapsed compact edge pill (tap to re-expand)
        val pill = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F00B111C"))
                cornerRadius = dp(999).toFloat()
                setStroke(dp(1), Color.parseColor("#3B82F6"))
            }
            elevation = dp(12).toFloat()
            setPadding(dp(10), dp(8), dp(12), dp(8))
        }
        val pillDot = View(appContext).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#22C55E"))
            }
        }
        pill.addView(pillDot, LinearLayout.LayoutParams(dp(7), dp(7)).apply {
            marginEnd = dp(6)
        })
        val pillLabel = TextView(appContext).apply {
            text = "Mosen"
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
        }
        pill.addView(pillLabel)

        container.addView(
            pill,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT),
        )

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (dm.widthPixels - dp(164)).coerceAtLeast(dp(12))
            y = dp(112)
        }

        // Smooth drag handling on both header/frame and collapsed pill
        val dragListener = createDragTouchListener(params, wm, container, onTap = {
            if (collapsed) {
                setCollapsedOnMain(false)
            }
        })
        header.setOnTouchListener(dragListener)
        frameBox.setOnTouchListener(dragListener)
        pill.setOnTouchListener(dragListener)

        try {
            wm.addView(container, params)
            rootView = container
            layoutParams = params
            expandedCard = card
            collapsedPill = pill
            titleView = tvTitle
            previewImage = ivPreview
            placeholderText = tvPlaceholder
            liveDotView = liveDot
            cardBgView = card
            showing = true
            collapsed = false
            lastFrameSeq = 0L
            ensurePolling()
        } catch (err: Throwable) {
            Log.e(TAG, "Failed to attach virtual display overlay: ${err.message}")
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createDragTouchListener(
        params: WindowManager.LayoutParams,
        wm: WindowManager,
        root: View,
        onTap: () -> Unit,
    ): View.OnTouchListener {
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        val slopPx = (6 * appContext.resources.displayMetrics.density).toInt()

        return View.OnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > slopPx || abs(dy) > slopPx) {
                        moved = true
                    }
                    if (moved) {
                        val dm = appContext.resources.displayMetrics
                        params.x = (initialX + dx).coerceIn(0, (dm.widthPixels - root.width).coerceAtLeast(0))
                        params.y = (initialY + dy).coerceIn(0, (dm.heightPixels - root.height).coerceAtLeast(0))
                        runCatching { wm.updateViewLayout(root, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        onTap()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun updateTitleOnMain(title: String) {
        titleView?.text = title
    }

    private fun setCollapsedOnMain(nextCollapsed: Boolean) {
        collapsed = nextCollapsed
        expandedCard?.visibility = if (nextCollapsed) View.GONE else View.VISIBLE
        collapsedPill?.visibility = if (nextCollapsed) View.VISIBLE else View.GONE
        val root = rootView
        val params = layoutParams
        if (root != null && params != null) {
            runCatching { windowManager?.updateViewLayout(root, params) }
        }
    }

    private fun ensurePolling() {
        if (pollJob?.isActive == true) return
        val pm = appContext.getSystemService(PowerManager::class.java)
        pollJob = scope.launch {
            var emptyStrikes = 0
            var unchangedStreak = 0
            while (isActive && showing) {
                if (collapsed || pm?.isInteractive == false) {
                    delay(850)
                    continue
                }
                val state = ShellHelperClient.state.value
                if (!state.connected || !state.virtualDisplayActive) {
                    emptyStrikes += 1
                    if (emptyStrikes >= 6) {
                        dismiss()
                        break
                    }
                    delay(500)
                    continue
                }
                emptyStrikes = 0
                val reqArgs = Bundle().apply {
                    putInt("quality", 58)
                    putInt("maxWidth", 360)
                    putLong("sinceSeq", lastFrameSeq)
                }
                val res = ShellHelperClient.virtualDisplayAction("screenshot", reqArgs)
                val unchanged = res.getBoolean("unchanged", false)
                val seq = res.getLong("frameSeq", 0L)
                val label = res.getString("activeAppLabel")?.takeIf { it.isNotBlank() }
                if (unchanged) {
                    unchangedStreak = (unchangedStreak + 1).coerceAtMost(8)
                    if (label != null && label != currentTitle) {
                        currentTitle = label
                        mainHandler.post { titleView?.text = label }
                    }
                    // Adaptive backoff on static screens: drops CPU/Binder overhead near zero.
                    delay(if (unchangedStreak >= 3) 620L else 320L)
                    continue
                }
                unchangedStreak = 0
                if (seq > 0L) lastFrameSeq = seq
                val jpeg = res.getByteArray("jpeg")
                if (jpeg != null && jpeg.isNotEmpty()) {
                    val bmp = runCatching { BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) }.getOrNull()
                    if (bmp != null) {
                        mainHandler.post {
                            if (!showing) {
                                runCatching { bmp.recycle() }
                                return@post
                            }
                            if (label != null) {
                                currentTitle = label
                                titleView?.text = label
                            }
                            val old = currentBitmap
                            currentBitmap = bmp
                            previewImage?.setImageBitmap(bmp)
                            placeholderText?.visibility = View.GONE
                            if (old != null && old !== bmp && !old.isRecycled) {
                                runCatching { old.recycle() }
                            }
                        }
                    }
                }
                delay(240)
            }
        }
    }

    companion object {
        private const val TAG = "VirtualDisplayOverlay"
    }
}
