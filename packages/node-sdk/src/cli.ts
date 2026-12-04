#!/usr/bin/env node

/**
 * `mosen-node` CLI — inspect local coding CLIs, verify host safety guards, and pair any
 * Mac, Linux, Windows, Raspberry Pi, or NAS machine with Mosen (https://basion.wang/mosen/).
 */

import os from "node:os";
import path from "node:path";
import { MosenNodeClient } from "./client.js";
import { discoverLocalClis } from "./local-cli.js";

const HELP_TEXT = `
Mosen Node CLI (@mosen/node-sdk) — https://basion.wang/mosen/

Usage:
  mosen-node doctor                     Inspect host environment & discovered local coding CLIs
  mosen-node clis                       Output discovered local CLIs as JSON
  mosen-node start [options]            Connect this machine outbound to your Mosen workspace

Options for "start":
  --server <url>                        Mosen server URL (default: $MOSEN_SERVER_URL or https://app.hermespet.cc)
  --token <token>                       Scoped device pairing token (or set $MOSEN_DEVICE_TOKEN)
  --workspace <dir>                     Isolated working directory (default: ~/mosen-node-workspace)
`;

function readFlag(argv: string[], flag: string): string | undefined {
  const idx = argv.indexOf(flag);
  return idx >= 0 ? argv[idx + 1] : undefined;
}

async function main(): Promise<void> {
  const argv = process.argv.slice(2);
  const subcommand = argv[0];

  if (!subcommand || subcommand === "--help" || subcommand === "-h" || subcommand === "help") {
    process.stdout.write(`${HELP_TEXT.trim()}\n`);
    return;
  }

  if (subcommand === "clis") {
    const clis = await discoverLocalClis();
    process.stdout.write(`${JSON.stringify(clis, null, 2)}\n`);
    return;
  }

  if (subcommand === "doctor") {
    const clis = await discoverLocalClis();
    process.stdout.write(`Mosen Node Environment Check\n`);
    process.stdout.write(`  Platform : ${process.platform} (${process.arch})\n`);
    process.stdout.write(`  Node.js  : ${process.version}\n`);
    process.stdout.write(`  Hostname : ${os.hostname()}\n\n`);
    if (clis.length === 0) {
      process.stdout.write(`Discovered Local Coding CLIs: none found in PATH\n`);
    } else {
      process.stdout.write(`Discovered Local Coding CLIs (${clis.length}):\n`);
      for (const cli of clis) {
        process.stdout.write(
          `  - ${cli.name.padEnd(18)} [${cli.id}] -> ${cli.executablePath}${cli.version ? ` (${cli.version})` : ""}\n`,
        );
      }
    }
    return;
  }

  if (subcommand === "start") {
    const serverUrl =
      readFlag(argv, "--server") ?? process.env.MOSEN_SERVER_URL ?? "https://app.hermespet.cc";
    const token = readFlag(argv, "--token") ?? process.env.MOSEN_DEVICE_TOKEN ?? "";
    const workspaceRoot = path.resolve(
      readFlag(argv, "--workspace") ??
        process.env.MOSEN_WORKSPACE_ROOT ??
        path.join(os.homedir(), "mosen-node-workspace"),
    );

    if (!token) {
      process.stderr.write(
        "Error: Missing device token. Pass --token <token> or set MOSEN_DEVICE_TOKEN.\n",
      );
      process.exitCode = 1;
      return;
    }

    const client = new MosenNodeClient({
      serverUrl,
      token,
      workspaceRoot,
      onConnectionChange(connected) {
        process.stdout.write(
          `[mosen-node] Tunnel ${connected ? "connected" : "disconnected"} (${serverUrl})\n`,
        );
      },
      onRevoked(reason) {
        process.stderr.write(
          `[mosen-node] Device pairing revoked (${reason ?? "revoked"}). Exiting.\n`,
        );
        process.exit(0);
      },
    });

    process.on("SIGINT", () => {
      client.stop();
      process.exit(0);
    });
    process.on("SIGTERM", () => {
      client.stop();
      process.exit(0);
    });

    process.stdout.write(`[mosen-node] Workspace isolated at: ${workspaceRoot}\n`);
    client.start();
    return;
  }

  process.stderr.write(`Unknown command "${subcommand}". Run "mosen-node --help".\n`);
  process.exitCode = 1;
}

void main();
