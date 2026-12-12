package com.mosen.phone.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Base64
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min
import kotlin.math.sqrt

data class VoiceDictationState(
    val active: Boolean = false,
    val cancelling: Boolean = false,
    val committing: Boolean = false,
    val interimText: String = "",
    val level: Float = 0f,
    val error: String? = null,
)

/**
 * Native Kotlin port of `apps/mobile/lib/realtime-dictation.ts`.
 *
 * Uses Mosen's exact hosted realtime voice streaming protocol:
 * 1. Pre-fetches a short-lived signed ticket via `POST /api/phone-terminal/voice/stream-ticket`
 *    (authenticated by the phone's existing deviceToken — zero extra login!)
 * 2. Opens `wss://<host>/api/voice/stream` AND native 16kHz PCM16LE AudioRecord in parallel
 * 3. Buffers early 40ms frames until `start` is sent so the first syllable is never clipped
 * 4. Emits real-time audio level (0..1) and live Chinese/English `interim` transcripts
 * 5. Captures a 110ms post-release tail on commit so releasing early never chops the last word
 */
class MosenRealtimeDictation(
    private val appContext: Context,
    private val http: OkHttpClient,
    private val serverUrlProvider: () -> String,
    private val deviceTokenProvider: () -> String?,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private data class CachedTicket(
        val serverUrl: String,
        val ticket: String,
        val sampleRate: Int,
        val expiresAtMs: Long,
    )

    @Volatile private var cachedTicket: CachedTicket? = null
    @Volatile private var prefetchJob: Job? = null

    fun hasRecordPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    /** Quietly pre-warms a short-lived stream ticket so hold-to-talk connects in 0ms. */
    fun prefetchTicket() {
        val token = deviceTokenProvider()?.takeIf { it.isNotBlank() } ?: return
        val baseUrl = serverUrlProvider().trimEnd('/')
        if (baseUrl.isEmpty()) return
        val existing = cachedTicket
        if (existing != null && existing.serverUrl == baseUrl &&
            System.currentTimeMillis() + TICKET_PREFETCH_REUSE_MS < existing.expiresAtMs
        ) {
            return
        }
        if (prefetchJob?.isActive == true) return
        prefetchJob = scope.launch {
            fetchTicketOnce(baseUrl, token)?.let { cachedTicket = it }
        }
    }

    fun clearCachedTicket() {
        cachedTicket = null
    }

    fun startSession(
        onInterim: (String) -> Unit,
        onLevel: (Float) -> Unit,
        onError: (String) -> Unit,
    ): Session? {
        if (!hasRecordPermission()) {
            onError("请先允许麦克风权限后再按住说话")
            return null
        }
        val token = deviceTokenProvider()?.takeIf { it.isNotBlank() }
        if (token == null) {
            onError("请先完成 Mosen 账号配对后再使用语音")
            return null
        }
        val baseUrl = serverUrlProvider().trimEnd('/')
        if (baseUrl.isEmpty()) {
            onError("服务端地址未配置")
            return null
        }
        return Session(
            baseUrl = baseUrl,
            deviceToken = token,
            onInterim = onInterim,
            onLevel = onLevel,
            onError = onError,
        ).also { it.start() }
    }

    private fun consumeCachedTicket(baseUrl: String): CachedTicket? {
        val hit = cachedTicket ?: return null
        if (hit.serverUrl == baseUrl && System.currentTimeMillis() + TICKET_MIN_REMAINING_MS < hit.expiresAtMs) {
            cachedTicket = null
            return hit
        }
        return null
    }

    private fun fetchTicketOnce(baseUrl: String, token: String): CachedTicket? {
        return try {
            val req = Request.Builder()
                .url("$baseUrl/api/phone-terminal/voice/stream-ticket")
                .header("Authorization", "Bearer $token")
                .post("{}".toRequestBody(JSON_MEDIA_TYPE))
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.d(TAG, "voice ticket HTTP ${resp.code}")
                    return null
                }
                val body = resp.body?.string() ?: return null
                val json = JSONObject(body)
                val ticket = json.optString("ticket").trim()
                if (ticket.isEmpty()) return null
                val sampleRate = json.optInt("sampleRate", SAMPLE_RATE).coerceIn(8_000, 48_000)
                val expiresAtStr = json.optString("expiresAt", "")
                val expiresAtMs = runCatching { Instant.parse(expiresAtStr).toEpochMilli() }
                    .getOrElse { System.currentTimeMillis() + 25_000L }
                CachedTicket(baseUrl, ticket, sampleRate, expiresAtMs)
            }
        } catch (t: Throwable) {
            Log.d(TAG, "voice ticket fetch failed: ${t.message}")
            null
        }
    }

    inner class Session(
        private val baseUrl: String,
        private val deviceToken: String,
        private val onInterim: (String) -> Unit,
        private val onLevel: (Float) -> Unit,
        private val onError: (String) -> Unit,
    ) {
        private val cancelled = AtomicBoolean(false)
        private val settled = AtomicBoolean(false)
        private val committed = AtomicBoolean(false)
        private val wsOpen = AtomicBoolean(false)
        private val startSent = AtomicBoolean(false)

        private val pendingChunks = ConcurrentLinkedQueue<String>()
        private val finalDeferred = CompletableDeferred<String>()

        @Volatile private var ws: WebSocket? = null
        @Volatile private var readyTicket: CachedTicket? = null
        @Volatile private var latestText: String = ""
        @Volatile private var recordJob: Job? = null
        @Volatile private var networkJob: Job? = null
        @Volatile private var audioRecord: AudioRecord? = null

        fun start() {
            // Start 16kHz PCM audio capture AND WebSocket + ticket handshake completely in parallel
            recordJob = scope.launch { capturePcmLoop() }
            networkJob = scope.launch { connectAndHandshake() }
        }

        suspend fun commit(): String {
            if (cancelled.get()) return ""
            if (settled.get()) return latestText.trim()
            committed.set(true)
            // Capture 110ms post-release tail so the last syllable is never cut off
            delay(RELEASE_TAIL_MS)
            if (cancelled.get()) return ""
            stopAudioCapture()
            onLevel(0f)

            sendCommitFrameIfReady()
            val result = withTimeoutOrNull(COMMIT_TIMEOUT_MS) { finalDeferred.await() }
            val resolved = (result ?: latestText).trim()
            settleAndClose(resolved)
            return resolved
        }

        fun cancel() {
            if (!cancelled.compareAndSet(false, true)) return
            settled.set(true)
            stopAudioCapture()
            onLevel(0f)
            runCatching {
                if (wsOpen.get()) {
                    ws?.send(JSONObject().put("type", "cancel").toString())
                }
            }
            closeSocket()
            if (!finalDeferred.isCompleted) finalDeferred.complete("")
        }

        @SuppressLint("MissingPermission")
        private fun capturePcmLoop() {
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minBuf <= 0) {
                fail("麦克风初始化失败")
                return
            }
            val chunkSamples = SAMPLE_RATE * CHUNK_MS / 1000 // 640 samples = 40ms
            val chunkBytes = chunkSamples * 2
            val bufferSize = maxOf(minBuf * 2, chunkBytes * 4)

            val recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize,
                )
            }.getOrNull()

            if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { recorder?.release() }
                fail("无法打开麦克风，请检查系统权限")
                return
            }
            audioRecord = recorder

            val shorts = ShortArray(chunkSamples)
            val byteBuf = ByteBuffer.allocate(chunkBytes).order(ByteOrder.LITTLE_ENDIAN)
            try {
                recorder.startRecording()
                while (!cancelled.get() && !settled.get()) {
                    val read = recorder.read(shorts, 0, chunkSamples)
                    if (read <= 0) {
                        if (committed.get()) break
                        continue
                    }
                    // Compute smooth normalized RMS audio level (0..1)
                    var sumSq = 0.0
                    byteBuf.clear()
                    for (i in 0 until read) {
                        val s = shorts[i]
                        sumSq += s.toDouble() * s.toDouble()
                        byteBuf.putShort(s)
                    }
                    val rms = sqrt(sumSq / read) / 32768.0
                    val level = min(1f, (rms * 7.5).toFloat())
                    onLevel(level)

                    val pcmBytes = ByteArray(read * 2)
                    System.arraycopy(byteBuf.array(), 0, pcmBytes, 0, pcmBytes.size)
                    val b64 = Base64.encodeToString(pcmBytes, Base64.NO_WRAP)
                    enqueueOrSendAudio(b64)
                }
            } catch (t: Throwable) {
                if (!cancelled.get() && !committed.get()) {
                    Log.w(TAG, "AudioRecord error: ${t.message}")
                    fail("录音中断，请重试")
                }
            } finally {
                stopAudioCapture()
            }
        }

        private suspend fun connectAndHandshake() {
            val wsUrl = toVoiceStreamWsUrl(baseUrl)
            val req = Request.Builder().url(wsUrl).build()
            val socket = http.newWebSocket(
                req,
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        if (cancelled.get() || settled.get()) {
                            webSocket.close(1000, "cancelled")
                            return
                        }
                        wsOpen.set(true)
                        trySendStartAndFlush()
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        if (cancelled.get() || settled.get()) return
                        val json = runCatching { JSONObject(text) }.getOrNull() ?: return
                        when (json.optString("type")) {
                            "interim", "final" -> {
                                val t = json.optString("text", "")
                                if (t.isNotBlank()) {
                                    latestText = t
                                    onInterim(t)
                                }
                            }
                            "done" -> {
                                val t = json.optString("text", "").ifBlank { latestText }
                                settleAndClose(t.trim())
                            }
                            "error" -> {
                                val msg = json.optString("message", "").ifBlank { "语音识别暂时不可用" }
                                fail(msg)
                            }
                        }
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        wsOpen.set(false)
                        if (cancelled.get() || settled.get()) return
                        if (committed.get() || latestText.isNotBlank()) {
                            settleAndClose(latestText.trim())
                        } else {
                            fail("语音识别连接失败，请重试")
                        }
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        wsOpen.set(false)
                        if (cancelled.get() || settled.get()) return
                        if (committed.get() || latestText.isNotBlank()) {
                            settleAndClose(latestText.trim())
                        }
                    }
                },
            )
            ws = socket

            // Consume prefetched 0ms ticket or fetch fresh in parallel with WS handshake
            var ticket = consumeCachedTicket(baseUrl)
            if (ticket == null) {
                prefetchJob?.join()
                ticket = consumeCachedTicket(baseUrl)
            }
            if (ticket == null) {
                ticket = fetchTicketOnce(baseUrl, deviceToken)
            }
            if (cancelled.get() || settled.get()) return
            if (ticket == null) {
                fail("云端语音接口待升级，请稍后再试或点右侧键盘打字")
                return
            }
            readyTicket = ticket
            trySendStartAndFlush()
        }

        private fun trySendStartAndFlush() {
            if (cancelled.get() || settled.get()) return
            val ticket = readyTicket ?: return
            val socket = ws ?: return
            if (!wsOpen.get()) return
            if (!startSent.compareAndSet(false, true)) return

            val startPayload = JSONObject()
                .put("type", "start")
                .put("ticket", ticket.ticket)
                .put("language", "zh")
                .put("sampleRate", ticket.sampleRate)
            socket.send(startPayload.toString())

            while (true) {
                val chunk = pendingChunks.poll() ?: break
                socket.send(JSONObject().put("type", "audio").put("data", chunk).toString())
            }
            if (committed.get()) {
                sendCommitFrameIfReady()
            }
        }

        private fun enqueueOrSendAudio(pcmBase64: String) {
            if (cancelled.get() || settled.get()) return
            val socket = ws
            if (socket != null && wsOpen.get() && startSent.get()) {
                socket.send(JSONObject().put("type", "audio").put("data", pcmBase64).toString())
                return
            }
            if (pendingChunks.size < MAX_PENDING_CHUNKS) {
                pendingChunks.offer(pcmBase64)
            }
        }

        private fun sendCommitFrameIfReady() {
            val socket = ws ?: return
            if (wsOpen.get() && startSent.get()) {
                socket.send(JSONObject().put("type", "commit").toString())
            }
        }

        private fun stopAudioCapture() {
            val rec = audioRecord ?: return
            audioRecord = null
            runCatching { rec.stop() }
            runCatching { rec.release() }
        }

        private fun closeSocket() {
            val socket = ws ?: return
            ws = null
            wsOpen.set(false)
            runCatching { socket.close(1000, "done") }
        }

        private fun settleAndClose(finalText: String) {
            if (!settled.compareAndSet(false, true)) return
            stopAudioCapture()
            onLevel(0f)
            closeSocket()
            if (!finalDeferred.isCompleted) finalDeferred.complete(finalText)
            prefetchTicket()
        }

        private fun fail(message: String) {
            if (cancelled.get()) return
            if (!settled.compareAndSet(false, true)) return
            stopAudioCapture()
            onLevel(0f)
            closeSocket()
            if (!finalDeferred.isCompleted) finalDeferred.complete(latestText.trim())
            onError(message)
        }
    }

    companion object {
        private const val TAG = "MosenRealtimeDictation"
        private const val SAMPLE_RATE = 16_000
        private const val CHUNK_MS = 40
        private const val RELEASE_TAIL_MS = 110L
        private const val COMMIT_TIMEOUT_MS = 4_800L
        private const val MAX_PENDING_CHUNKS = 96
        private const val TICKET_MIN_REMAINING_MS = 6_000L
        private const val TICKET_PREFETCH_REUSE_MS = 9_000L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun toVoiceStreamWsUrl(apiBase: String): String {
            val trimmed = apiBase.trim().trimEnd('/')
            return when {
                trimmed.startsWith("https://") -> "wss://${trimmed.removePrefix("https://")}/api/voice/stream"
                trimmed.startsWith("http://") -> "ws://${trimmed.removePrefix("http://")}/api/voice/stream"
                else -> "$trimmed/api/voice/stream"
            }
        }
    }
}
