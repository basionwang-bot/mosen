import AppKit
import ApplicationServices
import AudioToolbox
import CoreAudio
import Darwin
import Foundation
import os

// MARK: - Unfair Lock

private final class UnfairLock {
  private let ptr: UnsafeMutablePointer<os_unfair_lock_s>

  init() {
    ptr = .allocate(capacity: 1)
    ptr.initialize(to: os_unfair_lock_s())
  }

  deinit {
    ptr.deinitialize(count: 1)
    ptr.deallocate()
  }

  @inline(__always)
  func withLock<T>(_ body: () -> T) -> T {
    os_unfair_lock_lock(ptr)
    defer { os_unfair_lock_unlock(ptr) }
    return body()
  }
}

// MARK: - Stdout JSON Emitter

private let stdoutLock = NSLock()

private func emitJson(_ dict: [String: Any]) {
  stdoutLock.lock()
  defer { stdoutLock.unlock() }
  guard let data = try? JSONSerialization.data(withJSONObject: dict, options: []),
    let line = String(data: data, encoding: .utf8)
  else { return }
  fputs(line + "\n", stdout)
  fflush(stdout)
}

// MARK: - CoreAudio Enumeration & Default Input Management

private struct AudioDeviceInfo {
  let id: AudioDeviceID
  let uid: String
  let name: String
  let transportType: UInt32
  let inputChannels: Int
  let outputChannels: Int
  let sampleRate: Double
}

private func getDeviceStringProperty(_ deviceId: AudioObjectID, _ selector: AudioObjectPropertySelector) -> String? {
  var addr = AudioObjectPropertyAddress(
    mSelector: selector,
    mScope: kAudioObjectPropertyScopeGlobal,
    mElement: kAudioObjectPropertyElementMain
  )
  var value: Unmanaged<CFString>?
  var size = UInt32(MemoryLayout<Unmanaged<CFString>?>.size)
  let status = AudioObjectGetPropertyData(deviceId, &addr, 0, nil, &size, &value)
  guard status == noErr, let unwrapped = value else { return nil }
  return unwrapped.takeRetainedValue() as String
}

private func getDeviceTransportType(_ deviceId: AudioDeviceID) -> UInt32 {
  var addr = AudioObjectPropertyAddress(
    mSelector: kAudioDevicePropertyTransportType,
    mScope: kAudioObjectPropertyScopeGlobal,
    mElement: kAudioObjectPropertyElementMain
  )
  var transport: UInt32 = 0
  var size = UInt32(MemoryLayout<UInt32>.size)
  let status = AudioObjectGetPropertyData(deviceId, &addr, 0, nil, &size, &transport)
  return status == noErr ? transport : 0
}

private func getDeviceSampleRate(_ deviceId: AudioDeviceID) -> Double {
  var addr = AudioObjectPropertyAddress(
    mSelector: kAudioDevicePropertyNominalSampleRate,
    mScope: kAudioObjectPropertyScopeGlobal,
    mElement: kAudioObjectPropertyElementMain
  )
  var rate: Float64 = 48_000
  var size = UInt32(MemoryLayout<Float64>.size)
  let status = AudioObjectGetPropertyData(deviceId, &addr, 0, nil, &size, &rate)
  return (status == noErr && rate >= 8_000 && rate <= 192_000) ? rate : 48_000
}

private func getChannelCount(_ deviceId: AudioDeviceID, scope: AudioObjectPropertyScope) -> Int {
  var addr = AudioObjectPropertyAddress(
    mSelector: kAudioDevicePropertyStreamConfiguration,
    mScope: scope,
    mElement: kAudioObjectPropertyElementMain
  )
  var size: UInt32 = 0
  guard AudioObjectGetPropertyDataSize(deviceId, &addr, 0, nil, &size) == noErr, size > 0 else {
    return 0
  }
  let rawPtr = UnsafeMutableRawPointer.allocate(
    byteCount: Int(size),
    alignment: MemoryLayout<AudioBufferList>.alignment
  )
  defer { rawPtr.deallocate() }
  guard AudioObjectGetPropertyData(deviceId, &addr, 0, nil, &size, rawPtr) == noErr else {
    return 0
  }
  let bufferList = UnsafeMutableAudioBufferListPointer(rawPtr.assumingMemoryBound(to: AudioBufferList.self))
  var total = 0
  for buf in bufferList {
    total += Int(buf.mNumberChannels)
  }
  return total
}

private func listAudioDevices() -> [AudioDeviceInfo] {
  var addr = AudioObjectPropertyAddress(
    mSelector: kAudioHardwarePropertyDevices,
    mScope: kAudioObjectPropertyScopeGlobal,
    mElement: kAudioObjectPropertyElementMain
  )
  var size: UInt32 = 0
  guard AudioObjectGetPropertyDataSize(AudioObjectID(kAudioObjectSystemObject), &addr, 0, nil, &size) == noErr,
    size > 0
  else {
    return []
  }
  let count = Int(size) / MemoryLayout<AudioDeviceID>.size
  var ids = [AudioDeviceID](repeating: 0, count: count)
  guard AudioObjectGetPropertyData(AudioObjectID(kAudioObjectSystemObject), &addr, 0, nil, &size, &ids) == noErr else {
    return []
  }
  var out: [AudioDeviceInfo] = []
  out.reserveCapacity(count)
  for id in ids {
    guard let uid = getDeviceStringProperty(id, kAudioDevicePropertyDeviceUID),
      let name = getDeviceStringProperty(id, kAudioObjectPropertyName)
    else { continue }
    let inCh = getChannelCount(id, scope: kAudioDevicePropertyScopeInput)
    let outCh = getChannelCount(id, scope: kAudioDevicePropertyScopeOutput)
    let transport = getDeviceTransportType(id)
    let rate = getDeviceSampleRate(id)
    out.append(AudioDeviceInfo(
      id: id,
      uid: uid,
      name: name,
      transportType: transport,
      inputChannels: inCh,
      outputChannels: outCh,
      sampleRate: rate
    ))
  }
  return out
}

