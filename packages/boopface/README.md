# `@mosen/boopface`

Zero-dependency, 60fps cross-platform AI partner expression & silhouette engine used across Mosen Web (SVG), Desktop, iOS/Android (React Native SVG / Skia), Android Phone Terminal (Jetpack Compose Canvas), and ESP32 desk gadgets.

## Features

- **19 live agent states**: `idle`, `waiting`, `thinking` (6 randomized vignettes), `streaming`, `tool`, `approval`, `listening`, `speaking`, `ringing`, `success`, `error`, `curious`, `ponder`, `sharp`, `delighted`, `sleepy`, `shy`, `peek`, `greet`.
- **16 partner silhouettes**: `circle`, `squircle`, `cloud`, `bean`, `blob`, `mochi`, `stone`, `platform`, `cat`, `clover`, `star`, `bot`, `spark`, `sun`, `biscuit`.
- **Smooth frame interpolation & poke easter eggs**: `lerpFaceFrame()` and `applyBoopPoke()` for fluid transitions and tap interactions.
- **Zero dependencies**: Pure math and vector geometry — runs identically in browsers, React Native, Node.js SSR, and embedded ports.

## Quick Usage

```ts
import { boopFaceNotificationSource, eyeFillFor, MOSEN_PALETTE, sampleFace } from "@mosen/boopface";

// Sample a frame at 60fps for SVG / Canvas / Compose rendering
const frame = sampleFace("thinking", performance.now(), false, null, {
  thinkingScene: "magnify",
});

// Generate an inline SVG data URL for notifications or badges
const iconDataUrl = boopFaceNotificationSource(MOSEN_PALETTE.cobalt, "squircle");
const eyeColor = eyeFillFor(MOSEN_PALETTE.cobalt); // "#ffffff"
```

## Attribution & License

Licensed under [Apache-2.0](../../LICENSE). Includes geometry & animation curves adapted from BoopFace v0.8.0 (MIT) — see [NOTICE.md](./NOTICE.md).
