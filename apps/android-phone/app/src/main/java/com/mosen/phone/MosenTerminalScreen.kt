package com.mosen.phone

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mosen.phone.setup.DeveloperSettings
import com.mosen.phone.setup.OnboardingSnapshot
import com.mosen.phone.setup.OnboardingStateMachine
import com.mosen.phone.setup.OnboardingStepId
import com.mosen.phone.shell.ShellHelperClient
import kotlinx.coroutines.delay

internal val BgObsidian = Color(0xFF070A10)
internal val CardSurface = Color(0xFF111622)
internal val CardGlass = Color(0xFF161D2C)
internal val CardBorder = Color(0xFF232C3F)
internal val InkPrimary = Color(0xFFF8FAFC)
internal val InkMuted = Color(0xFF94A3B8)
internal val MosenBlue = Color(0xFF0D6EFD)
internal val MosenBlueGlow = Color(0xFF3B82F6)
internal val MosenBlueSoft = Color(0xFF80B8FA)
internal val AccentOnline = Color(0xFF22C55E)
internal val AccentWarn = Color(0xFFF59E0B)
internal val AccentDanger = Color(0xFFEF4444)

@Composable
fun MosenTerminalScreen(
    engine: PhoneTerminalEngine,
    initialPreviewMode: String? = null,
    onRequestPermissions: () -> Unit,
    onRequestDefaultDialer: () -> Unit,
    onRequestBatteryUnrestricted: () -> Unit,
    onToggleLauncherMode: (Boolean) -> Unit,
    onOpenSystemDialerSettings: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenDreamSettings: () -> Unit,
    onStartAutoConfigure: () -> Unit,
    onOpenWirelessManual: () -> Unit,
    onRequestMicPermission: () -> Unit = {},
) {
    val ui by engine.state.collectAsState()
    val context = LocalContext.current

    var showSettings by remember { mutableStateOf(initialPreviewMode == "settings") }
    var showWizardManual by remember { mutableStateOf(initialPreviewMode == "wizard") }
    var wizardActiveInSession by remember { mutableStateOf(initialPreviewMode == "wizard" || !ui.paired) }
    var showOledStandby by remember { mutableStateOf(initialPreviewMode == "standby") }
    var showAdvancedAdbDialog by remember { mutableStateOf(false) }

    val wirelessMissing = remember {
        DeveloperSettings.wirelessDebuggingMissing(context.contentResolver)
    }

    val onboardingSnapshot = remember(
        ui.paired,
        ui.wifiConnected,
        ui.accessibilityEnabled,
        ui.shellState.connected,
        ui.wirelessState.pairedBefore,
        ui.telemetry,
        wirelessMissing,
        initialPreviewMode,
    ) {
        if (initialPreviewMode == "wizard") {
            // Clean showcase state for step 2 onboarding inspection
            OnboardingSnapshot(
                accountPaired = true,
                wifiConnected = true,
                accessibilityEnabled = false,
                helperConnected = false,
                helperPreviouslyPaired = false,
                isDefaultDialer = false,
                isDefaultLauncher = false,
                wirelessDebuggingSupported = true,
            )
        } else if (initialPreviewMode == "launcher" || initialPreviewMode == "standby") {
            OnboardingSnapshot(
                accountPaired = true,
                wifiConnected = true,
                accessibilityEnabled = true,
                helperConnected = true,
                helperPreviouslyPaired = true,
                isDefaultDialer = true,
                isDefaultLauncher = true,
                wirelessDebuggingSupported = true,
            )
        } else {
            OnboardingSnapshot(
                accountPaired = ui.paired,
                wifiConnected = ui.wifiConnected,
                accessibilityEnabled = ui.accessibilityEnabled,
                helperConnected = ui.shellState.connected,
                helperPreviouslyPaired = ui.wirelessState.pairedBefore,
                isDefaultDialer = ui.telemetry?.isDefaultDialer == true,
                isDefaultLauncher = ui.telemetry?.isDefaultLauncher == true,
                wirelessDebuggingSupported = !wirelessMissing,
            )
        }
    }

    val currentStep = remember(onboardingSnapshot) {
        OnboardingStateMachine.evaluate(onboardingSnapshot)
    }

    val shouldShowWizard = !showOledStandby && !showSettings && (
        showWizardManual ||
            !onboardingSnapshot.accountPaired ||
            (wizardActiveInSession && currentStep.id != OnboardingStepId.AllReady) ||
            (!onboardingSnapshot.helperConnected && !ui.onboardingDismissed && initialPreviewMode != "launcher")
        )

    val copyActivationCmd: () -> Unit = {
        val cmd = ShellHelperClient.buildActivationCommand(context)
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("Mosen Silent Audio Activation", cmd))
        Toast.makeText(context, "已复制高级激活命令", Toast.LENGTH_SHORT).show()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0B1220), BgObsidian, Color(0xFF06080D)),
                ),
            ),
    ) {
        val activeCall = ui.activeCall
        when {
            showOledStandby -> LivingOledStandbyOverlay(
                ui = ui,
                onExit = { showOledStandby = false },
            )

            activeCall != null -> ActiveCallStage(
                call = activeCall,
                rmsLevel = ui.rmsLevel,
                onHandoff = { engine.handoffActiveCall() },
                onHangup = { engine.hangupActiveCall() },
                onSendSimulatedText = { engine.sendTextUtteranceForActiveCall(it) },
            )

            showSettings -> TerminalSettingsStage(
                ui = ui,
                onBack = { showSettings = false },
                onOpenWizard = {
                    showSettings = false
                    showWizardManual = true
                    wizardActiveInSession = true
                },
                onRequestPermissions = onRequestPermissions,
                onRequestDefaultDialer = onRequestDefaultDialer,
                onRequestBatteryUnrestricted = onRequestBatteryUnrestricted,
                onToggleLauncherMode = onToggleLauncherMode,
                onOpenSystemSettings = onOpenSystemDialerSettings,
                onOpenDreamSettings = onOpenDreamSettings,
                onOpenAdvancedAdb = { showAdvancedAdbDialog = true },
                onRefreshShell = { engine.refreshTelemetry() },
                onToggleVirtualDisplayPreview = {
                    if (ui.shellState.virtualDisplayActive) {
                        engine.closeVirtualDisplay()
                    } else {
                        engine.openVirtualDisplayPreview()
                    }
                },
                onSelectDefaultSim = { slot -> engine.setDefaultSimSlot(slot) },
                onUnpair = {
                    showSettings = false
                    showWizardManual = false
                    wizardActiveInSession = true
                    engine.markOnboardingDismissed(false)
                    engine.unpairLocally()
                },
            )

            shouldShowWizard -> OnboardingWizardScreen(
                ui = ui,
                step = currentStep,
                onUpdateServerUrl = { engine.updateServerUrl(it) },
                onRefreshAccountPairing = { engine.startPairing() },
                onOpenWifiSettings = onOpenWifiSettings,
                onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                onOpenAppInfoForRestricted = onOpenSystemDialerSettings,
                onStartAutoConfigure = onStartAutoConfigure,
                onOpenWirelessManual = onOpenWirelessManual,
                onRequestDefaultDialer = onRequestDefaultDialer,
                onRequestDefaultLauncher = { onToggleLauncherMode(true) },
                onSkipWizard = {
                    showWizardManual = false
                    wizardActiveInSession = false
                    engine.markOnboardingDismissed(true)
                },
                onFinishWizard = {
                    showWizardManual = false
                    wizardActiveInSession = false
                    engine.markOnboardingDismissed(true)
                },
            )

            else -> BotLauncherScreen(
                ui = ui,
                onboardingSnapshot = onboardingSnapshot,
                onCycleTheme = { engine.cycleFaceTheme() },
                onSelectTheme = { engine.setFaceTheme(it) },
                onSelectGridMode = { engine.setGridMode(it) },
                onFocusBot = { engine.setFocusedBot(it) },
                onTogglePinBot = { engine.togglePinBot(it) },
                onToggleDemoSquad = { engine.setDemoSquadActive(it) },
                onDispatchCommand = { botId, text -> engine.dispatchBotCommand(botId, text) },
                onHasMicPermission = { engine.hasRecordAudioPermission() },
                onRequestMicPermission = onRequestMicPermission,
                onStartVoiceHold = { engine.startVoiceHold() },
                onVoiceHoldCancelling = { engine.setVoiceHoldCancelling(it) },
                onFinishVoiceHold = { botId, cancel, autoSend ->
                    engine.finishVoiceHold(botId, cancel, autoSend)
                },
                onConsumeVoiceText = { engine.consumeVoiceTranscript() },
                onOpenWizard = {
                    showWizardManual = true
                    wizardActiveInSession = true
                },
                onOpenSettings = { showSettings = true },
                onOpenStandbyClock = { showOledStandby = true },
                onRefresh = {
                    engine.refreshTelemetry()
                    engine.ensureConnected()
                    engine.refreshBotsNow()
                },
                onOpenVirtualDisplayPreview = { engine.openVirtualDisplayPreview() },
                onTakeoverVirtualDisplay = { engine.takeoverVirtualDisplay() },
                onCloseVirtualDisplay = { engine.closeVirtualDisplay() },
                onLaunchAppInVirtualDisplay = { pkg, label ->
                    engine.launchAppInVirtualDisplay(pkg, label)
                },
            )
        }

        if (showAdvancedAdbDialog) {
            AdvancedShellDialog(
                ui = ui,
                activationCommand = ShellHelperClient.buildActivationCommand(context),
                onCopyCommand = copyActivationCmd,
                onRefresh = { engine.refreshTelemetry() },
                onDismiss = { showAdvancedAdbDialog = false },
            )
        }
    }
}