private func getDefaultInputDeviceId() -> AudioDeviceID? {
  var addr = AudioObjectPropertyAddress(
    mSelector: kAudioHardwarePropertyDefaultInputDevice,
    mScope: kAudioObjectPropertyScopeGlobal,
    mElement: kAudioObjectPropertyElementMain
  )
  var deviceId = AudioDeviceID(kAudioObjectUnknown)
  var size = UInt32(MemoryLayout<AudioDeviceID>.size)
  let status = AudioObjectGetPropertyData(AudioObjectID(kAudioObjectSystemObject), &addr, 0, nil, &size, &deviceId)
  guard status == noErr, deviceId != kAudioObjectUnknown else { return nil }
  return deviceId
}

private func setDefaultInputDeviceId(_ deviceId: AudioDeviceID) -> Bool {
  var addr = AudioObjectPropertyAddress(
    mSelector: kAudioHardwarePropertyDefaultInputDevice,
    mScope: kAudioObjectPropertyScopeGlobal,
    mElement: kAudioObjectPropertyElementMain
  )
  var mutableId = deviceId
  let size = UInt32(MemoryLayout<AudioDeviceID>.size)
  return AudioObjectSetPropertyData(AudioObjectID(kAudioObjectSystemObject), &addr, 0, nil, size, &mutableId) == noErr
}

private func isDeviceRunningSomewhere(_ deviceId: AudioDeviceID) -> Bool {
  var addr = AudioObjectPropertyAddress(
    mSelector: kAudioDevicePropertyDeviceIsRunningSomewhere,
    mScope: kAudioObjectPropertyScopeGlobal,
    mElement: kAudioObjectPropertyElementMain
  )
  var running: UInt32 = 0
  var size = UInt32(MemoryLayout<UInt32>.size)
  return AudioObjectGetPropertyData(deviceId, &addr, 0, nil, &size, &running) == noErr && running != 0
}

private func findVirtualLoopbackDevice(preferredName: String?) -> AudioDeviceInfo? {
  let devices = listAudioDevices().filter { $0.inputChannels > 0 && $0.outputChannels > 0 }
  if let preferred = preferredName?.trimmingCharacters(in: .whitespacesAndNewlines), !preferred.isEmpty {
    let lower = preferred.lowercased()
    if let exact = devices.first(where: { $0.name.lowercased() == lower || $0.uid.lowercased() == lower }) {
      return exact
    }
    if let partial = devices.first(where: { $0.name.lowercased().contains(lower) }) {
      return partial
    }
  }
  if let bundled = devices.first(where: { $0.uid == "com.mosen.virtual-audio.device" }) {
    return bundled
  }
  let priorityPatterns = [
    "mosen virtual audio",
    "mosen virtual",
    "mosen audio",
    "blackhole 2ch",
    "blackhole",
    "vb-cable",
    "loopback",
    "soundflower",
  ]
  for pattern in priorityPatterns {
    if let match = devices.first(where: { $0.name.lowercased().contains(pattern) }) {
      return match
    }
  }
  return nil
}

// MARK: - Crash-Safe Mic Restore State

private func saveOriginalInputUid(_ uid: String, to path: String?) {
  guard let path, !path.isEmpty else { return }
  let url = URL(fileURLWithPath: path)
  let dir = url.deletingLastPathComponent()
  try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
  let payload: [String: Any] = ["originalInputUid": uid, "savedAt": Date().timeIntervalSince1970]
  if let data = try? JSONSerialization.data(withJSONObject: payload) {
    try? data.write(to: url, options: .atomic)
  }
}

private func readSavedOriginalInputUid(from path: String?) -> String? {
  guard let path, !path.isEmpty else { return nil }
  let url = URL(fileURLWithPath: path)
  guard let data = try? Data(contentsOf: url),
    let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
    let uid = obj["originalInputUid"] as? String,
    !uid.isEmpty
  else {
    return nil
  }
  return uid
}

private func removeSavedInputState(at path: String?) {
  guard let path, !path.isEmpty else { return }
  try? FileManager.default.removeItem(atPath: path)
}

private func restoreInputDevice(uid: String) -> Bool {
  let devices = listAudioDevices()
  guard let target = devices.first(where: { $0.uid == uid && $0.inputChannels > 0 }) else {
    return false
  }
  return setDefaultInputDeviceId(target.id)
}

// MARK: - Ring Buffer Audio Feeder (Real-Time Safe)

private final class VirtualMicPlayer {
  private let lock = UnfairLock()
  private var ring: [Float]
  private let capacity: Int
  private var readIndex = 0
  private var writeIndex = 0
  private var count = 0
  private var muted = false
  private var currentGain: Float = 0.0
  private var lastSample: Float = 0.0
  private var outputUnit: AudioUnit?
  private let outputRate: Double
  private let outputChannels: Int
  private let deviceId: AudioDeviceID
  private var started = false

  init(device: AudioDeviceInfo) {
    self.deviceId = device.id
    self.outputRate = device.sampleRate
    self.outputChannels = max(1, min(2, device.outputChannels))
    self.capacity = max(48_000, Int(device.sampleRate * 1.5))
    self.ring = [Float](repeating: 0, count: self.capacity)
  }

  deinit {
    stop()
  }

  func setMuted(_ isMuted: Bool) {
    lock.withLock {
      muted = isMuted
      if isMuted {
        readIndex = 0
        writeIndex = 0
        count = 0
      }
    }
  }

