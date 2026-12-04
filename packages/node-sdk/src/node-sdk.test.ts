import assert from "node:assert/strict";
import { chmod, mkdir, mkdtemp, rm, symlink, writeFile } from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { describe, it } from "node:test";
import {
  defineToolHook,
  discoverLocalClis,
  evaluateHostCommand,
  HookRegistry,
  resolveContainedWorkspacePath,
  resolveSafeUserHomeFile,
} from "./index.js";

describe("@mosen/node-sdk", () => {
  it("blocks destructive host commands and credential-store references while allowing safe commands", () => {
    assert.equal(evaluateHostCommand(["git", "status", "-sb"]).allowed, true);
    assert.equal(evaluateHostCommand(["pnpm", "test"]).allowed, true);

    assert.equal(evaluateHostCommand(["rm", "-rf", "/"]).allowed, false);
    assert.equal(evaluateHostCommand(["cat", "~/.ssh/id_ed25519"]).allowed, false);
    assert.equal(
      evaluateHostCommand(["security", "find-generic-password", "-a", "test"]).allowed,
      false,
    );
  });

  it("enforces workspace path containment and blocks credential directories + symlink escapes", async () => {
    const tmpHome = await mkdtemp(path.join(os.tmpdir(), "mosen-home-"));
    try {
      const workspace = path.join(tmpHome, "workspace");
      const sshDir = path.join(tmpHome, ".ssh");
      const notesDir = path.join(tmpHome, "notes");
      await mkdir(workspace, { recursive: true });
      await mkdir(sshDir, { recursive: true });
      await mkdir(notesDir, { recursive: true });

      await writeFile(path.join(sshDir, "id_rsa"), "PRIVATE", "utf8");
      await writeFile(path.join(notesDir, "todo.md"), "# Ship Mosen Gadget\n", "utf8");
      await symlink(path.join(sshDir, "id_rsa"), path.join(notesDir, "sneaky-link.txt"));

      const safeInside = await resolveContainedWorkspacePath(workspace, "project/index.ts");
      assert.ok(safeInside.endsWith(path.join("workspace", "project", "index.ts")));
      await assert.rejects(() => resolveContainedWorkspacePath(workspace, "../../etc/passwd"));

      const validNote = await resolveSafeUserHomeFile("notes/todo.md", 1024, tmpHome);
      assert.ok(validNote.size > 0);

      await assert.rejects(() => resolveSafeUserHomeFile(".ssh/id_rsa", 1024, tmpHome), /blocked/);
      await assert.rejects(
        () => resolveSafeUserHomeFile("notes/sneaky-link.txt", 1024, tmpHome),
        /blocked/,
      );
    } finally {
      await rm(tmpHome, { recursive: true, force: true });
    }
  });

  it("discovers executable local coding CLIs from PATH and executes DIY tool hooks", async () => {
    const fakeBin = await mkdtemp(path.join(os.tmpdir(), "mosen-bin-"));
    try {
      const fakeClaude = path.join(fakeBin, "claude");
      await writeFile(fakeClaude, '#!/bin/sh\necho "claude-code 1.2.3"\n', "utf8");
      await chmod(fakeClaude, 0o755);

      const clis = await discoverLocalClis(fakeBin);
      assert.equal(clis.length, 1);
      assert.equal(clis[0]?.id, "claude");
      assert.equal(clis[0]?.version, "claude-code 1.2.3");

      const registry = new HookRegistry();
      registry.register(
        defineToolHook({
          name: "desk-lamp",
          description: "Toggle studio desk lamp via Home Assistant",
          handler: async (input: { state?: string }) => ({ toggled: input.state ?? "on" }),
        }),
      );

      assert.equal(registry.list().length, 1);
      const output = await registry.invoke(
        "desk-lamp",
        { state: "warm" },
        { botId: "bot_1", signal: new AbortController().signal },
      );
      assert.deepEqual(output, { toggled: "warm" });
    } finally {
      await rm(fakeBin, { recursive: true, force: true });
    }
  });
});
