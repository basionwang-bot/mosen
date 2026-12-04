/** Wire message envelopes exchanged between a Mosen server and a paired local/DIY node. */

import { HOST_COMPUTER_MAX_BYTES, HOST_COMPUTER_MAX_FILE_BYTES } from "./limits.js";

export type UserDeviceRevokeReason = "session-ended" | "token-revoked";

export interface HostCommandSpec {
  argv: string[];
  cwd?: string;
  env?: Record<string, string>;
  unsetEnv?: string[];
  timeoutMs?: number;
}

export interface LocalCliInvocation {
  toolId: string;
  prompt: string;
  cwd?: string;
  readOnly?: boolean;
  sessionId?: string;
  timeoutMs?: number;
}

export interface DiyHookInvocation {
  hookName: string;
  input: Record<string, unknown>;
  timeoutMs?: number;
}

export type HostComputerRequest =
  | {
      botId: string;
      runId?: string;
      method:
        | "provision"
        | "prepare"
        | "isRunning"
        | "environment"
        | "listLocalClis"
        | "listHooks"
        | "stop";
    }
  | {
      botId: string;
      runId?: string;
      method: "execute";
      command: HostCommandSpec;
    }
  | {
      botId: string;
      runId?: string;
      method: "runLocalCli";
      cli: LocalCliInvocation;
    }
  | {
      botId: string;
      runId?: string;
      method: "invokeHook";
      hook: DiyHookInvocation;
    }
  | {
      botId: string;
      runId?: string;
      method: "readFile" | "readUserFile";
      path: string;
      maxBytes?: number;
    }
  | {
      botId: string;
      runId?: string;
      method: "writeFile";
      file: { path: string; content: string; executable?: boolean };
    };

export type GadgetCompanionState = "idle" | "thinking" | "approval-pending" | "speaking" | "done";

export interface GadgetApprovalPrompt {
  approvalId: string;
  botName: string;
  summary: string;
  commandPreview?: string;
  expiresAtIso: string;
}

export type UserDeviceServerMessage =
  | { type: "request"; id: string; request: HostComputerRequest }
  | { type: "cancel"; id: string }
  | { type: "revoked"; reason?: UserDeviceRevokeReason }
  | {
      type: "companion-state";
      state: GadgetCompanionState;
      approval?: GadgetApprovalPrompt;
    };

export type HostComputerFrame =
  | { kind: "stdout"; chunk: string }
  | { kind: "stderr"; chunk: string }
  | { kind: "result"; data: unknown }
  | { kind: "error"; message: string; code?: string };

export type UserDeviceClientMessage =
  | { type: "frame"; id: string; frame: HostComputerFrame }
  | {
      type: "approval-decision";
      approvalId: string;
      decision: "approve" | "reject";
    };

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function assertNonEmptyString(value: unknown, label: string, maxLength = 256): string {
  if (typeof value !== "string" || value.trim().length === 0 || value.length > maxLength) {
    throw new Error(`Invalid ${label}`);
  }
  return value;
}