  func pushPcm16Mono(_ data: Data, sampleRate: Int) {
    let sampleCount = data.count / 2
    guard sampleCount > 0 else { return }
    let inRate = Double(max(8_000, min(48_000, sampleRate)))
    let ratio = outputRate / inRate
    let outCount = max(1, Int((Double(sampleCount) * ratio).rounded()))

    // Decode Int16 LE samples to normalized Float32.
    var input = [Float](repeating: 0, count: sampleCount)
    data.withUnsafeBytes { raw in
      let bound = raw.bindMemory(to: Int16.self)
      let scale: Float = 1.0 / 32768.0
      for i in 0..<sampleCount {
        input[i] = Float(Int16(littleEndian: bound[i])) * scale
      }
    }

    lock.withLock {
      if muted { return }
      // Generous cellular jitter headroom (~700ms ceiling) so 5G packet bursts never clip syllables.
      let maxBuffered = Int(outputRate * 0.70)
      let targetBuffered = Int(outputRate * 0.18)
      if count > maxBuffered {
        let drop = count - targetBuffered
        readIndex = (readIndex + drop) % capacity
        count -= drop
      }

      let prev = lastSample
      let invRatio = 1.0 / ratio
      for i in 0..<outCount {
        let srcPos = Double(i) * invRatio
        let idx = Int(srcPos)
        let frac = Float(srcPos - Double(idx))
        let s0: Float = idx < sampleCount ? input[idx] : input[sampleCount - 1]
        let s1: Float
        if idx + 1 < sampleCount {
          s1 = input[idx + 1]
        } else if idx == 0 {
          s1 = s0
        } else {
          s1 = input[sampleCount - 1]
        }
        let sample = (i == 0 && idx == 0) ? (prev * 0.25 + s0 * 0.75) : (s0 + (s1 - s0) * frac)
        if count == capacity {
          readIndex = (readIndex + 1) % capacity
          count -= 1
        }
        ring[writeIndex] = sample
        writeIndex = (writeIndex + 1) % capacity
        count += 1
      }
      lastSample = input[sampleCount - 1]
    }
  }

  func start() -> Bool {
    guard !started else { return true }
    var desc = AudioComponentDescription(
      componentType: kAudioUnitType_Output,
      componentSubType: kAudioUnitSubType_HALOutput,
      componentManufacturer: kAudioUnitManufacturer_Apple,
      componentFlags: 0,
      componentFlagsMask: 0
    )
    guard let comp = AudioComponentFindNext(nil, &desc) else { return false }
    var unit: AudioUnit?
    guard AudioComponentInstanceNew(comp, &unit) == noErr, let audioUnit = unit else { return false }

    var enableIO: UInt32 = 1
    var disableIO: UInt32 = 0
    _ = AudioUnitSetProperty(
      audioUnit,
      kAudioOutputUnitProperty_EnableIO,
      kAudioUnitScope_Output,
      0,
      &enableIO,
      UInt32(MemoryLayout<UInt32>.size)
    )
    _ = AudioUnitSetProperty(
      audioUnit,
      kAudioOutputUnitProperty_EnableIO,
      kAudioUnitScope_Input,
      1,
      &disableIO,
      UInt32(MemoryLayout<UInt32>.size)
    )

    var targetId = deviceId
    guard AudioUnitSetProperty(
      audioUnit,
      kAudioOutputUnitProperty_CurrentDevice,
      kAudioUnitScope_Global,
      0,
      &targetId,
      UInt32(MemoryLayout<AudioDeviceID>.size)
    ) == noErr else {
      AudioComponentInstanceDispose(audioUnit)
      return false
    }

    var format = AudioStreamBasicDescription(
      mSampleRate: outputRate,
      mFormatID: kAudioFormatLinearPCM,
      mFormatFlags: kAudioFormatFlagIsFloat | kAudioFormatFlagIsPacked,
      mBytesPerPacket: UInt32(outputChannels * MemoryLayout<Float>.size),
      mFramesPerPacket: 1,
      mBytesPerFrame: UInt32(outputChannels * MemoryLayout<Float>.size),
      mChannelsPerFrame: UInt32(outputChannels),
      mBitsPerChannel: 32,
      mReserved: 0
    )
    guard AudioUnitSetProperty(
      audioUnit,
      kAudioUnitProperty_StreamFormat,
      kAudioUnitScope_Input,
      0,
      &format,
      UInt32(MemoryLayout<AudioStreamBasicDescription>.size)
    ) == noErr else {
      AudioComponentInstanceDispose(audioUnit)
      return false
    }

    var callbackStruct = AURenderCallbackStruct(
      inputProc: { inRefCon, _, _, _, inNumberFrames, ioData -> OSStatus in
        guard let ioData else { return noErr }
        let player = Unmanaged<VirtualMicPlayer>.fromOpaque(inRefCon).takeUnretainedValue()
        return player.render(frames: Int(inNumberFrames), ioData: ioData)
      },
      inputProcRefCon: Unmanaged.passUnretained(self).toOpaque()
    )
    guard AudioUnitSetProperty(
      audioUnit,
      kAudioUnitProperty_SetRenderCallback,
      kAudioUnitScope_Input,
      0,
      &callbackStruct,
      UInt32(MemoryLayout<AURenderCallbackStruct>.size)
    ) == noErr else {
      AudioComponentInstanceDispose(audioUnit)
      return false
    }

    guard AudioUnitInitialize(audioUnit) == noErr else {
      AudioComponentInstanceDispose(audioUnit)
      return false
    }
    guard AudioOutputUnitStart(audioUnit) == noErr else {
      AudioUnitUninitialize(audioUnit)
      AudioComponentInstanceDispose(audioUnit)
      return false
    }

    self.outputUnit = audioUnit
    self.started = true
    return true
  }

  func stop() {
    guard started, let unit = outputUnit else { return }
    started = false
    outputUnit = nil
    AudioOutputUnitStop(unit)
    AudioUnitUninitialize(unit)
    AudioComponentInstanceDispose(unit)
    lock.withLock {
      readIndex = 0
      writeIndex = 0
      count = 0
      currentGain = 0
    }
  }

  private func render(frames: Int, ioData: UnsafeMutablePointer<AudioBufferList>) -> OSStatus {
    let buffers = UnsafeMutableAudioBufferListPointer(ioData)
    guard let first = buffers.first, let rawData = first.mData else { return noErr }
    let outPtr = rawData.assumingMemoryBound(to: Float.self)
    let channels = outputChannels
    let gainStep: Float = Float(1.0 / max(64.0, outputRate * 0.005))

    lock.withLock {
      for frame in 0..<frames {
        let hasAudio = !muted && count > 0
        let targetGain: Float = hasAudio ? 1.0 : 0.0
        if currentGain < targetGain {
          currentGain = min(targetGain, currentGain + gainStep)
        } else if currentGain > targetGain {
          currentGain = max(targetGain, currentGain - gainStep)
        }
        var sample: Float = 0.0
        if hasAudio {
          sample = ring[readIndex] * currentGain
          readIndex = (readIndex + 1) % capacity
          count -= 1
        }
        let base = frame * channels
        for ch in 0..<channels {
          outPtr[base + ch] = sample
        }
      }
    }
    return noErr
  }
}

