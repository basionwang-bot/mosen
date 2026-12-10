package com.mosen.phone

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import android.util.Log
import com.mosen.phone.shell.DigitalCallPipes
import com.mosen.phone.shell.ShellCallAudio
import com.mosen.phone.shell.ShellHelperClient
import com.mosen.phone.shell.WavPcmDecoder
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Lightweight 16 kHz telephony downlink voice-band preprocessor:
 * 1. 180 Hz 1-pole high-pass filter removes carrier DC offset, wind rumble, and low-end hum.
 * 2. Adaptive noise-floor soft gate smoothly attenuates steady background hiss (-15 dB) while
 *    keeping natural human speech intact (instant attack, 240 ms hold release) so server_vad
 *    closes turns crisply and never hallucinates on room/line noise.
 */
internal class TelephonyNoiseFilter {
    private var prevIn = 0f
    private var prevOut = 0f
    private var noiseFloor = 0.004f
    private var currentGain = 1f
    private var holdFrames = 0

    fun processInPlace(pcm16le: ByteArray, length: Int = pcm16le.size): Float {
        if (length < 2) return 0f
        val samples = length / 2
        val filtered = FloatArray(samples)
        var energy = 0.0
        for (i in 0 until samples) {
            val lo = pcm16le[i * 2].toInt() and 0xFF
            val hi = pcm16le[i * 2 + 1].toInt()
            val x = ((hi shl 8) or lo).toShort().toFloat() / 32768f
            // 180 Hz high-pass at 16 kHz: y[n] = alpha * (y[n-1] + x[n] - x[n-1])
            val y = HPF_ALPHA * (prevOut + x - prevIn)
            prevIn = x
            prevOut = y
            filtered[i] = y
            energy += (y * y).toDouble()
        }
        val rms = sqrt(energy / samples.coerceAtLeast(1)).toFloat()
        val speechThreshold = maxOf(MIN_SPEECH_RMS, noiseFloor * 1.95f)
        if (rms >= speechThreshold) {
            holdFrames = HOLD_FRAME_COUNT
        } else {
            // Update ambient noise floor slowly during non-speech frames.
            noiseFloor = (noiseFloor * 0.94f + rms * 0.06f).coerceIn(0.0015f, 0.022f)
            if (holdFrames > 0) holdFrames -= 1
        }
        val targetGain = if (holdFrames > 0) 1.0f else GATE_FLOOR_GAIN
        // Fast attack (instant open on speech), smooth decay on quiet tail.
        val step = if (targetGain > currentGain) 0.72f else 0.25f
        for (i in 0 until samples) {
            currentGain += (targetGain - currentGain) * step
            val outSample = (filtered[i] * currentGain * 32767f)
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            pcm16le[i * 2] = (outSample and 0xFF).toByte()
            pcm16le[i * 2 + 1] = ((outSample ushr 8) and 0xFF).toByte()
        }
        return (rms * 5.0f).coerceIn(0f, 1f)
    }

    fun reset() {
        prevIn = 0f
        prevOut = 0f
        noiseFloor = 0.004f
        currentGain = 1f
        holdFrames = 0
    }

    companion object {
        private const val HPF_ALPHA = 0.932f
        private const val MIN_SPEECH_RMS = 0.0105f
        private const val GATE_FLOOR_GAIN = 0.16f // ~ -16 dB soft noise floor
        private const val HOLD_FRAME_COUNT = 6 // 6 * 40ms = 240ms natural speech tail hold
    }
}

/**
 * Dual-mode low-latency Android voice engine:
 * 1. **Pure-Digital Silent Mode (UID 2000 shell helper)**:
 *    - Captures callee voice directly from cellular VOICE_DOWNLINK (16 kHz PCM16LE mono) through
 *      [TelephonyNoiseFilter] with zero AI self-echo, enabling continuous full-duplex ASR.
 *    - Streams live binary PCM chunks from Realtime TTS directly into TELEPHONY_TX / PSTN redirect
 *      pipe with ~250ms first-syllable latency and <20ms barge-in flush.
 * 2. **Speakerphone / Simulation Fallback Mode**:
 *    - Supports both streaming binary PCM via low-latency [AudioTrack] and legacy WAV/TTS fallback.
 */