@Composable
internal fun QrCodeBox(
    payload: String,
    modifier: Modifier = Modifier,
) {
    val matrix = remember(payload) {
        runCatching { QrCodeEncoder.encode(payload) }.getOrNull()
    } ?: return

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        modifier = modifier,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
        ) {
            val moduleCount = matrix.size
            val cellSize = minOf(this.size.width, this.size.height) / moduleCount
            val drawnSize = cellSize * moduleCount
            val offsetX = (this.size.width - drawnSize) / 2f
            val offsetY = (this.size.height - drawnSize) / 2f
            val moduleSize = Size(cellSize + 0.5f, cellSize + 0.5f)
            val ink = Color(0xFF0A0D14)
            for (row in 0 until moduleCount) {
                val top = offsetY + row * cellSize
                for (col in 0 until moduleCount) {
                    if (matrix.isDark(row, col)) {
                        drawRect(
                            color = ink,
                            topLeft = Offset(offsetX + col * cellSize, top),
                            size = moduleSize,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceEqualizerBars(
    active: Boolean,
    speaking: Boolean,
    rmsLevel: Float,
) {
    val transition = rememberInfiniteTransition(label = "eq")
    val phase = if (active) {
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(520, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "eq_phase",
        )
    } else {
        remember { mutableStateOf(0.2f) }
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(22.dp),
    ) {
        val weights = floatArrayOf(0.55f, 0.9f, 1.0f, 0.85f, 0.55f)
        weights.forEachIndexed { i, w ->
            val h = if (active) {
                (6f + (rmsLevel * 12f + phase.value * 7f) * w * (if (i % 2 == 0) 1f else 0.78f)).coerceIn(5f, 22f)
            } else {
                4f
            }
            Box(
                modifier = Modifier
                    .width(3.5.dp)
                    .height(h.dp)
                    .clip(CircleShape)
                    .background(if (speaking) MosenBlueGlow else AccentOnline),
            )
        }
    }
}

@Composable
private fun ActiveCallStage(
    call: ActiveCallUi,
    rmsLevel: Float,
    onHandoff: () -> Unit,
    onHangup: () -> Unit,
    onSendSimulatedText: (String) -> Unit,
) {
    val listState = rememberLazyListState()
    var elapsedSec by remember(call.callId) { mutableLongStateOf(0L) }
    var simDraft by remember { mutableStateOf("") }

    LaunchedEffect(call.startedAtMs) {
        val start = call.startedAtMs ?: return@LaunchedEffect
        while (true) {
            elapsedSec = ((System.currentTimeMillis() - start) / 1_000L).coerceAtLeast(0L)
            delay(1_000)
        }
    }

    LaunchedEffect(call.captions.size, call.partialCalleeText) {
        if (call.captions.isNotEmpty()) {
            listState.animateScrollToItem(call.captions.lastIndex)
        }
    }

    val effectivePhase = when {
        call.state == "handoff" -> "handoff"
        call.aiSpeaking -> "speaking"
        call.state == "dialing" || call.state == "ringing" -> call.state
        else -> call.phase
    }

    val phaseText = when (effectivePhase) {
        "dialing" -> "正在拨号…"
        "ringing" -> "等待对方接听…"
        "waiting_greeting" -> "已接通 · 等对方开口…"
        "listening" -> "正在聆听对方"
        "thinking" -> "正在组织回复…"
        "speaking" -> "Mosen 正在说话"
        "handoff" -> "已交由机主亲自接听"
        else -> "通话中"
    }

    val timerText = if (call.startedAtMs != null) {
        String.format("%02d:%02d", elapsedSec / 60, elapsedSec % 60)
    } else {
        null
    }

    val avatarMood = when (effectivePhase) {
        "dialing", "ringing" -> "dialing"
        "waiting_greeting" -> "waiting_greeting"
        "thinking" -> "thinking"
        "speaking" -> "speaking"
        "handoff" -> "handoff"
        else -> "listening"
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        val isSquare = maxHeight <= 520.dp || (maxWidth.value / maxHeight.value.coerceAtLeast(1f)) in 0.72f..1.4f

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (isSquare) 14.dp else 20.dp, vertical = if (isSquare) 10.dp else 14.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = if (call.mode == "simulate") "模拟语音通话" else call.phoneNumber,
                    fontSize = if (isSquare) 18.sp else 21.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = InkPrimary,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = listOfNotNull(phaseText, timerText).joinToString(" · "),
                    fontSize = 12.sp,
                    color = if (effectivePhase == "speaking") MosenBlueSoft else InkMuted,
                )
                MosenLivingAvatar(
                    mood = avatarMood,
                    rmsLevel = rmsLevel,
                    size = if (isSquare) 68.dp else 104.dp,
                )
                VoiceEqualizerBars(
                    active = effectivePhase == "speaking" || effectivePhase == "listening",
                    speaking = effectivePhase == "speaking",
                    rmsLevel = rmsLevel,
                )
            }

            Spacer(Modifier.height(8.dp))

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = CardSurface,
                border = BorderStroke(1.dp, CardBorder),
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(call.captions) { line ->
                        val isAi = line.speaker == "ai"
                        val isSystem = line.speaker == "system"
                        if (isSystem) {
                            Text(
                                text = line.text,
                                fontSize = 12.sp,
                                color = InkMuted,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = if (isAi) Arrangement.End else Arrangement.Start,
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (isAi) MosenBlue.copy(alpha = 0.22f) else CardGlass,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isAi) MosenBlueGlow.copy(alpha = 0.35f) else CardBorder,
                                    ),
                                    modifier = Modifier.widthIn(max = 260.dp),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = if (isAi) "Mosen" else "对方",
                                            fontSize = 10.5.sp,
                                            color = if (isAi) MosenBlueSoft else AccentOnline,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = line.text,
                                            fontSize = 14.sp,
                                            color = InkPrimary,
                                            lineHeight = 20.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (call.partialCalleeText.isNotBlank()) {
                        item {
                            Text(
                                text = "对方：${call.partialCalleeText}",
                                fontSize = 13.5.sp,
                                color = InkMuted,
                                fontStyle = FontStyle.Italic,
                            )
                        }
                    }
                }
            }

            if (call.mode == "simulate") {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = simDraft,
                        onValueChange = { simDraft = it },
                        placeholder = { Text("输入模拟对方回答…", fontSize = 12.5.sp, color = InkMuted) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MosenBlueGlow,
                            unfocusedBorderColor = CardBorder,
                            focusedTextColor = InkPrimary,
                            unfocusedTextColor = InkPrimary,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = {
                            if (simDraft.isNotBlank()) {
                                onSendSimulatedText(simDraft)
                                simDraft = ""
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MosenBlue, contentColor = InkPrimary),
                    ) {
                        Text("发送")
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (call.state != "handoff") {
                    OutlinedButton(
                        onClick = onHandoff,
                        border = BorderStroke(1.dp, CardBorder),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) {
                        Text("我来接管", color = InkPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Button(
                    onClick = onHangup,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentDanger, contentColor = InkPrimary),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).height(48.dp),
                ) {
                    Text("挂断", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun TerminalSettingsStage(
    ui: TerminalUiState,
    onBack: () -> Unit,
    onOpenWizard: () -> Unit,
    onRequestPermissions: () -> Unit,
    onRequestDefaultDialer: () -> Unit,
    onRequestBatteryUnrestricted: () -> Unit,
    onToggleLauncherMode: (Boolean) -> Unit,
    onOpenSystemSettings: () -> Unit,
    onOpenDreamSettings: () -> Unit,
    onOpenAdvancedAdb: () -> Unit,
    onRefreshShell: () -> Unit,
    onToggleVirtualDisplayPreview: () -> Unit,
    onSelectDefaultSim: (Int?) -> Unit,
    onUnpair: () -> Unit,
) {
    val telemetry = ui.telemetry
    val shell = ui.shellState

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) {
                Text("← 返回", color = InkPrimary, fontSize = 14.5.sp)
            }
            Text("手机设置", fontSize = 16.5.sp, fontWeight = FontWeight.SemiBold, color = InkPrimary)
            Spacer(Modifier.width(56.dp))
        }

        // Primary Bot Phone mode toggles
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = CardSurface,
            border = BorderStroke(1.dp, CardBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Mosen 专属桌面模式", fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = InkPrimary)
                        Text("把这台手机设为专属 AI 启动器", fontSize = 12.sp, color = InkMuted)
                    }
                    Switch(
                        checked = ui.launcherAliasEnabled,
                        onCheckedChange = onToggleLauncherMode,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = InkPrimary,
                            checkedTrackColor = MosenBlue,
                        ),
                    )
                }

                SettingsActionRow("手机准备向导（免电脑自配对）", "打开", onOpenWizard)
                SettingsActionRow("锁屏 / 充电待机动态 Mosen", "设置", onOpenDreamSettings)
                if (shell.virtualDisplayReady) {
                    SettingsActionRow(
                        "后台虚拟屏小窗预览",
                        if (shell.virtualDisplayActive) "关闭" else "打开",
                        onToggleVirtualDisplayPreview,
                    )
                }
            }
        }

        // Device & SIM info
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = CardSurface,
            border = BorderStroke(1.dp, CardBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("设备状态", fontSize = 12.sp, color = InkMuted)
                InfoLine("绑定账号", ui.accountLabel ?: ui.terminalId.orEmpty())
                InfoLine("SIM 状态", if (telemetry?.simReady == true) telemetry.carrier ?: "已插卡" else "未插卡")
                InfoLine("默认电话", if (telemetry?.isDefaultDialer == true) "已启用" else "未设置")
                val screenEngineStatus = when {
                    shell.virtualDisplayReady && ui.accessibilityControl.ready -> "双引擎就绪（后台虚拟屏 + 无障碍）"
                    shell.virtualDisplayReady -> "后台虚拟屏已就绪"
                    ui.accessibilityControl.ready -> "免无线 · 无障碍主屏操机已就绪"
                    else -> "未开启（去向导打开无障碍即可）"
                }
                InfoLine("AI 操机引擎", screenEngineStatus)
                InfoLine("静音通话底座", if (shell.connected) "已就绪" else "未激活（可选）")
                InfoLine("重启自动恢复", if (ui.wirelessState.autoRecoveryReady || ui.accessibilityControl.ready) "已就绪" else "待激活")

                val slots = telemetry?.simSlots.orEmpty().filter { it.slot == 1 || it.slot == 2 }
                if (slots.isNotEmpty()) {
                    Text("默认拨号卡", fontSize = 12.sp, color = InkMuted, modifier = Modifier.padding(top = 4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SimChoiceChip("跟随系统", ui.defaultSimSlot == null, { onSelectDefaultSim(null) }, Modifier.weight(1f))
                        slots.forEach { slot ->
                            SimChoiceChip("SIM ${slot.slot}", ui.defaultSimSlot == slot.slot, { onSelectDefaultSim(slot.slot) }, Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // System permissions & advanced geek diagnostics tucked cleanly at the bottom
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = CardSurface,
            border = BorderStroke(1.dp, CardBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("系统权限与高级选项", fontSize = 12.sp, color = InkMuted)
                SettingsActionRow("电话与麦克风权限", "检查", onRequestPermissions)
                SettingsActionRow("设为默认电话", "设置", onRequestDefaultDialer)
                SettingsActionRow("电池后台无限制", "设置", onRequestBatteryUnrestricted)
                SettingsActionRow("刷新设备状态", "刷新", onRefreshShell)
                SettingsActionRow("系统应用信息", "前往", onOpenSystemSettings)
                SettingsActionRow("电脑 USB 高级激活方式", "查看", onOpenAdvancedAdb)
            }
        }

        OutlinedButton(
            onClick = onUnpair,
            border = BorderStroke(1.dp, AccentDanger.copy(alpha = 0.6f)),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().height(46.dp),
        ) {
            Text("解除绑定并重新配对", color = AccentDanger, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun SettingsActionRow(title: String, actionLabel: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontSize = 14.sp, color = InkPrimary, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Text("$actionLabel ›", fontSize = 13.sp, color = InkMuted, fontWeight = FontWeight.Normal)
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 13.sp, color = InkMuted)
        Text(
            text = value.ifBlank { "—" },
            fontSize = 13.sp,
            color = InkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SimChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) MosenBlue else CardGlass,
        border = BorderStroke(1.dp, if (selected) MosenBlue else CardBorder),
        modifier = modifier.clickable { onClick() },
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = if (selected) InkPrimary else InkMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
        )
    }
}

@Composable
private fun AdvancedShellDialog(
    ui: TerminalUiState,
    activationCommand: String,
    onCopyCommand: () -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    val shell = ui.shellState
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardSurface,
        titleContentColor = InkPrimary,
        textContentColor = InkMuted,
        title = {
            Text(
                text = if (shell.connected) "系统底座诊断信息" else "电脑 USB 兜底激活命令",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (shell.connected) {
                    val routes = buildList {
                        if (shell.directSupported) add("DIRECT")
                        if (shell.redirectSupported) add("REDIRECT")
                    }.joinToString(" / ").ifEmpty { "检测中" }
                    Text(
                        text = "UID 2000 助手已在线（PID ${shell.helperPid ?: "-"}）\n通话通道：$routes\n后台虚拟屏：${if (shell.virtualDisplayReady) "已就绪" else "未就绪"}",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = InkPrimary,
                    )
                } else {
                    Text(
                        text = "如果手机系统精简掉了无线调试功能，也可以连电脑跑一次下方命令激活：",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = BgObsidian,
                        border = BorderStroke(1.dp, CardBorder),
                    ) {
                        Text(
                            text = activationCommand,
                            fontSize = 10.5.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MosenBlueSoft,
                            lineHeight = 15.sp,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (shell.connected) {
                TextButton(onClick = onDismiss) {
                    Text("知道了", color = MosenBlueGlow)
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = onRefresh) { Text("刷新", color = InkPrimary) }
                    Button(
                        onClick = onCopyCommand,
                        colors = ButtonDefaults.buttonColors(containerColor = MosenBlue, contentColor = InkPrimary),
                    ) {
                        Text("复制命令")
                    }
                }
            }
        },
        dismissButton = {
            if (!shell.connected) {
                TextButton(onClick = onDismiss) { Text("关闭", color = InkMuted) }
            }
        },
    )
}
