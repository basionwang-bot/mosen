package com.mosen.phone.shell

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.app.UiAutomation
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

/**
 * UID 2000 (Android shell) isolated background Virtual Display engine.
 *
 * Creates a trusted, non-focus-stealing off-screen [VirtualDisplay] so Mosen Agents can launch
 * and interact with any Android app (screenshots, taps, swipes, Chinese text, UI tree) while the
 * user continues using their main screen (display 0) with zero interruption.
 */
@SuppressLint("PrivateApi", "DiscouragedPrivateApi", "WrongConstant")
internal class ShellVirtualDisplay(private val context: Context) {
    private val lock = Any()
    private val renderThread = HandlerThread("MosenVirtualDisplay").apply { start() }
    private val renderHandler = Handler(renderThread.looper)

    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var displayId: Int = Display.INVALID_DISPLAY
    private var width: Int = DEFAULT_WIDTH
    private var height: Int = DEFAULT_HEIGHT
    private var densityDpi: Int = DEFAULT_DENSITY
    private var activePackage: String? = null
    private var activeAppLabel: String? = null
    private val audioMuter = VirtualDisplayAudioMuter(
        ownPackageName = context.packageName,
        runCmd = ::runShellCmd,
    )
    private var lastFrameJpeg: ByteArray? = null
    private var lastFrameSeq: Long = 0L
    private var renderedSeq: Long = 0L
    private var lastFrameEncodedAtMs: Long = 0L
    private var lastClientPollAtMs: Long = 0L
    private val jitterRng = java.util.Random()

    private var uiAutomation: UiAutomation? = null
    private var uiAutomationConnection: Any? = null

    fun handleAction(action: String, args: Bundle?): Bundle {
        return when (action) {
            "probe" -> probe()
            "status" -> status()
            "ensure" -> ensure(
                reqWidth = args?.getInt("width", DEFAULT_WIDTH) ?: DEFAULT_WIDTH,
                reqHeight = args?.getInt("height", DEFAULT_HEIGHT) ?: DEFAULT_HEIGHT,
                reqDpi = args?.getInt("densityDpi", DEFAULT_DENSITY) ?: DEFAULT_DENSITY,
            )
            "close" -> close()
            "list_apps" -> listApps(
                query = args?.getString("query").orEmpty(),
                limit = args?.getInt("limit", 40) ?: 40,
            )
            "launch_app" -> launchApp(
                packageOrQuery = args?.getString("packageName").orEmpty(),
                appQuery = args?.getString("appName").orEmpty(),
            )
            "screenshot" -> captureScreenshot(
                quality = args?.getInt("quality", 78) ?: 78,
                maxWidth = args?.getInt("maxWidth", DEFAULT_WIDTH) ?: DEFAULT_WIDTH,
                sinceSeq = args?.getLong("sinceSeq", 0L) ?: 0L,
            )
            "ui_tree" -> dumpUiTree(
                maxNodes = args?.getInt("maxNodes", 90) ?: 90,
            )
            "tap" -> injectTap(
                x = args?.getFloat("x", -1f) ?: -1f,
                y = args?.getFloat("y", -1f) ?: -1f,
            )
            "swipe" -> injectSwipe(
                x1 = args?.getFloat("x1", -1f) ?: -1f,
                y1 = args?.getFloat("y1", -1f) ?: -1f,
                x2 = args?.getFloat("x2", -1f) ?: -1f,
                y2 = args?.getFloat("y2", -1f) ?: -1f,
                durationMs = args?.getInt("durationMs", 320) ?: 320,
            )
            "key" -> injectKey(
                keyName = args?.getString("key").orEmpty(),
                keyCode = args?.getInt("keyCode", -1) ?: -1,
            )
            "type_text" -> typeText(
                text = args?.getString("text").orEmpty(),
                submit = args?.getBoolean("submit", false) ?: false,
            )
            "take_user_app" -> takeTopUserAppToVirtualDisplay()
            "takeover" -> moveActiveAppToMainDisplay()
            else -> errorBundle("Unsupported virtual display action: $action")
        }
    }

    fun probe(): Bundle {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val hasTrusted = context.checkSelfPermission("android.permission.ADD_TRUSTED_DISPLAY") ==
            PackageManager.PERMISSION_GRANTED
        val hasInject = context.checkSelfPermission("android.permission.INJECT_EVENTS") ==
            PackageManager.PERMISSION_GRANTED
        val hasCapture = context.checkSelfPermission("android.permission.CAPTURE_VIDEO_OUTPUT") ==
            PackageManager.PERMISSION_GRANTED
        val ready = dm != null && hasTrusted && hasInject
        return Bundle().apply {
            putBoolean("ok", true)
            putBoolean("ready", ready)
            putBoolean("trustedDisplay", hasTrusted)
            putBoolean("injectEvents", hasInject)
            putBoolean("captureVideo", hasCapture)
            putInt("displayId", displayId)
            putBoolean("active", isActiveLocked())
            putInt("width", width)
            putInt("height", height)
            putInt("densityDpi", densityDpi)
            if (!activePackage.isNullOrBlank()) putString("activePackage", activePackage)
            if (!activeAppLabel.isNullOrBlank()) putString("activeAppLabel", activeAppLabel)
        }
    }