// MARK: - Assistant Process & Emergency Escape Control

private func runningAssistantApp(bundleId: String) -> NSRunningApplication? {
  guard !bundleId.isEmpty else { return nil }
  return NSRunningApplication.runningApplications(withBundleIdentifier: bundleId).first
}

private func isAssistantRunning(bundleId: String) -> Bool {
  return runningAssistantApp(bundleId: bundleId) != nil
}

private func resolveInstalledAssistantAppPath(configuredPath: String, bundleId: String) -> String? {
  if let runningPath = runningAssistantApp(bundleId: bundleId)?.bundleURL?.path,
    FileManager.default.fileExists(atPath: runningPath)
  {
    return runningPath
  }
  if !configuredPath.isEmpty && FileManager.default.fileExists(atPath: configuredPath) {
    return configuredPath
  }
  let codexPath = (NSHomeDirectory() as NSString).appendingPathComponent(".codex/skydive/Skydive.app")
  if FileManager.default.fileExists(atPath: codexPath) {
    return codexPath
  }
  if !bundleId.isEmpty,
    let lsUrl = NSWorkspace.shared.urlForApplication(withBundleIdentifier: bundleId),
    FileManager.default.fileExists(atPath: lsUrl.path)
  {
    return lsUrl.path
  }
  return nil
}

private func launchAssistant(appPath: String, completion: @escaping (Bool, String?) -> Void) {
  let url = URL(fileURLWithPath: appPath)
  guard FileManager.default.fileExists(atPath: appPath) else {
    completion(false, "Assistant application not found")
    return
  }
  let config = NSWorkspace.OpenConfiguration()
  config.activates = true
  config.createsNewApplicationInstance = false
  NSWorkspace.shared.openApplication(at: url, configuration: config) { _, error in
    if let error {
      completion(false, error.localizedDescription)
    } else {
      completion(true, nil)
    }
  }
}

private func postKeyCombo(keyCode: CGKeyCode, flags: CGEventFlags = []) {
  guard let source = CGEventSource(stateID: .hidSystemState),
    let down = CGEvent(keyboardEventSource: source, virtualKey: keyCode, keyDown: true),
    let up = CGEvent(keyboardEventSource: source, virtualKey: keyCode, keyDown: false)
  else { return }
  down.flags = flags
  up.flags = flags
  down.post(tap: .cghidEventTap)
  up.post(tap: .cghidEventTap)
}

private func sendDoubleEscapeStop() {
  let escKeyCode: CGKeyCode = 53
  for i in 0..<2 {
    postKeyCombo(keyCode: escKeyCode)
    if i == 0 {
      usleep(85_000)
    }
  }
}

private func axCopyAttribute(_ element: AXUIElement, _ attr: String) -> AnyObject? {
  var value: CFTypeRef?
  let err = AXUIElementCopyAttributeValue(element, attr as CFString, &value)
  guard err == .success, let unwrapped = value else { return nil }
  return unwrapped
}

private func axIsEditableTextInput(_ element: AXUIElement) -> Bool {
  guard let role = axCopyAttribute(element, kAXRoleAttribute) as? String else { return false }
  guard role == kAXTextFieldRole || role == kAXTextAreaRole || role == kAXComboBoxRole else {
    return false
  }
  if let subrole = axCopyAttribute(element, kAXSubroleAttribute) as? String,
    subrole == kAXSecureTextFieldSubrole
  {
    return false
  }
  if let enabled = axCopyAttribute(element, kAXEnabledAttribute) as? Bool, !enabled {
    return false
  }
  return true
}

private func findAssistantTextInput(pid: pid_t) -> AXUIElement? {
  guard AXIsProcessTrusted() else { return nil }
  let appEl = AXUIElementCreateApplication(pid)
  if let focused = axCopyAttribute(appEl, kAXFocusedUIElementAttribute) {
    let focusedEl = focused as! AXUIElement
    if axIsEditableTextInput(focusedEl) {
      return focusedEl
    }
  }

  var roots: [AXUIElement] = []
  if let focusedWin = axCopyAttribute(appEl, kAXFocusedWindowAttribute) {
    roots.append(focusedWin as! AXUIElement)
  }
  if let windows = axCopyAttribute(appEl, kAXWindowsAttribute) as? [AXUIElement] {
    roots.append(contentsOf: windows)
  }

  var queue: [(AXUIElement, Int)] = roots.map { ($0, 0) }
  var visited = 0
  let maxNodes = 260
  let maxDepth = 10

  while !queue.isEmpty && visited < maxNodes {
    let (node, depth) = queue.removeFirst()
    visited += 1
    if axIsEditableTextInput(node) {
      return node
    }
    if depth >= maxDepth { continue }
    if let children = axCopyAttribute(node, kAXChildrenAttribute) as? [AXUIElement] {
      for child in children {
        queue.append((child, depth + 1))
      }
    }
  }
  return nil
}

private func findAssistantSessionMenuItems(pid: pid_t) -> [(title: String, enabled: Bool, element: AXUIElement)] {
  guard AXIsProcessTrusted() else { return [] }
  let appEl = AXUIElementCreateApplication(pid)
  guard let menuBar = axCopyAttribute(appEl, kAXMenuBarAttribute),
    let mbItems = axCopyAttribute(menuBar as! AXUIElement, kAXChildrenAttribute) as? [AXUIElement]
  else {
    return []
  }
  var fallbackAll: [(title: String, enabled: Bool, element: AXUIElement)] = []
  for item in mbItems {
    let topTitle = ((axCopyAttribute(item, kAXTitleAttribute) as? String) ?? "").trimmingCharacters(in: .whitespaces)
    guard let menus = axCopyAttribute(item, kAXChildrenAttribute) as? [AXUIElement],
      let menu = menus.first,
      let children = axCopyAttribute(menu, kAXChildrenAttribute) as? [AXUIElement]
    else {
      continue
    }
    let parsed: [(title: String, enabled: Bool, element: AXUIElement)] = children.compactMap { mi in
      guard let title = axCopyAttribute(mi, kAXTitleAttribute) as? String, !title.isEmpty else { return nil }
      let enabled = (axCopyAttribute(mi, kAXEnabledAttribute) as? Bool) ?? true
      return (title, enabled, mi)
    }
    if topTitle == "Session" || topTitle == "会话" || topTitle == "工作阶段" {
      return parsed
    }
    fallbackAll.append(contentsOf: parsed)
  }
  return fallbackAll
}

