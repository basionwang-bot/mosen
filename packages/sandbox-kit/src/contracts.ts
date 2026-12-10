/**
 * Provider-neutral AI computer sandbox contract.
 *
 * Vendor SDKs and runtime-specific translation belong strictly behind implementations
 * of `SandboxProvider` — never in shared orchestration, UI, or domain layers.
 */

export type ComputerSize = "compact" | "standard" | "large" | "xlarge";

export type ComputerKind =
  | "docker"
  | "incus"
  | "kubernetes"
  | "e2b"
  | "daytona"
  | "desktop"
  | "memory"
  | (string & {});

export interface AdapterDescriptor<TCapabilities> {
  id: string;
  contractVersion: "1";
  adapterVersion: string;
  capabilities: TCapabilities;
}

export interface SandboxCapabilities {
  graphical: boolean;
  pty: boolean;
  snapshots: boolean;
  takeover: boolean;
  persistentHome: boolean;
  multiScreen?: boolean;
}

export interface AdapterContext {
  operationId: string;
  traceId: string;
  spaceId: string;
  userId: string;
  botId?: string;
  runId?: string;
  signal: AbortSignal;
}

export interface ComputerRef {
  id: string;
  botId: string;
  kind: ComputerKind;
  providerRef: string;
  fresh?: boolean;
}

export interface CommandRequest {
  argv: string[];
  cwd?: string;
  env?: Record<string, string>;
  unsetEnv?: string[];
  timeoutMs?: number;
}

export type ProcessEvent =
  | { type: "stdout"; data: string }
  | { type: "stderr"; data: string }
  | { type: "exit"; code: number };

export interface ComputerFileEntry {
  name: string;
  path: string;
  type: "file" | "directory";
  size?: number;
}

export interface PortableFile {
  path: string;
  content: Uint8Array;
  executable?: boolean;
}

export interface WorkspaceExportLimits {
  maxBytes: number;
  maxFiles: number;
}

export interface ScreenRequest {
  interactive?: boolean;
}

export interface ScreenSession {
  url: string;
  width: number;
  height: number;
}

export interface ProvisionRequest {
  botId: string;
  homePath: string;
  providerRef?: string;
  providerKind?: ComputerKind;
  size?: ComputerSize;
  timezone?: string;
  language?: string;
}

export interface SandboxProvider {
  /** True when every running minute is billed (e.g. cloud sandboxes), enabling strict idle caps. */
  billsWhileRunning?(computer: Pick<ComputerRef, "kind">): boolean;
  /** Whether the provider keeps the workspace disk across stop/resume. */
  keepsHome?(computer: ComputerRef): Promise<boolean>;
  describe(): AdapterDescriptor<SandboxCapabilities>;
  /** Allocate or reconnect a computer, returning its reference. */
  provision(request: ProvisionRequest, context: AdapterContext): Promise<ComputerRef>;
  /** Read-only probe that never starts or resumes a stopped sandbox. */
  isRunning?(computer: ComputerRef, context: AdapterContext): Promise<boolean>;
  /** Idempotent setup after allocation. */
  prepare(computer: ComputerRef, context: AdapterContext): Promise<void>;
  /** Execute a shell or binary command inside the sandbox. */
  execute(
    computer: ComputerRef,
    request: CommandRequest,
    context: AdapterContext,
  ): AsyncIterable<ProcessEvent>;
  listFiles(
    computer: ComputerRef,
    path: string,
    context: AdapterContext,
  ): Promise<ComputerFileEntry[]>;
  readFile(
    computer: ComputerRef,
    path: string,
    context: AdapterContext,
    options?: { maxBytes?: number },
  ): Promise<Uint8Array>;
  writeFile(computer: ComputerRef, file: PortableFile, context: AdapterContext): Promise<void>;
  exportWorkspace(
    computer: ComputerRef,
    context: AdapterContext,
    limits?: WorkspaceExportLimits,
  ): AsyncIterable<PortableFile>;
  importWorkspace(
    computer: ComputerRef,
    files: AsyncIterable<PortableFile>,
    context: AdapterContext,
  ): Promise<void>;
  connectScreen?(
    computer: ComputerRef,
    request: ScreenRequest,
    context: AdapterContext,
  ): Promise<ScreenSession>;
  keepAlive?(computer: ComputerRef): Promise<void>;
  /** Pause or stop the computer while retaining state where supported. */
  stop(
    computer: ComputerRef,
    context: AdapterContext,
    options?: { discardUnsaved?: boolean },
  ): Promise<void>;
  /** Permanently delete the sandbox instance and free storage. */
  destroy(computer: ComputerRef, context: AdapterContext): Promise<void>;
}

export class SandboxSecurityError extends Error {
  readonly code = "SANDBOX_SECURITY_BLOCKED";
  constructor(
    readonly reason: string,
    message = "This command is blocked by the platform security boundary.",
  ) {
    super(message);
    this.name = "SandboxSecurityError";
  }
}

export class SandboxNotFoundError extends Error {
  readonly code = "SANDBOX_NOT_FOUND";
  constructor(message: string) {
    super(message);
    this.name = "SandboxNotFoundError";
  }
}
