# DIY Node & Local CLI Bridge Guide

`@mosen/node-sdk` lets you pair any **macOS**, **Linux**, **Windows**, **Raspberry Pi**, or **NAS** machine with your **Mosen** workspace ([basion.wang/mosen](https://basion.wang/mosen/)) — giving your AI partners local workspace access, zero-markup coding CLIs, and custom hardware/LAN hooks.

---

## 1. Inspect Your Machine (`doctor`)

From the repository root after building (`pnpm install && pnpm build`):

```bash
node packages/node-sdk/dist/cli.js doctor
```

`mosen-node` automatically scans your `PATH` for the 6 supported coding CLIs without manual binary path configuration:

| Tool ID    | CLI Binary | Description                                                                      |
| :--------- | :--------- | :------------------------------------------------------------------------------- |
| `claude`   | `claude`   | Anthropic **Claude Code** (reuses your local subscription or key at zero markup) |
| `codex`    | `codex`    | **OpenAI Codex** CLI (supports `--sandbox read-only` research runs)              |
| `agy`      | `agy`      | **Antigravity** CLI                                                              |
| `gemini`   | `gemini`   | Google **Gemini CLI**                                                            |
| `opencode` | `opencode` | **OpenCode** multi-provider terminal agent                                       |
| `kimi`     | `kimi`     | Moonshot **Kimi Code** CLI                                                       |

---

## 2. Pair & Start a Headless Node

```bash
export MOSEN_DEVICE_TOKEN="msn_dev_your_scoped_token"
node packages/node-sdk/dist/cli.js start --workspace ~/mosen-projects
```

---

## 3. Register Custom DIY Tool Hooks (`defineToolHook`)

Want your Mosen partner to check your 3D printer, query Home Assistant sensors, or trigger a local build script? Embed `MosenNodeClient` in less than 30 lines of JavaScript/TypeScript:

```ts
import { defineToolHook, HookRegistry, MosenNodeClient } from "@mosen/node-sdk";

const hooks = new HookRegistry().register(
  defineToolHook({
    name: "printer-status",
    description: "Read nozzle and bed temperatures from the studio 3D printer on LAN.",
    readOnly: true,
    async handler(_input, { signal }) {
      const res = await fetch("http://octopi.local/api/printer", { signal });
      return await res.json();
    },
  }),
);

new MosenNodeClient({
  serverUrl: "https://app.hermespet.cc",
  token: process.env.MOSEN_DEVICE_TOKEN!,
  workspaceRoot: "/Users/me/mosen-workspace",
  hooks,
}).start();
```
