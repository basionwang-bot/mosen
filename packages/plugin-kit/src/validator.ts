/**
 * Validator and scaffolder for Mosen declarative plugins (`plugin.json`, `mcp.json`, `skills/<id>/SKILL.md`).
 */

import { existsSync } from "node:fs";
import { mkdir, readdir, readFile, stat, writeFile } from "node:fs/promises";
import path from "node:path";

export interface PluginValidationResult {
  pluginDir: string;
  valid: boolean;
  name?: string;
  skills: string[];
  mcpServers: string[];
  errors: string[];
}

const PLUGIN_NAME_RE = /^[a-z0-9](?:[a-z0-9.-]{0,62}[a-z0-9])?$/;
const MAX_COMPONENT_BYTES = 100 * 1024;
const PLACEHOLDER_RE = /\$\{[^}]+\}/;

function isPrivateOrLocalHostname(hostname: string): boolean {
  const host = hostname.replace(/^\[|\]$/g, "").toLowerCase();
  if (host === "localhost" || host === "127.0.0.1" || host === "::1" || host.endsWith(".local")) {
    return true;
  }
  if (/^10\./.test(host) || /^192\.168\./.test(host) || /^169\.254\./.test(host)) {
    return true;
  }
  const match172 = /^172\.(\d{1,3})\./.exec(host);
  if (match172) {
    const second = Number(match172[1]);
    if (second >= 16 && second <= 31) return true;
  }
  return false;
}

