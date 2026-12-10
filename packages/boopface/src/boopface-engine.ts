/**
 * Geometry, poses, easing and timings ported from BoopFace v0.8.0
 * (https://github.com/CX-ArtLab/BoopFace, MIT, Copyright 2026 CX ART Lab).
 *
 * Values match src/boopface-core.js, boopface-geometry.js,
 * boopface-waiting.js and boopface-failure.js. See NOTICE.md for Mosen
 * adaptations.
 */

import { BOOP_HEAD_DRAW } from "./boopface-art.js";
import type { BoopCapsuleEyeLayout } from "./boopface-eyes.js";
import {
  BOOP_SHAPE_EYE_Y,
  EYE_C_RAISE_LEFT,
  EYE_C_RAISE_RIGHT,
  openCapsuleLids,
  scaleLidY,
} from "./boopface-eyes.js";
import { MOSEN_BOOP_SHAPE_KEYS } from "./shapes.js";

export const VIEWBOX = { x: 24, y: 24, width: 192, height: 192 } as const;
export const VIEWBOX_STR = "24 24 192 192";
export const HEAD_CX = 120;
export const HEAD_CY = 120;
/** Matches the visible squircle width (188) so both shapes fill the same slot. */
export const CIRCLE_RADIUS = 94;
export const BOOP_SHAPES = MOSEN_BOOP_SHAPE_KEYS;
export type BoopFaceShape = (typeof BOOP_SHAPES)[number];

export type HeadDraw =
  | { type: "circle"; cx: number; cy: number; r: number }
  | { type: "path"; d: string; scale?: number; shift?: number };
export const SVG_SIZE = 240;
export const HEAD_SCALE = 0.94;
export const HEAD_SHIFT = 7.2;
export const EYE_LEFT_X = 86;
export const EYE_RIGHT_X = 154;
export const EYE_Y = 126;
export const DEFAULT_SIZE = 112;
export const WAITING_CYCLE = 3200;
export const SUCCESS_MORPH_MS = 220;
export const SUCCESS_BOB_MS = 620;
export const SUCCESS_BOB_AMP = 8;
export const SUCCESS_HEAD_MS = 760;
export const SUCCESS_HEAD_AMP = -2.4;
export const SUCCESS_HOLD_BEFORE_IDLE_MS = 980;
export const RETURN_TO_IDLE_MS = 520;
export const ERROR_MORPH_MS = 320;
export const FAILURE_HEAD_DROP = 5.5;
export const FAILURE_EYE_DROP = 4.8;
export const FAILURE_HEAD_DOWN_MS = 720;
export const FAILURE_HOLD_MS = 720;
export const FAILURE_RECOVER_MS = 520;

/** Canonical artwork and eye offsets are shared with static avatars. */
export const HEAD_DRAW: Record<BoopFaceShape, HeadDraw> = BOOP_HEAD_DRAW;
export const SHAPE_EYE_Y = BOOP_SHAPE_EYE_Y;

/**
 * Mosen (decision 79) + Expression Suite:
 * idle is still with a glance right (with optional live breathing/glances on hero surfaces);
 * thinking rotates across randomized vignettes (line-by-line reading, magnifying glass,
 * ponder, compare/eureka, sharp scan, wave hop); streaming squints and scans; running tools
 * wraps the eyes round the head; approval looks up, blinks once slowly and holds; plus rich
 * conversational, call, and easter-egg expressions.
 */
export type BoopFaceMode =
  | "idle"
  | "waiting"
  | "thinking"
  | "streaming"
  | "tool"
  | "approval"
  | "listening"
  | "success"
  | "error"
  | "curious"
  | "ponder"
  | "sharp"
  | "speaking"
  | "ringing"
  | "delighted"
  | "sleepy"
  | "shy"
  | "peek"
  | "greet";

/** Modes that loop until the state changes. */
export const LOOPING_BOOP_MODES: readonly BoopFaceMode[] = [
  "waiting",
  "thinking",
  "streaming",
  "tool",
  "listening",
  "curious",
  "ponder",
  "sharp",
  "speaking",
  "ringing",
  "delighted",
  "sleepy",
  "shy",
  "peek",
];

export type ThinkingSceneId =
  | "reading"
  | "magnify"
  | "ponder_mull"
  | "compare"
  | "sharp_scan"
  | "wave_hop";

export type ThinkingSceneMeta = {
  id: ThinkingSceneId;
  duration: number;
};

/** 6 randomized thinking vignettes so the highest-frequency wait state stays playful and fresh. */
export const THINKING_SCENES: readonly ThinkingSceneMeta[] = [
  { id: "reading", duration: 3900 },
  { id: "magnify", duration: 4300 },
  { id: "ponder_mull", duration: 3500 },
  { id: "compare", duration: 3400 },
  { id: "sharp_scan", duration: 3200 },
  { id: "wave_hop", duration: 2800 },
];

export function thinkingSceneDuration(sceneId: ThinkingSceneId): number {
  const found = THINKING_SCENES.find((s) => s.id === sceneId);
  return found ? found.duration : 3600;
}

/** Pick the next randomized thinking scene without repeating the immediately preceding one. */
export function pickNextThinkingScene(
  previous?: ThinkingSceneId | null,
  randomFn: () => number = Math.random,
): ThinkingSceneId {
  const pool = previous ? THINKING_SCENES.filter((s) => s.id !== previous) : THINKING_SCENES;
  const idx = Math.floor(clamp(randomFn(), 0, 0.999999) * pool.length);
  return pool[idx]?.id ?? "reading";
}

export type BoopPokeId = "wink" | "curious" | "happy" | "spin" | "sharp";

export const BOOP_POKE_ORDER: readonly BoopPokeId[] = ["wink", "curious", "happy", "spin", "sharp"];

export const BOOP_POKE_DURATIONS: Readonly<Record<BoopPokeId, number>> = {
  wink: 860,
  curious: 1050,
  happy: 960,
  spin: 1120,
  sharp: 1020,
};

export type FaceProp =
  | { kind: "loupe"; x: number; y: number; alpha: number; scale: number }
  | { kind: "book"; alpha: number; activeLine: number; lineProgress: number }
  | { kind: "spark"; alpha: number; scale: number }
  | { kind: "celebrate_sparks"; alpha: number; phase: number };

export const GREET_DURATION_MS = 1350;

export type EyePose = {
  w: number;
  h: number;
  rx: number;
  topY: number;
  bottomY: number;
  topAL: number;
  topAR: number;
  bottomAL: number;
  bottomAR: number;
  scale: number;
};

export const POSES: Record<"idle" | "happy" | "sad", EyePose> = {
  idle: {
    w: 54,
    h: 58,
    rx: 27,
    topY: -36,
    bottomY: 36,
    topAL: 0,
    topAR: 0,
    bottomAL: 0,
    bottomAR: 0,
    scale: 1,
  },
  happy: {
    w: 58,
    h: 58,
    rx: 29,
    topY: -36,
    bottomY: 0,
    topAL: 0,
    topAR: 0,
    bottomAL: 0,
    bottomAR: 0,
    scale: 1,
  },
  sad: {
    w: 58,
    h: 58,
    rx: 29,
    topY: -5,
    bottomY: 36,
    // Same-direction droop, not mirrored lid angles (those read as angry brows
    // once the whole capsule already rotates together).
    topAL: 0,
    topAR: 0,
    bottomAL: 0,
    bottomAR: 0,
    scale: 1,
  },
};

export function clamp(value: number, min: number, max: number): number {
  return Math.max(min, Math.min(max, value));
}

export function lerp(a: number, b: number, t: number): number {
  return a + (b - a) * t;
}

export function smooth01(value: number): number {
  const t = clamp(value, 0, 1);
  return t * t * (3 - 2 * t);
}

export function easeOutQuint(t: number): number {
  return 1 - (1 - clamp(t, 0, 1)) ** 5;
}

export function easeInOutCubic(t: number): number {
  const x = clamp(t, 0, 1);
  return x < 0.5 ? 4 * x * x * x : 1 - (-2 * x + 2) ** 3 / 2;
}

/** Cubic bezier unit easing. Matches the WAAPI curves in BoopFace. */
export function cubicBezier(x1: number, y1: number, x2: number, y2: number, x: number): number {
  const t = clamp(x, 0, 1);
  if (t === 0 || t === 1) return t;
  let guess = t;
  for (let i = 0; i < 6; i += 1) {
    const u = 1 - guess;
    const current = 3 * u * u * guess * x1 + 3 * u * guess * guess * x2 + guess * guess * guess;
    const dx = 3 * u * u * x1 + 6 * u * guess * (x2 - x1) + 3 * guess * guess * (1 - x2);
    if (Math.abs(dx) < 1e-6) break;
    guess = clamp(guess - (current - t) / dx, 0, 1);
  }
  const u = 1 - guess;
  return 3 * u * u * guess * y1 + 3 * u * guess * guess * y2 + guess * guess * guess;
}

