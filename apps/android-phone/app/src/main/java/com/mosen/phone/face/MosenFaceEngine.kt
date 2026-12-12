package com.mosen.phone.face

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Complete native Kotlin port of `packages/core/src/mosen-face-engine.ts` + `boopface-engine.ts`.
 *
 * Coordinates live in the canonical 240x240 viewBox so every expression, thinking vignette,
 * Liquid-Glass prop (`loupe`, `book`, `spark`, `celebrate_sparks`), and tactile poke reaction
 * (`wink`, `curious`, `happy`, `spin`, `sharp`) matches Web, Electron, and iOS 1:1.
 */
enum class FaceMode {
    IDLE,
    WAITING,
    THINKING,
    STREAMING,
    TOOL,
    APPROVAL,
    LISTENING,
    SUCCESS,
    DELIGHTED,
    ERROR,
    CURIOUS,
    PONDER,
    SHARP,
    SPEAKING,
    RINGING,
    SLEEPY,
    SHY,
    PEEK,
    GREET,
}

enum class ThinkingScene(val durationMs: Long) {
    READING(3900L),
    MAGNIFY(4300L),
    PONDER_MULL(3500L),
    COMPARE(3400L),
    SHARP_SCAN(3200L),
    WAVE_HOP(2800L),
    ;

    companion object {
        fun pickNext(previous: ThinkingScene?, seed: Int): ThinkingScene {
            val pool = if (previous != null) entries.filter { it != previous } else entries
            return pool[abs(seed) % pool.size]
        }
    }
}

enum class FacePoke(val durationMs: Long) {
    WINK(860L),
    CURIOUS(1050L),
    HAPPY(960L),
    SPIN(1120L),
    SHARP(1020L),
}

sealed class FaceProp {
    abstract val alpha: Float
    abstract fun withAlpha(alpha: Float): FaceProp

    data class Loupe(
        val x: Float,
        val y: Float,
        override val alpha: Float,
        val scale: Float,
    ) : FaceProp() {
        override fun withAlpha(alpha: Float) = copy(alpha = alpha)
    }

    data class Book(
        override val alpha: Float,
        val activeLine: Int,
        val lineProgress: Float,
    ) : FaceProp() {
        override fun withAlpha(alpha: Float) = copy(alpha = alpha)
    }

    data class Spark(
        override val alpha: Float,
        val scale: Float,
    ) : FaceProp() {
        override fun withAlpha(alpha: Float) = copy(alpha = alpha)
    }

    data class CelebrateSparks(
        override val alpha: Float,
        val phase: Float,
    ) : FaceProp() {
        override fun withAlpha(alpha: Float) = copy(alpha = alpha)
    }
}

data class FaceEyeState(
    val cx: Float,
    val cy: Float,
    val w: Float,
    val h: Float,
    val pill: Float = 0f,
    val angle: Float = 0f,
    val sx: Float = 1f,
    val sy: Float = 1f,
    val topY: Float = -(h / 2f + 14f),
    val bottomY: Float = h / 2f + 14f,
    val topCurve: Float = 0f,
    val bottomCurve: Float = 0f,
)

data class FaceFrame(
    val left: FaceEyeState,
    val right: FaceEyeState,
    val headX: Float = 0f,
    val headY: Float = 0f,
    val headRotate: Float = 0f,
    val headScaleX: Float = 1f,
    val headScaleY: Float = 1f,
    val props: FaceProp? = null,
)

object MosenFaceEngine {
    // Signature built-in Mosen rest eyes in 240x240 space (horizontal rounded rectangles)
    private val REST_LEFT = FaceEyeState(cx = 101.0f, cy = 115.5f, w = 48.8f, h = 34.4f, pill = 0f, angle = -3.7f)
    private val REST_RIGHT = FaceEyeState(cx = 166.2f, cy = 110.0f, w = 46.8f, h = 32.2f, pill = 0f, angle = -3.3f)

    // Canonical mobile partner BoopFace `C_raise` tall slanted vertical capsule eyes (`packages/core/src/boopface-eyes.ts`)
    private val BOOP_LEFT = FaceEyeState(cx = 102.96f, cy = 116.03f, w = 40.91f, h = 53.71f, pill = 1f, angle = -5.0f)
    private val BOOP_RIGHT = FaceEyeState(cx = 161.84f, cy = 116.03f, w = 40.08f, h = 53.09f, pill = 1f, angle = -3.0f)
    const val BOOP_EYE_GROUP_CX = (102.96f + 161.84f) / 2f
    const val BOOP_EYE_GROUP_CY = 116.03f

    // Centered eyes for full-screen glass mode so the entire phone display feels balanced
    private const val CENTER_SHIFT_X = -13.6f
    private const val ENTER_MS = 220f
    private const val TOOL_CYCLE_MS = 2400f
    private const val WRAP_RADIUS = 85f
    private val WRAP_EYE_ANGLE = kotlin.math.asin(34f / WRAP_RADIUS)
    private val WRAP_HALF_WIDTH = 27f / cos(WRAP_EYE_ANGLE)
    private const val GREET_MS = 1350f
    private const val APPROVAL_SETTLE_MS = 1520f

    fun restFrame(centered: Boolean = true): FaceFrame {
        val dx = if (centered) CENTER_SHIFT_X else 0f
        return FaceFrame(
            left = REST_LEFT.copy(cx = REST_LEFT.cx + dx),
            right = REST_RIGHT.copy(cx = REST_RIGHT.cx + dx),
        )
    }

    fun mapBotStatusToMode(
        status: String?,
        virtualDisplayActive: Boolean = false,
        callPhase: String? = null,
        isOffline: Boolean = false,
        isNightSleepy: Boolean = false,
    ): FaceMode {
        if (callPhase != null) {
            return when (callPhase) {
                "dialing", "ringing" -> FaceMode.RINGING
                "listening", "waiting_greeting" -> FaceMode.LISTENING
                "thinking" -> FaceMode.THINKING
                "speaking" -> FaceMode.SPEAKING
                "handoff" -> FaceMode.APPROVAL
                else -> FaceMode.LISTENING
            }
        }
        if (virtualDisplayActive) return FaceMode.TOOL
        if (isOffline) return FaceMode.SLEEPY
        return when (status?.lowercase()) {
            "queued", "waiting" -> FaceMode.WAITING
            "thinking", "running", "starting" -> FaceMode.THINKING
            "streaming" -> FaceMode.STREAMING
            "tool", "working", "executing" -> FaceMode.TOOL
            "waiting_approval", "waiting_input", "approval" -> FaceMode.APPROVAL
            "ringing" -> FaceMode.RINGING
            "listening" -> FaceMode.LISTENING
            "speaking" -> FaceMode.SPEAKING
            "success", "completed", "done" -> FaceMode.SUCCESS
            "delighted" -> FaceMode.DELIGHTED
            "error", "failed" -> FaceMode.ERROR
            "sleepy" -> FaceMode.SLEEPY
            else -> if (isNightSleepy) FaceMode.SLEEPY else FaceMode.IDLE
        }
    }