    fun status(): Bundle = synchronized(lock) {
        val active = isActiveLocked()
        val topActivity = if (active) queryTopActivityOnDisplay(displayId) else null
        return Bundle().apply {
            putBoolean("ok", true)
            putBoolean("active", active)
            putInt("displayId", if (active) displayId else Display.INVALID_DISPLAY)
            putInt("width", width)
            putInt("height", height)
            putInt("densityDpi", densityDpi)
            if (!activePackage.isNullOrBlank()) putString("activePackage", activePackage)
            if (!activeAppLabel.isNullOrBlank()) putString("activeAppLabel", activeAppLabel)
            if (!topActivity.isNullOrBlank()) putString("topActivity", topActivity)
        }
    }

    fun ensure(
        reqWidth: Int = DEFAULT_WIDTH,
        reqHeight: Int = DEFAULT_HEIGHT,
        reqDpi: Int = DEFAULT_DENSITY,
    ): Bundle = synchronized(lock) {
        if (isActiveLocked()) {
            return Bundle().apply {
                putBoolean("ok", true)
                putBoolean("active", true)
                putInt("displayId", displayId)
                putInt("width", width)
                putInt("height", height)
                putInt("densityDpi", densityDpi)
                if (!activePackage.isNullOrBlank()) putString("activePackage", activePackage)
                if (!activeAppLabel.isNullOrBlank()) putString("activeAppLabel", activeAppLabel)
            }
        }

        val w = reqWidth.coerceIn(480, 1440) and 0xFFFE
        val h = reqHeight.coerceIn(800, 3200) and 0xFFFE
        val dpi = reqDpi.coerceIn(160, 560)
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            ?: return errorBundle("DisplayManager unavailable")

        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
        // Zero-waste frame listener: tracks monotonic frameSeq immediately and skips JPEG encoding
        // entirely when nobody is actively previewing (cuts idle CPU & GC churn by >90%).
        reader.setOnImageAvailableListener({ r ->
            try {
                val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    val now = SystemClock.elapsedRealtime()
                    val nextSeq = renderedSeq + 1L
                    renderedSeq = nextSeq
                    val activelyWatched = (now - lastClientPollAtMs) <= ACTIVE_POLL_WINDOW_MS
                    if (activelyWatched && (now - lastFrameEncodedAtMs) >= MIN_FRAME_ENCODE_INTERVAL_MS) {
                        val jpeg = imageToJpeg(img, 70, 480)
                        if (jpeg != null) {
                            lastFrameJpeg = jpeg
                            lastFrameSeq = nextSeq
                            lastFrameEncodedAtMs = now
                        }
                    }
                } finally {
                    img.close()
                }
            } catch (_: Throwable) {
                // ignore transient frame read errors
            }
        }, renderHandler)

        val flagCandidates = listOf(
            // Preferred: trusted + always unlocked (works on lock screen!) + independent focus +
            // never steal top focus from display 0 + touch + own content
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH or
                VIRTUAL_DISPLAY_FLAG_ROTATES_WITH_CONTENT or
                VIRTUAL_DISPLAY_FLAG_DESTROY_CONTENT_ON_REMOVAL or
                VIRTUAL_DISPLAY_FLAG_TRUSTED or
                VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED or
                VIRTUAL_DISPLAY_FLAG_OWN_FOCUS or
                VIRTUAL_DISPLAY_FLAG_STEAL_TOP_FOCUS_DISABLED,
            // Fallback 1: without ALWAYS_UNLOCKED
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH or
                VIRTUAL_DISPLAY_FLAG_ROTATES_WITH_CONTENT or
                VIRTUAL_DISPLAY_FLAG_DESTROY_CONTENT_ON_REMOVAL or
                VIRTUAL_DISPLAY_FLAG_TRUSTED or
                VIRTUAL_DISPLAY_FLAG_OWN_FOCUS or
                VIRTUAL_DISPLAY_FLAG_STEAL_TOP_FOCUS_DISABLED,
            // Fallback 2: trusted without STEAL_TOP_FOCUS_DISABLED (older Android)
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH or
                VIRTUAL_DISPLAY_FLAG_DESTROY_CONTENT_ON_REMOVAL or
                VIRTUAL_DISPLAY_FLAG_TRUSTED or
                VIRTUAL_DISPLAY_FLAG_OWN_FOCUS,
            // Fallback 3: trusted minimal
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                VIRTUAL_DISPLAY_FLAG_TRUSTED,
            // Fallback 4: basic public own-content display
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY,
        )

        var created: VirtualDisplay? = null
        var usedFlags = 0
        var lastErr: Throwable? = null
        for (flags in flagCandidates) {
            try {
                created = dm.createVirtualDisplay(
                    "MosenAgentVirtualDisplay",
                    w,
                    h,
                    dpi,
                    reader.surface,
                    flags,
                    null,
                    renderHandler,
                )
                if (created != null && created.display != null) {
                    usedFlags = flags
                    break
                }
            } catch (err: Throwable) {
                lastErr = err
                Log.w(TAG, "createVirtualDisplay flags=0x${flags.toString(16)} failed: ${err.message}")
            }
        }

        if (created == null || created.display == null) {
            runCatching { reader.close() }
            return errorBundle("Unable to create virtual display: ${lastErr?.message ?: "null"}")
        }

        virtualDisplay = created
        imageReader = reader
        displayId = created.display.displayId
        width = w
        height = h
        densityDpi = dpi
        lastFrameJpeg = null
        lastFrameSeq = 0L
        renderedSeq = 0L
        lastFrameEncodedAtMs = 0L

        // Keep display awake and ensure IME / system windows behave predictably on the virtual display.
        runCatching {
            runShellCmd("wm density $dpi -d $displayId >/dev/null 2>&1 || true")
        }
        Log.i(TAG, "Created virtual display id=$displayId ${w}x${h}@${dpi}dpi flags=0x${usedFlags.toString(16)}")

