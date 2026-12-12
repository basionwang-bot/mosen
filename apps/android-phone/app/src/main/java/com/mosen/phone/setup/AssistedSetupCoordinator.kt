/*
 * Guided foolproof auto-navigator for System Settings (Developer Options -> USB Debugging ->
 * Wireless Debugging -> 6-digit pairing dialog auto-read -> UID 2000 helper attach -> return to Mosen).
 * Navigation strategies adapted from wangzan101/Mika (Apache-2.0).
 */
package com.mosen.phone.setup

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Rect
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.mosen.phone.MainActivity
import com.mosen.phone.shell.ShellHelperClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class GuidedAssistState(
    val active: Boolean = false,
    val statusText: String? = null,
    val waitingForUserTap: Boolean = false,
    val fallbackToManual: Boolean = false,
    val lastError: String? = null,
)

object AssistedSetupCoordinator {
    private const val TAG = "MosenAutoSetup"
    private const val STEP_TIMEOUT_MS = 65_000L
    private const val PAIR_WATCH_TIMEOUT_MS = 180_000L
    private const val CHECK_MS = 380L
    private const val SCROLL_MS = 620L
    private const val MAX_NODES = 420

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(GuidedAssistState())
    val state: StateFlow<GuidedAssistState> = _state.asStateFlow()

    private var activeJob: Job? = null
    private var watcherJob: Job? = null

    fun isActive(): Boolean = _state.value.active || watcherJob?.isActive == true

    fun cancel(context: Context) {
        activeJob?.cancel()
        activeJob = null
        watcherJob?.cancel()
        watcherJob = null
        MosenSetupAccessibilityService.instance.value?.hideBanner()
        BuiltinShellController.get(context).stopPairingDiscovery()
        PairingNotificationHelper.cancel(context)
        _state.value = GuidedAssistState()
    }

    /**
     * One-tap entry point: when Accessibility is enabled, automatically navigates through
     * Developer Options -> USB Debugging -> Wireless Debugging -> Pairing Code dialog and
     * auto-reads the 6-digit code. Falls back cleanly to manual steps + notification input if needed.
     */
    fun startAutoSetup(context: Context) {
        val app = context.applicationContext
        val controller = BuiltinShellController.get(app)
        if (ShellHelperClient.state.value.connected) {
            _state.value = GuidedAssistState(active = false, statusText = "Mosen 系统底座已经就绪")
            return
        }

        // If already paired previously and Wireless Debugging is already on, try instant connect first!
        if (controller.isPairedBefore() && DeveloperSettings.wirelessDebugging(app.contentResolver)) {
            activeJob?.cancel()
            activeJob = scope.launch {
                _state.value = GuidedAssistState(active = true, statusText = "正在自动唤醒 Mosen…")
                val ok = controller.connectAndLaunch()
                if (ok) {
                    _state.value = GuidedAssistState(active = false, statusText = "已自动连接成功")
                    return@launch
                }
                // Fall through to full guided pairing if key was revoked or wireless debugging dropped.
                runGuidedSequence(app)
            }
            return
        }

        activeJob?.cancel()
        activeJob = scope.launch {
            runGuidedSequence(app)
        }
    }

    /**
     * Manual fallback entry: opens Wireless Debugging page directly while watching for pairing port
     * and posting the notification inline input box.
     */
    fun openWirelessSettingsForManualPairing(context: Context) {
        val app = context.applicationContext
        val controller = BuiltinShellController.get(app)
        controller.startPairingDiscovery()
        startPairingWatcher(app)
        PairingNotificationHelper.showInputPrompt(app, controller.state.value.pairingPortFound)
        openTrustedSettings(app, DeveloperSettings.wirelessDebuggingPage())
    }