    fun sampleFace(
        mode: FaceMode,
        elapsedMs: Long,
        thinkingScene: ThinkingScene = ThinkingScene.READING,
        liveIdle: Boolean = true,
        centered: Boolean = true,
    ): FaceFrame {
        val raw = sampleRaw(mode, max(0L, elapsedMs).toFloat(), thinkingScene, liveIdle)
        if (!centered) return raw
        return raw.copy(
            left = raw.left.copy(cx = raw.left.cx + CENTER_SHIFT_X),
            right = raw.right.copy(cx = raw.right.cx + CENTER_SHIFT_X),
            props = when (val p = raw.props) {
                is FaceProp.Loupe -> p.copy(x = p.x + CENTER_SHIFT_X)
                else -> p
            },
        )
    }

    /**
     * Exact mobile `BoopFaceAvatar` choreography using the tall slanted vertical capsule eyes
     * (`EYE_C_RAISE_LEFT/RIGHT` from `packages/core/src/boopface-eyes.ts`).
     */
    fun sampleBoopFace(
        mode: FaceMode,
        elapsedMs: Long,
        thinkingScene: ThinkingScene = ThinkingScene.READING,
        liveIdle: Boolean = true,
    ): FaceFrame {
        val mosen = sampleRaw(mode, max(0L, elapsedMs).toFloat(), thinkingScene, liveIdle)
        return mosen.copy(
            left = mapEyeToBoopCapsule(mosen.left, REST_LEFT, BOOP_LEFT),
            right = mapEyeToBoopCapsule(mosen.right, REST_RIGHT, BOOP_RIGHT),
        )
    }

    private fun mapEyeToBoopCapsule(
        e: FaceEyeState,
        mosenRest: FaceEyeState,
        boopRest: FaceEyeState,
    ): FaceEyeState {
        val dx = e.cx - mosenRest.cx
        val dy = e.cy - mosenRest.cy
        val hRatio = clamp(e.h / mosenRest.h, 0.45f, 1.45f)
        val wRatio = clamp(e.w / mosenRest.w, 0.80f, 1.25f)
        val newH = boopRest.h * hRatio
        val newW = boopRest.w * wRatio
        val topNorm = if (e.topY <= -(e.h / 2f + 10f)) -(newH / 2f + 14f) else (e.topY / (e.h / 2f)) * (newH / 2f)
        val botNorm = if (e.bottomY >= (e.h / 2f + 10f)) (newH / 2f + 14f) else (e.bottomY / (e.h / 2f)) * (newH / 2f)
        return FaceEyeState(
            cx = boopRest.cx + dx,
            cy = boopRest.cy + dy,
            w = newW,
            h = newH,
            pill = 1f, // BoopFace partner eyes are ALWAYS full rounded capsules (rx = w/2)
            angle = boopRest.angle,
            sx = e.sx,
            sy = e.sy,
            topY = topNorm,
            bottomY = botNorm,
            topCurve = e.topCurve * (newH / mosenRest.h),
            bottomCurve = e.bottomCurve * (newH / mosenRest.h),
        )
    }

