package com.mosen.phone

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.mosen.phone.face.FaceSurfaceTheme
import com.mosen.phone.face.LauncherGridMode

class TerminalPrefs(private val context: Context) {
    private val prefs = context.getSharedPreferences("mosen_phone_terminal", Context.MODE_PRIVATE)

    val defaultServerUrl: String
        get() = normalizeServerUrl(BuildConfig.DEFAULT_SERVER_URL)
            .ifEmpty { DEFAULT_CLOUD_SERVER_URL }

    var serverUrl: String
        get() {
            val saved = prefs.getString("server_url", null)?.trim().orEmpty()
            return if (saved.isNotEmpty()) saved else defaultServerUrl
        }
        set(value) {
            val normalized = normalizeServerUrl(value)
            if (normalized.isEmpty() || normalized == defaultServerUrl) {
                prefs.edit().remove("server_url").apply()
            } else {
                prefs.edit().putString("server_url", normalized).apply()
            }
        }

    var deviceToken: String?
        get() = prefs.getString("device_token", null)?.takeIf { it.isNotBlank() }
        set(value) {
            prefs.edit().putString("device_token", value).apply()
        }

    var terminalId: String?
        get() = prefs.getString("terminal_id", null)?.takeIf { it.isNotBlank() }
        set(value) {
            prefs.edit().putString("terminal_id", value).apply()
        }

    var terminalName: String
        get() = prefs.getString("terminal_name", null)?.takeIf { it.isNotBlank() }
            ?: DeviceStatusCollector.friendlyModelName()
        set(value) {
            prefs.edit().putString("terminal_name", value.trim()).apply()
        }

    var accountLabel: String?
        get() = prefs.getString("account_label", null)?.takeIf { it.isNotBlank() }
        set(value) {
            prefs.edit().putString("account_label", value).apply()
        }

    var autoAnswerUnknown: Boolean
        get() = prefs.getBoolean("auto_answer_unknown", false)
        set(value) {
            prefs.edit().putBoolean("auto_answer_unknown", value).apply()
        }

    var autoAnswerPrompt: String?
        get() = prefs.getString("auto_answer_prompt", null)?.takeIf { it.isNotBlank() }
        set(value) {
            prefs.edit().putString("auto_answer_prompt", value).apply()
        }

    var defaultSimSlot: Int?
        get() = prefs.getInt("default_sim_slot", 0).takeIf { it == 1 || it == 2 }
        set(value) {
            if (value == 1 || value == 2) {
                prefs.edit().putInt("default_sim_slot", value).apply()
            } else {
                prefs.edit().remove("default_sim_slot").apply()
            }
        }

    var faceTheme: FaceSurfaceTheme
        get() = FaceSurfaceTheme.fromId(prefs.getString("face_theme", null))
        set(value) {
            prefs.edit().putString("face_theme", value.id).apply()
        }

    var gridMode: LauncherGridMode
        get() = LauncherGridMode.fromId(prefs.getString("launcher_grid_mode", null))
        set(value) {
            prefs.edit().putString("launcher_grid_mode", value.id).apply()
        }

    var focusedBotId: String?
        get() = prefs.getString("focused_bot_id", null)?.takeIf { it.isNotBlank() }
        set(value) {
            if (value.isNullOrBlank()) {
                prefs.edit().remove("focused_bot_id").apply()
            } else {
                prefs.edit().putString("focused_bot_id", value).apply()
            }
        }

    var pinnedBotIds: List<String>
        get() = prefs.getString("pinned_bot_ids", null)
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
        set(value) {
            val cleaned = value.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(9)
            prefs.edit().putString("pinned_bot_ids", cleaned.joinToString(",")).apply()
        }

    var onboardingDismissed: Boolean
        get() = prefs.getBoolean("onboarding_dismissed", false)
        set(value) {
            prefs.edit().putBoolean("onboarding_dismissed", value).apply()
        }

    fun isPaired(): Boolean = !deviceToken.isNullOrBlank() && !terminalId.isNullOrBlank()

    fun clearPairing() {
        prefs.edit()
            .remove("device_token")
            .remove("terminal_id")
            .remove("account_label")
            .apply()
    }

    fun isLauncherAliasEnabled(): Boolean {
        val component = ComponentName(context, "${context.packageName}.LauncherAlias")
        val state = context.packageManager.getComponentEnabledSetting(component)
        return state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    }

    fun setLauncherAliasEnabled(enabled: Boolean) {
        val component = ComponentName(context, "${context.packageName}.LauncherAlias")
        val targetState = if (enabled) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        context.packageManager.setComponentEnabledSetting(
            component,
            targetState,
            PackageManager.DONT_KILL_APP,
        )
    }

    companion object {
        const val DEFAULT_CLOUD_SERVER_URL = "https://app.hermespet.cc"

        fun normalizeServerUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return ""
            return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                trimmed
            } else {
                "https://$trimmed"
            }
        }
    }
}
