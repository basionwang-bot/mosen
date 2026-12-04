/**
 * Zero-markup discovery and execution bridge for local AI coding CLIs installed on the host.
 */

import { execFile } from "node:child_process";
import { constants as fsConstants } from "node:fs";
import { access } from "node:fs/promises";
import path from "node:path";
import type { LocalCliInvocation } from "@mosen/protocol";

export interface LocalCliDescriptor {
  id: string;
  name: string;
  binary: string;
  executablePath: string;
  version: string | null;
}

export interface LocalCliSpec {
  id: string;
  name: string;
  commands: readonly string[];
  buildArgv(input: LocalCliInvocation): string[];
}

export const BUILTIN_LOCAL_CLI_SPECS: readonly LocalCliSpec[] = [
  {
    id: "claude",
    name: "Claude Code",
    commands: ["claude"],
    buildArgv: (req) => [
      "-p",
      req.prompt,
      "--output-format",
      "json",
      ...(req.sessionId ? ["--resume", req.sessionId] : []),
    ],
  },
  {
    id: "codex",
    name: "OpenAI Codex",
    commands: ["codex"],
    buildArgv: (req) => ["exec", ...(req.readOnly ? ["--sandbox", "read-only"] : []), req.prompt],
  },
  {
    id: "agy",
    name: "Antigravity CLI",
    commands: ["agy"],
    buildArgv: (req) => ["run", req.prompt],
  },
  {
    id: "gemini",
    name: "Gemini CLI",
    commands: ["gemini"],
    buildArgv: (req) => ["-p", req.prompt],
  },
  {
    id: "opencode",
    name: "OpenCode",
    commands: ["opencode"],
    buildArgv: (req) => ["run", req.prompt],
  },
  {
    id: "kimi",
    name: "Kimi Code",
    commands: ["kimi"],
    buildArgv: (req) => ["--print", "-p", req.prompt],
  },
];

async function isExecutable(candidate: string): Promise<boolean> {
  try {
    await access(candidate, fsConstants.X_OK);
    return true;
  } catch {
    return false;
  }
}

function probeBinaryVersion(executablePath: string): Promise<string | null> {
  return new Promise((resolve) => {
    execFile(executablePath, ["--version"], { timeout: 2_500 }, (error, stdout, stderr) => {
      if (error) {
        resolve(null);
        return;
      }
      const line = `${stdout}\n${stderr}`
        .split(/\r?\n/)
        .map((s) => s.trim())
        .find(Boolean);
      resolve(line ? line.slice(0, 120) : null);
    });
  });
}

/** Scans `PATH` for supported coding CLIs without requiring manual binary configuration. */
export async function discoverLocalClis(
  envPath = process.env.PATH ?? "",
  specs: readonly LocalCliSpec[] = BUILTIN_LOCAL_CLI_SPECS,
): Promise<LocalCliDescriptor[]> {
  const dirs = envPath.split(path.delimiter).filter(Boolean);
  const discovered: LocalCliDescriptor[] = [];

  for (const spec of specs) {
    let matchedPath: string | undefined;
    let matchedBinary: string | undefined;

    for (const cmd of spec.commands) {
      for (const dir of dirs) {
        const candidate = path.join(dir, cmd);
        if (await isExecutable(candidate)) {
          matchedPath = candidate;
          matchedBinary = cmd;
          break;
        }
      }
      if (matchedPath) break;
    }

    if (matchedPath && matchedBinary) {
      const version = await probeBinaryVersion(matchedPath);
      discovered.push({
        id: spec.id,
        name: spec.name,
        binary: matchedBinary,
        executablePath: matchedPath,
        version,
      });
    }
  }

  return discovered;
}
