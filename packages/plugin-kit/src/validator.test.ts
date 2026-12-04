import assert from "node:assert/strict";
import { mkdtemp, rm, writeFile } from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { describe, it } from "node:test";
import { scaffoldSkillPlugin, validatePluginDirectory } from "./index.js";

describe("@mosen/plugin-kit", () => {
  it("scaffolds and validates a compliant Mosen skill plugin", async () => {
    const tmp = await mkdtemp(path.join(os.tmpdir(), "mosen-plugin-ok-"));
    try {
      await scaffoldSkillPlugin(tmp, "release-notes");
      const result = await validatePluginDirectory(tmp);
      assert.equal(result.valid, true);
      assert.equal(result.name, "release-notes");
      assert.deepEqual(result.skills, ["release-notes"]);
    } finally {
      await rm(tmp, { recursive: true, force: true });
    }
  });

  it("rejects stdio, localhost URLs, and secret placeholders in mcp.json", async () => {
    const tmp = await mkdtemp(path.join(os.tmpdir(), "mosen-plugin-bad-"));
    try {
      await scaffoldSkillPlugin(tmp, "unsafe-mcp");
      const forbiddenPlaceholder = ["$", "{API_KEY}"].join("");
      await writeFile(
        path.join(tmp, "mcp.json"),
        JSON.stringify({
          $schema: "https://agent-plugins.org/schemas/1.1.0/mcp.schema.json",
          mcpServers: {
            local: {
              type: "stdio",
              url: `http://127.0.0.1:9000/mcp?key=${forbiddenPlaceholder}`,
            },
          },
        }),
        "utf8",
      );
      const result = await validatePluginDirectory(tmp);
      assert.equal(result.valid, false);
      assert.ok(result.errors.some((e) => e.includes("placeholders")));
      assert.ok(result.errors.some((e) => e.includes("stdio")));
      assert.ok(result.errors.some((e) => e.includes("HTTPS")));
    } finally {
      await rm(tmp, { recursive: true, force: true });
    }
  });
});