    private suspend fun runGuidedSequence(app: Context) {
        val service = MosenSetupAccessibilityService.instance.value
        val controller = BuiltinShellController.get(app)
        if (service == null) {
            _state.value = GuidedAssistState(
                active = false,
                fallbackToManual = true,
                lastError = "请先开启「Mosen 引导协助」开关，再让 Mosen 自动配置",
            )
            return
        }

        _state.value = GuidedAssistState(active = true, statusText = "正在自动打开系统设置…")
        service.showBanner("Mosen 正在帮你配置手机，请稍候…", waitingForUser = false)
        controller.startPairingDiscovery()
        startPairingWatcher(app)

        val profile = withContext(Dispatchers.IO) { DeveloperOptionsProfiles.forCurrentDevice() }
        val cr = app.contentResolver

        try {
            // 1. Developer Options
            if (!DeveloperSettings.developerOptions(cr)) {
                updateBanner(service, "正在开启系统准备模式…", waiting = false)
                val intents = when (profile.start) {
                    DeveloperOptionsStart.AboutPhone -> DeveloperSettings.aboutPhone()
                    DeveloperOptionsStart.DeveloperOptions -> DeveloperSettings.developerOptionsPage()
                }
                if (!openTrustedSettings(app, intents) || !enableDeveloperOptions(app, service, profile)) {
                    finishWithManualFallback(app, service, "未能自动打开开发者选项，请按页面提示手动点 7 次版本号")
                    return
                }
            }

            if (ShellHelperClient.state.value.connected) {
                finishSuccess(app, service)
                return
            }

            // 2. USB Debugging (keeps helper working smoothly even after disconnecting Wi-Fi)
            if (!DeveloperSettings.usbDebugging(cr)) {
                updateBanner(service, "正在打开基础调试开关…", waiting = false)
                if (!openTrustedSettings(app, DeveloperSettings.usbDebuggingPage()) ||
                    !enableUsbDebugging(app, service)
                ) {
                    Log.w(TAG, "USB debugging auto-enable skipped/timed out; continuing to wireless debugging")
                }
            }

            // 3. Wireless Debugging -> Pair device with pairing code
            updateBanner(service, "正在打开无线配对窗口…", waiting = false)
            if (!openTrustedSettings(app, DeveloperSettings.wirelessDebuggingPage())) {
                finishWithManualFallback(app, service, "无法打开无线调试页面，请手动前往设置")
                return
            }

            PairingNotificationHelper.showInputPrompt(app, controller.state.value.pairingPortFound)
            val openedDialog = openWirelessPairingDialog(app, service, profile.wirelessLayout)
            if (!openedDialog && !ShellHelperClient.state.value.connected) {
                updateBanner(service, "请点「使用配对码配对设备」，看到数字 Mosen 会自动读取", waiting = true)
            } else if (!ShellHelperClient.state.value.connected) {
                updateBanner(service, "已打开配对码窗口，正在自动读取并配对…", waiting = false)
            }

            // Wait up to 35s for PairingWatcher to auto-read the 6-digit code and attach the helper.
            val connected = withTimeoutOrNull(35_000L) {
                while (isActive && !ShellHelperClient.state.value.connected) {
                    delay(350L)
                }
                ShellHelperClient.state.value.connected
            } ?: false

            if (connected) {
                finishSuccess(app, service)
            } else {
                _state.update {
                    it.copy(
                        active = false,
                        waitingForUserTap = true,
                        fallbackToManual = true,
                        statusText = "如果屏幕上已经显示 6 位配对码，也可以下拉通知栏直接输入",
                    )
                }
                service.hideBanner()
            }
        } catch (e: CancellationException) {
            service.hideBanner()
            throw e
        } catch (e: Throwable) {
            Log.e(TAG, "Auto setup threw", e)
            finishWithManualFallback(app, service, "自动引导中断，请按下方简易提示完成")
        }
    }

