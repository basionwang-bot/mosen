# Mosen Remote Control × ChatGPT Skydive / Codex 语音控屏架构白皮书

本文档完整拆解 [`@mosen/remote-voice-kit`](../packages/remote-voice-kit/) 的底层工程架构——如何让用户用手机或浏览器远程盯着 Mac 桌面，**零第三方下载、免重启电脑**地用持续语音驱动 **ChatGPT Skydive** 或 **Codex 桌面工作流**实时操作电脑。

---

## 1. 整体架构：双轨自适应（Zero-Driver + Bundled CoreAudio HAL）

```text
┌────────────────────────────────────────────────────────────────────────────┐
│  iPhone (Liquid Glass / 120Hz Reanimated)  ·  Web / Electron (rAF CSS Var) │
│   ├─ Mode A (virtual_mic)  : 16kHz PCM16 40ms frames -> voiceControlAudio  │
│   └─ Mode B (text_fallback): 流式转写 + 1s 静默自动派单 -> voiceControlText  │
└────────────────────────────────────┬───────────────────────────────────────┘
                                     │ Existing Remote-Screen Signaling WSS
                                     ▼
┌────────────────────────────────────────────────────────────────────────────┐
│  Desktop Host (`@mosen/remote-voice-kit` · createDesktopVoiceControl)      │
│   ├─ 64 KB stdin backpressure guard & per-session ownership isolation      │
│   ├─ 1-tap bundled `MosenAudio.driver` activation (osascript + coreaudiod) │
│   └─ Startup crash-safe mic UID recovery & lock-screen auto-stop           │
└────────────────────────────────────┬───────────────────────────────────────┘
                                     │ Line-delimited JSON over stdio
                                     ▼
┌────────────────────────────────────────────────────────────────────────────┐
│  Native Swift Bridge (`mosen-voice-bridge` · arm64 + x86_64)               │
│   ├─ HALOutput AudioUnit + os_unfair_lock ring buffer (240ms drift cap)    │
│   ├─ Atomic originalInputUid save/restore + SIGINT/SIGTERM/EOF watchdog    │
│   ├─ NSWorkspace.openApplication launcher (zero Chinese IME hotkey clash)  │
│   ├─ AXUIElement Typing-mode guard (`⌘D`) + clipboard save/paste/restore   │
│   └─ Emergency stop (`Esc × 2` via CGEvent)                                │
└───────────────┬────────────────────────────────────────┬───────────────────┘
                │ Mode A: Duplex Loopback                │ Mode B: AX + Paste
                ▼                                        ▼
┌──────────────────────────────┐         ┌───────────────────────────────────┐
│  MosenAudio.driver (88 KB C) │         │  Skydive.app / Codex Assistant    │
│  /Library/Audio/Plug-Ins/HAL │ ──────► │  Live Video + Live Audio / Typing │
│  CanBeDefaultSystemDevice=0  │         │  On-screen annotations & actions  │
└──────────────────────────────┘         └───────────────────────────────────┘
```

---

## 2. 为什么需要自研 88 KB `MosenAudio.driver`？

### 2.1 为什么不能只靠 Core Audio Process Tap？

macOS 14.2+ 提供的 `AudioHardwareCreateProcessTap` 只能**捕获（Tap）**某个应用的输出音频，**无法向其他进程（如 `Skydive.app`）合成一个系统级虚拟输入麦克风**。

### 2.2 为什么不用引导用户装第三方虚拟声卡？

- 要求终端用户输入 `brew install` 或下载第三方 `.pkg` 再重启电脑，体验割裂且极易流失。
- 许多第三方驱动会把自身暴露为默认系统输出设备，导致系统提示音丢失。

### 2.3 `MosenAudio.driver` 的关键工程设计

源代码位于 [`packages/remote-voice-kit/native/virtual-audio/MosenAudio.c`](../packages/remote-voice-kit/native/virtual-audio/MosenAudio.c)：