export function mixPose(a: EyePose, b: EyePose, t: number): EyePose {
  const k = clamp(t, 0, 1);
  return {
    w: lerp(a.w, b.w, k),
    h: lerp(a.h, b.h, k),
    rx: lerp(a.rx, b.rx, k),
    topY: lerp(a.topY, b.topY, k),
    bottomY: lerp(a.bottomY, b.bottomY, k),
    topAL: lerp(a.topAL, b.topAL, k),
    topAR: lerp(a.topAR, b.topAR, k),
    bottomAL: lerp(a.bottomAL, b.bottomAL, k),
    bottomAR: lerp(a.bottomAR, b.bottomAR, k),
    scale: lerp(a.scale, b.scale, k),
  };
}

export type Orbit = {
  leftX: number;
  rightX: number;
  leftSX: number;
  leftSY: number;
  rightSX: number;
  rightSY: number;
};

/** Waiting-spin: two horizontal orbits per 3.2s cycle (BoopFace R43). */
export function waitingOrbit(t: number): Orbit {
  const angle = t * Math.PI * 4;
  const cosA = Math.cos(angle);
  const sinA = Math.sin(angle);
  const foreshorten = 0.72 + 0.28 * Math.abs(cosA);
  const leftDepth = 1 + 0.08 * sinA;
  const rightDepth = 1 - 0.08 * sinA;
  return {
    leftX: 120 - 34 * cosA,
    rightX: 120 + 34 * cosA,
    leftSX: foreshorten * leftDepth,
    leftSY: leftDepth,
    rightSX: foreshorten * rightDepth,
    rightSY: rightDepth,
  };
}

export function successHeadY(elapsed: number): number {
  const p = cubicBezier(0.16, 1, 0.3, 1, clamp(elapsed / SUCCESS_HEAD_MS, 0, 1));
  if (p < 0.42) return lerp(0, SUCCESS_HEAD_AMP, p / 0.42);
  return lerp(SUCCESS_HEAD_AMP, 0, (p - 0.42) / 0.58);
}

export function successEyeBob(elapsed: number): number {
  const t = clamp(elapsed / SUCCESS_BOB_MS, 0, 1);
  const cycles = 2;
  return Math.sin(t * Math.PI * cycles * 2) * SUCCESS_BOB_AMP * (1 - 0.38 * t);
}

export function failureDropProgress(elapsed: number, hold: boolean): number {
  if (elapsed <= 0) return 0;
  if (elapsed < FAILURE_HEAD_DOWN_MS) {
    return smooth01(elapsed / FAILURE_HEAD_DOWN_MS);
  }
  if (hold) return 1;
  if (elapsed < FAILURE_HEAD_DOWN_MS + FAILURE_HOLD_MS) return 1;
  const recoverElapsed = elapsed - FAILURE_HEAD_DOWN_MS - FAILURE_HOLD_MS;
  if (recoverElapsed < FAILURE_RECOVER_MS) {
    return 1 - smooth01(recoverElapsed / FAILURE_RECOVER_MS);
  }
  return 0;
}

/** Thinking: BoopFace "wave" — the eyes hop up and down in turn (1.1s per hop pair). */
export const THINKING_CYCLE = 1100;
const THINKING_AMP = 10;
const THINKING_OFFSET = 0.7;
/** Streaming: a slight rounded squint scanning slowly left and right (adapted from BoopFace inspect). */
export const STREAMING_CYCLE = 3200;
const STREAMING_SCAN = 14;
// Keep lids tangent to the capsule tips so streaming preserves full organic rounded corners
// (the focused squint comes from gentle vertical compression `sy: 0.76`, not harsh flat cuts).
const STREAMING_LIDS = { top: -28.8, bottom: 29.0 };
/** Tools: BoopFace "wrap" — the eyes slide off one side of the head and come back from the other. */
export const TOOL_CYCLE = 2400;
const WRAP_RADIUS = 85;
const WRAP_EYE_ANGLE = Math.asin(34 / WRAP_RADIUS);
const WRAP_HALF_WIDTH = 27 / Math.cos(WRAP_EYE_ANGLE);
const WRAP_FRAMES: readonly [number, number, readonly [number, number, number, number] | null][] = [
  [0, 0, null],
  [
    834,
    -Math.PI / 2 + WRAP_EYE_ANGLE,
    [0.6123122262631361, 0, 0.8763337613684284, 0.3403039133642485],
  ],
  [996, -Math.PI / 2 - WRAP_EYE_ANGLE, null],
  [1260, (-3 * Math.PI) / 2 + WRAP_EYE_ANGLE, null],
  [1390, (-3 * Math.PI) / 2 - WRAP_EYE_ANGLE, null],
  [2400, -2 * Math.PI, [0.16771539711108435, 0.7245980352977247, 0.32366613843706765, 1]],
];
/** Approval: look up, one slow blink, then hold (settles after APPROVAL_SETTLE_MS). */
const APPROVAL_LOOK_MS = 360;
const APPROVAL_BLINK_AT = 700;
const APPROVAL_CLOSE_MS = 240;
const APPROVAL_SHUT_MS = 110;
const APPROVAL_OPEN_MS = 320;
const APPROVAL_LIFT = 10;
export const APPROVAL_SETTLE_MS =
  APPROVAL_BLINK_AT + APPROVAL_CLOSE_MS + APPROVAL_SHUT_MS + APPROVAL_OPEN_MS;
/** Listening: tilt head gently to one side, gaze slightly down toward the speaker, breathe & blink. */
export const LISTENING_CYCLE = 3400;
export const LISTENING_HEAD_TILT_DEG = -11;
const LISTENING_HEAD_SWAY_DEG = 1.6;
const LISTENING_HEAD_Y = 2.4;
const LISTENING_EYE_DX = -4.5;
const LISTENING_EYE_DY = 5.5;
const LISTENING_BLINK_AT = 2350;
const LISTENING_CLOSE_MS = 130;
const LISTENING_SHUT_MS = 60;
const LISTENING_OPEN_MS = 170;
/** How long a looping mode takes to ease in from the resting glance. */
const ENTER_MS = 240;

function wrapEyeHeight(width: number): number {
  const side = clamp(1 - width / 54, 0, 1);
  return 58 - 18 * side * side * (3 - 2 * side);
}

function wrapEyeX(x: number, width: number): number {
  const side = clamp(1 - width / 54, 0, 1);
  return x + Math.sign(x - 120) * 9 * side * side * side;
}

/** One eye of the wrap at `elapsed` ms into its cycle: centre x, width/height scales vs idle. */
export function wrapEye(elapsed: number, side: -1 | 1): { x: number; sx: number; sy: number } {
  const time = clamp(elapsed, 0, TOOL_CYCLE);
  let index = WRAP_FRAMES.findIndex((frame) => frame[0] >= time);
  if (index < 1) index = 1;
  const a = WRAP_FRAMES[index - 1] ?? WRAP_FRAMES[0];
  const b = WRAP_FRAMES[index] ?? WRAP_FRAMES[WRAP_FRAMES.length - 1];
  if (!a || !b) return { x: 0, sx: 1, sy: 1 };
  const raw = (time - a[0]) / (b[0] - a[0]);
  const curve = b[2];
  const t = curve ? cubicBezier(curve[0], curve[1], curve[2], curve[3], raw) : raw;
  const angle = lerp(a[1], b[1], t) + side * WRAP_EYE_ANGLE;
  const front = Math.cos(angle);
  const width = front > 1e-10 ? 2 * WRAP_HALF_WIDTH * front : 0;
  return {
    x: wrapEyeX(120 + WRAP_RADIUS * Math.sin(angle), width),
    sx: Math.max(0.001, width / 54),
    sy: wrapEyeHeight(width) / 58,
  };
}

export type CapsuleEye = BoopCapsuleEyeLayout & {
  sx: number;
  sy: number;
  topY: number;
  bottomY: number;
  topA: number;
  bottomA: number;
  /** Optional downward curve sag on top lid (e.g. shy `◡ ◡` closed arc). */
  topCurve?: number;
  /** Optional upward curve arch on bottom lid (e.g. delighted `◠ ◠` smile arc). */
  bottomCurve?: number;
};

export type FaceFrame = {
  left: CapsuleEye;
  right: CapsuleEye;
  headY: number;
  /** Optional horizontal sway in viewBox units. */
  headX?: number;
  /** Optional head tilt in degrees around the head centre (e.g. leaning in while listening). */
  headRotate?: number;
  /** Optional squash/stretch X/Y scale multipliers around the head centre. */
  headScaleX?: number;
  headScaleY?: number;
  /** Optional minimalist translucent prop (e.g. reading open-book, magnifying glass, eureka spark). */
  props?: FaceProp | null;
};

export type SampleFaceOptions = {
  /** Which thinking vignette to play when `mode === "thinking"`. Defaults to `"wave_hop"`. */
  thinkingScene?: ThinkingSceneId;
  /** Enable subtle breathing and micro-glances when `mode === "idle"` on hero/live surfaces. */
  liveIdle?: boolean;
  /** Static reduced-motion pose for expressive modes such as `delighted`. */
  reducedMotion?: boolean;
};

