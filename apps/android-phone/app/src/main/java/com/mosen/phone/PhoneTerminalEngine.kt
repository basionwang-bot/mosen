package com.mosen.phone

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.telecom.TelecomManager
import android.util.Base64
import android.util.Log
import androidx.core.content.ContextCompat
import com.mosen.phone.shell.ShellCallAudio
import com.mosen.phone.shell.ShellHelperClient
import com.mosen.phone.shell.ShellHelperState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class CallCaptionLine(
    val speaker: String, // "ai" | "callee" | "system"
    val text: String,
    val timestampMs: Long = System.currentTimeMillis(),
)

data class ActiveCallUi(
    val callId: String,
    val phoneNumber: String,
    val direction: String, // "outbound" | "inbound"
    val mode: String, // "live" | "simulate"
    val goal: String,
    val state: String, // "dialing" | "ringing" | "active" | "handoff"
    val phase: String = "dialing", // "dialing" | "ringing" | "waiting_greeting" | "listening" | "thinking" | "speaking" | "handoff"
    val audioRoute: String = "pending", // "digital" | "speaker" | "simulate" | "pending"
    val startedAtMs: Long? = null,
    val captions: List<CallCaptionLine> = emptyList(),
    val partialCalleeText: String = "",
    val aiSpeaking: Boolean = false,
)

data class TerminalUiState(
    val serverUrl: String = "",
    val paired: Boolean = false,
    val terminalId: String? = null,
    val terminalName: String = "",
    val accountLabel: String? = null,
    val pairingCode: String? = null,
    val pairingQrUrl: String? = null,
    val pairingBusy: Boolean = false,
    val pairingError: String? = null,
    val connected: Boolean = false,
    val connectionLabel: String = "未连接",
    val autoAnswerUnknown: Boolean = false,
    val defaultSimSlot: Int? = null,
    val launcherAliasEnabled: Boolean = false,
    val telemetry: DeviceTelemetry? = null,
    val shellState: ShellHelperState = ShellHelperState(),
    val activeCall: ActiveCallUi? = null,
    val rmsLevel: Float = 0f,
    val lastNotice: String? = null,
)

