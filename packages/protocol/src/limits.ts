/** Canonical safety caps, blocked credential segments, and origin validators for Mosen nodes. */

export const USER_DEVICE_CONNECT_PATH = "/api/v1/user-device/connect";
export const USER_DEVICE_REVOKED_HEADER = "x-mosen-device-revoked";

export const HOST_COMPUTER_MAX_BYTES = 12 * 1024 * 1024;
export const HOST_COMPUTER_MAX_FILE_BYTES = 8 * 1024 * 1024;
export const HOST_COMPUTER_DIRECT_UPLOAD_MAX_BYTES = 100 * 1024 * 1024;
export const HOST_WEB_FETCH_MAX_BYTES = 2 * 1024 * 1024;
export const HOST_WEB_FETCH_MAX_TIMEOUT_MS = 30_000;
export const USER_DEVICE_MAX_MESSAGE_BYTES = HOST_COMPUTER_MAX_BYTES + 4096;

/** Sensitive user credential directories that local home-file helpers never expose. */
export const BLOCKED_CREDENTIAL_SEGMENTS: ReadonlySet<string> = new Set([
  ".ssh",
  ".gnupg",
  ".aws",
  ".kube",
  ".netrc",
  ".npmrc",
  ".docker",
  "keychains",
]);

function isLoopbackHost(hostname: string): boolean {
  const clean = hostname.replace(/^\[|\]$/g, "").toLowerCase();
  return clean === "localhost" || clean === "127.0.0.1" || clean === "::1";
}

/**
 * Validates that a Mosen server URL uses `https:` (or `http:` strictly on local loopback)
 * and strips credentials/paths down to its canonical origin.
 */
export function parseSecureServerOrigin(rawUrl: string): URL {
  let parsed: URL;
  try {
    parsed = new URL(rawUrl.trim());
  } catch {
    throw new Error(`Invalid Mosen server URL: "${rawUrl}"`);
  }
  if (parsed.username || parsed.password) {
    throw new Error("Server URL must not embed credentials.");
  }
  const allowedProtocol =
    parsed.protocol === "https:" ||
    (parsed.protocol === "http:" && isLoopbackHost(parsed.hostname));
  if (!allowedProtocol) {
    throw new Error(
      "Local device pairing requires an HTTPS server origin (or localhost loopback).",
    );
  }
  return new URL(parsed.origin);
}

/** Builds the outbound WebSocket tunnel endpoint (`wss://` or loopback `ws://`) for a node. */
export function buildDeviceTunnelUrl(serverUrl: string): URL {
  const origin = parseSecureServerOrigin(serverUrl);
  const wsUrl = new URL(USER_DEVICE_CONNECT_PATH, origin);
  wsUrl.protocol = origin.protocol === "https:" ? "wss:" : "ws:";
  return wsUrl;
}
