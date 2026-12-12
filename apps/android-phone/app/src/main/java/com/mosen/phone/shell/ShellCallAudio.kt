/*
 * Cellular PCM bridge running inside the Android shell (UID 2000) helper process.
 * Architecture inspired by wangzan101/Mika (Apache-2.0).
 */
package com.mosen.phone.shell

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import com.mosen.phone.setup.DeviceProfile
import java.io.FileDescriptor
import java.lang.reflect.InvocationTargetException
import kotlin.math.abs

/**
 * Pure-digital cellular call audio bridge running as Android `shell` (UID 2000).
 * Captures callee downlink (16 kHz PCM16LE mono) and injects AI uplink (24 kHz PCM16LE mono)
 * directly through telephony audio paths over anonymous pipes, keeping the handset completely silent.
 */
@SuppressLint("PrivateApi", "DiscouragedPrivateApi", "MissingPermission")
internal class ShellCallAudio(private val context: Context) {
    private val manager: AudioManager by lazy {
        AudioManager::class.java.getConstructor(Context::class.java).newInstance(context)
    }
    private var active: Session? = null
    private var lastOwner: IBinder? = null
    private var lastStats: Bundle? = null

    fun probe(mode: Int = AUTO): Bundle = try {
        check(Process.myUid() == ShellContext.SHELL_UID) { "Call audio must run as Android shell (UID 2000)." }
        require(mode in AUTO..REDIRECT) { "Unknown cellular audio mode: $mode" }
        val rxDevice = telephonyDevice(AudioManager.GET_DEVICES_INPUTS)
        val txDevice = telephonyDevice(AudioManager.GET_DEVICES_OUTPUTS)
        val rx = rxDevice != null
        val tx = txDevice != null
        val canMute = granted("MODIFY_AUDIO_SETTINGS")
        val directMissing = listOf("RECORD_AUDIO", "CAPTURE_AUDIO_OUTPUT", "MODIFY_PHONE_STATE")
            .filterNot(::granted)
        val direct = canMute && directMissing.isEmpty() && rx && tx
        val redirectDetail = runCatching {
            check(Build.VERSION.SDK_INT >= 33) { "PSTN redirection requires Android 13+." }
            check(granted("CALL_AUDIO_INTERCEPTION")) { "Missing CALL_AUDIO_INTERCEPTION." }
            RedirectApi()
            val available = AudioManager::class.java.getMethod("isPstnCallAudioInterceptable")
                .invoke(manager) == true
            check(available) { "Audio policy does not expose PSTN interception." }
        }.exceptionOrNull()?.let(::describe)
        val redirect = canMute && redirectDetail == null
        val ready = candidates(mode, direct, redirect).isNotEmpty()
        Bundle().apply {
            putBoolean("ready", ready)
            putBoolean("direct", direct)
            putBoolean("redirect", redirect)
            putBoolean("telephonyRx", rx)
            putBoolean("telephonyTx", tx)
            putString("telephonyRxInfo", routeDevice(rxDevice?.type, rxDevice?.productName, rxDevice?.sampleRates))
            putString("telephonyTxInfo", routeDevice(txDevice?.type, txDevice?.productName, txDevice?.sampleRates))
            putInt("uid", Process.myUid())
            putInt("sdk", Build.VERSION.SDK_INT)
            putString("reason", when {
                ready -> ""
                !canMute -> "Missing MODIFY_AUDIO_SETTINGS."
                mode == REDIRECT -> redirectDetail
                mode == DIRECT && directMissing.isNotEmpty() -> "Missing ${directMissing.joinToString()}."
                mode == DIRECT -> "Telephony RX/TX devices unavailable."
                else -> "Direct: " + (if (directMissing.isEmpty()) "telephony RX/TX unavailable" else
                    "missing ${directMissing.joinToString()}") + "; redirect: $redirectDetail"
            })
        }
    } catch (e: Exception) {
        failure(describe(e))
    }