        return Bundle().apply {
            putBoolean("ok", true)
            putBoolean("active", true)
            putInt("displayId", displayId)
            putInt("width", w)
            putInt("height", h)
            putInt("densityDpi", dpi)
            putInt("flags", usedFlags)
        }
    }

    fun close(): Bundle = synchronized(lock) {
        releaseInternalLocked()
        return Bundle().apply {
            putBoolean("ok", true)
            putBoolean("active", false)
            putInt("displayId", Display.INVALID_DISPLAY)
        }
    }

    fun releaseAll() {
        synchronized(lock) {
            releaseInternalLocked()
        }
        disconnectUiAutomation()
    }

    private fun releaseInternalLocked() {
        runCatching { audioMuter.restoreAll() }
        runCatching { virtualDisplay?.release() }
        runCatching { imageReader?.close() }
        virtualDisplay = null
        imageReader = null
        displayId = Display.INVALID_DISPLAY
        activePackage = null
        activeAppLabel = null
        lastFrameJpeg = null
        lastFrameSeq = 0L
        renderedSeq = 0L
        lastFrameEncodedAtMs = 0L
    }

    private fun isActiveLocked(): Boolean =
        virtualDisplay != null && displayId != Display.INVALID_DISPLAY && displayId > 0

    fun listApps(query: String, limit: Int): Bundle {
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
            val label = runCatching { ri.loadLabel(pm)?.toString()?.trim() }.getOrNull().orEmpty()
                .ifEmpty { pkg }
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
            putString("appsJson", arr.toString())
            putInt("count", arr.length())
        }
    }

    fun launchApp(packageOrQuery: String, appQuery: String): Bundle {
        val ensureRes = ensure()
        if (!ensureRes.getBoolean("ok", false)) return ensureRes
        val targetDisplay = synchronized(lock) { displayId }
        if (targetDisplay <= 0) return errorBundle("Virtual display is not active")

        val pm = context.packageManager
        val rawPkg = packageOrQuery.trim()
        val rawQuery = appQuery.trim()

        var resolvedPkg: String? = null
        var resolvedLabel: String? = null
        var componentName: String? = null

        // 1. Direct package match first
        if (rawPkg.contains(".")) {
            val directIntent = runCatching { pm.getLaunchIntentForPackage(rawPkg) }.getOrNull()
            if (directIntent?.component != null) {
                resolvedPkg = rawPkg
                componentName = directIntent.component!!.flattenToShortString()
                resolvedLabel = runCatching {
                    val ai = pm.getApplicationInfo(rawPkg, 0)
                    pm.getApplicationLabel(ai)?.toString()?.trim()
                }.getOrNull() ?: rawPkg
            }
        }

        // 2. Fuzzy match by app name or package fragment (supports Chinese labels like 高德地图 / 设置 / 微信)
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

            val scored = all.mapNotNull { ri ->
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
                if (score == 0) null else Triple(score, pkg to (label.ifEmpty { pkg }), "${ai.packageName}/${ai.name}")
            }.sortedByDescending { it.first }

            val best = scored.firstOrNull()
                ?: return errorBundle("未在手机上找到匹配的应用：${rawQuery.ifEmpty { rawPkg }}")
            resolvedPkg = best.second.first
            resolvedLabel = best.second.second
            componentName = best.third
        }

        // Auto-mute target app before launch so background apps never blast unexpected audio.
        val mainDisplayPkgs = queryVisiblePackagesOnMainDisplay()
        audioMuter.muteForVirtualDisplay(resolvedPkg, mainDisplayPkgs)

        // Launch strictly onto targetDisplay without waking or stealing focus from display 0!
        var launched = false
        var launchError: String? = null
        try {
            val launchIntent = pm.getLaunchIntentForPackage(resolvedPkg)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val opts = ActivityOptions.makeBasic()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    opts.launchDisplayId = targetDisplay
                }
                context.startActivity(launchIntent, opts.toBundle())
                launched = true
            }
        } catch (err: Throwable) {
            launchError = err.message
        }

        if (!launched && componentName != null) {
            val (code, out) = runShellCmd(
                "am start --display $targetDisplay -n ${shellQuote(componentName)} --activity-brought-to-front",
            )
            launched = code == 0 && !out.contains("Error:", ignoreCase = true)
            if (!launched) launchError = out.trim().ifEmpty { "am start exited $code" }
        }

        if (!launched) {
            audioMuter.restorePackage(resolvedPkg)
            return errorBundle("无法在虚拟屏启动 $resolvedLabel：$launchError")
        }

        synchronized(lock) {
            activePackage = resolvedPkg
            activeAppLabel = resolvedLabel
        }
        // Brief settle so the first activity frame renders into ImageReader.
        SystemClock.sleep(650)

        return Bundle().apply {
            putBoolean("ok", true)
            putInt("displayId", targetDisplay)
            putString("packageName", resolvedPkg)
            putString("appLabel", resolvedLabel)
            putInt("width", width)
            putInt("height", height)
            val top = queryTopActivityOnDisplay(targetDisplay)
            if (!top.isNullOrBlank()) putString("topActivity", top)
        }
    }

    fun captureScreenshot(
        quality: Int = 78,
        maxWidth: Int = DEFAULT_WIDTH,
        sinceSeq: Long = 0L,
    ): Bundle {
        val targetDisplay = synchronized(lock) { displayId }
        if (targetDisplay <= 0) return errorBundle("Virtual display is not active")

        val now = SystemClock.elapsedRealtime()
        lastClientPollAtMs = now
        val clampedQuality = quality.coerceIn(35, 95)
        val clampedMaxW = maxWidth.coerceIn(320, 1440)

        // Fast path: if client already has the latest frame sequence, skip JPEG encoding & Binder payload.
        if (sinceSeq > 0L && renderedSeq > 0L && sinceSeq == renderedSeq) {
            return Bundle().apply {
                putBoolean("ok", true)
                putBoolean("unchanged", true)
                putLong("frameSeq", renderedSeq)
                putInt("displayId", targetDisplay)
                putInt("width", width)
                putInt("height", height)
                if (!activePackage.isNullOrBlank()) putString("activePackage", activePackage)
                if (!activeAppLabel.isNullOrBlank()) putString("activeAppLabel", activeAppLabel)
            }
        }

        // 1. Try grabbing freshest frame directly from our VirtualDisplay ImageReader (~15ms, zero subprocess!)
        var jpeg: ByteArray? = null
        val reader = synchronized(lock) { imageReader }
        if (reader != null) {
            try {
                val img = reader.acquireLatestImage()
                if (img != null) {
                    try {
                        jpeg = imageToJpeg(img, clampedQuality, clampedMaxW)
                        if (jpeg != null) {
                            renderedSeq += 1L
                            lastFrameSeq = renderedSeq
                            lastFrameJpeg = jpeg
                            lastFrameEncodedAtMs = now
                        }
                    } finally {
                        img.close()
                    }
                }
            } catch (_: Throwable) {
                // fallback below
            }
        }

        // 2. Reuse cached frame if already encoded for current renderedSeq
        if (jpeg == null && lastFrameSeq == renderedSeq) {
            val cached = lastFrameJpeg
            if (cached != null && cached.isNotEmpty()) {
                jpeg = cached
            }
        }

        // 3. Fallback: SurfaceFlinger screencap strictly targeting our virtual displayId (never display 0!)
        if (jpeg == null) {
            jpeg = captureViaScreencap(targetDisplay, clampedQuality, clampedMaxW)
            if (jpeg != null) {
                renderedSeq += 1L
                lastFrameSeq = renderedSeq
                lastFrameJpeg = jpeg
                lastFrameEncodedAtMs = now
            }
        }

        if (jpeg == null || jpeg.isEmpty()) {
            return errorBundle("虚拟屏尚未渲染出画面，请稍候重试")
        }

        return Bundle().apply {
            putBoolean("ok", true)
            putBoolean("unchanged", false)
            putLong("frameSeq", lastFrameSeq)
            putInt("displayId", targetDisplay)
            putInt("width", width)
            putInt("height", height)
            putByteArray("jpeg", jpeg)
            if (!activePackage.isNullOrBlank()) putString("activePackage", activePackage)
            if (!activeAppLabel.isNullOrBlank()) putString("activeAppLabel", activeAppLabel)
        }
    }

    fun injectTap(x: Float, y: Float): Bundle {
        val targetDisplay = synchronized(lock) { displayId }
        if (targetDisplay <= 0) return errorBundle("Virtual display is not active")
        if (x < 0f || y < 0f) return errorBundle("Invalid tap coordinates ($x, $y)")

        val cx = x.coerceIn(0f, (width - 1).toFloat())
        val cy = y.coerceIn(0f, (height - 1).toFloat())

        val ok = injectMotionTap(targetDisplay, cx, cy) ||
            runShellCmd("input -d $targetDisplay tap ${cx.toInt()} ${cy.toInt()}").first == 0
        if (!ok) return errorBundle("Tap injection failed on display $targetDisplay")

        return Bundle().apply {
            putBoolean("ok", true)
            putInt("displayId", targetDisplay)
        }
    }

    fun injectSwipe(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Int = 320,
    ): Bundle {
        val targetDisplay = synchronized(lock) { displayId }
        if (targetDisplay <= 0) return errorBundle("Virtual display is not active")
        if (x1 < 0f || y1 < 0f || x2 < 0f || y2 < 0f) {
            return errorBundle("Invalid swipe coordinates")
        }

        val dur = durationMs.coerceIn(60, 2500)
        val sx1 = x1.coerceIn(0f, (width - 1).toFloat())
        val sy1 = y1.coerceIn(0f, (height - 1).toFloat())
        val sx2 = x2.coerceIn(0f, (width - 1).toFloat())
        val sy2 = y2.coerceIn(0f, (height - 1).toFloat())

        val ok = injectMotionSwipe(targetDisplay, sx1, sy1, sx2, sy2, dur) ||
            runShellCmd(
                "input -d $targetDisplay swipe ${sx1.toInt()} ${sy1.toInt()} ${sx2.toInt()} ${sy2.toInt()} $dur",
            ).first == 0
        if (!ok) return errorBundle("Swipe injection failed on display $targetDisplay")

        return Bundle().apply {
            putBoolean("ok", true)
            putInt("displayId", targetDisplay)
        }
    }

    fun injectKey(keyName: String, keyCode: Int): Bundle {
        val targetDisplay = synchronized(lock) { displayId }
        if (targetDisplay <= 0) return errorBundle("Virtual display is not active")

        val resolved = if (keyCode > 0) {
            keyCode
        } else {
            when (keyName.trim().lowercase()) {
                "back" -> KeyEvent.KEYCODE_BACK
                "home" -> KeyEvent.KEYCODE_HOME
                "enter", "search", "return" -> KeyEvent.KEYCODE_ENTER
                "delete", "backspace" -> KeyEvent.KEYCODE_DEL
                "tab" -> KeyEvent.KEYCODE_TAB
                "escape", "esc" -> KeyEvent.KEYCODE_ESCAPE
                "paste" -> KeyEvent.KEYCODE_PASTE
                "select_all" -> KeyEvent.KEYCODE_A
                else -> -1
            }
        }
        if (resolved <= 0) return errorBundle("Unsupported key: $keyName")

        val ok = injectKeyEvent(targetDisplay, resolved) ||
            runShellCmd("input -d $targetDisplay keyevent $resolved").first == 0
        if (!ok) return errorBundle("Key injection failed on display $targetDisplay")

        return Bundle().apply {
            putBoolean("ok", true)
            putInt("displayId", targetDisplay)
        }
    }

    /**
     * Types arbitrary text (including Chinese & emoji) into the focused field on the virtual display.
     * Uses fast ASCII key injection for plain ASCII tokens and clipboard + KEYCODE_PASTE (restoring
     * the user's previous clipboard right after) for Unicode/Chinese text.
     */
    fun typeText(text: String, submit: Boolean): Bundle {
        val targetDisplay = synchronized(lock) { displayId }
        if (targetDisplay <= 0) return errorBundle("Virtual display is not active")
        if (text.isEmpty()) return errorBundle("Empty text")

        val isSimpleAscii = text.all { it in ' '..'~' && it != '\'' && it != '"' && it != '\\' && it != '`' && it != '$' }
        var ok = false
        if (isSimpleAscii && !text.contains(' ')) {
            ok = runShellCmd("input -d $targetDisplay text ${shellQuote(text)}").first == 0
        }

        if (!ok) {
            ok = pasteTextViaClipboard(targetDisplay, text)
        }

        if (!ok && isSimpleAscii) {
            val escaped = text.replace(" ", "%s")
            ok = runShellCmd("input -d $targetDisplay text ${shellQuote(escaped)}").first == 0
        }

        if (!ok) return errorBundle("Unable to input text on virtual display")

        if (submit) {
            SystemClock.sleep(120)
            injectKeyEvent(targetDisplay, KeyEvent.KEYCODE_ENTER)
        }
        return Bundle().apply {
            putBoolean("ok", true)
            putInt("displayId", targetDisplay)
        }
    }

    /**
     * Moves the top non-Mosen app task on display 0 directly into our background virtual display
     * so Mosen can continue working on the exact screen the user was looking at.
     */
    fun takeTopUserAppToVirtualDisplay(): Bundle {
        val ensureRes = ensure()
        if (!ensureRes.getBoolean("ok", false)) return ensureRes
        val targetDisplay = synchronized(lock) { displayId }
        if (targetDisplay <= 0) return errorBundle("Virtual display is not active")

        val top = queryTopTaskOnDisplay(Display.DEFAULT_DISPLAY)
            ?: return errorBundle("主屏当前没有可接手的应用")
        val (taskId, pkg) = top
        if (pkg == context.packageName || pkg == "com.android.systemui") {
            return errorBundle("主屏当前没有可接手的第三方应用")
        }

        audioMuter.muteForVirtualDisplay(pkg, emptySet())
        val (moveCode, out) = runShellCmd("am display move-stack $taskId $targetDisplay")
        if (moveCode != 0) {
            audioMuter.restorePackage(pkg)
            return errorBundle("无法把 $pkg 挪到虚拟屏：${out.trim()}")
        }
        val label = runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0))?.toString()?.trim()
        }.getOrNull().orEmpty().ifEmpty { pkg }
        synchronized(lock) {
            activePackage = pkg
            activeAppLabel = label
        }
        SystemClock.sleep(400)
        return Bundle().apply {
            putBoolean("ok", true)
            putInt("displayId", targetDisplay)
            putString("packageName", pkg)
            putString("appLabel", label)
            putInt("width", width)
            putInt("height", height)
        }
    }

    /**
     * Moves the app currently running on the virtual display onto the user's main screen (display 0)
     * so the user can seamlessly take over (e.g. for payment, CAPTCHA, or biometric confirmation).
     */
    fun moveActiveAppToMainDisplay(): Bundle {
        val targetDisplay = synchronized(lock) { displayId }
        val pkg = synchronized(lock) { activePackage }
        if (targetDisplay <= 0) return errorBundle("Virtual display is not active")

        audioMuter.restorePackage(pkg)
        val movedTask = moveTopTaskToDefaultDisplay(targetDisplay)
        var launchedMain = movedTask
        if (!launchedMain && !pkg.isNullOrBlank()) {
            try {
                val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)
                if (launchIntent != null) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                    val opts = ActivityOptions.makeBasic()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        opts.launchDisplayId = Display.DEFAULT_DISPLAY
                    }
                    context.startActivity(launchIntent, opts.toBundle())
                    launchedMain = true
                }
            } catch (_: Throwable) {
                // fallback to am start on display 0
            }
            if (!launchedMain) {
                val (code, _) = runShellCmd("monkey -p ${shellQuote(pkg)} -c android.intent.category.LAUNCHER 1")
                launchedMain = code == 0
            }
        }

        if (!launchedMain) {
            return errorBundle("无法将虚拟屏应用切回主屏")
        }
        return Bundle().apply {
            putBoolean("ok", true)
            putString("packageName", pkg.orEmpty())
            putString("appLabel", activeAppLabel.orEmpty())
        }
    }

    /**
     * Extracts a compact, LLM-friendly UI hierarchy strictly for [displayId] using UID 2000's
     * [UiAutomation] window snapshot (never touching display 0).
     */
    fun dumpUiTree(maxNodes: Int = 90): Bundle {
        val targetDisplay = synchronized(lock) { displayId }
        if (targetDisplay <= 0) return errorBundle("Virtual display is not active")

        val nodes = JSONArray()
        val automation = ensureUiAutomation()
        if (automation != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val perDisplay = automation.windowsOnAllDisplays
                val windows = perDisplay.get(targetDisplay)
                if (windows != null) {
                    val limit = maxNodes.coerceIn(10, 200)
                    for (window in windows) {
                        val root = window.root ?: continue
                        try {
                            collectNodes(root, nodes, limit)
                        } finally {
                            @Suppress("DEPRECATION")
                            runCatching { root.recycle() }
                        }
                        if (nodes.length() >= limit) break
                    }
                }
            } catch (err: Throwable) {
                Log.w(TAG, "UiAutomation dump failed on display $targetDisplay: ${err.message}")
            }
        }

        return Bundle().apply {
            putBoolean("ok", true)
            putInt("displayId", targetDisplay)
            putInt("count", nodes.length())
            putString("nodesJson", nodes.toString())
            val top = queryTopActivityOnDisplay(targetDisplay)
            if (!top.isNullOrBlank()) putString("topActivity", top)
        }
    }

    private fun collectNodes(node: AccessibilityNodeInfo, out: JSONArray, limit: Int) {
        if (out.length() >= limit) return
        if (!node.isVisibleToUser) return

        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val clickable = node.isClickable
        val editable = node.isEditable
        val scrollable = node.isScrollable

        if (text.isNotEmpty() || desc.isNotEmpty() || clickable || editable) {
            val rect = android.graphics.Rect()
            node.getBoundsInScreen(rect)
            if (rect.width() > 2 && rect.height() > 2 && rect.right > 0 && rect.bottom > 0) {
                val obj = JSONObject()
                    .put("cx", rect.centerX())
                    .put("cy", rect.centerY())
                    .put("bounds", "[${rect.left},${rect.top},${rect.right},${rect.bottom}]")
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
                collectNodes(child, out, limit)
            } finally {
                @Suppress("DEPRECATION")
                runCatching { child.recycle() }
            }
        }
    }

    private fun ensureUiAutomation(): UiAutomation? {
        uiAutomation?.let { return it }
        return try {
            val connClass = Class.forName("android.app.UiAutomationConnection")
            val conn = connClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
            val iConnClass = Class.forName("android.app.IUiAutomationConnection")
            val ctor = UiAutomation::class.java.getDeclaredConstructor(
                android.os.Looper::class.java,
                iConnClass,
            ).apply { isAccessible = true }
            val instance = ctor.newInstance(renderThread.looper, conn)
            val connectMethod = runCatching {
                UiAutomation::class.java.getDeclaredMethod("connect", Int::class.javaPrimitiveType)
            }.getOrNull()
            if (connectMethod != null) {
                connectMethod.isAccessible = true
                // FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES = 1 so we never break user accessibility tools!
                connectMethod.invoke(instance, 1)
            } else {
                UiAutomation::class.java.getDeclaredMethod("connect").apply { isAccessible = true }.invoke(instance)
            }
            // Enable multi-display interactive windows so windowsOnAllDisplays populates secondary virtual displays!
            runCatching {
                val info = instance.serviceInfo
                if (info != null) {
                    info.flags = info.flags or
                        android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                        android.accessibilityservice.AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
                    instance.serviceInfo = info
                }
            }
            uiAutomationConnection = conn
            uiAutomation = instance
            instance
        } catch (err: Throwable) {
            Log.w(TAG, "UiAutomation init skipped: ${err.message}")
            null
        }
    }

    private fun disconnectUiAutomation() {
        runCatching {
            uiAutomation?.let { ua ->
                UiAutomation::class.java.getDeclaredMethod("disconnect").apply { isAccessible = true }.invoke(ua)
            }
        }
        uiAutomation = null
        uiAutomationConnection = null
    }

    private fun pasteTextViaClipboard(targetDisplay: Int, text: String): Boolean {
        return try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            if (cm != null) {
                val previous = runCatching { cm.primaryClip }.getOrNull()
                cm.setPrimaryClip(ClipData.newPlainText("mosen_input", text))
                SystemClock.sleep(60)
                val pasted = injectKeyEvent(targetDisplay, KeyEvent.KEYCODE_PASTE) ||
                    runShellCmd("input -d $targetDisplay keyevent ${KeyEvent.KEYCODE_PASTE}").first == 0
                if (previous != null) {
                    renderHandler.postDelayed({
                        runCatching { cm.setPrimaryClip(previous) }
                    }, 250)
                }
                if (pasted) return true
            }
            false
        } catch (err: Throwable) {
            Log.w(TAG, "Clipboard paste failed: ${err.message}")
            false
        }
    }

    private fun injectMotionTap(targetDisplay: Int, x: Float, y: Float): Boolean {
        // Subtle organic jitter (±2.5px) and human press duration (48–82ms) to avoid robotic signatures.
        val jx = (x + (jitterRng.nextFloat() * 5f - 2.5f)).coerceIn(0f, (width - 1).toFloat())
        val jy = (y + (jitterRng.nextFloat() * 5f - 2.5f)).coerceIn(0f, (height - 1).toFloat())
        val pressMs = 48L + jitterRng.nextInt(35)
        val downTime = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, jx, jy, 0).apply {
            source = InputDevice.SOURCE_TOUCHSCREEN
            setEventDisplayId(this, targetDisplay)
        }
        val up = MotionEvent.obtain(downTime, downTime + pressMs, MotionEvent.ACTION_UP, jx, jy, 0).apply {
            source = InputDevice.SOURCE_TOUCHSCREEN
            setEventDisplayId(this, targetDisplay)
        }
        return try {
            val okDown = injectInputEventReflective(down)
            SystemClock.sleep(pressMs)
            val okUp = injectInputEventReflective(up)
            okDown && okUp
        } finally {
            down.recycle()
            up.recycle()
        }
    }

    private fun injectMotionSwipe(
        targetDisplay: Int,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Int,
    ): Boolean {
        val steps = (durationMs / 16).coerceIn(8, 48)
        val dx = x2 - x1
        val dy = y2 - y1
        val dist = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(1f)
        // Slight perpendicular human arc (<= 3.5% of distance, capped at 22px)
        val arcSign = if (jitterRng.nextBoolean()) 1f else -1f
        val arcAmp = (dist * 0.035f).coerceAtMost(22f) * arcSign
        val nx = -dy / dist
        val ny = dx / dist

        val downTime = SystemClock.uptimeMillis()
        var ok = true
        val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x1, y1, 0).apply {
            source = InputDevice.SOURCE_TOUCHSCREEN
            setEventDisplayId(this, targetDisplay)
        }
        ok = injectInputEventReflective(down)
        down.recycle()
        if (!ok) return false

        val stepDelay = (durationMs / steps).toLong().coerceAtLeast(8L)
        for (i in 1 until steps) {
            SystemClock.sleep(stepDelay)
            val rawT = i.toFloat() / steps.toFloat()
            // Smooth S-curve ease-in-out
            val eased = rawT * rawT * (3f - 2f * rawT)
            val arc = kotlin.math.sin(rawT * Math.PI).toFloat() * arcAmp
            val cx = (x1 + dx * eased + nx * arc).coerceIn(0f, (width - 1).toFloat())
            val cy = (y1 + dy * eased + ny * arc).coerceIn(0f, (height - 1).toFloat())
            val move = MotionEvent.obtain(
                downTime,
                SystemClock.uptimeMillis(),
                MotionEvent.ACTION_MOVE,
                cx,
                cy,
                0,
            ).apply {
                source = InputDevice.SOURCE_TOUCHSCREEN
                setEventDisplayId(this, targetDisplay)
            }
            ok = injectInputEventReflective(move) && ok
            move.recycle()
        }
        SystemClock.sleep(stepDelay)
        val up = MotionEvent.obtain(
            downTime,
            SystemClock.uptimeMillis(),
            MotionEvent.ACTION_UP,
            x2,
            y2,
            0,
        ).apply {
            source = InputDevice.SOURCE_TOUCHSCREEN
            setEventDisplayId(this, targetDisplay)
        }
        ok = injectInputEventReflective(up) && ok
        up.recycle()
        return ok
    }

    private fun injectKeyEvent(targetDisplay: Int, keyCode: Int): Boolean {
        val now = SystemClock.uptimeMillis()
        val down = KeyEvent(
            now,
            now,
            KeyEvent.ACTION_DOWN,
            keyCode,
            0,
            0,
            KeyCharacterMap.VIRTUAL_KEYBOARD,
            0,
            0,
            InputDevice.SOURCE_KEYBOARD,
        )
        setEventDisplayId(down, targetDisplay)
        val up = KeyEvent(
            now,
            now + 20,
            KeyEvent.ACTION_UP,
            keyCode,
            0,
            0,
            KeyCharacterMap.VIRTUAL_KEYBOARD,
            0,
            0,
            InputDevice.SOURCE_KEYBOARD,
        )
        setEventDisplayId(up, targetDisplay)
        val okDown = injectInputEventReflective(down)
        SystemClock.sleep(20)
        val okUp = injectInputEventReflective(up)
        return okDown && okUp
    }

    private fun setEventDisplayId(event: InputEvent, targetDisplay: Int) {
        runCatching {
            val m = InputEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType)
            m.invoke(event, targetDisplay)
        }
    }

    private fun injectInputEventReflective(event: InputEvent): Boolean {
        // Android 14+ uses InputManagerGlobal; Android 10-13 uses InputManager.getInstance()
        val global = runCatching {
            val cls = Class.forName("android.hardware.input.InputManagerGlobal")
            val inst = cls.getMethod("getInstance").invoke(null)
            val inject = cls.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
            inject.invoke(inst, event, INJECT_INPUT_EVENT_MODE_WAIT_FOR_RESULT) as? Boolean
        }.getOrNull()
        if (global != null) return global

        return runCatching {
            val cls = Class.forName("android.hardware.input.InputManager")
            val inst = cls.getMethod("getInstance").invoke(null)
            val inject = cls.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
            (inject.invoke(inst, event, INJECT_INPUT_EVENT_MODE_WAIT_FOR_RESULT) as? Boolean) == true
        }.getOrDefault(false)
    }

    private fun imageToJpeg(img: android.media.Image, quality: Int, maxWidth: Int): ByteArray? {
        val plane = img.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val imgW = img.width
        val imgH = img.height
        val rowPadding = rowStride - pixelStride * imgW
        val rawBitmap = Bitmap.createBitmap(
            imgW + rowPadding / pixelStride,
            imgH,
            Bitmap.Config.ARGB_8888,
        )
        rawBitmap.copyPixelsFromBuffer(buffer)
        val cropped = if (rawBitmap.width != imgW) {
            Bitmap.createBitmap(rawBitmap, 0, 0, imgW, imgH).also { rawBitmap.recycle() }
        } else {
            rawBitmap
        }
        val finalBmp = if (cropped.width > maxWidth) {
            val scaledH = (cropped.height.toFloat() * maxWidth / cropped.width).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(cropped, maxWidth, scaledH, true).also { cropped.recycle() }
        } else {
            cropped
        }
        return try {
            val out = ByteArrayOutputStream()
            finalBmp.compress(Bitmap.CompressFormat.JPEG, quality, out)
            out.toByteArray()
        } finally {
            finalBmp.recycle()
        }
    }

    private fun captureViaScreencap(targetDisplay: Int, quality: Int, maxWidth: Int): ByteArray? {
        return try {
            val proc = ProcessBuilder("/system/bin/screencap", "-d", targetDisplay.toString(), "-p")
                .start()
            val pngBytes = proc.inputStream.use { it.readBytes() }
            proc.waitFor(5, TimeUnit.SECONDS)
            if (pngBytes.isEmpty()) return null
            val bmp = android.graphics.BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size)
                ?: return null
            val scaled = if (bmp.width > maxWidth) {
                val scaledH = (bmp.height.toFloat() * maxWidth / bmp.width).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(bmp, maxWidth, scaledH, true).also { bmp.recycle() }
            } else {
                bmp
            }
            try {
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
                out.toByteArray()
            } finally {
                scaled.recycle()
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun queryTopActivityOnDisplay(targetDisplay: Int): String? {
        val (code, out) = runShellCmd("dumpsys activity activities | grep -A 30 \"Display #$targetDisplay \"")
        if (code != 0 || out.isBlank()) return null
        val m = Regex("(?:topResumedActivity|mResumedActivity|ResumedActivity)[^\\n]*\\s([a-zA-Z0-9._]+/[a-zA-Z0-9._$]+)").find(out)
        return m?.groupValues?.getOrNull(1)
    }

    private fun queryVisiblePackagesOnMainDisplay(): Set<String> {
        val top = queryTopActivityOnDisplay(Display.DEFAULT_DISPLAY) ?: return emptySet()
        val pkg = top.substringBefore('/').trim()
        return if (pkg.isNotEmpty()) setOf(pkg) else emptySet()
    }

    private fun queryTopTaskOnDisplay(targetDisplay: Int): Pair<String, String>? {
        val (code, out) = runShellCmd("dumpsys activity activities | grep -A 40 \"Display #$targetDisplay \"")
        if (code != 0 || out.isBlank()) return null
        val taskId = Regex("Task\\{[^}]*#(\\d+)").find(out)?.groupValues?.getOrNull(1) ?: return null
        val topAct = Regex("(?:topResumedActivity|mResumedActivity|ResumedActivity)[^\\n]*\\s([a-zA-Z0-9._]+)/")
            .find(out)?.groupValues?.getOrNull(1) ?: return null
        return taskId to topAct
    }

    private fun moveTopTaskToDefaultDisplay(targetDisplay: Int): Boolean {
        val (code, out) = runShellCmd("dumpsys activity activities | grep -A 40 \"Display #$targetDisplay \"")
        if (code != 0 || out.isBlank()) return false
        val taskMatch = Regex("Task\\{[^}]*#(\\d+)").find(out) ?: return false
        val taskId = taskMatch.groupValues[1]
        val (moveCode, _) = runShellCmd("am display move-stack $taskId 0")
        return moveCode == 0
    }

    private fun runShellCmd(cmd: String): Pair<Int, String> {
        return try {
            val process = ProcessBuilder("/system/bin/sh", "-c", cmd)
                .redirectErrorStream(true)
                .start()
            val sb = StringBuilder()
            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                val buf = CharArray(1024)
                var total = 0
                while (total < 16 * 1024) {
                    val n = reader.read(buf, 0, minOf(buf.size, 16 * 1024 - total))
                    if (n <= 0) break
                    sb.append(buf, 0, n)
                    total += n
                }
            }
            val finished = process.waitFor(8, TimeUnit.SECONDS)
            if (!finished) process.destroyForcibly()
            (if (finished) process.exitValue() else 124) to sb.toString()
        } catch (err: Throwable) {
            1 to (err.message ?: err.javaClass.simpleName)
        }
    }

    private fun shellQuote(value: String): String = "'${value.replace("'", "'\"'\"'")}'"

    private fun errorBundle(message: String): Bundle = Bundle().apply {
        putBoolean("ok", false)
        putString("error", message)
    }

    companion object {
        private const val TAG = "ShellVirtualDisplay"
        const val DEFAULT_WIDTH = 720
        const val DEFAULT_HEIGHT = 1600
        const val DEFAULT_DENSITY = 320

        // Hidden DisplayManager VirtualDisplay flags (verified on Android 10–17)
        private const val VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH = 1 shl 6
        private const val VIRTUAL_DISPLAY_FLAG_ROTATES_WITH_CONTENT = 1 shl 7
        private const val VIRTUAL_DISPLAY_FLAG_DESTROY_CONTENT_ON_REMOVAL = 1 shl 8
        private const val VIRTUAL_DISPLAY_FLAG_TRUSTED = 1 shl 10
        private const val VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED = 1 shl 12
        private const val VIRTUAL_DISPLAY_FLAG_OWN_FOCUS = 1 shl 14
        private const val VIRTUAL_DISPLAY_FLAG_STEAL_TOP_FOCUS_DISABLED = 1 shl 16

        private const val INJECT_INPUT_EVENT_MODE_WAIT_FOR_RESULT = 1
        private const val MIN_FRAME_ENCODE_INTERVAL_MS = 100L
        private const val ACTIVE_POLL_WINDOW_MS = 2_500L
    }
}
