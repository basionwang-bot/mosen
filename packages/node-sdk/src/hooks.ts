/**
 * DIY Tool Hook Registry — attach custom local capabilities (Home Assistant, GPIO relays,
 * 3D printer telemetry, Homelab scripts, or local cameras) to a paired Mosen node.
 */

export interface ToolHookContext {
  botId: string;
  runId?: string;
  signal: AbortSignal;
}

export interface ToolHookDefinition<
  TInput extends Record<string, unknown> = Record<string, unknown>,
> {
  name: string;
  description: string;
  /** When true, the hook pledges not to mutate external state. */
  readOnly?: boolean;
  handler: (input: TInput, context: ToolHookContext) => Promise<unknown> | unknown;
}

const HOOK_NAME_RE = /^[a-z0-9][a-z0-9_-]{0,62}[a-z0-9]$/;

export function defineToolHook<TInput extends Record<string, unknown>>(
  definition: ToolHookDefinition<TInput>,
): ToolHookDefinition<TInput> {
  if (!HOOK_NAME_RE.test(definition.name)) {
    throw new Error(
      `Invalid DIY hook name "${definition.name}". Use 2-64 lowercase alphanumeric, "-" or "_" characters.`,
    );
  }
  if (!definition.description.trim()) {
    throw new Error(`Hook "${definition.name}" requires a concise description.`);
  }
  return definition;
}

export class HookRegistry {
  private readonly hooks = new Map<string, ToolHookDefinition>();

  register<TInput extends Record<string, unknown>>(hook: ToolHookDefinition<TInput>): this {
    defineToolHook(hook);
    if (this.hooks.has(hook.name)) {
      throw new Error(`Duplicate DIY hook registration: "${hook.name}"`);
    }
    this.hooks.set(hook.name, hook as unknown as ToolHookDefinition);
    return this;
  }

  list(): Array<{ name: string; description: string; readOnly: boolean }> {
    return Array.from(this.hooks.values()).map((h) => ({
      name: h.name,
      description: h.description,
      readOnly: Boolean(h.readOnly),
    }));
  }

  async invoke(
    name: string,
    input: Record<string, unknown>,
    context: ToolHookContext,
  ): Promise<unknown> {
    const hook = this.hooks.get(name);
    if (!hook) {
      throw new Error(`Unknown DIY tool hook "${name}" on this node.`);
    }
    return await hook.handler(input, context);
  }
}