    /** Watches System Settings windows for the 6-digit pairing code and pairs automatically. */
    private fun startPairingWatcher(app: Context) {
        watcherJob?.cancel()
        watcherJob = scope.launch(Dispatchers.Default) {
            val controller = BuiltinShellController.get(app)
            val settingsPkg = resolveSettingsPackage(app.packageManager)
            val triedCodes = HashSet<String>()

            withTimeoutOrNull(PAIR_WATCH_TIMEOUT_MS) {
                while (isActive && !ShellHelperClient.state.value.connected) {
                    val service = MosenSetupAccessibilityService.instance.value
                    val portFound = controller.state.value.pairingPortFound
                    if (portFound != null && service == null) {
                        PairingNotificationHelper.showInputPrompt(app, portFound)
                    }

                    if (service != null && settingsPkg != null) {
                        val reading = readPairingDialog(service, settingsPkg)
                        val code = reading?.code
                        if (code != null && code !in triedCodes) {
                            val effectivePort = reading.port ?: controller.state.value.pairingPortFound
                            if (effectivePort != null || controller.state.value.phase == WirelessSetupPhase.DiscoveringPairingPort) {
                                triedCodes += code
                                Log.i(TAG, "Auto-detected 6-digit pairing code on Settings dialog (port=$effectivePort)")
                                updateBanner(service, "已自动读到配对码，正在完成连接…", waiting = false)
                                val ok = controller.pairAndLaunch(code, effectivePort)
                                if (ok) {
                                    finishSuccess(app, service)
                                    return@withTimeoutOrNull
                                } else {
                                    // Allow retry if code refreshed or port hadn't settled yet.
                                    delay(1_200L)
                                    triedCodes.remove(code)
                                    PairingNotificationHelper.showInputPrompt(app, controller.state.value.pairingPortFound)
                                }
                            }
                        }
                    }
                    delay(450L)
                }
            }
        }
    }

    private fun readPairingDialog(
        service: MosenSetupAccessibilityService,
        settingsPkg: String,
    ): PairingDialogReading? {
        for (window in service.windowsOnDefaultDisplay()) {
            val root = runCatching { window.root }.getOrNull() ?: continue
            if (root.packageName?.toString() != settingsPkg) continue
            val texts = root.breadthFirst(MAX_NODES)
                .mapNotNull { it.text?.toString()?.takeIf { s -> s.isNotBlank() } }
                .toList()
            val parsed = PairingScreenParser.parse(texts)
            if (parsed.looksLikePairingDialog && parsed.code != null) {
                return parsed
            }
        }
        return null
    }

    private suspend fun enableDeveloperOptions(
        app: Context,
        service: MosenSetupAccessibilityService,
        profile: DeveloperOptionsProfile,
    ): Boolean {
        val pm = app.packageManager
        val settingsPkg = resolveSettingsPackage(pm) ?: return false
        val res = runCatching { pm.getResourcesForApplication(settingsPkg) }.getOrNull()
        val aboutLabels = ABOUT_TITLES + res.strings(settingsPkg, "about_settings", "my_device_info", "device_info_settings")
        val devLabels = DEV_TITLES + res.strings(settingsPkg, "development_settings_title")
        val targetLabels = profile.targetLabels + res.strings(settingsPkg, *profile.targetResourceNames.toTypedArray())
        val targetIds = profile.targetResourceNames.mapTo(mutableSetOf()) { "$settingsPkg:id/$it" }
        val expectedStartLabels = if (profile.start == DeveloperOptionsStart.DeveloperOptions) devLabels else aboutLabels

        var onIntermediate = false
        var openedIntermediate = false
        var taps = 0
        var scrolls = 0
        var idle = 0

        return withTimeoutOrNull(STEP_TIMEOUT_MS) {
            delay(CHECK_MS)
            while (isActive && MosenSetupAccessibilityService.instance.value === service) {
                if (DeveloperSettings.developerOptions(app.contentResolver)) return@withTimeoutOrNull true
                val frame = focusedAppWindow(service)
                val pkg = frame?.first
                if (pkg in SYSTEM_PROMPT_PACKAGES) {
                    updateBanner(service, "请验证一下锁屏密码或点「允许」", waiting = true)
                    delay(CHECK_MS)
                    continue
                }
                val root = frame?.second
                if (pkg != settingsPkg || root == null) {
                    delay(CHECK_MS)
                    continue
                }
                val nodes = collectSettingsNodes(root, settingsPkg)
                if (nodes.any { it.isModalPrompt() }) {
                    updateBanner(service, "请验证一下锁屏密码或点「允许」", waiting = true)
                    delay(CHECK_MS)
                    continue
                }
                updateBanner(service, "Mosen 正在开启系统准备模式…", waiting = false)

                val heading = frame.third
                if (openedIntermediate && !onIntermediate && matchesHeading(heading, nodes, profile.intermediateLabels)) {
                    onIntermediate = true
                    scrolls = 0
                }
                val expected = if (onIntermediate) profile.intermediateLabels else expectedStartLabels
                if (!matchesHeading(heading, nodes, expected)) {
                    delay(CHECK_MS)
                    continue
                }

                if (profile.intermediateLabels.isNotEmpty() && !onIntermediate) {
                    val row = findRow(nodes, settingsPkg, profile.intermediateLabels, emptySet())
                    if (row != null) {
                        openedIntermediate = true
                        clickOrTap(service, row)
                        delay(CHECK_MS)
                        continue
                    }
                } else {
                    val maxTaps = if (profile.action == DeveloperOptionsAction.TapVersion) profile.maxVersionTaps else 1
                    if (taps < maxTaps) {
                        val target = when (profile.action) {
                            DeveloperOptionsAction.TapVersion -> findRow(nodes, settingsPkg, targetLabels, targetIds)
                            DeveloperOptionsAction.EnableSwitch -> findOffSwitch(nodes, settingsPkg, targetLabels, allowUnlabelled = false)
                        }
                        if (target != null) {
                            taps++
                            clickOrTap(service, target)
                            delay(210L)
                            continue
                        }
                    }
                }

                if (taps == 0 && scrolls < 6 && scrollForward(nodes)) {
                    scrolls++
                    delay(SCROLL_MS)
                } else {
                    if (taps == 0 && ++idle >= 5) return@withTimeoutOrNull false
                    delay(CHECK_MS)
                }
            }
            false
        } ?: false
    }