export function easeOutCubic(t: number): number {
  const x = clamp(t, 0, 1);
  return 1 - (1 - x) ** 3;
}

/** Smooth 0 -> 1 -> 0 blink envelope at `localMs` into a blink pulse. */
export function blinkPulse(localMs: number, closeMs = 70, shutMs = 35, openMs = 115): number {
  if (localMs <= 0 || localMs >= closeMs + shutMs + openMs) return 0;
  if (localMs < closeMs) return easeInOutCubic(localMs / closeMs);
  if (localMs < closeMs + shutMs) return 1;
  return 1 - easeInOutCubic((localMs - closeMs - shutMs) / openMs);
}

/** Build SVG path data for top/bottom eyelid shutters, clamped tightly to the eye's own width so lids never touch a neighbor eye. */
export function buildLidShutterPaths(eye: {
  w: number;
  topY: number;
  bottomY: number;
  topCurve?: number;
  bottomCurve?: number;
}): { topD: string; botD: string } {
  const tc = eye.topCurve ?? 0;
  const bc = eye.bottomCurve ?? 0;
  const ty = eye.topY;
  const by = eye.bottomY;
  const edge = Math.max(22, eye.w * 0.56);
  const sx = Math.min(edge, Math.max(20, eye.w * 0.54));
  const topD =
    tc > 0.2
      ? `M ${(-edge).toFixed(1)} ${(ty - 80).toFixed(1)} L ${edge.toFixed(1)} ${(ty - 80).toFixed(1)} L ${edge.toFixed(1)} ${ty.toFixed(2)} L ${sx.toFixed(1)} ${ty.toFixed(2)} Q 0 ${(ty + tc).toFixed(2)} ${(-sx).toFixed(1)} ${ty.toFixed(2)} L ${(-edge).toFixed(1)} ${ty.toFixed(2)} Z`
      : `M ${(-edge).toFixed(1)} ${(ty - 80).toFixed(1)} L ${edge.toFixed(1)} ${(ty - 80).toFixed(1)} L ${edge.toFixed(1)} ${ty.toFixed(2)} L ${(-edge).toFixed(1)} ${ty.toFixed(2)} Z`;
  const botD =
    bc > 0.2
      ? `M ${(-edge).toFixed(1)} ${by.toFixed(2)} L ${(-sx).toFixed(1)} ${by.toFixed(2)} Q 0 ${(by - bc).toFixed(2)} ${sx.toFixed(1)} ${by.toFixed(2)} L ${edge.toFixed(1)} ${by.toFixed(2)} L ${edge.toFixed(1)} ${(by + 80).toFixed(1)} L ${(-edge).toFixed(1)} ${(by + 80).toFixed(1)} Z`
      : `M ${(-edge).toFixed(1)} ${by.toFixed(2)} L ${edge.toFixed(1)} ${by.toFixed(2)} L ${edge.toFixed(1)} ${(by + 80).toFixed(1)} L ${(-edge).toFixed(1)} ${(by + 80).toFixed(1)} Z`;
  return { topD, botD };
}

function lerpEye(a: CapsuleEye, b: CapsuleEye, k: number): CapsuleEye {
  const eye: CapsuleEye = {
    cx: lerp(a.cx, b.cx, k),
    cy: lerp(a.cy, b.cy, k),
    w: lerp(a.w, b.w, k),
    h: lerp(a.h, b.h, k),
    angle: lerp(a.angle, b.angle, k),
    sx: lerp(a.sx, b.sx, k),
    sy: lerp(a.sy, b.sy, k),
    topY: lerp(a.topY, b.topY, k),
    bottomY: lerp(a.bottomY, b.bottomY, k),
    topA: lerp(a.topA, b.topA, k),
    bottomA: lerp(a.bottomA, b.bottomA, k),
  };
  if (a.topCurve || b.topCurve) {
    eye.topCurve = lerp(a.topCurve ?? 0, b.topCurve ?? 0, k);
  }
  if (a.bottomCurve || b.bottomCurve) {
    eye.bottomCurve = lerp(a.bottomCurve ?? 0, b.bottomCurve ?? 0, k);
  }
  return eye;
}

/** Smoothly crossfade between two FaceFrames (eyes slightly lead body for liquid-smooth transitions). */
export function lerpFaceFrame(a: FaceFrame, b: FaceFrame, kEye: number, kBody = kEye): FaceFrame {
  const next: FaceFrame = {
    left: lerpEye(a.left, b.left, kEye),
    right: lerpEye(a.right, b.right, kEye),
    headY: lerp(a.headY, b.headY, kBody),
  };
  if (a.headX !== undefined || b.headX !== undefined) {
    next.headX = lerp(a.headX ?? 0, b.headX ?? 0, kBody);
  }
  if (a.headRotate !== undefined || b.headRotate !== undefined) {
    const aRot = a.headRotate ?? 0;
    const bRot = b.headRotate ?? 0;
    const delta = ((((bRot - aRot) % 360) + 540) % 360) - 180;
    next.headRotate = aRot + delta * kBody;
  }
  if (a.headScaleX !== undefined || b.headScaleX !== undefined) {
    next.headScaleX = lerp(a.headScaleX ?? 1, b.headScaleX ?? 1, kBody);
  }
  if (a.headScaleY !== undefined || b.headScaleY !== undefined) {
    next.headScaleY = lerp(a.headScaleY ?? 1, b.headScaleY ?? 1, kBody);
  }
  if (b.props !== undefined) {
    next.props = b.props;
  }
  return next;
}

/** Old wrap/waiting paths were built around (86, 154, 126). C_raise rest is already glanced right. */
const WRAP_REST_LEFT_X = 86;
const WRAP_REST_RIGHT_X = 154;
const WRAP_TO_C_RAISE_LEFT_X = EYE_C_RAISE_LEFT.cx - WRAP_REST_LEFT_X;
const WRAP_TO_C_RAISE_RIGHT_X = EYE_C_RAISE_RIGHT.cx - WRAP_REST_RIGHT_X;

function lidsFromReference(
  h: number,
  topY: number,
  bottomY: number,
  topA = 0,
  bottomA = 0,
): Pick<CapsuleEye, "topY" | "bottomY" | "topA" | "bottomA"> {
  return {
    topY: scaleLidY(topY, h),
    bottomY: scaleLidY(bottomY, h),
    topA,
    bottomA,
  };
}

function openLids(h: number): Pick<CapsuleEye, "topY" | "bottomY" | "topA" | "bottomA"> {
  const open = openCapsuleLids(h);
  return { topY: open.topY, bottomY: open.bottomY, topA: 0, bottomA: 0 };
}

function eyeFromLayout(
  layout: BoopCapsuleEyeLayout,
  extra: Partial<
    Pick<
      CapsuleEye,
      | "cx"
      | "cy"
      | "sx"
      | "sy"
      | "topY"
      | "bottomY"
      | "topA"
      | "bottomA"
      | "topCurve"
      | "bottomCurve"
    >
  > = {},
): CapsuleEye {
  return {
    cx: layout.cx,
    cy: layout.cy,
    w: layout.w,
    h: layout.h,
    angle: layout.angle,
    sx: 1,
    sy: 1,
    ...openLids(layout.h),
    ...extra,
  };
}

const REST_IDLE_FRAME: FaceFrame = Object.freeze({
  left: Object.freeze(eyeFromLayout(EYE_C_RAISE_LEFT)),
  right: Object.freeze(eyeFromLayout(EYE_C_RAISE_RIGHT)),
  headY: 0,
});

function idleFrame(): FaceFrame {
  return REST_IDLE_FRAME;
}

/** Blend from the resting C_raise glance into a looping frame over ENTER_MS. */
function enterFrom(frame: FaceFrame, elapsed: number): FaceFrame {
  const k = smooth01(elapsed / ENTER_MS);
  if (k >= 1) return frame;
  const rest = idleFrame();
  const next: FaceFrame = {
    left: lerpEye(rest.left, frame.left, k),
    right: lerpEye(rest.right, frame.right, k),
    headY: lerp(rest.headY, frame.headY, k),
  };
  if (frame.headX !== undefined) {
    next.headX = lerp(0, frame.headX, k);
  }
  if (frame.headRotate !== undefined) {
    next.headRotate = lerp(0, frame.headRotate, k);
  }
  if (frame.headScaleX !== undefined) {
    next.headScaleX = lerp(1, frame.headScaleX, k);
  }
  if (frame.headScaleY !== undefined) {
    next.headScaleY = lerp(1, frame.headScaleY, k);
  }
  if (frame.props) {
    next.props = { ...frame.props, alpha: frame.props.alpha * k };
  }
  return next;
}

function withLids(frame: FaceFrame, pose: EyePose): FaceFrame {
  return {
    headY: frame.headY,
    left: {
      ...frame.left,
      ...lidsFromReference(frame.left.h, pose.topY, pose.bottomY, pose.topAL, pose.bottomAL),
    },
    right: {
      ...frame.right,
      ...lidsFromReference(frame.right.h, pose.topY, pose.bottomY, pose.topAR, pose.bottomAR),
    },
  };
}

