/*
 * Zero-PC on-device Wireless Debugging pairing, local ADB connection, UID 2000 helper launcher,
 * and automatic reboot/update recovery controller.
 */
package com.mosen.phone.setup

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import com.mosen.phone.shell.ShellHelperClient
import com.mosen.phone.shell.adb.AdbConnectPort
import com.mosen.phone.shell.adb.AdbConnection
import com.mosen.phone.shell.adb.AdbConnectionException
import com.mosen.phone.shell.adb.AdbHosts
import com.mosen.phone.shell.adb.AdbKeyUnreadableException
import com.mosen.phone.shell.adb.AdbPairing
import com.mosen.phone.shell.adb.AdbPairingException
import com.mosen.phone.shell.adb.AdbServiceTypes
import com.mosen.phone.shell.adb.AndroidAdb
import com.mosen.phone.shell.adb.LocalPortScan
import com.mosen.phone.shell.adb.NioPortScanner
import com.mosen.phone.shell.adb.NsdAdbServiceFinder
import com.mosen.phone.shell.adb.PortCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

enum class WirelessSetupPhase {
    Idle,
    DiscoveringPairingPort,
    Pairing,
    Connecting,
    StartingHelper,
    Running,
    NeedsRePair,
    Failed,
}

data class WirelessShellState(
    val phase: WirelessSetupPhase = WirelessSetupPhase.Idle,
    val pairedBefore: Boolean = false,
    val pairingPortFound: Int? = null,
    val scanningLocalPorts: Boolean = false,
    val autoRecoveryReady: Boolean = false,
    val message: String? = null,
    val errorDetail: String? = null,
)

