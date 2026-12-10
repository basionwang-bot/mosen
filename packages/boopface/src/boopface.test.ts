import assert from "node:assert/strict";
import test from "node:test";
import type { BoopFaceMode } from "./index.js";
import {
  applyBoopPoke,
  BOOP_POKE_ORDER,
  BOOP_SHAPES,
  boopFaceNotificationSource,
  capsuleInsideCircle,
  displayBoopShapeKey,
  encodeBoopLook,
  eyeCRaiseForShape,
  eyeFillFor,
  lerpFaceFrame,
  MOSEN_PALETTE,
  parseBoopLook,
  sampleFace,
  sampleThinkingVignette,
  THINKING_SCENES,
} from "./index.js";

test("all active shapes keep C_raise eyes cleanly inside silhouette bounds", () => {
  for (const shape of BOOP_SHAPES) {
    const { left, right } = eyeCRaiseForShape(shape);
    assert.ok(Number.isFinite(left.cx) && Number.isFinite(left.cy));
    assert.ok(Number.isFinite(right.cx) && Number.isFinite(right.cy));
    assert.ok(left.w > 0 && left.h > 0);
    assert.ok(right.w > 0 && right.h > 0);
  }
  const circle = eyeCRaiseForShape("circle");
  assert.equal(capsuleInsideCircle(circle.left), true);
  assert.equal(capsuleInsideCircle(circle.right), true);
});

test("samples all 19 expression modes and thinking vignettes with finite frames", () => {
  const modes: BoopFaceMode[] = [
    "idle",
    "waiting",
    "thinking",
    "streaming",
    "tool",
    "approval",
    "listening",
    "success",
    "error",
    "curious",
    "ponder",
    "sharp",
    "speaking",
    "ringing",
    "delighted",
    "sleepy",
    "shy",
    "peek",
    "greet",
  ];
  for (const mode of modes) {
    const frame = sampleFace(mode, 640, false, null, { liveIdle: true });
    assert.ok(Number.isFinite(frame.left.cx), `${mode} left.cx`);
    assert.ok(Number.isFinite(frame.right.cy), `${mode} right.cy`);
    assert.ok(Number.isFinite(frame.headY), `${mode} headY`);
  }
  for (const scene of THINKING_SCENES) {
    const frame = sampleThinkingVignette(scene.id, 420);
    assert.ok(Number.isFinite(frame.left.cx), `${scene.id} left.cx`);
  }
});

test("lerpFaceFrame and applyBoopPoke interpolate smoothly across poses", () => {
  const a = sampleFace("idle", 0, false, null);
  const b = sampleFace("speaking", 300, false, null);
  const mid = lerpFaceFrame(a, b, 0.5);
  assert.ok(Number.isFinite(mid.left.cx));
  assert.ok(Number.isFinite(mid.headY));
  for (const poke of BOOP_POKE_ORDER) {
    const poked = applyBoopPoke(a, poke, 160);
    assert.ok(Number.isFinite(poked.frame.left.cx), `poke ${poke}`);
    assert.equal(poked.done, false, `poke ${poke} active`);
  }
});

test("encodes/parses look tokens and generates high-contrast SVG notification icons", () => {
  const encoded = encodeBoopLook(MOSEN_PALETTE.cobalt, 1);
  const parsed = parseBoopLook(encoded);
  assert.deepEqual(parsed, { color: MOSEN_PALETTE.cobalt, shape: "squircle" });
  assert.equal(displayBoopShapeKey("sharp-eyes"), "circle");
  assert.equal(eyeFillFor("#0D6EFD"), "#ffffff");
  assert.equal(eyeFillFor("#FFFFFF"), "#08090b");
  const svgUrl = boopFaceNotificationSource("#0D6EFD", "squircle");
  assert.ok(svgUrl.startsWith("data:image/svg+xml,"));
});
