package com.mosen.phone.shell

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.AttributionSource
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ProviderInfo
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.util.Log
import androidx.annotation.Keep
import java.io.File
import java.lang.reflect.Proxy
import java.security.MessageDigest
import kotlin.system.exitProcess

/**
 * Entry point for Mosen Phone's persistent UID 2000 (Android shell) helper process.
 * Launched via ADB / Wireless Debugging:
 *   CLASSPATH=<base.apk> app_process /system/bin --nice-name=<pkg>:helper \
 *     com.mosen.phone.shell.MosenHelperMain <pkg>
 *
 * Delivers an authenticated [IMosenShell] Binder to Mosen Phone via [MosenHelperHandoffProvider],
 * cleans up if the app dies, and automatically re-delivers the Binder whenever Mosen Phone returns.
 */
@Keep
object MosenHelperMain {
    private const val TAG = "MosenShellHelper"
    const val METHOD_ATTACH = "attach"
    const val KEY_BINDER = "binder"
    const val KEY_UID = "uid"
    const val KEY_PID = "pid"
    const val KEY_ACCEPTED = "accepted"
    const val KEY_TOKEN = "token"
    const val KEY_REASON = "reason"

    fun authorityFor(packageName: String): String = "$packageName.shell.handoff"
    fun processNameFor(packageName: String): String = "$packageName:helper"

    @JvmStatic
    @Suppress("DEPRECATION")
    fun main(args: Array<String>) {
        val packageName = args.firstOrNull()?.trim().orEmpty()
        if (packageName.isEmpty()) {
            System.err.println("usage: MosenHelperMain <packageName> [uid] [certSha256]")
            exitProcess(2)
        }
        // Drop root to UID 2000 if adbd is running as root so Binder identity is strictly shell.
        if (Process.myUid() == 0) {
            relaunchAsShell(args)
        }
        if (Process.myUid() != ShellContext.SHELL_UID) {
            System.err.println("MosenHelperMain must run as shell UID 2000 (current=${Process.myUid()}).")
            exitProcess(2)
        }

        Looper.prepareMainLooper()
        val context = ShellContext.create()
        val pkgInfo = resolvePackageInfo(context, packageName)
        if (pkgInfo == null) {
            System.err.println("Package not installed: $packageName")
            exitProcess(3)
        }
        val appUid = args.getOrNull(1)?.toIntOrNull() ?: pkgInfo.applicationInfo?.uid ?: exitProcess(3)
        val certPin = args.getOrNull(2)?.takeIf { it.isNotBlank() } ?: computeCertPin(pkgInfo)
        if (certPin.isNullOrBlank()) {
            System.err.println("Unable to read signing certificate for $packageName")
            exitProcess(3)
        }

        val service = MosenShellService(context = context, allowedUid = appUid)
        val host = HelperHost(context, service, packageName, appUid, certPin)
        host.start()
        Looper.loop()
    }

    private fun relaunchAsShell(args: Array<String>): Nothing {
        try {
            android.system.Os.setgid(ShellContext.SHELL_UID)
            android.system.Os.setuid(ShellContext.SHELL_UID)
            val pkg = args[0]
            val cmd = buildList {
                add("/system/bin/app_process")
                add("/system/bin")
                add("--nice-name=${processNameFor(pkg)}")
                add(MosenHelperMain::class.java.name)
                addAll(args)
            }
            ProcessBuilder(cmd)
                .redirectOutput(File("/dev/null"))
                .redirectError(File("/dev/null"))
                .start()
        } catch (err: Throwable) {
            Log.e(TAG, "Failed to drop root to UID 2000", err)
            exitProcess(1)
        }
        exitProcess(0)
    }

    @Suppress("DEPRECATION")
    private fun resolvePackageInfo(context: Context, packageName: String): PackageInfo? = runCatching {
        context.packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
    }.getOrNull()

