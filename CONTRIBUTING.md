# Contributing to Mosen Kit

Thank you for building with **Mosen** ([basion.wang/mosen](https://basion.wang/mosen/))! Whether you are contributing a new local CLI adapter, a Home Assistant / Homelab hook, an ESP32 hardware enclosure, or a reusable `SKILL.md` playbook, we welcome clean, focused pull requests.

## Quick Verification

Requirements: **Node.js >= 22** and **pnpm**.

```bash
pnpm install
pnpm check     # TypeScript strict verification across all packages
pnpm lint      # Biome formatting & lint verification
pnpm test      # Unit tests + starter plugin schema validation
```

## Contribution Guidelines

1. **One capability per PR**: Keep pull requests focused on a single adapter, gadget, skill, or bug fix.
2. **Offline deterministic tests**: Unit tests must run offline in milliseconds without requiring live API keys or network calls.
3. **Public-repo hygiene**: Never include API keys, device tokens, personal usernames, or private hostnames; use clear placeholders (`https://mcp.example.com/mcp`).
4. **License**: Contributions are licensed under the [Apache License 2.0](./LICENSE).
