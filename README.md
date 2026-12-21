<div align="center">

<a href="https://basion.wang/mosen/">
  <img src="./assets/hero-zh.png" alt="Mosen — 真正为你干活的跨端 AI 伙伴" width="100%" />
</a>

<br />

<p>
  <a href="https://github.com/basionwang-bot/mosen/releases/latest">
    <img src="https://img.shields.io/github/v/release/basionwang-bot/mosen?label=Latest%20Release&color=0F62FE&style=flat-square&logo=github" alt="Latest Release" />
  </a>
  <a href="https://github.com/basionwang-bot/mosen/releases">
    <img src="https://img.shields.io/github/downloads/basionwang-bot/mosen/total?label=Downloads&color=0AA8D8&style=flat-square" alt="Downloads" />
  </a>
  <a href="https://github.com/basionwang-bot/mosen/stargazers">
    <img src="https://img.shields.io/github/stars/basionwang-bot/mosen?label=Stars&color=F59E0B&style=flat-square" alt="GitHub Stars" />
  </a>
  <a href="https://apps.apple.com/us/app/mosen/id6795076829">
    <img src="https://img.shields.io/badge/iOS-美区%20App%20Store-111111?style=flat-square&logo=apple&logoColor=white" alt="iOS App Store (US)" />
  </a>
  <a href="./LICENSE">
    <img src="https://img.shields.io/badge/Open--Core%20Frameworks-Apache--2.0-22C55E?style=flat-square" alt="Apache 2.0" />
  </a>
</p>

🇨🇳 **简体中文** · 🇺🇸 [English](./README.en.md)

### [下载全平台安装包（GitHub Releases）](https://github.com/basionwang-bot/mosen/releases/latest) · [国内高速下载（上海 COS）](https://basion.wang/mosen/download/) · [iOS 美区 App Store](https://apps.apple.com/us/app/mosen/id6795076829) · [Mosen Harness & CLI ↗](https://github.com/basionwang-bot/mosen-harness) · [打开 Web 工作台](https://app.hermespet.cc)

<sub>覆盖 macOS / Windows / Linux / iOS / Android + 独立安卓电话终端 · 如果 Mosen 对你有启发，欢迎点右上角 ⭐ <b>Star</b> 支持我们！</sub>

</div>

---

## AI 伙伴不该只活在一次性的聊天窗口里

