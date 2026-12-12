package com.mosen.phone.setup

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.mosen.phone.MainActivity
import com.mosen.phone.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Fallback notification with an inline RemoteInput reply field so even on exotic ROMs where
 * Accessibility cannot read the 6-digit Wireless Debugging dialog, the user can type the 6 digits
 * directly from the notification shade without ever leaving System Settings.
 */
object PairingNotificationHelper {
    private const val CHANNEL_ID = "mosen_wireless_pairing"
    private const val NOTIFICATION_ID = 1091
    const val ACTION_SUBMIT_CODE = "com.mosen.phone.action.SUBMIT_PAIRING_CODE"
    const val KEY_PAIRING_CODE = "pairing_code"

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Mosen 手机配对引导",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "在系统配对弹窗上方直接输入 6 位配对码，无需切换界面"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    fun showInputPrompt(context: Context, portFound: Int?) {
        ensureChannel(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val remoteInput = RemoteInput.Builder(KEY_PAIRING_CODE)
            .setLabel("输入屏幕上的 6 位配对码")
            .build()
        val replyIntent = Intent(context, PairingReplyReceiver::class.java).apply {
            action = ACTION_SUBMIT_CODE
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val replyPending = PendingIntent.getBroadcast(context, 0, replyIntent, flags)
        val action = NotificationCompat.Action.Builder(
            R.drawable.ic_launcher_foreground,
            "填入 6 位配对码",
            replyPending,
        ).addRemoteInput(remoteInput).build()

        val title = if (portFound != null) {
            "已找到配对窗口，输入 6 位配对码即可"
        } else {
            "打开「使用配对码配对设备」后填 6 位码"
        }
        val body = if (portFound != null) {
            "点下方按钮直接输入配对码，Mosen 会自动连上并回到桌面"
        } else {
            "在无线调试里点「使用配对码配对设备」，看到 6 位数字后点此输入"
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .addAction(action)
            .build()
        runCatching { nm.notify(NOTIFICATION_ID, notification) }
    }

    fun showStatus(context: Context, title: String, body: String, ongoing: Boolean = false) {
        ensureChannel(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val openIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val openPending = PendingIntent.getActivity(
            context,
            1,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)
            .setContentIntent(openPending)
            .build()
        runCatching { nm.notify(NOTIFICATION_ID, notification) }
    }

    fun cancel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching { nm.cancel(NOTIFICATION_ID) }
    }
}

class PairingReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != PairingNotificationHelper.ACTION_SUBMIT_CODE) return
        val raw = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(PairingNotificationHelper.KEY_PAIRING_CODE)
            ?.toString()
            .orEmpty()
        val digits = raw.filter { it.isDigit() }
        if (digits.length != 6) {
            PairingNotificationHelper.showInputPrompt(context, BuiltinShellController.get(context).state.value.pairingPortFound)
            return
        }
        val pending = goAsync()
        PairingNotificationHelper.showStatus(context, "正在配对 Mosen…", "请保持当前页面 2 秒", ongoing = true)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val controller = BuiltinShellController.get(context)
                val ok = controller.pairAndLaunch(digits)
                if (ok) {
                    PairingNotificationHelper.showStatus(
                        context,
                        "Mosen 准备好了",
                        "静音通话与后台虚拟屏已就绪，点此回到 Mosen",
                        ongoing = false,
                    )
                    runCatching {
                        context.startActivity(
                            Intent(context, MainActivity::class.java).addFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP,
                            ),
                        )
                    }
                } else {
                    val err = controller.state.value.errorDetail ?: "配对未成功，请再试一次"
                    PairingNotificationHelper.showStatus(context, "配对没成功", err, ongoing = false)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
