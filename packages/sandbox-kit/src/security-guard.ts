import { SandboxSecurityError } from "./contracts.js";

export const SANDBOX_SECURITY_REFUSAL_MESSAGE =
  "This command is blocked by the platform security boundary.";

export type SandboxSecurityRefusalReason =
  | "cloud_metadata"
  | "escape_primitive"
  | "host_sensitive_path"
  | "container_socket";

const CLOUD_METADATA_PATTERNS: readonly RegExp[] = [
  /(?:^|[^\d.])169\.254\.169\.254(?:$|[^\d.])/,
  /(?:^|[^\d.])169\.254\.170\.2(?:$|[^\d.])/,
  /(?:^|[^\d.])100\.100\.100\.200(?:$|[^\d.])/,
  /\bmetadata\.google\.internal\b/i,
  /\bmetadata\.tencentyun\.com\b/i,
  /\bmetadata\.goog\b/i,
  /\bfd00:ec2::254\b/i,
  /\b0xa9fea9fe\b/i,
  /\b2852039166\b/,
];

const CONTAINER_SOCKET_PATTERNS: readonly RegExp[] = [
  /(?:^|[\s"'=/])docker\.sock\b/i,
  /(?:^|[\s"'=/])containerd\.sock\b/i,
  /(?:^|[\s"'=/])crio\.sock\b/i,
  /(?:^|[\s"'=/])podman\.sock\b/i,
];

const HOST_SENSITIVE_PATH_PATTERNS: readonly RegExp[] = [
  /\/proc\/1\/root(?:$|\/|\s)/i,
  /\/proc\/1\/ns(?:$|\/|\s)/i,
  /\/proc\/1\/environ\b/i,
  /\/proc\/1\/cmdline\b/i,
  /\/proc\/1\/maps\b/i,
  /\/proc\/kcore\b/i,
  /\/proc\/kallsyms\b/i,
  /\/proc\/sysrq-trigger\b/i,
  /\/proc\/sys\/kernel(?:$|\/|\s)/i,
  /\/sys\/fs\/cgroup\/release_agent\b/i,
  /\/sys\/kernel(?:$|\/)/i,
  /\/dev\/k?mem\b/i,
  /\/dev\/port\b/i,
  /\/dev\/sd[a-z][0-9]*\b/i,
  /\/dev\/vd[a-z][0-9]*\b/i,
  /\/dev\/nvme[0-9a-z]*\b/i,
  /\/etc\/shadow\b/i,
];

const ESCAPE_PRIMITIVES = [
  "nsenter",
  "unshare",
  "chroot",
  "pivot_root",
  "mount",
  "umount",
  "modprobe",
  "insmod",
  "rmmod",
  "kexec",
  "debugfs",
  "capsh",
  "setcap",
  "sysctl",
  "iptables",
  "nft",
  "bpftool",
] as const;

const ESCAPE_COMMAND_PATTERN = new RegExp(
  `(?:^|[;&|\\n\`(\\[\\s])(?:sudo|env|xargs|command|nohup|timeout(?:\\s+[^\\s]+)?|sh\\s+-c|bash\\s+-c)?\\s*(?:\\/[A-Za-z0-9_./-]+\\/)?(?:${ESCAPE_PRIMITIVES.join("|")})(?:$|\\s|[;|&)])`,
  "i",
);

/** Collapse inline quotes and backslashes so obfuscated literals cannot bypass checks. */
function normalizeLiteralsForSecurityCheck(input: string): string {
  return input.replace(/['"`\\]/g, "");
}

/** Check whether an explicit file path references a container socket or sensitive host path. */
export function isSensitiveHostFilePath(filePath: string): boolean {
  const normalized = normalizeLiteralsForSecurityCheck(filePath.trim());
  if (!normalized) return false;
  return (
    CONTAINER_SOCKET_PATTERNS.some((pattern) => pattern.test(normalized)) ||
    HOST_SENSITIVE_PATH_PATTERNS.some((pattern) => pattern.test(normalized))
  );
}

/**
 * Hard security boundary for sandbox commands.
 * Blocks cloud metadata probing, container sockets, sensitive host/kernel paths,
 * and container-escape primitives.
 */
export function sandboxSecurityGuardRefusal(
  command: string,
): SandboxSecurityRefusalReason | undefined {
  const normalized = normalizeLiteralsForSecurityCheck(command);
  if (CLOUD_METADATA_PATTERNS.some((pattern) => pattern.test(normalized))) {
    return "cloud_metadata";
  }
  if (CONTAINER_SOCKET_PATTERNS.some((pattern) => pattern.test(normalized))) {
    return "container_socket";
  }
  if (HOST_SENSITIVE_PATH_PATTERNS.some((pattern) => pattern.test(normalized))) {
    return "host_sensitive_path";
  }
  if (ESCAPE_COMMAND_PATTERN.test(command) || ESCAPE_COMMAND_PATTERN.test(normalized)) {
    return "escape_primitive";
  }
  return undefined;
}

/** Throws `SandboxSecurityError` if the command violates the sandbox security boundary. */
export function assertSafeSandboxCommand(command: string): void {
  const reason = sandboxSecurityGuardRefusal(command);
  if (reason) {
    throw new SandboxSecurityError(reason, SANDBOX_SECURITY_REFUSAL_MESSAGE);
  }
}
