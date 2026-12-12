# Mosen Phone — Open-Source Android Call Terminal

> Turn any spare Android phone with a SIM card into an AI voice-call extension for Mosen — **no root required**.

[中文说明](#中文说明) · [English](#english)

---

## 中文说明

**Mosen Phone** 是独立于主客户端之外的原生 Kotlin / Jetpack Compose 安卓电话终端：把一台闲置安卓手机插上手机卡，通过 6 位配对码绑定到 Mosen 后，你的 AI 伙伴即可在经你审批的前提下，通过这台终端拨打或接听真实运营商电话。

### 核心工程特性

- **免 Root 纯数字静音通话链路（UID 2000）**：内置 `MosenHelperMain`（ADB Shell UID 2000 助手）与 `ShellCallAudio`，支持 `DIRECT` / `REDIRECT` 纯数字上下行 PCM 音频通道，无需开外放录音，避免声学啸叫。
- **双引擎控机与免电脑机内引导（v0.4.0）**：除 UID 2000 后台虚拟屏（`ShellVirtualDisplay`）外，新增免无线调试无障碍主屏引擎（`AccessibilityScreenDriver`）与机内无线调试自配对向导（内置纯 Kotlin ADB/TLS/SPAKE2 协议栈），无需连电脑也能完成配置。
- **实时语音滤波、流式听写与全双工打断**：`CallAudioController` 内置 180 Hz 一阶高通滤波 + 自适应噪声门限（Noise Gate），支持二进制 PCM 实时流式播报、全双工防误触打断（`call.interrupt`）与原生实时听写（`MosenRealtimeDictation`）。
- **原生 `ROLE_DIALER / InCallService`**：接管系统拨号与通话状态机（`MosenInCallService`），支持双卡指定默认拨号槽位与自动接听策略。
- **扫码二维码 + 6 位配对码 & Liquid Glass 灵动表情**：默认自动连接 Mosen 官方云端，下载打开即生成可扫码配对二维码与 6 位数字配对码，无需手动填服务器地址（自托管用户可在构建时通过 `-PMOSEN_PHONE_SERVER_URL` 覆盖，或长按左上角 `Mosen Phone` 标题自定义）；支持可选桌面启动器模式（`LauncherAlias`），把备用机变成常亮桌面电话分机。

### 从源码构建

环境要求：JDK 17、Android SDK (`compileSdk = 36`, `minSdk = 29`)。

```bash
cd apps/android-phone

# 调试包（默认已内置官方云端地址，零配置直连）
./gradlew :app:assembleDebug

# 正式 Release 包（自建服务器可通过 MOSEN_PHONE_SERVER_URL 覆盖）
./gradlew :app:assembleRelease \
  -PMOSEN_PHONE_SERVER_URL=https://app.hermespet.cc \
  -PMOSEN_PHONE_STORE_FILE=/path/to/release.jks \
  -PMOSEN_PHONE_STORE_PASSWORD=*** \
  -PMOSEN_PHONE_KEY_ALIAS=*** \
  -PMOSEN_PHONE_KEY_PASSWORD=***
```

### 启用免 Root UID 2000 纯数字音频助手（可选）

普通安装即可使用基础免提/听筒通话；若需开启纯数字静音直通模式，只需电脑通过 USB/无线 ADB 启动一次内置 `MosenHelperMain`（手机重启前持续生效，无需 Root）：

1. 在备用机开启「开发者选项 → USB 调试 / 无线调试」；
2. 电脑连接 `adb devices`，打开 Mosen Phone App 内置的引导卡片复制一键激活命令执行即可。

---

## English

**Mosen Phone** is a standalone, native Kotlin / Jetpack Compose Android call terminal. Insert a SIM card into a spare Android phone, pair it via a 6-digit code, and let your Mosen AI partners place or answer real cellular calls under explicit user approval.

### Highlights

- **Rootless UID 2000 Digital Audio Pipeline**: Ships `MosenHelperMain` + `ShellCallAudio` (`DIRECT` / `REDIRECT` PCM streaming) to inject/capture call audio digitally without acoustic loopback.
- **Dual-Engine Phone Control & Zero-PC Guided Setup (`v0.4.0`)**: Supports both UID 2000 background virtual displays (`ShellVirtualDisplay`) and a rootless accessibility main-screen engine (`AccessibilityScreenDriver`), plus an on-device wireless debugging wizard (pure Kotlin ADB/TLS/SPAKE2) so setup no longer requires a desktop computer.
- **Realtime DSP, Dictation & Full-Duplex Barge-In**: `CallAudioController` combines a 180 Hz 1-pole high-pass filter, adaptive noise gate, binary PCM playback, `call.interrupt` barge-in handling, and realtime voice dictation (`MosenRealtimeDictation`).
- **Native `ROLE_DIALER / InCallService`**: Clean Telecom integration (`MosenInCallService`) with dual-SIM default slot selection and configurable call policies.
- **Zero-Config QR + 6-Digit Pairing & Liquid Glass Presence**: Connects to Mosen Cloud out of the box and immediately renders a scannable QR code plus a 6-digit pairing code (self-hosters can override via `-PMOSEN_PHONE_SERVER_URL` or long-pressing the `Mosen Phone` header). Includes optional home-screen launcher alias (`LauncherAlias`) for dedicated desk phones.

### Build from Source

Requires JDK 17 and Android SDK (`compileSdk = 36`, `minSdk = 29`):

```bash
cd apps/android-phone
./gradlew :app:assembleDebug
```

Pass `-PMOSEN_PHONE_SERVER_URL=https://your-mosen-host.example` to override the default server URL at build time for self-hosted deployments.

## License

Licensed under the [Apache License 2.0](../../LICENSE).
