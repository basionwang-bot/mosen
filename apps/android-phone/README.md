# Mosen Phone — Open-Source Android Call Terminal

> Turn any spare Android phone with a SIM card into an AI voice-call extension for Mosen — **no root required**.

[中文说明](#中文说明) · [English](#english)

---

## 中文说明

**Mosen Phone** 是独立于主客户端之外的原生 Kotlin / Jetpack Compose 安卓电话终端：把一台闲置安卓手机插上手机卡，通过 6 位配对码绑定到 Mosen 后，你的 AI 伙伴即可在经你审批的前提下，通过这台终端拨打或接听真实运营商电话。

### 核心工程特性

- **免 Root 纯数字静音通话链路（UID 2000）**：内置 `MosenHelperMain`（ADB Shell UID 2000 助手）与 `ShellCallAudio`，支持 `DIRECT` / `REDIRECT` 纯数字上下行 PCM 音频通道，无需开外放录音，避免声学啸叫。
- **实时语音滤波与全双工打断**：`CallAudioController` 内置 180 Hz 一阶高通滤波 + 自适应噪声门限（Noise Gate），支持二进制 PCM 实时流式播报与全双工防误触打断（`call.interrupt`）。
- **原生 `ROLE_DIALER / InCallService`**：接管系统拨号与通话状态机（`MosenInCallService`），支持双卡指定默认拨号槽位与自动接听策略。
- **6 位配对码 & Liquid Glass 灵动表情**：开箱配对任意 Mosen 实例（官方云或自托管服务器），支持可选桌面启动器模式（`LauncherAlias`），把备用机变成常亮桌面电话分机。

### 从源码构建

环境要求：JDK 17、Android SDK (`compileSdk = 36`, `minSdk = 29`)。

```bash
cd apps/android-phone

# 调试包（默认 debug 签名，可在 App 内手动填写服务器地址）
./gradlew :app:assembleDebug

# 正式 Release 包（可选注入默认服务器地址与签名密钥）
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
- **Realtime DSP & Full-Duplex Barge-In**: `CallAudioController` combines a 180 Hz 1-pole high-pass filter, adaptive noise gate, binary PCM playback, and `call.interrupt` barge-in handling.
- **Native `ROLE_DIALER / InCallService`**: Clean Telecom integration (`MosenInCallService`) with dual-SIM default slot selection and configurable call policies.
- **Liquid Glass Presence & Optional Launcher Mode**: Animated Mosen BoopFace presence with optional home-screen launcher alias (`LauncherAlias`) for dedicated desk phones.

### Build from Source

Requires JDK 17 and Android SDK (`compileSdk = 36`, `minSdk = 29`):

```bash
cd apps/android-phone
./gradlew :app:assembleDebug
```

Pass `-PMOSEN_PHONE_SERVER_URL=https://your-mosen-host.example` to pre-fill a default server URL at build time.

## License

Licensed under the [Apache License 2.0](../../LICENSE).