    private suspend fun enableUsbDebugging(app: Context, service: MosenSetupAccessibilityService): Boolean {
        val pm = app.packageManager
        val settingsPkg = resolveSettingsPackage(pm) ?: return false
        val res = runCatching { pm.getResourcesForApplication(settingsPkg) }.getOrNull()
        val devLabels = DEV_TITLES + res.strings(settingsPkg, "development_settings_title")
        val usbLabels = USB_DEBUG_TITLES + res.strings(settingsPkg, "enable_adb")
        var tapped = false
        var scrolls = 0

        return withTimeoutOrNull(35_000L) {
            delay(CHECK_MS)
            while (isActive && MosenSetupAccessibilityService.instance.value === service) {
                if (DeveloperSettings.usbDebugging(app.contentResolver)) return@withTimeoutOrNull true
                val frame = focusedAppWindow(service)
                val pkg = frame?.first
                val root = frame?.second
                if (pkg in SYSTEM_PROMPT_PACKAGES) {
                    updateBanner(service, "看到弹窗请点一下「允许 / 确定」", waiting = true)
                    delay(CHECK_MS)
                    continue
                }
                if (pkg != settingsPkg || root == null) {
                    delay(CHECK_MS)
                    continue
                }
                val nodes = collectSettingsNodes(root, settingsPkg)
                if (nodes.any { it.isModalPrompt() }) {
                    updateBanner(service, "看到弹窗请点一下「允许 / 确定」", waiting = true)
                    delay(CHECK_MS)
                    continue
                }
                if (!matchesHeading(frame.third, nodes, devLabels)) {
                    delay(CHECK_MS)
                    continue
                }
                if (!tapped) {
                    val toggle = findOffSwitch(nodes, settingsPkg, usbLabels, allowUnlabelled = false)
                    if (toggle != null) {
                        tapped = true
                        clickOrTap(service, toggle)
                        updateBanner(service, "看到弹窗请点一下「允许 / 确定」", waiting = true)
                    } else if (scrolls < 7 && scrollForward(nodes)) {
                        scrolls++
                        delay(SCROLL_MS)
                    }
                }
                delay(CHECK_MS)
            }
            false
        } ?: false
    }

