package com.mosen.phone

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mosen.phone.shell.ShellHelperClient
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val BgObsidian = Color(0xFF070A10)
private val CardSurface = Color(0xFF111622)
private val CardGlass = Color(0xFF161D2C)
private val CardBorder = Color(0xFF232C3F)
private val InkPrimary = Color(0xFFF8FAFC)
private val InkMuted = Color(0xFF94A3B8)
private val MosenBlue = Color(0xFF0D6EFD)
private val MosenBlueGlow = Color(0xFF3B82F6)
private val MosenBlueSoft = Color(0xFF80B8FA)
private val MosenEyeStroke = Color(0xFF0E65DF)
private val AccentOnline = Color(0xFF22C55E)
private val AccentWarn = Color(0xFFF59E0B)
private val AccentDanger = Color(0xFFEF4444)

@Composable
fun MosenTerminalScreen(
    engine: PhoneTerminalEngine,
    onRequestPermissions: () -> Unit,
    onRequestDefaultDialer: () -> Unit,
    onRequestBatteryUnrestricted: () -> Unit,
    onToggleLauncherMode: (Boolean) -> Unit,
    onOpenSystemDialerSettings: () -> Unit,
) {
    val ui by engine.state.collectAsState()
    val context = LocalContext.current
    var showSettings by remember { mutableStateOf(false) }
    var showShellActivationDialog by remember { mutableStateOf(false) }

    val copyActivationCmd: () -> Unit = {
        val cmd = ShellHelperClient.buildActivationCommand(context)
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("Mosen Silent Audio Activation", cmd))
        Toast.makeText(context, "已复制激活命令", Toast.LENGTH_SHORT).show()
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
            activeCall != null -> ActiveCallStage(
                call = activeCall,
                rmsLevel = ui.rmsLevel,
                onHandoff = { engine.handoffActiveCall() },
                onHangup = { engine.hangupActiveCall() },
                onSendSimulatedText = { engine.sendTextUtteranceForActiveCall(it) },
            )

            !ui.paired -> PairingStage(
                ui = ui,
                onUpdateServerUrl = { engine.updateServerUrl(it) },
                onRefreshCode = { engine.startPairing() },
            )

            showSettings -> TerminalSettingsStage(
                ui = ui,
                onBack = { showSettings = false },
                onRequestPermissions = onRequestPermissions,
                onRequestDefaultDialer = onRequestDefaultDialer,
                onRequestBatteryUnrestricted = onRequestBatteryUnrestricted,
                onToggleLauncherMode = onToggleLauncherMode,
                onOpenSystemSettings = onOpenSystemDialerSettings,
                onOpenShellGuide = { showShellActivationDialog = true },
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
                    engine.unpairLocally()
                },
            )

            else -> StandbyTerminalStage(
                ui = ui,
                onOpenSettings = { showSettings = true },
                onOpenShellGuide = { showShellActivationDialog = true },
                onRequestPermissions = onRequestPermissions,
                onRequestDefaultDialer = onRequestDefaultDialer,
                onRequestBatteryUnrestricted = onRequestBatteryUnrestricted,
                onEnableLauncher = { onToggleLauncherMode(true) },
                onRefresh = {
                    engine.refreshTelemetry()
                    engine.ensureConnected()
                },
            )
        }

        if (showShellActivationDialog) {
            ShellActivationDialog(
                ui = ui,
                activationCommand = ShellHelperClient.buildActivationCommand(context),
                onCopyCommand = copyActivationCmd,
                onRefresh = { engine.refreshTelemetry() },
                onDismiss = { showShellActivationDialog = false },
            )
        }
    }
}

