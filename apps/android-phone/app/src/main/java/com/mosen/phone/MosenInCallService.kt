package com.mosen.phone

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.telecom.VideoProfile
import androidx.core.content.ContextCompat

/**
 * Native Android InCallService: gives Mosen Phone zero-root control over real cellular call states,
 * speakerphone audio routing, standard DTMF keypad tones, auto-answering unknown callers, and
 * seamless human takeover.
 */
class MosenInCallService : InCallService() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var trackedCall: Call? = null

    private val callCallback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            dispatchState(call, state)
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        trackedCall?.unregisterCallback(callCallback)
        trackedCall = null
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        trackedCall?.unregisterCallback(callCallback)
        trackedCall = call
        call.registerCallback(callCallback)

        val number = call.details?.handle?.schemeSpecificPart?.trim().orEmpty()
        val state = call.details?.state ?: Call.STATE_NEW
        val isIncoming = state == Call.STATE_RINGING

        if (isIncoming) {
            val contactName = lookupContactName(number)
            PhoneTerminalEngine.get(this).onIncomingSystemCall(
                phoneNumber = number.ifEmpty { "未知号码" },
                contactName = contactName,
                isKnownContact = contactName != null,
            )
        } else {
            dispatchState(call, state)
        }

        // Bring the terminal call screen to front so the owner sees live captions and takeover controls.
        val uiIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        try {
            startActivity(uiIntent)
        } catch (_: Throwable) {
            // background start fallback handled by foreground notification
        }
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        if (trackedCall === call) {
            call.unregisterCallback(callCallback)
            trackedCall = null
            setMicrophoneMuted(false)
            PhoneTerminalEngine.get(this).onSystemCallStateChanged("ended", null)
        }
    }

    private fun dispatchState(call: Call, state: Int) {
        val mapped = when (state) {
            Call.STATE_DIALING, Call.STATE_CONNECTING -> "dialing"
            Call.STATE_RINGING -> "ringing"
            Call.STATE_ACTIVE -> "active"
            Call.STATE_DISCONNECTED -> "ended"
            else -> null
        } ?: return
        val disconnectReason = if (state == Call.STATE_DISCONNECTED) {
            call.details?.disconnectCause?.label?.toString()
        } else {
            null
        }
        PhoneTerminalEngine.get(this).onSystemCallStateChanged(mapped, disconnectReason)
    }

    fun setSpeakerRoute(speaker: Boolean) {
        try {
            setAudioRoute(
                if (speaker) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_EARPIECE,
            )
        } catch (_: Throwable) {
            // ignore route failure
        }
    }

    fun setMicrophoneMuted(muted: Boolean) {
        try {
            setMuted(muted)
        } catch (_: Throwable) {
            // ignore mute failure
        }
    }

    fun answerCurrentCall() {
        try {
            trackedCall?.answer(VideoProfile.STATE_AUDIO_ONLY)
        } catch (_: Throwable) {
            // ignore
        }
    }

    fun hangupCurrentCall() {
        try {
            trackedCall?.disconnect()
        } catch (_: Throwable) {
            // ignore
        }
    }

    fun playDtmfDigits(digits: String) {
        val call = trackedCall ?: return
        var delayMs = 0L
        for (ch in digits) {
            if (ch == ',') {
                delayMs += 900L
                continue
            }
            if (ch in '0'..'9' || ch == '*' || ch == '#') {
                val toneDelay = delayMs
                mainHandler.postDelayed({
                    try {
                        call.playDtmfTone(ch)
                    } catch (_: Throwable) {
                        // ignore
                    }
                }, toneDelay)
                mainHandler.postDelayed({
                    try {
                        call.stopDtmfTone()
                    } catch (_: Throwable) {
                        // ignore
                    }
                }, toneDelay + 180L)
                delayMs += 300L
            }
        }
    }

    private fun lookupContactName(phoneNumber: String): String? {
        if (phoneNumber.isBlank()) return null
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        return try {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(phoneNumber),
            )
            contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
            }
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        @Volatile
        var instance: MosenInCallService? = null
            private set
    }
}
