import assert from "node:assert/strict";
import type { ChildProcessWithoutNullStreams } from "node:child_process";
import { EventEmitter } from "node:events";
import { PassThrough } from "node:stream";
import test from "node:test";
import type { RemoteVoiceControlState } from "./index.js";
import {
  createCustomVoiceAssistantAdapter,
  createDesktopVoiceControl,
  parseRemoteVoiceClientSignal,
  parseRemoteVoiceControlState,
  SKYDIVE_DESKTOP_ASSISTANT,
} from "./index.js";

function createFakeBridgeProcess() {
  const proc = new EventEmitter() as Omit<ChildProcessWithoutNullStreams, "stdout"> & {
    stdout: PassThrough;
    writtenLines: Array<Record<string, unknown>>;
    killCount: number;
  };
  const stdin = new PassThrough();
  const stdout = new PassThrough();
  const stderr = new PassThrough();
  const writtenLines: Array<Record<string, unknown>> = [];
  stdin.setEncoding("utf8");
  let buf = "";
  stdin.on("data", (chunk: string) => {
    buf += chunk;
    let nl = buf.indexOf("\n");
    while (nl !== -1) {
      const line = buf.slice(0, nl).trim();
      buf = buf.slice(nl + 1);
      nl = buf.indexOf("\n");
      if (line) writtenLines.push(JSON.parse(line) as Record<string, unknown>);
    }
  });
  let killCount = 0;
  Object.assign(proc, {
    stdin,
    stdout,
    stderr,
    killed: false,
    kill: () => {
      killCount += 1;
      (proc as { killed: boolean }).killed = true;
      proc.emit("exit", 0, null);
      return true;
    },
    writtenLines,
    get killCount() {
      return killCount;
    },
  });
  return proc;
}

test("protocol validators accept valid signals and enforce strict bounds", () => {
  assert.deepEqual(parseRemoteVoiceClientSignal({ type: "voiceControlProbe" }), {
    type: "voiceControlProbe",
  });
  assert.deepEqual(
    parseRemoteVoiceClientSignal({ type: "voiceControlStart", mode: "continuous" }),
    {
      type: "voiceControlStart",
      mode: "continuous",
    },
  );
  assert.deepEqual(
    parseRemoteVoiceClientSignal({
      type: "voiceControlAudio",
      pcmBase64: "AAAA",
      sampleRate: 16_000,
    }),
    {
      type: "voiceControlAudio",
      pcmBase64: "AAAA",
      sampleRate: 16_000,
    },
  );
  assert.equal(
    parseRemoteVoiceClientSignal({
      type: "voiceControlAudio",
      pcmBase64: "AAAA",
      sampleRate: 96_000,
    }),
    null,
  );
  assert.equal(parseRemoteVoiceClientSignal({ type: "voiceControlText", text: "   " }), null);
  assert.deepEqual(
    parseRemoteVoiceClientSignal({ type: "voiceControlText", text: "Open Safari" }),
    {
      type: "voiceControlText",
      text: "Open Safari",
    },
  );
  assert.deepEqual(parseRemoteVoiceClientSignal({ type: "voiceControlInstallDriver" }), {
    type: "voiceControlInstallDriver",
  });

  const state = parseRemoteVoiceControlState({
    available: true,
    active: true,
    muted: false,
    assistantRunning: true,
    transportMode: "virtual_mic",
    virtualMicReady: true,
    virtualMicName: "Mosen Virtual Audio",
  });
  assert.equal(state?.transportMode, "virtual_mic");
  assert.equal(state?.virtualMicName, "Mosen Virtual Audio");
  assert.equal(parseRemoteVoiceControlState({ available: "yes" }), null);
});

test("adapters expose Skydive preset and validate custom macOS assistants", () => {
  assert.equal(SKYDIVE_DESKTOP_ASSISTANT.bundleId, "com.openai.sky.dive");
  assert.equal(SKYDIVE_DESKTOP_ASSISTANT.minMacOsMajor, 26);

  const custom = createCustomVoiceAssistantAdapter({
    id: "codex-voice",
    displayName: "Codex Desktop Voice",
    appPath: "/Applications/CodexVoice.app",
    bundleId: "org.example.codex.voice",
    minMacOsMajor: 15,
  });
  assert.equal(custom.appPath, "/Applications/CodexVoice.app");
  assert.throws(() =>
    createCustomVoiceAssistantAdapter({
      id: "bad",
      displayName: "Bad",
      appPath: "relative/App.app",
      bundleId: "org.example.bad",
    }),
  );
});

