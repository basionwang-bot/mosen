package com.mosen.phone.shell

import android.content.Context
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ShellHelperState(
    val connected: Boolean = false,
    val helperPid: Int? = null,
    val callAudioReady: Boolean = false,
    val directSupported: Boolean = false,
    val redirectSupported: Boolean = false,
    val reason: String? = null,
)

data class DigitalCallPipes(
    val owner: IBinder,
    val mode: Int,
    val captureRate: Int,
    val playRate: Int,
    val downlink: ParcelFileDescriptor,
    val uplink: ParcelFileDescriptor,
)

/**
 * In-app singleton client managing the live [IMosenShell] UID 2000 Binder.
 */
object ShellHelperClient {
    private const val TAG = "ShellHelperClient"
    private val lock = Any()
    @Volatile private var shell: IMosenShell? = null
    private var deathRecipient: IBinder.DeathRecipient? = null
    private var appToken: Binder? = null

    private val _state = MutableStateFlow(ShellHelperState())
    val state: StateFlow<ShellHelperState> = _state.asStateFlow()

    fun attachHelper(helper: IMosenShell, pid: Int): IBinder {
        synchronized(lock) {
            unlinkLocked()
            val token = Binder()
            val death = IBinder.DeathRecipient {
                synchronized(lock) {
                    if (shell === helper) {
                        shell = null
                        deathRecipient = null
                        _state.value = ShellHelperState(connected = false, reason = "助手进程已断开")
                    }
                }
                Log.w(TAG, "UID 2000 shell helper died (pid=$pid)")
            }
            runCatching { helper.asBinder().linkToDeath(death, 0) }
            shell = helper
            deathRecipient = death
            appToken = token
            refreshProbeLocked(helper, pid)
            return token
        }
    }

    fun isCallAudioReady(): Boolean = _state.value.connected && _state.value.callAudioReady

    fun refreshProbe(): ShellHelperState {
        synchronized(lock) {
            val current = shell
            if (current == null || !current.asBinder().isBinderAlive) {
                shell = null
                _state.value = ShellHelperState(connected = false, reason = "尚未激活静音通话助手")
                return _state.value
            }
            val pid = runCatching { current.identity().getOrNull(1) }.getOrNull()
            refreshProbeLocked(current, pid)
            return _state.value
        }
    }

    private fun refreshProbeLocked(helper: IMosenShell, pid: Int?) {
        val probe = runCatching { helper.probeCallAudio(ShellCallAudio.AUTO) }.getOrNull()
        if (probe == null) {
            _state.value = ShellHelperState(
                connected = true,
                helperPid = pid,
                callAudioReady = false,
                reason = "通话音频通道探测失败",
            )
            return
        }
        val ready = probe.getBoolean("ready", false)
        val direct = probe.getBoolean("direct", false)
        val redirect = probe.getBoolean("redirect", false)
        val reason = probe.getString("reason")?.takeIf { it.isNotBlank() }
        Log.i(TAG, "Shell helper probe: pid=$pid ready=$ready direct=$direct redirect=$redirect reason=$reason")
        _state.value = ShellHelperState(
            connected = true,
            helperPid = pid,
            callAudioReady = ready,
            directSupported = direct,
            redirectSupported = redirect,
            reason = reason,
        )
    }

    fun openCallAudio(mode: Int = ShellCallAudio.AUTO): Pair<DigitalCallPipes?, String?> {
        val current = synchronized(lock) { shell }
        if (current == null || !current.asBinder().isBinderAlive) {
            return null to "UID 2000 助手未连接"
        }
        val owner = Binder()
        val bundle = try {
            current.openCallAudio(mode, owner)
        } catch (err: Throwable) {
            return null to (err.message ?: err.javaClass.simpleName)
        }
        if (bundle == null || !bundle.getBoolean("active", false)) {
            val reason = bundle?.getString("reason")?.takeIf { it.isNotBlank() } ?: "无法打开数字通话通道"
            val errorCode = bundle?.getString("errorCode")
            return null to if (errorCode != null) "$errorCode:$reason" else reason
        }
        @Suppress("DEPRECATION")
        val downlink = bundle.getParcelable<ParcelFileDescriptor>("downlink")
        @Suppress("DEPRECATION")
        val uplink = bundle.getParcelable<ParcelFileDescriptor>("uplink")
        if (downlink == null || uplink == null) {
            runCatching { downlink?.close() }
            runCatching { uplink?.close() }
            runCatching { current.stopCallAudio(owner, "Missing PCM pipe descriptors") }
            return null to "数字通话管道描述符为空"
        }
        val pipes = DigitalCallPipes(
            owner = owner,
            mode = bundle.getInt("mode", ShellCallAudio.DIRECT),
            captureRate = bundle.getInt("captureRate", ShellCallAudio.CAPTURE_RATE),
            playRate = bundle.getInt("playRate", 16000),
            downlink = downlink,
            uplink = uplink,
        )
        return pipes to null
    }

    fun flushCallAudio(owner: IBinder): Boolean {
        val current = synchronized(lock) { shell } ?: return false
        return runCatching { current.flushCallAudio(owner) }.getOrDefault(false)
    }

    fun stopCallAudio(owner: IBinder, reason: String = "Stopped.") {
        val current = synchronized(lock) { shell } ?: return
        runCatching { current.stopCallAudio(owner, reason) }
    }

    fun callAudioStats(owner: IBinder): Bundle? {
        val current = synchronized(lock) { shell } ?: return null
        return runCatching { current.callAudioStats(owner) }.getOrNull()
    }

    fun buildActivationCommand(context: Context): String {
        val pkg = context.packageName
        val niceName = MosenHelperMain.processNameFor(pkg)
        return "adb shell \"nohup sh -c 'CLASSPATH=\\$(pm path $pkg | head -n1 | cut -d: -f2) " +
            "app_process /system/bin --nice-name=$niceName ${MosenHelperMain::class.java.name} $pkg' " +
            "</dev/null >/dev/null 2>&1 &\""
    }

    private fun unlinkLocked() {
        val old = shell
        val oldDeath = deathRecipient
        if (old != null && oldDeath != null) {
            runCatching { old.asBinder().unlinkToDeath(oldDeath, 0) }
        }
        shell = null
        deathRecipient = null
        appToken = null
    }
}