    private fun sampleRaw(
        mode: FaceMode,
        t: Float,
        thinkingScene: ThinkingScene,
        liveIdle: Boolean,
    ): FaceFrame {
        if (mode == FaceMode.IDLE) {
            if (!liveIdle) return restFrame(centered = false)
            val breath = sin((t / 4400f) * TWO_PI)
            val glanceCycle = t % 8400f
            var gx = 0f
            var gy = 0f
            var gRot = 0f
            var rSquint = 0f
            if (glanceCycle in 4800f..6700f) {
                val p = (glanceCycle - 4800f) / 1900f
                val env = when {
                    p < 0.22f -> smooth01(p / 0.22f)
                    p > 0.72f -> 1f - smooth01((p - 0.72f) / 0.28f)
                    else -> 1f
                }
                val dir = if (((t / 8400f).toInt() % 2) == 0) -1f else 1f
                gx = dir * 5.6f * env
                gy = -2.8f * env
                gRot = dir * 1.9f * env
                rSquint = (if (dir < 0f) 1f else 0f) * 0.16f * env
            }
            val rTop = -(REST_RIGHT.h / 2f + 14f) + rSquint * (REST_RIGHT.h * 0.85f)
            return FaceFrame(
                left = REST_LEFT.copy(cx = REST_LEFT.cx + gx, cy = REST_LEFT.cy + gy),
                right = REST_RIGHT.copy(cx = REST_RIGHT.cx + gx, cy = REST_RIGHT.cy + gy, topY = rTop),
                headY = -1.6f * breath,
                headRotate = gRot,
                headScaleX = 1f - 0.008f * breath,
                headScaleY = 1f + 0.012f * breath,
            )
        }

        if (mode == FaceMode.THINKING || mode == FaceMode.WAITING) {
            return sampleThinkingVignette(thinkingScene, t)
        }

        if (mode == FaceMode.STREAMING) {
            val scan = cos((t / 2800f) * TWO_PI) * 12.5f
            val nod = sin((t / 700f) * TWO_PI) * 1.4f
            val f = FaceFrame(
                left = makeEye(REST_LEFT, cx = REST_LEFT.cx + scan, cy = REST_LEFT.cy + nod * 0.6f, h = 25f, pill = 0.25f),
                right = makeEye(REST_RIGHT, cx = REST_RIGHT.cx + scan, cy = REST_RIGHT.cy + nod * 0.6f, h = 23.5f, pill = 0.25f),
                headY = nod,
                headRotate = scan * 0.14f,
            )
            return enterFromRest(f, t)
        }

        if (mode == FaceMode.TOOL) {
            val phase = t % TOOL_CYCLE_MS
            val wl = wrapEye(phase, -1)
            val wr = wrapEye(phase, 1)
            val dxL = REST_LEFT.cx - 86f
            val dxR = REST_RIGHT.cx - 154f
            val sway = sin((phase / TOOL_CYCLE_MS) * TWO_PI)
            return FaceFrame(
                left = REST_LEFT.copy(cx = wl.x + dxL, sx = wl.sx, sy = wl.sy),
                right = REST_RIGHT.copy(cx = wr.x + dxR, sx = wr.sx, sy = wr.sy),
                headX = -sway * 2.5f,
                headRotate = -sway * 2.4f,
            )
        }

        if (mode == FaceMode.APPROVAL) {
            val look = easeInOutCubic(min(1f, t / 360f))
            val lift = 10.5f * look
            val shut = blinkPulse(t - 700f, 220f, 100f, 280f)
            val breath = if (t > APPROVAL_SETTLE_MS) {
                sin(((t - APPROVAL_SETTLE_MS) / 3400f) * TWO_PI) * 1.2f
            } else {
                0f
            }
            return FaceFrame(
                left = makeEye(
                    REST_LEFT,
                    cy = REST_LEFT.cy - lift + breath * 0.5f,
                    pill = 0.35f * look,
                    topY = lerp(-(REST_LEFT.h / 2f + 14f), -1f, shut),
                    bottomY = lerp(REST_LEFT.h / 2f + 14f, -1f, shut),
                ),
                right = makeEye(
                    REST_RIGHT,
                    cy = REST_RIGHT.cy - lift + breath * 0.5f,
                    pill = 0.35f * look,
                    topY = lerp(-(REST_RIGHT.h / 2f + 14f), -1f, shut),
                    bottomY = lerp(REST_RIGHT.h / 2f + 14f, -1f, shut),
                ),
                headY = -1.5f * look + breath,
                headRotate = -1.2f * look,
            )
        }

        if (mode == FaceMode.LISTENING) {
            val phase = t % 3400f
            val breath = sin((phase / 3400f) * TWO_PI)
            val shut = blinkPulse(phase - 2350f, 120f, 55f, 160f)
            val lh = 40f
            val rh = 38f
            val f = FaceFrame(
                left = makeEye(
                    REST_LEFT,
                    cx = REST_LEFT.cx - 4.5f,
                    cy = REST_LEFT.cy + 5.5f,
                    h = lh,
                    pill = 0.55f,
                    sx = 1.03f,
                    sy = 1.05f,
                    topY = lerp(-(lh / 2f + 14f), -1f, shut),
                    bottomY = lerp(lh / 2f + 14f, -1f, shut),
                ),
                right = makeEye(
                    REST_RIGHT,
                    cx = REST_RIGHT.cx - 4.5f,
                    cy = REST_RIGHT.cy + 5.5f,
                    h = rh,
                    pill = 0.55f,
                    sx = 1.03f,
                    sy = 1.05f,
                    topY = lerp(-(rh / 2f + 14f), -1f, shut),
                    bottomY = lerp(rh / 2f + 14f, -1f, shut),
                ),
                headY = 2.4f + breath * 0.9f,
                headRotate = -8.5f + breath * 1.6f,
            )
            return enterFromRest(f, t)
        }

        if (mode == FaceMode.CURIOUS) return sampleCurious(t)
        if (mode == FaceMode.PONDER) return samplePonder(t)
        if (mode == FaceMode.SHARP) return sampleSharp(t)

        if (mode == FaceMode.SPEAKING) {
            val s1 = sin((t / 520f) * TWO_PI)
            val s2 = sin((t / 890f) * TWO_PI + 1.1f)
            val cadence = max(0f, 0.52f * s1 + 0.48f * s2)
            val nod = sin((t / 1040f) * TWO_PI) * 2.4f
            val f = FaceFrame(
                left = makeEye(
                    REST_LEFT,
                    cy = REST_LEFT.cy - cadence * 3.8f,
                    pill = 0.25f * cadence,
                    sx = 1f - cadence * 0.03f,
                    sy = 1f + cadence * 0.14f,
                ),
                right = makeEye(
                    REST_RIGHT,
                    cy = REST_RIGHT.cy - cadence * 3.8f,
                    pill = 0.25f * cadence,
                    sx = 1f - cadence * 0.03f,
                    sy = 1f + cadence * 0.14f,
                ),
                headY = -cadence * 3.4f + nod * 0.5f,
                headRotate = sin((t / 1800f) * TWO_PI) * 2.8f,
                headScaleX = 1f - cadence * 0.025f,
                headScaleY = 1f + cadence * 0.034f,
            )
            return enterFromRest(f, t)
        }

        if (mode == FaceMode.RINGING) {
            val beat = (t % 1600f) / 1600f
            val ring = when {
                beat < 0.28f -> sin((beat / 0.28f) * PI_F)
                beat < 0.56f -> sin(((beat - 0.28f) / 0.28f) * PI_F) * 0.72f
                else -> 0f
            }
            val tilt = if (beat < 0.56f) sin(beat * PI_F * 6f) * 3.5f else 0f
            val f = FaceFrame(
                left = makeEye(REST_LEFT, cy = REST_LEFT.cy - 4f - ring * 5.2f, pill = 0.4f * ring, sx = 1f + ring * 0.05f, sy = 1f + ring * 0.1f),
                right = makeEye(REST_RIGHT, cy = REST_RIGHT.cy - 4f - ring * 5.2f, pill = 0.4f * ring, sx = 1f + ring * 0.05f, sy = 1f + ring * 0.1f),
                headY = -ring * 7.0f,
                headRotate = tilt,
                headScaleX = 1f - ring * 0.04f,
                headScaleY = 1f + ring * 0.055f,
            )
            return enterFromRest(f, t)
        }

        if (mode == FaceMode.SUCCESS) {
            val morph = smooth01(t / 220f)
            val bob = if (t > 700f) 0f else sin((t / 620f) * PI_F * 4f) * 7.5f * (1f - 0.35f * (t / 620f))
            val headBob = if (t > 760f) 0f else -sin((t / 760f) * PI_F) * 5.5f
            val lh = 44f
            val rh = 42f
            return FaceFrame(
                left = makeEye(
                    REST_LEFT,
                    cy = REST_LEFT.cy + bob,
                    h = lerp(REST_LEFT.h, lh, morph),
                    pill = 0.65f * morph,
                    bottomY = lerp(lh / 2f + 14f, 1f, morph),
                    bottomCurve = 13f * morph,
                ),
                right = makeEye(
                    REST_RIGHT,
                    cy = REST_RIGHT.cy + bob,
                    h = lerp(REST_RIGHT.h, rh, morph),
                    pill = 0.65f * morph,
                    bottomY = lerp(rh / 2f + 14f, 1f, morph),
                    bottomCurve = 13f * morph,
                ),
                headY = headBob,
                headRotate = -1.8f * morph,
            )
        }

        if (mode == FaceMode.DELIGHTED) {
            val lh = 48f
            val rh = 46f
            var headY = 0f
            var headRotate = 0f
            var headScaleX = 1f
            var headScaleY = 1f
            var props: FaceProp? = null

            when {
                t < 140f -> {
                    val u = smooth01(t / 140f)
                    headY = 4.0f * u
                    headRotate = -3.0f * u
                    headScaleX = 1f + 0.06f * u
                    headScaleY = 1f - 0.06f * u
                }
                t < 1260f -> {
                    val local = t - 140f
                    if (local < 560f) {
                        val u = local / 560f
                        val arc = sin(u * PI_F)
                        val land = if (u > 0.82f) sin(((u - 0.82f) / 0.18f) * PI_F) * 2.8f else 0f
                        headY = -12.0f * arc + land
                        headRotate = sin(u * PI_F) * 6.5f
                        headScaleX = 1f - 0.055f * arc + (if (land > 0f) 0.03f * (land / 2.8f) else 0f)
                        headScaleY = 1f + 0.07f * arc - (if (land > 0f) 0.03f * (land / 2.8f) else 0f)
                    } else {
                        val u = (local - 560f) / 560f
                        val arc = sin(u * PI_F)
                        headY = -8.5f * arc
                        headRotate = -sin(u * PI_F) * 5.2f
                        headScaleX = 1f - 0.04f * arc
                        headScaleY = 1f + 0.05f * arc
                    }
                    val sp = local / 1120f
                    val alpha = when {
                        sp < 0.18f -> sp / 0.18f
                        sp > 0.72f -> 1f - smooth01((sp - 0.72f) / 0.28f)
                        else -> 1f
                    }
                    if (alpha > 0.01f) props = FaceProp.CelebrateSparks(alpha, sp)
                }
                else -> {
                    val post = t - 1260f
                    val floatWave = sin((post / 2200f) * TWO_PI)
                    val miniCycle = post % 2800f
                    val miniActive = miniCycle in 1900f..2450f
                    val miniPhase = if (miniActive) (miniCycle - 1900f) / 550f else 0f
                    val miniArc = if (miniActive) sin(miniPhase * PI_F) else 0f
                    headY = -2.0f + floatWave * 1.6f - miniArc * 5.5f
                    headRotate = sin((post / 2600f) * TWO_PI) * 3.2f
                    headScaleX = 1f - miniArc * 0.03f - floatWave * 0.01f
                    headScaleY = 1f + miniArc * 0.04f + floatWave * 0.012f
                    if (miniArc > 0.05f) props = FaceProp.CelebrateSparks(miniArc * 0.85f, miniPhase)
                }
            }
            val eyeLift = max(0f, -headY) * 0.38f
            return FaceFrame(
                left = makeEye(REST_LEFT, cy = REST_LEFT.cy - eyeLift - 2f, h = lh, pill = 0.85f, sx = 1.08f, sy = 0.96f, bottomY = lh * 0.08f, bottomCurve = 16f),
                right = makeEye(REST_RIGHT, cy = REST_RIGHT.cy - eyeLift - 2f, h = rh, pill = 0.85f, sx = 1.08f, sy = 0.96f, bottomY = rh * 0.08f, bottomCurve = 16f),
                headY = headY,
                headRotate = headRotate,
                headScaleX = headScaleX,
                headScaleY = headScaleY,
                props = props,
            )
        }

        if (mode == FaceMode.ERROR) {
            val morph = smooth01(t / 320f)
            val drop = smooth01(t / 720f)
            return FaceFrame(
                left = makeEye(REST_LEFT, cy = REST_LEFT.cy + 5.5f * drop, topY = lerp(-(REST_LEFT.h / 2f + 14f), -REST_LEFT.h * 0.08f, morph)),
                right = makeEye(REST_RIGHT, cy = REST_RIGHT.cy + 5.5f * drop, topY = lerp(-(REST_RIGHT.h / 2f + 14f), -REST_RIGHT.h * 0.08f, morph)),
                headY = 5.5f * drop,
                headRotate = -2.5f * drop,
            )
        }

        if (mode == FaceMode.SLEEPY) {
            val breath = sin((t / 5200f) * TWO_PI)
            val droop = 0.5f + 0.5f * sin((t / 5200f) * TWO_PI - 0.7f)
            val f = FaceFrame(
                left = makeEye(REST_LEFT, cy = REST_LEFT.cy + 4.5f + breath * 1.4f, topY = lerp(-REST_LEFT.h * 0.06f, REST_LEFT.h * 0.14f, droop), topCurve = 7f),
                right = makeEye(REST_RIGHT, cy = REST_RIGHT.cy + 4.5f + breath * 1.4f, topY = lerp(-REST_RIGHT.h * 0.06f, REST_RIGHT.h * 0.14f, droop), topCurve = 7f),
                headY = 3.5f + breath * 2.2f,
                headRotate = 4.5f + breath * 2.0f,
                headScaleX = 1f + breath * 0.015f,
                headScaleY = 1f - breath * 0.018f,
            )
            return enterFromRest(f, t)
        }

        if (mode == FaceMode.SHY) {
            val breath = sin((t / 3600f) * TWO_PI)
            val lh = 42f
            val rh = 40f
            val f = FaceFrame(
                left = makeEye(REST_LEFT, cy = REST_LEFT.cy + 5.5f, h = lh, pill = 0.7f, topY = -lh * 0.08f, topCurve = 15f),
                right = makeEye(REST_RIGHT, cy = REST_RIGHT.cy + 5.5f, h = rh, pill = 0.7f, topY = -rh * 0.08f, topCurve = 15f),
                headY = 3.5f + breath * 1.0f,
                headRotate = -3.2f + breath * 0.7f,
                headScaleX = 0.985f,
                headScaleY = 0.985f,
            )
            return enterFromRest(f, t)
        }

        if (mode == FaceMode.PEEK) {
            val glance = sin((t / 2600f) * TWO_PI) * 3.5f
            val lh = 40f
            val f = FaceFrame(
                left = makeEye(REST_LEFT, cy = REST_LEFT.cy + 4f, h = lh, pill = 0.65f, topY = -lh * 0.08f, topCurve = 14f),
                right = makeEye(REST_RIGHT, cx = REST_RIGHT.cx + glance, cy = REST_RIGHT.cy + 1f, h = 24f, pill = 0.3f),
                headY = 2.0f,
                headRotate = -4.8f + glance * 0.35f,
            )
            return enterFromRest(f, t)
        }

        // GREET
        val p = clamp(t / GREET_MS, 0f, 1f)
        if (p >= 1f) return restFrame(centered = false)
        val pop = when {
            p < 0.22f -> easeOutCubic(p / 0.22f)
            p < 0.78f -> 1f
            else -> 1f - easeInOutCubic((p - 0.78f) / 0.22f)
        }
        val wink = if (p in 0.2f..0.62f) sin(((p - 0.2f) / 0.42f) * PI_F) else 0f
        val wave = sin(p * PI_F * 2.5f) * 6.5f * pop
        val lh = lerp(REST_LEFT.h, 40f, pop)
        val rh = REST_RIGHT.h
        return FaceFrame(
            left = makeEye(
                REST_LEFT,
                cy = REST_LEFT.cy - pop * 3.5f,
                h = lh,
                pill = 0.5f * pop,
                bottomY = lerp(lh / 2f + 14f, lh * 0.12f, pop * 0.65f),
                bottomCurve = 11f * pop,
            ),
            right = makeEye(
                REST_RIGHT,
                cy = REST_RIGHT.cy - pop * 3.5f,
                topY = lerp(-(rh / 2f + 14f), -1f, wink),
                bottomY = lerp(rh / 2f + 14f, -1f, wink),
            ),
            headY = -pop * 5.5f,
            headRotate = wave,
            headScaleX = 1f - pop * 0.028f,
            headScaleY = 1f + pop * 0.036f,
        )
    }

