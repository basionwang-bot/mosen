/**
 * Inspectable local host containment & command guard.
 *
 * Every file access and command execution requested on a paired Mosen node passes through
 * these checks locally on the user's machine before touching the filesystem or OS process table.
 */

import { realpath, stat } from "node:fs/promises";
import { homedir } from "node:os";
import path from "node:path";
import { BLOCKED_CREDENTIAL_SEGMENTS, HOST_COMPUTER_MAX_FILE_BYTES } from "@mosen/protocol";
import { sandboxSecurityGuardRefusal } from "@mosen/sandbox-kit";

export interface CommandGuardVerdict {
  allowed: boolean;
  reason?: string;
}

const CATASTROPHIC_PATTERNS: ReadonlyArray<{ pattern: RegExp; reason: string }> = [
  {
    pattern:
      /(?:^|\s|;|&&|\|\|)\s*rm\s+-[a-zA-Z]*r[a-zA-Z]*f?[a-zA-Z]*\s+(?:\/|\*|--no-preserve-root)(?:\s|$)/,
    reason: "Blocked destructive root deletion command",
  },
  {
    pattern: /\b(?:mkfs(?:\.[a-z0-9]+)?|fdisk|diskutil\s+eraseDisk|dd\s+if=.*of=\/dev\/)\b/i,
    reason: "Blocked raw disk formatting or block-device overwrite command",
  },
  {
    pattern: /:\(\)\s*\{\s*:\s*\|\s*:\s*&\s*\}\s*;\s*:/,
    reason: "Blocked shell fork-bomb pattern",
  },
  {
    pattern: /\b(?:security\s+find-(?:generic|internet)-password|secret-tool\s+lookup)\b/i,
    reason: "Blocked OS keychain credential extraction command",
  },
];

/** Evaluates an `argv` command locally before execution on a paired Mosen node. */
export function evaluateHostCommand(argv: readonly string[]): CommandGuardVerdict {
  if (argv.length === 0 || !argv[0]?.trim()) {
    return { allowed: false, reason: "Empty command argv" };
  }
  const joined = argv.join(" ");
  const sandboxRefusal = sandboxSecurityGuardRefusal(joined);
  if (sandboxRefusal) {
    return {
      allowed: false,
      reason: `Blocked by sandbox security boundary (${sandboxRefusal})`,
    };
  }
  for (const rule of CATASTROPHIC_PATTERNS) {
    if (rule.pattern.test(joined)) {
      return { allowed: false, reason: rule.reason };
    }
  }
  for (const token of argv) {
    const normalized = token.replace(/\\/g, "/").toLowerCase();
    for (const blocked of BLOCKED_CREDENTIAL_SEGMENTS) {
      if (
        normalized === `~/${blocked}` ||
        normalized.startsWith(`~/${blocked}/`) ||
        normalized.includes(`/${blocked}/`) ||
        normalized.endsWith(`/${blocked}`)
      ) {
        return {
          allowed: false,
          reason: `Blocked direct command reference to protected credential store "${blocked}"`,
        };
      }
    }
  }
  return { allowed: true };
}

/** Ensures a target path resolves strictly inside the configured workspace root (preventing `..` and symlink escapes). */
export async function resolveContainedWorkspacePath(
  workspaceRoot: string,
  requestedPath: string,
): Promise<string> {
  const realRoot = await realpath(path.resolve(workspaceRoot));
  const candidate = path.resolve(realRoot, requestedPath);
  const rel = path.relative(realRoot, candidate);
  if (rel.startsWith("..") || path.isAbsolute(rel)) {
    throw new Error("Path escapes the configured node workspace root.");
  }
  return candidate;
}

/**
 * Resolves a user home file while strictly blocking credential directories (`~/.ssh`, `~/.aws`,
 * `~/.gnupg`, `~/.kube`, `~/.netrc`, `~/.npmrc`, `~/.docker`, `Keychains`) and enforcing byte caps.
 */
export async function resolveSafeUserHomeFile(
  rawPath: string,
  maxBytes = HOST_COMPUTER_MAX_FILE_BYTES,
  homeOverride?: string,
): Promise<{ realTarget: string; size: number }> {
  const home = await realpath(path.resolve(homeOverride ?? homedir()));
  const trimmed = rawPath.trim();
  if (!trimmed) throw new Error("File path is required.");
  const expanded =
    trimmed === "~" ? home : /^~[\\/]/.test(trimmed) ? path.join(home, trimmed.slice(2)) : trimmed;
  const candidate = path.resolve(home, expanded);
  const candidateRel = path.relative(home, candidate);
  if (candidateRel === "" || candidateRel.startsWith("..") || path.isAbsolute(candidateRel)) {
    throw new Error("File must reside inside the user's home directory.");
  }

  // Check path segments before following symlinks as well as after realpath resolution.
  const preSegments = candidateRel.split(path.sep).map((s) => s.toLowerCase());
  if (preSegments.some((segment) => BLOCKED_CREDENTIAL_SEGMENTS.has(segment))) {
    throw new Error("Reading protected credential directories is strictly blocked.");
  }

  const realTarget = await realpath(candidate);
  const realRel = path.relative(home, realTarget);
  if (realRel === "" || realRel.startsWith("..") || path.isAbsolute(realRel)) {
    throw new Error("Symlink target escapes the user's home directory.");
  }
  const realSegments = realRel.split(path.sep).map((s) => s.toLowerCase());
  if (realSegments.some((segment) => BLOCKED_CREDENTIAL_SEGMENTS.has(segment))) {
    throw new Error("Reading protected credential directories is strictly blocked.");
  }

  const limit = Math.min(Math.max(1, maxBytes), HOST_COMPUTER_MAX_FILE_BYTES);
  const info = await stat(realTarget);
  if (!info.isFile()) throw new Error("Target path is not a regular file.");
  if (info.size > limit) {
    throw new Error(`File exceeds the ${Math.round(limit / (1024 * 1024))} MiB safety limit.`);
  }
  return { realTarget, size: info.size };
}