    @Synchronized
    fun open(mode: Int, owner: IBinder): Bundle {
        if (active != null) return failure("A call audio session is already open.")
        if (!owner.isBinderAlive) return failure("Call audio owner is gone.")
        val capability = probe(mode)
        if (!capability.getBoolean("ready")) return rejected(owner, capability)
        if (!inPstnCall()) {
            return rejected(
                owner,
                failure("Cellular call audio is not active.").apply {
                    putString("errorCode", "cellular_audio_not_ready")
                },
            )
        }
        val modes = candidates(mode, capability.getBoolean("direct"), capability.getBoolean("redirect"))
        val errors = ArrayList<String>(modes.size)
        for (backend in modes) {
            try {
                return start(backend, owner)
            } catch (e: Exception) {
                val route = (e as? StartFailure)?.route?.let { " [$it]" }.orEmpty()
                errors.add("${if (backend == DIRECT) "Direct" else "Redirect"}: ${describe(e)}$route")
            }
            if (!owner.isBinderAlive || !inPstnCall()) break
        }
        return rejected(owner, failure(errors.joinToString("; ")))
    }

    @Synchronized
    fun flush(owner: IBinder): Boolean {
        val session = active?.takeIf { it.owner == owner } ?: return false
        return try {
            session.flush()
            true
        } catch (e: Exception) {
            finish(session, "Uplink flush failed: ${describe(e)}")
            false
        }
    }

    @Synchronized
    fun stop(owner: IBinder, reason: String = "Stopped.") {
        active?.takeIf { it.owner == owner }?.let { finish(it, reason) }
    }

    @Synchronized
    fun stopAll() {
        active?.let { finish(it, "Helper released.") }
    }

    @Synchronized
    fun stats(owner: IBinder): Bundle {
        return active?.takeIf { it.owner == owner }?.snapshot(true, "")
            ?: if (lastOwner == owner && lastStats != null) Bundle(lastStats!!)
            else failure("No call audio session for this owner.")
    }

    private fun rejected(owner: IBinder, result: Bundle): Bundle {
        result.putBoolean("active", false)
        lastOwner = owner
        lastStats = Bundle(result)
        return result
    }

    private fun start(backend: Int, owner: IBinder): Bundle {
        var record: AudioRecord? = null
        var track: AudioTrack? = null
        var fromCall: Array<ParcelFileDescriptor>? = null
        var toCall: Array<ParcelFileDescriptor>? = null
        var session: Session? = null
        val playRate = selectPlayRate(backend)
        try {
            val trackFactory: () -> AudioTrack = {
                val built = if (backend == DIRECT) {
                    trackBuilder(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                        playRate,
                    ).build().also { t ->
                        val tx = checkNotNull(telephonyDevice(AudioManager.GET_DEVICES_OUTPUTS)) {
                            "Telephony uplink device is unavailable."
                        }
                        check(t.setPreferredDevice(tx)) { "Telephony uplink routing was rejected." }
                    }
                } else {
                    RedirectApi().track { attrs -> trackBuilder(attrs, playRate) }
                }
                check(built.state == AudioTrack.STATE_INITIALIZED) { "Uplink AudioTrack failed to initialize." }
                built.play()
                check(built.playState == AudioTrack.PLAYSTATE_PLAYING) { "Uplink AudioTrack did not start." }
                built
            }
            record = if (backend == DIRECT) {
                recordBuilder().setAudioSource(MediaRecorder.AudioSource.VOICE_DOWNLINK).build()
            } else {
                RedirectApi().record(recordBuilder())
            }
            track = trackFactory()
            check(record.state == AudioRecord.STATE_INITIALIZED) { "Downlink AudioRecord failed to initialize." }
            check(record.audioSource == MediaRecorder.AudioSource.VOICE_DOWNLINK) {
                "Recorder is not using VOICE_DOWNLINK."
            }
            fromCall = ParcelFileDescriptor.createPipe()
            toCall = ParcelFileDescriptor.createPipe()
            nonBlocking(fromCall[1].fileDescriptor)
            nonBlocking(toCall[0].fileDescriptor)
            val created = Session(owner, backend, playRate, record, track, trackFactory, fromCall[1], toCall[0])
            session = created
            owner.linkToDeath(created.death, 0)
            check(inPstnCall() && owner.isBinderAlive) { "Cellular call or owner ended." }
            created.requireCallMicrophoneMute()
            record.startRecording()
            check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Downlink recording did not start." }
            created.establishRoute()
            active = created
            lastOwner = null
            lastStats = null
            created.launch()
            return Bundle().apply {
                putBoolean("ready", true)
                putBoolean("active", true)
                putString("reason", "")
                putInt("mode", backend)
                putInt("captureRate", CAPTURE_RATE)
                putInt("playRate", playRate)
                putParcelable("downlink", fromCall[0])
                putParcelable("uplink", toCall[1])
            }
        } catch (e: Exception) {
            if (active === session) active = null
            val route = session?.route() ?: routeSummary(record, track)
            if (session != null) {
                session.release()
                lastOwner = owner
                lastStats = session.snapshot(false, describe(e))
            } else {
                runCatching { record?.release() }
                runCatching { track?.release() }
            }
            fromCall?.forEach { runCatching { it.close() } }
            toCall?.forEach { runCatching { it.close() } }
            throw StartFailure(describe(e), route, e)
        }
    }