    private suspend fun openWirelessPairingDialog(
        app: Context,
        service: MosenSetupAccessibilityService,
        layout: WirelessSetupLayout,
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val pm = app.packageManager
        val settingsPkg = resolveSettingsPackage(pm) ?: return false
        val res = runCatching { pm.getResourcesForApplication(settingsPkg) }.getOrNull()
        val devLabels = DEV_TITLES + res.strings(settingsPkg, "development_settings_title")
        val wirelessLabels = WIRELESS_TITLES + res.strings(settingsPkg, "enable_adb_wireless", "adb_wireless_settings")
        val switchLabels = wirelessLabels + WIRELESS_SWITCH_TITLES +
            res.strings(settingsPkg, "wireless_debugging_main_switch_title")
        val pairingLabels = PAIRING_TITLES + res.strings(settingsPkg, "adb_pair_method_code_title")

        var switchTapped = false
        var wirelessOpened = false
        var pairingRowSeen = false
        var scrolls = 0

        return withTimeoutOrNull(STEP_TIMEOUT_MS) {
            delay(CHECK_MS)
            while (isActive && MosenSetupAccessibilityService.instance.value === service) {
                if (ShellHelperClient.state.value.connected) return@withTimeoutOrNull true
                val frame = focusedAppWindow(service)
                val pkg = frame?.first
                val root = frame?.second
                if (pkg in SYSTEM_PROMPT_PACKAGES) {
                    updateBanner(service, "请勾选「始终允许」并点「允许」", waiting = true)
                    delay(CHECK_MS)
                    continue
                }
                if (pkg != settingsPkg || root == null) {
                    delay(CHECK_MS)
                    continue
                }
                val nodes = collectSettingsNodes(root, settingsPkg)
                // If the pairing dialog itself is already open, stop tapping and let PairingWatcher read it!
                val texts = nodes.mapNotNull { it.text?.toString()?.takeIf { s -> s.isNotBlank() } }
                if (PairingScreenParser.parse(texts).looksLikePairingDialog) {
                    return@withTimeoutOrNull true
                }
                if (nodes.any { it.isModalPrompt() }) {
                    updateBanner(service, "请勾选「始终允许」并点「允许」", waiting = true)
                    delay(CHECK_MS)
                    continue
                }

                val heading = frame.third
                val onDevPage = matchesHeading(heading, nodes, devLabels)
                val onWirelessPage = !onDevPage && matchesHeading(heading, nodes, wirelessLabels)
                val wirelessOn = DeveloperSettings.wirelessDebugging(app.contentResolver)

                if (!switchTapped && !wirelessOn) {
                    val toggle = when {
                        layout == WirelessSetupLayout.DeveloperOptionsSwitch && onDevPage ->
                            findOffSwitch(nodes, settingsPkg, switchLabels, allowUnlabelled = false)
                        onWirelessPage ->
                            findOffSwitch(nodes, settingsPkg, switchLabels, allowUnlabelled = layout != WirelessSetupLayout.Standard)
                        else -> null
                    }
                    if (toggle != null) {
                        switchTapped = true
                        clickOrTap(service, toggle)
                        updateBanner(service, "请勾选「始终允许」并点「允许」", waiting = true)
                        delay(700L)
                        continue
                    }
                }

                if (onWirelessPage && wirelessOn) {
                    val pairRow = findRow(nodes, settingsPkg, pairingLabels, setOf("$settingsPkg:id/adb_pair_method_code_pref"))
                    if (pairRow != null) {
                        if (pairingRowSeen) {
                            updateBanner(service, "正在打开 6 位配对码…", waiting = false)
                            if (clickOrTap(service, pairRow)) {
                                delay(500L)
                                return@withTimeoutOrNull true
                            }
                        } else {
                            pairingRowSeen = true
                        }
                    } else if (scrolls < 5 && scrollForward(nodes)) {
                        scrolls++
                        delay(SCROLL_MS)
                        continue
                    }
                }

                if (onDevPage && !wirelessOpened) {
                    val wirelessRow = findRow(nodes, settingsPkg, wirelessLabels, setOf("$settingsPkg:id/toggle_adb_wireless"))
                    if (wirelessRow != null) {
                        if (layout != WirelessSetupLayout.DeveloperOptionsSwitch || wirelessOn) {
                            wirelessOpened = true
                            clickOrTap(service, wirelessRow)
                            delay(500L)
                            continue
                        }
                    } else if (scrolls < 10 && scrollForward(nodes)) {
                        scrolls++
                        delay(SCROLL_MS)
                        continue
                    }
                }

                delay(CHECK_MS)
            }
            false
        } ?: false
    }

