<div align="center">

<a href="https://basion.wang/mosen/">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="./assets/hero-zh-dark.webp" />
    <source media="(prefers-color-scheme: light)" srcset="./assets/hero-zh-light.webp" />
    <img src="./assets/hero-zh-light.webp" alt="Mosen — 一套真正帮你交付成品的跨端 AI 伙伴操作系统" width="100%" />
  </picture>
</a>

<br /><br />

<p>
  <a href="https://github.com/basionwang-bot/mosen/releases/latest">
    <img src="https://img.shields.io/github/v/release/basionwang-bot/mosen?label=Latest%20Release&color=0F52D6&style=flat-square&logo=github" alt="Latest Release" />
  </a>
  <a href="https://github.com/basionwang-bot/mosen/releases">
    <img src="https://img.shields.io/github/downloads/basionwang-bot/mosen/total?label=Downloads&color=0AA8D8&style=flat-square" alt="Downloads" />
  </a>
  <a href="https://github.com/basionwang-bot/mosen/stargazers">
    <img src="https://img.shields.io/github/stars/basionwang-bot/mosen?label=Stars&color=F59E0B&style=flat-square&logo=github" alt="GitHub Stars" />
  </a>
  <a href="https://apps.apple.com/us/app/mosen/id6795076829">
    <img src="https://img.shields.io/badge/iOS-App%20Store%20(US)-141413?style=flat-square&logo=apple&logoColor=white" alt="iOS App Store" />
  </a>
  <a href="https://basion.wang/mosen/docs/">
    <img src="https://img.shields.io/badge/Handbook-54%20%E7%AF%87%E5%AE%9E%E6%99%AF%E6%89%8B%E5%86%8C-0F52D6?style=flat-square" alt="Official Handbook" />
  </a>
  <a href="./LICENSE">
    <img src="https://img.shields.io/badge/Open--Core-Apache--2.0-22C55E?style=flat-square" alt="Apache 2.0" />
  </a>
</p>

🇨🇳 **简体中文** · 🇺🇸 [English](./README.en.md)

<p>
  <strong>
    <a href="https://basion.wang/mosen/docs/">实景使用手册</a>
    &nbsp;·&nbsp;
    <a href="#-全平台客户端下载国内高速--github-releases">全平台下载</a>
    &nbsp;·&nbsp;
    <a href="#-核心产品实景一览">核心实景</a>
    &nbsp;·&nbsp;
    <a href="#-开源边界与核心框架open-core">开源框架</a>
    &nbsp;·&nbsp;
    <a href="https://github.com/basionwang-bot/mosen-harness">Mosen Harness ↗</a>
    &nbsp;·&nbsp;
    <a href="https://app.hermespet.cc">打开工作台 ↗</a>
  </strong>
</p>

<sub>Web · macOS · Windows · Linux · iOS · Android · Mosen Phone 安卓副机 · ESP32 硬件 — 如果 Mosen 对你有启发，欢迎点右上角 ⭐ <b>Star</b> 支持我们！</sub>

</div>

---

## AI 伙伴不该只活在一次性的聊天窗口里