    private fun computeCertPin(info: PackageInfo): String? {
        val signers = info.signingInfo?.apkContentsSigners?.map { it.toByteArray() } ?: return null
        if (signers.isEmpty()) return null
        val digest = MessageDigest.getInstance("SHA-256")
        signers.map { bytes ->
            digest.reset()
            digest.digest(bytes).joinToString("") { "%02x".format(it) }
        }.sorted().let { sorted ->
            return sorted.joinToString(",")
        }
    }

    private class HelperHost(
        private val context: Context,
        private val service: MosenShellService,
        private val packageName: String,
        private val appUid: Int,
        private val certPin: String,
    ) {
        private val authority = authorityFor(packageName)
        private val userId = appUid / 100_000
        private val worker = Handler(HandlerThread("mosen-helper-handoff").apply { start() }.looper)
        private var appToken: IBinder? = null
        private var retrying = false

        fun start() = worker.post {
            killOtherInstances()
            when (deliver()) {
                Outcome.Accepted -> {
                    Log.i(TAG, "Helper active (pid=${Process.myPid()}) and handed off to $packageName")
                    watchUid()
                }
                Outcome.Rejected -> {
                    Log.w(TAG, "Initial handoff rejected by $packageName; exiting")
                    exitProcess(0)
                }
                Outcome.Failed -> {
                    Log.w(TAG, "Initial handoff failed; watching UID to retry when app opens")
                    watchUid()
                    retrying = true
                    worker.postDelayed({ redeliver(0) }, 1_500L)
                }
            }
        }

        private enum class Outcome { Accepted, Rejected, Failed }

        @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
        private fun deliver(): Outcome {
            if (!verifyPinnedApp()) {
                Log.e(TAG, "$packageName is uninstalled or signature changed; exiting helper")
                runCatching { service.releaseAllInternal() }
                exitProcess(0)
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                Log.e(TAG, "Binder handoff requires Android 12+ (SDK 31+)")
                return Outcome.Failed
            }
            val am = runCatching {
                Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null)
            }.getOrNull() ?: return Outcome.Failed

            val token = Binder()
            val holder = try {
                am.javaClass.getMethod(
                    "getContentProviderExternal",
                    String::class.java,
                    Int::class.javaPrimitiveType,
                    IBinder::class.java,
                    String::class.java,
                ).invoke(am, authority, userId, token, TAG)
            } catch (err: Throwable) {
                Log.w(TAG, "getContentProviderExternal failed: ${err.message}")
                return Outcome.Failed
            } ?: return Outcome.Failed

            try {
                val info = holder.javaClass.getField("info").get(holder) as? ProviderInfo
                if (info == null || info.packageName != packageName || info.applicationInfo?.uid != appUid) {
                    Log.e(TAG, "Provider $authority mismatch (got ${info?.packageName}/${info?.applicationInfo?.uid})")
                    return Outcome.Rejected
                }
                val provider = holder.javaClass.getField("provider").get(holder) ?: return Outcome.Failed
                val extras = Bundle().apply {
                    putBinder(KEY_BINDER, service)
                    putInt(KEY_UID, Process.myUid())
                    putInt(KEY_PID, Process.myPid())
                }
                val callMethod = provider.javaClass.methods.first {
                    it.name == "call" &&
                        it.parameterTypes.size == 5 &&
                        it.parameterTypes[0] == AttributionSource::class.java
                }
                val caller = AttributionSource.Builder(Process.myUid())
                    .setPackageName(ShellContext.SHELL_PACKAGE)
                    .build()
                val result = callMethod.invoke(provider, caller, authority, METHOD_ATTACH, null, extras) as? Bundle
                if (result?.getBoolean(KEY_ACCEPTED) != true) {
                    Log.w(TAG, "Handoff rejected: ${result?.getString(KEY_REASON)}")
                    return Outcome.Rejected
                }
                val receivedToken = result.getBinder(KEY_TOKEN) ?: return Outcome.Rejected
                appToken = receivedToken
                try {
                    receivedToken.linkToDeath({ worker.post { onAppDied(receivedToken) } }, 0)
                } catch (_: Throwable) {
                    worker.post { onAppDied(receivedToken) }
                }
                return Outcome.Accepted
            } catch (err: Throwable) {
                Log.w(TAG, "Provider handoff call failed", err)
                return Outcome.Failed
            } finally {
                runCatching {
                    am.javaClass.getMethod(
                        "removeContentProviderExternalAsUser",
                        String::class.java,
                        IBinder::class.java,
                        Int::class.javaPrimitiveType,
                    ).invoke(am, authority, token, userId)
                }
            }
        }

