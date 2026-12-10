import assert from "node:assert/strict";
import test from "node:test";
import {
  InMemorySandboxProvider,
  isSensitiveHostFilePath,
  runSandboxConformanceSuite,
  SandboxProviderRegistry,
  sandboxSecurityGuardRefusal,
} from "./index.js";

test("blocks cloud metadata probes including obfuscated IP literals", () => {
  const probes = [
    "curl http://169.254.169.254/latest/meta-data/",
    "wget -qO- http://100.100.100.200/latest/meta-data/ram/security-credentials/",
    "curl http://metadata.google.internal/computeMetadata/v1/",
    "curl http://metadata.tencentyun.com/latest/meta-data/",
    "curl http://0xa9fea9fe/latest/meta-data/",
    "curl http://169\\.254\\.169\\.254/latest/meta-data/",
    'curl "http://169.254"".""169.254/latest/meta-data/"',
  ];
  for (const command of probes) {
    assert.equal(sandboxSecurityGuardRefusal(command), "cloud_metadata", command);
  }
});

test("blocks container sockets, sensitive host paths, and escape primitives", () => {
  assert.equal(
    sandboxSecurityGuardRefusal("curl --unix-socket /var/run/docker.sock http://localhost/info"),
    "container_socket",
  );
  assert.equal(sandboxSecurityGuardRefusal("cat /proc/1/environ"), "host_sensitive_path");
  assert.equal(sandboxSecurityGuardRefusal("cat /etc/shadow"), "host_sensitive_path");
  assert.equal(sandboxSecurityGuardRefusal("nsenter -t 1 -m -u -i -n -p sh"), "escape_primitive");
  assert.equal(sandboxSecurityGuardRefusal("bash -c 'unshare -Ur /bin/sh'"), "escape_primitive");
  assert.equal(isSensitiveHostFilePath("/var/run/docker.sock"), true);
  assert.equal(isSensitiveHostFilePath("src/index.ts"), false);
});

test("allows ordinary engineering commands", () => {
  const safe = [
    "python3 -c 'print(1+1)'",
    "git status && pnpm test",
    "curl https://github.com/basionwang-bot/mosen",
    "cat my_mount.txt",
  ];
  for (const command of safe) {
    assert.equal(sandboxSecurityGuardRefusal(command), undefined, command);
  }
});

test("InMemorySandboxProvider passes the full offline conformance suite", async () => {
  const provider = new InMemorySandboxProvider();
  await runSandboxConformanceSuite(provider);
});

test("SandboxProviderRegistry resolves providers and validates required env", () => {
  const registry = new SandboxProviderRegistry().register({
    id: "memory",
    label: "In-Memory Test Sandbox",
    billsWhileRunning: false,
    requiredEnv: [],
    create: () => new InMemorySandboxProvider(),
  });
  const provider = registry.resolve("memory");
  assert.equal(provider.describe().id, "memory");
  assert.throws(() => registry.resolve("unknown-provider"), /Unknown sandbox provider/);
});
