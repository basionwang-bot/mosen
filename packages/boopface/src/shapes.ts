/**
 * Silhouette keys and encoding helpers for cross-platform BoopFace avatars.
 */

export const MOSEN_BOOP_SHAPE_KEYS = [
  "circle",
  "squircle",
  "cloud",
  "bean",
  "blob",
  "mochi",
  "stone",
  "platform",
  "sharp-eyes",
  "cat",
  "clover",
  "star",
  "bot",
  "spark",
  "sun",
  "biscuit",
] as const;

export type MosenBoopShapeKey = (typeof MOSEN_BOOP_SHAPE_KEYS)[number];
export const MOSEN_BOOP_SHAPE_COUNT = MOSEN_BOOP_SHAPE_KEYS.length;
export const MOSEN_BOOP_LOOK_BASE = 2000;

export const MOSEN_PALETTE = {
  cobalt: "#0D6EFD",
  amber: "#F59E0B",
  teal: "#14B8A6",
  coral: "#F97316",
  pink: "#EC4899",
  violet: "#8B5CF6",
  indigo: "#6366F1",
  ink: "#08090B",
} as const;

function clampIndex(value: number, count: number): number {
  if (!Number.isFinite(value)) return 0;
  const n = Math.trunc(value);
  return ((n % count) + count) % count;
}

/** True when a stored BoopFace key was withdrawn from the picker (`sharp-eyes`). */
export function isWithdrawnBoopShape(shape: string | undefined): boolean {
  return shape === "sharp-eyes";
}

/** Resolve a stored shape key to its active drawn silhouette. */
export function displayBoopShapeKey(shape: string | undefined): MosenBoopShapeKey {
  if (isWithdrawnBoopShape(shape) || shape === undefined) return "circle";
  return (MOSEN_BOOP_SHAPE_KEYS as readonly string[]).includes(shape)
    ? (shape as MosenBoopShapeKey)
    : "squircle";
}

export function encodeBoopLook(color: string, shapeIndex: number): string {
  return `${color}::shape_${MOSEN_BOOP_LOOK_BASE + clampIndex(shapeIndex, MOSEN_BOOP_SHAPE_COUNT)}`;
}

export function parseBoopLook(raw: string): { color: string; shape: MosenBoopShapeKey } | null {
  if (!raw.includes("::shape_")) return null;
  const [colorPart, shapePart] = raw.split("::shape_");
  const n = /^\d+$/.test(shapePart ?? "") ? Number(shapePart) : Number.NaN;
  if (!Number.isSafeInteger(n) || n < MOSEN_BOOP_LOOK_BASE) return null;
  const index = clampIndex(n - MOSEN_BOOP_LOOK_BASE, MOSEN_BOOP_SHAPE_COUNT);
  return {
    color: colorPart || MOSEN_PALETTE.cobalt,
    shape: displayBoopShapeKey(MOSEN_BOOP_SHAPE_KEYS[index]),
  };
}