class CallAudioController(
    private val context: Context,
    private val onPcmFrame: (ByteArray) -> Unit,
    private val onRmsLevel: (Float) -> Unit,
    private val onSpeakingChanged: (Boolean) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val capturing = AtomicBoolean(false)
    private val speaking = AtomicBoolean(false)
    private val pausedForHandoff = AtomicBoolean(false)
    private val playbackGen = AtomicLong(0L)
    @Volatile private var acousticGuardUntilMs = 0L
    private val noiseFilter = TelephonyNoiseFilter()

    // Digital UID 2000 bridge state
    @Volatile private var digitalPipes: DigitalCallPipes? = null
    @Volatile private var digitalDownStream: InputStream? = null
    @Volatile private var digitalUpStream: OutputStream? = null
    private val digitalUpLock = Any()
    private var digitalDownThread: Thread? = null
    private var digitalUpThread: Thread? = null

    // Live binary PCM streaming playback state (shared across digital & speaker modes)
    private sealed class StreamQueueItem {
        data class Pcm(val data: ByteArray) : StreamQueueItem()
        data class Eof(val onDone: () -> Unit) : StreamQueueItem()
    }
    @Volatile private var activeStreamTurnId: String? = null
    @Volatile private var activeStreamQueue: LinkedBlockingQueue<StreamQueueItem>? = null
    @Volatile private var activeStreamSampleRate: Int = 24_000
    @Volatile private var streamSpeakerTrack: AudioTrack? = null

    // Speakerphone fallback state
    private var audioRecord: AudioRecord? = null
    private var captureThread: Thread? = null
    private var mediaPlayer: MediaPlayer? = null
    private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false
    private val pendingSpeechCallbacks = mutableMapOf<String, () -> Unit>()
    private val synthLatches = mutableMapOf<String, CountDownLatch>()

    private var savedMusicVolume: Int? = null
    private var savedCallVolume: Int? = null
    private var focusRequest: AudioFocusRequest? = null

    val isDigitalActive: Boolean
        get() = digitalPipes != null

    init {
        initTts()
    }

    private fun initTts() {
        try {
            tts = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val res = tts?.setLanguage(Locale.SIMPLIFIED_CHINESE)
                    if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                        tts?.setLanguage(Locale.getDefault())
                    }
                    tts?.setAudioAttributes(mediaSpeechAttributes())
                    tts?.setSpeechRate(1.04f)
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            if (utteranceId?.startsWith(SYNTH_FILE_PREFIX) == true) return
                            markSpeaking(true)
                        }

                        override fun onDone(utteranceId: String?) {
                            if (utteranceId?.startsWith(SYNTH_FILE_PREFIX) == true) {
                                synchronized(synthLatches) { synthLatches.remove(utteranceId) }?.countDown()
                                return
                            }
                            finishSpeakingAfterTail(utteranceId)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            if (utteranceId?.startsWith(SYNTH_FILE_PREFIX) == true) {
                                synchronized(synthLatches) { synthLatches.remove(utteranceId) }?.countDown()
                                return
                            }
                            finishSpeakingAfterTail(utteranceId)
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            Log.w(TAG, "System TTS error=$errorCode id=$utteranceId")
                            if (utteranceId?.startsWith(SYNTH_FILE_PREFIX) == true) {
                                synchronized(synthLatches) { synthLatches.remove(utteranceId) }?.countDown()
                                return
                            }
                            finishSpeakingAfterTail(utteranceId)
                        }
                    })
                    ttsReady = true
                }
            }
        } catch (err: Throwable) {
            Log.w(TAG, "System TTS init threw: ${err.message}")
            ttsReady = false
        }
    }

    private fun mediaSpeechAttributes(): AudioAttributes {
        return AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }

    private fun markSpeaking(active: Boolean) {
        speaking.set(active)
        if (!active && !isDigitalActive) {
            acousticGuardUntilMs = System.currentTimeMillis() + ACOUSTIC_TAIL_GUARD_MS
        }
        onSpeakingChanged(active)
    }

    private fun finishSpeakingAfterTail(utteranceId: String?) {
        markSpeaking(false)
        val callback = synchronized(pendingSpeechCallbacks) {
            if (utteranceId != null) pendingSpeechCallbacks.remove(utteranceId) else null
        }
        if (callback != null) {
            mainHandler.postDelayed({ callback() }, ACOUSTIC_TAIL_GUARD_MS)
        }
    }

    /**
     * Starts full-duplex pure-digital cellular capture & playback over UID 2000 pipes.
     */
    fun startDigitalBridge(pipes: DigitalCallPipes) {
        stopCapture()
        stopDigitalBridge()
        pausedForHandoff.set(false)
        noiseFilter.reset()
        digitalPipes = pipes
        val downStream = ParcelFileDescriptor.AutoCloseInputStream(pipes.downlink)
        val upStream = ParcelFileDescriptor.AutoCloseOutputStream(pipes.uplink)
        digitalDownStream = downStream
        digitalUpStream = upStream
        capturing.set(true)

        val modeLabel = if (pipes.mode == ShellCallAudio.DIRECT) "DIRECT" else "REDIRECT"
        Log.i(TAG, "Digital silent bridge started: mode=$modeLabel capture=${pipes.captureRate}Hz play=${pipes.playRate}Hz")

        digitalDownThread = thread(start = true, name = "MosenDigitalDownlink") {
            val buf = ByteArray(FRAME_BYTES)
            var filled = 0
            var lastLogMs = System.currentTimeMillis()
            var peakRms = 0f
            var totalBytes = 0L
            try {
                while (capturing.get() && digitalPipes === pipes) {
                    val read = downStream.read(buf, filled, buf.size - filled)
                    if (read < 0) break
                    if (read == 0) continue
                    filled += read
                    if (filled == buf.size) {
                        totalBytes += filled
                        val chunk = buf.copyOf()
                        filled = 0
                        if (pausedForHandoff.get()) continue
                        val rms = noiseFilter.processInPlace(chunk, chunk.size)
                        if (rms > peakRms) peakRms = rms
                        val now = System.currentTimeMillis()
                        if (now - lastLogMs >= 4_000L) {
                            Log.i(TAG, "Digital RX active: totalBytes=$totalBytes peakRms=${"%.3f".format(peakRms)}")
                            peakRms = 0f
                            lastLogMs = now
                        }
                        if (!speaking.get()) {
                            onRmsLevel(rms)
                        }
                        onPcmFrame(chunk)
                    }
                }
            } catch (err: Throwable) {
                if (capturing.get()) {
                    Log.w(TAG, "Digital downlink reader stopped: ${err.message}")
                }
            } finally {
                onRmsLevel(0f)
            }
        }
    }

    fun stopDigitalBridge(reason: String = "Call ended.") {
        val pipes = digitalPipes ?: return
        val stats = ShellHelperClient.callAudioStats(pipes.owner)
        if (stats != null) {
            Log.i(
                TAG,
                "Digital call stats before close: mode=${stats.getInt("mode")} downBytes=${stats.getLong("downBytes")} " +
                    "upBytes=${stats.getLong("upBytes")} downPeak=${stats.getInt("downPeak")} " +
                    "rxDevice=${stats.getInt("rxDevice")} txDevice=${stats.getInt("txDevice")} " +
                    "silenced=${stats.getBoolean("clientSilenced")} reason=${stats.getString("reason")}",
            )
        }
        playbackGen.incrementAndGet()
        activeStreamTurnId = null
        activeStreamQueue?.clear()
        activeStreamQueue = null
        capturing.set(false)
        digitalPipes = null
        digitalUpThread?.interrupt()
        digitalUpThread = null
        runCatching { digitalDownStream?.close() }
        runCatching { digitalUpStream?.close() }
        digitalDownStream = null
        digitalUpStream = null
        digitalDownThread = null
        ShellHelperClient.stopCallAudio(pipes.owner, reason)
        markSpeaking(false)
        onRmsLevel(0f)
    }

    /**
     * Begins a real-time binary PCM streaming turn from the backend Realtime TTS WebSocket.
     * Plays each incoming chunk immediately into TELEPHONY_TX (digital silent mode) or a low-latency
     * AudioTrack (simulated/speaker fallback) with zero temp-file or whole-sentence waiting.
     */
    fun startStreamingTurn(turnId: String, srcSampleRate: Int) {
        if (pausedForHandoff.get()) return
        val gen = playbackGen.incrementAndGet()
        digitalUpThread?.interrupt()
        stopLegacyPlaybackOnly()

        val pipes = digitalPipes
        if (pipes != null) {
            ShellHelperClient.flushCallAudio(pipes.owner)
        } else {
            releaseStreamSpeakerTrack()
            requestTransientDuckFocus()
        }

        val queue = LinkedBlockingQueue<StreamQueueItem>()
        activeStreamTurnId = turnId
        activeStreamSampleRate = srcSampleRate
        activeStreamQueue = queue
        markSpeaking(true)

        digitalUpThread = thread(start = true, name = "MosenStreamingPcmOut") {
            var completedCallback: (() -> Unit)? = null
            var localTrack: AudioTrack? = null
            try {
                val targetRate = pipes?.playRate ?: srcSampleRate
                val bytesPerSec = targetRate * 2
                val frameBytes = (targetRate / 50) * 2 // 20ms frame
                if (pipes == null) {
                    val minBuf = AudioTrack.getMinBufferSize(
                        targetRate,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                    ).coerceAtLeast(frameBytes * 4)
                    localTrack = AudioTrack.Builder()
                        .setAudioAttributes(mediaSpeechAttributes())
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(targetRate)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build(),
                        )
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .setBufferSizeInBytes(maxOf(minBuf, targetRate / 10 * 2))
                        .build()
                    streamSpeakerTrack = localTrack
                    localTrack.play()
                }

                var streamClockStartMs = 0L
                var totalOutBytes = 0L
                while (playbackGen.get() == gen && !pausedForHandoff.get()) {
                    val item = queue.poll(12, TimeUnit.SECONDS) ?: break
                    if (playbackGen.get() != gen || pausedForHandoff.get()) break
                    when (item) {
                        is StreamQueueItem.Pcm -> {
                            val outPcm = if (srcSampleRate == targetRate) {
                                item.data
                            } else {
                                WavPcmDecoder.resampleMonoPcm16(item.data, srcSampleRate, 1, targetRate)
                            }
                            if (outPcm.isEmpty()) continue
                            if (streamClockStartMs == 0L) {
                                streamClockStartMs = SystemClock.elapsedRealtime()
                            }
                            if (pipes != null) {
                                val up = digitalUpStream ?: break
                                var off = 0
                                while (off < outPcm.size && playbackGen.get() == gen && digitalPipes === pipes && !pausedForHandoff.get()) {
                                    val len = minOf(frameBytes, outPcm.size - off)
                                    synchronized(digitalUpLock) {
                                        up.write(outPcm, off, len)
                                        up.flush()
                                    }
                                    onRmsLevel(computeRmsSlice(outPcm, off, len))
                                    off += len
                                    totalOutBytes += len
                                    val expectedMs = (totalOutBytes * 1_000L) / bytesPerSec
                                    val targetWall = streamClockStartMs + (expectedMs - 75L).coerceAtLeast(0L)
                                    val sleepMs = targetWall - SystemClock.elapsedRealtime()
                                    if (sleepMs > 2L) Thread.sleep(sleepMs)
                                }
                            } else {
                                val track = localTrack ?: break
                                var off = 0
                                while (off < outPcm.size && playbackGen.get() == gen && !pausedForHandoff.get()) {
                                    val len = minOf(frameBytes * 2, outPcm.size - off)
                                    val written = track.write(outPcm, off, len)
                                    if (written <= 0) break
                                    onRmsLevel(computeRmsSlice(outPcm, off, written))
                                    off += written
                                    totalOutBytes += written
                                }
                            }
                        }

                        is StreamQueueItem.Eof -> {
                            if (streamClockStartMs > 0L && totalOutBytes > 0L) {
                                val totalDurationMs = (totalOutBytes * 1_000L) / bytesPerSec
                                val waitRemaining = (streamClockStartMs + totalDurationMs + 95L) - SystemClock.elapsedRealtime()
                                if (waitRemaining > 0L && playbackGen.get() == gen) {
                                    Thread.sleep(waitRemaining)
                                }
                            }
                            if (playbackGen.get() == gen) {
                                completedCallback = item.onDone
                            }
                            break
                        }
                    }
                }
            } catch (_: InterruptedException) {
                // Cleanly interrupted for barge-in or hangup
            } catch (err: Throwable) {
                Log.e(TAG, "Streaming PCM playback error turn=$turnId: ${err.message}")
            } finally {
                if (localTrack != null) {
                    runCatching { localTrack.stop() }
                    runCatching { localTrack.release() }
                    if (streamSpeakerTrack === localTrack) streamSpeakerTrack = null
                }
                if (playbackGen.get() == gen) {
                    if (activeStreamTurnId == turnId) {
                        activeStreamTurnId = null
                        activeStreamQueue = null
                    }
                    markSpeaking(false)
                    onRmsLevel(0f)
                }
                completedCallback?.let { cb ->
                    val delayMs = if (pipes != null) 0L else ACOUSTIC_TAIL_GUARD_MS
                    if (delayMs > 0L) mainHandler.postDelayed({ cb() }, delayMs)
                    else mainHandler.post { cb() }
                }
            }
        }
    }

    fun feedStreamPcm(pcmChunk: ByteArray) {
        if (pcmChunk.isEmpty() || pausedForHandoff.get()) return
        activeStreamQueue?.offer(StreamQueueItem.Pcm(pcmChunk))
    }

    fun finishStreamingTurn(turnId: String, onDone: () -> Unit) {
        val queue = activeStreamQueue
        if (queue != null && activeStreamTurnId == turnId) {
            queue.offer(StreamQueueItem.Eof(onDone))
        } else {
            mainHandler.post { onDone() }
        }
    }

    /**
     * Immediately interrupts active AI speech (<20ms barge-in cutoff).
     */
    fun interruptPlayback() {
        playbackGen.incrementAndGet()
        activeStreamTurnId = null
        activeStreamQueue?.clear()
        activeStreamQueue = null
        digitalUpThread?.interrupt()
        digitalUpThread = null
        val pipes = digitalPipes
        if (pipes != null) {
            ShellHelperClient.flushCallAudio(pipes.owner)
            markSpeaking(false)
            onRmsLevel(0f)
            Log.i(TAG, "Interrupted digital uplink playback for barge-in")
        } else {
            releaseStreamSpeakerTrack()
            stopLegacyPlaybackOnly()
            markSpeaking(false)
            onRmsLevel(0f)
        }
    }

    fun prepareCallAudio(isSimulated: Boolean) {
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (savedMusicVolume == null) {
                savedMusicVolume = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            }
            if (savedCallVolume == null) {
                savedCallVolume = am.getStreamVolume(AudioManager.STREAM_VOICE_CALL)
            }
            if (isSimulated) {
                am.mode = AudioManager.MODE_NORMAL
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = true
            }
            val maxMusic = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val targetMusic = (maxMusic * 0.92f).toInt().coerceAtLeast(1)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, targetMusic, 0)

            val maxCall = am.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL)
            val targetCall = (maxCall * 0.82f).toInt().coerceAtLeast(1)
            am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, targetCall, 0)
        } catch (err: Throwable) {
            Log.w(TAG, "prepareCallAudio failed: ${err.message}")
        }
    }

    fun restoreCallAudio(isSimulated: Boolean) {
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            focusRequest?.let { am.abandonAudioFocusRequest(it) }
            focusRequest = null
            savedMusicVolume?.let { am.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0) }
            savedCallVolume?.let { am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, it, 0) }
            savedMusicVolume = null
            savedCallVolume = null
            if (isSimulated) {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = false
                am.mode = AudioManager.MODE_NORMAL
            }
        } catch (_: Throwable) {
            // ignore
        }
    }

    fun pauseForHandoff() {
        pausedForHandoff.set(true)
        stopPlayback()
        stopDigitalBridge("Owner takeover")
        stopCapture()
    }

    @SuppressLint("MissingPermission")
    fun startCapture() {
        if (isDigitalActive) return
        if (capturing.getAndSet(true)) return
        pausedForHandoff.set(false)
        noiseFilter.reset()

        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) {
            capturing.set(false)
            return
        }
        val bufferSize = maxOf(minBuf * 2, FRAME_BYTES * 4)

        val sources = listOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.DEFAULT,
        )
        var createdRecord: AudioRecord? = null
        for (source in sources) {
            val candidate = try {
                AudioRecord(
                    source,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize,
                )
            } catch (_: Throwable) {
                null
            }
            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                createdRecord = candidate
                break
            }
            candidate?.release()
        }

        val record = createdRecord
        if (record == null) {
            capturing.set(false)
            return
        }

        audioRecord = record
        try {
            record.startRecording()
        } catch (_: Throwable) {
            stopCapture()
            return
        }

        val silenceFrame = ByteArray(FRAME_BYTES)
        captureThread = thread(start = true, name = "MosenPhoneAudioCapture") {
            val buf = ByteArray(FRAME_BYTES)
            while (capturing.get()) {
                val read = try {
                    record.read(buf, 0, buf.size)
                } catch (_: Throwable) {
                    -1
                }
                if (read <= 0) continue

                val now = System.currentTimeMillis()
                val guarded = speaking.get() || pausedForHandoff.get() || now < acousticGuardUntilMs
                if (guarded) {
                    onRmsLevel(0f)
                    onPcmFrame(silenceFrame)
                    continue
                }

                val chunk = if (read == buf.size) buf.copyOf() else buf.copyOf(read)
                val rms = noiseFilter.processInPlace(chunk, chunk.size)
                onRmsLevel(rms)
                onPcmFrame(chunk)
            }
            onRmsLevel(0f)
        }
    }

    fun stopCapture() {
        if (isDigitalActive) {
            stopDigitalBridge()
            return
        }
        capturing.set(false)
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
        captureThread = null
        onRmsLevel(0f)
    }

    fun speak(
        turnId: String,
        text: String,
        audioBase64: String?,
        mimeType: String?,
        onDone: () -> Unit,
    ) {
        if (pausedForHandoff.get()) {
            onDone()
            return
        }
        val pipes = digitalPipes
        if (pipes != null) {
            speakOverDigitalUplink(pipes, turnId, text, audioBase64, mimeType, onDone)
            return
        }
        stopPlayback()
        requestTransientDuckFocus()
        if (!audioBase64.isNullOrBlank()) {
            if (playEncodedClip(turnId, audioBase64, mimeType, onDone)) {
                return
            }
        }
        speakWithSystemTts(turnId, text, onDone)
    }

    private fun speakOverDigitalUplink(
        pipes: DigitalCallPipes,
        turnId: String,
        text: String,
        audioBase64: String?,
        mimeType: String?,
        onDone: () -> Unit,
    ) {
        val gen = playbackGen.incrementAndGet()
        activeStreamTurnId = null
        activeStreamQueue?.clear()
        activeStreamQueue = null
        digitalUpThread?.interrupt()
        ShellHelperClient.flushCallAudio(pipes.owner)

        digitalUpThread = thread(start = true, name = "MosenDigitalUplink") {
            var completedNormally = false
            try {
                val pcmBytes = resolveDigitalPcm(turnId, text, audioBase64, mimeType, pipes.playRate)
                if (pcmBytes == null || pcmBytes.isEmpty() || playbackGen.get() != gen || digitalPipes !== pipes) {
                    return@thread
                }
                val stream = digitalUpStream ?: return@thread
                val bytesPerSecond = pipes.playRate * 2
                val chunkBytes = (pipes.playRate / 50) * 2
                val totalDurationMs = (pcmBytes.size * 1_000L) / bytesPerSecond

                markSpeaking(true)
                val startMs = SystemClock.elapsedRealtime()
                var offset = 0
                while (offset < pcmBytes.size && playbackGen.get() == gen && digitalPipes === pipes && !pausedForHandoff.get()) {
                    val toWrite = minOf(chunkBytes, pcmBytes.size - offset)
                    synchronized(digitalUpLock) {
                        stream.write(pcmBytes, offset, toWrite)
                        stream.flush()
                    }
                    onRmsLevel(computeRmsSlice(pcmBytes, offset, toWrite))
                    offset += toWrite

                    val expectedPlayMs = (offset * 1_000L) / bytesPerSecond
                    val targetWallMs = startMs + (expectedPlayMs - 75L).coerceAtLeast(0L)
                    val sleepMs = targetWallMs - SystemClock.elapsedRealtime()
                    if (sleepMs > 2L) Thread.sleep(sleepMs)
                }
                if (playbackGen.get() == gen && digitalPipes === pipes && !pausedForHandoff.get()) {
                    val endTargetMs = startMs + totalDurationMs + 100L
                    val remainingMs = endTargetMs - SystemClock.elapsedRealtime()
                    if (remainingMs > 0L) Thread.sleep(remainingMs)
                    completedNormally = (playbackGen.get() == gen && digitalPipes === pipes)
                }
            } catch (_: InterruptedException) {
                // Interrupted cleanly
            } catch (err: Throwable) {
                Log.e(TAG, "Digital uplink playback failed turn=$turnId: ${err.message}")
            } finally {
                if (playbackGen.get() == gen) {
                    markSpeaking(false)
                    onRmsLevel(0f)
                }
                if (completedNormally) {
                    mainHandler.post { onDone() }
                }
            }
        }
    }

    private fun resolveDigitalPcm(
        turnId: String,
        text: String,
        audioBase64: String?,
        mimeType: String?,
        targetRate: Int,
    ): ByteArray? {
        if (!audioBase64.isNullOrBlank()) {
            val raw = runCatching { Base64.decode(audioBase64, Base64.DEFAULT) }.getOrNull()
            if (raw != null) {
                val pcm = WavPcmDecoder.decodeToMonoPcm16(raw, mimeType, targetRate, context.cacheDir)
                if (pcm != null && pcm.isNotEmpty()) return pcm
            }
        }
        val engine = tts
        if (engine != null && ttsReady) {
            val id = "$SYNTH_FILE_PREFIX$turnId"
            val outFile = File(context.cacheDir, "tts_digital_$turnId.wav")
            val latch = CountDownLatch(1)
            synchronized(synthLatches) { synthLatches[id] = latch }
            try {
                val res = engine.synthesizeToFile(text, Bundle(), outFile, id)
                if (res == TextToSpeech.SUCCESS && latch.await(6, TimeUnit.SECONDS)) {
                    return WavPcmDecoder.decodeFileToMonoPcm16(outFile, targetRate)
                }
            } finally {
                synchronized(synthLatches) { synthLatches.remove(id) }
                runCatching { outFile.delete() }
            }
        }
        return null
    }

    private fun requestTransientDuckFocus() {
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(mediaSpeechAttributes())
                .build()
            focusRequest = req
            am.requestAudioFocus(req)
        } catch (_: Throwable) {
            // optional
        }
    }

    private fun playEncodedClip(
        turnId: String,
        audioBase64: String,
        mimeType: String?,
        onDone: () -> Unit,
    ): Boolean {
        return try {
            val bytes = Base64.decode(audioBase64, Base64.DEFAULT)
            val ext = when {
                mimeType?.contains("wav", ignoreCase = true) == true -> "wav"
                mimeType?.contains("ogg", ignoreCase = true) == true -> "ogg"
                else -> "mp3"
            }
            val tmpFile = File(context.cacheDir, "call_tts_$turnId.$ext")
            tmpFile.writeBytes(bytes)
            val player = MediaPlayer().apply {
                setAudioAttributes(mediaSpeechAttributes())
                setDataSource(tmpFile.absolutePath)
                setVolume(1.0f, 1.0f)
                setOnCompletionListener {
                    tmpFile.delete()
                    markSpeaking(false)
                    release()
                    if (mediaPlayer === this) mediaPlayer = null
                    mainHandler.postDelayed({ onDone() }, ACOUSTIC_TAIL_GUARD_MS)
                }
                setOnErrorListener { _, _, _ ->
                    tmpFile.delete()
                    markSpeaking(false)
                    release()
                    if (mediaPlayer === this) mediaPlayer = null
                    mainHandler.postDelayed({ onDone() }, ACOUSTIC_TAIL_GUARD_MS)
                    true
                }
                prepare()
            }
            mediaPlayer = player
            markSpeaking(true)
            player.start()
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun speakWithSystemTts(turnId: String, text: String, onDone: () -> Unit) {
        val engine = tts
        if (engine == null || !ttsReady) {
            markSpeaking(true)
            val estimatedMs = (text.length * 140L).coerceIn(1_200L, 6_000L)
            mainHandler.postDelayed({
                markSpeaking(false)
                mainHandler.postDelayed({ onDone() }, ACOUSTIC_TAIL_GUARD_MS)
            }, estimatedMs)
            return
        }
        synchronized(pendingSpeechCallbacks) {
            pendingSpeechCallbacks[turnId] = onDone
        }
        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }
        markSpeaking(true)
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, turnId)
        if (result != TextToSpeech.SUCCESS) {
            finishSpeakingAfterTail(turnId)
        }
    }

    private fun releaseStreamSpeakerTrack() {
        val t = streamSpeakerTrack
        streamSpeakerTrack = null
        if (t != null) {
            runCatching { t.pause() }
            runCatching { t.flush() }
            runCatching { t.release() }
        }
    }

    private fun stopLegacyPlaybackOnly() {
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
        runCatching { tts?.stop() }
        synchronized(pendingSpeechCallbacks) {
            pendingSpeechCallbacks.clear()
        }
    }

    fun stopPlayback() {
        playbackGen.incrementAndGet()
        activeStreamTurnId = null
        activeStreamQueue?.clear()
        activeStreamQueue = null
        digitalUpThread?.interrupt()
        digitalUpThread = null
        digitalPipes?.let { ShellHelperClient.flushCallAudio(it.owner) }
        releaseStreamSpeakerTrack()
        stopLegacyPlaybackOnly()
        markSpeaking(false)
    }

    fun release() {
        stopPlayback()
        stopDigitalBridge("Controller released")
        stopCapture()
        runCatching { tts?.shutdown() }
        tts = null
    }

    private fun computeRmsSlice(pcm16: ByteArray, offset: Int, length: Int): Float {
        if (length < 2) return 0f
        var sum = 0.0
        val count = length / 2
        var idx = offset
        val end = offset + length
        while (idx + 1 < end) {
            val lo = pcm16[idx].toInt() and 0xFF
            val hi = pcm16[idx + 1].toInt()
            val sample = ((hi shl 8) or lo).toShort().toDouble() / 32768.0
            sum += sample * sample
            idx += 2
        }
        val rms = sqrt(sum / count.coerceAtLeast(1)).toFloat()
        return (rms * 5.0f).coerceIn(0f, 1f)
    }

    companion object {
        private const val TAG = "MosenPhoneAudio"
        private const val SYNTH_FILE_PREFIX = "mosen_synth_file_"
        const val SAMPLE_RATE = 16_000
        private const val FRAME_BYTES = 1_280 // 40ms @ 16kHz 16-bit mono
        private const val ACOUSTIC_TAIL_GUARD_MS = 380L
    }
}