function atRest(
  extraLeft: Partial<CapsuleEye> = {},
  extraRight: Partial<CapsuleEye> = {},
  headY = 0,
): FaceFrame {
  return {
    left: eyeFromLayout(EYE_C_RAISE_LEFT, extraLeft),
    right: eyeFromLayout(EYE_C_RAISE_RIGHT, extraRight),
    headY,
  };
}

function sampleLooping(mode: "thinking" | "streaming" | "tool", elapsed: number): FaceFrame {
  if (mode === "thinking") {
    const angle = ((elapsed % THINKING_CYCLE) / THINKING_CYCLE) * Math.PI * 2;
    const amp = THINKING_AMP * smooth01(elapsed / 140);
    // Each eye hops on its own; the right one trails the left. Hop from C_raise rest, not the old 86/154 centres.
    const leftY = Math.sin(angle) * amp;
    const rightY = Math.sin(angle + THINKING_OFFSET) * amp;
    return enterFrom(
      atRest({ cy: EYE_C_RAISE_LEFT.cy + leftY }, { cy: EYE_C_RAISE_RIGHT.cy + rightY }),
      elapsed,
    );
  }
  if (mode === "streaming") {
    const scan =
      Math.cos(((elapsed % STREAMING_CYCLE) / STREAMING_CYCLE) * Math.PI * 2) * STREAMING_SCAN;
    const lids = { topY: STREAMING_LIDS.top, bottomY: STREAMING_LIDS.bottom };
    return enterFrom(
      withLids(
        atRest(
          { cx: EYE_C_RAISE_LEFT.cx + scan, sy: 0.76 },
          { cx: EYE_C_RAISE_RIGHT.cx + scan, sy: 0.76 },
        ),
        {
          ...POSES.idle,
          ...lids,
        },
      ),
      elapsed,
    );
  }
  const phase = elapsed % TOOL_CYCLE;
  const left = wrapEye(phase, -1);
  const right = wrapEye(phase, 1);
  return enterFrom(
    atRest(
      { cx: left.x + WRAP_TO_C_RAISE_LEFT_X, cy: EYE_C_RAISE_LEFT.cy, sx: left.sx, sy: left.sy },
      {
        cx: right.x + WRAP_TO_C_RAISE_RIGHT_X,
        cy: EYE_C_RAISE_RIGHT.cy,
        sx: right.sx,
        sy: right.sy,
      },
    ),
    elapsed,
  );
}

function sampleApproval(elapsed: number): FaceFrame {
  const look = easeInOutCubic(Math.min(1, elapsed / APPROVAL_LOOK_MS));
  // Look up in place: keep the C_raise x (already glanced right). Do not slide back to 86/154.
  const lift = APPROVAL_LIFT * look;
  const b = elapsed - APPROVAL_BLINK_AT;
  let shut = 0;
  if (b > 0) {
    if (b < APPROVAL_CLOSE_MS) shut = easeInOutCubic(b / APPROVAL_CLOSE_MS);
    else if (b < APPROVAL_CLOSE_MS + APPROVAL_SHUT_MS) shut = 1;
    else shut = 1 - easeInOutCubic((b - APPROVAL_CLOSE_MS - APPROVAL_SHUT_MS) / APPROVAL_OPEN_MS);
    shut = clamp(shut, 0, 1);
  }
  const meet = -1; // original lids meet just above the middle
  function blinked(layout: BoopCapsuleEyeLayout): CapsuleEye {
    const open = openLids(layout.h);
    const lids = lidsFromReference(layout.h, meet, meet);
    return eyeFromLayout(layout, {
      cy: layout.cy - lift,
      topY: lerp(open.topY, lids.topY, shut),
      bottomY: lerp(open.bottomY, lids.bottomY, shut),
    });
  }
  return { left: blinked(EYE_C_RAISE_LEFT), right: blinked(EYE_C_RAISE_RIGHT), headY: 0 };
}

function sampleListening(elapsed: number): FaceFrame {
  const phase = elapsed % LISTENING_CYCLE;
  const breath = Math.sin((phase / LISTENING_CYCLE) * Math.PI * 2);
  const headRotate = LISTENING_HEAD_TILT_DEG + breath * LISTENING_HEAD_SWAY_DEG;
  const headY = LISTENING_HEAD_Y + breath * 0.8;

  const b = phase - LISTENING_BLINK_AT;
  let shut = 0;
  if (b > 0) {
    if (b < LISTENING_CLOSE_MS) shut = easeInOutCubic(b / LISTENING_CLOSE_MS);
    else if (b < LISTENING_CLOSE_MS + LISTENING_SHUT_MS) shut = 1;
    else if (b < LISTENING_CLOSE_MS + LISTENING_SHUT_MS + LISTENING_OPEN_MS) {
      shut = 1 - easeInOutCubic((b - LISTENING_CLOSE_MS - LISTENING_SHUT_MS) / LISTENING_OPEN_MS);
    }
    shut = clamp(shut, 0, 1);
  }

  const meet = -1;
  function attentiveEye(layout: BoopCapsuleEyeLayout): CapsuleEye {
    const open = openLids(layout.h);
    const closed = lidsFromReference(layout.h, meet, meet);
    return eyeFromLayout(layout, {
      cx: layout.cx + LISTENING_EYE_DX,
      cy: layout.cy + LISTENING_EYE_DY,
      sx: 1.03,
      sy: 1.05,
      topY: lerp(open.topY, closed.topY, shut),
      bottomY: lerp(open.bottomY, closed.bottomY, shut),
    });
  }

  return enterFrom(
    {
      left: attentiveEye(EYE_C_RAISE_LEFT),
      right: attentiveEye(EYE_C_RAISE_RIGHT),
      headY,
      headRotate,
    },
    elapsed,
  );
}

const SHAPE_TOOL_ORBIT_SCALE: Partial<Record<BoopFaceShape, number>> = {
  stone: 0.9,
  platform: 0.9,
  cat: 0.82,
  clover: 0.85,
  star: 0.72,
  bot: 0.8,
  spark: 0.75,
  sun: 0.84,
  biscuit: 0.86,
};

/** Fit only the new bodies and their tool orbit without changing their rest poses. */
export function fitShapeFrame(
  frame: FaceFrame,
  shape: BoopFaceShape,
  mode: BoopFaceMode,
): FaceFrame {
  const orbitScale = SHAPE_TOOL_ORBIT_SCALE[shape];
  if (orbitScale == null) return frame;
  // The fitted platform reaches y=212.963; retain one unit below it in the 216 viewBox.
  const headY = shape === "platform" ? Math.min(frame.headY, 2.037) : frame.headY;
  if (mode !== "tool") return headY === frame.headY ? frame : { ...frame, headY };
  const constrain = (eye: CapsuleEye, rest: BoopCapsuleEyeLayout): CapsuleEye => ({
    ...eye,
    cx: rest.cx + (eye.cx - rest.cx) * orbitScale,
    cy: rest.cy + (eye.cy - rest.cy) * orbitScale,
  });
  return {
    ...frame,
    headY,
    left: constrain(frame.left, EYE_C_RAISE_LEFT),
    right: constrain(frame.right, EYE_C_RAISE_RIGHT),
  };
}

function sampleCurious(elapsed: number): FaceFrame {
  const breath = Math.sin((elapsed / 2800) * Math.PI * 2);
  return enterFrom(
    {
      left: eyeFromLayout(EYE_C_RAISE_LEFT, {
        cx: EYE_C_RAISE_LEFT.cx + 2,
        cy: EYE_C_RAISE_LEFT.cy + 1.5,
        sx: 1.0,
        sy: 0.68,
      }),
      right: eyeFromLayout(EYE_C_RAISE_RIGHT, {
        cx: EYE_C_RAISE_RIGHT.cx + 1,
        cy: EYE_C_RAISE_RIGHT.cy - 4.5 + breath * 1.4,
        sx: 1.12,
        sy: 1.14,
      }),
      headY: -1.4 + breath * 0.9,
      headRotate: 5.8 + breath * 1.2,
    },
    elapsed,
  );
}

function samplePonder(elapsed: number): FaceFrame {
  const drift = Math.sin((elapsed / 3200) * Math.PI * 2);
  return enterFrom(
    {
      left: eyeFromLayout(EYE_C_RAISE_LEFT, {
        cx: EYE_C_RAISE_LEFT.cx + 5 + drift * 2.5,
        cy: EYE_C_RAISE_LEFT.cy - 2 + Math.cos((elapsed / 3200) * Math.PI * 2) * 1.2,
        sx: 0.88,
        sy: 0.68 + 0.06 * drift,
      }),
      right: eyeFromLayout(EYE_C_RAISE_RIGHT, {
        cx: EYE_C_RAISE_RIGHT.cx + 5 + drift * 2.5,
        cy: EYE_C_RAISE_RIGHT.cy - 6.5 - drift * 1.5,
        sx: 1.12,
        sy: 1.14,
      }),
      headY: -2.2 * (0.5 + 0.5 * drift),
      headRotate: -4.2 + drift * 1.6,
    },
    elapsed,
  );
}

