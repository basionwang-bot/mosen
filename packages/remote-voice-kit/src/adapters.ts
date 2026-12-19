/**
 * Pluggable macOS desktop voice-assistant target descriptors.
 * Keeping vendor bundle paths isolated inside adapters allows the shared protocol,
 * virtual audio driver, and mobile/web clients to stay completely provider-neutral.
 */

export interface DesktopVoiceAssistantAdapter {
  readonly id: string;
  readonly displayName: string;
  /** Absolute `.app` bundle path launched via NSWorkspace on macOS. */
  readonly appPath: string;
  /** macOS CFBundleIdentifier used to detect process health and locate AX text fields. */
  readonly bundleId: string;
  /** Minimum macOS major version required by this assistant (default 26 for Skydive). */
  readonly minMacOsMajor: number;
}

/**
 * Default adapter for OpenAI ChatGPT's native macOS Skydive computer-control assistant
 * (bundled inside ChatGPT.app on macOS 26+).
 */
export const SKYDIVE_DESKTOP_ASSISTANT: DesktopVoiceAssistantAdapter = Object.freeze({
  id: "skydive",
  displayName: "ChatGPT Skydive",
  appPath: "/Applications/ChatGPT.app/Contents/Resources/Skydive.app",
  bundleId: "com.openai.sky.dive",
  minMacOsMajor: 26,
});

/**
 * Builds a validated custom adapter for any macOS desktop voice or Codex-powered assistant.
 */
export function createCustomVoiceAssistantAdapter(input: {
  id: string;
  displayName: string;
  appPath: string;
  bundleId: string;
  minMacOsMajor?: number;
}): DesktopVoiceAssistantAdapter {
  const id = input.id.trim();
  const displayName = input.displayName.trim();
  const appPath = input.appPath.trim();
  const bundleId = input.bundleId.trim();
  const minMacOsMajor = input.minMacOsMajor ?? 14;

  if (!id) throw new Error("Voice assistant adapter requires a non-empty id.");
  if (!displayName) throw new Error("Voice assistant adapter requires a non-empty displayName.");
  if (!appPath.startsWith("/") || !appPath.endsWith(".app")) {
    throw new Error("Voice assistant appPath must be an absolute macOS .app bundle path.");
  }
  if (!/^[A-Za-z0-9.-]+$/.test(bundleId)) {
    throw new Error("Voice assistant bundleId contains invalid characters.");
  }
  if (!Number.isInteger(minMacOsMajor) || minMacOsMajor < 12) {
    throw new Error("Voice assistant minMacOsMajor must be an integer >= 12.");
  }

  return Object.freeze({
    id,
    displayName,
    appPath,
    bundleId,
    minMacOsMajor,
  });
}