/** Validates and narrows an untrusted JSON message from the Mosen server tunnel. */
export function parseServerMessage(raw: string): UserDeviceServerMessage {
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    throw new Error("Malformed JSON tunnel message");
  }
  if (!isRecord(parsed) || typeof parsed.type !== "string") {
    throw new Error("Missing message type");
  }

  switch (parsed.type) {
    case "cancel":
      return { type: "cancel", id: assertNonEmptyString(parsed.id, "request id", 64) };

    case "revoked": {
      const reason = parsed.reason;
      if (reason !== undefined && reason !== "session-ended" && reason !== "token-revoked") {
        throw new Error("Invalid revoke reason");
      }
      return { type: "revoked", reason };
    }

    case "companion-state": {
      const validStates = new Set(["idle", "thinking", "approval-pending", "speaking", "done"]);
      if (typeof parsed.state !== "string" || !validStates.has(parsed.state)) {
        throw new Error("Invalid companion state");
      }
      let approval: GadgetApprovalPrompt | undefined;
      if (parsed.approval !== undefined) {
        if (!isRecord(parsed.approval)) throw new Error("Invalid approval payload");
        approval = {
          approvalId: assertNonEmptyString(parsed.approval.approvalId, "approvalId", 128),
          botName: assertNonEmptyString(parsed.approval.botName, "botName", 120),
          summary: assertNonEmptyString(parsed.approval.summary, "summary", 512),
          commandPreview:
            typeof parsed.approval.commandPreview === "string"
              ? parsed.approval.commandPreview.slice(0, 512)
              : undefined,
          expiresAtIso: assertNonEmptyString(parsed.approval.expiresAtIso, "expiresAtIso", 64),
        };
      }
      return {
        type: "companion-state",
        state: parsed.state as GadgetCompanionState,
        approval,
      };
    }

    case "request": {
      const id = assertNonEmptyString(parsed.id, "request id", 64);
      if (!isRecord(parsed.request)) throw new Error("Missing request payload");
      const req = parsed.request;
      const botId = assertNonEmptyString(req.botId, "botId", 256);
      const runId =
        req.runId !== undefined ? assertNonEmptyString(req.runId, "runId", 256) : undefined;
      const method = assertNonEmptyString(req.method, "method", 64);

      if (
        method === "provision" ||
        method === "prepare" ||
        method === "isRunning" ||
        method === "environment" ||
        method === "listLocalClis" ||
        method === "listHooks" ||
        method === "stop"
      ) {
        return { type: "request", id, request: { botId, runId, method } };
      }

      if (method === "execute") {
        if (
          !isRecord(req.command) ||
          !Array.isArray(req.command.argv) ||
          req.command.argv.length === 0
        ) {
          throw new Error("Invalid execute command argv");
        }
        const argv = req.command.argv.map((arg) => assertNonEmptyString(arg, "argv item", 65_536));
        return {
          type: "request",
          id,
          request: {
            botId,
            runId,
            method: "execute",
            command: {
              argv,
              cwd: typeof req.command.cwd === "string" ? req.command.cwd : undefined,
              timeoutMs:
                typeof req.command.timeoutMs === "number" ? req.command.timeoutMs : undefined,
            },
          },
        };
      }

      if (method === "runLocalCli") {
        if (!isRecord(req.cli)) throw new Error("Invalid cli payload");
        return {
          type: "request",
          id,
          request: {
            botId,
            runId,
            method: "runLocalCli",
            cli: {
              toolId: assertNonEmptyString(req.cli.toolId, "toolId", 64),
              prompt: assertNonEmptyString(req.cli.prompt, "prompt", 256 * 1024),
              cwd: typeof req.cli.cwd === "string" ? req.cli.cwd : undefined,
              readOnly: typeof req.cli.readOnly === "boolean" ? req.cli.readOnly : undefined,
              sessionId: typeof req.cli.sessionId === "string" ? req.cli.sessionId : undefined,
              timeoutMs: typeof req.cli.timeoutMs === "number" ? req.cli.timeoutMs : undefined,
            },
          },
        };
      }

      if (method === "invokeHook") {
        if (!isRecord(req.hook) || !isRecord(req.hook.input)) {
          throw new Error("Invalid invokeHook payload");
        }
        return {
          type: "request",
          id,
          request: {
            botId,
            runId,
            method: "invokeHook",
            hook: {
              hookName: assertNonEmptyString(req.hook.hookName, "hookName", 64),
              input: req.hook.input,
              timeoutMs: typeof req.hook.timeoutMs === "number" ? req.hook.timeoutMs : undefined,
            },
          },
        };
      }

      if (method === "readFile" || method === "readUserFile") {
        const filePath = assertNonEmptyString(req.path, "path", 4096);
        const maxBytes =
          typeof req.maxBytes === "number"
            ? Math.min(Math.max(1, Math.floor(req.maxBytes)), HOST_COMPUTER_MAX_FILE_BYTES)
            : undefined;
        return { type: "request", id, request: { botId, runId, method, path: filePath, maxBytes } };
      }

      if (method === "writeFile") {
        if (!isRecord(req.file) || typeof req.file.content !== "string") {
          throw new Error("Invalid writeFile payload");
        }
        if (req.file.content.length > HOST_COMPUTER_MAX_BYTES) {
          throw new Error("File content exceeds maximum byte limit");
        }
        return {
          type: "request",
          id,
          request: {
            botId,
            runId,
            method: "writeFile",
            file: {
              path: assertNonEmptyString(req.file.path, "file.path", 4096),
              content: req.file.content,
              executable:
                typeof req.file.executable === "boolean" ? req.file.executable : undefined,
            },
          },
        };
      }

      throw new Error(`Unsupported host request method: ${method}`);
    }

    default:
      throw new Error(`Unknown server message type: ${parsed.type}`);
  }
}