private func isStartVoiceMenuTitle(_ title: String) -> Bool {
  let lower = title.lowercased()
  return lower == "start voice" || lower.contains("start voice") || title.contains("开始语音") || title.contains("开启语音")
}

private func isStopVoiceMenuTitle(_ title: String) -> Bool {
  let lower = title.lowercased()
  return lower == "stop voice" || lower.contains("stop voice") || title.contains("停止语音") || title.contains("结束语音")
}

private func isStopSessionMenuTitle(_ title: String) -> Bool {
  let lower = title.lowercased()
  return lower.contains("stop skydive") || lower.contains("hide composer") || title.contains("停止 skydive") || title.contains("隐藏")
}

/// Triggers the native assistant's `Session -> Start Voice` command via macOS Accessibility API
/// so it immediately opens live voice listening on our virtual microphone without AppleScript popups.
/// When `allowRebind` is true (initial start only) and the assistant was already listening on a
/// different (physical) mic, stops and restarts voice so it binds cleanly to `virtualDeviceId`.
private func triggerAssistantStartVoice(
  pid: pid_t,
  virtualDeviceId: AudioDeviceID,
  allowRebind: Bool
) -> Bool {
  let items = findAssistantSessionMenuItems(pid: pid)
  if let stopVoice = items.first(where: { isStopVoiceMenuTitle($0.title) && $0.enabled }) {
    if isDeviceRunningSomewhere(virtualDeviceId) || !allowRebind {
      return true
    }
    // Already listening on another mic before our start -> bounce Stop Voice once so it binds Mosen Virtual Audio.
    _ = AXUIElementPerformAction(stopVoice.element, kAXPressAction as CFString)
    usleep(280_000)
    let refreshed = findAssistantSessionMenuItems(pid: pid)
    if let startAfterStop = refreshed.first(where: { isStartVoiceMenuTitle($0.title) && $0.enabled }) {
      return AXUIElementPerformAction(startAfterStop.element, kAXPressAction as CFString) == .success
    }
    return false
  }
  if let startItem = items.first(where: { isStartVoiceMenuTitle($0.title) && $0.enabled }) {
    return AXUIElementPerformAction(startItem.element, kAXPressAction as CFString) == .success
  }
  return false
}

/// Cleanly stops live voice listening in the native assistant (and halts/hides the session on stop).
private func triggerAssistantStopVoice(pid: pid_t, emergency: Bool) {
  let items = findAssistantSessionMenuItems(pid: pid)
  if let stopVoice = items.first(where: { isStopVoiceMenuTitle($0.title) && $0.enabled }) {
    _ = AXUIElementPerformAction(stopVoice.element, kAXPressAction as CFString)
    usleep(120_000)
  }
  let refreshed = findAssistantSessionMenuItems(pid: pid)
  if emergency {
    if let stopAll = refreshed.first(where: { $0.title.lowercased().contains("stop skydive and hide") && $0.enabled })
      ?? refreshed.first(where: { $0.title.lowercased() == "stop skydive" && $0.enabled })
      ?? refreshed.first(where: { isStopSessionMenuTitle($0.title) && $0.enabled })
    {
      _ = AXUIElementPerformAction(stopAll.element, kAXPressAction as CFString)
    }
  } else if let hideItem = refreshed.first(where: { isStopSessionMenuTitle($0.title) && $0.enabled }) {
    _ = AXUIElementPerformAction(hideItem.element, kAXPressAction as CFString)
  }
}

private func ensureAssistantTypingMode(bundleId: String) -> AXUIElement? {
  guard let app = runningAssistantApp(bundleId: bundleId) else { return nil }
  let pid = app.processIdentifier
  if let existing = findAssistantTextInput(pid: pid) {
    return existing
  }
  guard AXIsProcessTrusted() else { return nil }
  DispatchQueue.main.sync {
    app.activate()
  }
  usleep(70_000)
  // Command+D switches the assistant into Typing mode so the Mac's physical mic stays silent.
  postKeyCombo(keyCode: 2, flags: .maskCommand)
  usleep(180_000)
  return findAssistantTextInput(pid: pid)
}

private func dispatchTextToAssistant(text: String, bundleId: String, appPath: String) -> Bool {
  let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
  guard !trimmed.isEmpty else { return false }

  var app = runningAssistantApp(bundleId: bundleId)
  if app == nil {
    let sem = DispatchSemaphore(value: 0)
    var launched = false
    launchAssistant(appPath: appPath) { ok, _ in
      launched = ok
      sem.signal()
    }
    _ = sem.wait(timeout: .now() + 2.0)
    guard launched else { return false }
    usleep(280_000)
    app = runningAssistantApp(bundleId: bundleId)
  }
  guard let targetApp = app else { return false }

  DispatchQueue.main.sync {
    targetApp.activate()
  }
  usleep(60_000)

  if let inputEl = ensureAssistantTypingMode(bundleId: bundleId) {
    AXUIElementSetAttributeValue(inputEl, kAXFocusedAttribute as CFString, kCFBooleanTrue)
    usleep(35_000)
  }

  var previousString: String?
  var changeCountAfterWrite = 0
  DispatchQueue.main.sync {
    let pb = NSPasteboard.general
    previousString = pb.string(forType: .string)
    pb.clearContents()
    pb.setString(trimmed, forType: .string)
    changeCountAfterWrite = pb.changeCount
  }

  // Command+V paste followed by Return to submit the spoken instruction.
  postKeyCombo(keyCode: 9, flags: .maskCommand)
  usleep(55_000)
  postKeyCombo(keyCode: 36)

  if let saved = previousString {
    DispatchQueue.main.asyncAfter(deadline: .now() + 0.22) {
      let pb = NSPasteboard.general
      if pb.changeCount == changeCountAfterWrite {
        pb.clearContents()
        pb.setString(saved, forType: .string)
      }
    }
  }
  return true
}

