package com.mosen.phone

import android.Manifest
import android.annotation.SuppressLint
import android.app.role.RoleManager
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import com.mosen.phone.setup.AssistedSetupCoordinator
import com.mosen.phone.setup.DeveloperSettings

class MainActivity : ComponentActivity() {
    private lateinit var engine: PhoneTerminalEngine

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        engine.refreshTelemetry()
    }

    private val roleLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        engine.refreshTelemetry()
    }

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) {
            Toast.makeText(this, "请允许麦克风权限后再按住说话", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Edge-to-edge full-screen glass so Mosen's face spans behind status & navigation bars
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }

        engine = PhoneTerminalEngine.get(this)
        if (engine.prefs.isPaired()) {
            PhoneTerminalService.start(this)
            engine.ensureConnected()
        } else {
            engine.startPairing()
        }

        val initialScreenPreview = intent?.getStringExtra(EXTRA_PREVIEW_SCREEN)

        setContent {
            val ui by engine.state.collectAsState()
            // Power-smart screen wake: hold FLAG_KEEP_SCREEN_ON ONLY during active calls or active auto-setup,
            // never blindly 24/7 on a compact square phone.
            val keepScreenOn = ui.activeCall != null || ui.assistState.active
            LaunchedEffect(keepScreenOn) {
                if (keepScreenOn) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            MosenTerminalScreen(
                engine = engine,
                initialPreviewMode = initialScreenPreview,
                onRequestPermissions = { requestCorePermissions() },
                onRequestDefaultDialer = { requestDefaultDialerRole() },
                onRequestBatteryUnrestricted = { requestIgnoreBatteryOptimizations() },
                onToggleLauncherMode = { enabled -> toggleLauncherMode(enabled) },
                onOpenSystemDialerSettings = { openAppDetailsSettings() },
                onOpenWifiSettings = { openFirstAvailable(DeveloperSettings.wifiPage()) },
                onOpenAccessibilitySettings = {
                    runCatching { startActivity(DeveloperSettings.accessibilitySettings()) }
                        .onFailure { openAppDetailsSettings() }
                },
                onOpenDreamSettings = { openDreamSettings() },
                onStartAutoConfigure = { AssistedSetupCoordinator.startAutoSetup(this) },
                onOpenWirelessManual = { AssistedSetupCoordinator.openWirelessSettingsForManualPairing(this) },
                onRequestMicPermission = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
            )
        }
    }

    override fun onResume() {
        super.onResume()
        engine.refreshTelemetry()
        engine.setForegroundActive(true)
        if (engine.prefs.isPaired()) {
            PhoneTerminalService.start(this)
            engine.ensureConnected()
        } else {
            engine.ensurePairingActive()
        }
    }

    override fun onPause() {
        engine.setForegroundActive(false)
        super.onPause()
    }

    private fun requestCorePermissions() {
        val perms = buildList {
            add(Manifest.permission.CALL_PHONE)
            add(Manifest.permission.ANSWER_PHONE_CALLS)
            add(Manifest.permission.READ_PHONE_STATE)
            add(Manifest.permission.READ_CONTACTS)
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    private fun requestDefaultDialerRole() {
        val roleManager = getSystemService(RoleManager::class.java)
        if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_DIALER)) {
            if (!roleManager.isRoleHeld(RoleManager.ROLE_DIALER)) {
                roleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER))
                return
            }
        }
        openDefaultAppsSettings()
    }

    private fun toggleLauncherMode(enabled: Boolean) {
        engine.setLauncherModeEnabled(enabled)
        if (enabled) {
            val roleManager = getSystemService(RoleManager::class.java)
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_HOME)) {
                roleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_HOME))
                return
            }
            openDefaultAppsSettings()
        } else {
            openDefaultAppsSettings()
        }
    }

    @SuppressLint("BatteryLife")
    private fun requestIgnoreBatteryOptimizations() {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (_: Throwable) {
            openAppDetailsSettings()
        }
    }

    private fun openDefaultAppsSettings() {
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
        } catch (_: Throwable) {
            openAppDetailsSettings()
        }
    }

    private fun openDreamSettings() {
        val candidates = listOf(
            Intent(Settings.ACTION_DREAM_SETTINGS),
            Intent(Settings.ACTION_DISPLAY_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        openFirstAvailable(candidates)
    }

    private fun openAppDetailsSettings() {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
            }
            startActivity(intent)
        } catch (_: Throwable) {
            // ignore
        }
    }

    private fun openFirstAvailable(intents: List<Intent>) {
        for (intent in intents) {
            if (runCatching { startActivity(intent) }.isSuccess) return
        }
    }

    companion object {
        const val EXTRA_PREVIEW_SCREEN = "mosen_preview_screen"
    }
}
