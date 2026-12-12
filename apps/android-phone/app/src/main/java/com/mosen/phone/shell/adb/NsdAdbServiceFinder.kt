/*
 * Android NsdManager local mDNS discovery & multi-source connect port resolver for wireless debugging.
 * Adapted from wangzan101/Mika (Apache-2.0).
 */
package com.mosen.phone.shell.adb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetAddress
import java.net.NetworkInterface

internal class NsdAdbServiceFinder(context: Context) : AdbServiceFinder {
    private val nsd = context.applicationContext.getSystemService(NsdManager::class.java)
    private val resolver = NsdPortResolver()

    override suspend fun findPorts(serviceType: String, timeoutMs: Long): List<Int> {
        val manager = nsd ?: return emptyList()
        val services = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) {
                services.trySend(info)
            }
            override fun onServiceLost(info: NsdServiceInfo) {}
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                services.close()
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        try {
            manager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Throwable) {
            return emptyList()
        }
        val ports = LinkedHashSet<Int>()
        try {
            withTimeoutOrNull(timeoutMs) {
                var settleUntil = Long.MAX_VALUE
                while (System.currentTimeMillis() < settleUntil) {
                    val wait = (settleUntil - System.currentTimeMillis()).coerceAtMost(timeoutMs).coerceAtLeast(1L)
                    val info = withTimeoutOrNull(wait) {
                        services.receiveCatching().getOrNull()
                    } ?: break
                    resolve(manager, info)?.let {
                        ports += it
                        if (settleUntil == Long.MAX_VALUE) {
                            settleUntil = System.currentTimeMillis() + SETTLE_MS
                        }
                    }
                }
            }
        } finally {
            runCatching { manager.stopServiceDiscovery(listener) }
        }
        return ports.toList()
    }

    private suspend fun resolve(manager: NsdManager, info: NsdServiceInfo): Int? = resolver.resolve { done ->
        val listener = object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                done.complete(null)
            }
            override fun onServiceResolved(info: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                done.complete(info.port.takeIf { isLocal(info.host) })
            }
            override fun onResolutionStopped(info: NsdServiceInfo) {
                done.complete(null)
            }
            override fun onStopResolutionFailed(info: NsdServiceInfo, errorCode: Int) {
                done.complete(null)
            }
        }
        @Suppress("DEPRECATION")
        manager.resolveService(info, listener)
        try {
            done.await()
        } finally {
            if (!done.isCompleted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                runCatching { manager.stopServiceResolution(listener) }.onFailure { done.complete(null) }
            }
        }
    }

    private fun isLocal(host: InetAddress?): Boolean {
        if (host == null) return false
        if (host.isLoopbackAddress) return true
        return runCatching {
            NetworkInterface.getNetworkInterfaces().asSequence().any { nic ->
                nic.inetAddresses.asSequence().any { it == host }
            }
        }.getOrDefault(false)
    }

    private companion object {
        const val SETTLE_MS = 400L
    }
}

internal class NsdPortResolver {
    private val lock = Mutex()
    private var pending: CompletableDeferred<Int?>? = null

    suspend fun resolve(resolvePort: suspend (CompletableDeferred<Int?>) -> Int?): Int? = lock.withLock {
        withTimeoutOrNull(CALLBACK_GRACE_MS) { pending?.join() }
        val result = CompletableDeferred<Int?>()
        pending = result
        withTimeoutOrNull(RESOLVE_MS) { resolvePort(result) }
    }

    private companion object {
        const val CALLBACK_GRACE_MS = 200L
        const val RESOLVE_MS = 1_500L
    }
}

internal interface PortCache {
    fun load(): Int?
    fun save(port: Int)
}

internal class AdbConnectPort(
    private val property: () -> Int?,
    private val finder: AdbServiceFinder,
    private val cache: PortCache,
    private val mdnsTimeoutMs: Long = 3_000,
    private val scan: LocalPortScan? = null,
    private val manual: () -> Int? = { null },
    private val scanning: (Boolean) -> Unit = {},
    private val localHost: String = LOCALHOST,
    private val tlsRetryDelayMs: Long = 300,
) {
    suspend fun <T> connect(open: (host: String, port: Int) -> T): T {
        val tried = HashSet<AdbEndpoint>()
        val triedPorts = HashSet<Int>()
        var last: AdbConnectionException? = null
        var rejected: AdbConnectionException? = null
        val manualPort = manual()?.takeIf { it in 1..65535 }
        fun local(vararg ports: Int?) = ports.filterNotNull().map { AdbEndpoint(localHost, it) }

        val sources: List<suspend () -> List<AdbEndpoint>> = listOf(
            { local(cache.load()) },
            { local(property()) },
            { finder.findPorts(AdbServiceTypes.CONNECT, mdnsTimeoutMs).map { AdbEndpoint(localHost, it) } },
            {
                if (scan == null || manualPort != null) {
                    emptyList()
                } else {
                    scanning(true)
                    try {
                        scan.scan(triedPorts).endpoints
                    } finally {
                        scanning(false)
                    }
                }
            },
            { local(manualPort) },
        )

        for (source in sources) {
            val endpoints = try {
                source()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            for (ep in endpoints) {
                if (ep.port !in 1..65535 || !tried.add(ep)) continue
                triedPorts += ep.port
                var retried = false
                while (true) {
                    try {
                        return open(ep.host, ep.port).also { cache.save(ep.port) }
                    } catch (e: AdbConnectionException) {
                        if (e.reason == AdbConnectionException.Reason.NOT_LOCAL) throw e
                        val tls = e.reason == AdbConnectionException.Reason.UNAUTHORIZED ||
                            e.reason == AdbConnectionException.Reason.TLS_FAILED
                        if (tls && !retried) {
                            retried = true
                            delay(tlsRetryDelayMs)
                            continue
                        }
                        if (e.reason == AdbConnectionException.Reason.UNAUTHORIZED) rejected = e
                        last = e
                        break
                    }
                }
            }
        }
        throw rejected ?: last ?: AdbConnectionException(
            AdbConnectionException.Reason.CONNECT_FAILED,
            "未发现本机无线调试端口，请确认「无线调试」开关已打开且已连接 Wi-Fi",
        )
    }

    companion object {
        const val LOCALHOST = "127.0.0.1"
        const val TCPIP_PORT = 5555
    }
}
