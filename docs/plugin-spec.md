# Mosen Skill & Remote MCP Plugin Specification

Mosen ([basion.wang/mosen](https://basion.wang/mosen/)) adopts the open **Agent Plugins 1.1.0** standard so anyone can publish portable skills (`SKILL.md`) and remote MCP connectors (`mcp.json`) on GitHub with zero server-side code execution risk.

---

## Directory Layout

```text
my-plugin/
├── plugin.json                     # Required manifest
├── mcp.json                        # Optional remote HTTPS MCP endpoints
└── skills/
    └── my-skill/
        └── SKILL.md                # Optional Markdown playbook with YAML frontmatter
```

## Validation Rules Enforced by `@mosen/plugin-kit`

1. **`plugin.json`**:
   - `$schema`: `https://agent-plugins.org/schemas/1.1.0/plugin.schema.json`
   - `name`: `1–64` lowercase alphanumeric, `.`, or `-` characters (no `--` or `..`).
2. **`mcp.json`** _(when present)_:
   - `$schema`: `https://agent-plugins.org/schemas/1.1.0/mcp.schema.json`
   - Transport `type` must be `"streamable-http"` or `"sse"` (`stdio` is rejected for catalog safety).
   - `url` must use `https://` on a public hostname (no `localhost`, private RFC1918 IPs, embedded credentials, or `${VAR}` placeholders). End users authenticate securely via OAuth or encrypted headers inside Mosen **Integrations**.
3. **`skills/<id>/SKILL.md`** _(when present)_:
   - Required YAML frontmatter with `name` (`<= 80` chars) and `description` (`<= 2000` chars).
   - Individual files `<= 100 KB`.

## Scaffold & Validate Locally

```bash
# Scaffold a brand-new skill package
node packages/plugin-kit/dist/cli.js init ./my-custom-skill release-auditor

# Validate before pushing to GitHub
node packages/plugin-kit/dist/cli.js validate ./my-custom-skill
```