class PhoneTerminalEngine private constructor(private val appContext: Context) {
    val prefs = TerminalPrefs(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private val _state = MutableStateFlow(
        TerminalUiState(
            serverUrl = prefs.serverUrl,
            paired = prefs.isPaired(),
            terminalId = prefs.terminalId,
            terminalName = prefs.terminalName,
            accountLabel = prefs.accountLabel,
            autoAnswerUnknown = prefs.autoAnswerUnknown,
            defaultSimSlot = prefs.defaultSimSlot,
            launcherAliasEnabled = prefs.isLauncherAliasEnabled(),
            telemetry = DeviceStatusCollector.collect(appContext),
        ),
    )
    val state: StateFlow<TerminalUiState> = _state.asStateFlow()

    private val virtualOverlay = VirtualDisplayOverlay(appContext)
    private var webSocket: WebSocket? = null
    private var heartbeatJob: Job? = null
    private var reconnectJob: Job? = null
    private var pairingJob: Job? = null
    private var digitalSetupJob: Job? = null
    private var reconnectAttempt = 0

    init {
        scope.launch {
            ShellHelperClient.state.collect { helperState ->
                _state.update { it.copy(shellState = helperState) }
            }
        }
    }
    @Volatile private var connecting = false
    @Volatile private var pendingIncomingNumber: String? = null
    @Volatile private var activeCallId: String? = null
    @Volatile private var activeCallMode: String = "live"
    @Volatile private var activeCallStartMs: Long = 0L
    @Volatile private var captionedStreamTurnId: String? = null

    private val audio = CallAudioController(
        context = appContext,
        onPcmFrame = { bytes ->
            val ws = webSocket
            if (ws != null && activeCallId != null) {
                ws.send(bytes.toByteString())
            }
        },
        onRmsLevel = { level ->
            _state.update { it.copy(rmsLevel = level) }
        },
        onSpeakingChanged = { speaking ->
            _state.update { current ->
                current.copy(activeCall = current.activeCall?.copy(aiSpeaking = speaking))
            }
        },
    )

    fun refreshTelemetry() {
        val telemetry = DeviceStatusCollector.collect(appContext)
        val helper = ShellHelperClient.refreshProbe()
        _state.update {
            it.copy(
                telemetry = telemetry,
                shellState = helper,
                launcherAliasEnabled = prefs.isLauncherAliasEnabled(),
                terminalName = prefs.terminalName,
            )
        }
        if (webSocket != null && _state.value.connected) {
            sendHeartbeat(telemetry)
        }
    }

    fun updateServerUrl(url: String) {
        prefs.serverUrl = url
        _state.update { it.copy(serverUrl = prefs.serverUrl, pairingError = null) }
    }

    fun ensurePairingActive() {
        if (prefs.isPaired()) return
        val current = _state.value
        if (current.pairingCode == null && !current.pairingBusy) {
            startPairing()
        }
    }

    fun setLauncherModeEnabled(enabled: Boolean) {
        prefs.setLauncherAliasEnabled(enabled)
        refreshTelemetry()
    }

    fun startPairing() {
        val baseUrl = prefs.serverUrl.trim().ifEmpty { TerminalPrefs.DEFAULT_CLOUD_SERVER_URL }
        pairingJob?.cancel()
        pairingJob = scope.launch {
            _state.update {
                it.copy(
                    serverUrl = baseUrl,
                    pairingBusy = true,
                    pairingError = null,
                )
            }
            try {
                val telemetry = DeviceStatusCollector.collect(appContext)
                val body = JSONObject()
                    .put("deviceName", prefs.terminalName)
                    .put("deviceModel", telemetry.model)
                    .put("osVersion", telemetry.osVersion)
                    .toString()
                    .toRequestBody(JSON_MEDIA_TYPE)
                val req = Request.Builder()
                    .url("$baseUrl/api/phone-terminal/pair/start")
                    .post(body)
                    .build()
                val resJson = http.newCall(req).execute().use { res ->
                    val raw = res.body?.string().orEmpty()
                    if (!res.isSuccessful) {
                        val msg = runCatching { JSONObject(raw).optString("error") }.getOrNull()
                        throw IllegalStateException(msg?.takeIf { it.isNotBlank() } ?: "连接服务器失败 (${res.code})")
                    }
                    JSONObject(raw)
                }

                val pairingId = resJson.getString("pairingId")
                val code = resJson.getString("code")
                val pollToken = resJson.getString("pollToken")
                val qrUrl = "$baseUrl/api/phone-terminal/pair?code=$code"
                _state.update {
                    it.copy(
                        pairingBusy = false,
                        pairingCode = code,
                        pairingQrUrl = qrUrl,
                        pairingError = null,
                    )
                }

                while (isActive) {
                    delay(2_500)
                    val pollBody = JSONObject()
                        .put("pairingId", pairingId)
                        .put("pollToken", pollToken)
                        .toString()
                        .toRequestBody(JSON_MEDIA_TYPE)
                    val pollReq = Request.Builder()
                        .url("$baseUrl/api/phone-terminal/pair/poll")
                        .post(pollBody)
                        .build()
                    val pollJson = runCatching {
                        http.newCall(pollReq).execute().use { res ->
                            if (!res.isSuccessful) return@use null
                            JSONObject(res.body?.string().orEmpty())
                        }
                    }.getOrNull() ?: continue

                    when (pollJson.optString("status")) {
                        "paired" -> {
                            val terminalId = pollJson.getString("terminalId")
                            val deviceToken = pollJson.getString("deviceToken")
                            val name = pollJson.optString("terminalName", prefs.terminalName)
                            val accountLabel = pollJson.optString("accountLabel", "").ifBlank { null }
                            prefs.terminalId = terminalId
                            prefs.deviceToken = deviceToken
                            prefs.terminalName = name
                            prefs.accountLabel = accountLabel
                            _state.update {
                                it.copy(
                                    paired = true,
                                    terminalId = terminalId,
                                    terminalName = name,
                                    accountLabel = accountLabel,
                                    pairingCode = null,
                                    pairingQrUrl = null,
                                    pairingError = null,
                                    lastNotice = "配对成功，正在建立在线通道…",
                                )
                            }
                            PhoneTerminalService.start(appContext)
                            ensureConnected()
                            return@launch
                        }

                        "expired" -> {
                            _state.update {
                                it.copy(
                                    pairingCode = null,
                                    pairingQrUrl = null,
                                    pairingError = "配对码已过期，请点击刷新重新获取",
                                )
                            }
                            return@launch
                        }
                    }
                }
            } catch (err: Throwable) {
                _state.update {
                    it.copy(
                        pairingBusy = false,
                        pairingError = err.message ?: "无法获取配对码",
                    )
                }
            }
        }
    }

    fun unpairLocally() {
        pairingJob?.cancel()
        reconnectJob?.cancel()
        heartbeatJob?.cancel()
        audio.stopPlayback()
        audio.stopCapture()
        virtualOverlay.dismiss()
        webSocket?.close(1000, "unpaired")
        webSocket = null
        activeCallId = null
        prefs.clearPairing()
        PhoneTerminalService.stop(appContext)
        _state.update {
            it.copy(
                paired = false,
                terminalId = null,
                accountLabel = null,
                connected = false,
                connectionLabel = "未配对",
                activeCall = null,
                pairingCode = null,
                pairingQrUrl = null,
                lastNotice = "已解除设备绑定",
            )
        }
        startPairing()
    }

    fun ensureConnected() {
        if (!prefs.isPaired()) return
        if (webSocket != null || connecting) return
        val baseUrl = prefs.serverUrl.trim()
        val token = prefs.deviceToken ?: return
        if (baseUrl.isEmpty()) return

        connecting = true
        _state.update { it.copy(connectionLabel = "连接中…") }

        val wsUrl = baseUrl
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://") + "/api/phone-terminal/ws"

        val request = Request.Builder()
            .url(wsUrl)
            .header("Authorization", "Bearer $token")
            .build()

        http.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(ws: WebSocket, response: Response) {
                    webSocket = ws
                    connecting = false
                    reconnectAttempt = 0
                    ws.send(JSONObject().put("type", "auth").put("token", token).toString())
                }

                override fun onMessage(ws: WebSocket, text: String) {
                    handleServerMessage(ws, text)
                }

                override fun onMessage(ws: WebSocket, bytes: ByteString) {
                    if (activeCallId != null) {
                        audio.feedStreamPcm(bytes.toByteArray())
                    }
                }

                override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                    ws.close(1000, null)
                }

                override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                    handleDisconnect(ws, code == 4003)
                }

