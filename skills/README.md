# Official Mosen Starter Skills & Remote MCP Templates

Declarative playbooks (`SKILL.md`) and remote MCP connector templates (`mcp.json`) compatible with **Mosen** ([basion.wang/mosen](https://basion.wang/mosen/)) and the **Agent Plugins 1.1.0** specification.

Import any folder directly inside Mosen via **Integrations → + → From GitHub**, or validate your own custom skills locally:

```bash
pnpm validate:skills
```

| Template                                        | Type                     | Purpose                                                                                                      |
| :---------------------------------------------- | :----------------------- | :----------------------------------------------------------------------------------------------------------- |
| **[daily-tech-brief](./daily-tech-brief/)**     | Pure Skill (`SKILL.md`)  | Synthesizes engineering changelogs, upstream releases, and competitor updates into a verified morning brief. |
| **[github-pr-shepherd](./github-pr-shepherd/)** | Pure Skill (`SKILL.md`)  | Reviews pull request diffs, triages failing CI checks, and pauses for human approval before pushing fixes.   |
| **[remote-mcp-starter](./remote-mcp-starter/)** | Remote HTTPS MCP + Skill | Reference `streamable-http` MCP server manifest paired with a source-citing search playbook.                 |