test("controller reports locked and unsupported_os states without spawning native helper", async () => {
  let probeCalls = 0;
  const lockedCtrl = createDesktopVoiceControl({
    platform: "darwin",
    userDataDir: "/tmp/mosen-rvk-test",
    voiceBridgePath: "/mock/mosen-voice-bridge",
    isLocked: () => true,
    execProbe: async () => {
      probeCalls += 1;
      return { stdout: "" };
    },
  });
  const lockedState = await lockedCtrl.probe();
  assert.equal(lockedState.available, false);
  assert.equal(lockedState.reason, "locked");
  assert.equal(probeCalls, 0);

  const linuxCtrl = createDesktopVoiceControl({
    platform: "linux",
    userDataDir: "/tmp/mosen-rvk-test",
    isLocked: () => false,
  });
  const linuxState = await linuxCtrl.probe();
  assert.equal(linuxState.available, false);
  assert.equal(linuxState.reason, "unsupported_os");
});

test("controller streams 16kHz PCM audio, suppresses muted frames, and executes emergency stop", async () => {
  const fakeProc = createFakeBridgeProcess();
  const states: RemoteVoiceControlState[] = [];
  const ctrl = createDesktopVoiceControl({
    platform: "darwin",
    userDataDir: "/tmp/mosen-rvk-test",
    voiceBridgePath: "/mock/mosen-voice-bridge",
    isLocked: () => false,
    execProbe: async () => ({
      stdout: JSON.stringify({
        type: "state",
        available: true,
        active: false,
        muted: false,
        assistantRunning: true,
        transportMode: "virtual_mic",
        virtualMicReady: true,
        virtualMicName: "Mosen Virtual Audio",
      }),
    }),
    spawnBridge: () => fakeProc,
  });

  const started = await ctrl.start("sess-1", "continuous", (s) => states.push(s));
  assert.equal(started.active, true);
  assert.equal(started.virtualMicName, "Mosen Virtual Audio");
  assert.deepEqual(fakeProc.writtenLines[0], { type: "start", muted: false });

  ctrl.pushAudio("sess-1", "AAAA", 16_000);
  ctrl.pushAudio("sess-other", "BBBB", 16_000);
  assert.equal(fakeProc.writtenLines.length, 2);
  assert.deepEqual(fakeProc.writtenLines[1], {
    type: "audio",
    pcmBase64: "AAAA",
    sampleRate: 16_000,
  });

  ctrl.setMuted("sess-1", true);
  ctrl.pushAudio("sess-1", "CCCC", 16_000);
  assert.equal(fakeProc.writtenLines.length, 3);
  assert.deepEqual(fakeProc.writtenLines[2], { type: "mute", muted: true });

  const stopped = await ctrl.stop("sess-1", { emergency: true });
  assert.equal(stopped.active, false);
  assert.deepEqual(fakeProc.writtenLines[3], { type: "stop", emergency: true });
  assert.equal(states.at(-1)?.active, false);
  ctrl.dispose();
});

test("controller runs zero-driver text_fallback and hot-upgrades to virtual_mic on 1-tap activation", async () => {
  const fakeProc = createFakeBridgeProcess();
  let installed = false;
  let installedPath = "";
  const ctrl = createDesktopVoiceControl({
    platform: "darwin",
    userDataDir: "/tmp/mosen-rvk-test",
    voiceBridgePath: "/mock/mosen-voice-bridge",
    bundledDriverPath: "/mock/virtual-audio/MosenAudio.driver",
    isLocked: () => false,
    reloadPollIntervalMs: 1,
    execProbe: async () => ({
      stdout: JSON.stringify(
        installed
          ? {
              type: "state",
              available: true,
              active: false,
              muted: false,
              assistantRunning: true,
              transportMode: "virtual_mic",
              virtualMicReady: true,
              virtualMicName: "Mosen Virtual Audio",
            }
          : {
              type: "state",
              available: true,
              active: false,
              muted: false,
              assistantRunning: true,
              transportMode: "text_fallback",
              virtualMicReady: false,
            },
      ),
    }),
    execInstallDriver: async (driverPath) => {
      installedPath = driverPath;
      installed = true;
      return { ok: true };
    },
    spawnBridge: () => fakeProc,
  });

  const started = await ctrl.start("sess-2", "continuous", () => undefined);
  assert.equal(started.available, true);
  assert.equal(started.transportMode, "text_fallback");
  assert.equal(started.canInstallVirtualMic, true);

  ctrl.sendText("sess-2", "  Open System Settings  ");
  assert.deepEqual(fakeProc.writtenLines[1], { type: "text", text: "Open System Settings" });

  const events: RemoteVoiceControlState[] = [];
  const upgraded = await ctrl.installVirtualMic("sess-2", (s) => events.push(s));
  assert.equal(installedPath, "/mock/virtual-audio/MosenAudio.driver");
  assert.equal(events[0]?.installingVirtualMic, true);
  assert.equal(upgraded.installingVirtualMic, false);
  assert.equal(upgraded.virtualMicReady, true);
  assert.equal(upgraded.canInstallVirtualMic, false);
  assert.equal(upgraded.transportMode, "virtual_mic");
  assert.deepEqual(fakeProc.writtenLines[2], { type: "start", muted: false });

  ctrl.dispose();
});

