package com.mosen.phone

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mosen.phone.setup.AssistedSetupCoordinator
import com.mosen.phone.setup.BuiltinShellController
import com.mosen.phone.setup.OnboardingGuideStep
import com.mosen.phone.setup.OnboardingStepId
import com.mosen.phone.setup.WirelessSetupPhase
import kotlinx.coroutines.launch

/**
 * Foolproof, zero-jargon 4-step guided onboarding wizard designed for non-technical users.
 * Adapts automatically to both 1:1 compact square Android phones and standard tall phones.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OnboardingWizardScreen(
    ui: TerminalUiState,
    step: OnboardingGuideStep,
    onUpdateServerUrl: (String) -> Unit,
    onRefreshAccountPairing: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenAppInfoForRestricted: () -> Unit,
    onStartAutoConfigure: () -> Unit,
    onOpenWirelessManual: () -> Unit,
    onRequestDefaultDialer: () -> Unit,
    onRequestDefaultLauncher: () -> Unit,
    onSkipWizard: () -> Unit,
    onFinishWizard: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showRestrictedHelp by remember { mutableStateOf(false) }
    var showManualCodeDialog by remember { mutableStateOf(false) }
    var showServerDialog by remember { mutableStateOf(false) }
    var draftServerUrl by remember(ui.serverUrl) { mutableStateOf(ui.serverUrl) }

    val wireless = ui.wirelessState
    val assist = ui.assistState
    val busy = assist.active ||
        wireless.phase == WirelessSetupPhase.Pairing ||
        wireless.phase == WirelessSetupPhase.Connecting ||
        wireless.phase == WirelessSetupPhase.StartingHelper

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        val isSquare = maxHeight <= 520.dp || (maxWidth.value / maxHeight.value.coerceAtLeast(1f)) in 0.72f..1.4f
        val hPad = if (isSquare) 16.dp else 24.dp
        val vPad = if (isSquare) 6.dp else 18.dp
        val avatarSize = if (isSquare) 68.dp else 124.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = hPad, vertical = vPad),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top bar: minimal step dots + skip/close affordance
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Mosen",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = InkPrimary,
                    modifier = Modifier.combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                        onLongClick = {
                            if (step.id == OnboardingStepId.PairAccount) {
                                draftServerUrl = ui.serverUrl
                                showServerDialog = true
                            }
                        },
                    ),
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(step.totalSteps) { idx ->
                        val active = idx + 1 == step.stepIndex
                        val done = idx + 1 < step.stepIndex
                        Box(
                            modifier = Modifier
                                .height(6.dp)
                                .width(if (active) 20.dp else 6.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        active -> MosenBlueGlow
                                        done -> AccentOnline
                                        else -> CardBorder
                                    },
                                ),
                        )
                    }
                }

                if (step.canSkip || step.id == OnboardingStepId.AllReady) {
                    TextButton(
                        onClick = if (step.id == OnboardingStepId.AllReady) onFinishWizard else onSkipWizard,
                    ) {
                        Text(
                            text = if (step.id == OnboardingStepId.AllReady) "完成" else "稍后",
                            color = InkMuted,
                            fontSize = 13.sp,
                        )
                    }
                } else {
                    Spacer(Modifier.width(48.dp))
                }
            }

            // Center stage: scrollable safely on tiny square screens
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                if (step.id == OnboardingStepId.PairAccount) {
                    AccountPairingBody(
                        ui = ui,
                        isSquare = isSquare,
                        context = context,
                    )
                } else {
                    MosenLivingAvatar(
                        mood = when {
                            busy -> "thinking"
                            step.id == OnboardingStepId.AllReady -> "idle"
                            else -> "idle"
                        },
                        rmsLevel = 0f,
                        size = avatarSize,
                    )
                    Spacer(Modifier.height(if (isSquare) 2.dp else 10.dp))
                    Text(
                        text = step.title,
                        fontSize = if (isSquare) 17.sp else 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = InkPrimary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(if (isSquare) 4.dp else 6.dp))
                    Text(
                        text = step.subtitle,
                        fontSize = if (isSquare) 12.sp else 14.sp,
                        color = InkMuted,
                        textAlign = TextAlign.Center,
                        lineHeight = if (isSquare) 17.sp else 21.sp,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )

                    // Live status feedback during auto-configuration or wireless pairing
                    val statusMsg = assist.statusText ?: wireless.message
                    val errorMsg = assist.lastError ?: wireless.errorDetail
                    if (busy && !statusMsg.isNullOrBlank()) {
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = CardGlass,
                            border = BorderStroke(1.dp, MosenBlueGlow.copy(alpha = 0.45f)),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CircularProgressIndicator(
                                    color = MosenBlueGlow,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(statusMsg, fontSize = 12.5.sp, color = InkPrimary)
                            }
                        }
                    } else if (!errorMsg.isNullOrBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = errorMsg,
                            fontSize = 12.5.sp,
                            color = AccentWarn,
                            textAlign = TextAlign.Center,
                            lineHeight = 18.sp,
                        )
                    }

                    // Contextual single-tap help link ONLY on the Accessibility step (Android 13+ Restricted Settings)
                    if (step.id == OnboardingStepId.EnableAccessibility) {
                        Spacer(Modifier.height(if (isSquare) 4.dp else 8.dp))
                        Text(
                            text = "开关是灰色的点不动？点这里 2 步放行 ›",
                            fontSize = if (isSquare) 12.sp else 12.5.sp,
                            color = MosenBlueSoft,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showRestrictedHelp = true }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            // Bottom primary action area: strictly ONE filled Mosen Blue primary button
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(if (isSquare) 6.dp else 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Button(
                    onClick = {
                        when (step.id) {
                            OnboardingStepId.PairAccount -> onRefreshAccountPairing()
                            OnboardingStepId.ConnectWifi -> onOpenWifiSettings()
                            OnboardingStepId.EnableAccessibility -> onOpenAccessibilitySettings()
                            OnboardingStepId.AutoConfigureSystem -> onStartAutoConfigure()
                            OnboardingStepId.SetDefaultDialer -> onRequestDefaultDialer()
                            OnboardingStepId.SetDefaultLauncher -> onRequestDefaultLauncher()
                            OnboardingStepId.AllReady -> onFinishWizard()
                        }
                    },
                    enabled = !busy && !(step.id == OnboardingStepId.PairAccount && ui.pairingBusy),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MosenBlue,
                        contentColor = InkPrimary,
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (isSquare) 46.dp else 52.dp),
                ) {
                    Text(
                        text = if (busy) "正在自动配置…" else step.primaryActionLabel,
                        fontSize = if (isSquare) 14.5.sp else 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                if (step.secondaryActionLabel != null && !busy) {
                    TextButton(
                        onClick = {
                            when (step.id) {
                                OnboardingStepId.EnableAccessibility,
                                OnboardingStepId.AutoConfigureSystem,
                                -> showManualCodeDialog = true
                                else -> onSkipWizard()
                            }
                        },
                        modifier = Modifier.height(34.dp),
                    ) {
                        Text(
                            text = step.secondaryActionLabel,
                            color = InkMuted,
                            fontSize = 13.sp,
                        )
                    }
                }
            }
        }
    }

    // Android 13+ Restricted Settings unblock helper modal
    if (showRestrictedHelp) {
        AlertDialog(
            onDismissRequest = { showRestrictedHelp = false },
            containerColor = CardSurface,
            titleContentColor = InkPrimary,
            textContentColor = InkMuted,
            title = { Text("解除安卓「受限制的设置」", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "直接安装的 App 首次开无障碍时，系统会先保护性变灰。只需 2 步放行：",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    )
                    Text(
                        text = "1. 点下方「打开应用信息」\n2. 点右上角「⋮」→ 选「允许受限制的设置」并验证解锁\n3. 返回后再打开「Mosen 引导协助」即可",
                        fontSize = 13.sp,
                        color = InkPrimary,
                        lineHeight = 20.sp,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRestrictedHelp = false
                        onOpenAppInfoForRestricted()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MosenBlue, contentColor = InkPrimary),
                ) {
                    Text("打开应用信息")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRestrictedHelp = false }) {
                    Text("知道了", color = InkMuted)
                }
            },
        )
    }

    // Manual 6-digit Wireless Debugging pairing fallback dialog (zero PC needed!)
    if (showManualCodeDialog) {
        var manualCode by remember { mutableStateOf("") }
        var manualSubmitting by remember { mutableStateOf(false) }
        var manualError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { if (!manualSubmitting) showManualCodeDialog = false },
            containerColor = CardSurface,
            titleContentColor = InkPrimary,
            textContentColor = InkMuted,
            title = { Text("手动填入 6 位配对码", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "1. 点「去无线调试」并打开「使用配对码配对设备」\n2. 下拉通知栏直接填码，或切回这里输入 6 位数字：",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    )
                    OutlinedTextField(
                        value = manualCode,
                        onValueChange = { manualCode = it.filter { c -> c.isDigit() }.take(6) },
                        placeholder = { Text("输入 6 位数字配对码", color = InkMuted) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MosenBlueGlow,
                            unfocusedBorderColor = CardBorder,
                            focusedTextColor = InkPrimary,
                            unfocusedTextColor = InkPrimary,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!manualError.isNullOrBlank()) {
                        Text(manualError!!, fontSize = 12.sp, color = AccentWarn)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = manualCode.length == 6 && !manualSubmitting,
                    onClick = {
                        manualSubmitting = true
                        manualError = null
                        scope.launch {
                            val ok = BuiltinShellController.get(context).pairAndLaunch(manualCode)
                            manualSubmitting = false
                            if (ok) {
                                showManualCodeDialog = false
                            } else {
                                manualError = BuiltinShellController.get(context).state.value.errorDetail ?: "配对未成功"
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MosenBlue, contentColor = InkPrimary),
                ) {
                    Text(if (manualSubmitting) "配对中…" else "立即配对")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            onOpenWirelessManual()
                        },
                    ) {
                        Text("去无线调试", color = MosenBlueSoft)
                    }
                    TextButton(onClick = { showManualCodeDialog = false }) {
                        Text("取消", color = InkMuted)
                    }
                }
            },
        )
    }

    if (showServerDialog) {
        AlertDialog(
            onDismissRequest = { showServerDialog = false },
            containerColor = CardSurface,
            titleContentColor = InkPrimary,
            textContentColor = InkMuted,
            title = { Text("自定义服务器（自建用户）", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = draftServerUrl,
                    onValueChange = { draftServerUrl = it },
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
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateServerUrl(draftServerUrl)
                        showServerDialog = false
                        onRefreshAccountPairing()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MosenBlue, contentColor = InkPrimary),
                ) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { showServerDialog = false }) {
                    Text("取消", color = InkMuted)
                }
            },
        )
    }
}

@Composable
private fun AccountPairingBody(
    ui: TerminalUiState,
    isSquare: Boolean,
    context: Context,
) {
    val code = ui.pairingCode
    val qrUrl = ui.pairingQrUrl

    if (isSquare) {
        // Square-screen horizontal split: QR on the left, Mosen + 6-digit code on the right (zero scrolling!)
        Text(
            text = "用主力手机扫码绑定",
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = InkPrimary,
        )
        Spacer(Modifier.height(10.dp))
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = CardSurface,
            border = BorderStroke(1.dp, CardBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (code != null && qrUrl != null) {
                    QrCodeBox(payload = qrUrl, modifier = Modifier.size(126.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("或在 Mosen 输入", fontSize = 11.5.sp, color = InkMuted)
                        val formatted = if (code.length == 6) "${code.substring(0, 3)} ${code.substring(3)}" else code
                        Text(
                            text = formatted,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 3.sp,
                            color = InkPrimary,
                            modifier = Modifier.clickable {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("Mosen Pairing Code", code))
                                Toast.makeText(context, "已复制配对码", Toast.LENGTH_SHORT).show()
                            },
                        )
                        Text("设置 → Bot的电话", fontSize = 11.sp, color = InkMuted)
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (ui.pairingBusy) {
                            CircularProgressIndicator(color = MosenBlueGlow, strokeWidth = 2.5.dp)
                        } else {
                            Text(ui.pairingError ?: "点下方刷新配对码", fontSize = 13.sp, color = InkMuted)
                        }
                    }
                }
            }
        }
    } else {
        MosenLivingAvatar(
            mood = if (code != null) "idle" else "offline",
            rmsLevel = 0f,
            size = 92.dp,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "连接你的 Mosen 账号",
            fontSize = 21.sp,
            fontWeight = FontWeight.SemiBold,
            color = InkPrimary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "打开主力手机 Mosen「设置 → Bot的电话」扫码",
            fontSize = 13.sp,
            color = InkMuted,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = CardSurface,
            border = BorderStroke(1.dp, CardBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(vertical = 20.dp, horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (code != null && qrUrl != null) {
                    QrCodeBox(payload = qrUrl, modifier = Modifier.size(176.dp))
                    Spacer(Modifier.height(14.dp))
                    val formatted = if (code.length == 6) "${code.substring(0, 3)} ${code.substring(3)}" else code
                    Text(
                        text = formatted,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 5.sp,
                        color = InkPrimary,
                        modifier = Modifier.clickable {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("Mosen Pairing Code", code))
                            Toast.makeText(context, "已复制配对码", Toast.LENGTH_SHORT).show()
                        },
                    )
                } else if (ui.pairingBusy) {
                    Spacer(Modifier.height(20.dp))
                    CircularProgressIndicator(color = MosenBlueGlow, strokeWidth = 3.dp)
                    Spacer(Modifier.height(12.dp))
                    Text("正在生成配对二维码…", fontSize = 13.sp, color = InkMuted)
                    Spacer(Modifier.height(20.dp))
                } else {
                    Text(
                        text = ui.pairingError ?: "暂时无法连接云端，请点击刷新",
                        fontSize = 13.sp,
                        color = AccentWarn,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 18.dp),
                    )
                }
            }
        }
    }
}
