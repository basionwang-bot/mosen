package com.mosen.phone.setup

import android.Manifest
import android.content.Context
import android.os.Build
import android.util.Log
import com.mosen.phone.shell.ShellHelperClient

/**
 * Once the UID 2000 helper attaches, silently grants all required runtime permissions,
 * overlay permission, battery whitelist exemption, and WRITE_SECURE_SETTINGS (for reboot recovery)
 * in a single batched shell call so the user is never bombarded with 10+ system popups.
 */
object SilentPermissionGrantor {
    private const val TAG = "MosenSilentGrant"
    const val WRITE_SECURE_SETTINGS = "android.permission.WRITE_SECURE_SETTINGS"

    data class GrantSummary(
        val attempted: Boolean,
        val grantedCount: Int,
        val writeSecureGranted: Boolean,
    )

    internal fun buildGrantCommands(packageName: String, sdkInt: Int): List<String> {
        val pkg = shellQuote(packageName)
        val perms = buildList {
            add(Manifest.permission.CALL_PHONE)
            add(Manifest.permission.ANSWER_PHONE_CALLS)
            add(Manifest.permission.READ_PHONE_STATE)
            add(Manifest.permission.READ_PHONE_NUMBERS)
            add(Manifest.permission.READ_CONTACTS)
            add(Manifest.permission.RECORD_AUDIO)
            add(WRITE_SECURE_SETTINGS)
            if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        return buildList {
            for (perm in perms) {
                add("pm grant $pkg $perm >/dev/null 2>&1 || true")
            }
            add("appops set $pkg SYSTEM_ALERT_WINDOW allow >/dev/null 2>&1 || true")
            add("appops set $pkg RUN_IN_BACKGROUND allow >/dev/null 2>&1 || true")
            add("appops set $pkg RUN_ANY_IN_BACKGROUND allow >/dev/null 2>&1 || true")
            add("dumpsys deviceidle whitelist +$pkg >/dev/null 2>&1 || true")
        }
    }

    fun grantAllSilently(context: Context): GrantSummary {
        if (!ShellHelperClient.state.value.connected) {
            return GrantSummary(attempted = false, grantedCount = 0, writeSecureGranted = false)
        }
        val app = context.applicationContext
        val commands = buildGrantCommands(app.packageName, Build.VERSION.SDK_INT)
        val script = commands.joinToString("; ")
        val (code, out) = ShellHelperClient.runShellCommand(script)
        val writeSecure = app.checkSelfPermission(WRITE_SECURE_SETTINGS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        Log.i(TAG, "Silent grant batch finished exit=$code writeSecure=$writeSecure out=${out.take(120)}")
        return GrantSummary(
            attempted = true,
            grantedCount = commands.size,
            writeSecureGranted = writeSecure,
        )
    }

    private fun shellQuote(s: String): String = "'${s.replace("'", "'\\''")}'"
}