[**Mosen**](https://basion.wang/mosen/) 是一套横跨 **Web**、**桌面端（macOS / Windows / Linux）**、**原生移动端（iOS / Android）** 与 **闲置安卓电话副机 / 硬件节点** 的持久化 AI 伙伴操作系统。

每一位 Mosen 伙伴都拥有连续身份、一台真实可持续工作的电脑（你的本机或 24/7 云电脑）、人类随时可审阅编辑的 Markdown 长期记忆、定时例行巡检（Routines）与严格可控的三级审批边界（`Ask` · `Auto` · `Never`）——**它不止陪你聊，而是直接把可编辑 PPT、带 HTTPS 的 3D 网站、已测代码 PR、带修订痕迹的 Word 合同与真实电话摘要交到你手里。**

> [!TIP]
> **双轨自由起步，无需邀请码**：
> - **永久免费本机 CLI 轨道**：免费配对最多 2 台个人电脑（macOS / Windows / Linux），自动发现并零差价直调本机已装的 **6 款编程 CLI**（`Claude Code` · `OpenAI Codex` · `Antigravity` · `Gemini CLI` · `OpenCode` · `Kimi Code`），并免费附赠多伙伴群聊与手机端 **60fps 硬件级远程控电脑**。
> - **统一综合额度池（云端全开）**：一个进度条通吃 39+ 旗舰推理模型、实时语音、生图视频与 2 核 4G 云电脑，同时解锁账号专属 `@mail.mosen.space` 邮箱、一键上线 `*.mosen.site`、5 人家庭共享组与 20 GB 跨端共享工作盘。

---

## ✨ 核心产品实景一览

<p align="center">
  <a href="https://basion.wang/mosen/docs/">
    <img src="./assets/showcase/ui-chat-workspace.webp" alt="Mosen 全端主工作台 — 折叠侧栏、并行对话、一句话发站与邮箱巡检" width="100%" />
  </a>
  <br />
  <sub><strong>全端主工作台 · 前后端分离并行对话</strong> — 折叠侧栏贯通对话、Mosen Code、网站、共享盘与伙伴直聘；边聊边派活，后台生成 PPT 与建站永不阻塞当前对话。</sub>
</p>

<table>
  <tr>
    <td width="50%" valign="top">
      <a href="https://basion.wang/mosen/docs/mosen-code/">
        <img src="./assets/showcase/ui-code-workspace.webp" alt="Mosen Code 多引擎本机编程工作区" width="100%" />
      </a>
      <p>
        <strong>Mosen Code · 多引擎编程与 60fps 远控</strong><br />
        <sub>自动发现 6 款本机 CLI 零差价直调，支持 <b>WorkChain 三引擎无损接力</b>、<b>Session Steward 伙伴搭把手</b>、运行中单源排队条与手机端 60fps 硬件级直连电脑窗口。</sub>
      </p>
    </td>
    <td width="50%" valign="top">
      <a href="https://basion.wang/mosen/docs/slides-and-playbooks/">
        <img src="./assets/showcase/ui-bot-market-ppt.webp" alt="Bot 直聘 2.0 与 12 套原创中文母版 PPT 画廊" width="100%" />
      </a>
      <p>
        <strong>Bot 直聘 2.0 · 12 套原创中文母版真 PPT</strong><br />
        <sub>看真实成品一键雇佣专职伙伴；<code>/Slides</code> 输出 PowerPoint 双击可改数据的原生 <code>.pptx</code>，配套 <code>/DataReview</code>、<code>/Research</code> 与 Word Track Changes 合同红线批注。</sub>
      </p>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="https://basion.wang/mosen/docs/mosen-sites/">
        <img src="./assets/showcase/demo-lighting-koi.webp" alt="Mosen Sites 实景：WebGL2 深海秘境 3D 光影展厅" width="100%" />
      </a>
      <p>
        <strong>Mosen Sites · 一句话上线带 HTTPS 的 3D 网站</strong><br />
        <sub>免买服务器与配 SSL；内置 <b>56 套零外链可实玩样板</b> 与 8 座 WebGL2/2D-GI 光影世界，点一下上线专属 <code>*.mosen.site</code> 或 Pro 自定义域名。</sub>
      </p>
    </td>
    <td width="50%" valign="top">
      <a href="https://basion.wang/mosen/docs/mosen-sites/">
        <img src="./assets/showcase/ui-sites-manage.webp" alt="Mosen Sites V2 五标签管理台与 14 天趋势图" width="100%" />
      </a>
      <p>
        <strong>Sites V2 五标签管理台 · 14 天 UV 与托管表单</strong><br />
        <sub>自带 14 天浏览与去重 UV 趋势曲线、密码保护、SEO 分享预览与零后端托管表单 <code>/_mosen/form</code>，访客提交即收提醒。</sub>
      </p>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="https://basion.wang/mosen/docs/mosen-phone/">
        <img src="./assets/showcase/ui-phone-settings.webp" alt="Mosen Phone 电话代接与消息四级分流设置" width="100%" />
      </a>
      <p>
        <strong>Mosen Phone AI 副机 · 电话 + 消息四级分流</strong><br />
        <sub>旧安卓机插卡秒变 24h AI 副机（<b>本仓完整开源</b>）：自动代接陌生/快递来电与直拨外呼，1.5 秒紧急通道与消息四级分流过滤 92% 噪音。</sub>
      </p>
    </td>
    <td width="50%" valign="top">
      <a href="https://basion.wang/mosen/docs/mosen-phone/">
        <img src="./assets/showcase/studio-phone-errands.webp" alt="Mosen Phone 免 Root 视觉操机：微信、外卖与 12306" width="100%" />
      </a>
      <p>
        <strong>免 Root 视觉操机 · 微信 / 外卖 / 12306 跑腿</strong><br />
        <sub>后台虚拟屏 + 零弹窗中文输入桥接管日常 App 跑腿，遇到发圈、付款与验证码自动弹窗交回本人审批或 60fps 接管。</sub>
      </p>
    </td>
  </tr>
</table>

<table>
  <tr>
    <td width="33.3%" valign="top">
      <a href="https://basion.wang/mosen/docs/mosen-email/">
        <img src="./assets/showcase/ui-mosen-email.webp" alt="账号统一永久 Mosen 邮箱与 +tag 自动分流" width="100%" />
      </a>
      <p>
        <strong>账号统一永久 Mosen 邮箱</strong><br />
        <sub>30 秒领取 <code>&lt;name&gt;@mail.mosen.space</code>，用 <code>+finance</code> / <code>+trips</code> / <code>+leads</code> 自动分流来信，发信前强制 SHA-256 附件防篡改审批。</sub>
      </p>
    </td>
    <td width="33.3%" valign="top">
      <a href="https://basion.wang/mosen/docs/family-sharing-and-drive/">
        <img src="./assets/showcase/ui-sharing-group.webp" alt="家庭与团队 5 人共享组" width="100%" />
      </a>
      <p>
        <strong>家庭与团队 5 人共享组</strong><br />
        <sub>1 人订阅最多 5 席位共享算力，成员私密空间、聊天与邮箱完全物理隔离，支持单独设置每位成员的月度 USD 预算上限。</sub>
      </p>
    </td>
    <td width="33.3%" valign="top">
      <a href="https://basion.wang/mosen/docs/family-sharing-and-drive/">
        <img src="./assets/showcase/ui-shared-drive.webp" alt="20 GB 跨端共享工作盘" width="100%" />
      </a>
      <p>
        <strong>20 GB 跨端共享工作盘</strong><br />
        <sub>打通 Mac、Windows 与手机端，4K 素材、PSD 源文件与原生 PPTX 一键同步给所有已连接电脑与云端伙伴直接调用。</sub>
      </p>
    </td>
  </tr>
</table>

---

## 📖 官方实景产品使用手册（54 篇完整中文指南）

我们在官网上线了全新[**实景产品使用手册 ↗**](https://basion.wang/mosen/docs/)，内置**可拖拽试玩的 3D 光影网站**、**6 页真 `.pptx` 翻页与原件下载**、**可一键复制的实战 Prompt** 与 `⌘K` 全文检索：

| 核心篇章 | 涵盖内容 | 直达阅读 |
| :--- | :--- | :---: |
| **5 分钟极速上手** | 免费本机 CLI vs 统一综合额度池双轨起步、按角色模型路由、多账号工作/生活秒切 | [阅读 ↗](https://basion.wang/mosen/docs/getting-started/) |
| **Bot 直聘 2.0 与 12 套母版 PPT** | 看样稿雇伙伴、12 套原创中文视觉母版选型、`/Slides` 真可编辑 `.pptx`、合同红线与路书 | [阅读 ↗](https://basion.wang/mosen/docs/slides-and-playbooks/) |
| **Mosen Sites 一键发站与光影世界** | 一句话生成 3D/2D 交互网站、56 套样板、Pro 自定义域名 CNAME、14 天 UV 与托管表单 | [阅读 ↗](https://basion.wang/mosen/docs/mosen-sites/) |
| **Mosen Code 多引擎编程工作区** | 6 款本机 CLI 零差价调度、WorkChain 三引擎接力、Session Steward、排队条与跨机切换 | [阅读 ↗](https://basion.wang/mosen/docs/mosen-code/) |
| **60fps 远程控电脑与 2C4G 云电脑** | macOS/Windows 窗口级 60fps 竖屏直连、物理鼠标自动让权、云电脑合盖离线 24/7 执行 | [阅读 ↗](https://basion.wang/mosen/docs/remote-computer/) |
| **Mosen Phone AI 专属副机** | 旧安卓机 3 分钟变 AI 副机、电话自动代接与外呼、消息四级分流主动汇报、免 Root 操机 | [阅读 ↗](https://basion.wang/mosen/docs/mosen-phone/) |
| **账号统一永久 Mosen 邮箱** | 开通 `<name>@mail.mosen.space`、`+tag` 子地址与例行任务联动、SHA-256 草稿发信审批 | [阅读 ↗](https://basion.wang/mosen/docs/mosen-email/) |
| **5 人家庭/团队共享组与共享工作盘** | 扫码邀请 5 席位共享、私密空间隔离与预算上限、20 GB 跨端共享盘与组织作战室 | [阅读 ↗](https://basion.wang/mosen/docs/family-sharing-and-drive/) |

---

## ⬇️ 全平台客户端下载（国内高速 + GitHub Releases）

> 国内网络推荐优先点击 **国内高速直链（上海 COS）**，海外用户或需要 SHA-256 校验可直接从 **GitHub Releases** 获取。桌面端内置自动更新，与网页/移动端实时同步。

| 平台客户端 | 最新版本与核心特性 | 国内高速直链（上海 COS） | GitHub / 商店 |
| :--- | :--- | :---: | :---: |
| **macOS 桌面端** | `v0.11.5` · Apple Silicon & Intel 通用包 · Mosen Code 6 款本机 CLI 桥接 · 60fps 窗口级远控 | [**高速 `.dmg` ↗**](https://app.hermespet.cc/api/v1/releases/Mosen-0.11.5-universal.dmg) | [**Releases ↗**](https://github.com/basionwang-bot/mosen/releases/latest) |
| **Windows 桌面端** | `v0.11.5` · `x64` 安装包 · 混合秒启 · H.264 硬件远控 · 物理鼠标自动让权 · 多盘符项目发现 | [**高速 `.exe` ↗**](https://app.hermespet.cc/api/v1/releases/Mosen-Setup-0.11.5.exe) | [**Releases ↗**](https://github.com/basionwang-bot/mosen/releases/latest) |
| **Linux 桌面端** | `v0.10.6` · `x64 AppImage` + Ed25519 签名 · 免费本机桥接与远程桌面中继 | [**高速 `.AppImage` ↗**](https://app.hermespet.cc/api/v1/releases/Mosen-0.10.6.AppImage) | [**Releases ↗**](https://github.com/basionwang-bot/mosen/releases/latest) |
| **iOS（iPhone / iPad）** | `v1.2.1` · 原生 Liquid Glass · **CallKit** 语音来电 · 60fps 硬件远控电脑 · 灵动岛与小组件 | [**美区 App Store ↗**](https://apps.apple.com/us/app/mosen/id6795076829) | [**App Store ↗**](https://apps.apple.com/us/app/mosen/id6795076829) |
| **Android 主客户端** | `v1.2.7` · 原生 60fps 伙伴动画 · 默认流式输出 · 60fps 远控电脑 · 共享盘与全屏通话 | [**高速 `mosen.apk` ↗**](https://app.hermespet.cc/api/v1/releases/mosen.apk) | [**Releases ↗**](https://github.com/basionwang-bot/mosen/releases/latest) |
| **Mosen Phone 电话副机** | `v0.7.35` · 闲置安卓机插卡专用 · 24h AI 电话代接/外呼 · 四级消息分流 · 免 Root 操机（**本仓开源**） | [**高速 `mosen-phone.apk` ↗**](https://app.hermespet.cc/api/v1/releases/mosen-phone.apk) | [**Releases ↗**](https://github.com/basionwang-bot/mosen/releases/latest) |
| **Web 网页工作台** | 免安装浏览器直连，与全端客户端毫秒级实时同步 | [**打开工作台 ↗**](https://app.hermespet.cc) | [**官网首页 ↗**](https://basion.wang/mosen/) |

---

## 🧩 开源边界与核心框架（Open-Core）

我们坚持**透明坦诚的半开源策略（Apache-2.0）**：把最硬核的 **洁净室 Agent 内核与终端 CLI**、**远控语音直通与自研 CoreAudio 虚拟麦**、**免 Root 安卓电话终端**、**提供商中立沙箱安全框架**、**跨端 60fps 表情引擎**、**端侧节点桥接 SDK** 与 **ESP32/树莓派硬件固件** 全部开源，既可逐行审计安全边界，也可直接拆出来用到你自己的 Agent 项目中。

<p align="center">
  <img src="./assets/architecture-diy.svg" alt="Mosen 云端大脑与开源端侧生态架构图" width="100%" />
</p>

| 仓库 / 路径 | 模块名 | 核心技术亮点（可直接复用或二开） | 协议 |
| :--- | :--- | :--- | :---: |
| [**`basionwang-bot/mosen-harness` ↗**](https://github.com/basionwang-bot/mosen-harness) | **`@mosen/harness` & `@mosen/cli`** | **洁净室 Agent Harness v2 与刊物风终端编程 Agent（`mosen`）**：流式工具抢跑、懒加载安全参数纠偏、瞬态微重试、鬼打墙熔断与 KV 缓存友好上下文外置；同模型国际三赛道 `15/15 (100%)` Pass@1 | `Apache-2.0` |
| [`packages/remote-voice-kit`](./packages/remote-voice-kit/) | **`@mosen/remote-voice-kit`** | **远程语音直控 Mac 桌面 AI 助手（Skydive / Codex）**：内置 88 KB 通用 CoreAudio `AudioServerPlugIn` 虚拟麦（`MosenAudio.driver`，免下载免重启热激活，不抢扬声器）+ 原生 Swift HAL/AX 桥接与零驱动兜底 | `Apache-2.0` |
| [`apps/android-phone`](./apps/android-phone/) | **Mosen Phone 安卓电话副机** | 完整原生 Kotlin / Jetpack Compose 项目：免 Root UID 2000 助手纯数字静音通话注入（`DIRECT`/`REDIRECT`）、180 Hz 高通 + 噪声门限、全双工防误触打断、原生 `InCallService` 与虚拟屏控机 | `Apache-2.0` |
| [`packages/sandbox-kit`](./packages/sandbox-kit/) | **`@mosen/sandbox-kit`** | 提供商中立 `SandboxProvider` 统一接口、硬安全守卫（拦截云元数据 SSRF、容器 Socket、`/proc/1` 与 `nsenter`/`unshare`/`mount` 逃逸原语）、离线 `InMemorySandboxProvider` 与一致性测试套件 | `Apache-2.0` |
| [`packages/boopface`](./packages/boopface/) | **`@mosen/boopface`** | 零依赖 60fps 跨端灵动表情引擎：19 种实时 Agent 状态（含 6 段随机 `thinking` 场景、语音、响铃、审批与彩蛋）+ 16 种伙伴几何轮廓，通用于 Web / React Native / Android Compose / ESP32 | `Apache-2.0` + MIT Notice |
| [`packages/node-sdk`](./packages/node-sdk/) | **`@mosen/node-sdk`** | 纯出站 `wss://` 端侧节点桥接与 CLI（`mosen-node`）：自动发现 6 款本机编程 CLI、防符号链接逃逸的私钥目录隔离（封锁 `~/.ssh`/`~/.aws`/`~/.gnupg`）与 `defineToolHook()` 自定义工具钩子 | `Apache-2.0` |
| [`packages/protocol`](./packages/protocol/) & [`plugin-kit`](./packages/plugin-kit/) | **`@mosen/protocol` & `plugin-kit`** | 零依赖端云通信帧协议与安全源校验器；兼容 **Agent Plugins 1.1.0** 的 `SKILL.md` / 远程 HTTPS MCP 脚手架与校验 CLI | `Apache-2.0` |
| [`gadgets/`](./gadgets/) & [`skills/`](./skills/) | **ESP32 拍拍键 · 树莓派节点 · 技能** | 约 ¥59 成本的 ESP32-S3 钴蓝桌面审批拍拍键（PlatformIO C++）+ 树莓派/NAS 非 root 加固 Home Assistant 节点 + 官方起步技能模板 | `Apache-2.0` |

> **闭源托管部分**：云端多租户编排（API / Worker / Postgres RLS）、商业订阅计费系统以及 Web / Desktop / iOS / Android 主客户端完整工程。

---

## ⚡ 3 分钟开发者快速上手

所有 TypeScript 核心包均为 **零第三方运行时依赖**（Node.js `>= 22` + `pnpm`）：

```bash
git clone https://github.com/basionwang-bot/mosen.git
cd mosen
pnpm install
pnpm test
```

<details>
<summary><strong>1. 用 <code>@mosen/sandbox-kit</code> 拦截逃逸命令 & 跑沙箱一致性测试</strong></summary>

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

</details>

<details>
<summary><strong>2. 用 <code>@mosen/boopface</code> 在任意平台驱动 60fps 灵动表情</strong></summary>

```ts
import { boopFaceNotificationSource, MOSEN_PALETTE, sampleFace } from "@mosen/boopface";

const frame = sampleFace("thinking", performance.now(), false, null, {
  thinkingScene: "magnify",
});
const iconSvg = boopFaceNotificationSource(MOSEN_PALETTE.cobalt, "squircle");
```

</details>

<details>
<summary><strong>3. 用 <code>@mosen/node-sdk</code> 20 行把树莓派 / Mac / NAS 变成自定义工具节点</strong></summary>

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

</details>

<details>
<summary><strong>4. 用 <code>@mosen/remote-voice-kit</code> 远程语音直控 Mac 上的 Skydive / Codex 桌面助手</strong></summary>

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

</details>

<details>
<summary><strong>5. 从源码编译 <code>Mosen Phone</code> 安卓电话终端</strong></summary>

```bash
cd apps/android-phone
./gradlew :app:assembleDebug
```

</details>

<details>
<summary><strong>6. 启动独立开源的 <code>mosen-harness</code> 终端编码 Agent</strong></summary>

> 独立仓库：[github.com/basionwang-bot/mosen-harness ↗](https://github.com/basionwang-bot/mosen-harness)

```bash
git clone https://github.com/basionwang-bot/mosen-harness.git
cd mosen-harness
pnpm install && pnpm build && pnpm test && pnpm bench
node packages/cli/bin/mosen.mjs
```

</details>

---

## 📚 深入技术文档与开源生态

- [**Mosen 官方实景产品使用手册（54 篇完整版） ↗**](https://basion.wang/mosen/docs/)
- [**Mosen Harness v2 & Mosen Code CLI 独立开源仓库 ↗**](https://github.com/basionwang-bot/mosen-harness)
- [远控语音直通 × ChatGPT Skydive / Codex 架构白皮书](./docs/remote-voice-control.md) · [`@mosen/remote-voice-kit` 指南](./packages/remote-voice-kit/README.md)
- [Mosen Phone 免 Root 安卓电话终端架构与编译指南](./apps/android-phone/README.md)
- [本机安全边界与人类主权白皮书](./docs/security-model.md) · [DIY 节点与本地 CLI 桥接指南](./docs/diy-node-guide.md)
- [ESP32 桌面拍拍键与树莓派节点硬件指南](./gadgets/README.md) · [Agent Plugins 1.1.0 技能与 MCP 规范](./docs/plugin-spec.md)

---

## 社区、安全与开源协议

- **喜欢这个项目？** 请点击右上角 ⭐ **Star**，让更多开发者看到这套跨端 AI 伙伴与端侧开源生态！
- **官方网站与下载中心**：[basion.wang/mosen](https://basion.wang/mosen/) · [下载中心](https://basion.wang/mosen/download/) · [更新日志](https://basion.wang/mosen/changelog/)
- **问题反馈与 DIY 作品展示**：[提交 Issue / DIY Showcase ↗](https://github.com/basionwang-bot/mosen/issues)
- **安全漏洞私密上报**：请发送邮件至 **basionwang@gmail.com**（详见 [SECURITY.md](./SECURITY.md)）。
- **作者**：王百琛（Basion Wang） · [basion.wang](https://basion.wang/) · [@Basionwang](https://x.com/Basionwang)

本仓库所有开源代码、协议、引擎与硬件固件均基于 **[Apache License 2.0](./LICENSE)** 协议发布，第三方致谢见 [NOTICE.md](./NOTICE.md)。