@Composable
private fun ShellActivationDialog(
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
                text = if (shell.callAudioReady) "纯数字静音通话已激活" else "激活纯数字静音通话（免 Root）",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (shell.callAudioReady) {
                    val routes = buildList {
                        if (shell.directSupported) add("DIRECT")
                        if (shell.redirectSupported) add("REDIRECT")
                    }.joinToString(" / ")
                    Text(
                        text = "UID 2000 内置助手已连接（PID ${shell.helperPid ?: "-"}），可用通道：$routes" +
                            (if (shell.virtualDisplayReady) " · 后台虚拟屏已就绪" else "") +
                            "。\n\n拨出或代接真实电话时手机保持完全静音，并支持在后台虚拟屏操控任意 App 而不打扰主屏使用。",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = InkPrimary,
                    )
                } else {
                    Text(
                        text = "连接电脑 USB 或无线调试后运行下方命令一次即可免 Root 激活常驻助手，手机无需外放即可让对方清晰听见 AI 语音：",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = BgObsidian,
                        border = BorderStroke(1.dp, CardBorder),
                    ) {
                        Text(
                            text = activationCommand,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MosenBlueSoft,
                            lineHeight = 16.sp,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
                Text(
                    text = "提示：请关闭系统自带的「通话自动录音 / 小爱通话 / 小布通话」，避免占用通话音频通道。",
                    fontSize = 12.sp,
                    color = AccentWarn,
                    lineHeight = 17.sp,
                )
            }
        },
        confirmButton = {
            if (shell.callAudioReady) {
                TextButton(onClick = onDismiss) {
                    Text("知道了", color = MosenBlueGlow, fontWeight = FontWeight.SemiBold)
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = onRefresh) {
                        Text("重新检测", color = InkPrimary)
                    }
                    Button(
                        onClick = onCopyCommand,
                        colors = ButtonDefaults.buttonColors(containerColor = MosenBlue, contentColor = InkPrimary),
                    ) {
                        Text("复制命令", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        },
        dismissButton = {
            if (!shell.callAudioReady) {
                TextButton(onClick = onDismiss) {
                    Text("稍后", color = InkMuted)
                }
            }
        },
    )
}

/**
 * Authentic Liquid Glass Blue Mosen living avatar.
 * Renders the 1:1 `mosen_face_body.png` superellipse body with exact 240-space asymmetric eye
 * coordinates (`MOSEN_REST_LEFT` / `MOSEN_REST_RIGHT`, signature `0.21` squircle radius) from
 * `@mosen/core`'s `mosen-face-engine`, spring-eased eyelid blinks, floating reflection shadow,
 * harmonic fluid voice aura, and tactile poke reactions.
 */
@Composable
private fun MosenLivingAvatar(
    mood: String, // "idle" | "dialing" | "waiting_greeting" | "listening" | "thinking" | "speaking" | "handoff" | "offline"
    rmsLevel: Float,
    size: Dp,
) {
    val transition = rememberInfiniteTransition(label = "mosen_avatar")
    val breath by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(3_100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breath",
    )
    val wavePhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(2_400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wave",
    )
    val talkPulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(380, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "talk_pulse",
    )
    val orbitAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(2_100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "orbit",
    )

    val smoothRms by animateFloatAsState(
        targetValue = rmsLevel.coerceIn(0f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.68f),
        label = "rms",
    )

    var blinkTarget by remember { mutableStateOf(0f) }
    var glanceStep by remember { mutableIntStateOf(0) }
    var pokeKind by remember { mutableIntStateOf(0) }
    var pokeActive by remember { mutableStateOf(false) }

    val blinkProgress by animateFloatAsState(
        targetValue = blinkTarget,
        animationSpec = tween(durationMillis = if (blinkTarget > 0.5f) 65 else 115, easing = FastOutSlowInEasing),
        label = "blink",
    )

    // Natural blinking with occasional lively double-blink & curious idle saccades
    LaunchedEffect(mood) {
        var cycle = 0
        while (true) {
            val interval = when (mood) {
                "listening" -> 3_900L
                "speaking" -> 2_900L
                else -> 3_300L
            }
            delay(interval)
            blinkTarget = 1f
            delay(85)
            blinkTarget = 0f
            cycle += 1
            if (cycle % 4 == 0 && mood == "idle") {
                delay(150)
                blinkTarget = 1f
                delay(75)
                blinkTarget = 0f
            }
            if (mood == "idle") {
                glanceStep = (glanceStep + 1) % 5
            }
        }
    }

    LaunchedEffect(pokeActive, pokeKind) {
        if (pokeActive) {
            delay(760)
            pokeActive = false
        }
    }

    val pokeScaleX by animateFloatAsState(
        targetValue = if (pokeActive) 1.09f else 1f,
        animationSpec = spring(dampingRatio = 0.42f, stiffness = Spring.StiffnessMedium),
        label = "poke_sx",
    )
    val pokeScaleY by animateFloatAsState(
        targetValue = if (pokeActive) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.42f, stiffness = Spring.StiffnessMedium),
        label = "poke_sy",
    )

    val gazeOffsetX by animateFloatAsState(
        targetValue = when {
            mood == "thinking" -> -6.0f
            mood == "dialing" -> 4.5f * cos(wavePhase)
            mood == "listening" -> (smoothRms - 0.12f) * 4.0f
            mood == "idle" && glanceStep == 1 -> 6.0f
            mood == "idle" && glanceStep == 3 -> -5.5f
            else -> 0f
        },
        animationSpec = spring(stiffness = Spring.StiffnessLow, dampingRatio = 0.82f),
        label = "gaze_x",
    )
    val gazeOffsetY by animateFloatAsState(
        targetValue = when (mood) {
            "thinking" -> -5.2f
            "waiting_greeting" -> -1.5f
            "speaking" -> -1.2f - (smoothRms * 2.2f + talkPulse * 1.1f)
            "idle" -> if (glanceStep == 2) -2.2f else 0f
            else -> 0f
        },
        animationSpec = spring(stiffness = Spring.StiffnessLow, dampingRatio = 0.82f),
        label = "gaze_y",
    )

    val floatDp = when (mood) {
        "speaking" -> -3.5f - smoothRms * 5.0f - talkPulse * 1.8f
        "listening" -> -3.0f - smoothRms * 4.0f - breath * 2.5f
        "thinking" -> -5.0f - breath * 3.0f
        else -> -2.0f - breath * 5.5f
    }
    val headTiltDeg by animateFloatAsState(
        targetValue = when {
            pokeActive -> if (pokeKind % 2 == 0) -6.5f else 5.5f
            mood == "thinking" -> -4.8f
            mood == "listening" -> 3.0f + smoothRms * 2.5f
            mood == "speaking" -> (talkPulse - 0.5f) * (2.5f + smoothRms * 4.5f)
            mood == "dialing" -> sin(wavePhase) * 3.8f
            else -> (breath - 0.5f) * 2.4f
        },
        animationSpec = spring(stiffness = Spring.StiffnessLow, dampingRatio = 0.72f),
        label = "tilt",
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size * 1.44f)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                pokeKind += 1
                pokeActive = true
            },
    ) {
        // Ambient Liquid Glass harmonic aura + grounded floating shadow
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = this.size.width / 2f
            val cy = this.size.height / 2f
            val bodyR = this.size.minDimension * 0.325f

            val auraColor = when (mood) {
                "listening" -> AccentOnline
                "speaking" -> MosenBlueGlow
                "dialing", "waiting_greeting" -> MosenBlue
                "thinking" -> MosenBlueSoft
                "offline", "handoff" -> Color(0xFF475569)
                else -> MosenBlue
            }

            // Soft layered ambient radial light
            val glowR = bodyR * (1.42f + breath * 0.07f + smoothRms * 0.30f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        auraColor.copy(alpha = if (mood == "offline") 0.14f else 0.36f + smoothRms * 0.14f),
                        auraColor.copy(alpha = 0.09f),
                        Color.Transparent,
                    ),
                    center = Offset(cx, cy),
                    radius = glowR,
                ),
                radius = glowR,
                center = Offset(cx, cy),
            )

            // Smooth organic harmonic voice ring (replaces rigid flat circles)
            if (mood in setOf("dialing", "waiting_greeting", "listening", "speaking")) {
                val energy = when (mood) {
                    "speaking" -> (0.28f + smoothRms * 0.72f).coerceIn(0.22f, 1f)
                    "listening" -> (0.18f + smoothRms * 0.82f).coerceIn(0.16f, 1f)
                    else -> 0.22f + breath * 0.12f
                }
                for (layer in 0 until 2) {
                    val path = Path()
                    val baseR = bodyR * (1.06f + layer * 0.13f + energy * (0.14f + layer * 0.06f))
                    val steps = 72
                    val freqA = if (layer == 0) 3.0 else 5.0
                    val freqB = if (layer == 0) 4.0 else 3.0
                    val phaseShift = wavePhase * (if (layer == 0) 1f else -1.35f)
                    for (i in 0..steps) {
                        val theta = (i.toDouble() / steps) * 2.0 * PI
                        val wobble =
                            sin(theta * freqA + phaseShift) * (bodyR * 0.045f * energy) +
                                cos(theta * freqB - phaseShift * 1.2) * (bodyR * 0.03f * energy)
                        val r = baseR + wobble.toFloat()
                        val px = cx + cos(theta).toFloat() * r
                        val py = cy + sin(theta).toFloat() * r
                        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }
                    path.close()
                    drawPath(
                        path = path,
                        color = auraColor.copy(alpha = (0.42f - layer * 0.18f) * (0.65f + energy * 0.35f)),
                        style = Stroke(width = (2.6f - layer * 0.9f).dp.toPx()),
                    )
                }
            }

            // Soft ground shadow directly beneath the floating body (reacts inversely to float height)
            val liftNorm = ((-floatDp) / 10f).coerceIn(0f, 1f)
            val shadowW = bodyR * (1.28f - liftNorm * 0.16f)
            val shadowH = bodyR * (0.22f - liftNorm * 0.03f)
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF0A5CE8).copy(alpha = 0.28f - liftNorm * 0.08f),
                        Color.Transparent,
                    ),
                    center = Offset(cx, cy + bodyR * 1.12f),
                    radius = shadowW * 0.65f,
                ),
                topLeft = Offset(cx - shadowW / 2f, cy + bodyR * 1.12f - shadowH / 2f),
                size = Size(shadowW, shadowH),
            )

            // Thinking orbiting liquid glass droplets
            if (mood == "thinking") {
                val orbitR = bodyR * 1.22f
                for (i in 0 until 3) {
                    val rad = ((orbitAngle + i * 120f) * PI / 180.0)
                    val bx = cx + cos(rad).toFloat() * orbitR
                    val by = cy + sin(rad).toFloat() * orbitR * 0.44f - bodyR * 0.72f
                    val beadR = (3.2f + i * 0.95f).dp.toPx()
                    drawCircle(
                        color = MosenBlueSoft.copy(alpha = 0.88f),
                        radius = beadR,
                        center = Offset(bx, by),
                    )
                }
            }
        }

        // Authentic Liquid Glass Blue Mosen body + exact 1:1 dual-eye expression canvas
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(size)
                .graphicsLayer {
                    translationY = floatDp.dp.toPx()
                    rotationZ = headTiltDeg
                    val breatheSx = 1f + (breath - 0.5f) * 0.022f
                    val breatheSy = 1f - (breath - 0.5f) * 0.022f
                    val activeBoost = when (mood) {
                        "speaking" -> 1f + smoothRms * 0.045f + talkPulse * 0.015f
                        "listening" -> 1f + smoothRms * 0.035f
                        else -> 1f
                    }
                    scaleX = pokeScaleX * breatheSx * activeBoost
                    scaleY = pokeScaleY * breatheSy * activeBoost
                    alpha = if (mood == "offline" || mood == "handoff") 0.74f else 1f
                },
        ) {
            Image(
                painter = painterResource(id = R.drawable.mosen_face_body),
                contentDescription = "Mosen",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )

            Canvas(modifier = Modifier.fillMaxSize()) {
                val s = this.size.minDimension / 240f
                val strokePx = 3.0f * s

                fun drawMosenEye(
                    baseCx: Float,
                    baseCy: Float,
                    baseW: Float,
                    baseH: Float,
                    baseAngle: Float,
                    isRight: Boolean,
                ) {
                    val cx = (baseCx + gazeOffsetX) * s
                    val cy = (baseCy + gazeOffsetY) * s
                    val isWinkRight = pokeActive && (pokeKind % 2 == 1) && isRight
                    val isHappyArc = (pokeActive && (pokeKind % 2 == 0)) || mood == "handoff" || isWinkRight

                    val openFactor = (1f - blinkProgress * 0.89f).coerceIn(0.11f, 1f)
                    val wScale = when {
                        isHappyArc -> 1.05f
                        mood == "listening" -> 1.02f + smoothRms * 0.07f
                        mood == "thinking" -> if (isRight) 0.93f else 1.06f
                        else -> 1f
                    }
                    val hScale = when {
                        isHappyArc -> 0.54f
                        mood == "thinking" -> (if (isRight) 0.70f else 0.90f) * openFactor
                        mood == "speaking" -> (0.86f + smoothRms * 0.22f + talkPulse * 0.08f) * openFactor
                        mood == "listening" -> (1.03f + smoothRms * 0.14f) * openFactor
                        mood == "waiting_greeting" -> 1.06f * openFactor
                        else -> openFactor
                    }
                    val w = baseW * wScale * s
                    val h = (baseH * hScale * s).coerceAtLeast(3.4f * s)

                    rotate(degrees = baseAngle, pivot = Offset(cx, cy)) {
                        if (isHappyArc && blinkProgress < 0.5f) {
                            val arcPath = Path().apply {
                                moveTo(cx - w * 0.46f, cy + h * 0.30f)
                                quadraticTo(cx, cy - h * 0.92f, cx + w * 0.46f, cy + h * 0.30f)
                            }
                            drawPath(
                                path = arcPath,
                                color = Color.White,
                                style = Stroke(width = 8.4f * s, cap = StrokeCap.Round),
                            )
                            return@rotate
                        }

                        // Exact Mosen signature squircle ratio: 0.21 * min(w, h) at rest, softer when speaking
                        val cornerRatio = if (mood == "speaking") 0.26f else 0.21f
                        val corner = (minOf(w, h) * cornerRatio).coerceAtLeast(2.4f * s)
                        val topLeft = Offset(cx - w / 2f, cy - h / 2f)
                        val rectSize = Size(w, h)

                        drawRoundRect(
                            color = Color.White,
                            topLeft = topLeft,
                            size = rectSize,
                            cornerRadius = CornerRadius(corner, corner),
                        )
                        drawRoundRect(
                            color = MosenEyeStroke.copy(alpha = 0.48f),
                            topLeft = topLeft,
                            size = rectSize,
                            cornerRadius = CornerRadius(corner, corner),
                            style = Stroke(width = strokePx),
                        )

                        // Gentle warm cheeky bottom eyelid lift while speaking
                        if (mood == "speaking" && blinkProgress < 0.35f && smoothRms > 0.08f) {
                            val lift = (0.16f + smoothRms * 0.18f).coerceAtMost(0.32f)
                            val cheekPath = Path().apply {
                                moveTo(cx - w * 0.46f, cy + h * 0.52f)
                                quadraticTo(cx, cy + h * (0.50f - lift), cx + w * 0.46f, cy + h * 0.52f)
                                close()
                            }
                            drawPath(path = cheekPath, color = MosenBlue.copy(alpha = 0.85f))
                        }
                    }
                }

                // Exact coordinates from MOSEN_REST_LEFT / MOSEN_REST_RIGHT in mosen-face-engine.ts
                drawMosenEye(101.0f, 115.5f, 48.8f, 34.4f, -3.7f, isRight = false)
                drawMosenEye(166.2f, 110.0f, 46.8f, 32.2f, -3.3f, isRight = true)
            }
        }
    }
}