    private fun sampleCurious(t: Float): FaceFrame {
        val breath = sin((t / 2800f) * TWO_PI)
        val f = FaceFrame(
            left = makeEye(REST_LEFT, cx = REST_LEFT.cx + 2f, cy = REST_LEFT.cy + 1.5f, w = 50f, h = 24f, pill = 0.35f),
            right = makeEye(REST_RIGHT, cx = REST_RIGHT.cx + 1f, cy = REST_RIGHT.cy - 4.5f + breath * 1.4f, w = 50f, h = 49f, pill = 1.0f),
            headY = -1.4f + breath * 0.9f,
            headRotate = 5.8f + breath * 1.2f,
        )
        return enterFromRest(f, t)
    }

    private fun samplePonder(t: Float): FaceFrame {
        val drift = sin((t / 3200f) * TWO_PI)
        val f = FaceFrame(
            left = makeEye(REST_LEFT, cx = REST_LEFT.cx + 5f + drift * 2.5f, cy = REST_LEFT.cy - 2f + cos((t / 3200f) * TWO_PI) * 1.2f, w = 44f, h = 24f + drift * 2.5f, pill = 0.48f),
            right = makeEye(REST_RIGHT, cx = REST_RIGHT.cx + 5f + drift * 2.5f, cy = REST_RIGHT.cy - 6.5f - drift * 1.5f, w = 48f, h = 48f, pill = 1.0f),
            headY = -2.2f * (0.5f + 0.5f * drift),
            headRotate = -4.2f + drift * 1.6f,
        )
        return enterFromRest(f, t)
    }