- **极简零依赖纯 C11**：全量通用二进制（`arm64 + x86_64`）仅 **~88 KB**，以 `-Wall -Wextra -Werror` 零警告编译。
- **永不劫持系统扬声器**：明确将 `kAudioDevicePropertyDeviceCanBeDefaultSystemDevice` 设为 `0`，只作专用双工环回通道。
- **无锁原子环形缓冲 + 防陈旧回声静音护栏**：`DoIOOperation` 实时音频线程零锁读写（`_Atomic int64_t gLastWrittenSampleEnd`），当上行静音或超过 1 个周期无新写入时自动输出纯静音，绝不循环重放尾音。
- **免重启约 1–2 秒热激活**：通过 AppleScript `on run argv`（`quoted form of` 零命令注入）请求单次原生管理员 / Touch ID 授权，写入 `/Library/Audio/Plug-Ins/HAL/MosenAudio.driver` 并执行 `launchctl kickstart -kp system/com.apple.audio.coreaudiod`，随后轮询 CoreAudio 设备注册并在会话中途**原地热切**为 `virtual_mic`。

---

## 3. 零驱动即开即用（`text_fallback`）如何防止环境音泄露？

在用户尚未点击「升级原声直通」之前，直接点击语音控屏依然立即可用：

1. `mosen-voice-bridge` 唤起目标桌面助手后，**不修改 Mac 默认麦克风**。
2. 通过 macOS Accessibility (`AXUIElementCreateApplication`) 广度优先遍历窗口树（有界 260 节点 / 10 层深度，`<2 ms`），检查是否已处于文字输入框（`AXTextField` / `AXTextArea` / `AXComboBox`）。
3. 若助手默认打开在监听语音状态、没有可编辑输入框，则发送一次 `⌘D` 切入 **Typing 模式**，从根源避免电脑物理麦克风录进教室或办公室杂音。
4. 收到手机/网页端流式转写并静默派单的指令后，先保存当前 `NSPasteboard` 剪贴板文本，写入指令、聚焦输入框、`⌘V + Return` 提交，220 ms 后若剪贴板未被用户改动则自动还原原内容。

---

## 4. 远控控制优先级与防画面抖动

当 Skydive 或桌面 Agent 自动在屏幕上移动鼠标、点击应用时，传统远程桌面常见的「本地鼠标优先让权（`physicalYield`）」会把 Agent 自己的鼠标事件误判为电脑前有人操作，进而：

- 反复锁死远控输入 2.5 秒；
- 在手机端顶部反复弹出「电脑端正在本地操作」横条，导致远程桌面画面持续上下挤压跳动。

因此 Mosen 远控确立两条明确原则：

1. **远控连接即最高优先级**：远程会话建立后保持无中断控制权，不再因本机 AI 动鼠标而自我锁死。
2. **所有瞬态提示均采用 0px 布局偏移悬浮层**：绝不在视频流上方插入占位横条挤压画面高度。

---

## 5. 安全边界与崩溃自愈

| 风险点                                    | 防护设计                                                                                                                                            |
| :---------------------------------------- | :-------------------------------------------------------------------------------------------------------------------------------------------------- |
| 桌面端异常崩溃导致 Mac 麦克风停在虚拟设备 | 切换前原子写入 `voice-bridge-restore.json`；桥接进程监听 `SIGINT`/`SIGTERM`/`stdin EOF` 立即还原；桌面端下次冷启自动调用 `restorePendingMic()` 兜底 |
| 锁屏后被远程语音误触发                    | `isLocked()` 检查阻断启动与探测，锁屏瞬间主动调用 `stop()`                                                                                          |
| AI 操作失控需要瞬间打断                   | 悬浮球右侧红方块 `■` 一键发送 `emergency: true` → 原生 `CGEvent` 连发 `Esc × 2` 立即中止并还原原麦克风                                              |
| 驱动安装脚本路径注入                      | `osascript` 通过 `on run argv` 传参 + AppleScript `quoted form of` 转义，杜绝 shell / AppleScript 注入                                              |
| 弱网音频积压导致延迟雪崩                  | Node 侧 `64 KB` `stdin.writableLength` 背压丢帧 + Swift 环形缓冲 `240 ms` 漂移裁剪至 `80 ms`                                                        |
