package com.mosen.phone.shell

import android.content.Context
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

/**
 * Privileged UID 2000 Binder service backing Mosen Phone's zero-root silent digital call audio
 * and future background device control. Rejects every caller other than [allowedUid].
 */
internal class MosenShellService(
    private val context: Context,
    private val allowedUid: Int,
) : IMosenShell.Stub() {
    private val callAudio = ShellCallAudio(context)
    private val virtualDisplay = ShellVirtualDisplay(context)

    private fun enforceCaller() {
        val caller = Binder.getCallingUid()
        if (caller != allowedUid) {
            throw SecurityException("Caller UID $caller is not authorized (expected $allowedUid)")
        }
    }

    override fun identity(): IntArray {
        enforceCaller()
        return intArrayOf(Process.myUid(), Process.myPid())
    }

    override fun probeCallAudio(mode: Int): Bundle {
        enforceCaller()
        return callAudio.probe(mode)
    }

    override fun openCallAudio(mode: Int, owner: IBinder): Bundle {
        enforceCaller()
        return callAudio.open(mode, owner)
    }

    override fun flushCallAudio(owner: IBinder): Boolean {
        enforceCaller()
        return callAudio.flush(owner)
    }

    override fun stopCallAudio(owner: IBinder, reason: String?) {
        enforceCaller()
        callAudio.stop(owner, reason ?: "Stopped.")
    }

    override fun callAudioStats(owner: IBinder): Bundle {
        enforceCaller()
        return callAudio.stats(owner)
    }

    override fun runCommand(command: String?): Bundle {
        enforceCaller()
        val cmd = command?.trim().orEmpty()
        if (cmd.isEmpty()) {
            return Bundle().apply {
                putInt("exitCode", 2)
                putString("output", "Empty command.")
            }
        }
        return try {
            val process = ProcessBuilder("/system/bin/sh", "-c", cmd)
                .redirectErrorStream(true)
                .start()
            val out = StringBuilder()
            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                val buf = CharArray(2048)
                var total = 0
                while (total < MAX_CMD_OUTPUT_CHARS) {
                    val n = reader.read(buf, 0, minOf(buf.size, MAX_CMD_OUTPUT_CHARS - total))
                    if (n <= 0) break
                    out.append(buf, 0, n)
                    total += n
                }
            }
            val finished = process.waitFor(10, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
            }
            Bundle().apply {
                putInt("exitCode", if (finished) process.exitValue() else 124)
                putString("output", out.toString())
            }
        } catch (err: Throwable) {
            Bundle().apply {
                putInt("exitCode", 1)
                putString("output", err.message ?: err.javaClass.simpleName)
            }
        }
    }

    override fun virtualDisplayAction(action: String?, args: Bundle?): Bundle {
        enforceCaller()
        return virtualDisplay.handleAction(action?.trim().orEmpty(), args)
    }

    override fun releaseAll() {
        enforceCaller()
        callAudio.stopAll()
        virtualDisplay.releaseAll()
    }

    fun releaseAllInternal() {
        callAudio.stopAll()
        virtualDisplay.releaseAll()
    }

    companion object {
        private const val MAX_CMD_OUTPUT_CHARS = 32 * 1024
    }
}
