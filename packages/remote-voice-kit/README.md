# `@mosen/remote-voice-kit`

> **零下载、免重启 · 手机/网页远程语音直控 Mac 桌面 AI 助手（ChatGPT Skydive / Codex 工作流）**
>
> **Zero-download, zero-reboot remote voice control kit for macOS AI desktop assistants (ChatGPT Skydive / Codex workflows).**

[![License: Apache-2.0](https://img.shields.io/badge/License-Apache--2.0-22C55E?style=flat-square)](../../LICENSE)

<p align="center">
  <img src="../../assets/remote-voice-preview.png" alt="Mosen Remote Voice Control Dual-Mode UI Preview" width="100%" />
</p>

## 为什么做这个包？

当你出门在外、手里只有手机或浏览器，却想直接开口指挥家里/公司 Mac 上的 **ChatGPT Skydive** 或 **Codex 桌面工作流**帮你操作屏幕时，传统方案有三个致命痛点：

1. **必须手动装第三方虚拟声卡 + 重启电脑**：要求用户去终端敲 `brew install` 或安装第三方驱动再重启 macOS，普通用户几乎 100% 流失。
2. **教室 / 办公室环境音泄露**：如果不隔离输入源，Skydive 会把 Mac 物理麦克风收到的环境音当成指令。
3. **本机 AI 动鼠标与远控抢权**：Skydive 在屏幕上替你移动光标、点击窗口时，传统远控软件会误判成「本机人类动了鼠标」并反复暂停远控、弹出提示条挤压画面。

`@mosen/remote-voice-kit` 以 **零第三方运行时依赖 + 88 KB 自研 CoreAudio 驱动 + 原生 Swift 音频/AX 桥接** 一站式解决以上所有问题：

- **双轨自适应架构（零驱动即开即用 + 一键免重启升级原声直通）**：
  - **Day-0 零驱动兜底（`text_fallback`）**：无需装任何驱动，通过 macOS `AXUIElement` 校验并自动切入 Skydive Typing 模式（`⌘D` 护栏，物理麦全程静音），手机/网页实时转写文本直发并自动还原剪贴板。
  - **内置自研 `MosenAudio.driver`（`virtual_mic`）**：仅 **88 KB** 的 `arm64 + x86_64` 通用 CoreAudio `AudioServerPlugIn`（纯 C11、无锁原子环形缓冲、`CanBeDefaultSystemDevice = 0` 不抢系统扬声器）。随桌面端打包，单次 macOS 管理员 / Touch ID 授权后约 **1 秒热重载 `coreaudiod`（免重启）**，甚至可在说话中途原地热切为 16 kHz 原声直通。
- **崩溃自愈 & 安全急停**：切换虚拟麦前原子落盘原始麦克风 UID；监听 `SIGINT` / `SIGTERM` / `stdin EOF` 与锁屏事件自动还原原麦克风；急停发送官方 `Esc × 2` 立即中止桌面助手。
- **提供商中立协议 + 可插拔助手适配器**：核心信令协议零厂商词，内置 `SKYDIVE_DESKTOP_ASSISTANT` 适配器，也可通过 `createCustomVoiceAssistantAdapter()` 接入任意 macOS 语音/Codex 桌面助手。

---

## 目录结构

```text
packages/remote-voice-kit/
├── native/
│   ├── virtual-audio/
│   │   ├── MosenAudio.c          # 88 KB 自研通用 CoreAudio AudioServerPlugIn 虚拟麦克风
│   │   └── Info.plist            # CFPlugInFactories + kAudioServerPlugInTypeUUID
│   └── voice-bridge/
│       └── main.swift            # CoreAudio HALOutput 推流 + 崩溃麦克风还原 + AX 输入注入 + Esc×2 急停
├── scripts/
│   ├── build-virtual-audio.mjs   # 编译 arm64 + x86_64 通用 MosenAudio.driver（-Wall -Wextra -Werror）
│   └── build-voice-bridge.mjs    # 编译 arm64 + x86_64 通用 mosen-voice-bridge
└── src/
    ├── protocol.ts               # 零依赖端云双向信令契约与严格边界校验器
    ├── adapters.ts               # Skydive 默认适配器与自定义桌面助手适配器工厂
    ├── controller.ts             # 双轨桌面端编排器（含一键免重启驱动激活与热升级）
    └── remote-voice-kit.test.ts  # 离线确定性单元测试（node:test）
```

---

## 快速开始

### 1. 编译 TypeScript & 跑全量离线单测（Linux / macOS / Windows）

```bash
pnpm --filter @mosen/remote-voice-kit build
node --test packages/remote-voice-kit/dist/remote-voice-kit.test.js
```

### 2. 在 macOS 上编译通用原生组件（`arm64 + x86_64`）

```bash
pnpm --filter @mosen/remote-voice-kit run build:native
# 产物位置：
# - packages/remote-voice-kit/build/virtual-audio/MosenAudio.driver
# - packages/remote-voice-kit/build/voice-bridge/mosen-voice-bridge
```

探测本机环境（只读，不修改系统音频设备）：

```bash
packages/remote-voice-kit/build/voice-bridge/mosen-voice-bridge \
  --probe \
  --app-path /Applications/ChatGPT.app/Contents/Resources/Skydive.app \
  --bundle-id com.openai.sky.dive
```

### 3. 接入你自己的 Electron / Node 远控宿主

```ts
import path from "node:path";
import {
  createDesktopVoiceControl,
  parseRemoteVoiceClientSignal,
  SKYDIVE_DESKTOP_ASSISTANT,
} from "@mosen/remote-voice-kit";

const voice = createDesktopVoiceControl({
  platform: process.platform,
  userDataDir: "/path/to/app-user-data",
  voiceBridgePath: path.join(resourcesDir, "voice-bridge", "mosen-voice-bridge"),
  bundledDriverPath: path.join(resourcesDir, "virtual-audio", "MosenAudio.driver"),
  assistant: SKYDIVE_DESKTOP_ASSISTANT,
  isLocked: () => false,
});

// 应用启动时检查上次是否异常退出，若有遗留则自动恢复原麦克风
await voice.restorePendingMic();

// 在你的 WebSocket / WebRTC 信令处理器中分发客户端指令
export async function onClientSignal(
  sessionId: string,
  raw: unknown,
  sendState: (msg: unknown) => void,
) {
  const signal = parseRemoteVoiceClientSignal(raw);
  if (!signal) return;

  switch (signal.type) {
    case "voiceControlProbe":
      sendState({ type: "voiceControlState", state: await voice.probe({ force: true }) });
      break;
    case "voiceControlStart":
      await voice.start(sessionId, signal.mode ?? "continuous", (state) =>
        sendState({ type: "voiceControlState", state }),
      );
      break;
    case "voiceControlAudio":
      voice.pushAudio(sessionId, signal.pcmBase64, signal.sampleRate);
      break;
    case "voiceControlText":
      voice.sendText(sessionId, signal.text);
      break;
    case "voiceControlMute":
      voice.setMuted(sessionId, signal.muted);
      break;
    case "voiceControlInstallDriver":
      void voice.installVirtualMic(sessionId, (state) =>
        sendState({ type: "voiceControlState", state }),
      );
      break;
    case "voiceControlStop":
      await voice.stop(sessionId, { emergency: signal.emergency });
      break;
  }
}
```

详细架构、CoreAudio 驱动设计与安全模型请参阅 [docs/remote-voice-control.md](../../docs/remote-voice-control.md)。