class BuiltinShellController private constructor(private val appContext: Context) {
    private val prefs = appContext.getSharedPreferences("mosen_wireless_shell", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val opMutex = Mutex()
    private val finder = NsdAdbServiceFinder(appContext)
    private val scanner = NioPortScanner()

    private val portCache = object : PortCache {
        override fun load(): Int? = prefs.getInt(KEY_LAST_CONNECT_PORT, 0).takeIf { it in 1..65535 }
        override fun save(port: Int) {
            prefs.edit().putInt(KEY_LAST_CONNECT_PORT, port).apply()
        }
    }

    private val _state = MutableStateFlow(
        WirelessShellState(
            phase = if (ShellHelperClient.state.value.connected) {
                WirelessSetupPhase.Running
            } else {
                WirelessSetupPhase.Idle
            },
            pairedBefore = prefs.getBoolean(KEY_PAIRED, false),
            autoRecoveryReady = canWriteSecureSettings(),
        ),
    )
    val state: StateFlow<WirelessShellState> = _state.asStateFlow()

    private var discoveryJob: Job? = null

    init {
        // Sync live UID 2000 Binder status into wireless state and silently grant permissions on attach.
        scope.launch {
            ShellHelperClient.state.collect { helper ->
                if (helper.connected) {
                    val granted = runCatching { SilentPermissionGrantor.grantAllSilently(appContext) }.getOrNull()
                    _state.update {
                        it.copy(
                            phase = WirelessSetupPhase.Running,
                            autoRecoveryReady = granted?.writeSecureGranted ?: canWriteSecureSettings(),
                            message = "Mosen 系统底座已就绪",
                            errorDetail = null,
                        )
                    }
                } else {
                    _state.update { current ->
                        if (current.phase == WirelessSetupPhase.Running) {
                            current.copy(
                                phase = WirelessSetupPhase.Idle,
                                message = "助手已断开，可一键恢复",
                            )
                        } else {
                            current
                        }
                    }
                }
            }
        }
    }

    fun isPairedBefore(): Boolean = prefs.getBoolean(KEY_PAIRED, false)

    fun canWriteSecureSettings(): Boolean =
        appContext.checkSelfPermission(SilentPermissionGrantor.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    fun isWifiConnected(): Boolean {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    /** Continuously watches mDNS for `_adb-tls-pairing._tcp` while the user is in Wireless Debugging settings. */
    fun startPairingDiscovery() {
        if (discoveryJob?.isActive == true) return
        _state.update {
            it.copy(
                phase = if (ShellHelperClient.state.value.connected) WirelessSetupPhase.Running else WirelessSetupPhase.DiscoveringPairingPort,
                pairingPortFound = null,
                errorDetail = null,
            )
        }
        discoveryJob = scope.launch {
            while (true) {
                val ports = runCatching {
                    finder.findPorts(AdbServiceTypes.PAIRING, timeoutMs = 4_000L)
                }.getOrDefault(emptyList())
                val found = ports.firstOrNull()
                if (found != null) {
                    _state.update { it.copy(pairingPortFound = found) }
                }
                delay(1_200L)
            }
        }
    }

    fun stopPairingDiscovery() {
        discoveryJob?.cancel()
        discoveryJob = null
    }

    /**
     * Pairs this phone with its own local Wireless Debugging daemon using the 6-digit pairing code,
     * then immediately connects and launches [MosenHelperMain] as UID 2000.
     */
    suspend fun pairAndLaunch(code: String, explicitPort: Int? = null): Boolean = opMutex.withLock {
        withContext(Dispatchers.IO) {
            val digits = code.filter { it.isDigit() }
            if (digits.length != 6) {
                _state.update {
                    it.copy(phase = WirelessSetupPhase.Failed, errorDetail = "请输入完整的 6 位数字配对码")
                }
                return@withContext false
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                _state.update {
                    it.copy(
                        phase = WirelessSetupPhase.Failed,
                        errorDetail = "本机免电脑配对需要 Android 12 及以上系统",
                    )
                }
                return@withContext false
            }

            _state.update {
                it.copy(phase = WirelessSetupPhase.Pairing, message = "正在与本机配对…", errorDetail = null)
            }

            val candidatePorts = LinkedHashSet<Int>()
            if (explicitPort != null && explicitPort in 1..65535) candidatePorts += explicitPort
            _state.value.pairingPortFound?.let { candidatePorts += it }
            if (candidatePorts.isEmpty()) {
                val found = runCatching { finder.findPorts(AdbServiceTypes.PAIRING, timeoutMs = 5_000L) }
                    .getOrDefault(emptyList())
                candidatePorts.addAll(found)
            }

            if (candidatePorts.isEmpty()) {
                _state.update {
                    it.copy(
                        phase = WirelessSetupPhase.Failed,
                        errorDetail = "没找到本机配对窗口，请确认「使用配对码配对设备」弹窗仍打开且已连 Wi-Fi",
                    )
                }
                return@withContext false
            }

            val identity = try {
                AndroidAdb.pairingIdentity(appContext)
            } catch (e: Exception) {
                _state.update {
                    it.copy(phase = WirelessSetupPhase.Failed, errorDetail = "本机密钥初始化失败：${e.message}")
                }
                return@withContext false
            }
            val pairing = AdbPairing(AndroidAdb.tls(identity))

            var pairedOk = false
            var lastError: String? = null
            for (port in candidatePorts) {
                try {
                    val peer = pairing.pair(AdbConnectPort.LOCALHOST, port, digits)
                    Log.i(TAG, "Local wireless pairing succeeded on port=$port peer=${peer.data}")
                    pairedOk = true
                    break
                } catch (e: AdbPairingException) {
                    lastError = when (e.reason) {
                        AdbPairingException.Reason.WRONG_CODE -> "配对码不对或已刷新，请看最新 6 位码重试"
                        AdbPairingException.Reason.CONNECT_FAILED -> "配对窗口已关闭，请重新点开配对码窗口"
                        AdbPairingException.Reason.TLS_FAILED -> "安全握手失败，请重新点开配对码窗口"
                        else -> e.message ?: "配对失败"
                    }
                    if (e.reason == AdbPairingException.Reason.WRONG_CODE) break
                } catch (e: Exception) {
                    lastError = e.message ?: "配对失败"
                }
            }

            if (!pairedOk) {
                _state.update {
                    it.copy(phase = WirelessSetupPhase.Failed, errorDetail = lastError ?: "配对失败")
                }
                return@withContext false
            }

            prefs.edit().putBoolean(KEY_PAIRED, true).apply()
            _state.update { it.copy(pairedBefore = true) }
            stopPairingDiscovery()

            // Give adbd a short beat to persist the new key before opening the connect port.
            delay(450L)
            return@withContext connectAndLaunchLocked(manualConnectPort = null)
        }
    }

    /** Connects to already-paired local Wireless Debugging (or adb tcpip) and launches the UID 2000 helper. */
    suspend fun connectAndLaunch(manualConnectPort: Int? = null): Boolean = opMutex.withLock {
        withContext(Dispatchers.IO) {
            connectAndLaunchLocked(manualConnectPort)
        }
    }

    private suspend fun connectAndLaunchLocked(manualConnectPort: Int?): Boolean {
        if (ShellHelperClient.state.value.connected) {
            _state.update {
                it.copy(phase = WirelessSetupPhase.Running, message = "Mosen 系统底座已就绪", errorDetail = null)
            }
            return true
        }
        _state.update {
            it.copy(phase = WirelessSetupPhase.Connecting, message = "正在唤醒 Mosen 系统底座…", errorDetail = null)
        }

        val identity = try {
            AndroidAdb.identity(appContext)
        } catch (_: AdbKeyUnreadableException) {
            _state.update {
                it.copy(phase = WirelessSetupPhase.NeedsRePair, errorDetail = "本机配对密钥需要重新配对一次")
            }
            return false
        } catch (e: Exception) {
            _state.update {
                it.copy(phase = WirelessSetupPhase.Failed, errorDetail = e.message ?: "密钥加载失败")
            }
            return false
        }

        val tls = AndroidAdb.tls(identity)
        val localScan = LocalPortScan(
            scanner = scanner,
            hosts = { AdbHosts.localIpv4Hosts() },
            range = { readEphemeralPortRange() },
            budgetMs = 9_000L,
        )
        val connector = AdbConnectPort(
            property = ::readAdbTcpPropertyPort,
            finder = finder,
            cache = portCache,
            mdnsTimeoutMs = 3_200L,
            scan = localScan,
            manual = { manualConnectPort },
            scanning = { active -> _state.update { it.copy(scanningLocalPorts = active) } },
        )

        val conn = try {
            connector.connect { host, port ->
                AdbConnection.open(host, port, tls, timeoutMs = 8_000)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AdbConnectionException) {
            val needsRePair = e.reason == AdbConnectionException.Reason.UNAUTHORIZED
            _state.update {
                it.copy(
                    phase = if (needsRePair) WirelessSetupPhase.NeedsRePair else WirelessSetupPhase.Failed,
                    scanningLocalPorts = false,
                    errorDetail = if (needsRePair) {
                        "本机授权已失效，需要重新配对一次"
                    } else {
                        "还没连上无线调试，请确认手机连着 Wi-Fi 且「无线调试」开关已打开"
                    },
                )
            }
            return false
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    phase = WirelessSetupPhase.Failed,
                    scanningLocalPorts = false,
                    errorDetail = e.message ?: "连接无线调试失败",
                )
            }
            return false
        }

        _state.update {
            it.copy(phase = WirelessSetupPhase.StartingHelper, message = "正在启动静音通话与虚拟屏引擎…")
        }

        val launchCmd = buildOnDeviceLaunchCommand()
        try {
            conn.use { adb ->
                adb.exec(launchCmd).use { stream ->
                    withTimeoutOrNull(4_000L) {
                        stream.readText()
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Launch command stream ended with warning: ${e.message}")
        }

        // Wait up to 6 seconds for MosenHelperMain to hand its Binder over to ShellHelperClient.
        val attached = withTimeoutOrNull(6_000L) {
            ShellHelperClient.state.first { it.connected }
        } != null

        if (attached) {
            prefs.edit().putBoolean(KEY_PAIRED, true).apply()
            _state.update {
                it.copy(
                    phase = WirelessSetupPhase.Running,
                    pairedBefore = true,
                    autoRecoveryReady = canWriteSecureSettings(),
                    message = "Mosen 系统底座已就绪",
                    errorDetail = null,
                )
            }
            return true
        }

        _state.update {
            it.copy(
                phase = WirelessSetupPhase.Failed,
                errorDetail = "底座启动超时，请点击重试",
            )
        }
        return false
    }

    /**
     * Automatically restores the UID 2000 helper after device reboot or APK update
     * without requiring the user to touch anything (requires prior pairing + WRITE_SECURE_SETTINGS + Wi-Fi).
     */
    suspend fun restoreAfterBoot(): Boolean = withContext(Dispatchers.IO) {
        if (ShellHelperClient.state.value.connected) return@withContext true
        if (!isPairedBefore()) return@withContext false
        if (!canWriteSecureSettings()) return@withContext false

        // Wait up to 25 seconds for Wi-Fi to associate after boot.
        val wifiReady = withTimeoutOrNull(25_000L) {
            while (!isWifiConnected()) {
                delay(1_500L)
            }
            true
        } ?: false
        if (!wifiReady) {
            Log.i(TAG, "Boot restore skipped: Wi-Fi not connected yet")
            return@withContext false
        }

        val cr = appContext.contentResolver
        if (!DeveloperSettings.wirelessDebugging(cr)) {
            val ok = DeveloperSettings.turnOnWirelessDebugging(cr)
            Log.i(TAG, "Boot restore enabled adb_wifi_enabled=$ok")
            delay(1_500L)
        }
        if (!DeveloperSettings.wirelessDebugging(cr)) {
            Log.w(TAG, "Boot restore: system reverted adb_wifi_enabled (untrusted Wi-Fi?)")
            return@withContext false
        }

        repeat(3) { attempt ->
            if (connectAndLaunch()) return@withContext true
            delay(2_500L * (attempt + 1))
        }
        false
    }

    fun forgetPairing() {
        stopPairingDiscovery()
        AndroidAdb.forget(appContext)
        prefs.edit().clear().apply()
        _state.value = WirelessShellState(
            phase = WirelessSetupPhase.Idle,
            pairedBefore = false,
            autoRecoveryReady = canWriteSecureSettings(),
        )
    }

    private fun buildOnDeviceLaunchCommand(): String {
        val pkg = appContext.packageName
        val apkPath = appContext.applicationInfo.sourceDir
        val escapedApk = apkPath.replace("'", "'\\''")
        val escapedPkg = pkg.replace("'", "'\\''")
        // Launch detached so closing the ADB socket never kills our persistent UID 2000 helper.
        return "nohup sh -c \"CLASSPATH='$escapedApk' app_process /system/bin --nice-name=$escapedPkg:helper " +
            "com.mosen.phone.shell.MosenHelperMain '$escapedPkg'\" >/dev/null 2>&1 </dev/null &"
    }

    private fun readAdbTcpPropertyPort(): Int? = runCatching {
        val clazz = Class.forName("android.os.SystemProperties")
        val get = clazz.getMethod("get", String::class.java, String::class.java)
        val v = (get.invoke(null, "service.adb.tcp.port", "") as? String)?.trim()
        v?.toIntOrNull()?.takeIf { it in 1..65535 }
    }.getOrNull()

    private fun readEphemeralPortRange(): IntRange = runCatching {
        LocalPortScan.parseRange(File("/proc/sys/net/ipv4/ip_local_port_range").readText())
    }.getOrDefault(LocalPortScan.FALLBACK_RANGE)

    companion object {
        private const val TAG = "MosenBuiltinShell"
        private const val KEY_PAIRED = "wireless_paired"
        private const val KEY_LAST_CONNECT_PORT = "last_connect_port"

        @Volatile private var instance: BuiltinShellController? = null

        fun get(context: Context): BuiltinShellController {
            return instance ?: synchronized(this) {
                instance ?: BuiltinShellController(context.applicationContext).also { instance = it }
            }
        }
    }
}
