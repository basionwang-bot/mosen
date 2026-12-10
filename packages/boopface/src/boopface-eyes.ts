/**
 * Production idle eye layout for candidate C_raise (微斜略抬高).
 *
 * Values are approved internal coordinates (viewBox origin 0–240, drawn as
 * "24 24 192 192"). They already define the complete rest placement, and each
 * eye has its own width/height. Callers must not add the old IDLE_GAZE_X
 * or the idle right-eye 0.9 scale on top.
 *
 * Mapping from the designer's 100-unit definition, calibrated to the
 * production circle (r = 94), as documented in eyes-production:
 *   k = 94 / 45.5
 *   x = 120 + k * (x_old - 50)
 *   y = 120 + k * (y_old - 50) - 5 + (SHAPE_EYE_Y - 126)
 *   w,h = k * (w_old, h_old); angle unchanged
 * mochi applies an extra Y of -8, matching SHAPE_EYE_Y.
 */

export const BOOP_EYE_UNIT_SCALE = 94 / 45.5;
export const BOOP_EYE_REF_HALF = 29;
export const BOOP_EYE_OPEN_GAP = 7;
export const MOCHI_EYE_Y_SHIFT = -8;

export type BoopCapsuleEyeLayout = {
  cx: number;
  cy: number;
  w: number;
  h: number;
  /** Whole-eye rotation in degrees. Negative = backslash (top-left, bottom-right). */
  angle: number;
};

/** Approved C_raise values in production internal space; no extra idle gaze or 0.9 scale. */
export const EYE_C_RAISE_LEFT: BoopCapsuleEyeLayout = {
  cx: 102.95604395604397,
  cy: 116.03296703296704,
  w: 40.90549450549451,
  h: 53.71428571428572,
  angle: -5,
};
export const EYE_C_RAISE_RIGHT: BoopCapsuleEyeLayout = {
  cx: 161.83516483516485,
  cy: 116.03296703296704,
  w: 40.079120879120886,
  h: 53.094505494505505,
  angle: -3,
};

export const BOOP_SHAPE_EYE_Y: Record<string, number> = {
  circle: 126,
  squircle: 126,
  cloud: 134,
  bean: 124,
  blob: 126,
  mochi: 118,
  stone: 128,
  platform: 142,
  "sharp-eyes": 126,
  cat: 146,
  clover: 128,
  star: 134,
  bot: 152,
  spark: 128,
  sun: 128,
  biscuit: 128,
};

const BOOP_SHAPE_EYE_FIT: Record<string, { dx: number; scale: number }> = {
  stone: { dx: -8, scale: 0.94 },
  platform: { dx: -8, scale: 0.94 },
  cat: { dx: -10, scale: 0.88 },
  clover: { dx: -8, scale: 0.9 },
  star: { dx: -10, scale: 0.8 },
  bot: { dx: -10, scale: 0.86 },
  spark: { dx: -10, scale: 0.8 },
  sun: { dx: -8, scale: 0.88 },
  biscuit: { dx: -8, scale: 0.9 },
};

/** Extra Y applied on top of EYE_A_*.cy for a body silhouette. */
export function shapeEyeYShift(shape: string): number {
  return (BOOP_SHAPE_EYE_Y[shape] ?? 126) - 126;
}

export function shapeEyeAdjustment(shape: string): { dx: number; scale: number; dy: number } {
  const fit = BOOP_SHAPE_EYE_FIT[shape];
  return {
    dx: fit?.dx ?? 0,
    scale: fit?.scale ?? 1,
    dy: shapeEyeYShift(shape),
  };
}

export const BOOP_EYE_GROUP_CX = (EYE_C_RAISE_LEFT.cx + EYE_C_RAISE_RIGHT.cx) / 2;
export const BOOP_EYE_GROUP_CY = EYE_C_RAISE_LEFT.cy;

export function eyeCRaiseForShape(shape: string): {
  left: BoopCapsuleEyeLayout;
  right: BoopCapsuleEyeLayout;
} {
  const { dx, dy, scale } = shapeEyeAdjustment(shape);
  const adapt = (eye: BoopCapsuleEyeLayout): BoopCapsuleEyeLayout => ({
    ...eye,
    cx: BOOP_EYE_GROUP_CX + (eye.cx - BOOP_EYE_GROUP_CX) * scale + dx,
    cy: BOOP_EYE_GROUP_CY + (eye.cy - BOOP_EYE_GROUP_CY) * scale + dy,
    w: eye.w * scale,
    h: eye.h * scale,
  });
  return { left: adapt(EYE_C_RAISE_LEFT), right: adapt(EYE_C_RAISE_RIGHT) };
}