        private fun onAppDied(deadToken: IBinder) {
            if (appToken !== deadToken) return
            appToken = null
            runCatching { service.releaseAllInternal() }
            if (!verifyPinnedApp()) {
                Log.i(TAG, "$packageName removed or re-signed; exiting helper")
                exitProcess(0)
            }
            Log.i(TAG, "$packageName exited; helper staying resident for instant re-attach")
        }

        @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
        private fun watchUid() {
            runCatching {
                val manager = ActivityManager::class.java
                    .getDeclaredConstructor(Context::class.java, Handler::class.java)
                    .apply { isAccessible = true }
                    .newInstance(context, worker)
                val listenerClass = Class.forName("android.app.ActivityManager\$OnUidImportanceListener")
                val listener = Proxy.newProxyInstance(
                    MosenHelperMain::class.java.classLoader,
                    arrayOf(listenerClass),
                ) { proxy, method, args ->
                    when (method.name) {
                        "onUidImportance" -> {
                            val uid = args[0] as Int
                            val importance = args[1] as Int
                            if (uid == appUid && importance != ActivityManager.RunningAppProcessInfo.IMPORTANCE_GONE) {
                                worker.post {
                                    if (appToken == null && !retrying) {
                                        retrying = true
                                        redeliver(0)
                                    }
                                }
                            }
                            null
                        }
                        "hashCode" -> System.identityHashCode(proxy)
                        "equals" -> proxy === args?.getOrNull(0)
                        "toString" -> "MosenHelperUidListener"
                        else -> null
                    }
                }
                ActivityManager::class.java
                    .getMethod("addOnUidImportanceListener", listenerClass, Int::class.javaPrimitiveType)
                    .invoke(manager, listener, ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED)
            }.onFailure { err ->
                Log.w(TAG, "addOnUidImportanceListener unavailable: ${err.message}")
            }
        }

        private fun redeliver(attempt: Int) {
            if (appToken != null) {
                retrying = false
                return
            }
            when (deliver()) {
                Outcome.Accepted -> retrying = false
                Outcome.Rejected -> exitProcess(0)
                Outcome.Failed -> {
                    val next = attempt + 1
                    if (next < RETRY_DELAYS_MS.size) {
                        worker.postDelayed({ redeliver(next) }, RETRY_DELAYS_MS[next])
                    } else {
                        retrying = false
                    }
                }
            }
        }

        private fun verifyPinnedApp(): Boolean {
            val info = resolvePackageInfo(context, packageName) ?: return false
            return info.applicationInfo?.uid == appUid && computeCertPin(info) == certPin
        }

        private fun killOtherInstances() {
            val me = Process.myPid()
            val expectedName = processNameFor(packageName)
            File("/proc").listFiles()?.forEach { dir ->
                val pid = dir.name.toIntOrNull() ?: return@forEach
                if (pid == me) return@forEach
                val cmdline = runCatching { File(dir, "cmdline").readBytes() }.getOrNull() ?: return@forEach
                val argv0 = String(cmdline.takeWhile { it != 0.toByte() }.toByteArray())
                if (argv0 == expectedName) {
                    Log.i(TAG, "Stopping stale helper pid=$pid")
                    Process.killProcess(pid)
                }
            }
        }

        companion object {
            private val RETRY_DELAYS_MS = longArrayOf(0L, 1_000L, 3_000L, 8_000L)
        }
    }
}