function sampleSharp(elapsed: number): FaceFrame {
  const pulse = Math.sin((elapsed / 2600) * Math.PI * 2);
  return enterFrom(
    {
      left: eyeFromLayout(EYE_C_RAISE_LEFT, {
        cx: EYE_C_RAISE_LEFT.cx + 2 + pulse * 2.2,
        cy: EYE_C_RAISE_LEFT.cy + 1.5,
        sx: 1.05,
        sy: 0.62,
      }),
      right: eyeFromLayout(EYE_C_RAISE_RIGHT, {
        cx: EYE_C_RAISE_RIGHT.cx + 2 + pulse * 2.2,
        cy: EYE_C_RAISE_RIGHT.cy - 1.5,
        sx: 1.06,
        sy: 1.08,
      }),
      headY: 1,
      headRotate: -3.2 + pulse * 0.8,
      headScaleX: 1.03,
      headScaleY: 1.03,
    },
    elapsed,
  );
}

function sampleSpeaking(elapsed: number): FaceFrame {
  const s1 = Math.sin((elapsed / 520) * Math.PI * 2);
  const s2 = Math.sin((elapsed / 890) * Math.PI * 2 + 1.1);
  const cadence = Math.max(0, 0.52 * s1 + 0.48 * s2);
  const nod = Math.sin((elapsed / 1040) * Math.PI * 2) * 2.4;
  return enterFrom(
    {
      left: eyeFromLayout(EYE_C_RAISE_LEFT, {
        cy: EYE_C_RAISE_LEFT.cy - cadence * 3.8,
        sx: 1 - cadence * 0.03,
        sy: 1 + cadence * 0.13,
      }),
      right: eyeFromLayout(EYE_C_RAISE_RIGHT, {
        cy: EYE_C_RAISE_RIGHT.cy - cadence * 3.8,
        sx: 1 - cadence * 0.03,
        sy: 1 + cadence * 0.13,
      }),
      headY: -cadence * 3.2 + nod * 0.5,
      headRotate: Math.sin((elapsed / 1800) * Math.PI * 2) * 2.6,
      headScaleX: 1 - cadence * 0.025,
      headScaleY: 1 + cadence * 0.032,
    },
    elapsed,
  );
}

function sampleRinging(elapsed: number): FaceFrame {
  const beat = (elapsed % 1600) / 1600;
  const ring =
    beat < 0.28
      ? Math.sin((beat / 0.28) * Math.PI)
      : beat < 0.56
        ? Math.sin(((beat - 0.28) / 0.28) * Math.PI) * 0.72
        : 0;
  const tilt = beat < 0.56 ? Math.sin(beat * Math.PI * 6) * 3.5 : 0;
  return enterFrom(
    {
      left: eyeFromLayout(EYE_C_RAISE_LEFT, {
        cy: EYE_C_RAISE_LEFT.cy - 4 - ring * 5.2,
        sx: 1 + ring * 0.05,
        sy: 1 + ring * 0.1,
      }),
      right: eyeFromLayout(EYE_C_RAISE_RIGHT, {
        cy: EYE_C_RAISE_RIGHT.cy - 4 - ring * 5.2,
        sx: 1 + ring * 0.05,
        sy: 1 + ring * 0.1,
      }),
      headY: -ring * 6.5,
      headRotate: tilt,
      headScaleX: 1 - ring * 0.04,
      headScaleY: 1 + ring * 0.055,
    },
    elapsed,
  );
}

function sampleDelighted(elapsed: number, reduced = false): FaceFrame {
  const lh = EYE_C_RAISE_LEFT.h;
  const rh = EYE_C_RAISE_RIGHT.h;
  if (reduced) {
    return {
      left: eyeFromLayout(EYE_C_RAISE_LEFT, {
        cy: EYE_C_RAISE_LEFT.cy - 2,
        sx: 1.08,
        sy: 0.96,
        bottomY: lh * 0.06,
        bottomCurve: 17,
      }),
      right: eyeFromLayout(EYE_C_RAISE_RIGHT, {
        cy: EYE_C_RAISE_RIGHT.cy - 2,
        sx: 1.08,
        sy: 0.96,
        bottomY: rh * 0.06,
        bottomCurve: 17,
      }),
      headY: 0,
      headRotate: 0,
      headScaleX: 1,
      headScaleY: 1,
      props: null,
    };
  }

  let headY = 0;
  let headRotate = 0;
  let headScaleX = 1;
  let headScaleY = 1;
  let props: FaceProp | null = null;

  if (elapsed < 140) {
    const u = smooth01(elapsed / 140);
    headY = 3.8 * u;
    headRotate = -2.8 * u;
    headScaleX = 1 + 0.055 * u;
    headScaleY = 1 - 0.055 * u;
  } else if (elapsed < 1260) {
    const local = elapsed - 140;
    if (local < 560) {
      const u = local / 560;
      const arc = Math.sin(u * Math.PI);
      const land = u > 0.82 ? Math.sin(((u - 0.82) / 0.18) * Math.PI) * 2.6 : 0;
      headY = -11.2 * arc + land;
      headRotate = Math.sin(u * Math.PI) * 6.0;
      headScaleX = 1 - 0.05 * arc + (land > 0 ? 0.03 * (land / 2.6) : 0);
      headScaleY = 1 + 0.065 * arc - (land > 0 ? 0.03 * (land / 2.6) : 0);
    } else {
      const u = (local - 560) / 560;
      const arc = Math.sin(u * Math.PI);
      headY = -8.0 * arc;
      headRotate = -Math.sin(u * Math.PI) * 4.8;
      headScaleX = 1 - 0.038 * arc;
      headScaleY = 1 + 0.048 * arc;
    }
    const sparkP = local / 1120;
    const alpha =
      sparkP < 0.18 ? sparkP / 0.18 : sparkP > 0.72 ? 1 - smooth01((sparkP - 0.72) / 0.28) : 1;
    if (alpha > 0.01) {
      props = { kind: "celebrate_sparks", alpha, phase: sparkP };
    }
  } else {
    const post = elapsed - 1260;
    const floatWave = Math.sin((post / 2200) * Math.PI * 2);
    const miniCycle = post % 2800;
    const miniActive = miniCycle > 1900 && miniCycle < 2450;
    const miniPhase = miniActive ? (miniCycle - 1900) / 550 : 0;
    const miniArc = miniActive ? Math.sin(miniPhase * Math.PI) : 0;
    headY = -1.8 + floatWave * 1.5 - miniArc * 5.2;
    headRotate = Math.sin((post / 2600) * Math.PI * 2) * 3.0;
    headScaleX = 1 - miniArc * 0.028 - floatWave * 0.008;
    headScaleY = 1 + miniArc * 0.036 + floatWave * 0.01;
    if (miniArc > 0.05) {
      props = { kind: "celebrate_sparks", alpha: miniArc * 0.85, phase: miniPhase };
    }
  }

  const eyeLift = Math.max(0, -headY) * 0.36;
  return {
    left: eyeFromLayout(EYE_C_RAISE_LEFT, {
      cy: EYE_C_RAISE_LEFT.cy - eyeLift - 2,
      sx: 1.08,
      sy: 0.96,
      bottomY: lh * 0.06,
      bottomCurve: 17,
    }),
    right: eyeFromLayout(EYE_C_RAISE_RIGHT, {
      cy: EYE_C_RAISE_RIGHT.cy - eyeLift - 2,
      sx: 1.08,
      sy: 0.96,
      bottomY: rh * 0.06,
      bottomCurve: 17,
    }),
    headY,
    headRotate,
    headScaleX,
    headScaleY,
    props,
  };
}

function sampleSleepy(elapsed: number): FaceFrame {
  const breath = Math.sin((elapsed / 5200) * Math.PI * 2);
  const droop = 0.5 + 0.5 * Math.sin((elapsed / 5200) * Math.PI * 2 - 0.7);
  const lh = EYE_C_RAISE_LEFT.h;
  const rh = EYE_C_RAISE_RIGHT.h;
  return enterFrom(
    {
      left: eyeFromLayout(EYE_C_RAISE_LEFT, {
        cy: EYE_C_RAISE_LEFT.cy + 4.5 + breath * 1.4,
        topY: lerp(-lh * 0.06, lh * 0.12, droop),
        topCurve: 8,
      }),
      right: eyeFromLayout(EYE_C_RAISE_RIGHT, {
        cy: EYE_C_RAISE_RIGHT.cy + 4.5 + breath * 1.4,
        topY: lerp(-rh * 0.06, rh * 0.12, droop),
        topCurve: 8,
      }),
      headY: 3.5 + breath * 2.2,
      headRotate: 4.5 + breath * 2.0,
      headScaleX: 1 + breath * 0.015,
      headScaleY: 1 - breath * 0.018,
    },
    elapsed,
  );
}