@Composable
private fun VoiceEqualizerBars(
    active: Boolean,
    speaking: Boolean,
    rmsLevel: Float,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "eq")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(820, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "eq_phase",
    )
    val smoothRms by animateFloatAsState(
        targetValue = rmsLevel.coerceIn(0f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.7f),
        label = "eq_rms",
    )
    val barColor = if (speaking) MosenBlueGlow else AccentOnline
    Row(
        modifier = modifier.height(24.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val weights = listOf(0.45f, 0.78f, 1.0f, 0.82f, 0.94f, 0.72f, 0.48f)
        weights.forEachIndexed { idx, w ->
            val wave = if (!active) {
                0.15f
            } else {
                val floor = if (speaking) 0.24f else 0.18f
                val energy = (smoothRms * 0.95f + if (speaking) 0.25f else 0.05f).coerceIn(0f, 1f)
                (floor + energy * ((sin(phase * 1.2f + idx * 0.95f) + 1f) * 0.42f + 0.58f)) * w
            }
            val barH = (4f + wave.coerceIn(0.14f, 1f) * 20f).dp
            Box(
                modifier = Modifier
                    .width(3.5.dp)
                    .height(barH)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (active) barColor else InkMuted.copy(alpha = 0.32f)),
            )
        }
    }
}

