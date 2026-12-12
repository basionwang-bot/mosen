package com.mosen.phone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.mosen.phone.setup.BuiltinShellController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Power-smart foreground service keeping Mosen Bot Phone online:
 * - Holds high-performance CPU/Wi-Fi locks ONLY while a call or active task is running
 *   (releasing them in quiet standby to preserve 2–3x battery life on compact square phones).
 * - Uses ConnectivityManager.NetworkCallback to trigger immediate WebSocket reconnects
 *   when transitioning between Wi-Fi and 4G/5G cellular networks.
 */
class PhoneTerminalService : Service() {
    private var cpuWakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        registerNetworkWatcher()
    }

    override fun onDestroy() {
        unregisterNetworkWatcher()
        releaseActiveLocks()
        super.onDestroy()
    }

    private fun registerNetworkWatcher() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                PhoneTerminalEngine.get(applicationContext).ensureConnected()
            }
        }
        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching {
            cm.registerNetworkCallback(req, cb)
            networkCallback = cb
        }
    }

    private fun unregisterNetworkWatcher() {
        val cb = networkCallback ?: return
        networkCallback = null
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        runCatching { cm.unregisterNetworkCallback(cb) }
    }

    private fun acquireActiveLocks() {
        try {
            if (cpuWakeLock == null) {
                val pm = getSystemService(PowerManager::class.java)
                cpuWakeLock = pm?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "mosen:phone_terminal_active",
                )?.apply {
                    setReferenceCounted(false)
                }
            }
            if (cpuWakeLock?.isHeld == false) {
                // Bounded timeout prevents battery leaks if a call ever terminates abnormally.
                cpuWakeLock?.acquire(45 * 60 * 1000L)
            }
        } catch (_: Throwable) {
            // ignore wake lock restrictions
        }
        try {
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(WifiManager::class.java)
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm?.createWifiLock(mode, "mosen:phone_terminal_wifi")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        } catch (_: Throwable) {
            // ignore wifi lock restrictions
        }
    }

    private fun releaseActiveLocks() {
        runCatching {
            if (cpuWakeLock?.isHeld == true) cpuWakeLock?.release()
        }
        cpuWakeLock = null
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
        wifiLock = null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val statusText = intent?.getStringExtra(EXTRA_STATUS) ?: "Mosen 手机在线待命"
        val inCall = intent?.getBooleanExtra(EXTRA_IN_CALL, false) ?: false
        val activeWork = intent?.getBooleanExtra(EXTRA_ACTIVE_WORK, false) ?: false

        if (inCall || activeWork) {
            acquireActiveLocks()
        } else {
            releaseActiveLocks()
        }

        val notification = buildNotification(statusText)
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (inCall) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
        } else {
            0
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && serviceType != 0) {
                startForeground(NOTIFICATION_ID, notification, serviceType)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Throwable) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
            } catch (_: Throwable) {
                // ignore
            }
        }

        PhoneTerminalEngine.get(this).ensureConnected()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Mosen 手机常驻",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "保持与 Mosen 云端在线连接，响应语音电话与后台虚拟屏任务"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(statusText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Mosen Phone")
            .setContentText(statusText)
            .setOngoing(true)
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "mosen_phone_terminal"
        private const val NOTIFICATION_ID = 1042
        private const val EXTRA_STATUS = "status"
        private const val EXTRA_IN_CALL = "in_call"
        private const val EXTRA_ACTIVE_WORK = "active_work"

        fun start(
            context: Context,
            status: String = "Mosen 手机在线待命",
            inCall: Boolean = false,
            activeWork: Boolean = false,
        ) {
            val intent = Intent(context, PhoneTerminalService::class.java).apply {
                putExtra(EXTRA_STATUS, status)
                putExtra(EXTRA_IN_CALL, inCall)
                putExtra(EXTRA_ACTIVE_WORK, activeWork)
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Throwable) {
                // ignore when app is restricted in background
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, PhoneTerminalService::class.java))
        }
    }
}

/**
 * Restores both Mosen's cloud connection AND the UID 2000 shell helper automatically
 * after a device reboot or APK update (when previously paired and WRITE_SECURE_SETTINGS is held).
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext
        val prefs = TerminalPrefs(app)
        if (prefs.isPaired()) {
            PhoneTerminalService.start(app)
        }
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                BuiltinShellController.get(app).restoreAfterBoot()
            } finally {
                pending.finish()
            }
        }
    }
}
