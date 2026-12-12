package com.mosen.phone

import android.app.Activity
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.mosen.phone.face.BotAvatarShapes
import com.mosen.phone.face.BotSilhouetteFace
import com.mosen.phone.face.FaceMode
import com.mosen.phone.face.FaceSurfaceTheme
import com.mosen.phone.face.FullScreenMosenFace
import com.mosen.phone.face.LauncherGridMode
import com.mosen.phone.face.MosenFaceEngine
import com.mosen.phone.setup.OnboardingSnapshot
import com.mosen.phone.setup.OnboardingStateMachine
import com.mosen.phone.voice.VoiceDictationState
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

private enum class EffectiveStage {
    SINGLE,
    GRID_2X2,
    GRID_3X3,
}

private enum class HubTab(val label: String) {
    LOOK("外观与宫格"),
    APPS("应用"),
    ACTIVITY("动态"),
}

private data class ThemeChromePalette(
    val isLight: Boolean,
    val surfaceBg: Color,
    val pillBg: Color,
    val pillBorder: Color,
    val ink: Color,
    val inkMuted: Color,
    val tileBg: Color,
    val tileBorder: Color,
    val sheetBg: Color,
    val sheetCard: Color,
)

private fun chromePaletteFor(theme: FaceSurfaceTheme): ThemeChromePalette = when (theme) {
    FaceSurfaceTheme.COBALT -> ThemeChromePalette(
        isLight = false,
        surfaceBg = Color(0xFF0D6EFD),
        pillBg = Color.Black.copy(alpha = 0.22f),
        pillBorder = Color.White.copy(alpha = 0.18f),
        ink = Color.White,
        inkMuted = Color.White.copy(alpha = 0.72f),
        tileBg = Color.Black.copy(alpha = 0.20f),
        tileBorder = Color.White.copy(alpha = 0.16f),
        sheetBg = Color(0xF50A1224),
        sheetCard = Color(0xFF141E36),
    )
    FaceSurfaceTheme.OBSIDIAN -> ThemeChromePalette(
        isLight = false,
        surfaceBg = Color.Black,
        pillBg = Color.White.copy(alpha = 0.09f),
        pillBorder = Color.White.copy(alpha = 0.14f),
        ink = Color(0xFFF8FAFC),
        inkMuted = Color(0xFF94A3B8),
        tileBg = Color(0xFF0E1117),
        tileBorder = Color(0xFF1F2430),
        sheetBg = Color(0xF50B0E14),
        sheetCard = Color(0xFF141821),
    )
    FaceSurfaceTheme.CERAMIC -> ThemeChromePalette(
        isLight = true,
        surfaceBg = Color(0xFFF4F3EE),
        pillBg = Color(0xFF08090B).copy(alpha = 0.06f),
        pillBorder = Color(0xFF08090B).copy(alpha = 0.12f),
        ink = Color(0xFF08090B),
        inkMuted = Color(0xFF5A616E),
        tileBg = Color.White,
        tileBorder = Color(0xFF08090B).copy(alpha = 0.08f),
        sheetBg = Color(0xF7F7F6F1),
        sheetCard = Color.White,
    )
}