function parseSkillFrontmatter(markdown: string): { name?: string; description?: string } | null {
  const normalized = markdown.replace(/\r\n/g, "\n");
  if (!normalized.startsWith("---\n")) return null;
  const closing = normalized.indexOf("\n---\n", 4);
  if (closing < 0) return null;
  const block = normalized.slice(4, closing);
  const fields: Record<string, string> = {};
  for (const line of block.split("\n")) {
    const idx = line.indexOf(":");
    if (idx <= 0) continue;
    const key = line.slice(0, idx).trim();
    const val = line
      .slice(idx + 1)
      .trim()
      .replace(/^["']|["']$/g, "");
    fields[key] = val;
  }
  return { name: fields.name, description: fields.description };
}

/** Validates a Mosen plugin directory against Agent Plugins 1.1.0 and Mosen catalog security rules. */
export async function validatePluginDirectory(pluginDir: string): Promise<PluginValidationResult> {
  const resolved = path.resolve(pluginDir);
  const errors: string[] = [];
  const skills: string[] = [];
  const mcpServers: string[] = [];
  let pluginName: string | undefined;

  const manifestPath = path.join(resolved, "plugin.json");
  if (!existsSync(manifestPath)) {
    return {
      pluginDir: resolved,
      valid: false,
      skills,
      mcpServers,
      errors: ["Missing required plugin.json manifest."],
    };
  }

  let pluginSchemaVersion: string | undefined;
  try {
    const raw = await readFile(manifestPath, "utf8");
    if (Buffer.byteLength(raw) > MAX_COMPONENT_BYTES) {
      errors.push("plugin.json exceeds 100 KB limit.");
    }
    const manifest = JSON.parse(raw) as Record<string, unknown>;
    if (typeof manifest.$schema !== "string" || !manifest.$schema.includes("agent-plugins.org")) {
      errors.push("plugin.json must declare a valid agent-plugins.org $schema URL.");
    } else {
      pluginSchemaVersion = manifest.$schema.includes("/1.1.0/") ? "1.1.0" : "1.0.0";
    }
    if (
      typeof manifest.name !== "string" ||
      !PLUGIN_NAME_RE.test(manifest.name) ||
      manifest.name.includes("--") ||
      manifest.name.includes("..")
    ) {
      errors.push(
        "plugin.json 'name' must be 1-64 lowercase alphanumeric/dot/hyphen characters without '--' or '..'.",
      );
    } else {
      pluginName = manifest.name;
    }
  } catch {
    errors.push("plugin.json is not valid JSON.");
  }

  // Optional mcp.json check
  const mcpPath = path.join(resolved, "mcp.json");
  if (existsSync(mcpPath)) {
    try {
      const rawMcp = await readFile(mcpPath, "utf8");
      if (PLACEHOLDER_RE.test(rawMcp)) {
        errors.push("mcp.json must not contain environment variable placeholders or secrets.");
      }
      const mcp = JSON.parse(rawMcp) as Record<string, unknown>;
      if (
        pluginSchemaVersion === "1.1.0" &&
        (typeof mcp.$schema !== "string" || !mcp.$schema.includes("/1.1.0/"))
      ) {
        errors.push("mcp.json $schema version must match plugin.json (1.1.0).");
      }
      if (!mcp.mcpServers || typeof mcp.mcpServers !== "object" || Array.isArray(mcp.mcpServers)) {
        errors.push("mcp.json must contain an 'mcpServers' object.");
      } else {
        for (const [serverKey, spec] of Object.entries(mcp.mcpServers as Record<string, unknown>)) {
          if (!spec || typeof spec !== "object" || Array.isArray(spec)) {
            errors.push(`mcpServers.${serverKey} must be an object.`);
            continue;
          }
          const entry = spec as Record<string, unknown>;
          if (entry.type !== "streamable-http" && entry.type !== "sse") {
            errors.push(
              `mcpServers.${serverKey}.type must be "streamable-http" or "sse" (stdio is not permitted in catalog plugins).`,
            );
          }
          if (typeof entry.url !== "string") {
            errors.push(`mcpServers.${serverKey}.url is required.`);
          } else {
            try {
              const parsed = new URL(entry.url);
              if (parsed.protocol !== "https:") {
                errors.push(`mcpServers.${serverKey}.url must use HTTPS.`);
              }
              if (parsed.username || parsed.password) {
                errors.push(`mcpServers.${serverKey}.url must not embed credentials.`);
              }
              if (isPrivateOrLocalHostname(parsed.hostname)) {
                errors.push(
                  `mcpServers.${serverKey}.url must be publicly reachable (no localhost or private IPs).`,
                );
              }
            } catch {
              errors.push(`mcpServers.${serverKey}.url is not a valid URL.`);
            }
          }
          mcpServers.push(serverKey);
        }
      }
    } catch {
      errors.push("mcp.json is not valid JSON.");
    }
  }

  // Optional skills/<skill-name>/SKILL.md check
  const skillsRoot = path.join(resolved, "skills");
  if (existsSync(skillsRoot)) {
    const entries = await readdir(skillsRoot, { withFileTypes: true });
    const seenSkillNames = new Set<string>();
    for (const entry of entries) {
      if (!entry.isDirectory()) continue;
      const skillFile = path.join(skillsRoot, entry.name, "SKILL.md");
      if (!existsSync(skillFile)) {
        errors.push(`skills/${entry.name} is missing SKILL.md.`);
        continue;
      }
      const info = await stat(skillFile);
      if (info.size > MAX_COMPONENT_BYTES) {
        errors.push(`skills/${entry.name}/SKILL.md exceeds 100 KB limit.`);
      }
      const content = await readFile(skillFile, "utf8");
      const fm = parseSkillFrontmatter(content);
      if (!fm?.name || !fm.description) {
        errors.push(
          `skills/${entry.name}/SKILL.md requires YAML frontmatter with non-empty 'name' and 'description'.`,
        );
        continue;
      }
      if (fm.name.length > 80) {
        errors.push(`skills/${entry.name}/SKILL.md 'name' exceeds 80 characters.`);
      }
      if (fm.description.length > 2000) {
        errors.push(`skills/${entry.name}/SKILL.md 'description' exceeds 2000 characters.`);
      }
      if (seenSkillNames.has(fm.name)) {
        errors.push(`Duplicate skill name "${fm.name}" inside plugin.`);
      }
      seenSkillNames.add(fm.name);
      skills.push(fm.name);
    }
  }

  if (skills.length === 0 && mcpServers.length === 0) {
    errors.push("Plugin must provide at least one skill (skills/*/SKILL.md) or remote MCP server.");
  }

  return {
    pluginDir: resolved,
    valid: errors.length === 0,
    name: pluginName,
    skills,
    mcpServers,
    errors,
  };
}

/** Scaffolds a clean starter skill plugin directory ready for Mosen GitHub import. */
export async function scaffoldSkillPlugin(targetDir: string, pluginName: string): Promise<void> {
  const root = path.resolve(targetDir);
  const skillDir = path.join(root, "skills", pluginName);
  await mkdir(skillDir, { recursive: true });

  const manifest = {
    $schema: "https://agent-plugins.org/schemas/1.1.0/plugin.schema.json",
    name: pluginName,
    version: "0.1.0",
    description: `Custom Mosen skill playbook for ${pluginName}.`,
  };
  await writeFile(path.join(root, "plugin.json"), `${JSON.stringify(manifest, null, 2)}\n`, "utf8");

  const skillMarkdown = `---
name: ${pluginName}
description: Explain when your Mosen partner should activate ${pluginName} and what outcome it produces.
---

1. Clarify the target scope and inputs before acting.
2. Produce structured, verifiable deliverables rather than vague summaries.
3. Request explicit approval before external writes or irreversible changes.
`;
  await writeFile(path.join(skillDir, "SKILL.md"), skillMarkdown, "utf8");
}
