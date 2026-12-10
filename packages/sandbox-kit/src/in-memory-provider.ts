import { randomUUID } from "node:crypto";
import path from "node:path";
import type {
  AdapterContext,
  AdapterDescriptor,
  CommandRequest,
  ComputerFileEntry,
  ComputerRef,
  PortableFile,
  ProcessEvent,
  ProvisionRequest,
  SandboxCapabilities,
  SandboxProvider,
  WorkspaceExportLimits,
} from "./contracts.js";
import { SandboxNotFoundError, SandboxSecurityError } from "./contracts.js";
import { assertSafeSandboxCommand, isSensitiveHostFilePath } from "./security-guard.js";

interface SandboxRecord {
  ref: ComputerRef;
  running: boolean;
  files: Map<string, PortableFile>;
}

function normalizeRelativePath(raw: string): string {
  const cleaned = path.posix.normalize(`/${raw.replace(/\\/g, "/")}`).replace(/^\/+/, "");
  if (cleaned === "." || cleaned === "") return "";
  if (cleaned.startsWith("..")) {
    throw new SandboxSecurityError("host_sensitive_path", "Path escapes workspace root.");
  }
  return cleaned;
}

/**
 * Deterministic offline `SandboxProvider` for unit tests, CI conformance checks,
 * and local prototyping without Docker or cloud billing.
 */
export class InMemorySandboxProvider implements SandboxProvider {
  private readonly boxes = new Map<string, SandboxRecord>();

  billsWhileRunning(): boolean {
    return false;
  }

  async keepsHome(): Promise<boolean> {
    return true;
  }

  describe(): AdapterDescriptor<SandboxCapabilities> {
    return {
      id: "memory",
      contractVersion: "1",
      adapterVersion: "0.1.0",
      capabilities: {
        graphical: false,
        pty: false,
        snapshots: false,
        takeover: false,
        persistentHome: true,
        multiScreen: false,
      },
    };
  }

  async provision(request: ProvisionRequest, context: AdapterContext): Promise<ComputerRef> {
    context.signal.throwIfAborted();
    if (request.providerRef) {
      const existing = this.boxes.get(request.providerRef);
      if (existing) {
        existing.running = true;
        return { ...existing.ref, fresh: false };
      }
    }
    const id = `mem-${randomUUID()}`;
    const ref: ComputerRef = {
      id,
      botId: request.botId,
      kind: "memory",
      providerRef: id,
      fresh: true,
    };
    this.boxes.set(id, { ref, running: true, files: new Map() });
    return ref;
  }

  async isRunning(computer: ComputerRef): Promise<boolean> {
    return this.boxes.get(computer.providerRef)?.running === true;
  }

  async prepare(computer: ComputerRef, context: AdapterContext): Promise<void> {
    context.signal.throwIfAborted();
    this.requireRunning(computer);
  }

  async *execute(
    computer: ComputerRef,
    request: CommandRequest,
    context: AdapterContext,
  ): AsyncIterable<ProcessEvent> {
    context.signal.throwIfAborted();
    this.requireRunning(computer);
    const joined = request.argv.join(" ");
    assertSafeSandboxCommand(joined);
    const [bin, ...args] = request.argv;
    if (bin === "echo") {
      yield { type: "stdout", data: `${args.join(" ")}\n` };
      yield { type: "exit", code: 0 };
      return;
    }
    if (bin === "pwd") {
      yield { type: "stdout", data: `${request.cwd ?? "/workspace"}\n` };
      yield { type: "exit", code: 0 };
      return;
    }
    yield { type: "stdout", data: `ok:${joined}\n` };
    yield { type: "exit", code: 0 };
  }

  async listFiles(
    computer: ComputerRef,
    dirPath: string,
    context: AdapterContext,
  ): Promise<ComputerFileEntry[]> {
    context.signal.throwIfAborted();
    const box = this.requireRunning(computer);
    const prefix = normalizeRelativePath(dirPath);
    const entries = new Map<string, ComputerFileEntry>();
    for (const [filePath, file] of box.files) {
      if (prefix && !filePath.startsWith(`${prefix}/`)) continue;
      const rest = prefix ? filePath.slice(prefix.length + 1) : filePath;
      const [head, ...tail] = rest.split("/");
      if (!head) continue;
      if (tail.length === 0) {
        entries.set(head, {
          name: head,
          path: filePath,
          type: "file",
          size: file.content.byteLength,
        });
      } else if (!entries.has(head)) {
        entries.set(head, {
          name: head,
          path: prefix ? `${prefix}/${head}` : head,
          type: "directory",
        });
      }
    }
    return [...entries.values()].sort((a, b) => a.name.localeCompare(b.name));
  }

  async readFile(
    computer: ComputerRef,
    filePath: string,
    context: AdapterContext,
    options?: { maxBytes?: number },
  ): Promise<Uint8Array> {
    context.signal.throwIfAborted();
    if (isSensitiveHostFilePath(filePath)) {
      throw new SandboxSecurityError("host_sensitive_path");
    }
    const box = this.requireRunning(computer);
    const normalized = normalizeRelativePath(filePath);
    const file = box.files.get(normalized);
    if (!file) throw new Error(`File not found: ${filePath}`);
    if (options?.maxBytes !== undefined && file.content.byteLength > options.maxBytes) {
      throw new Error(`File exceeds ${options.maxBytes} bytes`);
    }
    return new Uint8Array(file.content);
  }

  async writeFile(
    computer: ComputerRef,
    file: PortableFile,
    context: AdapterContext,
  ): Promise<void> {
    context.signal.throwIfAborted();
    if (isSensitiveHostFilePath(file.path)) {
      throw new SandboxSecurityError("host_sensitive_path");
    }
    const box = this.requireRunning(computer);
    const normalized = normalizeRelativePath(file.path);
    if (!normalized) throw new Error("File path cannot be empty");
    box.files.set(normalized, {
      path: normalized,
      content: new Uint8Array(file.content),
      executable: file.executable,
    });
  }

  async *exportWorkspace(
    computer: ComputerRef,
    context: AdapterContext,
    limits?: WorkspaceExportLimits,
  ): AsyncIterable<PortableFile> {
    context.signal.throwIfAborted();
    const box = this.requireRunning(computer);
    let totalBytes = 0;
    let totalFiles = 0;
    for (const file of box.files.values()) {
      totalFiles += 1;
      totalBytes += file.content.byteLength;
      if (limits && (totalFiles > limits.maxFiles || totalBytes > limits.maxBytes)) {
        throw new Error("Workspace exceeds export limits");
      }
      yield {
        path: file.path,
        content: new Uint8Array(file.content),
        executable: file.executable,
      };
    }
  }

  async importWorkspace(
    computer: ComputerRef,
    files: AsyncIterable<PortableFile>,
    context: AdapterContext,
  ): Promise<void> {
    context.signal.throwIfAborted();
    const box = this.requireRunning(computer);
    for await (const file of files) {
      await this.writeFile(computer, file, context);
    }
    box.running = true;
  }

  async stop(computer: ComputerRef): Promise<void> {
    const box = this.boxes.get(computer.providerRef);
    if (box) box.running = false;
  }

  async destroy(computer: ComputerRef): Promise<void> {
    this.boxes.delete(computer.providerRef);
  }

  private requireRunning(computer: ComputerRef): SandboxRecord {
    const box = this.boxes.get(computer.providerRef);
    if (!box?.running) {
      throw new SandboxNotFoundError(`Sandbox ${computer.providerRef} is not running`);
    }
    return box;
  }
}