    private suspend fun finishSuccess(app: Context, service: MosenSetupAccessibilityService) {
        PairingNotificationHelper.cancel(app)
        BuiltinShellController.get(app).stopPairingDiscovery()
        watcherJob?.cancel()
        watcherJob = null
        updateBanner(service, "准备完成！正在回到 Mosen…", waiting = false)
        delay(650L)
        service.hideBanner()
        _state.value = GuidedAssistState(active = false, statusText = "Mosen 系统底座已就绪")
        runCatching {
            app.startActivity(
                Intent(app, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP,
                ),
            )
        }
    }

    private fun finishWithManualFallback(app: Context, service: MosenSetupAccessibilityService, reason: String) {
        service.hideBanner()
        _state.value = GuidedAssistState(
            active = false,
            fallbackToManual = true,
            lastError = reason,
        )
        runCatching {
            app.startActivity(
                Intent(app, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP,
                ),
            )
        }
    }

    private fun updateBanner(service: MosenSetupAccessibilityService, text: String, waiting: Boolean) {
        _state.update { it.copy(statusText = text, waitingForUserTap = waiting) }
        service.showBanner(text, waitingForUser = waiting)
    }

    private fun openTrustedSettings(app: Context, intents: List<Intent>): Boolean {
        val pm = app.packageManager
        val settingsPkg = resolveSettingsPackage(pm) ?: return false
        for (raw in intents) {
            val intent = Intent(raw).setPackage(settingsPkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val resolved = runCatching {
                pm.resolveActivity(intent, PackageManager.MATCH_SYSTEM_ONLY or PackageManager.MATCH_DEFAULT_ONLY)
            }.getOrNull()
            if (resolved?.activityInfo?.packageName == settingsPkg) {
                if (runCatching { app.startActivity(intent) }.isSuccess) return true
            }
        }
        return false
    }

    private fun resolveSettingsPackage(pm: PackageManager): String? = runCatching {
        pm.resolveActivity(
            Intent(Settings.ACTION_SETTINGS),
            PackageManager.MATCH_SYSTEM_ONLY or PackageManager.MATCH_DEFAULT_ONLY,
        )?.activityInfo?.packageName
    }.getOrNull()

    private fun focusedAppWindow(service: MosenSetupAccessibilityService): Triple<String, AccessibilityNodeInfo, String?>? {
        val win = service.windowsOnDefaultDisplay()
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && (it.isActive || it.isFocused) }
            .maxByOrNull { it.layer } ?: return null
        val root = runCatching { win.root }.getOrNull() ?: return null
        val pkg = root.packageName?.toString() ?: return null
        return Triple(pkg, root, win.title?.toString()?.trim())
    }

    private fun collectSettingsNodes(root: AccessibilityNodeInfo, pkg: String): List<AccessibilityNodeInfo> =
        runCatching {
            root.breadthFirst(MAX_NODES).filter { it.isVisibleToUser && it.packageName?.toString() == pkg }.toList()
        }.getOrDefault(emptyList())

    private fun matchesHeading(title: String?, nodes: List<AccessibilityNodeInfo>, labels: Set<String>): Boolean {
        if (title != null && labels.any { it.equals(title, ignoreCase = true) }) return true
        return nodes.any { n ->
            n.matchesLabels(labels) && n.selfAndAncestors(3).none { it.isClickable || it.isCheckable }
        }
    }

    private fun findRow(
        nodes: List<AccessibilityNodeInfo>,
        pkg: String,
        labels: Set<String>,
        ids: Set<String>,
    ): AccessibilityNodeInfo? {
        val matches = nodes.asSequence()
            .filter { it.isEnabled && !it.isCheckable && (it.matchesLabels(labels) || it.viewIdResourceName in ids) }
            .mapNotNull { node ->
                node.selfAndAncestors(3).firstOrNull {
                    it.packageName?.toString() == pkg && it.isVisibleToUser && it.isEnabled && it.isClickable && !it.isCheckable
                } ?: node.takeIf { it.className == "android.widget.TextView" && it.matchesLabels(labels) }
            }
            .distinct()
            .take(2)
            .toList()
        return matches.firstOrNull()
    }