@Composable
private fun QrCodeBox(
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
                .padding(12.dp),
        ) {
            val moduleCount = matrix.size
            val cellSize = minOf(this.size.width, this.size.height) / moduleCount
            val drawnSize = cellSize * moduleCount
            val offsetX = (this.size.width - drawnSize) / 2f
            val offsetY = (this.size.height - drawnSize) / 2f
            // Slight overlap (0.5px) prevents hairline anti-aliasing gaps between adjacent dark modules.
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PairingStage(
    ui: TerminalUiState,
    onUpdateServerUrl: (String) -> Unit,
    onRefreshCode: () -> Unit,
) {
    val context = LocalContext.current
    var showCustomServerDialog by remember { mutableStateOf(false) }
    var draftUrl by remember(ui.serverUrl) { mutableStateOf(ui.serverUrl) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Mosen Phone",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = InkPrimary,
                modifier = Modifier.combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                    onLongClick = {
                        draftUrl = ui.serverUrl
                        showCustomServerDialog = true
                    },
                ),
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center,
        ) {
            MosenLivingAvatar(
                mood = if (ui.pairingCode != null) "idle" else "offline",
                rmsLevel = 0f,
                size = 96.dp,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "连接 Mosen 主 App",
                fontSize = 21.sp,
                fontWeight = FontWeight.SemiBold,
                color = InkPrimary,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "手机扫码，或在 Mosen「设置 → Bot的电话」输入 6 位配对码",
                fontSize = 13.sp,
                color = InkMuted,
                textAlign = TextAlign.Center,
                lineHeight = 19.sp,
            )
            Spacer(Modifier.height(18.dp))

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = CardSurface,
                border = BorderStroke(1.dp, CardBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(vertical = 22.dp, horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val code = ui.pairingCode
                    val qrUrl = ui.pairingQrUrl
                    if (code != null && qrUrl != null) {
                        QrCodeBox(
                            payload = qrUrl,
                            modifier = Modifier.size(184.dp),
                        )
                        Spacer(Modifier.height(16.dp))
                        HorizontalDivider(color = CardBorder.copy(alpha = 0.7f))
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "或输入 6 位配对码",
                            fontSize = 12.sp,
                            color = InkMuted,
                        )
                        Spacer(Modifier.height(6.dp))
                        val formatted = if (code.length == 6) {
                            "${code.substring(0, 3)} ${code.substring(3)}"
                        } else {
                            code
                        }
                        Text(
                            text = formatted,
                            fontSize = 36.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 6.sp,
                            color = InkPrimary,
                            modifier = Modifier.clickable {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("Mosen Pairing Code", code))
                                Toast.makeText(context, "已复制配对码", Toast.LENGTH_SHORT).show()
                            },
                        )
                    } else if (ui.pairingBusy) {
                        Spacer(Modifier.height(24.dp))
                        CircularProgressIndicator(
                            color = MosenBlueGlow,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(32.dp),
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "正在生成配对二维码…",
                            fontSize = 14.sp,
                            color = InkMuted,
                        )
                        Spacer(Modifier.height(24.dp))
                    } else {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "— — —",
                            fontSize = 36.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 6.sp,
                            color = InkMuted,
                        )
                        Spacer(Modifier.height(12.dp))
                    }

                    if (!ui.pairingError.isNullOrBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = ui.pairingError,
                            fontSize = 13.sp,
                            color = AccentDanger,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        OutlinedButton(
            onClick = onRefreshCode,
            enabled = !ui.pairingBusy,
            border = BorderStroke(1.dp, CardBorder),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Text(if (ui.pairingBusy) "正在连接…" else "刷新配对码", color = InkPrimary)
        }
    }

    if (showCustomServerDialog) {
        AlertDialog(
            onDismissRequest = { showCustomServerDialog = false },
            containerColor = CardSurface,
            titleContentColor = InkPrimary,
            textContentColor = InkMuted,
            title = { Text("自定义服务器（自建用户）", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "默认已自动连接 Mosen 官方云端，仅自建服务器用户需要修改。",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    )
                    OutlinedTextField(
                        value = draftUrl,
                        onValueChange = { draftUrl = it },
                        placeholder = { Text(TerminalPrefs.DEFAULT_CLOUD_SERVER_URL, color = InkMuted) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MosenBlueGlow,
                            unfocusedBorderColor = CardBorder,
                            focusedTextColor = InkPrimary,
                            unfocusedTextColor = InkPrimary,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateServerUrl(draftUrl)
                        showCustomServerDialog = false
                        onRefreshCode()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MosenBlue, contentColor = InkPrimary),
                ) {
                    Text("保存", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            onUpdateServerUrl("")
                            showCustomServerDialog = false
                            onRefreshCode()
                        },
                    ) {
                        Text("恢复默认", color = InkMuted)
                    }
                    TextButton(onClick = { showCustomServerDialog = false }) {
                        Text("取消", color = InkMuted)
                    }
                }
            },
        )
    }
}