function sampleShy(elapsed: number): FaceFrame {
  const breath = Math.sin((elapsed / 3600) * Math.PI * 2);
  const lh = EYE_C_RAISE_LEFT.h;
  const rh = EYE_C_RAISE_RIGHT.h;
  return enterFrom(
    {
      left: eyeFromLayout(EYE_C_RAISE_LEFT, {
        cy: EYE_C_RAISE_LEFT.cy + 5.5,
        topY: -lh * 0.08,
        topCurve: 17,
      }),
      right: eyeFromLayout(EYE_C_RAISE_RIGHT, {
        cy: EYE_C_RAISE_RIGHT.cy + 5.5,
        topY: -rh * 0.08,
        topCurve: 17,
      }),
      headY: 3.5 + breath * 1.0,
      headRotate: -3.2 + breath * 0.7,
      headScaleX: 0.985,
      headScaleY: 0.985,
    },
    elapsed,
  );
}

function samplePeek(elapsed: number): FaceFrame {
  const glance = Math.sin((elapsed / 2600) * Math.PI * 2) * 3.5;
  const lh = EYE_C_RAISE_LEFT.h;
  return enterFrom(
    {
      left: eyeFromLayout(EYE_C_RAISE_LEFT, {
        cy: EYE_C_RAISE_LEFT.cy + 4,
        topY: -lh * 0.06,
        topCurve: 16,
      }),
      right: eyeFromLayout(EYE_C_RAISE_RIGHT, {
        cx: EYE_C_RAISE_RIGHT.cx + glance,
        cy: EYE_C_RAISE_RIGHT.cy + 1,
        sx: 1.04,
        sy: 0.7,
      }),
      headY: 2.0,
      headRotate: -4.8 + glance * 0.35,
    },
    elapsed,
  );
}

function sampleGreet(elapsed: number): FaceFrame {
  const p = clamp(elapsed / GREET_DURATION_MS, 0, 1);
  if (p >= 1) return idleFrame();
  const pop =
    p < 0.22 ? easeOutCubic(p / 0.22) : p < 0.78 ? 1 : 1 - easeInOutCubic((p - 0.78) / 0.22);
  const wink = p > 0.2 && p < 0.62 ? Math.sin(((p - 0.2) / 0.42) * Math.PI) : 0;
  const wave = Math.sin(p * Math.PI * 2.5) * 6.5 * pop;
  const lh = EYE_C_RAISE_LEFT.h;
  const rh = EYE_C_RAISE_RIGHT.h;
  const openR = openLids(rh);
  return {
    left: eyeFromLayout(EYE_C_RAISE_LEFT, {
      cy: EYE_C_RAISE_LEFT.cy - pop * 3.5,
      bottomY: lerp(openLids(lh).bottomY, lh * 0.12, pop * 0.65),
      bottomCurve: 12 * pop,
    }),
    right: eyeFromLayout(EYE_C_RAISE_RIGHT, {
      cy: EYE_C_RAISE_RIGHT.cy - pop * 3.5,
      topY: lerp(openR.topY, -1, wink),
      bottomY: lerp(openR.bottomY, -1, wink),
    }),
    headY: -pop * 5.5,
    headRotate: wave,
    headScaleX: 1 - pop * 0.028,
    headScaleY: 1 + pop * 0.036,
  };
}

/**
 * Sample one of the 6 thinking vignettes for Partner Bots (`BoopFace`).
 * Keeps base C_raise capsule angles (-5°, -3°) so brand silhouette stays unmistakable.
 */
