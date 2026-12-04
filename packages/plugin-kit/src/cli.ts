#!/usr/bin/env node

import path from "node:path";
import { scaffoldSkillPlugin, validatePluginDirectory } from "./validator.js";

const HELP = `
Mosen Plugin Kit (@mosen/plugin-kit) — https://basion.wang/mosen/

Usage:
  mosen-plugin validate <dir...>        Validate one or more Mosen plugin/skill directories
  mosen-plugin init <dir> [name]        Scaffold a new Agent Plugins 1.1.0 skill package
`;

async function main(): Promise<void> {
  const argv = process.argv.slice(2);
  const cmd = argv[0];

  if (!cmd || cmd === "--help" || cmd === "-h") {
    process.stdout.write(`${HELP.trim()}\n`);
    return;
  }

  if (cmd === "init") {
    const dir = argv[1];
    if (!dir) {
      process.stderr.write("Usage: mosen-plugin init <dir> [name]\n");
      process.exitCode = 1;
      return;
    }
    const name = argv[2] ?? path.basename(path.resolve(dir)).toLowerCase();
    await scaffoldSkillPlugin(dir, name);
    process.stdout.write(`Scaffolded Mosen plugin "${name}" at ${path.resolve(dir)}\n`);
    return;
  }

  if (cmd === "validate") {
    const dirs = argv.slice(1);
    if (dirs.length === 0) {
      process.stderr.write("Usage: mosen-plugin validate <dir...>\n");
      process.exitCode = 1;
      return;
    }
    let failed = false;
    for (const dir of dirs) {
      const res = await validatePluginDirectory(dir);
      if (res.valid) {
        process.stdout.write(
          `✓ ${res.name ?? dir} — valid (${res.skills.length} skill(s), ${res.mcpServers.length} MCP server(s))\n`,
        );
      } else {
        failed = true;
        process.stderr.write(`✗ ${dir} — invalid:\n`);
        for (const err of res.errors) {
          process.stderr.write(`    - ${err}\n`);
        }
      }
    }
    if (failed) process.exitCode = 1;
    return;
  }

  process.stderr.write(`Unknown command "${cmd}".\n`);
  process.exitCode = 1;
}

void main();
