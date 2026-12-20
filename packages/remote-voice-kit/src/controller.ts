import type { ChildProcessWithoutNullStreams } from "node:child_process";
import { execFile, spawn } from "node:child_process";
import { existsSync } from "node:fs";
import path from "node:path";
import { promisify } from "node:util";
import type { DesktopVoiceAssistantAdapter } from "./adapters.js";
import { SKYDIVE_DESKTOP_ASSISTANT } from "./adapters.js";
import type {
  RemoteVoiceControlMode,
  RemoteVoiceControlReason,
  RemoteVoiceControlState,
} from "./protocol.js";
import { parseRemoteVoiceControlState } from "./protocol.js";

const execFileAsync = promisify(execFile);

const VOICE_BRIDGE_RESTORE_FILENAME = "voice-bridge-restore.json";
const PROBE_CACHE_TTL_MS = 4_000;
const PROBE_TIMEOUT_MS = 3_500;
const MAX_STDIN_BACKPRESSURE_BYTES = 64 * 1024;
const CHILD_IDLE_EXIT_MS = 400;
const DRIVER_INSTALL_TIMEOUT_MS = 90_000;
const DRIVER_RELOAD_POLL_ATTEMPTS = 12;
const DRIVER_RELOAD_POLL_INTERVAL_MS = 500;

const INSTALL_DRIVER_APPLESCRIPT = [
  "on run argv",
  "  set srcPath to item 1 of argv",
  '  set dstPath to "/Library/Audio/Plug-Ins/HAL/MosenAudio.driver"',
  '  set cmd to "mkdir -p \'/Library/Audio/Plug-Ins/HAL\' && rm -rf " & quoted form of dstPath & " && cp -R " & quoted form of srcPath & " " & quoted form of dstPath & " && chown -R root:wheel " & quoted form of dstPath & " && chmod -R 755 " & quoted form of dstPath & " && (xattr -dr com.apple.quarantine " & quoted form of dstPath & " 2>/dev/null || true) && (launchctl kickstart -kp system/com.apple.audio.coreaudiod >/dev/null 2>&1 || killall coreaudiod >/dev/null 2>&1 || true)"',
  '  do shell script cmd with administrator privileges with prompt "Mosen needs administrator permission to activate its bundled virtual microphone driver (no reboot required, ~1 second)."',
  "end run",
].join("\n");

export interface InstallVirtualMicResult {
  ok: boolean;
  cancelled?: boolean;
  error?: string;
}

export interface DesktopVoiceControlDeps {
  platform: NodeJS.Platform;
  /** Writable state directory used to persist the user's original macOS mic UID for crash recovery. */
  userDataDir: string;
  /** Path to compiled universal `mosen-voice-bridge` helper binary. */
  voiceBridgePath?: string;
  /** Path to bundled universal `MosenAudio.driver` CoreAudio HAL bundle for 1-tap activation. */
  bundledDriverPath?: string;
  /** Target desktop assistant descriptor (defaults to `SKYDIVE_DESKTOP_ASSISTANT`). */
  assistant?: DesktopVoiceAssistantAdapter;
  /** Returns true when the host desktop is locked so voice control stops immediately. */
  isLocked: () => boolean;
  /** Optional overrides / test seams. */
  appPath?: string;
  bundleId?: string;
  spawnBridge?: (binaryPath: string, args: string[]) => ChildProcessWithoutNullStreams;
  execProbe?: (binaryPath: string, args: string[]) => Promise<{ stdout: string }>;
  execInstallDriver?: (driverPath: string) => Promise<InstallVirtualMicResult>;
  reloadPollIntervalMs?: number;
}

export interface DesktopVoiceControlController {
  probe: (options?: { force?: boolean }) => Promise<RemoteVoiceControlState>;
  start: (
    sessionId: string,
    mode: RemoteVoiceControlMode,
    onState: (state: RemoteVoiceControlState) => void,
  ) => Promise<RemoteVoiceControlState>;
  setMuted: (sessionId: string, muted: boolean) => void;
  pushAudio: (sessionId: string, pcmBase64: string, sampleRate?: number) => void;
  sendText: (sessionId: string, text: string) => void;
  installVirtualMic: (
    sessionId: string,
    onState: (state: RemoteVoiceControlState) => void,
  ) => Promise<RemoteVoiceControlState>;
  stop: (sessionId?: string, options?: { emergency?: boolean }) => Promise<RemoteVoiceControlState>;
  restorePendingMic: () => Promise<void>;
  dispose: () => void;
}