export function sampleThinkingVignette(sceneId: ThinkingSceneId, elapsed: number): FaceFrame {
  const t = Math.max(0, elapsed);
  const dur = thinkingSceneDuration(sceneId);
  const local = t % dur;
  const p = local / dur;

  if (sceneId === "wave_hop") {
    const angle = ((t % THINKING_CYCLE) / THINKING_CYCLE) * Math.PI * 2;
    const amp = THINKING_AMP * smooth01(t / 140);
    const leftY = Math.sin(angle) * amp;
    const rightY = Math.sin(angle + THINKING_OFFSET) * amp;
    return enterFrom(
      atRest({ cy: EYE_C_RAISE_LEFT.cy + leftY }, { cy: EYE_C_RAISE_RIGHT.cy + rightY }),
      t,
    );
  }

  if (sceneId === "reading") {
    let gx = -11.5;
    let gy = -5;
    let activeLine = 0;
    let lineProgress = 0;
    let nod = 0;
    let blink = 0;
    const smoothLine = (u: number) => 0.3 * u + 0.7 * easeInOutCubic(u);
    if (p < 0.25) {
      const u = p / 0.25;
      gx = lerp(-11.5, 11.5, smoothLine(u));
      gy = -5;
      activeLine = 0;
      lineProgress = u;
    } else if (p < 0.32) {
      const u = easeInOutCubic((p - 0.25) / 0.07);
      gx = lerp(11.5, -11.5, u);
      gy = lerp(-5, 1.5, u);
      activeLine = 1;
      lineProgress = 0;
    } else if (p < 0.57) {
      const u = (p - 0.32) / 0.25;
      gx = lerp(-11.5, 11.5, smoothLine(u));
      gy = 1.5;
      activeLine = 1;
      lineProgress = u;
    } else if (p < 0.64) {
      const u = easeInOutCubic((p - 0.57) / 0.07);
      gx = lerp(11.5, -10.5, u);
      gy = lerp(1.5, 7.5, u);
      activeLine = 2;
      lineProgress = 0;
    } else if (p < 0.85) {
      const u = (p - 0.64) / 0.21;
      gx = lerp(-10.5, 10, smoothLine(u));
      gy = 7.5;
      activeLine = 2;
      lineProgress = u;
    } else {
      const u = (p - 0.85) / 0.15;
      gx = lerp(10, 0, easeInOutCubic(u));
      gy = lerp(7.5, 0, easeInOutCubic(u));
      nod = Math.sin(u * Math.PI) * 4.2;
      blink = blinkPulse((p - 0.88) * dur, 60, 25, 95);
      activeLine = 2;
      lineProgress = 1;
    }
    // Keep capsules softly rounded instead of chopping them into square rectangles
    const openL = openLids(EYE_C_RAISE_LEFT.h);
    const openR = openLids(EYE_C_RAISE_RIGHT.h);
    const bookAlpha =
      p < 0.08 ? smooth01(p / 0.08) : p > 0.88 ? 1 - smooth01((p - 0.88) / 0.12) : 1;
    return enterFrom(
      {
        left: eyeFromLayout(EYE_C_RAISE_LEFT, {
          cx: EYE_C_RAISE_LEFT.cx + gx,
          cy: EYE_C_RAISE_LEFT.cy + gy + nod * 0.4,
          sx: 1.04,
          sy: 0.74,
          topY: lerp(openL.topY, -1, blink),
          bottomY: lerp(openL.bottomY, -1, blink),
        }),
        right: eyeFromLayout(EYE_C_RAISE_RIGHT, {
          cx: EYE_C_RAISE_RIGHT.cx + gx,
          cy: EYE_C_RAISE_RIGHT.cy + gy + nod * 0.4,
          sx: 1.04,
          sy: 0.74,
          topY: lerp(openR.topY, -1, blink),
          bottomY: lerp(openR.bottomY, -1, blink),
        }),
        headY: 1.5 + nod,
        headRotate: gx * 0.22,
        headScaleX: 1.024,
        headScaleY: 1.024,
        props: { kind: "book", alpha: bookAlpha, activeLine, lineProgress },
      },
      t,
    );
  }

  if (sceneId === "magnify") {
    let lx = 205;
    let ly = 180;
    let alpha = 0;
    let scale = 0.72;
    let tilt = 0;
    let gazeX = 0;
    let gazeY = 0;
    const rcx = EYE_C_RAISE_RIGHT.cx;
    const rcy = EYE_C_RAISE_RIGHT.cy;
    const lcx = EYE_C_RAISE_LEFT.cx;
    const lcy = EYE_C_RAISE_LEFT.cy;
    if (p < 0.14) {
      const u = easeOutCubic(p / 0.14);
      lx = lerp(205, rcx, u);
      ly = lerp(180, rcy, u);
      alpha = u;
      scale = lerp(0.72, 1.0, u);
      tilt = lerp(0, 5.2, u);
      gazeX = lerp(0, 5.5, u);
      gazeY = lerp(0, 1, u);
    } else if (p < 0.34) {
      const u = (p - 0.14) / 0.2;
      lx = rcx + Math.sin(u * Math.PI * 2) * 4.5;
      ly = rcy + Math.cos(u * Math.PI * 2) * 3.2;
      alpha = 1;
      scale = 1.02 + Math.sin(u * Math.PI) * 0.04;
      tilt = 5.2 + Math.sin(u * Math.PI) * 1.4;
      gazeX = 5.5 + Math.sin(u * Math.PI * 2) * 2.2;
      gazeY = Math.cos(u * Math.PI * 2) * 1.8;
    } else if (p < 0.5) {
      const u = easeInOutCubic((p - 0.34) / 0.16);
      lx = lerp(rcx, lcx, u);
      ly = lerp(rcy, lcy, u);
      alpha = 1;
      scale = 1.0;
      tilt = lerp(5.2, -5.2, u);
      gazeX = lerp(5.5, -5.5, u);
      gazeY = 1;
    } else if (p < 0.74) {
      const u = (p - 0.5) / 0.24;
      lx = lcx + Math.sin(u * Math.PI * 2) * 4.2;
      ly = lcy - Math.sin(u * Math.PI) * 4.2;
      alpha = 1;
      scale = 1.03 + Math.sin(u * Math.PI) * 0.04;
      tilt = -5.4 - Math.sin(u * Math.PI) * 1.2;
      gazeX = -5.5 + Math.sin(u * Math.PI * 2) * 2;
      gazeY = -1.4;
    } else if (p < 0.87) {
      const u = easeInOutCubic((p - 0.74) / 0.13);
      lx = lerp(lcx, rcx - 6, u);
      ly = lerp(lcy, rcy, u);
      alpha = 1;
      scale = 1.0;
      tilt = lerp(-5.4, 3.5, u);
      gazeX = lerp(-5.5, 3.5, u);
      gazeY = 0;
    } else {
      const u = easeInOutCubic((p - 0.87) / 0.13);
      lx = lerp(rcx - 6, 205, u);
      ly = lerp(rcy, 180, u);
      alpha = 1 - u;
      scale = lerp(1.0, 0.72, u);
      tilt = lerp(3.5, 0, u);
      gazeX = lerp(3.5, 0, u);
      gazeY = 0;
    }

    const distL = Math.hypot(lx - lcx, ly - lcy);
    const distR = Math.hypot(lx - rcx, ly - rcy);
    const magL = alpha * smooth01(1 - distL / 46);
    const magR = alpha * smooth01(1 - distR / 46);
    const sqL = (1 - magL) * magR * 0.34;
    const sqR = (1 - magR) * magL * 0.34;

    return enterFrom(
      {
        left: eyeFromLayout(EYE_C_RAISE_LEFT, {
          cx: lcx + gazeX * 0.65,
          cy: lcy + gazeY,
          sx: 1 + magL * 0.28 + sqL * 0.04,
          sy: 1 + magL * 0.3 - sqL * 0.28,
        }),
        right: eyeFromLayout(EYE_C_RAISE_RIGHT, {
          cx: rcx + gazeX * 0.65,
          cy: rcy + gazeY,
          sx: 1 + magR * 0.28 + sqR * 0.04,
          sy: 1 + magR * 0.3 - sqR * 0.28,
        }),
        headY: -1.2 * alpha,
        headRotate: tilt,
        headScaleX: 1 + 0.04 * alpha,
        headScaleY: 1 + 0.04 * alpha,
        props: { kind: "loupe", x: lx, y: ly, alpha, scale },
      },
      t,
    );
  }

  if (sceneId === "ponder_mull") {
    return samplePonder(t);
  }

  if (sceneId === "sharp_scan") {
    return sampleSharp(t);
  }

  // compare: option A left -> option B right -> focused squint -> eureka hop + spark
  let gx = 0;
  let gy = 0;
  let rot = 0;
  let squint = 0;
  let pop = 0;
  let sparkAlpha = 0;
  let sparkScale = 0.2;
  if (p < 0.24) {
    const u = Math.min(1, easeOutCubic(p / 0.12));
    gx = -10.5 * u;
    gy = -2;
    rot = -4.8 * u;
  } else if (p < 0.5) {
    const u = easeOutCubic(Math.min(1, (p - 0.24) / 0.12));
    gx = lerp(-10.5, 10.5, u);
    gy = -2;
    rot = lerp(-4.8, 4.8, u);
  } else if (p < 0.68) {
    const u = smooth01((p - 0.5) / 0.12);
    gx = lerp(10.5, 0, u);
    gy = lerp(-2, 1, u);
    rot = lerp(4.8, 0, u);
    squint = u;
  } else if (p < 0.9) {
    const u = (p - 0.68) / 0.22;
    pop = Math.sin(u * Math.PI);
    gy = -4.5 * pop;
    sparkAlpha = u < 0.25 ? u / 0.25 : 1 - smooth01((u - 0.35) / 0.65);
    sparkScale = 0.45 + 0.72 * easeOutCubic(Math.min(1, u / 0.45));
  }
  return enterFrom(
    {
      left: eyeFromLayout(EYE_C_RAISE_LEFT, {
        cx: EYE_C_RAISE_LEFT.cx + gx,
        cy: EYE_C_RAISE_LEFT.cy + gy,
        sx: 1 + pop * 0.08 + squint * 0.04,
        sy: 1 + pop * 0.1 - squint * 0.26,
      }),
      right: eyeFromLayout(EYE_C_RAISE_RIGHT, {
        cx: EYE_C_RAISE_RIGHT.cx + gx,
        cy: EYE_C_RAISE_RIGHT.cy + gy,
        sx: 1 + pop * 0.08 + squint * 0.04,
        sy: 1 + pop * 0.1 - squint * 0.26,
      }),
      headY: -pop * 6.0,
      headRotate: rot,
      headScaleX: 1 - pop * 0.032,
      headScaleY: 1 + pop * 0.044,
      props: sparkAlpha > 0.01 ? { kind: "spark", alpha: sparkAlpha, scale: sparkScale } : null,
    },
    t,
  );
}

/** Layer one of the 5 tactile tap/poke reactions onto any live `FaceFrame`. */
export function applyBoopPoke(
  baseFrame: FaceFrame,
  pokeId: BoopPokeId,
  elapsed: number,
): { frame: FaceFrame; done: boolean } {
  const dur = BOOP_POKE_DURATIONS[pokeId];
  const p = elapsed / dur;
  if (p >= 1) return { frame: baseFrame, done: true };

  const f: FaceFrame = {
    ...baseFrame,
    left: { ...baseFrame.left },
    right: { ...baseFrame.right },
    headRotate: baseFrame.headRotate ?? 0,
    headScaleX: baseFrame.headScaleX ?? 1,
    headScaleY: baseFrame.headScaleY ?? 1,
    props: null,
  };

  if (pokeId === "wink") {
    const wink =
      p < 0.18 ? easeOutCubic(p / 0.18) : p < 0.62 ? 1 : 1 - easeInOutCubic((p - 0.62) / 0.38);
    const bounce = Math.sin(p * Math.PI);
    f.right.topY = lerp(f.right.topY, -1, wink);
    f.right.bottomY = lerp(f.right.bottomY, -1, wink);
    f.left.sy *= 1 + 0.07 * wink;
    f.headRotate = (f.headRotate ?? 0) + 5.2 * wink;
    f.headY -= 3.5 * bounce;
    f.headScaleX = (f.headScaleX ?? 1) * (1 + 0.035 * Math.sin(p * Math.PI * 2));
    f.headScaleY = (f.headScaleY ?? 1) * (1 - 0.035 * Math.sin(p * Math.PI * 2));
    return { frame: f, done: false };
  }

  if (pokeId === "curious") {
    const env =
      p < 0.18 ? easeOutCubic(p / 0.18) : p < 0.7 ? 1 : 1 - easeInOutCubic((p - 0.7) / 0.3);
    const target = sampleCurious(elapsed);
    return {
      frame: {
        left: lerpEye(f.left, target.left, env),
        right: lerpEye(f.right, target.right, env),
        headX: f.headX,
        headY: f.headY - 2.5 * env,
        headRotate: (f.headRotate ?? 0) + 10.5 * env,
        headScaleX: (f.headScaleX ?? 1) * (1 + 0.04 * env),
        headScaleY: (f.headScaleY ?? 1) * (1 + 0.04 * env),
      },
      done: false,
    };
  }

  if (pokeId === "happy") {
    const env =
      p < 0.14 ? easeOutCubic(p / 0.14) : p < 0.78 ? 1 : 1 - easeInOutCubic((p - 0.78) / 0.22);
    const hop = Math.abs(Math.sin(p * Math.PI * 2)) * 9.5;
    const lh = f.left.h;
    const rh = f.right.h;
    f.left.bottomY = lerp(f.left.bottomY, lh * 0.06, env);
    f.left.bottomCurve = lerp(f.left.bottomCurve ?? 0, 17, env);
    f.right.bottomY = lerp(f.right.bottomY, rh * 0.06, env);
    f.right.bottomCurve = lerp(f.right.bottomCurve ?? 0, 17, env);
    f.headY -= hop;
    f.headScaleX = (f.headScaleX ?? 1) * (1 - Math.sin(p * Math.PI * 4) * 0.045);
    f.headScaleY = (f.headScaleY ?? 1) * (1 + Math.sin(p * Math.PI * 4) * 0.055);
    return { frame: f, done: false };
  }

  if (pokeId === "spin") {
    let rot = 0;
    let hy = 0;
    let sx = 1;
    let sy = 1;
    let blink = 0;
    if (p < 0.16) {
      const k = easeInOutCubic(p / 0.16);
      rot = -18 * k;
      hy = 4 * k;
      sx = 1 + 0.07 * k;
      sy = 1 - 0.07 * k;
    } else if (p < 0.74) {
      const u = (p - 0.16) / 0.58;
      const k = cubicBezier(0.28, 0.05, 0.22, 1.04, u);
      rot = lerp(-18, 360, k);
      hy = -10 * Math.sin(u * Math.PI);
      sx = 1 - 0.04 * Math.sin(u * Math.PI);
      sy = 1 + 0.05 * Math.sin(u * Math.PI);
    } else {
      const k = (p - 0.74) / 0.26;
      rot = 360;
      const bounce = Math.sin(k * Math.PI) * (1 - k);
      sx = 1 + 0.07 * bounce;
      sy = 1 - 0.07 * bounce;
      blink = blinkPulse((p - 0.76) * dur, 55, 30, 100);
    }
    f.headRotate = (f.headRotate ?? 0) + rot;
    f.headY += hy;
    f.headScaleX = (f.headScaleX ?? 1) * sx;
    f.headScaleY = (f.headScaleY ?? 1) * sy;
    if (blink > 0) {
      f.left.topY = lerp(f.left.topY, -1, blink);
      f.left.bottomY = lerp(f.left.bottomY, -1, blink);
      f.right.topY = lerp(f.right.topY, -1, blink);
      f.right.bottomY = lerp(f.right.bottomY, -1, blink);
    }
    return { frame: f, done: false };
  }

  // sharp
  const env =
    p < 0.14 ? easeOutCubic(p / 0.14) : p < 0.74 ? 1 : 1 - easeInOutCubic((p - 0.74) / 0.26);
  const target = sampleSharp(elapsed);
  return {
    frame: {
      left: lerpEye(f.left, target.left, env),
      right: lerpEye(f.right, target.right, env),
      headX: f.headX,
      headY: f.headY + 1.5 * env,
      headRotate: (f.headRotate ?? 0) - 3.5 * env,
      headScaleX: (f.headScaleX ?? 1) * (1 + 0.06 * env),
      headScaleY: (f.headScaleY ?? 1) * (1 + 0.06 * env),
    },
    done: false,
  };
}