[**Mosen**](https://basion.wang/mosen/) 是横跨 **Web**、**桌面端（macOS / Windows / Linux）**、**原生移动端（iOS / Android）** 与 **硬件/电话终端** 的持久化 AI 伙伴工作系统。

每一位 Mosen 伙伴都拥有连续统一的身份、一台真实可持续工作的电脑、人类随时可审阅编辑的 Markdown 长期记忆、定时例行任务（Routines）以及严格可控的三级审批边界（`Ask` · `Auto` · `Never`）：

- **双引擎算力 · 本机 CLI 零差价直连**：配对你的个人电脑，直接在本地代码仓库中无差价调度已登录的 **Claude Code**、**OpenAI Codex**、**Antigravity**、**Gemini CLI**、**OpenCode** 与 **Kimi Code**；合上笔记本外出时，无缝交棒至 **24/7 独立隔离云端电脑沙箱**继续执行。
- **五大终端 + 真实电话接力**：在桌面端发起任务，通勤路上用 iPhone 接听伙伴打来的 **CallKit 原生语音来电**，随时一键接管伙伴电脑屏幕，甚至用一台闲置安卓机插卡跑 **Mosen Phone**，让 AI 经你批准后替你拨打和接听真实运营商电话。
- **超越聊天框的结构化交付**：伙伴直接产出可分享/导出 PDF 的 **Pages**、每日自动巡检更新的 **Follow Cards**、任务看板与多人多伙伴同屏协同的 **组织作战室（Org Rooms）**。
- **核心框架半开源（Open-Core · Apache-2.0）**：把最硬核的**远控语音直通套件（ChatGPT Skydive / Codex + 88 KB 自研免重启 CoreAudio 虚拟麦）**、**安卓免 Root 电话终端**、**提供商中立沙箱框架与安全守卫**、**跨端 60fps 灵动表情引擎**、**端侧节点安全桥接 SDK** 与 **ESP32/树莓派硬件固件** 全部开源在本仓库，既可逐行审计安全边界，也可直接拆出来用到你自己的 Agent 项目里。

---

## 全平台客户端下载（国内高速 + GitHub Releases 双通道）

> 国内网络推荐优先点击 **国内高速直链（上海 COS）**，海外用户或需要 SHA-256 校验可直接从 **GitHub Releases** 获取。桌面端内置自动更新与线上实时同步。

| 平台客户端               | 版本与架构特性                                                                                                 | 国内高速直链（上海 COS）                                                                     | GitHub Releases                                                                           |
| :----------------------- | :------------------------------------------------------------------------------------------------------------- | :------------------------------------------------------------------------------------------- | :---------------------------------------------------------------------------------------- |
| **macOS 桌面端**         | `v0.10.6` · Apple Silicon & Intel 通用包 · 60fps 硬件级远程控电脑、窗口级直连与免费本机 CLI 桥接               | [**高速下载 `.dmg` ↗**](https://app.hermespet.cc/api/v1/releases/Mosen-0.10.6-universal.dmg) | [**GitHub `.dmg` ↗**](https://github.com/basionwang-bot/mosen/releases/latest)            |
| **Windows 桌面端**       | `v0.10.8` · `x64` 安装程序 · 混合本地秒启、自适应 H.264 硬件远控与物理鼠标自动让权                             | [**高速下载 `.exe` ↗**](https://app.hermespet.cc/api/v1/releases/Mosen-Setup-0.10.8.exe)     | [**GitHub `.exe` ↗**](https://github.com/basionwang-bot/mosen/releases/latest)            |
| **Linux 桌面端**         | `v0.10.6` · `x64 AppImage` + Ed25519 签名（`.sig`）· 免费本机桥接与远程桌面中继                                | [**高速下载 `.AppImage` ↗**](https://app.hermespet.cc/api/v1/releases/Mosen-0.10.6.AppImage) | [**GitHub `.AppImage` ↗**](https://github.com/basionwang-bot/mosen/releases/latest)       |
| **iOS（iPhone / iPad）** | `App Store 正式版` · 原生 Liquid Glass · 60fps 硬件远控电脑 · **CallKit** 语音来电 · 灵动岛                    | [**美区 App Store 下载 ↗**](https://apps.apple.com/us/app/mosen/id6795076829)                | [**App Store (US) ↗**](https://apps.apple.com/us/app/mosen/id6795076829)                  |
| **Android 主客户端**     | `v1.1.7` · 原生客户端 · 60fps 伙伴头像动画 · 默认流式输出 · 60fps 远控电脑 · 全屏语音通话                      | [**高速下载 `mosen.apk` ↗**](https://app.hermespet.cc/api/v1/releases/mosen.apk)             | [**GitHub `mosen.apk` ↗**](https://github.com/basionwang-bot/mosen/releases/latest)       |
| **Android 电话终端**     | `v0.4.1` · 备用机插卡专用 · 免电脑机内引导 · 双引擎控机（后台虚拟屏 + 无障碍主屏）与纯数字通话（**本仓开源**） | [**高速下载 `mosen-phone.apk` ↗**](https://app.hermespet.cc/api/v1/releases/mosen-phone.apk) | [**GitHub `mosen-phone.apk` ↗**](https://github.com/basionwang-bot/mosen/releases/latest) |
| **Web 网页工作台**       | 免安装浏览器直连，与桌面和手机端毫秒级同步                                                                     | [**打开 app.hermespet.cc ↗**](https://app.hermespet.cc)                                      | [**官网与文档 ↗**](https://basion.wang/mosen/)                                            |

---

## 本仓库开源边界与核心框架导览（Open-Core）

我们坚持**透明坦诚的半开源策略**：核心工程骨架、端侧安全边界、跨端视觉引擎、沙箱中立抽象与独立电话/硬件终端全部以 **`Apache-2.0`** 开源在本仓；云端多租户编排、商业计费与完整主客户端工程留在闭源仓库，通过官方托管服务与成品安装包提供开箱即用体验。

<p align="center">
  <img src="./assets/architecture-diy.svg" alt="Mosen 云端大脑与开源端侧生态架构图" width="100%" />
</p>

### 已开源的 6 大核心框架 + 硬件与技能生态

| 路径 / 仓库                                                 | 模块名                        | 技术亮点（可直接复用或二开）                                                                                                                                                                                                                                                                                        | 协议                      |
| :---------------------------------------------------------- | :---------------------------- | :------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | :------------------------ |
| [**`basionwang-bot/mosen-harness` ↗**](https://github.com/basionwang-bot/mosen-harness) | **`@mosen/harness` & `@mosen/cli`** | **Mosen 下一代洁净室 Agent Harness v2 与极简刊物风终端编程工具（`mosen`）**：流式工具抢跑、懒加载安全参数纠偏、瞬态微重试、鬼打墙熔断与 KV 缓存友好上下文外置；同模型国际三赛道实测 `15/15 (100%)` Pass@1，中位数几何均值快于 Claude Code `12.8%`、快于 Codex CLI `29.4%`，对 `pi-agent-core` 零依赖 | `Apache-2.0`              |
| [`packages/remote-voice-kit`](./packages/remote-voice-kit/) | **`@mosen/remote-voice-kit`** | **远程语音直控 Mac 桌面 AI 助手（ChatGPT Skydive / Codex 工作流）**：内置 88 KB 自研通用 CoreAudio `AudioServerPlugIn` 虚拟麦克风（`MosenAudio.driver`，免下载、免重启一键热激活，不抢系统扬声器）+ 原生 Swift 推流/AX 桥接（零驱动 Typing 兜底防环境音、`Esc × 2` 急停、崩溃自动还原原麦）+ 零依赖双轨协议与编排器 | `Apache-2.0`              |
| [`apps/android-phone`](./apps/android-phone/)               | **Mosen Phone 安卓电话终端**  | 完整原生 Kotlin / Jetpack Compose 项目：免 Root UID 2000 助手（`MosenHelperMain` + `ShellCallAudio`）实现 `DIRECT`/`REDIRECT` 纯数字静音通话音频注入、180 Hz 高通 + 自适应噪声门限滤波、全双工防误触打断（`call.interrupt`）、原生 `InCallService`、6 位配对码与可选桌面启动器模式                                  | `Apache-2.0`              |
| [`packages/sandbox-kit`](./packages/sandbox-kit/)           | **`@mosen/sandbox-kit`**      | 提供商中立的 `SandboxProvider` 统一接口、硬安全守卫（拦截 AWS/GCP/阿里云/腾讯云元数据探测、容器 Socket、`/proc/1` 内核敏感路径及 `nsenter`/`unshare`/`mount` 等逃逸原语）、离线 `InMemorySandboxProvider` 与可复用 `runSandboxConformanceSuite()` 一致性测试套件                                                    | `Apache-2.0`              |
| [`packages/boopface`](./packages/boopface/)                 | **`@mosen/boopface`**         | 零依赖 60fps 跨端灵动表情与几何引擎：19 种实时 Agent 状态（含 6 段随机 `thinking` 场景、语音、响铃、审批与彩蛋戳一戳）+ 16 种伙伴轮廓 + 高对比度 SVG 渲染工具，通用于 Web / React Native / Android Compose / ESP32                                                                                                  | `Apache-2.0` + MIT Notice |
| [`packages/node-sdk`](./packages/node-sdk/)                 | **`@mosen/node-sdk`**         | 纯出站 `wss://` 端侧节点桥接与 CLI（`mosen-node`）：自动发现 6 款本地编程 CLI（`claude`/`codex`/`agy`/`gemini`/`opencode`/`kimi`）、防符号链接逃逸的私钥目录隔离（封锁 `~/.ssh`/`~/.aws`/`~/.gnupg`）、集成沙箱安全守卫与 `defineToolHook()` 自定义工具钩子                                                         | `Apache-2.0`              |
| [`packages/protocol`](./packages/protocol/)                 | **`@mosen/protocol`**         | 零第三方依赖的端云通信帧协议、字节上限与 HTTPS/回环安全源校验器                                                                                                                                                                                                                                                     | `Apache-2.0`              |
| [`packages/plugin-kit`](./packages/plugin-kit/)             | **`@mosen/plugin-kit`**       | 兼容 **Agent Plugins 1.1.0** 的 `SKILL.md` 与远程 HTTPS MCP 插件脚手架及安全校验 CLI                                                                                                                                                                                                                                | `Apache-2.0`              |
| [`gadgets/`](./gadgets/)                                    | **ESP32 拍拍键 & 树莓派节点** | 约 ¥59 成本的 ESP32-S3 钴蓝桌面审批拍拍键（PlatformIO C++ 固件）+ 树莓派/NAS 24h 非 root 加固 Home Assistant 节点                                                                                                                                                                                                   | `Apache-2.0`              |
| [`skills/`](./skills/)                                      | **官方起步技能与 MCP 模板**   | 可一键导入的 `SKILL.md` 技能与远程 MCP 服务端模板                                                                                                                                                                                                                                                                   | `Apache-2.0`              |

> **闭源托管部分**：云端多租户编排（API / Worker / Postgres RLS）、商业订阅与计费系统、以及 Web / Desktop / iOS / Android 主客户端完整工程。

---

## 核心产品界面一览

<p align="center">
  <a href="https://basion.wang/mosen/">
    <img src="./assets/light-shell-chat.webp" alt="Mosen 伙伴工作台 — 本机 CLI 零差价校验与内联安全审批" width="100%" />
  </a>
  <br />
  <sub><strong>伙伴主工作台 · 本机 CLI 零差价直连与内联审批卡片</strong> —— 单一连续线程、本机执行回执与一键拍板放行。</sub>
</p>

<table>
  <tr>
    <td width="50%" valign="top">
      <a href="https://basion.wang/mosen/">
        <img src="./assets/light-following.webp" alt="Mosen 自动刷新关注卡片" width="100%" />
      </a>
      <p align="center"><strong>关注卡片（Follow Cards）</strong><br /><sub>每日自动巡检工程动态、指标与关键里程碑</sub></p>
    </td>
    <td width="50%" valign="top">
      <a href="https://basion.wang/mosen/">
        <img src="./assets/light-org-rooms.webp" alt="Mosen 组织协作作战室" width="100%" />
      </a>
      <p align="center"><strong>组织协作室（Org Rooms）</strong><br /><sub>人类成员与多位专职 AI 伙伴同屏协作与精准点名</sub></p>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="https://basion.wang/mosen/">
        <img src="./assets/light-org-tasks.webp" alt="Mosen 结构化任务回执与验收" width="100%" />
      </a>
      <p align="center"><strong>结构化任务回执与验收</strong><br /><sub>完整留存工具执行证据，支持一键验收确认</sub></p>
    </td>
    <td width="50%" valign="top">
      <a href="https://basion.wang/mosen/">
        <img src="./assets/light-market.webp" alt="Mosen 伙伴市场" width="100%" />
      </a>
      <p align="center"><strong>伙伴市场与模板</strong><br /><sub>一键录用预置技能与例行巡检的专职伙伴</sub></p>
    </td>
  </tr>
</table>

---

## 3 分钟开发者快速上手

所有 TypeScript 核心包均为 **零第三方运行时依赖**（Node.js `>= 22` + `pnpm`）：

```bash
git clone https://github.com/basionwang-bot/mosen.git
cd mosen
pnpm install
pnpm test
```

### 1. 用 `@mosen/sandbox-kit` 拦截逃逸命令 & 跑离线一致性测试

```ts
import {
  InMemorySandboxProvider,
  runSandboxConformanceSuite,
  sandboxSecurityGuardRefusal,
} from "@mosen/sandbox-kit";

// 拦截云元数据 SSRF、容器 Socket 与逃逸原语
sandboxSecurityGuardRefusal("curl http://169.254.169.254/latest/meta-data/"); // "cloud_metadata"
sandboxSecurityGuardRefusal("nsenter -t 1 -m -u -i -n -p sh"); // "escape_primitive"

// 验证你自己的 Docker / Incus / K8s / E2B 沙箱适配器
await runSandboxConformanceSuite(new InMemorySandboxProvider());
```

### 2. 用 `@mosen/boopface` 在任意平台驱动 60fps 灵动表情

```ts
import { boopFaceNotificationSource, MOSEN_PALETTE, sampleFace } from "@mosen/boopface";

const frame = sampleFace("thinking", performance.now(), false, null, {
  thinkingScene: "magnify",
});
const iconSvg = boopFaceNotificationSource(MOSEN_PALETTE.cobalt, "squircle");
```

### 3. 用 `@mosen/node-sdk` 20 行把树莓派 / Mac / NAS 变成自定义工具节点

```ts
import { defineToolHook, HookRegistry, MosenNodeClient } from "@mosen/node-sdk";

const hooks = new HookRegistry().register(
  defineToolHook({
    name: "studio-light",
    description: "控制工作室局域网智能台灯。",
    async handler(input) {
      return { lamp: input.state ?? "on" };
    },
  }),
);

new MosenNodeClient({
  serverUrl: "https://app.hermespet.cc",
  token: process.env.MOSEN_DEVICE_TOKEN!,
  workspaceRoot: "/Users/you/mosen-node-workspace",
  hooks,
}).start();
```

### 4. 从源码编译 `Mosen Phone` 安卓电话终端

```bash
cd apps/android-phone
./gradlew :app:assembleDebug
```

### 5. 用 `@mosen/remote-voice-kit` 远程语音直控 Mac 上的 Skydive / Codex 桌面助手

```bash
# macOS 一键编译 88 KB 通用 CoreAudio 虚拟麦驱动与 Swift 桥接（arm64 + x86_64）
pnpm --filter @mosen/remote-voice-kit run build:native
```

```ts
import { createDesktopVoiceControl, SKYDIVE_DESKTOP_ASSISTANT } from "@mosen/remote-voice-kit";

const voice = createDesktopVoiceControl({
  platform: process.platform,
  userDataDir: "/tmp/mosen-voice",
  voiceBridgePath: "./packages/remote-voice-kit/build/voice-bridge/mosen-voice-bridge",
  bundledDriverPath: "./packages/remote-voice-kit/build/virtual-audio/MosenAudio.driver",
  assistant: SKYDIVE_DESKTOP_ASSISTANT,
  isLocked: () => false,
});

await voice.restorePendingMic();
const state = await voice.probe({ force: true }); // virtual_mic 或零驱动 text_fallback 即开即用
```

### 6. 用 `mosen-harness` 启动极速终端编码 Agent 与自研 Harness v2

> 独立仓库：[github.com/basionwang-bot/mosen-harness ↗](https://github.com/basionwang-bot/mosen-harness)（含深浅双主题 Monolith Editorial 终端界面、国际三赛道可复现评测脚本与 `@mosen/harness` TypeScript SDK）

```bash
git clone https://github.com/basionwang-bot/mosen-harness.git
cd mosen-harness
pnpm install && pnpm build && pnpm test && pnpm bench
node packages/cli/bin/mosen.mjs
```

更多深入文档：

- [**Mosen Harness v2 & Mosen Code CLI 独立开源仓库 ↗**](https://github.com/basionwang-bot/mosen-harness)
- [远控语音直通 × ChatGPT Skydive / Codex 架构白皮书](./docs/remote-voice-control.md)
- [`@mosen/remote-voice-kit` 编译与接入指南](./packages/remote-voice-kit/README.md)
- [Mosen Phone 免 Root 安卓电话终端架构与编译指南](./apps/android-phone/README.md)
- [本机安全边界与人类主权白皮书](./docs/security-model.md)
- [DIY 节点与本地 CLI 桥接指南](./docs/diy-node-guide.md)
- [ESP32 桌面拍拍键与树莓派节点硬件指南](./gadgets/README.md)
- [Agent Plugins 1.1.0 技能与远程 MCP 规范](./docs/plugin-spec.md)

---

## 社区、反馈与开源协议

- **喜欢这个项目？** 请点击页面右上角的 ⭐ **Star**，让更多开发者看到这套跨端 AI 伙伴与端侧开源生态！
- **官方网站与下载中心**：[basion.wang/mosen](https://basion.wang/mosen/) · [下载页](https://basion.wang/mosen/download/)
- **问题反馈与 DIY 作品展示**：[提交 Issue / DIY Showcase ↗](https://github.com/basionwang-bot/mosen/issues)
- **安全漏洞私密上报**：请发送邮件至 **basionwang@gmail.com**（详见 [SECURITY.md](./SECURITY.md)）。
- **作者**：王百琛（Basion Wang） · [basion.wang](https://basion.wang/) · [@Basionwang](https://x.com/Basionwang)

本仓库所有开源代码、协议、引擎与硬件固件均基于 **[Apache License 2.0](./LICENSE)** 协议发布，第三方致谢见 [NOTICE.md](./NOTICE.md)。
