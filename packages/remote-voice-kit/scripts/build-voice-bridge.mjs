import { spawnSync } from "node:child_process";
import { mkdir, rm } from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";

// Builds the universal macOS remote voice-control audio bridge shipped as an extra resource.
// Non-macOS builds exit cleanly; macOS without Swift degrades safely with voice control unavailable.

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const source = path.join(root, "native", "voice-bridge", "main.swift");
const out = path.join(root, "build", "voice-bridge");
const helper = path.join(out, "mosen-voice-bridge");
const MACOS_TARGET = "12";

if (process.platform !== "darwin") process.exit(0);

await rm(out, { recursive: true, force: true });
await mkdir(out, { recursive: true });

const slices = [];
for (const arch of ["arm64", "x86_64"]) {
  const slice = path.join(out, `mosen-voice-bridge-${arch}`);
  const result = spawnSync(
    "xcrun",
    [
      "swiftc",
      "-O",
      "-swift-version",
      "5",
      "-target",
      `${arch}-apple-macos${MACOS_TARGET}`,
      "-framework",
      "AppKit",
      "-framework",
      "ApplicationServices",
      "-framework",
      "AudioToolbox",
      "-framework",
      "CoreAudio",
      source,
      "-o",
      slice,
    ],
    { stdio: ["ignore", "ignore", "pipe"], encoding: "utf8" },
  );
  if (result.status === 0) slices.push(slice);
  else
    console.warn(
      `Skipped the ${arch} voice-bridge helper: ${result.stderr?.trim() || result.error}`,
    );
}

if (slices.length > 0) {
  const lipo = spawnSync("xcrun", ["lipo", "-create", "-output", helper, ...slices], {
    stdio: "inherit",
  });
  if (lipo.status !== 0) process.exit(lipo.status ?? 1);
}
await Promise.all(slices.map((slice) => rm(slice, { force: true })));