/**
 * Next-era Embodied Mosen Phone Launcher (Muse Charm hardware aesthetic).
 *
 * - Default idle state: 100% edge-to-edge living face with zero heavy app chrome
 * - When a Bot works: face scales down smoothly via spring physics to show live task / virtual display
 * - Multi-Bot awareness: AUTO / 1x1 / 2x2 / 3x3 grid showing each Bot's authentic shape, color & live animation
 * - Quick Command Composer: 1-tap text or native voice dispatch directly to any Bot
 * - Swipe-up Control Hub: 3 themes (Cobalt / Obsidian / Ceramic), grid customization, Apps drawer, Activity
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BotLauncherScreen(
    ui: TerminalUiState,
    onboardingSnapshot: OnboardingSnapshot,
    initialSheetOpen: String? = null, // optional preview hook: "command" | "hub"
    onCycleTheme: () -> Unit,
    onSelectTheme: (FaceSurfaceTheme) -> Unit,
    onSelectGridMode: (LauncherGridMode) -> Unit,
    onFocusBot: (String?) -> Unit,
    onTogglePinBot: (String) -> Unit,
    onToggleDemoSquad: (Boolean) -> Unit,
    onDispatchCommand: (botId: String?, text: String) -> Unit,
    onHasMicPermission: () -> Boolean,
    onRequestMicPermission: () -> Unit,
    onStartVoiceHold: () -> Unit,
    onVoiceHoldCancelling: (Boolean) -> Unit,
    onFinishVoiceHold: (botId: String?, cancel: Boolean, autoDispatch: Boolean) -> Unit,
    onConsumeVoiceText: () -> Unit,
    onOpenWizard: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenStandbyClock: () -> Unit,
    onRefresh: () -> Unit,
    onOpenVirtualDisplayPreview: () -> Unit,
    onTakeoverVirtualDisplay: () -> Unit,
    onCloseVirtualDisplay: () -> Unit,
    onLaunchAppInVirtualDisplay: (packageName: String, label: String) -> Unit,
) {
    val context = LocalContext.current
    val palette = remember(ui.faceTheme) { chromePaletteFor(ui.faceTheme) }

    // Match system status & nav bar icon contrast cleanly to Cobalt / Obsidian / Ceramic
    DisposableEffect(ui.faceTheme) {
        val window = (context as? Activity)?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.isAppearanceLightStatusBars = palette.isLight
            controller.isAppearanceLightNavigationBars = palette.isLight
        }
        onDispose {}
    }

    var showHubSheet by remember { mutableStateOf(initialSheetOpen == "hub") }
    var hubTab by remember { mutableStateOf(HubTab.LOOK) }
    var showCommandSheet by remember { mutableStateOf(initialSheetOpen == "command") }
    var commandTargetBotId by remember { mutableStateOf<String?>(ui.focusedBotId) }
    var commandDraft by remember { mutableStateOf("") }

    // Consume voice recognition results straight into the Quick Command Sheet
    LaunchedEffect(ui.pendingVoiceText) {
        val spoken = ui.pendingVoiceText
        if (!spoken.isNullOrBlank()) {
            commandDraft = if (commandDraft.isBlank()) spoken else "$commandDraft $spoken"
            showCommandSheet = true
            onConsumeVoiceText()
        }
    }

    // Live clock whisper (refreshes every 15s, negligible power)
    var clockText by remember { mutableStateOf(formatNowClock()) }
    var isLateNight by remember { mutableStateOf(isLateNightHour()) }
    LaunchedEffect(Unit) {
        while (true) {
            clockText = formatNowClock()
            isLateNight = isLateNightHour()
            delay(15_000L)
        }
    }

    // Merge live virtual-display status onto the primary Mosen bot so the face always mirrors reality
    val effectiveBots = remember(ui.bots, ui.shellState.virtualDisplayActive, ui.shellState.virtualDisplayAppLabel, ui.activeCall) {
        val base = ui.bots.ifEmpty { listOf(defaultMainMosenBot()) }
        base.mapIndexed { idx, bot ->
            val isHero = bot.isMain || idx == 0
            if (isHero && ui.shellState.virtualDisplayActive && !bot.isBusy) {
                bot.copy(
                    status = "tool",
                    taskSummary = ui.shellState.virtualDisplayAppLabel
                        ?.takeIf { it.isNotBlank() }
                        ?.let { "后台操作 · $it" }
                        ?: "后台虚拟屏运行中",
                )
            } else {
                bot
            }
        }
    }

    val orderedBots = remember(effectiveBots, ui.pinnedBotIds) {
        val pinIndex = ui.pinnedBotIds.withIndex().associate { it.value to it.index }
        effectiveBots.sortedWith(
            compareBy<PhoneBotItem>(
                { pinIndex[it.id] ?: Int.MAX_VALUE },
                { if (it.isBusy) 0 else 1 },
                { if (it.isMain) 0 else 1 },
            ),
        )
    }

    val busyBots = remember(orderedBots) { orderedBots.filter { it.isBusy } }

    val effectiveStage = remember(ui.gridMode, busyBots.size, orderedBots.size) {
        when (ui.gridMode) {
            LauncherGridMode.SINGLE -> EffectiveStage.SINGLE
            LauncherGridMode.GRID_2X2 -> EffectiveStage.GRID_2X2
            LauncherGridMode.GRID_3X3 -> EffectiveStage.GRID_3X3
            LauncherGridMode.AUTO -> when {
                busyBots.size >= 5 -> EffectiveStage.GRID_3X3
                busyBots.size >= 2 -> EffectiveStage.GRID_2X2
                else -> EffectiveStage.SINGLE
            }
        }
    }

    val focusedBot = remember(orderedBots, busyBots, ui.focusedBotId) {
        orderedBots.firstOrNull { it.id == ui.focusedBotId }
            ?: busyBots.firstOrNull()
            ?: orderedBots.firstOrNull { it.isMain }
            ?: orderedBots.first()
    }

    val (doneCount, totalCount) = OnboardingStateMachine.readinessScore(onboardingSnapshot)
    val needsSetup = doneCount < totalCount

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.surfaceBg)
            .pointerInput(showHubSheet, showCommandSheet) {
                var dragAccum = 0f
                detectVerticalDragGestures(
                    onDragStart = { dragAccum = 0f },
                    onVerticalDrag = { _, dragAmount ->
                        dragAccum += dragAmount
                        if (dragAccum < -78f && !showHubSheet && !showCommandSheet) {
                            showHubSheet = true
                            dragAccum = 0f
                        }
                    },
                )
            },
    ) {
        val isSquare = maxHeight <= 520.dp || (maxWidth.value / maxHeight.value.coerceAtLeast(1f)) in 0.72f..1.42f

        // 1. Main Living Surface: Seamless transition between Full-Screen Single Face / 2x2 / 3x3
        AnimatedContent(
            targetState = effectiveStage,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            modifier = Modifier.fillMaxSize(),
            label = "stage_transition",
        ) { stage ->
            when (stage) {
                EffectiveStage.SINGLE -> {
                    SingleBotHeroStage(
                        bot = focusedBot,
                        theme = ui.faceTheme,
                        palette = palette,
                        ui = ui,
                        isSquare = isSquare,
                        isLateNight = isLateNight,
                        onOpenVirtualDisplayPreview = onOpenVirtualDisplayPreview,
                        onTakeoverVirtualDisplay = onTakeoverVirtualDisplay,
                        onCloseVirtualDisplay = onCloseVirtualDisplay,
                    )
                }

                EffectiveStage.GRID_2X2 -> {
                    MultiBotGridStage(
                        columns = 2,
                        maxCells = 4,
                        bots = orderedBots,
                        theme = ui.faceTheme,
                        palette = palette,
                        isSquare = isSquare,
                        onTapBot = { bot ->
                            onFocusBot(bot.id)
                            onSelectGridMode(LauncherGridMode.SINGLE)
                        },
                        onLongPressBot = { bot ->
                            commandTargetBotId = bot.id
                            showCommandSheet = true
                        },
                    )
                }

                EffectiveStage.GRID_3X3 -> {
                    MultiBotGridStage(
                        columns = 3,
                        maxCells = 9,
                        bots = orderedBots,
                        theme = ui.faceTheme,
                        palette = palette,
                        isSquare = isSquare,
                        onTapBot = { bot ->
                            onFocusBot(bot.id)
                            onSelectGridMode(LauncherGridMode.SINGLE)
                        },
                        onLongPressBot = { bot ->
                            commandTargetBotId = bot.id
                            showCommandSheet = true
                        },
                    )
                }
            }
        }

        // 2. Ultra-minimal top corner whispers (zero heavy app bar!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = if (isSquare) 14.dp else 20.dp, vertical = if (isSquare) 8.dp else 12.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Top-left: whisper dot + clock / live busy badge (tap -> open Control Hub)
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = palette.pillBg,
                border = BorderStroke(1.dp, palette.pillBorder),
                modifier = Modifier.clickable {
                    hubTab = HubTab.LOOK
                    showHubSheet = true
                },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val dotColor = when {
                        busyBots.isNotEmpty() -> Color(0xFF38BDF8)
                        ui.connected -> AccentOnline
                        else -> AccentWarn
                    }
                    Box(
                        modifier = Modifier
                            .size(6.5.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                    val topLabel = when {
                        busyBots.size >= 2 -> "${busyBots.size} 个 Bot 在忙"
                        busyBots.size == 1 && effectiveStage != EffectiveStage.SINGLE -> "${busyBots.first().name} 忙"
                        effectiveStage == EffectiveStage.SINGLE && !focusedBot.isMain -> focusedBot.name
                        needsSetup -> "Mosen · 引导"
                        else -> "Mosen"
                    }
                    Text(
                        text = topLabel,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.ink.copy(alpha = 0.88f),
                        maxLines = 1,
                    )
                }
            }

            // Top-right: 1-tap Skin Cycle + 1-tap Layout Cycle micro capsule
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = palette.pillBg,
                border = BorderStroke(1.dp, palette.pillBorder),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    // Instant 3-skin swatch dot (Cobalt / Obsidian / Ceramic)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable { onCycleTheme() },
                    ) {
                        val swatchColor = when (ui.faceTheme) {
                            FaceSurfaceTheme.COBALT -> Color(0xFF2E8BFF)
                            FaceSurfaceTheme.OBSIDIAN -> Color(0xFF10131A)
                            FaceSurfaceTheme.CERAMIC -> Color(0xFFF5F4EE)
                        }
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(swatchColor)
                                .border(1.4.dp, palette.ink.copy(alpha = 0.60f), CircleShape),
                        )
                    }

                    // Instant grid mode toggle (智能 -> 单脸 -> 四宫格 -> 九宫格)
                    val gridLabel = when (effectiveStage) {
                        EffectiveStage.SINGLE -> if (ui.gridMode == LauncherGridMode.AUTO) "1×1" else "单"
                        EffectiveStage.GRID_2X2 -> "2×2"
                        EffectiveStage.GRID_3X3 -> "3×3"
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable {
                                val nextMode = when (ui.gridMode) {
                                    LauncherGridMode.AUTO -> LauncherGridMode.GRID_2X2
                                    LauncherGridMode.GRID_2X2 -> LauncherGridMode.GRID_3X3
                                    LauncherGridMode.GRID_3X3 -> LauncherGridMode.SINGLE
                                    LauncherGridMode.SINGLE -> LauncherGridMode.AUTO
                                }
                                onSelectGridMode(nextMode)
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = gridLabel,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.ink.copy(alpha = 0.88f),
                        )
                    }
                }
            }
        }

        // 3. Voice-First Primary Bottom Bar (Hold-to-Talk + Minimal Keyboard Trigger)
        val density = LocalDensity.current
        val haptic = LocalHapticFeedback.current
        val cancelThresholdPx = with(density) { 56.dp.toPx() }
        val voice = ui.voiceState

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = if (isSquare) 16.dp else 22.dp, vertical = if (isSquare) 10.dp else 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Live realtime streaming transcript & RMS bars floating cleanly while holding to speak
            AnimatedVisibility(
                visible = voice.active || voice.committing || !voice.error.isNullOrBlank(),
                enter = fadeIn() + slideInVertically(initialOffsetY = { it / 3 }),
                exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 3 }),
            ) {
                LiveVoiceWhisperStrip(
                    voice = voice,
                    targetBotName = focusedBot.name,
                    palette = palette,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }

            // Quick dispatch feedback whisper when not speaking
            val feedback = ui.lastDispatchMessage
            if (!voice.active && !feedback.isNullOrBlank() && ui.dispatchBusy) {
                Text(
                    text = feedback,
                    fontSize = 11.5.sp,
                    color = palette.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Primary Hold-to-Talk Voice Pill (immediate touch down -> 0ms start, slide up 56dp -> cancel)
                val activeHoldBg = when {
                    voice.cancelling -> AccentDanger
                    voice.active -> if (palette.isLight) Color(0xFF08090B) else Color.White
                    else -> palette.pillBg
                }
                val activeHoldInk = when {
                    voice.cancelling -> Color.White
                    voice.active -> if (palette.isLight) Color.White else Color(0xFF08090B)
                    else -> palette.ink
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = activeHoldBg,
                    border = BorderStroke(
                        1.dp,
                        if (voice.active) Color.Transparent else palette.pillBorder,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .pointerInput(focusedBot.id) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                if (!onHasMicPermission()) {
                                    onRequestMicPermission()
                                    return@awaitEachGesture
                                }
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onStartVoiceHold()
                                val startY = down.position.y
                                var wasCancelling = false
                                var cancelledByRelease = false
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                        ?: event.changes.firstOrNull()
                                    if (change == null || !change.pressed) {
                                        cancelledByRelease = wasCancelling
                                        break
                                    }
                                    val dragUp = startY - change.position.y
                                    val nowCancel = dragUp >= cancelThresholdPx
                                    if (nowCancel != wasCancelling) {
                                        wasCancelling = nowCancel
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onVoiceHoldCancelling(nowCancel)
                                    }
                                }
                                onFinishVoiceHold(focusedBot.id, cancelledByRelease, true)
                            }
                        },
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        val voiceLabel = when {
                            voice.cancelling -> "松手取消"
                            voice.committing -> "正在识别…"
                            voice.active -> "松手发给 ${focusedBot.name} · 上滑取消"
                            effectiveStage == EffectiveStage.SINGLE -> "按住对 ${focusedBot.name} 说话"
                            else -> "按住说话"
                        }
                        Text(
                            text = voiceLabel,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = activeHoldInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Quiet compact keyboard button for occasional typing / picking target bot
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = palette.pillBg,
                    border = BorderStroke(1.dp, palette.pillBorder),
                    modifier = Modifier
                        .height(48.dp)
                        .clickable {
                            commandTargetBotId = focusedBot.id
                            showCommandSheet = true
                        },
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 15.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "打字",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.inkMuted,
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Whisper swipe-up bar (also tappable to open Hub / Apps / Theme / Grid sheet)
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable { showHubSheet = true }
                    .padding(horizontal = 24.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(40.dp)
                        .height(3.5.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(palette.ink.copy(alpha = 0.24f)),
                )
            }
        }

        // 4. Frosted Quick Command Sheet (Target Bot + Quick Chips + Text/Voice Send)
        AnimatedVisibility(
            visible = showCommandSheet,
            enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 }),
            modifier = Modifier.fillMaxSize(),
        ) {
            QuickCommandOverlay(
                bots = orderedBots,
                selectedBotId = commandTargetBotId ?: focusedBot.id,
                draft = commandDraft,
                busy = ui.dispatchBusy,
                voice = ui.voiceState,
                palette = palette,
                onSelectBot = { commandTargetBotId = it },
                onDraftChange = { commandDraft = it },
                onHasMicPermission = onHasMicPermission,
                onRequestMicPermission = onRequestMicPermission,
                onStartVoiceHold = onStartVoiceHold,
                onFinishVoiceHoldToDraft = { cancel ->
                    onFinishVoiceHold(commandTargetBotId ?: focusedBot.id, cancel, false)
                },
                onSend = { text ->
                    val target = commandTargetBotId ?: focusedBot.id
                    onFocusBot(target)
                    onDispatchCommand(target, text)
                    commandDraft = ""
                    showCommandSheet = false
                },
                onDismiss = { showCommandSheet = false },
            )
        }

        // 5. Swipe-Up Hardware Control & App Drawer Sheet
        AnimatedVisibility(
            visible = showHubSheet,
            enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 }),
            modifier = Modifier.fillMaxSize(),
        ) {
            ControlHubOverlay(
                ui = ui,
                bots = orderedBots,
                snapshot = onboardingSnapshot,
                activeTab = hubTab,
                palette = palette,
                isSquare = isSquare,
                onSelectTab = { hubTab = it },
                onSelectTheme = onSelectTheme,
                onSelectGridMode = onSelectGridMode,
                onFocusBot = { id ->
                    onFocusBot(id)
                    onSelectGridMode(LauncherGridMode.SINGLE)
                    showHubSheet = false
                },
                onTogglePinBot = onTogglePinBot,
                onToggleDemoSquad = onToggleDemoSquad,
                onOpenStandbyClock = {
                    showHubSheet = false
                    onOpenStandbyClock()
                },
                onOpenSettings = {
                    showHubSheet = false
                    onOpenSettings()
                },
                onOpenWizard = {
                    showHubSheet = false
                    onOpenWizard()
                },
                onRefresh = onRefresh,
                onLaunchAppInVirtualDisplay = { pkg, label ->
                    showHubSheet = false
                    onLaunchAppInVirtualDisplay(pkg, label)
                },
                onDismiss = { showHubSheet = false },
            )
        }
    }
}

/**
 * Single Bot Embodied Stage:
 * - Idle -> 100% edge-to-edge full-screen living face (Muse Charm style)
 * - Working -> smoothly scales down with spring physics & rises gently so the live task / virtual-display
 *   whisper card sits cleanly below the eyes!
 */
