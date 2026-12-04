# Security Policy

Mosen treats local host boundaries, device pairing tokens, command sandboxes, and MCP connector manifests as security-critical.

## Reporting a Vulnerability

**Please do not open a public GitHub issue for security vulnerabilities.**

Send a private report to **basionwang@gmail.com** including:

1. Affected component (`@mosen/node-sdk`, `@mosen/protocol`, `@mosen/plugin-kit`, gadget firmware, or Mosen Cloud endpoint).
2. Minimal reproduction steps or proof-of-concept.
3. Potential impact across host files, credentials, or approval boundaries.

We acknowledge valid reports within 48 hours and coordinate disclosure once a fix is released.

## Core Security Guarantees Audited in This Repository

- **Outbound-Only Tunnel**: Paired Mosen Nodes initiate outbound `wss://` connections (`https://` or local loopback only). You never expose an inbound port on your router or workstation.
- **Credential Directory Isolation**: `@mosen/node-sdk` automatically blocks read access to `~/.ssh`, `~/.aws`, `~/.gnupg`, `~/.kube`, `~/.netrc`, `~/.npmrc`, and OS `Keychains` even inside home-directory helpers.
- **Explicit Human Sovereignty**: Destructive commands, external communications, and off-task side effects pause for human confirmation in Mosen (`Ask` / `Auto` modes) before execution.
- **Zero Arbitrary Server Code in Plugins**: Mosen plugins declare `plugin.json`, remote HTTPS `mcp.json` endpoints, and Markdown `SKILL.md` playbooks — Mosen never executes third-party hooks, shell scripts, or binaries from community plugins.