/** Open-lid positions in the eye's local (rotated) space, so the lids sit just outside the ink. */
export function openCapsuleLids(h: number): { topY: number; bottomY: number } {
  const half = h / 2;
  return { topY: -(half + BOOP_EYE_OPEN_GAP), bottomY: half + BOOP_EYE_OPEN_GAP };
}

/** Map a lid value defined on the original half-height 29 into this eye's local space. */
export function scaleLidY(referenceY: number, h: number): number {
  return (referenceY / BOOP_EYE_REF_HALF) * (h / 2);
}

export function capsuleRect(eye: BoopCapsuleEyeLayout): {
  x: number;
  y: number;
  width: number;
  height: number;
  rx: number;
} {
  return {
    x: -eye.w / 2,
    y: -eye.h / 2,
    width: eye.w,
    height: eye.h,
    rx: eye.w / 2,
  };
}

/** SVG transform that rotates the whole capsule about its centre. */
export function capsuleEyeTransform(
  eye: BoopCapsuleEyeLayout,
  extra: { sx?: number; sy?: number; dy?: number } = {},
): string {
  const sx = extra.sx ?? 1;
  const sy = extra.sy ?? 1;
  const cy = eye.cy + (extra.dy ?? 0);
  const scale = sx === 1 && sy === 1 ? "" : ` scale(${sx} ${sy})`;
  return `translate(${eye.cx} ${cy}) rotate(${eye.angle})${scale}`;
}

export function capsuleEyeMarkup(eye: BoopCapsuleEyeLayout, fill: string, dy = 0): string {
  const rect = capsuleRect(eye);
  const transform = capsuleEyeTransform(eye, { dy });
  return (
    `<g transform="${transform}">` +
    `<rect x="${rect.x}" y="${rect.y}" width="${rect.width}" height="${rect.height}" rx="${rect.rx}" fill="${fill}"/>` +
    `</g>`
  );
}

/** Axis-aligned bounding box of a rotated capsule, for overflow checks. */
export function capsuleAabb(
  eye: BoopCapsuleEyeLayout,
  dy = 0,
): {
  minX: number;
  maxX: number;
  minY: number;
  maxY: number;
} {
  const rad = (eye.angle * Math.PI) / 180;
  const c = Math.cos(rad);
  const s = Math.sin(rad);
  const hw = eye.w / 2;
  const hh = eye.h / 2;
  const xs: number[] = [];
  const ys: number[] = [];
  for (const [lx, ly] of [
    [-hw, -hh],
    [hw, -hh],
    [hw, hh],
    [-hw, hh],
  ] as const) {
    xs.push(eye.cx + lx * c - ly * s);
    ys.push(eye.cy + dy + lx * s + ly * c);
  }
  return {
    minX: Math.min(...xs),
    maxX: Math.max(...xs),
    minY: Math.min(...ys),
    maxY: Math.max(...ys),
  };
}

export function capsuleInsideCircle(
  eye: BoopCapsuleEyeLayout,
  cx = 120,
  cy = 120,
  r = 94,
  dy = 0,
  slop = 0.75,
): boolean {
  const rad = (eye.angle * Math.PI) / 180;
  const c = Math.cos(rad);
  const s = Math.sin(rad);
  const hw = eye.w / 2;
  const hh = eye.h / 2;
  const points: Array<[number, number]> = [];
  for (const [lx, ly] of [
    [-hw, -hh],
    [hw, -hh],
    [hw, hh],
    [-hw, hh],
    [0, -hh],
    [0, hh],
    [-hw, 0],
    [hw, 0],
  ] as const) {
    points.push([eye.cx + lx * c - ly * s, eye.cy + dy + lx * s + ly * c]);
  }
  const limit = r + slop;
  return points.every(([x, y]) => {
    const dx = x - cx;
    const ey = y - cy;
    return dx * dx + ey * ey <= limit * limit;
  });
}
