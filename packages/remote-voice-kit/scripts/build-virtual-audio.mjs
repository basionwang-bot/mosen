import { spawnSync } from "node:child_process";
import { copyFile, mkdir, rm } from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";

// Builds the universal macOS CoreAudio AudioServerPlugIn (`MosenAudio.driver`) bundled inside
// Mosen.app so users get zero-download, zero-reboot remote voice control without third-party cables.

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const srcDir = path.join(root, "native", "virtual-audio");
const source = path.join(srcDir, "MosenAudio.c");
const plist = path.join(srcDir, "Info.plist");
const outRoot = path.join(root, "build", "virtual-audio");
const driverBundle = path.join(outRoot, "MosenAudio.driver");
const contentsDir = path.join(driverBundle, "Contents");
const macosDir = path.join(contentsDir, "MacOS");
const binaryPath = path.join(macosDir, "MosenAudio");
const MACOS_TARGET = "12.0";

if (process.platform !== "darwin") process.exit(0);

await rm(outRoot, { recursive: true, force: true });
await mkdir(macosDir, { recursive: true });
await copyFile(plist, path.join(contentsDir, "Info.plist"));

const slices = [];
for (const arch of ["arm64", "x86_64"]) {
  const slice = path.join(outRoot, `MosenAudio-${arch}`);
  const result = spawnSync(
    "xcrun",
    [
      "clang",
      "-O2",
      "-Wall",
      "-Wextra",
      "-Werror",
      "-bundle",
      "-fvisibility=hidden",
      "-arch",
      arch,
      `-mmacosx-version-min=${MACOS_TARGET}`,
      "-framework",
      "CoreAudio",
      "-framework",
      "CoreFoundation",
      source,
      "-o",
      slice,
    ],
    { stdio: ["ignore", "ignore", "pipe"], encoding: "utf8" },
  );
  if (result.status === 0) slices.push(slice);
  else {
    console.warn(
      `Skipped the ${arch} MosenAudio.driver slice: ${result.stderr?.trim() || result.error}`,
    );
  }
}

if (slices.length > 0) {
  const lipo = spawnSync("xcrun", ["lipo", "-create", "-output", binaryPath, ...slices], {
    stdio: "inherit",
  });
  if (lipo.status !== 0) process.exit(lipo.status ?? 1);
}
await Promise.all(slices.map((slice) => rm(slice, { force: true })));
