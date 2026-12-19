/**
 * Provider-neutral wire protocol and deterministic validators for remote desktop voice control.
 * Zero third-party runtime dependencies — safe to share across Node, Electron, Web, and Mobile.
 */

export type RemoteVoiceControlReason =
  | "unsupported_os"
  | "assistant_missing"
  | "virtual_mic_missing"
  | "locked"
  | "permission_denied"
  | "unavailable"
  | "error";

export type RemoteVoiceControlTransport = "virtual_mic" | "text_fallback";

export type RemoteVoiceControlMode = "continuous" | "hold";

export interface RemoteVoiceControlState {
  available: boolean;
  active: boolean;
  muted: boolean;
  assistantRunning: boolean;
  transportMode?: RemoteVoiceControlTransport;
  virtualMicReady?: boolean;
  canInstallVirtualMic?: boolean;
  installingVirtualMic?: boolean;
  virtualMicName?: string;
  reason?: RemoteVoiceControlReason;
  message?: string;
}

export type RemoteVoiceClientSignal =
  | { type: "voiceControlProbe" }
  | { type: "voiceControlStart"; mode?: RemoteVoiceControlMode }
  | { type: "voiceControlMute"; muted: boolean }
  | { type: "voiceControlAudio"; pcmBase64: string; sampleRate?: number }
  | { type: "voiceControlText"; text: string }
  | { type: "voiceControlInstallDriver" }
  | { type: "voiceControlStop"; emergency?: boolean };

export type RemoteVoiceDesktopSignal = {
  type: "voiceControlState";
  state: RemoteVoiceControlState;
};

export const REMOTE_VOICE_LIMITS = {
  maxPcmBase64Chars: 48_000,
  minSampleRate: 8_000,
  maxSampleRate: 48_000,
  maxTextChars: 8_000,
  maxVirtualMicNameChars: 128,
  maxMessageChars: 500,
} as const;

const VALID_REASONS = new Set<RemoteVoiceControlReason>([
  "unsupported_os",
  "assistant_missing",
  "virtual_mic_missing",
  "locked",
  "permission_denied",
  "unavailable",
  "error",
]);

const VALID_TRANSPORTS = new Set<RemoteVoiceControlTransport>(["virtual_mic", "text_fallback"]);

export function parseRemoteVoiceControlState(raw: unknown): RemoteVoiceControlState | null {
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) return null;
  const rec = raw as Record<string, unknown>;
  if (
    typeof rec.available !== "boolean" ||
    typeof rec.active !== "boolean" ||
    typeof rec.muted !== "boolean" ||
    typeof rec.assistantRunning !== "boolean"
  ) {
    return null;
  }

  const rawTransport =
    typeof rec.transportMode === "string"
      ? (rec.transportMode as RemoteVoiceControlTransport)
      : undefined;
  const transportMode =
    rawTransport && VALID_TRANSPORTS.has(rawTransport) ? rawTransport : undefined;
  const virtualMicReady =
    typeof rec.virtualMicReady === "boolean" ? rec.virtualMicReady : undefined;
  const canInstallVirtualMic =
    typeof rec.canInstallVirtualMic === "boolean" ? rec.canInstallVirtualMic : undefined;
  const installingVirtualMic =
    typeof rec.installingVirtualMic === "boolean" ? rec.installingVirtualMic : undefined;
  const virtualMicName =
    typeof rec.virtualMicName === "string" && rec.virtualMicName.trim()
      ? rec.virtualMicName.trim().slice(0, REMOTE_VOICE_LIMITS.maxVirtualMicNameChars)
      : undefined;
  const rawReason =
    typeof rec.reason === "string" ? (rec.reason as RemoteVoiceControlReason) : undefined;
  const reason = rawReason && VALID_REASONS.has(rawReason) ? rawReason : undefined;
  const message =
    typeof rec.message === "string" && rec.message.trim()
      ? rec.message.trim().slice(0, REMOTE_VOICE_LIMITS.maxMessageChars)
      : undefined;

  return {
    available: rec.available,
    active: rec.active,
    muted: rec.muted,
    assistantRunning: rec.assistantRunning,
    ...(transportMode ? { transportMode } : {}),
    ...(virtualMicReady !== undefined ? { virtualMicReady } : {}),
    ...(canInstallVirtualMic !== undefined ? { canInstallVirtualMic } : {}),
    ...(installingVirtualMic !== undefined ? { installingVirtualMic } : {}),
    ...(virtualMicName ? { virtualMicName } : {}),
    ...(reason ? { reason } : {}),
    ...(message ? { message } : {}),
  };
}

export function parseRemoteVoiceClientSignal(raw: unknown): RemoteVoiceClientSignal | null {
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) return null;
  const rec = raw as Record<string, unknown>;
  switch (rec.type) {
    case "voiceControlProbe":
      return { type: "voiceControlProbe" };
    case "voiceControlInstallDriver":
      return { type: "voiceControlInstallDriver" };
    case "voiceControlStart": {
      if (rec.mode !== undefined && rec.mode !== "continuous" && rec.mode !== "hold") {
        return null;
      }
      return {
        type: "voiceControlStart",
        ...(rec.mode ? { mode: rec.mode } : {}),
      };
    }
    case "voiceControlMute": {
      if (typeof rec.muted !== "boolean") return null;
      return { type: "voiceControlMute", muted: rec.muted };
    }
    case "voiceControlAudio": {
      if (
        typeof rec.pcmBase64 !== "string" ||
        rec.pcmBase64.length === 0 ||
        rec.pcmBase64.length > REMOTE_VOICE_LIMITS.maxPcmBase64Chars
      ) {
        return null;
      }
      if (rec.sampleRate !== undefined) {
        if (
          typeof rec.sampleRate !== "number" ||
          !Number.isInteger(rec.sampleRate) ||
          rec.sampleRate < REMOTE_VOICE_LIMITS.minSampleRate ||
          rec.sampleRate > REMOTE_VOICE_LIMITS.maxSampleRate
        ) {
          return null;
        }
      }
      return {
        type: "voiceControlAudio",
        pcmBase64: rec.pcmBase64,
        ...(typeof rec.sampleRate === "number" ? { sampleRate: rec.sampleRate } : {}),
      };
    }
    case "voiceControlText": {
      if (
        typeof rec.text !== "string" ||
        rec.text.trim().length === 0 ||
        rec.text.length > REMOTE_VOICE_LIMITS.maxTextChars
      ) {
        return null;
      }
      return { type: "voiceControlText", text: rec.text };
    }
    case "voiceControlStop": {
      if (rec.emergency !== undefined && typeof rec.emergency !== "boolean") return null;
      return {
        type: "voiceControlStop",
        ...(typeof rec.emergency === "boolean" ? { emergency: rec.emergency } : {}),
      };
    }
    default:
      return null;
  }
}
