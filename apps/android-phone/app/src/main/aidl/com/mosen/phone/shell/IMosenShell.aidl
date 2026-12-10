package com.mosen.phone.shell;

import android.os.Bundle;
import android.os.IBinder;

/**
 * Binder contract served by the UID 2000 (Android shell) helper process.
 * Strictly restricted to the paired Mosen Phone app UID.
 */
interface IMosenShell {
    /** Returns [uid, pid] of the helper process. */
    int[] identity() = 1;

    /** Read-only check of cellular digital call audio routes (DIRECT / REDIRECT). */
    Bundle probeCallAudio(int mode) = 2;

    /** Opens silent digital downlink (16kHz PCM) and uplink (playRate PCM) pipes for an active PSTN call. */
    Bundle openCallAudio(int mode, IBinder owner) = 3;

    /** Immediately flushes queued uplink audio for low-latency barge-in interruption. */
    boolean flushCallAudio(IBinder owner) = 4;

    /** Stops the active call audio session and releases AudioRecord/AudioTrack/pipes. */
    void stopCallAudio(IBinder owner, String reason) = 5;

    /** Returns live diagnostics (bytes transferred, peak level, routed devices). */
    Bundle callAudioStats(IBinder owner) = 6;

    /** Executes a shell command under UID 2000 for diagnostics and device automation. */
    Bundle runCommand(String command) = 7;

    /** Releases all active resources held by the helper without exiting the daemon. */
    void releaseAll() = 8;

    /**
     * Executes a virtual-display action (probe, ensure, close, status, list_apps, launch_app,
     * screenshot, ui_tree, tap, swipe, key, type_text, takeover) strictly isolated from display 0.
     */
    Bundle virtualDisplayAction(String action, in Bundle args) = 9;
}