    private fun sampleSharp(t: Float): FaceFrame {
        val pulse = sin((t / 2600f) * TWO_PI)
        val f = FaceFrame(
            left = makeEye(REST_LEFT, cx = REST_LEFT.cx + 2f + pulse * 2.2f, cy = REST_LEFT.cy + 1.5f, w = 52f, h = 21f, pill = 0.35f),
            right = makeEye(REST_RIGHT, cx = REST_RIGHT.cx + 2f + pulse * 2.2f, cy = REST_RIGHT.cy - 1.5f, w = 48f, h = 46f, pill = 0.92f),
            headY = 1f,
            headRotate = -3.2f + pulse * 0.8f,
            headScaleX = 1.03f,
            headScaleY = 1.03f,
        )
        return enterFromRest(f, t)
    }

    private fun sampleThinkingVignette(scene: ThinkingScene, t: Float): FaceFrame {
        val dur = scene.durationMs.toFloat()
        val local = t % dur
        val p = local / dur

        when (scene) {
            ThinkingScene.READING -> {
                var gx = -12f
                var gy = -6f
                var activeLine = 0
                var lineProgress = 0f
                var nod = 0f
                var blink = 0f
                val smoothLine: (Float) -> Float = { u -> 0.3f * u + 0.7f * easeInOutCubic(u) }
                when {
                    p < 0.25f -> {
                        val u = p / 0.25f
                        gx = lerp(-12f, 12f, smoothLine(u))
                        gy = -6f
                        activeLine = 0
                        lineProgress = u
                    }
                    p < 0.32f -> {
                        val u = easeInOutCubic((p - 0.25f) / 0.07f)
                        gx = lerp(12f, -12f, u)
                        gy = lerp(-6f, 0.5f, u)
                        activeLine = 1
                    }
                    p < 0.57f -> {
                        val u = (p - 0.32f) / 0.25f
                        gx = lerp(-12f, 12f, smoothLine(u))
                        gy = 0.5f
                        activeLine = 1
                        lineProgress = u
                    }
                    p < 0.64f -> {
                        val u = easeInOutCubic((p - 0.57f) / 0.07f)
                        gx = lerp(12f, -11f, u)
                        gy = lerp(0.5f, 8f, u)
                        activeLine = 2
                    }
                    p < 0.85f -> {
                        val u = (p - 0.64f) / 0.21f
                        gx = lerp(-11f, 10f, smoothLine(u))
                        gy = 8f
                        activeLine = 2
                        lineProgress = u
                    }
                    else -> {
                        val u = (p - 0.85f) / 0.15f
                        gx = lerp(10f, 0f, easeInOutCubic(u))
                        gy = lerp(8f, 0f, easeInOutCubic(u))
                        nod = sin(u * PI_F) * 4.5f
                        blink = blinkPulse((p - 0.88f) * dur, 60f, 25f, 95f)
                        activeLine = 2
                        lineProgress = 1f
                    }
                }
                val lh = 26f
                val rh = 24.5f
                val bookAlpha = when {
                    p < 0.08f -> smooth01(p / 0.08f)
                    p > 0.88f -> 1f - smooth01((p - 0.88f) / 0.12f)
                    else -> 1f
                }
                return enterFromRest(
                    FaceFrame(
                        left = makeEye(REST_LEFT, cx = REST_LEFT.cx + gx, cy = REST_LEFT.cy + gy + nod * 0.4f, h = lh, pill = 0.25f, topY = lerp(-(lh / 2f + 14f), -1f, blink), bottomY = lerp(lh / 2f + 14f, -1f, blink)),
                        right = makeEye(REST_RIGHT, cx = REST_RIGHT.cx + gx, cy = REST_RIGHT.cy + gy + nod * 0.4f, h = rh, pill = 0.25f, topY = lerp(-(rh / 2f + 14f), -1f, blink), bottomY = lerp(rh / 2f + 14f, -1f, blink)),
                        headY = 1.5f + nod,
                        headRotate = gx * 0.22f,
                        headScaleX = 1.028f,
                        headScaleY = 1.028f,
                        props = FaceProp.Book(bookAlpha, activeLine, lineProgress),
                    ),
                    t,
                )
            }

            ThinkingScene.MAGNIFY -> {
                var lx = 215f
                var ly = 188f
                var alpha = 0f
                var scale = 0.72f
                var tilt = 0f
                var gazeX = 0f
                var gazeY = 0f
                when {
                    p < 0.14f -> {
                        val u = easeOutCubic(p / 0.14f)
                        lx = lerp(215f, 166f, u)
                        ly = lerp(188f, 114f, u)
                        alpha = u
                        scale = lerp(0.72f, 1.0f, u)
                        tilt = lerp(0f, 5.5f, u)
                        gazeX = lerp(0f, 6f, u)
                        gazeY = lerp(0f, 1f, u)
                    }
                    p < 0.34f -> {
                        val u = (p - 0.14f) / 0.2f
                        lx = 166f + sin(u * TWO_PI) * 5f
                        ly = 114f + cos(u * TWO_PI) * 3.5f
                        alpha = 1f
                        scale = 1.02f + sin(u * PI_F) * 0.04f
                        tilt = 5.5f + sin(u * PI_F) * 1.5f
                        gazeX = 6f + sin(u * TWO_PI) * 2.5f
                        gazeY = cos(u * TWO_PI) * 2f
                    }
                    p < 0.50f -> {
                        val u = easeInOutCubic((p - 0.34f) / 0.16f)
                        lx = lerp(166f, 102f, u)
                        ly = lerp(114f, 117f, u)
                        alpha = 1f
                        scale = 1.0f
                        tilt = lerp(5.5f, -5.5f, u)
                        gazeX = lerp(6f, -6f, u)
                        gazeY = 1f
                    }
                    p < 0.74f -> {
                        val u = (p - 0.50f) / 0.24f
                        lx = 102f + sin(u * TWO_PI) * 4.5f
                        ly = 117f - sin(u * PI_F) * 4.5f
                        alpha = 1f
                        scale = 1.03f + sin(u * PI_F) * 0.04f
                        tilt = -5.8f - sin(u * PI_F) * 1.4f
                        gazeX = -6f + sin(u * TWO_PI) * 2f
                        gazeY = -1.5f
                    }
                    p < 0.87f -> {
                        val u = easeInOutCubic((p - 0.74f) / 0.13f)
                        lx = lerp(102f, 158f, u)
                        ly = lerp(117f, 114f, u)
                        alpha = 1f
                        scale = 1.0f
                        tilt = lerp(-5.8f, 3.8f, u)
                        gazeX = lerp(-6f, 4f, u)
                    }
                    else -> {
                        val u = easeInOutCubic((p - 0.87f) / 0.13f)
                        lx = lerp(158f, 215f, u)
                        ly = lerp(114f, 188f, u)
                        alpha = 1f - u
                        scale = lerp(1.0f, 0.72f, u)
                        tilt = lerp(3.8f, 0f, u)
                        gazeX = lerp(4f, 0f, u)
                    }
                }
                val distL = hypot(lx - REST_LEFT.cx, ly - REST_LEFT.cy)
                val distR = hypot(lx - REST_RIGHT.cx, ly - REST_RIGHT.cy)
                val magL = alpha * smooth01(1f - distL / 46f)
                val magR = alpha * smooth01(1f - distR / 46f)
                val sqL = (1f - magL) * magR * 0.34f
                val sqR = (1f - magR) * magL * 0.34f
                val lh = lerp(REST_LEFT.h * (1f - sqL * 0.26f), 50f, magL)
                val rh = lerp(REST_RIGHT.h * (1f - sqR * 0.26f), 48f, magR)
                return enterFromRest(
                    FaceFrame(
                        left = makeEye(REST_LEFT, cx = REST_LEFT.cx + gazeX * 0.65f, cy = REST_LEFT.cy + gazeY, h = lh, pill = lerp(0.22f, 0.92f, magL), sx = 1f + magL * 0.28f, sy = 1f + magL * 0.28f),
                        right = makeEye(REST_RIGHT, cx = REST_RIGHT.cx + gazeX * 0.65f, cy = REST_RIGHT.cy + gazeY, h = rh, pill = lerp(0.22f, 0.92f, magR), sx = 1f + magR * 0.28f, sy = 1f + magR * 0.28f),
                        headY = -1.2f * alpha,
                        headRotate = tilt,
                        headScaleX = 1f + 0.045f * alpha,
                        headScaleY = 1f + 0.045f * alpha,
                        props = FaceProp.Loupe(lx, ly, alpha, scale),
                    ),
                    t,
                )
            }

            ThinkingScene.PONDER_MULL -> return samplePonder(t)
            ThinkingScene.SHARP_SCAN -> return sampleSharp(t)

            ThinkingScene.COMPARE -> {
                var gx = 0f
                var gy = 0f
                var rot = 0f
                var squint = 0f
                var pop = 0f
                var sparkAlpha = 0f
                var sparkScale = 0.2f
                when {
                    p < 0.24f -> {
                        val u = min(1f, easeOutCubic(p / 0.12f))
                        gx = -11f * u
                        gy = -2f
                        rot = -5.2f * u
                    }
                    p < 0.50f -> {
                        val u = easeOutCubic(min(1f, (p - 0.24f) / 0.12f))
                        gx = lerp(-11f, 11f, u)
                        gy = -2f
                        rot = lerp(-5.2f, 5.2f, u)
                    }
                    p < 0.68f -> {
                        val u = smooth01((p - 0.50f) / 0.12f)
                        gx = lerp(11f, 0f, u)
                        gy = lerp(-2f, 1f, u)
                        rot = lerp(5.2f, 0f, u)
                        squint = u
                    }
                    p < 0.90f -> {
                        val u = (p - 0.68f) / 0.22f
                        pop = sin(u * PI_F)
                        gy = -4.5f * pop
                        sparkAlpha = if (u < 0.25f) u / 0.25f else 1f - smooth01((u - 0.35f) / 0.65f)
                        sparkScale = 0.45f + 0.72f * easeOutCubic(min(1f, u / 0.45f))
                    }
                }
                val lh = lerp(REST_LEFT.h * (1f - squint * 0.28f), 46f, pop)
                val rh = lerp(REST_RIGHT.h * (1f - squint * 0.28f), 44f, pop)
                return enterFromRest(
                    FaceFrame(
                        left = makeEye(REST_LEFT, cx = REST_LEFT.cx + gx, cy = REST_LEFT.cy + gy, h = lh, pill = lerp(0.25f * squint, 0.75f, pop), sx = 1f + pop * 0.08f + squint * 0.04f, sy = 1f + pop * 0.1f),
                        right = makeEye(REST_RIGHT, cx = REST_RIGHT.cx + gx, cy = REST_RIGHT.cy + gy, h = rh, pill = lerp(0.25f * squint, 0.75f, pop), sx = 1f + pop * 0.08f + squint * 0.04f, sy = 1f + pop * 0.1f),
                        headY = -pop * 6.5f,
                        headRotate = rot,
                        headScaleX = 1f - pop * 0.035f,
                        headScaleY = 1f + pop * 0.048f,
                        props = if (sparkAlpha > 0.01f) FaceProp.Spark(sparkAlpha, sparkScale) else null,
                    ),
                    t,
                )
            }

            ThinkingScene.WAVE_HOP -> {
                val wave = ((local % 1180f) / 1180f) * TWO_PI
                val sway = sin((local / 2800f) * TWO_PI)
                val leftY = sin(wave) * 8.0f
                val rightY = sin(wave + 0.78f) * 8.0f
                return enterFromRest(
                    FaceFrame(
                        left = makeEye(REST_LEFT, cx = REST_LEFT.cx + sway * 3.5f, cy = REST_LEFT.cy + leftY - 2f, sy = 1f - 0.14f * (0.5f - 0.5f * sway)),
                        right = makeEye(REST_RIGHT, cx = REST_RIGHT.cx + sway * 3.5f, cy = REST_RIGHT.cy + rightY - 2f, sy = 1f + 0.08f * (0.5f + 0.5f * sway), pill = 0.45f),
                        headY = -1.4f * cos(wave),
                        headRotate = -2.4f + sway * 2.2f,
                    ),
                    t,
                )
            }
        }
    }