/**
 * Sample the face at `elapsed` ms after a mode started.
 * `hold` keeps success/error on their working pose instead of returning to idle.
 * `freezeWaitingAt` (0–1) freezes the waiting orbit for stills.
 */
export function sampleFace(
  mode: BoopFaceMode,
  elapsed: number,
  hold: boolean,
  freezeWaitingAt: number | null,
  options?: SampleFaceOptions,
): FaceFrame {
  const t = Math.max(0, elapsed);
  if (mode === "idle") {
    if (!options?.liveIdle) return idleFrame();
    const breath = Math.sin((t / 4400) * Math.PI * 2);
    const glanceCycle = t % 8400;
    let gx = 0;
    let gy = 0;
    let gRot = 0;
    if (glanceCycle > 4800 && glanceCycle < 6700) {
      const p = (glanceCycle - 4800) / 1900;
      const env = p < 0.22 ? smooth01(p / 0.22) : p > 0.72 ? 1 - smooth01((p - 0.72) / 0.28) : 1;
      const dir = Math.floor(t / 8400) % 2 === 0 ? -1 : 1;
      gx = dir * 4.8 * env;
      gy = -2.4 * env;
      gRot = dir * 1.6 * env;
    }
    return {
      left: eyeFromLayout(EYE_C_RAISE_LEFT, {
        cx: EYE_C_RAISE_LEFT.cx + gx,
        cy: EYE_C_RAISE_LEFT.cy + gy,
      }),
      right: eyeFromLayout(EYE_C_RAISE_RIGHT, {
        cx: EYE_C_RAISE_RIGHT.cx + gx,
        cy: EYE_C_RAISE_RIGHT.cy + gy,
      }),
      headY: -1.3 * breath,
      headRotate: gRot,
      headScaleX: 1 - 0.008 * breath,
      headScaleY: 1 + 0.012 * breath,
    };
  }

  if (mode === "thinking") {
    return sampleThinkingVignette(options?.thinkingScene ?? "wave_hop", t);
  }

  if (mode === "streaming" || mode === "tool") {
    return sampleLooping(mode, t);
  }

  if (mode === "approval") {
    return sampleApproval(t);
  }

  if (mode === "listening") {
    return sampleListening(t);
  }

  if (mode === "curious") return sampleCurious(t);
  if (mode === "ponder") return samplePonder(t);
  if (mode === "sharp") return sampleSharp(t);
  if (mode === "speaking") return sampleSpeaking(t);
  if (mode === "ringing") return sampleRinging(t);
  if (mode === "delighted") return sampleDelighted(t, options?.reducedMotion === true);
  if (mode === "sleepy") return sampleSleepy(t);
  if (mode === "shy") return sampleShy(t);
  if (mode === "peek") return samplePeek(t);
  if (mode === "greet") return sampleGreet(t);

  if (mode === "waiting") {
    const phase =
      freezeWaitingAt == null
        ? (((elapsed % WAITING_CYCLE) + WAITING_CYCLE) % WAITING_CYCLE) / WAITING_CYCLE
        : clamp(freezeWaitingAt, 0, 1);
    const orbit = waitingOrbit(phase);
    return atRest(
      {
        cx: orbit.leftX + WRAP_TO_C_RAISE_LEFT_X,
        cy: EYE_C_RAISE_LEFT.cy,
        sx: orbit.leftSX,
        sy: orbit.leftSY,
      },
      {
        cx: orbit.rightX + WRAP_TO_C_RAISE_RIGHT_X,
        cy: EYE_C_RAISE_RIGHT.cy,
        sx: orbit.rightSX,
        sy: orbit.rightSY,
      },
    );
  }

  if (mode === "success") {
    const morphT = smooth01(elapsed / SUCCESS_MORPH_MS);
    let pose = mixPose(POSES.idle, POSES.happy, morphT);
    let curveK = morphT;
    let bob = elapsed < SUCCESS_BOB_MS ? successEyeBob(elapsed) : 0;
    if (!hold && elapsed > SUCCESS_HOLD_BEFORE_IDLE_MS) {
      const back = smooth01((elapsed - SUCCESS_HOLD_BEFORE_IDLE_MS) / RETURN_TO_IDLE_MS);
      pose = mixPose(POSES.happy, POSES.idle, back);
      curveK = 1 - back;
      bob = 0;
    }
    // Keep C_raise capsule size and angle; gently arch the bottom lid for a warm smile.
    const framed = withLids(
      atRest(
        { cy: EYE_C_RAISE_LEFT.cy + bob },
        { cy: EYE_C_RAISE_RIGHT.cy + bob },
        elapsed < SUCCESS_HEAD_MS ? successHeadY(elapsed) : 0,
      ),
      pose,
    );
    const smileCurve = 12 * curveK;
    if (smileCurve > 0.2) {
      framed.left.bottomCurve = smileCurve;
      framed.right.bottomCurve = smileCurve;
    }
    return framed;
  }

  // error
  const morphT = smooth01(elapsed / ERROR_MORPH_MS);
  let pose = mixPose(POSES.idle, POSES.sad, morphT);
  const drop = failureDropProgress(elapsed, hold);
  if (!hold) {
    const recoverStart =
      ERROR_MORPH_MS + FAILURE_HEAD_DOWN_MS + FAILURE_HOLD_MS + FAILURE_RECOVER_MS;
    if (elapsed > recoverStart) {
      const back = smooth01((elapsed - recoverStart) / RETURN_TO_IDLE_MS);
      pose = mixPose(POSES.sad, POSES.idle, back);
    }
  }
  return withLids(
    atRest(
      { cy: EYE_C_RAISE_LEFT.cy + FAILURE_EYE_DROP * drop },
      { cy: EYE_C_RAISE_RIGHT.cy + FAILURE_EYE_DROP * drop },
      FAILURE_HEAD_DROP * drop,
    ),
    pose,
  );
}

export function eyeFillFor(color: string): string {
  const raw = color.trim();
  const hex = raw.startsWith("#") ? raw.slice(1) : raw;
  if (hex.length !== 3 && hex.length !== 6) return "#ffffff";
  const full =
    hex.length === 3
      ? hex
          .split("")
          .map((ch) => ch + ch)
          .join("")
      : hex;
  const r = Number.parseInt(full.slice(0, 2), 16) / 255;
  const g = Number.parseInt(full.slice(2, 4), 16) / 255;
  const b = Number.parseInt(full.slice(4, 6), 16) / 255;
  const luminance = 0.2126 * r + 0.7152 * g + 0.0722 * b;
  return luminance > 0.82 ? "#08090b" : "#ffffff";
}
