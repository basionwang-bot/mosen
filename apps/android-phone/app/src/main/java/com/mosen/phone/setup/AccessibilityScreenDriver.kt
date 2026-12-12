package com.mosen.phone.setup

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.mosen.phone.MainActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure-Accessibility main-screen phone control engine (ZERO Wireless Debugging, ZERO Developer Options,
 * ZERO Wi-Fi required, survives every reboot automatically).
 *
 * Implements the exact same `vdisplay` RPC contract as [com.mosen.phone.shell.ShellVirtualDisplay]
 * so Mosen's `phone_screen` AI tool seamlessly operates the phone on Display 0 whenever the UID 2000
 * background virtual display helper is unavailable (or on a dedicated Mosen Bot Phone).
 */
data class AccessibilityControlState(
    val ready: Boolean = false,
    val active: Boolean = false,
    val activePackage: String? = null,
    val activeAppLabel: String? = null,
)

data class ScreenCoordSpace(
    val realWidth: Int,
    val realHeight: Int,
    val densityDpi: Int,
    val coordWidth: Int,
    val coordHeight: Int,
) {
    fun toLogicalX(physX: Int): Int =
        if (realWidth <= 0) physX else (physX.toFloat() * coordWidth / realWidth).roundToInt()

    fun toLogicalY(physY: Int): Int =
        if (realHeight <= 0) physY else (physY.toFloat() * coordHeight / realHeight).roundToInt()

    fun toPhysicalX(logicalX: Float): Float {
        val scaled = if (coordWidth <= 0) logicalX else logicalX * realWidth / coordWidth
        return scaled.coerceIn(1f, max(1, realWidth - 2).toFloat())
    }

    fun toPhysicalY(logicalY: Float): Float {
        val scaled = if (coordHeight <= 0) logicalY else logicalY * realHeight / coordHeight
        return scaled.coerceIn(1f, max(1, realHeight - 2).toFloat())
    }
}