                override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                    handleDisconnect(ws, false)
                }
            },
        )
    }

    private fun handleDisconnect(ws: WebSocket, revoked: Boolean) {
        if (webSocket === ws) webSocket = null
        connecting = false
        heartbeatJob?.cancel()
        _state.update {
            it.copy(
                connected = false,
                connectionLabel = if (revoked) "设备已解绑" else "重连中…",
            )
        }
        if (revoked) {
            unpairLocally()
            return
        }
        if (!prefs.isPaired()) return
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            val backoffSec = when (reconnectAttempt) {
                0 -> 1L
                1 -> 2L
                2 -> 4L
                else -> 8L
            }
            reconnectAttempt += 1
            delay(backoffSec * 1_000)
            ensureConnected()
        }
    }

    private fun handleServerMessage(ws: WebSocket, raw: String) {
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return
        when (json.optString("type")) {
            "auth_ok" -> {
                val name = json.optString("name", prefs.terminalName)
                val autoAnswer = json.optBoolean("autoAnswerUnknown", false)
                val prompt = json.optString("autoAnswerPrompt", "").ifBlank { null }
                val serverDefaultSim =
                    if (json.has("defaultSimSlot") && !json.isNull("defaultSimSlot")) {
                        json.optInt("defaultSimSlot").takeIf { it == 1 || it == 2 }
                    } else if (json.has("defaultSimSlot")) {
                        null
                    } else {
                        prefs.defaultSimSlot
                    }
                prefs.terminalName = name
                prefs.autoAnswerUnknown = autoAnswer
                prefs.autoAnswerPrompt = prompt
                if (json.has("defaultSimSlot")) {
                    prefs.defaultSimSlot = serverDefaultSim
                }
                _state.update {
                    it.copy(
                        connected = true,
                        connectionLabel = "在线",
                        terminalName = name,
                        autoAnswerUnknown = autoAnswer,
                        defaultSimSlot = prefs.defaultSimSlot,
                        lastNotice = null,
                    )
                }
                sendHello(ws)
                startHeartbeatLoop()
            }

            "revoked" -> {
                handleDisconnect(ws, revoked = true)
            }

            "config" -> {
                if (json.has("name")) prefs.terminalName = json.optString("name", prefs.terminalName)
                if (json.has("autoAnswerUnknown")) {
                    prefs.autoAnswerUnknown = json.optBoolean("autoAnswerUnknown", false)
                }
                if (json.has("autoAnswerPrompt")) {
                    prefs.autoAnswerPrompt = json.optString("autoAnswerPrompt", "").ifBlank { null }
                }
                if (json.has("defaultSimSlot")) {
                    prefs.defaultSimSlot =
                        if (json.isNull("defaultSimSlot")) {
                            null
                        } else {
                            json.optInt("defaultSimSlot").takeIf { it == 1 || it == 2 }
                        }
                }
                _state.update {
                    it.copy(
                        terminalName = prefs.terminalName,
                        autoAnswerUnknown = prefs.autoAnswerUnknown,
                        defaultSimSlot = prefs.defaultSimSlot,
                    )
                }
            }

            "call.dial" -> {
                val callId = json.optString("callId")
                val phoneNumber = json.optString("phoneNumber")
                val goal = json.optString("goal")
                val mode = json.optString("mode", "live")
                val simSlot = if (json.has("simSlot") && !json.isNull("simSlot")) json.optInt("simSlot") else null
                handleDialCommand(callId, phoneNumber, goal, mode, simSlot)
            }

            "call.answer" -> {
                val callId = json.optString("callId")
                val number = pendingIncomingNumber ?: "未知号码"
                pendingIncomingNumber = null
                activeCallId = callId
                activeCallMode = "live"
                activeCallStartMs = System.currentTimeMillis()
                _state.update {
                    it.copy(
                        activeCall = ActiveCallUi(
                            callId = callId,
                            phoneNumber = number,
                            direction = "inbound",
                            mode = "live",
                            goal = "自动代接来电",
                            state = "ringing",
                        ),
                    )
                }
                PhoneTerminalService.start(appContext, "正在代接来电：$number", inCall = true)
                MosenInCallService.instance?.answerCurrentCall()
            }

            "call.ignore" -> {
                pendingIncomingNumber = null
            }

            "call.speak" -> {
                val callId = json.optString("callId")
                if (callId != activeCallId) return
                val turnId = json.optString("turnId")
                val text = json.optString("text")
                val audioBase64 = json.optString("audioBase64", "").ifBlank { null }
                val mimeType = json.optString("mimeType", "").ifBlank { null }
                val endAfter = json.optBoolean("endAfterSpeak", false)
                val handoffAfter = json.optBoolean("handoffAfterSpeak", false)

                appendCaption("ai", text)
                audio.speak(turnId, text, audioBase64, mimeType) {
                    sendJson(
                        JSONObject()
                            .put("type", "call.speech_done")
                            .put("callId", callId)
                            .put("turnId", turnId),
                    )
                    if (handoffAfter) {
                        handoffActiveCall(notifyServer = false)
                    } else if (endAfter) {
                        hangupActiveCall("completed")
                    }
                }
            }

            "call.stream_start" -> {
                val callId = json.optString("callId")
                if (callId != activeCallId) return
                val turnId = json.optString("turnId")
                val sampleRate = json.optInt("sampleRate", 24_000)
                val previewText = json.optString("text", "").trim()
                if (previewText.isNotEmpty()) {
                    captionedStreamTurnId = turnId
                    appendCaption("ai", previewText)
                } else {
                    captionedStreamTurnId = null
                }
                audio.startStreamingTurn(turnId, sampleRate)
            }

            "call.stream_end" -> {
                val callId = json.optString("callId")
                if (callId != activeCallId) return
                val turnId = json.optString("turnId")
                val text = json.optString("text", "").trim()
                val endAfter = json.optBoolean("endAfterSpeak", false)
                val handoffAfter = json.optBoolean("handoffAfterSpeak", false)
                if (text.isNotEmpty() && captionedStreamTurnId != turnId) {
                    appendCaption("ai", text)
                }
                captionedStreamTurnId = null
                audio.finishStreamingTurn(turnId) {
                    sendJson(
                        JSONObject()
                            .put("type", "call.speech_done")
                            .put("callId", callId)
                            .put("turnId", turnId),
                    )
                    if (handoffAfter) {
                        handoffActiveCall(notifyServer = false)
                    } else if (endAfter) {
                        hangupActiveCall("completed")
                    }
                }
            }

            "call.interrupt" -> {
                val callId = json.optString("callId")
                if (callId == activeCallId) {
                    audio.interruptPlayback()
                }
            }

            "call.dtmf" -> {
                val callId = json.optString("callId")
                val digits = json.optString("digits")
                if (callId == activeCallId && digits.isNotBlank()) {
                    appendCaption("system", "发送按键：$digits")
                    MosenInCallService.instance?.playDtmfDigits(digits)
                }
            }

            "call.hangup" -> {
                val callId = json.optString("callId")
                if (callId == activeCallId) {
                    hangupActiveCall(json.optString("reason", "remote_hangup"))
                }
            }

            "call.takeover" -> {
                val callId = json.optString("callId")
                if (callId == activeCallId) {
                    handoffActiveCall(notifyServer = false)
                }
            }

            "call.phase" -> {
                val callId = json.optString("callId")
                val phase = json.optString("phase")
                if (callId == activeCallId && phase.isNotBlank()) {
                    _state.update { current ->
                        current.copy(activeCall = current.activeCall?.copy(phase = phase))
                    }
                }
            }

            "asr.partial" -> {
                val callId = json.optString("callId")
                val text = json.optString("text")
                if (callId == activeCallId) {
                    _state.update { current ->
                        current.copy(activeCall = current.activeCall?.copy(partialCalleeText = text))
                    }
                }
            }

            "asr.final" -> {
                val callId = json.optString("callId")
                val text = json.optString("text")
                if (callId == activeCallId && text.isNotBlank()) {
                    _state.update { current ->
                        current.copy(activeCall = current.activeCall?.copy(partialCalleeText = ""))
                    }
                    appendCaption("callee", text)
                }
            }

            "vdisplay.exec" -> {
                val reqId = json.optString("reqId")
                val action = json.optString("action")
                val argsObj = json.optJSONObject("args")
                if (reqId.isNotBlank() && action.isNotBlank()) {
                    handleVirtualDisplayExec(reqId, action, argsObj)
                }
            }
        }
    }

    fun openVirtualDisplayPreview() {
        scope.launch {
            if (!ShellHelperClient.isVirtualDisplayReady()) {
                _state.update { it.copy(lastNotice = "请先激活 UID 2000 助手再使用后台虚拟屏") }
                return@launch
            }
            val current = ShellHelperClient.state.value
            val res = if (!current.virtualDisplayActive) {
                ShellHelperClient.virtualDisplayAction(
                    "launch_app",
                    Bundle().apply { putString("packageName", "com.android.settings") },
                )
            } else {
                ShellHelperClient.virtualDisplayAction("status")
            }
            if (res.getBoolean("ok", false)) {
                val label = res.getString("appLabel")
                    ?: res.getString("activeAppLabel")
                    ?: "虚拟屏"
                virtualOverlay.show(label)
            } else {
                val err = res.getString("error") ?: "无法启动虚拟屏"
                _state.update { it.copy(lastNotice = err) }
            }
        }
    }

    fun closeVirtualDisplay() {
        scope.launch {
            ShellHelperClient.virtualDisplayAction("close")
            virtualOverlay.dismiss()
        }
    }

    private fun handleVirtualDisplayExec(reqId: String, action: String, argsObj: JSONObject?) {
        scope.launch {
            val bundle = Bundle()
            if (argsObj != null) {
                val floatKeys = setOf("x", "y", "x1", "y1", "x2", "y2")
                val keys = argsObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (argsObj.isNull(key)) continue
                    val value = argsObj.get(key)
                    when {
                        key in floatKeys && value is Number -> bundle.putFloat(key, value.toFloat())
                        value is Boolean -> bundle.putBoolean(key, value)
                        value is Int -> bundle.putInt(key, value)
                        value is Long -> bundle.putInt(key, value.toInt())
                        value is Number -> bundle.putFloat(key, value.toFloat())
                        value is String -> bundle.putString(key, value)
                    }
                }
            }

            val result = ShellHelperClient.virtualDisplayAction(action, bundle)
            val ok = result.getBoolean("ok", false)
            val error = result.getString("error")?.takeIf { it.isNotBlank() }
            val jpeg = result.getByteArray("jpeg")

            if (ok) {
                when (action) {
                    "ensure", "launch_app" -> {
                        val showOverlay = argsObj?.optBoolean("showOverlay", true) != false
                        if (showOverlay) {
                            val label = result.getString("appLabel")
                                ?: result.getString("activeAppLabel")
                                ?: "虚拟屏"
                            virtualOverlay.show(label)
                        }
                    }
                    "close", "takeover" -> {
                        virtualOverlay.dismiss()
                    }
                }
            }

            val dataObj = JSONObject()
            for (k in result.keySet()) {
                if (k == "ok" || k == "error" || k == "jpeg") continue
                @Suppress("DEPRECATION")
                val v = result.get(k)
                when (v) {
                    is Boolean, is Int, is Long, is Double, is Float, is String -> dataObj.put(k, v)
                }
            }

            val reply = JSONObject()
                .put("type", "vdisplay.result")
                .put("reqId", reqId)
                .put("ok", ok)
            if (error != null) reply.put("error", error)
            if (dataObj.length() > 0) reply.put("data", dataObj)
            if (jpeg != null && jpeg.isNotEmpty()) {
                reply.put("jpegBase64", Base64.encodeToString(jpeg, Base64.NO_WRAP))
            }
            sendJson(reply)
        }
    }

    fun setDefaultSimSlot(slot: Int?) {
        val normalized = slot?.takeIf { it == 1 || it == 2 }
        prefs.defaultSimSlot = normalized
        _state.update { it.copy(defaultSimSlot = normalized) }
        val payload = JSONObject().put("type", "config.update")
        if (normalized != null) {
            payload.put("defaultSimSlot", normalized)
        } else {
            payload.put("defaultSimSlot", JSONObject.NULL)
        }
        sendJson(payload)
    }

    private fun sendHello(ws: WebSocket) {
        val t = DeviceStatusCollector.collect(appContext)
        _state.update { it.copy(telemetry = t) }
        ws.send(
            JSONObject()
                .put("type", "hello")
                .put("name", prefs.terminalName)
                .put("model", t.model)
                .put("osVersion", t.osVersion)
                .put("simReady", t.simReady)
                .put("carrier", t.carrier)
                .put("simSlots", t.simSlotsJson())
                .put("batteryPct", t.batteryPct)
                .put("isDefaultDialer", t.isDefaultDialer)
                .put("launcherEnabled", t.isDefaultLauncher)
                .put("virtualDisplayReady", ShellHelperClient.isVirtualDisplayReady())
                .put("autoAnswerUnknown", prefs.autoAnswerUnknown)
                .toString(),
        )
    }

    private fun sendHeartbeat(telemetry: DeviceTelemetry = DeviceStatusCollector.collect(appContext)) {
        sendJson(
            JSONObject()
                .put("type", "heartbeat")
                .put("simReady", telemetry.simReady)
                .put("carrier", telemetry.carrier)
                .put("simSlots", telemetry.simSlotsJson())
                .put("batteryPct", telemetry.batteryPct)
                .put("isDefaultDialer", telemetry.isDefaultDialer)
                .put("launcherEnabled", telemetry.isDefaultLauncher)
                .put("virtualDisplayReady", ShellHelperClient.isVirtualDisplayReady()),
        )
    }

    private fun startHeartbeatLoop() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive) {
                delay(25_000)
                val telemetry = DeviceStatusCollector.collect(appContext)
                _state.update { it.copy(telemetry = telemetry) }
                sendHeartbeat(telemetry)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun handleDialCommand(
        callId: String,
        phoneNumber: String,
        goal: String,
        mode: String,
        simSlot: Int?,
    ) {
        wakeScreenAndShowUi()
        activeCallId = callId
        activeCallMode = mode
        activeCallStartMs = System.currentTimeMillis()

        _state.update {
            it.copy(
                activeCall = ActiveCallUi(
                    callId = callId,
                    phoneNumber = phoneNumber,
                    direction = "outbound",
                    mode = mode,
                    goal = goal,
                    state = if (mode == "simulate") "active" else "dialing",
                    startedAtMs = if (mode == "simulate") System.currentTimeMillis() else null,
                ),
            )
        }
        PhoneTerminalService.start(
            appContext,
            if (mode == "simulate") "模拟语音通话测试中" else "正在拨打 $phoneNumber",
            inCall = true,
        )

        if (mode == "simulate") {
            audio.prepareCallAudio(isSimulated = true)
            _state.update { current ->
                current.copy(activeCall = current.activeCall?.copy(audioRoute = "simulate"))
            }
            sendCallEvent(callId, "active", audioRoute = "simulate")
            startAudioStream(callId)
            return
        }

        val hasCallPerm = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.CALL_PHONE,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasCallPerm) {
            sendCallEvent(callId, "failed", reason = "手机端未授予拨打电话权限")
            clearActiveCall("请先授予「拨打电话」权限")
            return
        }

        val telecom = appContext.getSystemService(TelecomManager::class.java)
        if (telecom == null) {
            sendCallEvent(callId, "failed", reason = "系统不支持电话服务")
            clearActiveCall("设备不支持蜂窝拨号")
            return
        }

        try {
            val useDigital = ShellHelperClient.isCallAudioReady()
            val effectiveSimSlot = simSlot ?: prefs.defaultSimSlot
            val uri = Uri.fromParts("tel", phoneNumber, null)
            val extras = Bundle().apply {
                putBoolean(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, !useDigital)
                if (effectiveSimSlot != null) {
                    val chosen = resolvePhoneAccountForSlot(telecom, effectiveSimSlot)
                    if (chosen != null) {
                        putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, chosen)
                    }
                }
            }
            telecom.placeCall(uri, extras)
            sendCallEvent(callId, "dialing")
        } catch (err: Throwable) {
            sendCallEvent(callId, "failed", reason = err.message ?: "拨号失败")
            clearActiveCall("拨号失败：${err.message ?: "未知错误"}")
        }
    }

    @SuppressLint("MissingPermission")
    private fun resolvePhoneAccountForSlot(
        telecom: TelecomManager,
        simSlot: Int,
    ): android.telecom.PhoneAccountHandle? {
        val accounts = runCatching { telecom.callCapablePhoneAccounts }.getOrDefault(emptyList())
        if (accounts.isEmpty()) return null
        val slotInfo = _state.value.telemetry?.simSlots?.firstOrNull { it.slot == simSlot }
            ?: DeviceStatusCollector.collect(appContext).simSlots.firstOrNull { it.slot == simSlot }
        if (slotInfo != null) {
            val subIdStr = slotInfo.subscriptionId.takeIf { it > 0 }?.toString()
            val icc = slotInfo.iccId?.takeIf { it.isNotBlank() }
            val byId = accounts.firstOrNull { handle ->
                val id = handle.id.orEmpty()
                (icc != null && id.contains(icc, ignoreCase = true)) ||
                    (subIdStr != null && (id == subIdStr || id.endsWith("_$subIdStr") || id.endsWith(":$subIdStr")))
            }
            if (byId != null) return byId
        }
        return accounts.getOrNull((simSlot - 1).coerceAtLeast(0))
    }

    fun onIncomingSystemCall(phoneNumber: String, contactName: String?, isKnownContact: Boolean) {
        if (!prefs.autoAnswerUnknown || isKnownContact) return
        pendingIncomingNumber = phoneNumber
        sendJson(
            JSONObject()
                .put("type", "call.incoming")
                .put("phoneNumber", phoneNumber)
                .put("contactName", contactName)
                .put("isKnownContact", isKnownContact),
        )
    }

    fun onSystemCallStateChanged(mappedState: String, reason: String?) {
        val callId = activeCallId ?: return
        if (activeCallMode == "simulate") return

        when (mappedState) {
            "dialing", "ringing" -> {
                _state.update { current ->
                    current.copy(activeCall = current.activeCall?.copy(state = mappedState))
                }
                sendCallEvent(callId, mappedState)
            }

            "active" -> {
                activeCallStartMs = System.currentTimeMillis()
                _state.update { current ->
                    current.copy(
                        activeCall = current.activeCall?.copy(
                            state = "active",
                            phase = "waiting_greeting",
                            startedAtMs = activeCallStartMs,
                        ),
                    )
                }
                if (ShellHelperClient.isCallAudioReady()) {
                    startSilentDigitalCall(callId)
                } else {
                    startSpeakerFallbackCall(callId)
                }
            }

            "ended" -> {
                val duration = if (activeCallStartMs > 0) {
                    ((System.currentTimeMillis() - activeCallStartMs) / 1_000L).toInt().coerceAtLeast(0)
                } else {
                    0
                }
                stopAudioStream(callId)
                sendCallEvent(callId, "ended", reason = reason, durationSec = duration)
                clearActiveCall(null)
            }
        }
    }

    private fun startSilentDigitalCall(callId: String) {
        digitalSetupJob?.cancel()
        // Keep handset silent (no speakerphone) and mute physical microphone via Telecom.
        MosenInCallService.instance?.setSpeakerRoute(false)
        MosenInCallService.instance?.setMicrophoneMuted(true)
        val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

        digitalSetupJob = scope.launch {
            var lastError: String? = null
            val deadline = System.currentTimeMillis() + 2_600L
            while (isActive && activeCallId == callId && System.currentTimeMillis() < deadline) {
                MosenInCallService.instance?.setMicrophoneMuted(true)
                val inCall = audioManager?.mode == AudioManager.MODE_IN_CALL
                val muted = audioManager?.isMicrophoneMute == true
                if (!inCall || !muted) {
                    delay(100)
                    continue
                }
                val (pipes, error) = ShellHelperClient.openCallAudio(ShellCallAudio.AUTO)
                if (pipes != null) {
                    val modeTag = if (pipes.mode == ShellCallAudio.DIRECT) "direct" else "redirect"
                    Log.i(TAG, "Opened silent digital call audio ($modeTag, play=${pipes.playRate}Hz) for $callId")
                    audio.startDigitalBridge(pipes)
                    _state.update { current ->
                        current.copy(
                            activeCall = current.activeCall?.copy(audioRoute = "digital"),
                            lastNotice = null,
                        )
                    }
                    sendCallEvent(callId, "active", audioRoute = "digital")
                    sendJson(
                        JSONObject()
                            .put("type", "call.audio_start")
                            .put("callId", callId)
                            .put("sampleRate", pipes.captureRate)
                            .put("language", "zh"),
                    )
                    return@launch
                }
                lastError = error
                Log.w(TAG, "openCallAudio attempt failed for $callId: $error")
                if (error?.startsWith("cellular_audio_not_ready:") == true ||
                    error?.contains("not muted", ignoreCase = true) == true
                ) {
                    delay(120)
                } else {
                    break
                }
            }
            if (activeCallId != callId) return@launch
            Log.e(TAG, "Falling back to speakerphone because digital audio failed: $lastError")
            MosenInCallService.instance?.setMicrophoneMuted(false)
            _state.update {
                it.copy(lastNotice = "静音数字通道打开失败（${lastError ?: "未知原因"}），已降级扬声器")
            }
            startSpeakerFallbackCall(callId)
        }
    }

    private fun startSpeakerFallbackCall(callId: String) {
        MosenInCallService.instance?.setMicrophoneMuted(false)
        MosenInCallService.instance?.setSpeakerRoute(true)
        audio.prepareCallAudio(isSimulated = false)
        _state.update { current ->
            current.copy(activeCall = current.activeCall?.copy(audioRoute = "speaker"))
        }
        scope.launch {
            delay(350)
            if (activeCallId == callId && !audio.isDigitalActive) {
                MosenInCallService.instance?.setSpeakerRoute(true)
            }
        }
        sendCallEvent(callId, "active", audioRoute = "speaker")
        startAudioStream(callId)
    }

    private fun startAudioStream(callId: String) {
        sendJson(
            JSONObject()
                .put("type", "call.audio_start")
                .put("callId", callId)
                .put("sampleRate", CallAudioController.SAMPLE_RATE)
                .put("language", "zh"),
        )
        audio.startCapture()
    }

    private fun stopAudioStream(callId: String) {
        digitalSetupJob?.cancel()
        digitalSetupJob = null
        audio.stopPlayback()
        audio.stopDigitalBridge("Call stopped")
        audio.stopCapture()
        MosenInCallService.instance?.setMicrophoneMuted(false)
        audio.restoreCallAudio(isSimulated = activeCallMode == "simulate")
        sendJson(JSONObject().put("type", "call.audio_stop").put("callId", callId))
    }

    fun handoffActiveCall(notifyServer: Boolean = true) {
        val callId = activeCallId ?: return
        digitalSetupJob?.cancel()
        digitalSetupJob = null
        audio.pauseForHandoff()
        MosenInCallService.instance?.setMicrophoneMuted(false)
        MosenInCallService.instance?.setSpeakerRoute(false)
        audio.restoreCallAudio(isSimulated = activeCallMode == "simulate")
        appendCaption("system", "已切换由机主亲自接听")
        _state.update { current ->
            current.copy(
                activeCall = current.activeCall?.copy(
                    state = "handoff",
                    phase = "handoff",
                    aiSpeaking = false,
                ),
            )
        }
        if (notifyServer) {
            sendCallEvent(callId, "handoff", reason = "机主主动接管通话")
        }
    }

    fun hangupActiveCall(reason: String = "owner_hangup") {
        val callId = activeCallId ?: return
        val wasSimulated = activeCallMode == "simulate"
        val duration = if (activeCallStartMs > 0) {
            ((System.currentTimeMillis() - activeCallStartMs) / 1_000L).toInt().coerceAtLeast(0)
        } else {
            0
        }
        stopAudioStream(callId)
        if (!wasSimulated) {
            MosenInCallService.instance?.hangupCurrentCall()
        }
        sendCallEvent(callId, "ended", reason = reason, durationSec = duration)
        clearActiveCall(null)
    }

    fun sendTextUtteranceForActiveCall(text: String) {
        val callId = activeCallId ?: return
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        appendCaption("callee", trimmed)
        sendJson(
            JSONObject()
                .put("type", "call.utterance")
                .put("callId", callId)
                .put("text", trimmed)
                .put("final", true),
        )
    }

    private fun clearActiveCall(notice: String?) {
        activeCallId = null
        activeCallStartMs = 0L
        _state.update {
            it.copy(
                activeCall = null,
                rmsLevel = 0f,
                lastNotice = notice ?: it.lastNotice,
            )
        }
        if (prefs.isPaired()) {
            PhoneTerminalService.start(appContext, "电话终端在线待命", inCall = false)
        }
    }

    private fun appendCaption(speaker: String, text: String) {
        _state.update { current ->
            val call = current.activeCall ?: return@update current
            val next = (call.captions + CallCaptionLine(speaker, text)).takeLast(40)
            current.copy(activeCall = call.copy(captions = next))
        }
    }

    private fun sendCallEvent(
        callId: String,
        state: String,
        reason: String? = null,
        durationSec: Int? = null,
        audioRoute: String? = null,
    ) {
        val obj = JSONObject()
            .put("type", "call.event")
            .put("callId", callId)
            .put("state", state)
        if (!reason.isNullOrBlank()) obj.put("reason", reason)
        if (durationSec != null) obj.put("durationSec", durationSec)
        if (!audioRoute.isNullOrBlank()) obj.put("audioRoute", audioRoute)
        sendJson(obj)
    }

    private fun sendJson(obj: JSONObject) {
        webSocket?.send(obj.toString())
    }

    private fun wakeScreenAndShowUi() {
        try {
            val pm = appContext.getSystemService(PowerManager::class.java)
            @Suppress("DEPRECATION")
            val wl = pm?.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "mosen:phone_call_wake",
            )
            wl?.acquire(6_000L)
        } catch (_: Throwable) {
            // ignore wake lock restrictions
        }
        try {
            val intent = Intent(appContext, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            appContext.startActivity(intent)
        } catch (_: Throwable) {
            // ignore background activity launch restrictions
        }
    }

    companion object {
        private const val TAG = "PhoneTerminalEngine"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        @Volatile
        private var singleton: PhoneTerminalEngine? = null

        fun get(context: Context): PhoneTerminalEngine {
            return singleton ?: synchronized(this) {
                singleton ?: PhoneTerminalEngine(context.applicationContext).also { singleton = it }
            }
        }
    }
}