// MARK: - Bridge Session Controller

private final class BridgeController {
  let appPath: String
  let bundleId: String
  let stateFilePath: String?
  let preferredDevice: String?

  private var active = false
  private var startingVirtualMic = false
  private var startGeneration = 0
  private var preRollChunks: [(Data, Int)] = []
  private var muted = false
  private var activeTransportMode: String?
  private var originalInputUid: String?
  private var virtualDevice: AudioDeviceInfo?
  private var player: VirtualMicPlayer?
  private var watchTimer: DispatchSourceTimer?
  private let queue = DispatchQueue(label: "mosen.voice-bridge.controller")
  private let startQueue = DispatchQueue(label: "mosen.voice-bridge.startup", qos: .userInteractive)

  init(appPath: String, bundleId: String, stateFilePath: String?, preferredDevice: String?) {
    self.appPath = appPath
    self.bundleId = bundleId
    self.stateFilePath = stateFilePath
    self.preferredDevice = preferredDevice
  }

  func emitCurrentState(reason: String? = nil, message: String? = nil) {
    let resolvedPath = resolveInstalledAssistantAppPath(configuredPath: appPath, bundleId: bundleId)
    let appInstalled = resolvedPath != nil
    let vdev = (active && activeTransportMode == "virtual_mic" ? virtualDevice : nil)
      ?? findVirtualLoopbackDevice(preferredName: preferredDevice)
    let running = isAssistantRunning(bundleId: bundleId)
    let osMajor = ProcessInfo.processInfo.operatingSystemVersion.majorVersion
    let supportedOs = osMajor >= 26
    let transportMode = active ? (activeTransportMode ?? (vdev != nil ? "virtual_mic" : "text_fallback"))
      : (vdev != nil ? "virtual_mic" : "text_fallback")
    var resolvedReason = reason
    if resolvedReason == nil {
      if !supportedOs {
        resolvedReason = "unsupported_os"
      } else if !appInstalled {
        resolvedReason = "assistant_missing"
      }
    }
    var payload: [String: Any] = [
      "type": "state",
      "available": supportedOs && appInstalled,
      "active": active,
      "muted": muted,
      "assistantRunning": running,
      "transportMode": transportMode,
      "osMajor": osMajor,
      "appInstalled": appInstalled,
      "virtualMicReady": vdev != nil,
    ]
    if let name = vdev?.name {
      payload["virtualMicName"] = name
    }
    if let resolvedReason {
      payload["reason"] = resolvedReason
    }
    if let message {
      payload["message"] = message
    }
    emitJson(payload)
  }

  func handleStart(initialMuted: Bool) {
    queue.async { [weak self] in
      guard let self else { return }
      let osMajor = ProcessInfo.processInfo.operatingSystemVersion.majorVersion
      if osMajor < 26 {
        self.emitCurrentState(reason: "unsupported_os", message: "需要 macOS 26 及以上系统")
        return
      }
      guard let resolvedAppPath = resolveInstalledAssistantAppPath(
        configuredPath: self.appPath,
        bundleId: self.bundleId
      ) else {
        self.emitCurrentState(reason: "assistant_missing", message: "未在电脑上检测到本机语音控屏助手")
        return
      }

      let vdev = findVirtualLoopbackDevice(preferredName: self.preferredDevice)

      if self.startingVirtualMic {
        self.muted = initialMuted
        return
      }

      if self.active {
        // Hot-upgrade from text_fallback to virtual_mic if the driver just became available.
        if self.activeTransportMode == "text_fallback", let upgradedDev = vdev {
          self.stopInternalLocked(emergency: false)
          self.startVirtualMicLocked(vdev: upgradedDev, appPath: resolvedAppPath, initialMuted: initialMuted)
          return
        }
        self.muted = initialMuted
        self.player?.setMuted(initialMuted)
        self.emitCurrentState()
        return
      }

      if let vdev {
        self.startVirtualMicLocked(vdev: vdev, appPath: resolvedAppPath, initialMuted: initialMuted)
      } else {
        self.startTextFallbackLocked(appPath: resolvedAppPath, initialMuted: initialMuted)
      }
    }
  }