    /** Layers one of the 5 tactile tap/poke reactions onto a live FaceFrame. */
    fun applyPoke(base: FaceFrame, poke: FacePoke, elapsedMs: Long): Pair<FaceFrame, Boolean> {
        val dur = poke.durationMs.toFloat()
        val p = elapsedMs.toFloat() / dur
        if (p >= 1f) return base to true

        return when (poke) {
            FacePoke.WINK -> {
                val wink = when {
                    p < 0.18f -> easeOutCubic(p / 0.18f)
                    p < 0.62f -> 1f
                    else -> 1f - easeInOutCubic((p - 0.62f) / 0.38f)
                }
                val bounce = sin(p * PI_F)
                val next = base.copy(
                    left = base.left.copy(sy = base.left.sy * (1f + 0.07f * wink)),
                    right = base.right.copy(
                        topY = lerp(base.right.topY, -1f, wink),
                        bottomY = lerp(base.right.bottomY, -1f, wink),
                    ),
                    headRotate = base.headRotate + 5.2f * wink,
                    headY = base.headY - 3.5f * bounce,
                    headScaleX = base.headScaleX * (1f + 0.035f * sin(p * TWO_PI)),
                    headScaleY = base.headScaleY * (1f - 0.035f * sin(p * TWO_PI)),
                    props = null,
                )
                next to false
            }

            FacePoke.CURIOUS -> {
                val env = when {
                    p < 0.18f -> easeOutCubic(p / 0.18f)
                    p < 0.70f -> 1f
                    else -> 1f - easeInOutCubic((p - 0.70f) / 0.30f)
                }
                val target = sampleFace(FaceMode.CURIOUS, elapsedMs, centered = true)
                val next = FaceFrame(
                    left = lerpEye(base.left, target.left, env),
                    right = lerpEye(base.right, target.right, env),
                    headX = base.headX,
                    headY = base.headY - 2.5f * env,
                    headRotate = base.headRotate + 10.5f * env,
                    headScaleX = base.headScaleX * (1f + 0.04f * env),
                    headScaleY = base.headScaleY * (1f + 0.04f * env),
                    props = null,
                )
                next to false
            }

            FacePoke.HAPPY -> {
                val env = when {
                    p < 0.14f -> easeOutCubic(p / 0.14f)
                    p < 0.78f -> 1f
                    else -> 1f - easeInOutCubic((p - 0.78f) / 0.22f)
                }
                val hop = abs(sin(p * TWO_PI)) * 9.5f
                val lh = lerp(base.left.h, 46f, env)
                val rh = lerp(base.right.h, 44f, env)
                val next = base.copy(
                    left = base.left.copy(
                        h = lh,
                        pill = lerp(base.left.pill, 0.85f, env),
                        bottomY = lerp(base.left.bottomY, lh * 0.08f, env),
                        bottomCurve = lerp(base.left.bottomCurve, 16f, env),
                    ),
                    right = base.right.copy(
                        h = rh,
                        pill = lerp(base.right.pill, 0.85f, env),
                        bottomY = lerp(base.right.bottomY, rh * 0.08f, env),
                        bottomCurve = lerp(base.right.bottomCurve, 16f, env),
                    ),
                    headY = base.headY - hop,
                    headScaleX = base.headScaleX * (1f - sin(p * PI_F * 4f) * 0.045f),
                    headScaleY = base.headScaleY * (1f + sin(p * PI_F * 4f) * 0.055f),
                    props = null,
                )
                next to false
            }

            FacePoke.SPIN -> {
                var rot = 0f
                var hy = 0f
                var sx = 1f
                var sy = 1f
                var blink = 0f
                when {
                    p < 0.16f -> {
                        val k = easeInOutCubic(p / 0.16f)
                        rot = -18f * k
                        hy = 4f * k
                        sx = 1f + 0.07f * k
                        sy = 1f - 0.07f * k
                    }
                    p < 0.74f -> {
                        val u = (p - 0.16f) / 0.58f
                        val k = easeInOutCubic(u)
                        rot = lerp(-18f, 360f, k)
                        hy = -10.5f * sin(u * PI_F)
                        sx = 1f - 0.04f * sin(u * PI_F)
                        sy = 1f + 0.05f * sin(u * PI_F)
                    }
                    else -> {
                        val k = (p - 0.74f) / 0.26f
                        rot = 360f
                        val bounce = sin(k * PI_F) * (1f - k)
                        sx = 1f + 0.07f * bounce
                        sy = 1f - 0.07f * bounce
                        blink = blinkPulse((p - 0.76f) * dur, 55f, 30f, 100f)
                    }
                }
                val next = base.copy(
                    left = if (blink > 0f) base.left.copy(topY = lerp(base.left.topY, -1f, blink), bottomY = lerp(base.left.bottomY, -1f, blink)) else base.left,
                    right = if (blink > 0f) base.right.copy(topY = lerp(base.right.topY, -1f, blink), bottomY = lerp(base.right.bottomY, -1f, blink)) else base.right,
                    headRotate = base.headRotate + rot,
                    headY = base.headY + hy,
                    headScaleX = base.headScaleX * sx,
                    headScaleY = base.headScaleY * sy,
                    props = null,
                )
                next to false
            }

            FacePoke.SHARP -> {
                val env = when {
                    p < 0.14f -> easeOutCubic(p / 0.14f)
                    p < 0.74f -> 1f
                    else -> 1f - easeInOutCubic((p - 0.74f) / 0.26f)
                }
                val target = sampleFace(FaceMode.SHARP, elapsedMs, centered = true)
                val next = FaceFrame(
                    left = lerpEye(base.left, target.left, env),
                    right = lerpEye(base.right, target.right, env),
                    headX = base.headX,
                    headY = base.headY + 1.5f * env,
                    headRotate = base.headRotate - 3.5f * env,
                    headScaleX = base.headScaleX * (1f + 0.065f * env),
                    headScaleY = base.headScaleY * (1f + 0.065f * env),
                    props = null,
                )
                next to false
            }
        }
    }