function unavailableState(
  reason: RemoteVoiceControlReason,
  message: string,
): RemoteVoiceControlState {
  return {
    available: false,
    active: false,
    muted: false,
    assistantRunning: false,
    reason,
    message,
  };
}

/**
 * Dual-mode desktop voice-control orchestrator:
 * - `virtual_mic`: Streams low-latency 16kHz PCM audio from mobile/web directly into the
 *   bundled `MosenAudio.driver` CoreAudio loopback microphone while isolating ambient room sound.
 * - `text_fallback`: Zero-driver instant fallback that switches the assistant into Typing mode
 *   and injects transcribed commands via AXUIElement + clipboard save/restore.
 * - Supports 1-tap zero-reboot driver activation with live in-place hot-upgrade.
 */
export function createDesktopVoiceControl(
  deps: DesktopVoiceControlDeps,
): DesktopVoiceControlController {
  const assistant = deps.assistant ?? SKYDIVE_DESKTOP_ASSISTANT;
  const appPath = deps.appPath ?? assistant.appPath;
  const bundleId = deps.bundleId ?? assistant.bundleId;
  const stateFilePath = path.join(deps.userDataDir, VOICE_BRIDGE_RESTORE_FILENAME);

  let disposed = false;
  let installingDriver = false;
  let awaitingBridgeStart = false;
  let ownerSessionId: string | null = null;
  let ownerOnState: ((state: RemoteVoiceControlState) => void) | null = null;
  let child: ChildProcessWithoutNullStreams | null = null;
  let stdoutBuf = "";
  let stopKillTimer: NodeJS.Timeout | undefined;
  let cachedProbe: { at: number; state: RemoteVoiceControlState } | null = null;
  let liveState: RemoteVoiceControlState = unavailableState(
    deps.platform === "darwin" ? "unavailable" : "unsupported_os",
    deps.platform === "darwin"
      ? "Voice control bridge binary is not ready"
      : `Requires macOS ${assistant.minMacOsMajor} or later`,
  );

  function hasBridgeBinary(): string | null {
    if (deps.platform !== "darwin") return null;
    if (!deps.voiceBridgePath) return null;
    if (!deps.spawnBridge && !deps.execProbe && !existsSync(deps.voiceBridgePath)) return null;
    return deps.voiceBridgePath;
  }

  function hasBundledDriver(): string | null {
    if (deps.platform !== "darwin") return null;
    if (!deps.bundledDriverPath) return null;
    if (
      !deps.execInstallDriver &&
      !existsSync(path.join(deps.bundledDriverPath, "Contents", "Info.plist"))
    ) {
      return null;
    }
    return deps.bundledDriverPath;
  }

  function enrichState(state: RemoteVoiceControlState): RemoteVoiceControlState {
    const virtualMicReady = state.virtualMicReady ?? state.transportMode === "virtual_mic";
    const canInstallVirtualMic = Boolean(hasBundledDriver()) && !virtualMicReady;
    return {
      ...state,
      virtualMicReady,
      canInstallVirtualMic,
      installingVirtualMic: installingDriver,
    };
  }

  function commonArgs(): string[] {
    return ["--app-path", appPath, "--bundle-id", bundleId, "--state-file", stateFilePath];
  }

  function writeChildCommand(payload: Record<string, unknown>, allowDrop = false): boolean {
    if (!child || child.killed || !child.stdin.writable) return false;
    if (allowDrop && child.stdin.writableLength > MAX_STDIN_BACKPRESSURE_BYTES) {
      return false;
    }
    try {
      child.stdin.write(`${JSON.stringify(payload)}\n`);
      return true;
    } catch {
      return false;
    }
  }

  function teardownChild(forceKill = false) {
    clearTimeout(stopKillTimer);
    stopKillTimer = undefined;
    awaitingBridgeStart = false;
    const target = child;
    child = null;
    stdoutBuf = "";
    if (!target) return;
    try {
      target.stdin.end();
    } catch {
      // Already closed.
    }
    if (forceKill) {
      try {
        target.kill("SIGTERM");
      } catch {
        // Already exited.
      }
    }
  }

  function emitOwnerState(next: RemoteVoiceControlState) {
    const enriched = enrichState(next);
    liveState = enriched;
    cachedProbe = { at: Date.now(), state: enriched };
    ownerOnState?.(enriched);
  }

  function ensureChild(): ChildProcessWithoutNullStreams | null {
    if (child && !child.killed) return child;
    const bin = hasBridgeBinary();
    if (!bin) return null;
    const args = ["--bridge", ...commonArgs()];
    const proc = deps.spawnBridge
      ? deps.spawnBridge(bin, args)
      : spawn(bin, args, { stdio: ["pipe", "pipe", "pipe"] });
    child = proc;
    stdoutBuf = "";

    proc.stdout.setEncoding("utf8");
    proc.stdout.on("data", (chunk: string) => {
      if (child !== proc) return;
      stdoutBuf += chunk;
      let nl = stdoutBuf.indexOf("\n");
      while (nl !== -1) {
        const line = stdoutBuf.slice(0, nl).trim();
        stdoutBuf = stdoutBuf.slice(nl + 1);
        nl = stdoutBuf.indexOf("\n");
        if (!line) continue;
        try {
          const parsed = JSON.parse(line) as { type?: string };
          if (parsed.type === "state") {
            const next = parseRemoteVoiceControlState(parsed);
            if (next) {
              if (next.active) {
                awaitingBridgeStart = false;
                emitOwnerState(next);
              } else if (awaitingBridgeStart) {
                // Ignore stale idle snapshots (e.g. bridge boot or prior stop) while waiting
                // for our in-flight `start` command; still propagate real startup failures.
                if (!next.available || next.reason) {
                  awaitingBridgeStart = false;
                  emitOwnerState(next);
                }
              } else {
                emitOwnerState(next);
              }
            }
          }
        } catch {
          // Ignore malformed bridge output line.
        }
      }
    });

    proc.on("exit", () => {
      if (child === proc) {
        child = null;
        stdoutBuf = "";
        awaitingBridgeStart = false;
        if (liveState.active) {
          emitOwnerState({
            ...liveState,
            active: false,
            muted: false,
          });
        }
      }
    });

    return proc;
  }

  async function probe(options?: { force?: boolean }): Promise<RemoteVoiceControlState> {
    if (deps.isLocked()) {
      return unavailableState("locked", "Host computer is locked");
    }
    if (deps.platform !== "darwin") {
      return unavailableState(
        "unsupported_os",
        `Requires macOS ${assistant.minMacOsMajor} or later`,
      );
    }
    if (child && liveState.active && !options?.force) {
      return enrichState(liveState);
    }
    const now = Date.now();
    if (!options?.force && cachedProbe && now - cachedProbe.at < PROBE_CACHE_TTL_MS) {
      return enrichState(cachedProbe.state);
    }
    const bin = hasBridgeBinary();
    if (!bin) {
      return unavailableState("unavailable", "Voice control bridge binary is missing");
    }
    try {
      const args = ["--probe", ...commonArgs()];
      const { stdout } = deps.execProbe
        ? await deps.execProbe(bin, args)
        : await execFileAsync(bin, args, { timeout: PROBE_TIMEOUT_MS, encoding: "utf8" });
      const firstLine = stdout.trim().split("\n").at(-1) ?? "";
      const parsed = firstLine ? parseRemoteVoiceControlState(JSON.parse(firstLine)) : null;
      const base = parsed ?? unavailableState("error", "Unable to read voice bridge state");
      const merged =
        child && (liveState.active || awaitingBridgeStart)
          ? {
              ...base,
              active: liveState.active,
              muted: liveState.muted,
              transportMode: base.virtualMicReady ? base.transportMode : liveState.transportMode,
            }
          : base;
      const resolved = enrichState(merged);
      liveState = resolved;
      cachedProbe = { at: Date.now(), state: resolved };
      return resolved;
    } catch {
      return unavailableState("error", "Voice control environment probe failed");
    }
  }

  async function start(
    sessionId: string,
    _mode: RemoteVoiceControlMode,
    onState: (state: RemoteVoiceControlState) => void,
  ): Promise<RemoteVoiceControlState> {
    if (disposed) {
      return unavailableState("unavailable", "Controller has been disposed");
    }
    if (deps.isLocked()) {
      const locked = unavailableState("locked", "Host computer is locked");
      onState(locked);
      return locked;
    }
    const probed =
      cachedProbe?.state.available && Date.now() - cachedProbe.at < PROBE_CACHE_TTL_MS
        ? enrichState(cachedProbe.state)
        : await probe({ force: true });
    if (!probed.available) {
      onState(probed);
      return probed;
    }

    if (ownerSessionId && ownerSessionId !== sessionId && ownerOnState) {
      const prevCb = ownerOnState;
      prevCb({ ...liveState, active: false, muted: false });
    }
    clearTimeout(stopKillTimer);
    stopKillTimer = undefined;
    ownerSessionId = sessionId;
    ownerOnState = onState;
    awaitingBridgeStart = true;

    const proc = ensureChild();
    if (!proc) {
      awaitingBridgeStart = false;
      const errState = unavailableState("unavailable", "Voice control bridge binary is missing");
      onState(errState);
      return errState;
    }

    const optimistic: RemoteVoiceControlState = enrichState({
      ...probed,
      active: true,
      muted: false,
    });
    // Hold back `ownerOnState({ active: true })` until the native bridge confirms the assistant
    // has opened the virtual mic, while allowing early audio/text packets into the pre-roll buffer.
    liveState = optimistic;
    cachedProbe = { at: Date.now(), state: optimistic };
    writeChildCommand({ type: "start", muted: false });
    return optimistic;
  }

  function setMuted(sessionId: string, muted: boolean) {
    if (ownerSessionId !== sessionId || !child) return;
    writeChildCommand({ type: "mute", muted });
    emitOwnerState({ ...liveState, muted });
  }

  function pushAudio(sessionId: string, pcmBase64: string, sampleRate = 16_000) {
    if (ownerSessionId !== sessionId || !child || !liveState.active || liveState.muted) return;
    writeChildCommand({ type: "audio", pcmBase64, sampleRate }, true);
  }

  function sendText(sessionId: string, text: string) {
    if (ownerSessionId !== sessionId || !child || !liveState.active || liveState.muted) return;
    const trimmed = text.trim();
    if (!trimmed) return;
    writeChildCommand({ type: "text", text: trimmed });
  }

  async function runBundledDriverInstaller(driverPath: string): Promise<InstallVirtualMicResult> {
    if (deps.execInstallDriver) {
      return deps.execInstallDriver(driverPath);
    }
    try {
      await execFileAsync(
        "/usr/bin/osascript",
        ["-e", INSTALL_DRIVER_APPLESCRIPT, "--", driverPath],
        { timeout: DRIVER_INSTALL_TIMEOUT_MS, encoding: "utf8" },
      );
      return { ok: true };
    } catch (error) {
      const detail =
        error && typeof error === "object" && "stderr" in error
          ? String((error as { stderr?: unknown }).stderr ?? "")
          : error instanceof Error
            ? error.message
            : "";
      if (detail.includes("-128") || /cancel/i.test(detail)) {
        return { ok: false, cancelled: true };
      }
      return { ok: false, error: detail.trim() || "Failed to activate virtual microphone driver" };
    }
  }

  async function installVirtualMic(
    sessionId: string,
    onState: (state: RemoteVoiceControlState) => void,
  ): Promise<RemoteVoiceControlState> {
    const publish = (next: RemoteVoiceControlState) => {
      const enriched = enrichState(next);
      liveState = enriched;
      cachedProbe = { at: Date.now(), state: enriched };
      onState(enriched);
      if (ownerOnState && ownerOnState !== onState) {
        ownerOnState(enriched);
      }
      return enriched;
    };

    if (disposed || deps.platform !== "darwin") {
      return publish(
        unavailableState("unsupported_os", "Virtual microphone activation requires macOS"),
      );
    }
    if (deps.isLocked()) {
      return publish(unavailableState("locked", "Host computer is locked"));
    }
    const driverPath = hasBundledDriver();
    if (!driverPath) {
      return publish({
        ...liveState,
        message: "Bundled MosenAudio.driver was not found",
      });
    }
    if (installingDriver) {
      return publish(liveState);
    }

    installingDriver = true;
    publish({ ...liveState, message: undefined });

    const installResult = await runBundledDriverInstaller(driverPath);
    installingDriver = false;

    if (!installResult.ok) {
      const refreshed = await probe({ force: true });
      return publish({
        ...refreshed,
        message: installResult.cancelled
          ? undefined
          : (installResult.error ?? "Failed to activate virtual microphone"),
      });
    }

    const pollInterval = deps.reloadPollIntervalMs ?? DRIVER_RELOAD_POLL_INTERVAL_MS;
    let latest = await probe({ force: true });
    for (let attempt = 0; attempt < DRIVER_RELOAD_POLL_ATTEMPTS; attempt += 1) {
      if (latest.virtualMicReady) break;
      await new Promise((resolve) => setTimeout(resolve, pollInterval));
      if (disposed) break;
      latest = await probe({ force: true });
    }

    if (
      latest.virtualMicReady &&
      ownerSessionId === sessionId &&
      liveState.active &&
      child &&
      !child.killed
    ) {
      awaitingBridgeStart = true;
      writeChildCommand({ type: "start", muted: liveState.muted });
      return publish({
        ...latest,
        active: true,
        muted: liveState.muted,
        transportMode: "virtual_mic",
        message: undefined,
      });
    }

    return publish({
      ...latest,
      message: latest.virtualMicReady
        ? undefined
        : "Driver installed; wait 2 seconds for CoreAudio reload and probe again",
    });
  }

  async function stop(
    sessionId?: string,
    options?: { emergency?: boolean },
  ): Promise<RemoteVoiceControlState> {
    if (sessionId && ownerSessionId && ownerSessionId !== sessionId) {
      return liveState;
    }
    const emergency = Boolean(options?.emergency);
    const prevCallback = ownerOnState;
    awaitingBridgeStart = false;
    ownerSessionId = null;
    ownerOnState = null;

    if (child) {
      writeChildCommand({ type: "stop", emergency });
      const activeProc = child;
      clearTimeout(stopKillTimer);
      stopKillTimer = setTimeout(() => {
        if (child === activeProc) {
          teardownChild(true);
        }
      }, CHILD_IDLE_EXIT_MS);
      stopKillTimer.unref?.();
    }

    const stoppedState: RemoteVoiceControlState = {
      ...liveState,
      active: false,
      muted: false,
    };
    liveState = stoppedState;
    cachedProbe = { at: Date.now(), state: stoppedState };
    prevCallback?.(stoppedState);
    return stoppedState;
  }

  async function restorePendingMic(): Promise<void> {
    const bin = hasBridgeBinary();
    if (!bin) return;
    if (!deps.execProbe && !existsSync(stateFilePath)) return;
    try {
      const args = ["--restore", "--state-file", stateFilePath];
      if (deps.execProbe) {
        await deps.execProbe(bin, args);
      } else {
        await execFileAsync(bin, args, { timeout: PROBE_TIMEOUT_MS, encoding: "utf8" });
      }
    } catch {
      // Non-fatal crash recovery check.
    }
  }

  function dispose() {
    disposed = true;
    awaitingBridgeStart = false;
    ownerSessionId = null;
    ownerOnState = null;
    if (child) {
      writeChildCommand({ type: "stop", emergency: false });
      teardownChild(true);
    }
  }

  return {
    probe,
    start,
    setMuted,
    pushAudio,
    sendText,
    installVirtualMic,
    stop,
    restorePendingMic,
    dispose,
  };
}