  private func startVirtualMicLocked(vdev: AudioDeviceInfo, appPath resolvedAppPath: String, initialMuted: Bool) {
    // 0. Accessibility permission is required to press `Session -> Start Voice` reliably.
    //    Report honestly instead of pretending to connect to a silent assistant.
    if !AXIsProcessTrusted() {
      self.emitCurrentState(
        reason: "permission_denied",
        message: "请在 Mac「系统设置 → 隐私与安全性 → 辅助功能」中重新开启 Mosen 后重试"
      )
      return
    }

    // 1. Save current system default input UID and switch to the virtual mic FIRST so that when
    //    the assistant starts voice capture, it binds directly to Mosen Virtual Audio.
    if let currentId = getDefaultInputDeviceId(),
      let currentUid = getDeviceStringProperty(currentId, kAudioDevicePropertyDeviceUID),
      currentUid != vdev.uid
    {
      self.originalInputUid = currentUid
      saveOriginalInputUid(currentUid, to: self.stateFilePath)
    }

    guard setDefaultInputDeviceId(vdev.id) else {
      self.restoreMicLocked()
      self.emitCurrentState(reason: "error", message: "无法切换虚拟麦克风设备")
      return
    }

    self.startGeneration += 1
    let myGen = self.startGeneration
    self.virtualDevice = vdev
    self.player = nil
    self.active = false
    self.startingVirtualMic = true
    self.preRollChunks.removeAll(keepingCapacity: true)
    self.muted = initialMuted
    self.activeTransportMode = "virtual_mic"

    let bundleId = self.bundleId
    startQueue.async { [weak self] in
      guard let self else { return }

      // 2. Ensure the assistant app is running without bouncing an already-running instance.
      var app = runningAssistantApp(bundleId: bundleId)
      if app == nil {
        let sem = DispatchSemaphore(value: 0)
        var launchOk = false
        var launchErr: String?
        launchAssistant(appPath: resolvedAppPath) { ok, err in
          launchOk = ok
          launchErr = err
          sem.signal()
        }
        _ = sem.wait(timeout: .now() + 4.0)
        if !launchOk {
          self.queue.async {
            guard self.startGeneration == myGen else { return }
            self.stopInternalLocked(emergency: false)
            self.emitCurrentState(reason: "error", message: launchErr ?? "无法唤起本机语音控屏助手")
          }
          return
        }
        for _ in 0..<25 {
          if let found = runningAssistantApp(bundleId: bundleId) {
            app = found
            break
          }
          usleep(100_000)
        }
      }

      guard let targetApp = app else {
        self.queue.async {
          guard self.startGeneration == myGen else { return }
          self.stopInternalLocked(emergency: false)
          self.emitCurrentState(reason: "error", message: "未检测到正在运行的语音控屏助手")
        }
        return
      }

      // 3. Trigger `Session -> Start Voice` via macOS Accessibility API and verify the assistant
      //    ACTUALLY opens `Mosen Virtual Audio` (`isRunningSomewhere == true`).
      let pid = targetApp.processIdentifier
      var triggered = false
      for attempt in 0..<14 {
        if self.isGenerationCancelled(myGen) { return }
        if triggerAssistantStartVoice(
          pid: pid,
          virtualDeviceId: vdev.id,
          allowRebind: attempt == 0
        ) {
          triggered = true
          break
        }
        if attempt == 2 {
          DispatchQueue.main.sync {
            targetApp.activate()
          }
        }
        usleep(120_000)
      }

      var micOpened = false
      if triggered {
        for tick in 0..<100 {
          if self.isGenerationCancelled(myGen) { return }
          if isDeviceRunningSomewhere(vdev.id) {
            micOpened = true
            // Give CoreAudio 90ms to finalize sample rate negotiation before opening output AUHAL.
            usleep(90_000)
            break
          }
          // Only re-press if `Start Voice` is STILL enabled (never cancel an in-flight `Stop Voice` startup).
          if tick == 45 {
            _ = triggerAssistantStartVoice(pid: pid, virtualDeviceId: vdev.id, allowRebind: false)
          }
          usleep(60_000)
        }
      }

      if !micOpened {
        self.queue.async {
          guard self.startGeneration == myGen else { return }
          self.stopInternalLocked(emergency: false)
          self.emitCurrentState(
            reason: "error",
            message: "电脑端语音助手未进入聆听状态，请确认已登录并开启辅助功能权限后重试"
          )
        }
        return
      }

      // 4. Start VirtualMicPlayer matched to the assistant's live negotiated sample rate, flush any
      //    early pre-roll audio captured during lock-in, and emit authoritative `active: true`.
      self.queue.async { [weak self] in
        guard let self, self.startGeneration == myGen else { return }
        let liveRate = getDeviceSampleRate(vdev.id)
        let liveDev = AudioDeviceInfo(
          id: vdev.id,
          uid: vdev.uid,
          name: vdev.name,
          transportType: vdev.transportType,
          inputChannels: vdev.inputChannels,
          outputChannels: vdev.outputChannels,
          sampleRate: liveRate
        )
        let newPlayer = VirtualMicPlayer(device: liveDev)
        newPlayer.setMuted(self.muted)
        guard newPlayer.start() else {
          self.stopInternalLocked(emergency: false)
          self.emitCurrentState(reason: "error", message: "无法启动虚拟麦克风音频通道")
          return
        }
        for (chunk, rate) in self.preRollChunks {
          newPlayer.pushPcm16Mono(chunk, sampleRate: rate)
        }
        self.preRollChunks.removeAll(keepingCapacity: false)
        self.virtualDevice = liveDev
        self.player = newPlayer
        self.startingVirtualMic = false
        self.active = true
        self.startWatcherLocked()
        self.emitCurrentState()
      }
    }
  }

  private func isGenerationCancelled(_ gen: Int) -> Bool {
    return queue.sync { self.startGeneration != gen }
  }

  private func startTextFallbackLocked(appPath resolvedAppPath: String, initialMuted: Bool) {
    self.startGeneration += 1
    let myGen = self.startGeneration
    self.virtualDevice = nil
    self.player = nil
    self.startingVirtualMic = false
    self.preRollChunks.removeAll(keepingCapacity: false)
    self.active = true
    self.muted = initialMuted
    self.activeTransportMode = "text_fallback"
    self.startWatcherLocked()

    launchAssistant(appPath: resolvedAppPath) { [weak self] ok, errMsg in
      guard let self else { return }
      self.queue.async {
        guard self.startGeneration == myGen else { return }
        if !ok {
          self.stopInternalLocked(emergency: false)
          self.emitCurrentState(reason: "error", message: errMsg ?? "无法唤起本机语音控屏助手")
          return
        }
        // Wait briefly for the assistant window to materialize, then switch to Typing mode
        // so the Mac's physical microphone never listens to background room audio.
        usleep(240_000)
        if self.active && self.activeTransportMode == "text_fallback" {
          _ = ensureAssistantTypingMode(bundleId: self.bundleId)
        }
        self.emitCurrentState()
      }
    }
  }

  func handleMute(_ nextMuted: Bool) {
    queue.async { [weak self] in
      guard let self, self.active || self.startingVirtualMic else { return }
      self.muted = nextMuted
      if nextMuted {
        self.preRollChunks.removeAll(keepingCapacity: false)
      }
      self.player?.setMuted(nextMuted)
      if self.active {
        self.emitCurrentState()
      }
    }
  }

  func handleAudio(pcmBase64: String, sampleRate: Int) {
    guard let data = Data(base64Encoded: pcmBase64) else { return }
    queue.async { [weak self] in
      guard let self, !self.muted, self.activeTransportMode == "virtual_mic" else { return }
      if self.active {
        self.player?.pushPcm16Mono(data, sampleRate: sampleRate)
      } else if self.startingVirtualMic {
        // Keep a rolling ~480ms pre-roll buffer while the assistant finishes opening the virtual mic
        // so words spoken right at the lock-in transition are never clipped.
        if self.preRollChunks.count >= 12 {
          self.preRollChunks.removeFirst()
        }
        self.preRollChunks.append((data, sampleRate))
      }
    }
  }

