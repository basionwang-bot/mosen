import type { SandboxProvider } from "./contracts.js";

export type BuiltinSandboxKind = "docker" | "incus" | "kubernetes" | "e2b-compatible" | "memory";

export interface SandboxProviderRegistration {
  id: string;
  label: string;
  billsWhileRunning: boolean;
  requiredEnv: readonly string[];
  create: (env: Record<string, string | undefined>) => SandboxProvider;
}

/**
 * Provider-neutral registry that resolves a `SandboxProvider` at composition roots
 * without leaking vendor names into shared runtime code.
 */
export class SandboxProviderRegistry {
  private readonly providers = new Map<string, SandboxProviderRegistration>();

  register(entry: SandboxProviderRegistration): this {
    this.providers.set(entry.id, entry);
    return this;
  }

  list(): readonly SandboxProviderRegistration[] {
    return [...this.providers.values()];
  }

  resolve(id: string, env: Record<string, string | undefined> = {}): SandboxProvider {
    const entry = this.providers.get(id);
    if (!entry) {
      const available = [...this.providers.keys()].join(", ") || "(none)";
      throw new Error(`Unknown sandbox provider "${id}". Registered: ${available}`);
    }
    const missing = entry.requiredEnv.filter((key) => !env[key]?.trim());
    if (missing.length > 0) {
      throw new Error(
        `Sandbox provider "${id}" is missing required configuration: ${missing.join(", ")}`,
      );
    }
    return entry.create(env);
  }
}