    @Synchronized
    private fun finish(session: Session, reason: String) {
        if (active !== session) return
        session.release()
        lastOwner = session.owner
        lastStats = session.snapshot(false, reason)
        active = null
    }

    private class StartFailure(message: String, val route: String, cause: Throwable) : Exception(message, cause)

    private fun routeSummary(record: AudioRecord?, track: AudioTrack?): String = runCatching {
        val rx = record?.routedDevice
        val tx = track?.routedDevice
        val pstnTx = if (tx?.type == AudioDeviceInfo.TYPE_TELEPHONY) "" else
            telephonyDevice(AudioManager.GET_DEVICES_OUTPUTS).let {
                ", telephony tx " + routeDevice(it?.type, it?.productName, it?.sampleRates)
            }
        "rx " + routeDevice(rx?.type, rx?.productName, rx?.sampleRates) + " ${record?.sampleRate ?: -1}Hz, " +
            "tx " + routeDevice(tx?.type, tx?.productName, tx?.sampleRates) + " ${track?.sampleRate ?: -1}Hz" + pstnTx
    }.getOrElse { "route unreadable (${it.javaClass.simpleName})" }

    private inner class Session(
        val owner: IBinder,
        private val backend: Int,
        private val playRate: Int,
        private val record: AudioRecord,
        private var track: AudioTrack,
        private val trackFactory: () -> AudioTrack,
        private val down: ParcelFileDescriptor,
        private val up: ParcelFileDescriptor,
    ) {
        private val io = Any()
        private var closed = false
        private var downBytes = 0L
        private var upBytes = 0L
        private var downPeak = 0
        private var rxDevice = -1
        private var txDevice = -1
        private var clientSilenced = false
        private var silencedSinceMs = -1L
        private var downSize = 0
        private var downOffset = 0
        private var upSize = 0
        private var upOffset = 0
        private var downStalledSince = 0L
        private var routeMissingSince = 0L
        private var zeroWriteSinceMs = -1L
        private var rebuildCount = 0L
        private var lastRebuildAtMs = -1L
        private val downBuffer = ByteArray(CAPTURE_RATE / 50 * 2)
        private val upBuffer = ByteArray(playRate / 50 * 2)
        private val checkUp = StructPollfd().apply { fd = up.fileDescriptor }
        private val checkDown = StructPollfd().apply { fd = down.fileDescriptor }
        private val descriptors = arrayOf(checkUp, checkDown)
        val death = IBinder.DeathRecipient { finish(this, "Call audio owner died.") }

        private val skipHandsetMicMute: Boolean =
            DeviceProfile.family(Build.MANUFACTURER, Build.BRAND, Build.PRODUCT).callMuteSilencesInjectedUplink

        fun route(): String = routeSummary(record, track)

        fun requireCallMicrophoneMute() {
            if (skipHandsetMicMute) return
            check(manager.isMicrophoneMute) { "Telecom has not muted the handset microphone." }
        }

        fun establishRoute() {
            primePlayback(startup = true)
            val deadline = SystemClock.elapsedRealtime() + ROUTE_TIMEOUT_MS
            while (true) {
                check(!closed && owner.isBinderAlive && inPstnCall()) { "Cellular call or owner ended." }
                requireCallMicrophoneMute()
                updateRoutes(checkDevices = false)
                requireTelephonyRoutes(rxDevice, -1)
                if (txDevice == AudioDeviceInfo.TYPE_TELEPHONY || (backend == REDIRECT && txDevice < 0)) return
                val remaining = deadline - SystemClock.elapsedRealtime()
                check(remaining > 0L) { "Uplink telephony route was not confirmed (txDevice=$txDevice)." }
                SystemClock.sleep(minOf(20L, remaining))
            }
        }

        private fun primePlayback(startup: Boolean = false) {
            val initialFrames = if (Build.VERSION.SDK_INT >= 31) {
                track.setStartThresholdInFrames(minOf(playRate / 50, track.bufferSizeInFrames).coerceAtLeast(1))
            } else {
                track.bufferSizeInFrames
            }
            val silence = ByteArray(initialFrames.coerceIn(1, playRate / 4) * 2)
            val deadline = SystemClock.elapsedRealtime() + 120L
            var offset = 0
            while (offset < silence.size) {
                check(!closed && owner.isBinderAlive && inPstnCall()) { "Cellular call or owner ended." }
                requireCallMicrophoneMute()
                if (!startup) updateRoutes()
                val written = track.write(silence, offset, silence.size - offset, AudioTrack.WRITE_NON_BLOCKING)
                check(written >= 0) { "Uplink prime write failed ($written)." }
                offset += written
                if (offset == silence.size) return
                val remaining = deadline - SystemClock.elapsedRealtime()
                check(remaining > 0L) { "Uplink track did not accept initial silence." }
                if (written == 0) SystemClock.sleep(minOf(5L, remaining))
            }
        }

        private fun updateRoutes(checkDevices: Boolean = true) {
            rxDevice = record.routedDevice?.type ?: -1
            txDevice = track.routedDevice?.type ?: -1
            val silenced = runCatching { record.activeRecordingConfiguration?.isClientSilenced == true }.getOrDefault(false)
            clientSilenced = silenced
            val now = SystemClock.elapsedRealtime()
            if (silenced) {
                if (silencedSinceMs < 0L) silencedSinceMs = now
                check(now - silencedSinceMs < MAX_CAPTURE_SILENCED_MS) {
                    "Android silenced cellular downlink capture (check OEM auto call recording)."
                }
            } else {
                silencedSinceMs = -1L
            }
            if (checkDevices) requireTelephonyRoutes(rxDevice, txDevice)
        }

        fun launch() {
            Thread({
                runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) }
                var reason = "Cellular audio ended."
                var checkedAt = 0L
                try {
                    while (true) {
                        val now = SystemClock.elapsedRealtime()
                        val progressed = synchronized(io) {
                            if (closed) return@Thread
                            if (now - checkedAt >= DEVICE_CHECK_MS) {
                                check(inPstnCall()) { "Cellular audio mode ended." }
                                if (!skipHandsetMicMute) {
                                    check(manager.isMicrophoneMute) { "Handset microphone was unmuted." }
                                }
                                updateRoutes()
                                checkPlaybackHealth(now)
                                checkedAt = now
                            }
                            pump(now)
                        }
                        if (!progressed) SystemClock.sleep(5)
                    }
                } catch (e: Exception) {
                    reason = describe(e)
                } finally {
                    finish(this, reason)
                }
            }, "mosen-cellular-pcm").apply { isDaemon = true }.start()
        }

        private fun pump(now: Long): Boolean {
            Os.poll(descriptors, 0)
            check(descriptors.none { (it.revents.toInt() and PIPE_CLOSED) != 0 }) { "Call PCM pipe closed." }
            var progressed = false

            if (downOffset == downSize) {
                val count = record.read(downBuffer, 0, downBuffer.size, AudioRecord.READ_NON_BLOCKING)
                check(count >= 0) { "Downlink read failed ($count)." }
                if (count > 0) {
                    downPeak = maxOf(downPeak, pcmPeak(downBuffer, count))
                    downOffset = 0
                    downSize = count
                }
            }
            if (downOffset < downSize) {
                val count = noWouldBlock {
                    Os.write(down.fileDescriptor, downBuffer, downOffset, downSize - downOffset)
                }
                downBytes += count
                downOffset += count
                progressed = count > 0
                if (progressed) {
                    downStalledSince = 0L
                } else if (downStalledSince == 0L) {
                    downStalledSince = now
                } else {
                    check(now - downStalledSince < MAX_CAPTURE_STALL_MS) { "Downlink consumer stopped draining audio." }
                }
            }

            if (!playbackRouteReady()) {
                zeroWriteSinceMs = -1L
                if (routeMissingSince == 0L) routeMissingSince = now
                check(txDevice < 0 && now - routeMissingSince < ROUTE_TIMEOUT_MS) {
                    "Uplink did not route to telephony (txDevice=$txDevice)."
                }
                return progressed
            }
            routeMissingSince = 0L

            if (upSize - upOffset < 2) {
                val tail = upSize - upOffset
                if (tail == 1) upBuffer[0] = upBuffer[upOffset]
                upOffset = 0
                upSize = tail + noWouldBlock { Os.read(up.fileDescriptor, upBuffer, tail, upBuffer.size - tail) }
            }
            val sampleBytes = (upSize - upOffset) and -2
            if (sampleBytes > 0) {
                val count = track.write(upBuffer, upOffset, sampleBytes, AudioTrack.WRITE_NON_BLOCKING)
                check(count >= 0) { "Uplink write failed ($count)." }
                if (count == 0) {
                    if (zeroWriteSinceMs < 0L) zeroWriteSinceMs = now
                    check(now - zeroWriteSinceMs < MAX_UPLINK_WRITE_STALL_MS) {
                        "Uplink playback stopped accepting audio."
                    }
                } else {
                    zeroWriteSinceMs = -1L
                    upOffset += count
                    upBytes += count
                    progressed = true
                }
            }
            return progressed
        }

        private fun checkPlaybackHealth(now: Long) {
            if (zeroWriteSinceMs >= 0L && now - zeroWriteSinceMs >= ZERO_REBUILD_MS && upSize > upOffset) {
                if (lastRebuildAtMs >= 0L && now - lastRebuildAtMs < 1_000L) return
                check(rebuildCount < 3) { "Uplink playback stalled repeatedly." }
                rebuildCount += 1
                lastRebuildAtMs = now
                zeroWriteSinceMs = -1L
                runCatching { track.stop() }
                runCatching { track.flush() }
                runCatching { track.release() }
                upOffset = 0
                upSize = 0
                val scratch = ByteArray(4096)
                var dropped = 0
                while (dropped < MAX_FLUSH_BYTES) {
                    val n = noWouldBlock { Os.read(up.fileDescriptor, scratch, 0, scratch.size) }
                    if (n <= 0) break
                    dropped += n
                }
                track = trackFactory()
                txDevice = -1
                primePlayback()
                updateRoutes()
            }
        }

        fun flush() {
            synchronized(io) {
                check(!closed)
                zeroWriteSinceMs = -1L
                upOffset = 0
                upSize = 0
                val scratch = ByteArray(4096)
                var drained = 0
                do {
                    val n = noWouldBlock { Os.read(up.fileDescriptor, scratch, 0, scratch.size) }
                    drained += n
                    check(drained <= MAX_FLUSH_BYTES) { "Uplink writer kept sending during flush." }
                } while (n > 0)
                track.pause()
                track.flush()
                txDevice = -1
                track.play()
                primePlayback()
            }
        }

        private fun playbackRouteReady(): Boolean = backend == REDIRECT || txDevice == AudioDeviceInfo.TYPE_TELEPHONY

        fun snapshot(alive: Boolean, reason: String): Bundle = synchronized(io) {
            Bundle().apply {
                putBoolean("active", alive)
                putString("reason", reason)
                putInt("mode", backend)
                putLong("downBytes", downBytes)
                putLong("upBytes", upBytes)
                putInt("downPeak", downPeak)
                putInt("rxDevice", rxDevice)
                putInt("txDevice", txDevice)
                putBoolean("clientSilenced", clientSilenced)
                putLong("rebuilds", rebuildCount)
            }
        }

        fun release() = synchronized(io) {
            if (closed) return@synchronized
            closed = true
            runCatching { owner.unlinkToDeath(death, 0) }
            runCatching { down.close() }
            runCatching { up.close() }
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.release() }
            runCatching { record.stop() }
            runCatching { record.release() }
        }
    }

    private fun telephonyDevice(direction: Int): AudioDeviceInfo? =
        manager.getDevices(direction).firstOrNull { it.type == AudioDeviceInfo.TYPE_TELEPHONY }

    private fun inPstnCall() = manager.mode == AudioManager.MODE_IN_CALL

    private fun granted(name: String) =
        context.checkSelfPermission("android.permission.$name") == PackageManager.PERMISSION_GRANTED

    private fun recordBuilder() = AudioRecord.Builder().apply {
        if (Build.VERSION.SDK_INT >= 31) setContext(context)
        setAudioFormat(format(CAPTURE_RATE, AudioFormat.CHANNEL_IN_MONO))
        val minimum = AudioRecord.getMinBufferSize(
            CAPTURE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        check(minimum > 0) { "16 kHz downlink PCM format is unavailable." }
        setBufferSizeInBytes(maxOf(minimum, CAPTURE_RATE / 10 * 2))
    }

    private fun selectPlayRate(backend: Int): Int {
        if (backend == REDIRECT) return PLAY_RATE
        val supported = telephonyDevice(AudioManager.GET_DEVICES_OUTPUTS)?.sampleRates
        if (supported == null || supported.isEmpty()) return 16000
        return when {
            16000 in supported -> 16000
            24000 in supported -> 24000
            48000 in supported -> 48000
            8000 in supported -> 8000
            else -> supported.maxOrNull() ?: 16000
        }
    }

    private fun trackBuilder(attributes: AudioAttributes, sampleRate: Int) = AudioTrack.Builder().apply {
        if (Build.VERSION.SDK_INT >= 34) setContext(context)
        setAudioAttributes(attributes)
        setAudioFormat(format(sampleRate, AudioFormat.CHANNEL_OUT_MONO))
        setTransferMode(AudioTrack.MODE_STREAM)
        val minimum = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        check(minimum > 0) { "$sampleRate Hz uplink PCM format is unavailable." }
        setBufferSizeInBytes(maxOf(minimum, sampleRate / 20 * 2))
    }

    private class RedirectApi {
        private val integer = Int::class.javaPrimitiveType!!
        private val pstn = AudioManager::class.java.getField("CALL_REDIRECT_PSTN").getInt(null)
        private val usage = AudioAttributes::class.java.getField("USAGE_CALL_ASSISTANT").getInt(null)
        private val systemUsage = AudioAttributes.Builder::class.java.getMethod("setSystemUsage", integer)
        private val capturePreset = AudioAttributes.Builder::class.java.getMethod("setInternalCapturePreset", integer)
        private val recordAttributes = AudioRecord.Builder::class.java.getMethod("setAudioAttributes", AudioAttributes::class.java)
        private val recordMode = AudioRecord.Builder::class.java.getMethod("setCallRedirectionMode", integer)
        private val trackMode = AudioTrack.Builder::class.java.getMethod("setCallRedirectionMode", integer)

        fun record(builder: AudioRecord.Builder): AudioRecord {
            val attr = AudioAttributes.Builder()
            capturePreset.invoke(attr, MediaRecorder.AudioSource.VOICE_DOWNLINK)
            recordAttributes.invoke(builder, attr.build())
            recordMode.invoke(builder, pstn)
            return builder.build()
        }

        fun track(builder: (AudioAttributes) -> AudioTrack.Builder): AudioTrack {
            val attr = AudioAttributes.Builder().setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            systemUsage.invoke(attr, usage)
            val playback = builder(attr.build())
            trackMode.invoke(playback, pstn)
            return playback.build()
        }
    }

    companion object {
        const val AUTO = 0
        const val DIRECT = 1
        const val REDIRECT = 2
        const val CAPTURE_RATE = 16000
        const val PLAY_RATE = 24000
        private const val DEVICE_CHECK_MS = 100L
        private const val ROUTE_TIMEOUT_MS = 700L
        private const val MAX_CAPTURE_STALL_MS = 500L
        private const val MAX_CAPTURE_SILENCED_MS = 2_000L
        private const val MAX_UPLINK_WRITE_STALL_MS = 1_500L
        private const val ZERO_REBUILD_MS = 600L
        private const val MAX_FLUSH_BYTES = 256 * 1024
        private val PIPE_CLOSED get() = OsConstants.POLLERR or OsConstants.POLLHUP or OsConstants.POLLNVAL

        private fun requireTelephonyRoutes(rxDevice: Int, txDevice: Int) {
            check(rxDevice < 0 || rxDevice == AudioDeviceInfo.TYPE_TELEPHONY) {
                "Downlink unexpectedly routed to device type $rxDevice."
            }
            check(txDevice < 0 || txDevice == AudioDeviceInfo.TYPE_TELEPHONY) {
                "Uplink unexpectedly routed to device type $txDevice."
            }
        }

        internal fun routeDevice(type: Int?, name: CharSequence?, rates: IntArray?): String {
            if (type == null) return "none"
            val label = name?.toString()?.trim()?.take(32)?.takeIf { it.isNotEmpty() }?.let { " '$it'" }.orEmpty()
            val supported = rates?.takeIf { it.isNotEmpty() }?.joinToString("/")?.let { " ${it}Hz" } ?: " any rate"
            return "type $type$label$supported"
        }

        private fun candidates(mode: Int, direct: Boolean, redirect: Boolean): List<Int> = when (mode) {
            AUTO -> buildList {
                if (direct) add(DIRECT)
                if (redirect) add(REDIRECT)
            }
            DIRECT -> if (direct) listOf(DIRECT) else emptyList()
            REDIRECT -> if (redirect) listOf(REDIRECT) else emptyList()
            else -> emptyList()
        }

        private fun format(rate: Int, mask: Int) = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(rate)
            .setChannelMask(mask)
            .build()

        private fun nonBlocking(fd: FileDescriptor) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) error("Non-blocking pipes need Android 11+.")
            val flags = Os.fcntlInt(fd, OsConstants.F_GETFL, 0)
            Os.fcntlInt(fd, OsConstants.F_SETFL, flags or OsConstants.O_NONBLOCK)
        }

        private inline fun noWouldBlock(block: () -> Int): Int = try {
            block()
        } catch (e: ErrnoException) {
            if (e.errno == OsConstants.EAGAIN || e.errno == OsConstants.EINTR) 0 else throw e
        }

        internal fun pcmPeak(bytes: ByteArray, length: Int): Int {
            var max = 0
            for (i in 0 until length - 1 step 2) {
                val sample = (bytes[i].toInt() and 255) or (bytes[i + 1].toInt() shl 8)
                max = maxOf(max, abs(sample))
            }
            return max
        }

        private fun failure(reason: String) = Bundle().apply {
            putBoolean("ready", false)
            putBoolean("active", false)
            putString("reason", reason)
        }

        private fun describe(error: Throwable): String {
            val cause = (error as? InvocationTargetException)?.targetException ?: error
            return cause.message ?: cause.javaClass.simpleName
        }
    }
}