@Composable
private fun StandbyTerminalStage(
    ui: TerminalUiState,
    onOpenSettings: () -> Unit,
    onOpenShellGuide: () -> Unit,
    onRequestPermissions: () -> Unit,
    onRequestDefaultDialer: () -> Unit,
    onRequestBatteryUnrestricted: () -> Unit,
    onEnableLauncher: () -> Unit,
    onRefresh: () -> Unit,
) {
    val telemetry = ui.telemetry
    val shell = ui.shellState
    val needsPermissions = telemetry != null && (!telemetry.hasPhonePermissions || !telemetry.hasAudioPermission)
    val needsDialer = telemetry != null && !telemetry.isDefaultDialer
    val needsBattery = telemetry != null && !telemetry.batteryUnrestricted
    val checklistPending = needsPermissions || needsDialer || needsBattery

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = CardSurface,
                border = BorderStroke(1.dp, CardBorder),
                modifier = Modifier.clickable { onRefresh() },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (ui.connected) AccentOnline else AccentWarn),
                    )
                    val simLabel = when {
                        telemetry == null -> ""
                        telemetry.simReady -> telemetry.carrier ?: "已插卡"
                        else -> "未插卡"
                    }
                    val batteryLabel = telemetry?.batteryPct?.let { "$it%" }.orEmpty()
                    val statusPieces = listOf(ui.connectionLabel, simLabel, batteryLabel).filter { it.isNotBlank() }
                    Text(
                        text = statusPieces.joinToString(" · "),
                        fontSize = 12.sp,
                        color = InkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            TextButton(onClick = onOpenSettings) {
                Text("设置", color = InkMuted, fontSize = 14.sp)
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth(),
        ) {
            MosenLivingAvatar(
                mood = if (ui.connected) "idle" else "offline",
                rmsLevel = 0f,
                size = if (checklistPending) 144.dp else 184.dp,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = ui.terminalName.ifBlank { "Mosen 电话终端" },
                fontSize = 21.sp,
                fontWeight = FontWeight.SemiBold,
                color = InkPrimary,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = when {
                    !ui.connected -> "正在连接 Mosen 云端…"
                    telemetry?.simReady == true -> "已就绪 · 在 Mosen 中说“帮我打电话”即可自动拨出"
                    else -> "在线待命 · 插卡即可拨打真实电话，或发起语音测试"
                },
                fontSize = 13.sp,
                color = InkMuted,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))

            // Concise silent digital call audio readiness pill
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (shell.callAudioReady) AccentOnline.copy(alpha = 0.12f) else CardGlass,
                border = BorderStroke(
                    1.dp,
                    if (shell.callAudioReady) AccentOnline.copy(alpha = 0.40f) else CardBorder,
                ),
                modifier = Modifier.clickable { onOpenShellGuide() },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (shell.callAudioReady) AccentOnline else AccentWarn),
                    )
                    Text(
                        text = when {
                            shell.callAudioReady && shell.virtualDisplayReady -> "静音通话 · 后台虚拟屏已就绪"
                            shell.callAudioReady -> "纯数字静音通话已就绪"
                            shell.virtualDisplayReady -> "后台虚拟屏已就绪"
                            else -> "免 Root 助手未激活 · 点此启用 ›"
                        },
                        fontSize = 12.sp,
                        color = if (shell.callAudioReady || shell.virtualDisplayReady) Color(0xFF86EFAC) else InkPrimary,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            if (!ui.lastNotice.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = ui.lastNotice,
                    fontSize = 12.sp,
                    color = AccentWarn,
                    textAlign = TextAlign.Center,
                )
            }

            if (checklistPending) {
                Spacer(Modifier.height(18.dp))
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = CardSurface,
                    border = BorderStroke(1.dp, CardBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("启用电话终端（一步到位）", fontSize = 13.sp, color = InkMuted)
                        if (needsPermissions) {
                            SetupStepRow("1. 授予电话与麦克风权限", "去授权", onRequestPermissions)
                        }
                        if (needsDialer) {
                            SetupStepRow("2. 设为默认电话应用（零 Root 控通话）", "去设置", onRequestDefaultDialer)
                        }
                        if (needsBattery) {
                            SetupStepRow("3. 关闭省电限制（防止后台断开）", "去关闭", onRequestBatteryUnrestricted)
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (telemetry?.isDefaultLauncher != true) {
                OutlinedButton(
                    onClick = onEnableLauncher,
                    border = BorderStroke(1.dp, CardBorder),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                ) {
                    Text("开启 Mosen 桌面启动器模式（备用机推荐）", color = InkPrimary, fontSize = 13.sp)
                }
            } else {
                Text(
                    text = "Mosen 终端桌面模式已启用",
                    fontSize = 12.sp,
                    color = InkMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun SetupStepRow(title: String, actionLabel: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            fontSize = 14.sp,
            color = InkPrimary,
            modifier = Modifier.weight(1f).padding(end = 8.dp),
        )
        Button(
            onClick = onClick,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MosenBlue, contentColor = InkPrimary),
            shape = RoundedCornerShape(999.dp),
        ) {
            Text(actionLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
        "waiting_greeting" -> "已接通 · 等对方先开口…"
        "listening" -> "正在聆听对方说话"
        "thinking" -> "正在组织回复…"
        "speaking" -> "Mosen 正在说话"
        "handoff" -> "已交由机主亲自接听"
        else -> "通话中"
    }

    val routeBadge = when (call.audioRoute) {
        "digital" -> "静音数字线路"
        "speaker" -> "扬声器模式"
        else -> null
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = if (call.mode == "simulate") "模拟语音通话" else call.phoneNumber,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                color = InkPrimary,
            )
            Spacer(Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = CardGlass,
                    border = BorderStroke(
                        1.dp,
                        when (effectivePhase) {
                            "speaking" -> MosenBlueGlow.copy(alpha = 0.55f)
                            "listening" -> AccentOnline.copy(alpha = 0.55f)
                            else -> CardBorder
                        },
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    when (effectivePhase) {
                                        "speaking" -> MosenBlueGlow
                                        "listening" -> AccentOnline
                                        "thinking", "waiting_greeting" -> MosenBlueSoft
                                        else -> AccentWarn
                                    },
                                ),
                        )
                        Text(
                            text = listOfNotNull(phaseText, timerText).joinToString(" · "),
                            fontSize = 12.sp,
                            color = InkPrimary,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                if (routeBadge != null) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (call.audioRoute == "digital") AccentOnline.copy(alpha = 0.14f) else CardGlass,
                        border = BorderStroke(
                            1.dp,
                            if (call.audioRoute == "digital") AccentOnline.copy(alpha = 0.42f) else CardBorder,
                        ),
                    ) {
                        Text(
                            text = routeBadge,
                            fontSize = 11.sp,
                            color = if (call.audioRoute == "digital") Color(0xFF86EFAC) else InkMuted,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            MosenLivingAvatar(
                mood = avatarMood,
                rmsLevel = rmsLevel,
                size = 112.dp,
            )
            VoiceEqualizerBars(
                active = effectivePhase == "speaking" || effectivePhase == "listening",
                speaking = effectivePhase == "speaking",
                rmsLevel = rmsLevel,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "目标：${call.goal}",
                fontSize = 12.sp,
                color = InkMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }

        Spacer(Modifier.height(12.dp))

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = CardSurface,
            border = BorderStroke(1.dp, CardBorder),
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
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
                                shape = RoundedCornerShape(16.dp),
                                color = if (isAi) MosenBlue.copy(alpha = 0.22f) else CardGlass,
                                border = BorderStroke(
                                    1.dp,
                                    if (isAi) MosenBlueGlow.copy(alpha = 0.35f) else CardBorder,
                                ),
                                modifier = Modifier.widthIn(max = 270.dp),
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = if (isAi) "Mosen" else "对方",
                                        fontSize = 11.sp,
                                        color = if (isAi) Color(0xFF93C5FD) else AccentOnline,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = line.text,
                                        fontSize = 15.sp,
                                        color = InkPrimary,
                                        lineHeight = 21.sp,
                                    )
                                }
                            }
                        }
                    }
                }
                if (call.partialCalleeText.isNotBlank()) {
                    item {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = CardGlass.copy(alpha = 0.65f),
                                border = BorderStroke(1.dp, AccentOnline.copy(alpha = 0.35f)),
                                modifier = Modifier.widthIn(max = 270.dp),
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text("对方（正在说…）", fontSize = 11.sp, color = AccentOnline)
                                    Text(
                                        text = call.partialCalleeText,
                                        fontSize = 15.sp,
                                        color = InkMuted,
                                        fontStyle = FontStyle.Italic,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (call.mode == "simulate") {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = simDraft,
                    onValueChange = { simDraft = it },
                    placeholder = { Text("也可以输入文字模拟对方回答…", fontSize = 13.sp, color = InkMuted) },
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

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (call.state != "handoff") {
                OutlinedButton(
                    onClick = onHandoff,
                    border = BorderStroke(1.dp, CardBorder),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).height(54.dp),
                ) {
                    Text("我来接管", color = InkPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Button(
                onClick = onHangup,
                colors = ButtonDefaults.buttonColors(containerColor = AccentDanger, contentColor = InkPrimary),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.weight(1f).height(54.dp),
            ) {
                Text("挂断", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun TerminalSettingsStage(
    ui: TerminalUiState,
    onBack: () -> Unit,
    onRequestPermissions: () -> Unit,
    onRequestDefaultDialer: () -> Unit,
    onRequestBatteryUnrestricted: () -> Unit,
    onToggleLauncherMode: (Boolean) -> Unit,
    onOpenSystemSettings: () -> Unit,
    onOpenShellGuide: () -> Unit,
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
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) {
                Text("← 返回", color = InkPrimary, fontSize = 15.sp)
            }
            Text("终端设置", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = InkPrimary)
            Spacer(Modifier.width(56.dp))
        }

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
                Text("设备状态", fontSize = 12.sp, color = InkMuted)
                InfoLine("绑定账号", ui.accountLabel ?: ui.terminalId.orEmpty())
                InfoLine("服务器", ui.serverUrl)
                InfoLine("SIM 状态", if (telemetry?.simReady == true) telemetry.carrier ?: "已插卡" else "未插卡")
                InfoLine("默认电话应用", if (telemetry?.isDefaultDialer == true) "已启用" else "未设置")
                InfoLine(
                    "纯数字静音通话",
                    if (shell.callAudioReady) {
                        "已激活 (PID ${shell.helperPid ?: "-"})"
                    } else {
                        "未激活"
                    },
                )
                InfoLine(
                    "后台虚拟屏",
                    when {
                        !shell.virtualDisplayReady -> "未激活"
                        shell.virtualDisplayActive -> "运行中 (${shell.virtualDisplayAppLabel ?: "Display #${shell.virtualDisplayId}"})"
                        else -> "已就绪"
                    },
                )
                InfoLine("自动代接陌生来电", if (ui.autoAnswerUnknown) "已开启（在 Mosen 设置中控制）" else "已关闭")
                val slots = telemetry?.simSlots.orEmpty().filter { it.slot == 1 || it.slot == 2 }
                if (slots.isNotEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("默认拨号卡（与 iPhone 实时同步）", fontSize = 12.sp, color = InkMuted)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SimChoiceChip(
                                label = "跟随系统",
                                selected = ui.defaultSimSlot == null,
                                onClick = { onSelectDefaultSim(null) },
                                modifier = Modifier.weight(1f),
                            )
                            slots.forEach { slot ->
                                val tail = slot.numberHint?.takeLast(4)?.let { "($it)" }.orEmpty()
                                SimChoiceChip(
                                    label = "SIM ${slot.slot} ${slot.carrier}$tail",
                                    selected = ui.defaultSimSlot == slot.slot,
                                    onClick = { onSelectDefaultSim(slot.slot) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }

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
                        Text("Mosen 启动器桌面模式", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = InkPrimary)
                        Text("把这台备用机设为专属 AI 电话终端桌面", fontSize = 12.sp, color = InkMuted)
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

                SetupStepRow(
                    "纯数字静音通话引擎（免 Root UID 2000）",
                    if (shell.callAudioReady) "查看" else "激活",
                    onOpenShellGuide,
                )
                if (shell.virtualDisplayReady) {
                    SetupStepRow(
                        "后台虚拟屏预览小窗",
                        if (shell.virtualDisplayActive) "关闭" else "打开预览",
                        onToggleVirtualDisplayPreview,
                    )
                }
                SetupStepRow("重新检测通道状态", "刷新", onRefreshShell)
                SetupStepRow("电话与麦克风权限", "检查", onRequestPermissions)
                SetupStepRow("默认电话应用（ROLE_DIALER）", "设置", onRequestDefaultDialer)
                SetupStepRow("忽略电池优化（后台保活）", "设置", onRequestBatteryUnrestricted)
                SetupStepRow("打开系统设置（自启动 / 锁屏显示）", "前往", onOpenSystemSettings)
            }
        }

        Spacer(Modifier.height(8.dp))

        OutlinedButton(
            onClick = onUnpair,
            border = BorderStroke(1.dp, AccentDanger.copy(alpha = 0.6f)),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Text("解除绑定并重新配对", color = AccentDanger, fontWeight = FontWeight.SemiBold)
        }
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
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MosenBlue else Color(0xFF1A1E29),
        border = BorderStroke(1.dp, if (selected) MosenBlue else CardBorder),
        modifier = modifier.height(36.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 8.dp),
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = InkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, fontSize = 13.sp, color = InkMuted)
        Text(
            text = value,
            fontSize = 13.sp,
            color = InkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}