    private data class WrapSample(val x: Float, val sx: Float, val sy: Float)

    private fun wrapEye(phaseMs: Float, side: Int): WrapSample {
        val time = clamp(phaseMs, 0f, TOOL_CYCLE_MS)
        val halfPi = PI_F / 2f
        val kfTimes = floatArrayOf(0f, 834f, 996f, 1260f, 1390f, 2400f)
        val kfAngles = floatArrayOf(
            0f,
            -halfPi + WRAP_EYE_ANGLE,
            -halfPi - WRAP_EYE_ANGLE,
            -3f * halfPi + WRAP_EYE_ANGLE,
            -3f * halfPi - WRAP_EYE_ANGLE,
            -TWO_PI,
        )
        var idx = 1
        while (idx < kfTimes.size - 1 && kfTimes[idx] < time) idx += 1
        val raw = (time - kfTimes[idx - 1]) / (kfTimes[idx] - kfTimes[idx - 1]).coerceAtLeast(1f)
        val t = when (idx) {
            1 -> cubicBezier(0.6123f, 0f, 0.8763f, 0.3403f, raw)
            5 -> cubicBezier(0.1677f, 0.7246f, 0.3237f, 1f, raw)
            else -> raw
        }
        val angle = lerp(kfAngles[idx - 1], kfAngles[idx], t) + side * WRAP_EYE_ANGLE
        val front = cos(angle)
        val width = if (front > 1e-4f) 2f * WRAP_HALF_WIDTH * front else 0f
        val sideFactor = clamp(1f - width / 54f, 0f, 1f)
        val rawX = 120f + WRAP_RADIUS * sin(angle)
        val x = rawX + kotlin.math.sign(rawX - 120f) * 9f * sideFactor * sideFactor * sideFactor
        val h = 58f - 18f * sideFactor * sideFactor * (3f - 2f * sideFactor)
        return WrapSample(
            x = x,
            sx = if (width <= 0.1f) 0f else (width / 54f),
            sy = h / 58f,
        )
    }