  func handleText(_ text: String) {
    queue.async { [weak self] in
      guard let self, self.active, !self.muted else { return }
      let resolvedPath = resolveInstalledAssistantAppPath(configuredPath: self.appPath, bundleId: self.bundleId) ?? self.appPath
      _ = dispatchTextToAssistant(text: text, bundleId: self.bundleId, appPath: resolvedPath)
    }
  }

  func handleStop(emergency: Bool) {
    queue.async { [weak self] in
      guard let self else { return }
      self.stopInternalLocked(emergency: emergency)
      self.emitCurrentState()
    }
  }

  func shutdownSync() {
    queue.sync {
      self.stopInternalLocked(emergency: false)
    }
  }

  private func startWatcherLocked() {
    watchTimer?.cancel()
    let timer = DispatchSource.makeTimerSource(queue: queue)
    timer.schedule(deadline: .now() + 1.2, repeating: 1.5)
    var lastRunning = isAssistantRunning(bundleId: bundleId)
    timer.setEventHandler { [weak self] in
      guard let self, self.active else { return }
      let nowRunning = isAssistantRunning(bundleId: self.bundleId)
      if nowRunning != lastRunning {
        lastRunning = nowRunning
        self.emitCurrentState()
      }
    }
    watchTimer = timer
    timer.resume()
  }

  private func restoreMicLocked() {
    let savedUid = originalInputUid ?? readSavedOriginalInputUid(from: stateFilePath)
    if let uid = savedUid {
      _ = restoreInputDevice(uid: uid)
    }
    originalInputUid = nil
    removeSavedInputState(at: stateFilePath)
  }

  private func stopInternalLocked(emergency: Bool) {
    let wasEngaged = active || startingVirtualMic
    let prevMode = activeTransportMode
    startGeneration += 1
    startingVirtualMic = false
    preRollChunks.removeAll(keepingCapacity: false)
    active = false
    muted = false
    activeTransportMode = nil
    watchTimer?.cancel()
    watchTimer = nil
    player?.stop()
    player = nil
    virtualDevice = nil
    if (emergency || wasEngaged), let runningApp = runningAssistantApp(bundleId: bundleId) {
      triggerAssistantStopVoice(pid: runningApp.processIdentifier, emergency: emergency)
      if emergency {
        sendDoubleEscapeStop()
      }
      usleep(120_000)
    } else if emergency {
      sendDoubleEscapeStop()
    }
    if prevMode == "virtual_mic" || originalInputUid != nil {
      restoreMicLocked()
    }
  }
}

// MARK: - CLI Argument Parsing & Entrypoint

private func parseArgValue(_ flag: String, in args: [String]) -> String? {
  guard let idx = args.firstIndex(of: flag), idx + 1 < args.count else { return nil }
  return args[idx + 1]
}

private func runMain() {
  signal(SIGPIPE, SIG_IGN)
  let args = CommandLine.arguments
  let appPath = parseArgValue("--app-path", in: args) ?? ""
  let bundleId = parseArgValue("--bundle-id", in: args) ?? ""
  let stateFilePath = parseArgValue("--state-file", in: args)
  let preferredDevice = parseArgValue("--device", in: args) ?? ProcessInfo.processInfo.environment["MOSEN_VOICE_BRIDGE_DEVICE"]

  if args.contains("--restore") {
    var restored = false
    if let uid = readSavedOriginalInputUid(from: stateFilePath) {
      restored = restoreInputDevice(uid: uid)
      removeSavedInputState(at: stateFilePath)
    }
    emitJson(["type": "restored", "restored": restored])
    return
  }

  let controller = BridgeController(
    appPath: appPath,
    bundleId: bundleId,
    stateFilePath: stateFilePath,
    preferredDevice: preferredDevice
  )

  if args.contains("--probe") {
    controller.emitCurrentState()
    return
  }

  // Ensure unexpected termination still restores the user's original microphone.
  let sigQueue = DispatchQueue(label: "mosen.voice-bridge.signals")
  signal(SIGINT, SIG_IGN)
  signal(SIGTERM, SIG_IGN)
  let intSource = DispatchSource.makeSignalSource(signal: SIGINT, queue: sigQueue)
  let termSource = DispatchSource.makeSignalSource(signal: SIGTERM, queue: sigQueue)
  let handleTermination = {
    controller.shutdownSync()
    exit(0)
  }
  intSource.setEventHandler(handler: handleTermination)
  termSource.setEventHandler(handler: handleTermination)
  intSource.resume()
  termSource.resume()

  // Do NOT emit an unsolicited `active: false` snapshot on boot: the parent controller
  // writes `{"type":"start"}` immediately after spawn, and an eager idle snapshot races
  // with optimistic activation on remote viewers. State is emitted on explicit `probe`,
  // `start`, `mute`, `stop`, and assistant lifecycle changes.

  // Read line-delimited JSON commands from stdin until EOF.
  DispatchQueue.global(qos: .userInteractive).async {
    while let line = readLine(strippingNewline: true) {
      let trimmed = line.trimmingCharacters(in: .whitespacesAndNewlines)
      if trimmed.isEmpty { continue }
      guard let data = trimmed.data(using: .utf8),
        let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
        let type = obj["type"] as? String
      else { continue }

      switch type {
      case "probe":
        controller.emitCurrentState()
      case "start":
        let initialMuted = (obj["muted"] as? Bool) ?? false
        controller.handleStart(initialMuted: initialMuted)
      case "mute":
        let nextMuted = (obj["muted"] as? Bool) ?? false
        controller.handleMute(nextMuted)
      case "audio":
        if let pcmBase64 = obj["pcmBase64"] as? String {
          let rate = (obj["sampleRate"] as? Int) ?? 16_000
          controller.handleAudio(pcmBase64: pcmBase64, sampleRate: rate)
        }
      case "text":
        if let text = obj["text"] as? String {
          controller.handleText(text)
        }
      case "stop":
        let emergency = (obj["emergency"] as? Bool) ?? false
        controller.handleStop(emergency: emergency)
      default:
        break
      }
    }
    // Stdin closed (parent Electron exited or crashed) -> restore original mic immediately.
    controller.shutdownSync()
    exit(0)
  }

  dispatchMain()
}

runMain()