test("controller recovers calmly on cancelled admin prompt and supports crash-safe mic restore", async () => {
  const restoreArgs: string[][] = [];
  const ctrl = createDesktopVoiceControl({
    platform: "darwin",
    userDataDir: "/tmp/mosen-rvk-test",
    voiceBridgePath: "/mock/mosen-voice-bridge",
    bundledDriverPath: "/mock/virtual-audio/MosenAudio.driver",
    isLocked: () => false,
    execProbe: async (_bin, args) => {
      if (args.includes("--restore")) {
        restoreArgs.push(args);
        return { stdout: JSON.stringify({ type: "restored", restored: true }) };
      }
      return {
        stdout: JSON.stringify({
          type: "state",
          available: true,
          active: false,
          muted: false,
          assistantRunning: true,
          transportMode: "text_fallback",
          virtualMicReady: false,
        }),
      };
    },
    execInstallDriver: async () => ({ ok: false, cancelled: true }),
  });

  const cancelled = await ctrl.installVirtualMic("sess-3", () => undefined);
  assert.equal(cancelled.installingVirtualMic, false);
  assert.equal(cancelled.transportMode, "text_fallback");
  assert.equal(cancelled.message, undefined);

  await ctrl.restorePendingMic();
  assert.equal(restoreArgs.length, 1);
  assert.ok(restoreArgs[0]?.includes("--restore"));
  ctrl.dispose();
});

test("controller ignores stale bridge boot active=false during start and honors later stops", async () => {
  const fakeProc = createFakeBridgeProcess();
  const states: RemoteVoiceControlState[] = [];
  const ctrl = createDesktopVoiceControl({
    platform: "darwin",
    userDataDir: "/tmp/mosen-rvk-test",
    voiceBridgePath: "/mock/mosen-voice-bridge",
    isLocked: () => false,
    execProbe: async () => ({
      stdout: JSON.stringify({
        type: "state",
        available: true,
        active: false,
        muted: false,
        assistantRunning: true,
        transportMode: "virtual_mic",
        virtualMicReady: true,
        virtualMicName: "Mosen Virtual Audio",
      }),
    }),
    spawnBridge: () => fakeProc,
  });

  const started = await ctrl.start("sess-race", "continuous", (s) => states.push(s));
  assert.equal(started.active, true);
  assert.equal(states.length, 0);

  fakeProc.stdout.write(
    `${JSON.stringify({
      type: "state",
      available: true,
      active: false,
      muted: false,
      assistantRunning: true,
      transportMode: "virtual_mic",
      virtualMicReady: true,
    })}\n`,
  );
  await new Promise((resolve) => setTimeout(resolve, 10));
  assert.equal(states.length, 0);

  fakeProc.stdout.write(
    `${JSON.stringify({
      type: "state",
      available: true,
      active: true,
      muted: false,
      assistantRunning: true,
      transportMode: "virtual_mic",
      virtualMicReady: true,
    })}\n`,
  );
  await new Promise((resolve) => setTimeout(resolve, 10));
  assert.equal(states.at(-1)?.active, true);

  fakeProc.stdout.write(
    `${JSON.stringify({
      type: "state",
      available: true,
      active: false,
      muted: false,
      assistantRunning: false,
      transportMode: "virtual_mic",
      virtualMicReady: true,
    })}\n`,
  );
  await new Promise((resolve) => setTimeout(resolve, 10));
  assert.equal(states.at(-1)?.active, false);
  ctrl.dispose();
});
