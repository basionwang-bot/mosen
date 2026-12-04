/**
 * Outbound-only Mosen Node Client.
 *
 * Connects outbound (`wss://` or loopback `ws://`) to a Mosen server so your AI partners can
 * work inside an isolated workspace, run your local coding CLIs at zero markup, or trigger DIY
 * hardware/Homelab hooks — while keeping local revocation and command guards in your hands.
 */

import { spawn } from "node:child_process";
import { mkdir, readFile, writeFile } from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import type {
  GadgetApprovalPrompt,
  GadgetCompanionState,
  HostComputerFrame,
  HostComputerRequest,
  UserDeviceClientMessage,
  UserDeviceRevokeReason,
} from "@mosen/protocol";
import { buildDeviceTunnelUrl, parseServerMessage } from "@mosen/protocol";
import {
  evaluateHostCommand,
  resolveContainedWorkspacePath,
  resolveSafeUserHomeFile,
} from "./guard.js";
import type { HookRegistry } from "./hooks.js";
import { BUILTIN_LOCAL_CLI_SPECS, discoverLocalClis } from "./local-cli.js";

export interface MosenNodeOptions {
  serverUrl: string;
  token: string;
  workspaceRoot: string;
  hooks?: HookRegistry;
  /** Called before every incoming request so the owner can gate or audit execution locally. */
  authorize?: (request: HostComputerRequest) => Promise<boolean> | boolean;
  onConnectionChange?: (connected: boolean) => void;
  onCompanionState?: (state: GadgetCompanionState, approval?: GadgetApprovalPrompt) => void;
  onRevoked?: (reason?: UserDeviceRevokeReason) => void;
  retryMs?: { min: number; max: number };
}

export class MosenNodeClient {
  private readonly wsUrl: URL;
  private readonly options: MosenNodeOptions;
  private socket: WebSocket | null = null;
  private stopped = false;
  private connected = false;
  private attempt = 0;
  private reconnectTimer?: NodeJS.Timeout;
  private readonly inflight = new Map<string, AbortController>();

  constructor(options: MosenNodeOptions) {
    if (!options.token.trim()) {
      throw new Error("A paired Mosen device token is required.");
    }
    this.wsUrl = buildDeviceTunnelUrl(options.serverUrl);
    this.options = options;
  }

  start(): void {
    this.stopped = false;
    this.connect();
  }

  stop(): void {
    if (this.stopped) return;
    this.stopped = true;
    if (this.reconnectTimer) clearTimeout(this.reconnectTimer);
    this.cancelAll();
    this.setConnected(false);
    this.socket?.close();
    this.socket = null;
  }

  cancelAll(): void {
    for (const controller of this.inflight.values()) {
      controller.abort();
    }
    this.inflight.clear();
  }

  /** Sends a physical or programmatic approval decision (used by DIY Desk Gadgets). */
  sendApprovalDecision(approvalId: string, decision: "approve" | "reject"): void {
    this.send({ type: "approval-decision", approvalId, decision });
  }

  private setConnected(next: boolean): void {
    if (this.connected === next) return;
    this.connected = next;
    this.options.onConnectionChange?.(next);
  }

  private send(msg: UserDeviceClientMessage): void {
    if (this.socket && this.socket.readyState === WebSocket.OPEN) {
      this.socket.send(JSON.stringify(msg));
    }
  }

  private sendFrame(id: string, frame: HostComputerFrame): void {
    this.send({ type: "frame", id, frame });
  }

  private scheduleReconnect(): void {
    if (this.stopped) return;
    const retry = this.options.retryMs ?? { min: 1_000, max: 60_000 };
    const ceiling = Math.min(retry.max, retry.min * 2 ** this.attempt);
    this.attempt += 1;
    this.reconnectTimer = setTimeout(() => this.connect(), retry.min / 2 + Math.random() * ceiling);
    this.reconnectTimer.unref();
  }

  private connect(): void {
    if (this.stopped) return;
    // Node 22+ built-in WebSocket supports headers via the undici-backed constructor init.
    const ws = new WebSocket(this.wsUrl, {
      headers: { authorization: `Bearer ${this.options.token}` },
    } as unknown as string[]);
    this.socket = ws;

    ws.addEventListener("open", () => {
      this.attempt = 0;
      this.setConnected(true);
    });

    ws.addEventListener("message", (event) => {
      const text = typeof event.data === "string" ? event.data : String(event.data);
      void this.handleMessage(text);
    });

    ws.addEventListener("close", () => {
      this.setConnected(false);
      this.cancelAll();
      this.scheduleReconnect();
    });

    ws.addEventListener("error", () => {
      // Close event handles cleanup and jittered backoff.
    });
  }

