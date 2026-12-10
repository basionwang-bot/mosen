package com.mosen.phone.shell

import android.os.Looper
import android.os.Process
import androidx.annotation.Keep
import kotlin.system.exitProcess

/**
 * Read-only hardware preflight probe for UID 2000 cellular call audio.
 * Run via:
 *   CLASSPATH=<apk> app_process /system/bin com.mosen.phone.shell.CallAudioPreflight
 */
@Keep
object CallAudioPreflight {
    @JvmStatic
    @Suppress("DEPRECATION")
    fun main(args: Array<String>) {
        if (Process.myUid() != ShellContext.SHELL_UID) {
            System.err.println("Run as Android shell UID 2000 (current=${Process.myUid()}).")
            exitProcess(2)
        }
        Looper.prepareMainLooper()
        val result = ShellCallAudio(ShellContext.create()).probe(ShellCallAudio.AUTO)
        val keys = listOf(
            "uid",
            "sdk",
            "ready",
            "direct",
            "redirect",
            "telephonyRx",
            "telephonyTx",
            "telephonyRxInfo",
            "telephonyTxInfo",
            "reason",
        )
        for (key in keys) {
            println("$key=${result.get(key)}")
        }
        System.out.flush()
        exitProcess(0)
    }
}