    private fun cubicBezier(x1: Float, y1: Float, x2: Float, y2: Float, x: Float): Float {
        val target = clamp(x, 0f, 1f)
        if (target == 0f || target == 1f) return target
        var guess = target
        for (i in 0 until 6) {
            val u = 1f - guess
            val cur = 3f * u * u * guess * x1 + 3f * u * guess * guess * x2 + guess * guess * guess
            val dx = 3f * u * u * x1 + 6f * u * guess * (x2 - x1) + 3f * guess * guess * (1f - x2)
            if (abs(dx) < 1e-5f) break
            guess = clamp(guess - (cur - target) / dx, 0f, 1f)
        }
        val u = 1f - guess
        return 3f * u * u * guess * y1 + 3f * u * guess * guess * y2 + guess * guess * guess
    }

    private fun makeEye(
        base: FaceEyeState,
        cx: Float = base.cx,
        cy: Float = base.cy,
        w: Float = base.w,
        h: Float = base.h,
        pill: Float = base.pill,
        angle: Float = base.angle,
        sx: Float = 1f,
        sy: Float = 1f,
        topY: Float = -(h / 2f + 14f),
        bottomY: Float = h / 2f + 14f,
        topCurve: Float = 0f,
        bottomCurve: Float = 0f,
    ) = FaceEyeState(cx, cy, w, h, pill, angle, sx, sy, topY, bottomY, topCurve, bottomCurve)

    private fun enterFromRest(frame: FaceFrame, elapsed: Float): FaceFrame {
        val k = smooth01(elapsed / ENTER_MS)
        if (k >= 1f) return frame
        val rest = restFrame(centered = false)
        return FaceFrame(
            left = lerpEye(rest.left, frame.left, k),
            right = lerpEye(rest.right, frame.right, k),
            headX = lerp(rest.headX, frame.headX, k),
            headY = lerp(rest.headY, frame.headY, k),
            headRotate = lerp(rest.headRotate, frame.headRotate, k),
            headScaleX = lerp(rest.headScaleX, frame.headScaleX, k),
            headScaleY = lerp(rest.headScaleY, frame.headScaleY, k),
            props = frame.props?.withAlpha(frame.props.alpha * k),
        )
    }

    fun lerpEye(a: FaceEyeState, b: FaceEyeState, k: Float): FaceEyeState = FaceEyeState(
        cx = lerp(a.cx, b.cx, k),
        cy = lerp(a.cy, b.cy, k),
        w = lerp(a.w, b.w, k),
        h = lerp(a.h, b.h, k),
        pill = lerp(a.pill, b.pill, k),
        angle = lerp(a.angle, b.angle, k),
        sx = lerp(a.sx, b.sx, k),
        sy = lerp(a.sy, b.sy, k),
        topY = lerp(a.topY, b.topY, k),
        bottomY = lerp(a.bottomY, b.bottomY, k),
        topCurve = lerp(a.topCurve, b.topCurve, k),
        bottomCurve = lerp(a.bottomCurve, b.bottomCurve, k),
    )

    fun clamp(v: Float, minVal: Float, maxVal: Float): Float = max(minVal, min(maxVal, v))
    fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
    fun smooth01(v: Float): Float {
        val t = clamp(v, 0f, 1f)
        return t * t * (3f - 2f * t)
    }
    fun easeOutCubic(v: Float): Float {
        val t = clamp(v, 0f, 1f)
        val inv = 1f - t
        return 1f - inv * inv * inv
    }
    fun easeInOutCubic(v: Float): Float {
        val x = clamp(v, 0f, 1f)
        return if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f) * (-2f * x + 2f) * (-2f * x + 2f) / 2f
    }
    fun blinkPulse(localMs: Float, closeMs: Float, holdMs: Float, openMs: Float): Float {
        if (localMs <= 0f) return 0f
        if (localMs < closeMs) return easeInOutCubic(localMs / closeMs)
        if (localMs < closeMs + holdMs) return 1f
        val reopen = localMs - closeMs - holdMs
        if (reopen < openMs) return 1f - easeInOutCubic(reopen / openMs)
        return 0f
    }

    private const val PI_F = PI.toFloat()
    private const val TWO_PI = (PI * 2.0).toFloat()
}