  private async handleMessage(raw: string): Promise<void> {
    let msg: ReturnType<typeof parseServerMessage>;
    try {
      msg = parseServerMessage(raw);
    } catch {
      return;
    }

    if (msg.type === "revoked") {
      this.stop();
      this.options.onRevoked?.(msg.reason);
      return;
    }

    if (msg.type === "cancel") {
      this.inflight.get(msg.id)?.abort();
      this.inflight.delete(msg.id);
      return;
    }

    if (msg.type === "companion-state") {
      this.options.onCompanionState?.(msg.state, msg.approval);
      return;
    }

    const { id, request } = msg;
    const controller = new AbortController();
    this.inflight.set(id, controller);

    try {
      if (this.options.authorize) {
        const permitted = await this.options.authorize(request);
        if (!permitted) {
          this.sendFrame(id, {
            kind: "error",
            code: "LOCAL_DENIED",
            message: "Denied by local node authorization policy.",
          });
          return;
        }
      }

      const data = await this.dispatchRequest(id, request, controller.signal);
      this.sendFrame(id, { kind: "result", data });
    } catch (error) {
      const message = error instanceof Error ? error.message : String(error);
      this.sendFrame(id, { kind: "error", message });
    } finally {
      this.inflight.delete(id);
    }
  }

  private async dispatchRequest(
    requestId: string,
    request: HostComputerRequest,
    signal: AbortSignal,
  ): Promise<unknown> {
    await mkdir(this.options.workspaceRoot, { recursive: true });

    switch (request.method) {
      case "provision":
      case "prepare":
      case "isRunning":
        return { ok: true, running: true };

      case "stop":
        this.cancelAll();
        return { ok: true };

      case "environment":
        return {
          platform: process.platform,
          arch: process.arch,
          hostname: os.hostname(),
          nodeVersion: process.version,
        };

      case "listLocalClis":
        return await discoverLocalClis();

      case "listHooks":
        return this.options.hooks?.list() ?? [];

      case "invokeHook": {
        if (!this.options.hooks) {
          throw new Error("No DIY hooks are registered on this node.");
        }
        return await this.options.hooks.invoke(request.hook.hookName, request.hook.input, {
          botId: request.botId,
          runId: request.runId,
          signal,
        });
      }

      case "readFile": {
        const safePath = await resolveContainedWorkspacePath(
          this.options.workspaceRoot,
          request.path,
        );
        const content = await readFile(safePath, "utf8");
        return { content };
      }

      case "readUserFile": {
        const { realTarget } = await resolveSafeUserHomeFile(request.path, request.maxBytes);
        const content = await readFile(realTarget, "utf8");
        return { content };
      }

      case "writeFile": {
        const safePath = await resolveContainedWorkspacePath(
          this.options.workspaceRoot,
          request.file.path,
        );
        await mkdir(path.dirname(safePath), { recursive: true });
        await writeFile(safePath, request.file.content, {
          mode: request.file.executable ? 0o755 : 0o644,
        });
        return { bytesWritten: Buffer.byteLength(request.file.content) };
      }

      case "execute": {
        const verdict = evaluateHostCommand(request.command.argv);
        if (!verdict.allowed) {
          throw new Error(verdict.reason ?? "Command blocked by local node safety guard.");
        }
        const cwd = request.command.cwd
          ? await resolveContainedWorkspacePath(this.options.workspaceRoot, request.command.cwd)
          : this.options.workspaceRoot;
        return await this.spawnStreaming(
          requestId,
          request.command.argv[0] ?? "",
          request.command.argv.slice(1),
          cwd,
          request.command.timeoutMs ?? 120_000,
          signal,
        );
      }

      case "runLocalCli": {
        const discovered = await discoverLocalClis();
        const found = discovered.find((item) => item.id === request.cli.toolId);
        const spec = BUILTIN_LOCAL_CLI_SPECS.find((item) => item.id === request.cli.toolId);
        if (!found || !spec) {
          throw new Error(`Local CLI "${request.cli.toolId}" is not installed on this node.`);
        }
        const cwd = request.cli.cwd
          ? await resolveContainedWorkspacePath(this.options.workspaceRoot, request.cli.cwd)
          : this.options.workspaceRoot;
        const args = spec.buildArgv(request.cli);
        return await this.spawnStreaming(
          requestId,
          found.executablePath,
          args,
          cwd,
          request.cli.timeoutMs ?? 600_000,
          signal,
        );
      }
    }
  }

  private spawnStreaming(
    requestId: string,
    executable: string,
    args: string[],
    cwd: string,
    timeoutMs: number,
    signal: AbortSignal,
  ): Promise<{ exitCode: number; stdout: string; stderr: string }> {
    return new Promise((resolve, reject) => {
      const child = spawn(executable, args, {
        cwd,
        signal,
        stdio: ["ignore", "pipe", "pipe"],
      });
      let stdout = "";
      let stderr = "";
      const timer = setTimeout(() => child.kill("SIGTERM"), timeoutMs);

      child.stdout.on("data", (chunk: Buffer) => {
        const text = chunk.toString("utf8");
        stdout += text;
        this.sendFrame(requestId, { kind: "stdout", chunk: text });
      });

      child.stderr.on("data", (chunk: Buffer) => {
        const text = chunk.toString("utf8");
        stderr += text;
        this.sendFrame(requestId, { kind: "stderr", chunk: text });
      });

      child.on("error", (err) => {
        clearTimeout(timer);
        reject(err);
      });

      child.on("close", (code) => {
        clearTimeout(timer);
        resolve({ exitCode: code ?? 1, stdout, stderr });
      });
    });
  }
}