object AccessibilityScreenDriver {
    const val CONTROL_MODE = "accessibility_main"
    private const val DEFAULT_COORD_MAX_WIDTH = 720
    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }

    private val _state = MutableStateFlow(AccessibilityControlState())
    val state: StateFlow<AccessibilityControlState> = _state.asStateFlow()

    @Volatile
    private var lastFrameSeq: Long = 0L

    fun isReady(): Boolean = MosenSetupAccessibilityService.instance.value != null

    fun syncServiceAvailability() {
        val service = MosenSetupAccessibilityService.instance.value
        val ready = service != null
        _state.value = if (ready) {
            _state.value.copy(ready = true)
        } else {
            AccessibilityControlState(ready = false, active = false)
        }
    }

    internal fun computeCoordSpace(
        realWidth: Int,
        realHeight: Int,
        densityDpi: Int,
        maxCoordWidth: Int = DEFAULT_COORD_MAX_WIDTH,
    ): ScreenCoordSpace {
        val rw = realWidth.coerceAtLeast(1)
        val rh = realHeight.coerceAtLeast(1)
        val limit = maxCoordWidth.coerceIn(320, 1440)
        return if (rw > limit) {
            val scale = limit.toFloat() / rw.toFloat()
            ScreenCoordSpace(
                realWidth = rw,
                realHeight = rh,
                densityDpi = densityDpi,
                coordWidth = limit,
                coordHeight = (rh * scale).roundToInt().coerceAtLeast(1),
            )
        } else {
            ScreenCoordSpace(
                realWidth = rw,
                realHeight = rh,
                densityDpi = densityDpi,
                coordWidth = rw,
                coordHeight = rh,
            )
        }
    }

    private fun readCoordSpace(context: Context, maxCoordWidth: Int = DEFAULT_COORD_MAX_WIDTH): ScreenCoordSpace {
        val wm = context.getSystemService(WindowManager::class.java)
        val dm = context.resources.displayMetrics
        val (rw, rh) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
            val bounds = wm.currentWindowMetrics.bounds
            bounds.width().coerceAtLeast(dm.widthPixels) to bounds.height().coerceAtLeast(dm.heightPixels)
        } else {
            dm.widthPixels to dm.heightPixels
        }
        return computeCoordSpace(rw, rh, dm.densityDpi, maxCoordWidth)
    }

    suspend fun handleAction(context: Context, action: String, args: Bundle?): Bundle {
        val app = context.applicationContext
        val service = MosenSetupAccessibilityService.instance.value
        if (service == null && action != "list_apps") {
            return errorBundle("请先打开「Mosen 引导协助（无障碍）」开关，即可免无线调试直接操作手机。")
        }

        return when (action) {
            "probe" -> probe(app, service!!)
            "status" -> status(app, service!!)
            "ensure" -> ensure(app, service!!)
            "close" -> close(app, service!!)
            "list_apps" -> listApps(
                context = app,
                query = args?.getString("query").orEmpty(),
                limit = args?.getInt("limit", 40) ?: 40,
            )
            "launch_app" -> launchApp(
                context = app,
                service = service!!,
                packageOrQuery = args?.getString("packageName").orEmpty(),
                appQuery = args?.getString("appName").orEmpty(),
            )
            "screenshot" -> captureScreenshot(
                context = app,
                service = service!!,
                quality = args?.getInt("quality", 78) ?: 78,
                maxWidth = args?.getInt("maxWidth", DEFAULT_COORD_MAX_WIDTH) ?: DEFAULT_COORD_MAX_WIDTH,
            )
            "ui_tree" -> dumpUiTree(
                context = app,
                service = service!!,
                maxNodes = args?.getInt("maxNodes", 90) ?: 90,
            )
            "tap" -> injectTap(
                context = app,
                service = service!!,
                x = args?.getFloat("x", -1f) ?: -1f,
                y = args?.getFloat("y", -1f) ?: -1f,
            )
            "swipe" -> injectSwipe(
                context = app,
                service = service!!,
                x1 = args?.getFloat("x1", -1f) ?: -1f,
                y1 = args?.getFloat("y1", -1f) ?: -1f,
                x2 = args?.getFloat("x2", -1f) ?: -1f,
                y2 = args?.getFloat("y2", -1f) ?: -1f,
                durationMs = args?.getInt("durationMs", 320) ?: 320,
            )
            "key" -> injectKey(
                service = service!!,
                keyName = args?.getString("key").orEmpty(),
                keyCode = args?.getInt("keyCode", -1) ?: -1,
            )
            "type_text" -> typeText(
                context = app,
                service = service!!,
                text = args?.getString("text").orEmpty(),
                submit = args?.getBoolean("submit", false) ?: false,
            )
            "take_user_app" -> attachCurrentForegroundApp(app, service!!)
            "takeover" -> takeover(service!!)
            else -> errorBundle("Unsupported accessibility screen action: $action")
        }
    }

    private fun probe(context: Context, service: MosenSetupAccessibilityService): Bundle {
        val space = readCoordSpace(context)
        val fg = resolveForegroundPackage(context, service)
        return Bundle().apply {
            putBoolean("ok", true)
            putBoolean("ready", true)
            putString("controlMode", CONTROL_MODE)
            putInt("displayId", Display.DEFAULT_DISPLAY)
            putBoolean("active", _state.value.active)
            putInt("width", space.coordWidth)
            putInt("height", space.coordHeight)
            putInt("densityDpi", space.densityDpi)
            val pkg = _state.value.activePackage ?: fg?.first
            val label = _state.value.activeAppLabel ?: fg?.second
            if (!pkg.isNullOrBlank()) putString("activePackage", pkg)
            if (!label.isNullOrBlank()) putString("activeAppLabel", label)
        }
    }

    private fun status(context: Context, service: MosenSetupAccessibilityService): Bundle {
        val space = readCoordSpace(context)
        val fg = resolveForegroundPackage(context, service)
        val pkg = fg?.first ?: _state.value.activePackage
        val label = fg?.second ?: _state.value.activeAppLabel
        return Bundle().apply {
            putBoolean("ok", true)
            putString("controlMode", CONTROL_MODE)
            putBoolean("active", _state.value.active)
            putInt("displayId", Display.DEFAULT_DISPLAY)
            putInt("width", space.coordWidth)
            putInt("height", space.coordHeight)
            putInt("densityDpi", space.densityDpi)
            if (!pkg.isNullOrBlank()) {
                putString("activePackage", pkg)
                putString("topActivity", pkg)
            }
            if (!label.isNullOrBlank()) putString("activeAppLabel", label)
        }
    }

    private fun ensure(context: Context, service: MosenSetupAccessibilityService): Bundle {
        service.wakeScreenIfNeeded()
        val space = readCoordSpace(context)
        val fg = resolveForegroundPackage(context, service)
        val pkg = fg?.first ?: _state.value.activePackage
        val label = fg?.second ?: _state.value.activeAppLabel
        _state.value = AccessibilityControlState(
            ready = true,
            active = true,
            activePackage = pkg,
            activeAppLabel = label,
        )
        service.showBanner(
            if (!label.isNullOrBlank()) "Mosen 正在操作：$label" else "Mosen 正在主屏协助操作…",
            waitingForUser = false,
        )
        return Bundle().apply {
            putBoolean("ok", true)
            putString("controlMode", CONTROL_MODE)
            putInt("displayId", Display.DEFAULT_DISPLAY)
            putInt("width", space.coordWidth)
            putInt("height", space.coordHeight)
            putInt("densityDpi", space.densityDpi)
            if (!pkg.isNullOrBlank()) putString("activePackage", pkg)
            if (!label.isNullOrBlank()) putString("activeAppLabel", label)
        }
    }

    private fun close(context: Context, service: MosenSetupAccessibilityService): Bundle {
        service.hideBanner()
        _state.value = AccessibilityControlState(ready = true, active = false)
        // Return calmly to Mosen Phone home so the dedicated companion face reappears.
        runCatching {
            context.startActivity(
                Intent(context, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP,
                ),
            )
        }
        return Bundle().apply {
            putBoolean("ok", true)
            putString("controlMode", CONTROL_MODE)
        }
    }

    private fun takeover(service: MosenSetupAccessibilityService): Bundle {
        val current = _state.value
        service.hideBanner()
        _state.value = AccessibilityControlState(ready = true, active = false)
        return Bundle().apply {
            putBoolean("ok", true)
            putString("controlMode", CONTROL_MODE)
            putString("packageName", current.activePackage.orEmpty())
            putString("appLabel", current.activeAppLabel.orEmpty())
        }
    }

    private fun attachCurrentForegroundApp(context: Context, service: MosenSetupAccessibilityService): Bundle {
        service.wakeScreenIfNeeded()
        val space = readCoordSpace(context)
        val fg = resolveForegroundPackage(context, service)
            ?: return errorBundle("当前主屏没有检测到可操作的应用")
        _state.value = AccessibilityControlState(
            ready = true,
            active = true,
            activePackage = fg.first,
            activeAppLabel = fg.second,
        )
        service.showBanner("Mosen 正在操作：${fg.second}", waitingForUser = false)
        return Bundle().apply {
            putBoolean("ok", true)
            putString("controlMode", CONTROL_MODE)
            putInt("displayId", Display.DEFAULT_DISPLAY)
            putString("packageName", fg.first)
            putString("appLabel", fg.second)
            putInt("width", space.coordWidth)
            putInt("height", space.coordHeight)
        }
    }

    private fun listApps(context: Context, query: String, limit: Int): Bundle {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0)
            }
        }.getOrDefault(emptyList())

        val needle = query.trim().lowercase()
        val seen = HashSet<String>()
        val items = mutableListOf<Pair<String, String>>()
        for (ri in resolved) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (!seen.add(pkg)) continue
            val label = runCatching { ri.loadLabel(pm)?.toString()?.trim() }.getOrNull().orEmpty().ifEmpty { pkg }
            if (needle.isNotEmpty() && !label.lowercase().contains(needle) && !pkg.lowercase().contains(needle)) {
                continue
            }
            items.add(pkg to label)
        }
        items.sortBy { it.second.lowercase() }
        val arr = JSONArray()
        for ((pkg, label) in items.take(limit.coerceIn(1, 120))) {
            arr.put(JSONObject().put("packageName", pkg).put("label", label))
        }
        return Bundle().apply {
            putBoolean("ok", true)
            putString("controlMode", CONTROL_MODE)
            putString("appsJson", arr.toString())
            putInt("count", arr.length())
        }
    }

    private suspend fun launchApp(
        context: Context,
        service: MosenSetupAccessibilityService,
        packageOrQuery: String,
        appQuery: String,
    ): Bundle {
        service.wakeScreenIfNeeded()
        val pm = context.packageManager
        val rawPkg = packageOrQuery.trim()
        val rawQuery = appQuery.trim()

        var resolvedPkg: String? = null
        var resolvedLabel: String? = null

        if (rawPkg.contains(".")) {
            val directIntent = runCatching { pm.getLaunchIntentForPackage(rawPkg) }.getOrNull()
            if (directIntent != null) {
                resolvedPkg = rawPkg
                resolvedLabel = runCatching {
                    val ai = pm.getApplicationInfo(rawPkg, 0)
                    pm.getApplicationLabel(ai)?.toString()?.trim()
                }.getOrNull() ?: rawPkg
            }
        }

        if (resolvedPkg == null) {
            val search = (rawQuery.ifEmpty { rawPkg }).lowercase()
            if (search.isEmpty()) return errorBundle("packageName or appName is required")
            val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val all = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(mainIntent, 0)
                }
            }.getOrDefault(emptyList())

            val best = all.mapNotNull { ri ->
                val ai = ri.activityInfo ?: return@mapNotNull null
                val pkg = ai.packageName
                val label = runCatching { ri.loadLabel(pm)?.toString()?.trim() }.getOrNull().orEmpty()
                val labelLc = label.lowercase()
                val pkgLc = pkg.lowercase()
                val score = when {
                    labelLc == search || pkgLc == search -> 100
                    labelLc.startsWith(search) -> 80
                    labelLc.contains(search) -> 60
                    pkgLc.contains(search) -> 40
                    else -> 0
                }
                if (score == 0) null else Triple(score, pkg, label.ifEmpty { pkg })
            }.maxByOrNull { it.first }
                ?: return errorBundle("未在手机上找到匹配的应用：${rawQuery.ifEmpty { rawPkg }}")

            resolvedPkg = best.second
            resolvedLabel = best.third
        }

        val launchIntent = pm.getLaunchIntentForPackage(resolvedPkg)
            ?: return errorBundle("无法启动 $resolvedLabel（无可用启动入口）")
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)

        val launched = runCatching {
            service.startActivity(launchIntent)
        }.isSuccess || runCatching {
            context.startActivity(launchIntent)
        }.isSuccess

        if (!launched) {
            return errorBundle("无法在主屏打开 $resolvedLabel")
        }

        _state.value = AccessibilityControlState(
            ready = true,
            active = true,
            activePackage = resolvedPkg,
            activeAppLabel = resolvedLabel,
        )
        service.showBanner("Mosen 正在操作：$resolvedLabel", waitingForUser = false)
        delay(650L)

        val space = readCoordSpace(context)
        return Bundle().apply {
            putBoolean("ok", true)
            putString("controlMode", CONTROL_MODE)
            putInt("displayId", Display.DEFAULT_DISPLAY)
            putString("packageName", resolvedPkg)
            putString("appLabel", resolvedLabel)
            putInt("width", space.coordWidth)
            putInt("height", space.coordHeight)
            putString("topActivity", resolvedPkg)
        }
    }

    private suspend fun captureScreenshot(
        context: Context,
        service: MosenSetupAccessibilityService,
        quality: Int,
        maxWidth: Int,
    ): Bundle {
        service.wakeScreenIfNeeded()
        val (rawBitmap, err) = service.captureMainScreenBitmap()
        if (rawBitmap == null) {
            return errorBundle(err ?: "无障碍截屏失败，请稍后重试")
        }

        val clampedQuality = quality.coerceIn(35, 95)
        val space = computeCoordSpace(
            realWidth = rawBitmap.width,
            realHeight = rawBitmap.height,
            densityDpi = context.resources.displayMetrics.densityDpi,
            maxCoordWidth = maxWidth,
        )

        val jpeg = withContext(Dispatchers.Default) {
            var scaled: Bitmap? = null
            try {
                val target = if (rawBitmap.width != space.coordWidth || rawBitmap.height != space.coordHeight) {
                    scaled = Bitmap.createScaledBitmap(rawBitmap, space.coordWidth, space.coordHeight, true)
                    scaled
                } else {
                    rawBitmap
                }
                val baos = ByteArrayOutputStream(64 * 1024)
                target.compress(Bitmap.CompressFormat.JPEG, clampedQuality, baos)
                baos.toByteArray()
            } finally {
                if (scaled != null && scaled !== rawBitmap) scaled.recycle()
                rawBitmap.recycle()
            }
        }

        if (jpeg.isEmpty()) {
            return errorBundle("屏幕图像编码失败")
        }

        lastFrameSeq += 1L
        val fg = resolveForegroundPackage(context, service)
        val pkg = fg?.first ?: _state.value.activePackage
        val label = fg?.second ?: _state.value.activeAppLabel
        return Bundle().apply {
            putBoolean("ok", true)
            putString("controlMode", CONTROL_MODE)
            putBoolean("unchanged", false)
            putLong("frameSeq", lastFrameSeq)
            putInt("displayId", Display.DEFAULT_DISPLAY)
            putInt("width", space.coordWidth)
            putInt("height", space.coordHeight)
            putByteArray("jpeg", jpeg)
            if (!pkg.isNullOrBlank()) putString("activePackage", pkg)
            if (!label.isNullOrBlank()) putString("activeAppLabel", label)
        }
    }

    private fun dumpUiTree(
        context: Context,
        service: MosenSetupAccessibilityService,
        maxNodes: Int,
    ): Bundle {
        val space = readCoordSpace(context)
        val limit = maxNodes.coerceIn(10, 200)
        val nodes = JSONArray()

        val windows = service.windowsOnDefaultDisplay()
            .filter { it.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY }
            .sortedByDescending { it.layer }

        if (windows.isNotEmpty()) {
            for (window in windows) {
                if (nodes.length() >= limit) break
                val root = runCatching { window.root }.getOrNull() ?: continue
                try {
                    collectNodes(root, nodes, limit, space)
                } finally {
                    @Suppress("DEPRECATION")
                    runCatching { root.recycle() }
                }
            }
        } else {
            val root = runCatching { service.rootInActiveWindow }.getOrNull()
            if (root != null) {
                try {
                    collectNodes(root, nodes, limit, space)
                } finally {
                    @Suppress("DEPRECATION")
                    runCatching { root.recycle() }
                }
            }
        }

        val fg = resolveForegroundPackage(context, service)
        return Bundle().apply {
            putBoolean("ok", true)
            putString("controlMode", CONTROL_MODE)
            putInt("displayId", Display.DEFAULT_DISPLAY)
            putInt("width", space.coordWidth)
            putInt("height", space.coordHeight)
            putInt("count", nodes.length())
            putString("nodesJson", nodes.toString())
            if (fg != null) putString("topActivity", fg.first)
        }
    }

    private fun collectNodes(
        node: AccessibilityNodeInfo,
        out: JSONArray,
        limit: Int,
        space: ScreenCoordSpace,
    ) {
        if (out.length() >= limit) return
        if (!node.isVisibleToUser) return

        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val clickable = node.isClickable
        val editable = node.isEditable
        val scrollable = node.isScrollable

        if (text.isNotEmpty() || desc.isNotEmpty() || clickable || editable) {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.width() > 2 && rect.height() > 2 && rect.right > 0 && rect.bottom > 0) {
                val left = space.toLogicalX(rect.left)
                val top = space.toLogicalY(rect.top)
                val right = space.toLogicalX(rect.right)
                val bottom = space.toLogicalY(rect.bottom)
                val obj = JSONObject()
                    .put("cx", space.toLogicalX(rect.centerX()))
                    .put("cy", space.toLogicalY(rect.centerY()))
                    .put("bounds", "[$left,$top,$right,$bottom]")
                if (text.isNotEmpty()) obj.put("text", text.take(80))
                if (desc.isNotEmpty() && desc != text) obj.put("desc", desc.take(80))
                if (clickable) obj.put("clickable", true)
                if (editable) obj.put("editable", true)
                if (scrollable) obj.put("scrollable", true)
                val shortCls = node.className?.toString()?.substringAfterLast('.').orEmpty()
                if (shortCls.isNotEmpty()) obj.put("cls", shortCls)
                out.put(obj)
            }
        }

        val childCount = node.childCount
        for (i in 0 until childCount) {
            if (out.length() >= limit) break
            val child = node.getChild(i) ?: continue
            try {
                collectNodes(child, out, limit, space)
            } finally {
                @Suppress("DEPRECATION")
                runCatching { child.recycle() }
            }
        }
    }

    private suspend fun injectTap(
        context: Context,
        service: MosenSetupAccessibilityService,
        x: Float,
        y: Float,
    ): Bundle {
        if (x < 0f || y < 0f) return errorBundle("Invalid tap coordinates ($x, $y)")
        service.wakeScreenIfNeeded()
        val space = readCoordSpace(context)
        val ok = service.tapAt(space.toPhysicalX(x), space.toPhysicalY(y))
        if (!ok) return errorBundle("无障碍点击手势被系统取消，请确认屏幕已解锁")
        return Bundle().apply {
            putBoolean("ok", true)
            putString("controlMode", CONTROL_MODE)
            putInt("displayId", Display.DEFAULT_DISPLAY)
        }
    }

    private suspend fun injectSwipe(
        context: Context,
        service: MosenSetupAccessibilityService,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Int,
    ): Bundle {
        if (x1 < 0f || y1 < 0f || x2 < 0f || y2 < 0f) {
            return errorBundle("Invalid swipe coordinates")
        }
        service.wakeScreenIfNeeded()
        val space = readCoordSpace(context)
        val ok = service.swipeGesture(
            x1 = space.toPhysicalX(x1),
            y1 = space.toPhysicalY(y1),
            x2 = space.toPhysicalX(x2),
            y2 = space.toPhysicalY(y2),
            durationMs = durationMs.toLong(),
        )
        if (!ok) return errorBundle("无障碍滑动手势失败")
        return Bundle().apply {
            putBoolean("ok", true)
            putString("controlMode", CONTROL_MODE)
            putInt("displayId", Display.DEFAULT_DISPLAY)
        }
    }

    private fun injectKey(
        service: MosenSetupAccessibilityService,
        keyName: String,
        keyCode: Int,
    ): Bundle {
        val normalized = keyName.trim().lowercase()
        val ok = when {
            normalized == "back" || normalized == "escape" || normalized == "esc" || keyCode == 4 ->
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            normalized == "home" || keyCode == 3 ->
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            normalized == "recents" || keyCode == 187 ->
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
            normalized in setOf("enter", "search", "return") || keyCode == 66 ->
                triggerImeEnter(service)
            normalized in setOf("delete", "backspace") || keyCode == 67 ->
                deleteLastChar(service)
            else -> return errorBundle("免无线调试模式暂不支持按键：$keyName")
        }
        if (!ok) return errorBundle("按键操作执行失败：$keyName")
        return Bundle().apply {
            putBoolean("ok", true)
            putString("controlMode", CONTROL_MODE)
            putInt("displayId", Display.DEFAULT_DISPLAY)
        }
    }

    private suspend fun typeText(
        context: Context,
        service: MosenSetupAccessibilityService,
        text: String,
        submit: Boolean,
    ): Bundle {
        if (text.isEmpty()) return errorBundle("Empty text")
        val target = findEditableTarget(service)
            ?: return errorBundle("当前页面未找到已聚焦的输入框，请先点击输入框再输入文字")

        try {
            if (!target.isFocused) {
                target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                delay(120L)
            }

            // 1. Direct Accessibility ACTION_SET_TEXT handles Chinese/Unicode/emoji natively.
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            var ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)

            // 2. Fallback: clipboard + ACTION_PASTE (restoring previous clipboard cleanly) for custom WebViews.
            if (!ok) {
                ok = pasteIntoNode(context, target, text)
            }

            if (!ok) {
                return errorBundle("无法向当前输入框填入文字，请重试或换点具体输入框")
            }

            if (submit) {
                delay(140L)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                }
            }

            return Bundle().apply {
                putBoolean("ok", true)
                putString("controlMode", CONTROL_MODE)
                putInt("displayId", Display.DEFAULT_DISPLAY)
            }
        } finally {
            @Suppress("DEPRECATION")
            runCatching { target.recycle() }
        }
    }

    private suspend fun pasteIntoNode(
        context: Context,
        target: AccessibilityNodeInfo,
        text: String,
    ): Boolean {
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return false
        var previousClip: ClipData? = null
        val setDone = CompletableDeferred<Boolean>()
        mainHandler.post {
            try {
                previousClip = runCatching { cm.primaryClip }.getOrNull()
                cm.setPrimaryClip(ClipData.newPlainText("mosen_input", text))
                setDone.complete(true)
            } catch (_: Throwable) {
                setDone.complete(false)
            }
        }
        if (withTimeoutOrNull(400L) { setDone.await() } != true) return false

        val pasted = target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        delay(150L)
        val prev = previousClip
        mainHandler.post {
            runCatching {
                if (prev != null) {
                    cm.setPrimaryClip(prev)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    cm.clearPrimaryClip()
                }
            }
        }
        return pasted
    }

    private fun findEditableTarget(service: MosenSetupAccessibilityService): AccessibilityNodeInfo? {
        runCatching { service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()?.let { focused ->
            if (focused.isEditable || focused.className?.toString()?.contains("EditText", ignoreCase = true) == true) {
                return focused
            }
            @Suppress("DEPRECATION")
            runCatching { focused.recycle() }
        }
        for (window in service.windowsOnDefaultDisplay()) {
            if (window.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue
            val root = runCatching { window.root }.getOrNull() ?: continue
            val match = root.breadthFirst(260).firstOrNull { node ->
                node.isVisibleToUser && node.isEditable
            }
            if (match != null) {
                val copy = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    AccessibilityNodeInfo(match)
                } else {
                    @Suppress("DEPRECATION")
                    AccessibilityNodeInfo.obtain(match)
                }
                @Suppress("DEPRECATION")
                runCatching { root.recycle() }
                return copy
            }
            @Suppress("DEPRECATION")
            runCatching { root.recycle() }
        }
        return null
    }

    private fun triggerImeEnter(service: MosenSetupAccessibilityService): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val target = findEditableTarget(service) ?: return false
        return try {
            target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        } finally {
            @Suppress("DEPRECATION")
            runCatching { target.recycle() }
        }
    }

    private fun deleteLastChar(service: MosenSetupAccessibilityService): Boolean {
        val target = findEditableTarget(service) ?: return false
        return try {
            val current = target.text?.toString().orEmpty()
            if (current.isEmpty()) return true
            val args = Bundle().apply {
                putCharSequence(
                    AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                    current.dropLast(1),
                )
            }
            target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        } finally {
            @Suppress("DEPRECATION")
            runCatching { target.recycle() }
        }
    }

    private fun resolveForegroundPackage(
        context: Context,
        service: MosenSetupAccessibilityService,
    ): Pair<String, String>? {
        val pkg = service.windowsOnDefaultDisplay()
            .filter {
                it.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                    it.root?.packageName != null
            }
            .maxByOrNull { it.layer }
            ?.root?.packageName?.toString()
            ?: runCatching { service.rootInActiveWindow?.packageName?.toString() }.getOrNull()
            ?: return null

        val label = runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0))?.toString()?.trim()
        }.getOrNull().orEmpty().ifEmpty { pkg }
        return pkg to label
    }

    private fun errorBundle(message: String): Bundle = Bundle().apply {
        putBoolean("ok", false)
        putString("controlMode", CONTROL_MODE)
        putString("error", message)
    }
}