    private fun findOffSwitch(
        nodes: List<AccessibilityNodeInfo>,
        pkg: String,
        labels: Set<String>,
        allowUnlabelled: Boolean,
    ): AccessibilityNodeInfo? {
        val switches = nodes.filter {
            it.isVisibleToUser && it.isEnabled && it.isCheckable && !it.isChecked &&
                (it.className?.endsWith("Switch") == true || it.viewIdResourceName in SWITCH_IDS)
        }
        val labelled = switches.filter { node ->
            val siblingMatch = node.parent?.breadthFirst(14)?.any { label ->
                label.packageName?.toString() == pkg && label.isVisibleToUser && !label.isCheckable && label.matchesLabels(labels)
            } == true
            node.matchesLabels(labels) || siblingMatch
        }
        return if (labelled.isEmpty() && allowUnlabelled) switches.singleOrNull() else labelled.firstOrNull()
    }

    private fun scrollForward(nodes: List<AccessibilityNodeInfo>): Boolean {
        val list = nodes.firstOrNull { n ->
            n.isEnabled && n.isScrollable && n.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD }
        } ?: return false
        return runCatching { list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) }.getOrDefault(false)
    }

    private suspend fun clickOrTap(service: MosenSetupAccessibilityService, node: AccessibilityNodeInfo): Boolean {
        if (node.isClickable && runCatching { node.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)) {
            return true
        }
        val rect = Rect()
        runCatching { node.getBoundsInScreen(rect) }
        if (rect.isEmpty) return false
        return service.tapAt(rect.exactCenterX(), rect.exactCenterY())
    }

    private fun AccessibilityNodeInfo.isModalPrompt(): Boolean =
        isPassword || viewIdResourceName?.substringAfterLast('/') in MODAL_IDS

    private fun AccessibilityNodeInfo.matchesLabels(labels: Set<String>): Boolean =
        labels.any { label ->
            text?.toString()?.trim()?.equals(label, ignoreCase = true) == true ||
                contentDescription?.toString()?.trim()?.equals(label, ignoreCase = true) == true
        }

    @SuppressLint("DiscouragedApi")
    private fun Resources?.strings(pkg: String, vararg names: String): List<String> {
        val r = this ?: return emptyList()
        return names.mapNotNull { name ->
            runCatching {
                val id = r.getIdentifier(name, "string", pkg)
                if (id == 0) null else r.getString(id).trim().takeIf { it.isNotEmpty() }
            }.getOrNull()
        }
    }

    private val ABOUT_TITLES = setOf(
        "About phone", "About device", "About tablet", "About emulated device",
        "关于手机", "关于本机", "关于设备", "关于平板电脑", "關於手機", "關於裝置",
    )
    private val DEV_TITLES = setOf("Developer options", "开发者选项", "开发人员选项", "開發人員選項", "開發者選項")
    private val USB_DEBUG_TITLES = setOf("USB debugging", "USB 调试", "USB 偵錯", "USB 除錯", "USB 調試")
    private val WIRELESS_TITLES = setOf("Wireless debugging", "无线调试", "無線偵錯", "無線除錯", "無線調試")
    private val WIRELESS_SWITCH_TITLES = setOf("Enable wireless debugging", "Use wireless debugging", "启用无线调试", "啟用無線偵錯", "啟用無線調試")
    private val PAIRING_TITLES = setOf("Pair device with pairing code", "使用配对码配对设备", "输入配对码配对设备", "使用配對碼配對裝置")
    private val SWITCH_IDS = setOf("android:id/switch_widget", "android:id/checkbox")
    private val MODAL_IDS = setOf("alertTitle", "button1", "button2", "password_entry", "pinEntry", "lockPattern", "lockPatternView", "lock_password")
    private val SYSTEM_PROMPT_PACKAGES = setOf("android", "com.android.systemui")
}
