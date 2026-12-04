# Mosen Host Security & Sovereignty Model

When you pair your personal workstation, Homelab server, or DIY hardware gadget with **Mosen** ([basion.wang/mosen](https://basion.wang/mosen/)), you should never have to take host safety on blind faith. Every line of code that runs on your local machine lives in this open-source repository for direct inspection.

---

## 1. Outbound-Only Encrypted Tunnel

- Paired nodes (`@mosen/node-sdk` and the Mosen Desktop bridge) initiate **outbound-only** `wss://` connections to `https://` origins (loopback `ws://127.0.0.1` is permitted strictly for local development).
- You **never** open an inbound firewall port, configure NAT port-forwarding, or expose local HTTP webhooks to the public internet.
- Closing the toggle in Mosen Desktop or stopping `mosen-node` terminates active child processes immediately and revokes the tunnel session.

## 2. Hardened Credential & Path Containment

Local file and command helpers inside [`packages/node-sdk/src/guard.ts`](../packages/node-sdk/src/guard.ts) enforce strict containment before touching the OS:

1. **Workspace Root Jail**: `resolveContainedWorkspacePath` resolves canonical `realpath` targets and rejects any `..` traversal or symlink pointing outside the configured workspace directory.
2. **Protected Credential Blocklist**: Even when reading user-authorized files, `@mosen/node-sdk` unconditionally blocks `~/.ssh`, `~/.aws`, `~/.gnupg`, `~/.kube`, `~/.netrc`, `~/.npmrc`, `~/.docker`, and OS `Keychains` — checking path segments **both before and after** symlink resolution.
3. **Catastrophic Command Guard**: `evaluateHostCommand` blocks destructive root deletions (`rm -rf /`), raw block-device formatting (`mkfs`, `dd of=/dev/...`, `diskutil eraseDisk`), fork bombs, and OS keychain dump commands locally on the node.

## 3. Three-Tier Human Approval Modes

Mosen pairs local sandboxing with cloud-coordinated human sovereignty across Web, Desktop, Mobile, and DIY Desk Gadgets:

- **`Ask`**: Every state-changing command, file mutation outside scratch workspaces, or external side effect pauses with a structured approval card.
- **`Auto`**: Read-only research and on-task workspace edits proceed smoothly, while off-task, destructive, or external actions pause for explicit human approval.
- **`Never`**: Unattended execution for trusted isolated sandboxes (while still blocking cross-owner untrusted injections).

## 4. Declarative Zero-Exec Plugin Architecture

Community plugins validated by [`@mosen/plugin-kit`](../packages/plugin-kit/) consist strictly of declarative JSON manifests (`plugin.json`, HTTPS-only `mcp.json`) and Markdown playbooks (`SKILL.md`). Mosen never executes arbitrary shell hooks, binary blobs, or `stdio` subprocesses from community catalog plugins.
