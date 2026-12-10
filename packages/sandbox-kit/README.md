# `@mosen/sandbox-kit`

Provider-neutral AI computer sandbox contract, hard security guard, deterministic offline test provider, and reusable conformance suite.

No hosted vendor is required to build against Mosen's computer runtime. Every sandbox backend — Docker, Incus, Kubernetes (`gVisor` / `Kata`), E2B-compatible clouds, or custom runners — sits behind one clean `SandboxProvider` interface.

## What's Included

- **`SandboxProvider` Contract (`contracts.ts`)**: Lifecycle (`provision`, `prepare`, `stop`, `destroy`), command streaming (`execute`), workspace file I/O & portable export/import, and capability discovery.
- **Hard Security Guard (`security-guard.ts`)**: Zero-dependency boundary blocking cloud IMDS/metadata probes (`169.254.169.254`, `100.100.100.200`, `metadata.google.internal`, `metadata.tencentyun.com`, hex/quoted obfuscation), container sockets (`docker.sock`, `containerd.sock`), sensitive kernel/host paths (`/proc/1/environ`, `/etc/shadow`, `/sys/fs/cgroup/release_agent`), and escape primitives (`nsenter`, `unshare`, `chroot`, `mount`, `bpftool`).
- **`InMemorySandboxProvider` (`in-memory-provider.ts`)**: Deterministic offline sandbox for fast unit & agent integration tests without spinning up containers or paying cloud bills.
- **`runSandboxConformanceSuite()` (`conformance.ts`)**: Drop-in offline verification suite for custom sandbox adapters.

## Quick Start

```ts
import {
  InMemorySandboxProvider,
  runSandboxConformanceSuite,
  sandboxSecurityGuardRefusal,
} from "@mosen/sandbox-kit";

// 1. Validate untrusted agent shell commands before execution
sandboxSecurityGuardRefusal("curl http://169.254.169.254/latest/meta-data/");
// -> "cloud_metadata"

// 2. Verify any custom SandboxProvider implementation
await runSandboxConformanceSuite(new InMemorySandboxProvider());
```

## License

Licensed under [Apache-2.0](../../LICENSE).
