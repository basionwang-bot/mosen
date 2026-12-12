package com.mosen.phone.setup

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Lightweight AccessibilityService used strictly for foolproof guided onboarding:
 * - Automatically navigates System Settings to enable Developer Options, USB Debugging, Wireless Debugging
 * - Reads the 6-digit Wireless Debugging pairing code directly from the dialog
 * - Displays a calm, zero-permission TYPE_ACCESSIBILITY_OVERLAY progress banner at the bottom of the screen
 *
 * Consumes zero background CPU when no onboarding session is running.
 */
class MosenSetupAccessibilityService : AccessibilityService() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var bannerView: View? = null
    private var bannerDot: View? = null
    private var bannerText: TextView? = null
    @Volatile
    private var lastScreenshotAtMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        _instance.value = this
        AccessibilityScreenDriver.syncServiceAvailability()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (!AssistedSetupCoordinator.isActive()) return
        val pkg = event.packageName?.toString() ?: return
        _settingsEvents.tryEmit(pkg)
    }

    override fun onInterrupt() {
        hideBanner()
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        hideBanner()
        if (_instance.value === this) {
            _instance.value = null
        }
        AccessibilityScreenDriver.syncServiceAvailability()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        hideBanner()
        if (_instance.value === this) {
            _instance.value = null
        }
        AccessibilityScreenDriver.syncServiceAvailability()
        super.onDestroy()
    }

    fun windowsOnDefaultDisplay(): List<AccessibilityWindowInfo> {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                windowsOnAllDisplays.get(Display.DEFAULT_DISPLAY)?.toList() ?: windows.orEmpty()
            } else {
                windows.orEmpty()
            }
        } catch (_: Throwable) {
            runCatching { windows.orEmpty() }.getOrDefault(emptyList())
        }
    }

    suspend fun tapAt(x: Float, y: Float, holdMs: Long = 55L): Boolean {
        val done = CompletableDeferred<Boolean>()
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, holdMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val dispatched = runCatching {
            dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        done.complete(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        done.complete(false)
                    }
                },
                mainHandler,
            )
        }.getOrDefault(false)
        if (!dispatched) return false
        return withTimeoutOrNull(1_500L) { done.await() } ?: false
    }

    suspend fun swipeGesture(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long = 320L,
    ): Boolean {
        val clampedDur = durationMs.coerceIn(60L, 2_500L)
        val done = CompletableDeferred<Boolean>()
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, clampedDur)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val dispatched = runCatching {
            dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        done.complete(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        done.complete(false)
                    }
                },
                mainHandler,
            )
        }.getOrDefault(false)
        if (!dispatched) return false
        return withTimeoutOrNull(clampedDur + 1_500L) { done.await() } ?: false
    }

    /** Gently wakes the display if asleep so main-screen accessibility automation can proceed. */
    @Suppress("DEPRECATION")
    fun wakeScreenIfNeeded() {
        runCatching {
            val pm = getSystemService(PowerManager::class.java) ?: return
            if (!pm.isInteractive) {
                val wl = pm.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "mosen:a11y_wake",
                )
                wl.acquire(4_000L)
            }
        }
    }

    /**
     * Captures the live default display bitmap natively via Android 11+ AccessibilityService.takeScreenshot
     * (zero MediaProjection prompt, zero Wireless Debugging, zero root).
     * Automatically hides our floating status pill during capture and respects Android's 1s rate limit.
     */
    suspend fun captureMainScreenBitmap(): Pair<Bitmap?, String?> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return null to "免无线调试截屏需要 Android 11 及以上系统"
        }

        // Respect Android's 1000ms minimum interval between takeScreenshot calls so LLM loops never fail.
        val sinceLast = SystemClock.elapsedRealtime() - lastScreenshotAtMs
        if (lastScreenshotAtMs > 0L && sinceLast in 0L until 1_030L) {
            delay(1_040L - sinceLast)
        }

        val hadBanner = bannerView != null
        if (hadBanner) {
            setBannerVisibilitySync(View.INVISIBLE)
            delay(36L)
        }
        try {
            var attempt = 0
            while (attempt < 2) {
                attempt++
                val res = takeScreenshotOnceApi30()
                if (res.first != null) {
                    lastScreenshotAtMs = SystemClock.elapsedRealtime()
                    return res.first to null
                }
                if (res.second == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT && attempt < 2) {
                    delay(1_050L)
                    continue
                }
                val reason = when (res.second) {
                    ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS -> "无障碍截屏权限未生效，请重新开启「Mosen 引导协助」"
                    ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> "系统截屏冷却中，请 1 秒后重试"
                    ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY -> "屏幕当前不可截屏（可能处于息屏或受保护界面）"
                    else -> "无法抓取当前屏幕画面（code=${res.second}）"
                }
                return null to reason
            }
            return null to "截屏重试后仍未成功"
        } finally {
            if (hadBanner) {
                setBannerVisibilitySync(View.VISIBLE)
            }
        }
    }

    private suspend fun takeScreenshotOnceApi30(): Pair<Bitmap?, Int> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null to -1
        val deferred = CompletableDeferred<Pair<Bitmap?, Int>>()
        val invoked = runCatching {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val buffer = screenshot.hardwareBuffer
                        val copy = try {
                            val hw = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                            val sw = hw?.copy(Bitmap.Config.ARGB_8888, false)
                            hw?.recycle()
                            sw
                        } catch (_: Throwable) {
                            null
                        } finally {
                            runCatching { buffer.close() }
                        }
                        deferred.complete(copy to 0)
                    }

                    override fun onFailure(errorCode: Int) {
                        deferred.complete(null to errorCode)
                    }
                },
            )
        }.isSuccess
        if (!invoked) return null to -1
        return withTimeoutOrNull(4_500L) { deferred.await() } ?: (null to -2)
    }

    private suspend fun setBannerVisibilitySync(visibility: Int) {
        val done = CompletableDeferred<Unit>()
        mainHandler.post {
            runCatching { bannerView?.visibility = visibility }
            done.complete(Unit)
        }
        withTimeoutOrNull(250L) { done.await() }
    }

    /** Shows a calm, non-blocking bottom status banner without requiring SYSTEM_ALERT_WINDOW. */
    fun showBanner(message: String, waitingForUser: Boolean) {
        mainHandler.post {
            val wm = getSystemService(WindowManager::class.java) ?: return@post
            if (bannerView == null) {
                val density = resources.displayMetrics.density
                fun dp(v: Int): Int = (v * density + 0.5f).toInt()

                val pill = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(16), dp(11), dp(18), dp(11))
                    elevation = dp(12).toFloat()
                }
                val dot = View(this)
                pill.addView(dot, LinearLayout.LayoutParams(dp(9), dp(9)).apply { marginEnd = dp(10) })

                val tv = TextView(this).apply {
                    setTextColor(Color.parseColor("#F8FAFC"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                    typeface = Typeface.DEFAULT_BOLD
                }
                pill.addView(tv)

                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    y = dp(44)
                }

                runCatching {
                    wm.addView(pill, params)
                    bannerView = pill
                    bannerDot = dot
                    bannerText = tv
                }
            }
            val density = resources.displayMetrics.density
            fun dp(v: Int): Int = (v * density + 0.5f).toInt()
            bannerView?.background = GradientDrawable().apply {
                setColor(if (waitingForUser) Color.parseColor("#F292400E") else Color.parseColor("#EE0B111C"))
                cornerRadius = dp(999).toFloat()
                setStroke(
                    dp(1),
                    if (waitingForUser) Color.parseColor("#F59E0B") else Color.parseColor("#3B82F6"),
                )
            }
            bannerDot?.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (waitingForUser) Color.parseColor("#FBBF24") else Color.parseColor("#3B82F6"))
            }
            bannerText?.text = message
        }
    }

    fun hideBanner() {
        mainHandler.post {
            val view = bannerView ?: return@post
            val wm = getSystemService(WindowManager::class.java)
            runCatching { wm?.removeViewImmediate(view) }
            bannerView = null
            bannerDot = null
            bannerText = null
        }
    }

    companion object {
        private val _instance = MutableStateFlow<MosenSetupAccessibilityService?>(null)
        val instance: StateFlow<MosenSetupAccessibilityService?> = _instance.asStateFlow()

        private val _settingsEvents = MutableSharedFlow<String>(
            extraBufferCapacity = 32,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
        val settingsEvents: SharedFlow<String> = _settingsEvents.asSharedFlow()

        fun isEnabledInSettings(context: Context): Boolean {
            if (_instance.value != null) return true
            val enabled = runCatching {
                Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                )
            }.getOrNull().orEmpty()
            val expectedShort = "${context.packageName}/.setup.MosenSetupAccessibilityService"
            val expectedFull = "${context.packageName}/${MosenSetupAccessibilityService::class.java.name}"
            return enabled.split(':').any { entry ->
                entry.equals(expectedShort, ignoreCase = true) || entry.equals(expectedFull, ignoreCase = true)
            }
        }
    }
}

internal fun AccessibilityNodeInfo.breadthFirst(limit: Int): Sequence<AccessibilityNodeInfo> = sequence {
    val queue = ArrayDeque<AccessibilityNodeInfo>()
    queue.add(this@breadthFirst)
    var seen = 0
    while (queue.isNotEmpty() && seen < limit) {
        val cur = queue.removeFirst()
        yield(cur)
        seen++
        val count = cur.childCount
        for (i in 0 until count) {
            cur.getChild(i)?.let { queue.add(it) }
        }
    }
}

internal fun AccessibilityNodeInfo.selfAndAncestors(maxDepth: Int): Sequence<AccessibilityNodeInfo> = sequence {
    var cur: AccessibilityNodeInfo? = this@selfAndAncestors
    var depth = 0
    while (cur != null && depth <= maxDepth) {
        yield(cur)
        cur = cur.parent
        depth++
    }
}