@Composable
private fun SingleBotHeroStage(
    bot: PhoneBotItem,
    theme: FaceSurfaceTheme,
    palette: ThemeChromePalette,
    ui: TerminalUiState,
    isSquare: Boolean,
    isLateNight: Boolean,
    onOpenVirtualDisplayPreview: () -> Unit,
    onTakeoverVirtualDisplay: () -> Unit,
    onCloseVirtualDisplay: () -> Unit,
) {
    val look = remember(bot.id, bot.rawColor, bot.isMain, palette.isLight) {
        BotAvatarShapes.resolveBotLook(bot.rawColor, bot.id, bot.isMain, darkSurface = !palette.isLight)
    }
    val vdActive = ui.shellState.virtualDisplayActive
    val isWorking = bot.isBusy || vdActive
    val voice = ui.voiceState
    val faceMode = remember(bot.status, vdActive, ui.connected, isLateNight, voice.active, voice.cancelling) {
        when {
            voice.active && voice.cancelling -> FaceMode.ERROR
            voice.active -> FaceMode.LISTENING
            else -> MosenFaceEngine.mapBotStatusToMode(
                status = bot.status,
                virtualDisplayActive = vdActive && bot.isMain,
                isOffline = !ui.connected && !ui.demoSquadActive,
                isNightSleepy = isLateNight && !bot.isBusy,
            )
        }
    }

    // Dynamic scale-down when working! Smooth critically-damped spring
    val targetScale = when {
        isWorking && isSquare -> 0.56f
        isWorking -> 0.62f
        else -> 1.0f
    }
    val targetBias = when {
        isWorking && isSquare -> 0.34f
        isWorking -> 0.34f
        isSquare -> 0.47f
        else -> 0.44f
    }
    val faceScale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        label = "face_busy_scale",
    )
    val verticalBias by animateFloatAsState(
        targetValue = targetBias,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        label = "face_busy_bias",
    )

    Box(modifier = Modifier.fillMaxSize()) {
        FullScreenMosenFace(
            theme = theme,
            mode = faceMode,
            look = look,
            faceScale = faceScale,
            verticalBias = verticalBias,
            rmsLevel = if (voice.active) voice.level else 0f,
            interactive = !voice.active,
            enableTiltSensor = true,
            modifier = Modifier.fillMaxSize(),
        )

        // Calm floating Live Work Card appears ONLY when this Bot is actively busy and not speaking
        AnimatedVisibility(
            visible = isWorking && !voice.active,
            enter = fadeIn() + slideInVertically(initialOffsetY = { it / 3 }),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 3 }),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(
                    start = if (isSquare) 16.dp else 22.dp,
                    end = if (isSquare) 16.dp else 22.dp,
                    bottom = if (isSquare) 78.dp else 94.dp,
                ),
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = palette.pillBg,
                border = BorderStroke(1.dp, palette.pillBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(look.bodyColor),
                            )
                            Text(
                                text = bot.name,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.ink,
                            )
                        }
                        Text(
                            text = statusLabelZh(bot.status, vdActive),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.inkMuted,
                        )
                    }

                    val workLine = bot.taskSummary.ifBlank {
                        if (vdActive) {
                            "正在后台操作 ${ui.shellState.virtualDisplayAppLabel ?: "虚拟屏"}"
                        } else {
                            bot.preview.ifBlank { "正在为你处理任务…" }
                        }
                    }
                    Text(
                        text = workLine,
                        fontSize = 13.sp,
                        color = palette.ink.copy(alpha = 0.90f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 18.sp,
                    )

                    if (vdActive) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (palette.isLight) Color(0xFF0C0F16) else Color.White.copy(alpha = 0.16f),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { onOpenVirtualDisplayPreview() },
                            ) {
                                Text(
                                    text = "看虚拟屏",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Color.White,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 8.dp),
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color.Transparent,
                                border = BorderStroke(1.dp, palette.pillBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { onTakeoverVirtualDisplay() },
                            ) {
                                Text(
                                    text = "我来接管",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.ink,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 8.dp),
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color.Transparent,
                                border = BorderStroke(1.dp, palette.pillBorder),
                                modifier = Modifier.clickable { onCloseVirtualDisplay() },
                            ) {
                                Text(
                                    text = "结束",
                                    fontSize = 12.sp,
                                    color = palette.inkMuted,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Multi-Bot 2x2 (四宫格) or 3x3 (九宫格) Embodied Stage.
 * Every cell renders that Bot's true color, silhouette shape, and independent 60fps expression,
 * showing at a glance who is busy and what each Bot is doing.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MultiBotGridStage(
    columns: Int,
    maxCells: Int,
    bots: List<PhoneBotItem>,
    theme: FaceSurfaceTheme,
    palette: ThemeChromePalette,
    isSquare: Boolean,
    onTapBot: (PhoneBotItem) -> Unit,
    onLongPressBot: (PhoneBotItem) -> Unit,
) {
    val visibleBots = remember(bots, maxCells) { bots.take(maxCells) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.surfaceBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(
                start = if (isSquare) 12.dp else 16.dp,
                end = if (isSquare) 12.dp else 16.dp,
                top = if (isSquare) 48.dp else 60.dp,
                bottom = if (isSquare) 74.dp else 92.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        val spacing = if (columns == 3) 8.dp else 12.dp
        val rows = (visibleBots.size + columns - 1) / columns

        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(spacing, Alignment.CenterVertically),
        ) {
            for (r in 0 until rows) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = rows >= columns),
                    horizontalArrangement = Arrangement.spacedBy(spacing),
                ) {
                    for (c in 0 until columns) {
                        val idx = r * columns + c
                        val bot = visibleBots.getOrNull(idx)
                        if (bot != null) {
                            BotGridTile(
                                bot = bot,
                                compact = columns == 3 || isSquare,
                                palette = palette,
                                seedOffset = idx + 1,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .let { mod ->
                                        if (rows < columns) mod.aspectRatio(if (columns == 2) 0.92f else 0.85f) else mod
                                    },
                                onClick = { onTapBot(bot) },
                                onLongClick = { onLongPressBot(bot) },
                            )
                        } else {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BotGridTile(
    bot: PhoneBotItem,
    compact: Boolean,
    palette: ThemeChromePalette,
    seedOffset: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val look = remember(bot.id, bot.rawColor, bot.isMain, palette.isLight) {
        BotAvatarShapes.resolveBotLook(bot.rawColor, bot.id, bot.isMain, darkSurface = !palette.isLight)
    }
    val mode = remember(bot.status) {
        MosenFaceEngine.mapBotStatusToMode(status = bot.status)
    }
    val isBusy = bot.isBusy
    val tileRadius = if (compact) 20.dp else 26.dp

    val tileBg = if (isBusy) {
        look.bodyColor.copy(alpha = if (palette.isLight) 0.14f else 0.18f)
    } else {
        palette.tileBg
    }
    val tileBorder = if (isBusy) {
        look.bodyColor.copy(alpha = if (palette.isLight) 0.42f else 0.48f)
    } else {
        palette.tileBorder
    }

    Surface(
        shape = RoundedCornerShape(tileRadius),
        color = tileBg,
        border = BorderStroke(1.dp, tileBorder),
        modifier = modifier
            .clip(RoundedCornerShape(tileRadius))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (compact) 6.dp else 12.dp, vertical = if (compact) 8.dp else 12.dp),
        ) {
            // Subtle busy pulse dot in top-right corner
            if (isBusy) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(if (compact) 6.dp else 8.dp)
                        .clip(CircleShape)
                        .background(
                            if (bot.status == "waiting_approval") AccentWarn else look.bodyColor,
                        ),
                )
            }

            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                // Live authentic Bot silhouette & eyes
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    BotSilhouetteFace(
                        look = look,
                        mode = mode,
                        animate = true,
                        darkBackdrop = !palette.isLight,
                        seedOffset = seedOffset,
                        modifier = Modifier
                            .fillMaxSize(if (compact) 0.84f else 0.78f)
                            .aspectRatio(1f),
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = bot.name,
                        fontSize = if (compact) 11.sp else 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = when {
                        bot.taskSummary.isNotBlank() -> bot.taskSummary
                        isBusy -> statusLabelZh(bot.status, false)
                        bot.status == "delighted" || bot.status == "success" -> "已完成"
                        else -> "待命"
                    }
                    Text(
                        text = subtitle,
                        fontSize = if (compact) 9.5.sp else 11.5.sp,
                        color = if (isBusy) palette.ink.copy(alpha = 0.82f) else palette.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Minimal live streaming voice transcript & real-time RMS audio level bar floating
 * cleanly below Mosen's eyes during hold-to-talk (zero bulky modal box).
 */
@Composable
private fun LiveVoiceWhisperStrip(
    voice: VoiceDictationState,
    targetBotName: String,
    palette: ThemeChromePalette,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (voice.cancelling) AccentDanger.copy(alpha = 0.90f) else palette.pillBg,
        border = BorderStroke(
            1.dp,
            if (voice.cancelling) Color.Transparent else palette.pillBorder,
        ),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (voice.active && !voice.cancelling) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.height(22.dp),
                ) {
                    val weights = floatArrayOf(0.35f, 0.55f, 0.78f, 0.92f, 1.0f, 0.88f, 1.0f, 0.92f, 0.78f, 0.55f, 0.35f)
                    weights.forEachIndexed { idx, w ->
                        val barFraction = (0.22f + voice.level * w * (if (idx % 2 == 0) 0.85f else 1.0f)).coerceIn(0.18f, 1f)
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height((20f * barFraction).dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(palette.ink.copy(alpha = 0.85f)),
                        )
                    }
                }
            }

            val caption = when {
                voice.cancelling -> "松手取消本次语音"
                !voice.error.isNullOrBlank() -> voice.error
                voice.interimText.isNotBlank() -> voice.interimText
                voice.committing -> "正在整理最后一字…"
                else -> "正在听你对 $targetBotName 说…"
            }
            Text(
                text = caption,
                fontSize = 13.5.sp,
                fontWeight = if (voice.interimText.isNotBlank()) FontWeight.Medium else FontWeight.Normal,
                color = if (voice.cancelling) Color.White else palette.ink,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Frosted Quick Command Sheet — lets the user pick any Bot and send a quick task by typing or native voice.
 */
@Composable
private fun QuickCommandOverlay(
    bots: List<PhoneBotItem>,
    selectedBotId: String,
    draft: String,
    busy: Boolean,
    voice: VoiceDictationState,
    palette: ThemeChromePalette,
    onSelectBot: (String) -> Unit,
    onDraftChange: (String) -> Unit,
    onHasMicPermission: () -> Boolean,
    onRequestMicPermission: () -> Unit,
    onStartVoiceHold: () -> Unit,
    onFinishVoiceHoldToDraft: (Boolean) -> Unit,
    onSend: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val quickPrompts = remember {
        listOf(
            "帮我总结今天的重要消息",
            "打开美团看看附近咖啡优惠",
            "查一下我今天的日程安排",
            "帮我打个电话确认一下快递",
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable { onDismiss() },
    ) {
        Surface(
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = palette.sheetBg,
            border = BorderStroke(1.dp, palette.pillBorder),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .clickable(enabled = false) {},
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "派发任务",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.ink,
                    )
                    Text(
                        text = "收起",
                        fontSize = 12.5.sp,
                        color = palette.inkMuted,
                        modifier = Modifier.clickable { onDismiss() },
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    bots.forEach { bot ->
                        val look = remember(bot.id, bot.rawColor, bot.isMain, palette.isLight) {
                            BotAvatarShapes.resolveBotLook(bot.rawColor, bot.id, bot.isMain, darkSurface = !palette.isLight)
                        }
                        val selected = bot.id == selectedBotId
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (selected) look.bodyColor else palette.sheetCard,
                            border = BorderStroke(
                                1.dp,
                                if (selected) look.bodyColor else palette.pillBorder,
                            ),
                            modifier = Modifier.clickable { onSelectBot(bot.id) },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) look.eyeColor else look.bodyColor),
                                )
                                Text(
                                    text = bot.name,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) look.eyeColor else palette.ink,
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    quickPrompts.forEach { chip ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = palette.sheetCard,
                            border = BorderStroke(1.dp, palette.pillBorder),
                            modifier = Modifier.clickable { onSend(chip) },
                        ) {
                            Text(
                                text = chip,
                                fontSize = 12.sp,
                                color = palette.inkMuted,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = palette.sheetCard,
                    border = BorderStroke(1.dp, palette.pillBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            val liveDisplay = if (voice.active && voice.interimText.isNotBlank()) {
                                if (draft.isBlank()) voice.interimText else "$draft ${voice.interimText}"
                            } else {
                                draft
                            }
                            if (liveDisplay.isEmpty()) {
                                Text(
                                    text = if (voice.active) "正在听你说话…" else "告诉它要办什么事…",
                                    fontSize = 14.sp,
                                    color = palette.inkMuted,
                                )
                            }
                            BasicTextField(
                                value = liveDisplay,
                                onValueChange = { if (!voice.active) onDraftChange(it) },
                                textStyle = TextStyle(
                                    color = palette.ink,
                                    fontSize = 14.sp,
                                ),
                                cursorBrush = SolidColor(MosenBlue),
                                maxLines = 3,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(
                                    onSend = {
                                        if (draft.isNotBlank() && !busy) onSend(draft)
                                    },
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (voice.active) MosenBlue else palette.pillBg,
                            modifier = Modifier.pointerInput(selectedBotId) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    if (!onHasMicPermission()) {
                                        onRequestMicPermission()
                                        return@awaitEachGesture
                                    }
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onStartVoiceHold()
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id }
                                            ?: ev.changes.firstOrNull()
                                        if (ch == null || !ch.pressed) break
                                    }
                                    onFinishVoiceHoldToDraft(false)
                                }
                            },
                        ) {
                            Text(
                                text = if (voice.active) "松手" else "按住说",
                                fontSize = 12.sp,
                                color = if (voice.active) Color.White else palette.ink,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            )
                        }

                        val canSend = draft.isNotBlank() && !busy
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (canSend) MosenBlue else palette.pillBg,
                            modifier = Modifier.clickable(enabled = canSend) { onSend(draft) },
                        ) {
                            Text(
                                text = if (busy) "…" else "发送",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (canSend) Color.White else palette.inkMuted,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Swipe-Up Control Hub Sheet:
 * - Tab 0: 3-skin selector (Cobalt / Obsidian / Ceramic), 4-layout selector (Auto / 1x1 / 2x2 / 3x3),
 *          Custom Grid Bot pinning, and Multi-Bot Showcase Preview toggle
 * - Tab 1: Installed Apps drawer (tap to open, long-press to run in Virtual Display)
 * - Tab 2: Live Activity feed + quick shortcuts to Standby / Settings / Wizard
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ControlHubOverlay(
    ui: TerminalUiState,
    bots: List<PhoneBotItem>,
    snapshot: OnboardingSnapshot,
    activeTab: HubTab,
    palette: ThemeChromePalette,
    isSquare: Boolean,
    onSelectTab: (HubTab) -> Unit,
    onSelectTheme: (FaceSurfaceTheme) -> Unit,
    onSelectGridMode: (LauncherGridMode) -> Unit,
    onFocusBot: (String) -> Unit,
    onTogglePinBot: (String) -> Unit,
    onToggleDemoSquad: (Boolean) -> Unit,
    onOpenStandbyClock: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenWizard: () -> Unit,
    onRefresh: () -> Unit,
    onLaunchAppInVirtualDisplay: (packageName: String, label: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var apps by remember { mutableStateOf<List<LauncherAppEntry>>(emptyList()) }
    var icons by remember { mutableStateOf<Map<String, ImageBitmap>>(emptyMap()) }

    LaunchedEffect(activeTab) {
        if (activeTab == HubTab.APPS && apps.isEmpty()) {
            val loaded = InstalledAppsRepository.loadApps(context)
            apps = loaded
            val loadedIcons = mutableMapOf<String, ImageBitmap>()
            for (entry in loaded.take(40)) {
                InstalledAppsRepository.loadIcon(context, entry.packageName)?.let { bmp ->
                    loadedIcons[entry.packageName] = bmp
                }
            }
            icons = loadedIcons
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.48f))
            .clickable { onDismiss() },
    ) {
        Surface(
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = palette.sheetBg,
            border = BorderStroke(1.dp, palette.pillBorder),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(if (isSquare) 0.86f else 0.76f)
                .navigationBarsPadding()
                .clickable(enabled = false) {},
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
            ) {
                // Drag handle
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(38.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(palette.ink.copy(alpha = 0.22f))
                        .clickable { onDismiss() },
                )
                Spacer(Modifier.height(12.dp))

                // Minimal 3-segment header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        HubTab.entries.forEach { tab ->
                            val selected = tab == activeTab
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (selected) {
                                    if (palette.isLight) Color(0xFF0C0F16) else Color.White
                                } else {
                                    palette.sheetCard
                                },
                                border = BorderStroke(1.dp, if (selected) Color.Transparent else palette.pillBorder),
                                modifier = Modifier.clickable { onSelectTab(tab) },
                            ) {
                                Text(
                                    text = tab.label,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) {
                                        if (palette.isLight) Color.White else Color(0xFF0C0F16)
                                    } else {
                                        palette.inkMuted
                                    },
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }

                    Text(
                        text = "设置",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.inkMuted,
                        modifier = Modifier
                            .clickable { onOpenSettings() }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }

                Spacer(Modifier.height(14.dp))

                when (activeTab) {
                    HubTab.LOOK -> {
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(bottom = 12.dp),
                        ) {
                            // 3 Skins Switcher
                            item {
                                Text(
                                    text = "脸部皮肤",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.inkMuted,
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    FaceSurfaceTheme.entries.forEach { t ->
                                        val selected = ui.faceTheme == t
                                        val previewBg = when (t) {
                                            FaceSurfaceTheme.COBALT -> Color(0xFF0D6EFD)
                                            FaceSurfaceTheme.OBSIDIAN -> Color.Black
                                            FaceSurfaceTheme.CERAMIC -> Color(0xFFF3F2EC)
                                        }
                                        val previewEye = if (t == FaceSurfaceTheme.CERAMIC) Color(0xFF0C0F16) else Color.White
                                        Surface(
                                            shape = RoundedCornerShape(16.dp),
                                            color = palette.sheetCard,
                                            border = BorderStroke(
                                                width = if (selected) 2.dp else 1.dp,
                                                color = if (selected) MosenBlue else palette.pillBorder,
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable { onSelectTheme(t) },
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(10.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                // Mini face swatch with crisp two eyes
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(40.dp)
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(previewBg)
                                                        .border(0.8.dp, palette.pillBorder, RoundedCornerShape(10.dp)),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                                        Box(
                                                            modifier = Modifier
                                                                .width(12.dp)
                                                                .height(9.dp)
                                                                .clip(RoundedCornerShape(3.dp))
                                                                .background(previewEye),
                                                        )
                                                        Box(
                                                            modifier = Modifier
                                                                .width(11.dp)
                                                                .height(8.5.dp)
                                                                .clip(RoundedCornerShape(3.dp))
                                                                .background(previewEye),
                                                        )
                                                    }
                                                }
                                                Text(
                                                    text = t.label,
                                                    fontSize = 11.5.sp,
                                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                    color = palette.ink,
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // 4 Layout Modes Switcher
                            item {
                                Text(
                                    text = "多 Bot 宫格布局",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.inkMuted,
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    LauncherGridMode.entries.forEach { m ->
                                        val selected = ui.gridMode == m
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = if (selected) MosenBlue else palette.sheetCard,
                                            border = BorderStroke(
                                                1.dp,
                                                if (selected) MosenBlue else palette.pillBorder,
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable { onSelectGridMode(m) },
                                        ) {
                                            Text(
                                                text = m.label,
                                                fontSize = 12.sp,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (selected) Color.White else palette.ink,
                                                textAlign = TextAlign.Center,
                                                modifier = Modifier.padding(vertical = 10.dp),
                                            )
                                        }
                                    }
                                }
                            }

                            // Interactive Multi-Bot Showcase toggle
                            item {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = palette.sheetCard,
                                    border = BorderStroke(1.dp, palette.pillBorder),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "预览 9 个 Bot 协同忙态",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = palette.ink,
                                            )
                                            Text(
                                                text = "体验不同造型与颜色在四/九宫格同屏干活",
                                                fontSize = 11.sp,
                                                color = palette.inkMuted,
                                            )
                                        }
                                        Switch(
                                            checked = ui.demoSquadActive,
                                            onCheckedChange = onToggleDemoSquad,
                                            colors = SwitchDefaults.colors(checkedTrackColor = MosenBlue),
                                        )
                                    }
                                }
                            }

                            // Customizable Bot Roster (Pin to Grid / Tap to Focus)
                            item {
                                Text(
                                    text = "自定义宫格 Bot（点按聚焦 · 置顶排前）",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.inkMuted,
                                )
                            }
                            items(bots, key = { it.id }) { bot ->
                                val look = remember(bot.id, bot.rawColor, bot.isMain, palette.isLight) {
                                    BotAvatarShapes.resolveBotLook(bot.rawColor, bot.id, bot.isMain, darkSurface = !palette.isLight)
                                }
                                val isPinned = ui.pinnedBotIds.contains(bot.id)
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = palette.sheetCard,
                                    border = BorderStroke(1.dp, palette.pillBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onFocusBot(bot.id) },
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        BotSilhouetteFace(
                                            look = look,
                                            mode = MosenFaceEngine.mapBotStatusToMode(bot.status),
                                            animate = false,
                                            darkBackdrop = !palette.isLight,
                                            modifier = Modifier.size(38.dp),
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = bot.name,
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = palette.ink,
                                            )
                                            Text(
                                                text = bot.taskSummary.ifBlank { bot.preview.ifBlank { "待命" } },
                                                fontSize = 11.5.sp,
                                                color = palette.inkMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = if (isPinned) MosenBlue.copy(alpha = 0.16f) else palette.pillBg,
                                            modifier = Modifier.clickable { onTogglePinBot(bot.id) },
                                        ) {
                                            Text(
                                                text = if (isPinned) "已置顶" else "置顶",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = if (isPinned) MosenBlue else palette.inkMuted,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                            )
                                        }
                                    }
                                }
                            }

                            // Quick hardware utility strip
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = onOpenStandbyClock,
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.dp, palette.pillBorder),
                                    ) {
                                        Text("息屏纯黑脸", color = palette.ink, fontSize = 12.5.sp)
                                    }
                                    val (done, total) = OnboardingStateMachine.readinessScore(snapshot)
                                    OutlinedButton(
                                        onClick = if (done < total) onOpenWizard else onRefresh,
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.dp, palette.pillBorder),
                                    ) {
                                        Text(
                                            text = if (done < total) "完成引导 ($done/$total)" else "刷新状态",
                                            color = palette.ink,
                                            fontSize = 12.5.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HubTab.APPS -> {
                        Text(
                            text = "点按正常打开 · 长按交给 Mosen 在后台虚拟屏运行",
                            fontSize = 11.5.sp,
                            color = palette.inkMuted,
                        )
                        Spacer(Modifier.height(10.dp))
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(if (isSquare) 4 else 5),
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(apps, key = { it.packageName }) { app ->
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .combinedClickable(
                                            onClick = {
                                                val launch = context.packageManager.getLaunchIntentForPackage(app.packageName)
                                                if (launch != null) {
                                                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    runCatching { context.startActivity(launch) }
                                                }
                                            },
                                            onLongClick = {
                                                onLaunchAppInVirtualDisplay(app.packageName, app.label)
                                            },
                                        )
                                        .padding(vertical = 4.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(46.dp)
                                            .clip(RoundedCornerShape(13.dp))
                                            .background(palette.sheetCard),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        val bmp = icons[app.packageName]
                                        if (bmp != null) {
                                            Image(
                                                bitmap = bmp,
                                                contentDescription = app.label,
                                                modifier = Modifier.size(34.dp),
                                            )
                                        } else {
                                            Text(
                                                text = app.label.take(1),
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = palette.ink,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = app.label,
                                        fontSize = 10.5.sp,
                                        color = palette.ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    HubTab.ACTIVITY -> {
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (ui.recentActivities.isEmpty()) {
                                item {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 36.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "还没有任务动态，点底部输入框派一条试试",
                                            fontSize = 12.5.sp,
                                            color = palette.inkMuted,
                                        )
                                    }
                                }
                            } else {
                                val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
                                items(ui.recentActivities, key = { it.id }) { item ->
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = palette.sheetCard,
                                        border = BorderStroke(1.dp, palette.pillBorder),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 13.dp, vertical = 10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = item.title,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = palette.ink,
                                                )
                                                Text(
                                                    text = item.detail,
                                                    fontSize = 11.5.sp,
                                                    color = palette.inkMuted,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            Text(
                                                text = fmt.format(Date(item.timestampMs)),
                                                fontSize = 11.sp,
                                                fontFamily = FontFamily.Monospace,
                                                color = palette.inkMuted,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Pure-black OLED living standby overlay with luminous frameless Mosen eyes & gentle pixel drift.
 */
@Composable
fun LivingOledStandbyOverlay(
    ui: TerminalUiState,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.statusBars())
        onDispose {
            controller?.show(WindowInsetsCompat.Type.statusBars())
        }
    }

    var phase by remember { mutableDoubleStateOf(0.0) }
    var timeText by remember { mutableStateOf(formatNowClock()) }

    LaunchedEffect(Unit) {
        while (true) {
            phase += 0.12
            timeText = formatNowClock()
            delay(4_000L)
        }
    }

    val driftX = (cos(phase) * 14.0).toFloat()
    val driftY = (sin(phase * 0.7) * 12.0).toFloat()
    val busyCount = ui.bots.count { it.isBusy }
    val standbyMode = when {
        ui.shellState.virtualDisplayActive -> FaceMode.TOOL
        busyCount > 0 -> FaceMode.THINKING
        else -> FaceMode.SLEEPY
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable { onExit() },
    ) {
        FullScreenMosenFace(
            theme = FaceSurfaceTheme.OBSIDIAN,
            mode = standbyMode,
            faceScale = 0.92f,
            verticalBias = 0.44f,
            interactive = false,
            enableTiltSensor = false,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = driftX
                    translationY = driftY
                },
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 34.dp)
                .graphicsLayer {
                    translationX = driftX * 0.5f
                    translationY = driftY * 0.5f
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = timeText,
                fontSize = 24.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Light,
                letterSpacing = 2.sp,
                color = Color.White.copy(alpha = 0.65f),
            )
            val statusText = when {
                ui.shellState.virtualDisplayActive ->
                    ui.shellState.virtualDisplayAppLabel ?: "后台虚拟屏运行中"
                busyCount > 0 -> "$busyCount 个 Bot 正在干活"
                else -> ""
            }
            if (statusText.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = statusText,
                    fontSize = 11.5.sp,
                    color = Color.White.copy(alpha = 0.42f),
                )
            }
        }
    }
}

private fun statusLabelZh(status: String, vdActive: Boolean): String {
    if (vdActive) return "虚拟屏操作中"
    return when (status.lowercase()) {
        "queued", "waiting" -> "排队中"
        "thinking", "running", "starting" -> "思考中"
        "streaming" -> "输出中"
        "tool", "working", "executing" -> "干活中"
        "waiting_approval", "waiting_input" -> "等你确认"
        "ringing" -> "通话中"
        "delighted", "success", "completed" -> "已完成"
        "error", "failed" -> "遇到问题"
        else -> "待命"
    }
}

private fun formatNowClock(): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

private fun isLateNightHour(): Boolean {
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    return hour >= 23 || hour < 6
}
