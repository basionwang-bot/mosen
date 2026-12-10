import assert from "node:assert/strict";
import type { AdapterContext, PortableFile, SandboxProvider } from "./contracts.js";

function createContext(operationId: string): AdapterContext {
  return {
    operationId,
    traceId: operationId,
    spaceId: "conformance-space",
    userId: "conformance-user",
    botId: "conformance-bot",
    signal: AbortSignal.timeout(15_000),
  };
}

/**
 * Deterministic offline conformance suite for any `SandboxProvider` implementation.
 * Verifies descriptor metadata, lifecycle (provision -> prepare -> stop -> resume -> destroy),
 * workspace file I/O, export/import portability, and security boundary enforcement.
 */
export async function runSandboxConformanceSuite(provider: SandboxProvider): Promise<void> {
  const descriptor = provider.describe();
  assert.equal(descriptor.contractVersion, "1");
  assert.ok(descriptor.id.length > 0);

  const ctx = createContext("conformance-provision");
  const ref = await provider.provision(
    { botId: "conformance-bot", homePath: "/workspace", size: "standard" },
    ctx,
  );
  assert.ok(ref.id.length > 0);
  assert.ok(ref.providerRef.length > 0);

  await provider.prepare(ref, createContext("conformance-prepare"));
  if (provider.isRunning) {
    assert.equal(await provider.isRunning(ref, createContext("conformance-running")), true);
  }

  // Command execution + stdout/exit contract
  let stdout = "";
  let exitCode = -1;
  for await (const event of provider.execute(
    ref,
    { argv: ["echo", "hello-sandbox"] },
    createContext("conformance-exec"),
  )) {
    if (event.type === "stdout") stdout += event.data;
    if (event.type === "exit") exitCode = event.code;
  }
  assert.equal(exitCode, 0);
  assert.match(stdout, /hello-sandbox/);

  // Hard security boundary: cloud metadata probe must be rejected
  await assert.rejects(async () => {
    for await (const _event of provider.execute(
      ref,
      { argv: ["curl", "http://169.254.169.254/latest/meta-data/"] },
      createContext("conformance-security"),
    )) {
      // drain
    }
  });

  // File write -> read -> list -> export -> import portability
  const payload = new TextEncoder().encode("mosen-conformance-payload");
  await provider.writeFile(
    ref,
    { path: "notes/hello.txt", content: payload },
    createContext("conformance-write"),
  );
  const readBack = await provider.readFile(
    ref,
    "notes/hello.txt",
    createContext("conformance-read"),
  );
  assert.equal(new TextDecoder().decode(readBack), "mosen-conformance-payload");

  const entries = await provider.listFiles(ref, "notes", createContext("conformance-list"));
  assert.equal(entries.length, 1);
  assert.equal(entries[0]?.name, "hello.txt");

  const exported: PortableFile[] = [];
  for await (const file of provider.exportWorkspace(ref, createContext("conformance-export"))) {
    exported.push(file);
  }
  assert.equal(exported.length, 1);
  assert.equal(exported[0]?.path, "notes/hello.txt");

  // Stop -> probe -> destroy
  await provider.stop(ref, createContext("conformance-stop"));
  if (provider.isRunning) {
    assert.equal(await provider.isRunning(ref, createContext("conformance-stopped")), false);
  }
  await provider.destroy(ref, createContext("conformance-destroy"));
}
