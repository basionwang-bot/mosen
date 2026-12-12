package com.mosen.phone.face

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Full-screen living face canvas synchronized 1:1 with Mosen Mobile's flat-matte visual language:
 * - ZERO invented gradients, ZERO fake eye specular dots, ZERO artificial haze
 * - Built-in Mosen wears signature horizontal rounded-rectangle eyes on pure flat Cobalt / Obsidian / Ceramic
 * - Partner Bots wear their authentic BoopFace silhouette + tall slanted `C_raise` capsule eyes
 * - Supports 60fps 19-mode choreography, 6 thinking vignettes, 5 pokes, spring touch gaze,
 *   forehead petting haptics, and battery-safe accelerometer tilt/shake
 */
@Composable
fun FullScreenMosenFace(
    theme: FaceSurfaceTheme,
    mode: FaceMode,
    modifier: Modifier = Modifier,
    look: ResolvedBotLook? = null,
    faceScale: Float = 1f,
    verticalBias: Float = 0.46f,
    rmsLevel: Float = 0f,
    interactive: Boolean = true,
    enableTiltSensor: Boolean = true,
    onPokeFeedback: ((FacePoke) -> Unit)? = null,
) {
    val context = LocalContext.current
    val haptic = remember(context) { SoftHaptics(context) }

    var modeStartNs by remember { mutableLongStateOf(0L) }
    var lastMode by remember { mutableStateOf(mode) }
    var currentScene by remember { mutableStateOf(ThinkingScene.READING) }
    var sceneStartNs by remember { mutableLongStateOf(0L) }
    var sceneSeed by remember { mutableIntStateOf(Random.nextInt(1000)) }

    val physics = remember { InteractiveFacePhysics() }
    var activePoke by remember { mutableStateOf<FacePoke?>(null) }
    var pokeStartNs by remember { mutableLongStateOf(0L) }
    var pokeCycleIdx by remember { mutableIntStateOf(0) }
    var frameClockNs by remember { mutableLongStateOf(0L) }

    if (enableTiltSensor && interactive) {
        DisposableEffect(context) {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            val listener = object : SensorEventListener {
                private var lastShakeMs = 0L
                override fun onSensorChanged(event: SensorEvent) {
                    val ax = event.values.getOrNull(0) ?: return
                    val ay = event.values.getOrNull(1) ?: return
                    val az = event.values.getOrNull(2) ?: return
                    physics.sensorTiltX = MosenFaceEngine.clamp(-ax / 6.5f, -1f, 1f)
                    physics.sensorTiltY = MosenFaceEngine.clamp((ay - 6.5f) / 6.5f, -1f, 1f)
                    val gForce = hypot(hypot(ax, ay), az) / 9.81f
                    val now = System.currentTimeMillis()
                    if (gForce > 2.35f && now - lastShakeMs > 1400L) {
                        lastShakeMs = now
                        activePoke = FacePoke.SPIN
                        pokeStartNs = frameClockNs
                        haptic.click()
                    }
                }
                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            if (accel != null) {
                sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI)
            }
            onDispose {
                sm?.unregisterListener(listener)
                physics.sensorTiltX = 0f
                physics.sensorTiltY = 0f
            }
        }
    }

    LaunchedEffect(mode) {
        if (mode != lastMode) {
            lastMode = mode
            modeStartNs = frameClockNs
            if (mode == FaceMode.THINKING || mode == FaceMode.WAITING) {
                sceneSeed += 1
                currentScene = ThinkingScene.pickNext(currentScene, sceneSeed)
                sceneStartNs = frameClockNs
            }
        }
    }

    LaunchedEffect(Unit) {
        var prevNs = 0L
        while (true) {
            withFrameNanos { now ->
                if (modeStartNs == 0L) modeStartNs = now
                if (sceneStartNs == 0L) sceneStartNs = now
                val dt = if (prevNs == 0L) 0.016f else min(0.05f, (now - prevNs) / 1_000_000_000f)
                prevNs = now
                frameClockNs = now

                if (mode == FaceMode.THINKING || mode == FaceMode.WAITING) {
                    val sceneElapsedMs = (now - sceneStartNs) / 1_000_000L
                    if (sceneElapsedMs >= currentScene.durationMs) {
                        sceneSeed += 1
                        currentScene = ThinkingScene.pickNext(currentScene, sceneSeed)
                        sceneStartNs = now
                    }
                }

                val poke = activePoke
                if (poke != null && (now - pokeStartNs) / 1_000_000L >= poke.durationMs) {
                    activePoke = null
                }

                physics.step(dt, isSleepy = mode == FaceMode.SLEEPY)
            }
        }
    }

    val gestureModifier = if (interactive) {
        Modifier
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { pos ->
                        val relX = (pos.x / size.width.coerceAtLeast(1)) * 2f - 1f
                        val relY = (pos.y / size.height.coerceAtLeast(1)) * 2f - 1f
                        val nextPoke = when {
                            abs(relY) < 0.35f && relX < -0.05f -> FacePoke.WINK
                            abs(relY) < 0.35f && relX > 0.05f -> FacePoke.CURIOUS
                            else -> FacePoke.entries[pokeCycleIdx % FacePoke.entries.size]
                        }
                        pokeCycleIdx += 1
                        activePoke = nextPoke
                        pokeStartNs = frameClockNs
                        haptic.click()
                        onPokeFeedback?.invoke(nextPoke)
                    },
                )
            }
            .pointerInput(Unit) {
                var lastPurrMs = 0L
                detectDragGestures(
                    onDragStart = { pos ->
                        physics.touchActive = true
                        physics.setPointerNormalized(
                            (pos.x / size.width.coerceAtLeast(1)) * 2f - 1f,
                            (pos.y / size.height.coerceAtLeast(1)) * 2f - 1f,
                        )
                    },
                    onDragEnd = {
                        physics.touchActive = false
                        physics.lastDragX = null
                    },
                    onDragCancel = {
                        physics.touchActive = false
                        physics.lastDragX = null
                    },
                    onDrag = { change, _ ->
                        val nx = (change.position.x / size.width.coerceAtLeast(1)) * 2f - 1f
                        val ny = (change.position.y / size.height.coerceAtLeast(1)) * 2f - 1f
                        physics.setPointerNormalized(nx, ny)
                        if (ny < -0.05f) {
                            val prevX = physics.lastDragX
                            if (prevX != null) {
                                val dx = abs(nx - prevX)
                                if (dx in 0.015f..0.45f) {
                                    physics.petEnergy = min(1.5f, physics.petEnergy + dx * 2.8f)
                                    val nowMs = System.currentTimeMillis()
                                    if (physics.petEnergy > 0.35f && nowMs - lastPurrMs > 170L) {
                                        lastPurrMs = nowMs
                                        haptic.tick()
                                    }
                                }
                            }
                        }
                        physics.lastDragX = nx
                    },
                )
            }
    } else {
        Modifier
    }

    Box(modifier = modifier.then(gestureModifier)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val nowNs = frameClockNs
            val modeElapsedMs = if (nowNs > modeStartNs) (nowNs - modeStartNs) / 1_000_000L else 0L
            val sceneElapsedMs = if (nowNs > sceneStartNs) (nowNs - sceneStartNs) / 1_000_000L else 0L

            val customLook = if (look != null && !look.isMosenMascot) look else null
            val pettingHappy = physics.petEnergy > 0.38f

            // 1. Pure flat-matte hardware glass surface (ZERO fake gradients or nebula haze!)
            val bgColor = when {
                customLook != null && theme == FaceSurfaceTheme.COBALT -> customLook.bodyColor
                theme == FaceSurfaceTheme.COBALT -> BotAvatarShapes.MosenBrandBlue
                theme == FaceSurfaceTheme.OBSIDIAN -> Color.Black
                else -> Color(0xFFF4F3EE)
            }
            drawRect(bgColor)

            // 2. Sample authentic choreography (Mosen horizontal eyes vs Partner BoopFace tall capsules)
            val activeMode = if (pettingHappy) FaceMode.DELIGHTED else mode
            val sampleElapsed = if (activeMode == FaceMode.THINKING || activeMode == FaceMode.WAITING) sceneElapsedMs else modeElapsedMs
            var frame = if (customLook != null) {
                MosenFaceEngine.sampleBoopFace(
                    mode = activeMode,
                    elapsedMs = sampleElapsed,
                    thinkingScene = currentScene,
                    liveIdle = true,
                )
            } else {
                MosenFaceEngine.sampleFace(
                    mode = activeMode,
                    elapsedMs = sampleElapsed,
                    thinkingScene = currentScene,
                    liveIdle = true,
                    centered = true,
                )
            }

            val poke = activePoke
            if (poke != null) {
                val pokeElapsedMs = max(0L, (nowNs - pokeStartNs) / 1_000_000L)
                val (poked, done) = MosenFaceEngine.applyPoke(frame, poke, pokeElapsedMs)
                if (!done) frame = poked
            }

            val blinkAmt = if (activeMode == FaceMode.IDLE || activeMode == FaceMode.LISTENING) {
                sin(physics.blink * PI.toFloat())
            } else {
                0f
            }
            val gazeDx = physics.lookX * 14f
            val gazeDy = physics.lookY * 11f
            val rmsBoost = if (activeMode == FaceMode.LISTENING || activeMode == FaceMode.SPEAKING) rmsLevel * 0.22f else 0f

            // 3. Map canonical 240x240 engine space onto the phone glass
            val minSide = min(size.width, size.height)
            val viewportSpan = minSide * (if (customLook != null) 0.92f else 1.06f) * faceScale
            val s = viewportSpan / 240f
            val originX = (size.width - viewportSpan) * 0.5f
            val originY = size.height * verticalBias - viewportSpan * 0.5f

            val eyeColor = when {
                customLook != null -> customLook.eyeColor
                theme == FaceSurfaceTheme.CERAMIC -> BotAvatarShapes.InkBlack
                else -> Color.White
            }

            translate(left = originX, top = originY) {
                scale(scaleX = s, scaleY = s, pivot = Offset.Zero) {
                    translate(left = frame.headX + gazeDx * 0.35f, top = frame.headY + gazeDy * 0.35f) {
                        rotate(degrees = frame.headRotate + physics.lookX * 2.2f, pivot = Offset(120f, 120f)) {
                            scale(scaleX = frame.headScaleX, scaleY = frame.headScaleY, pivot = Offset(120f, 120f)) {
                                if (customLook != null) {
                                    // Partner Bot: flat-matte silhouette + clipped authentic BoopFace capsule eyes
                                    val bodyPath = BotAvatarShapes.bodyPath240(customLook.shape)
                                    val fit = BotAvatarShapes.eyeFitFor(customLook.shape)
                                    if (theme != FaceSurfaceTheme.COBALT) {
                                        drawPath(path = bodyPath, color = customLook.bodyColor)
                                    }
                                    val drawEyesBlock: DrawScope.() -> Unit = {
                                        drawExpressiveEye(
                                            eye = applyBoopEyeFit(frame.left, fit, gazeDx, gazeDy, blinkAmt, rmsBoost),
                                            fill = eyeColor,
                                        )
                                        drawExpressiveEye(
                                            eye = applyBoopEyeFit(frame.right, fit, gazeDx, gazeDy, blinkAmt, rmsBoost),
                                            fill = eyeColor,
                                        )
                                    }
                                    if (theme != FaceSurfaceTheme.COBALT) {
                                        clipPath(bodyPath) { drawEyesBlock() }
                                    } else {
                                        drawEyesBlock()
                                    }
                                } else {
                                    // Main Mosen full-screen glass face (pure crisp eyes, zero glint dots!)
                                    drawExpressiveEye(
                                        eye = applyMosenGazeAndBlink(frame.left, gazeDx, gazeDy, blinkAmt, rmsBoost),
                                        fill = eyeColor,
                                    )
                                    drawExpressiveEye(
                                        eye = applyMosenGazeAndBlink(frame.right, gazeDx, gazeDy, blinkAmt, rmsBoost),
                                        fill = eyeColor,
                                    )
                                }

                                frame.props?.let { prop ->
                                    drawFaceProp(
                                        prop = prop,
                                        accentColor = customLook?.bodyColor ?: BotAvatarShapes.MosenBrandBlue,
                                        darkSurface = theme != FaceSurfaceTheme.CERAMIC,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 1:1 Kotlin mirror of `apps/mobile`'s `MosenBrandMark` (built-in Mosen) & `BoopFaceAvatar` (partner Bots).
 *
 * - Exact `BOOP_VIEWBOX` (`24 24 192 192`) framing
 * - Pure flat-matte silhouette fill (ZERO fake gradients or halos)
 * - Partner Bots wear authentic `EYE_C_RAISE` tall slanted vertical capsule eyes clipped inside their silhouette
 * - Main Mosen wears horizontal soft-rounded rectangular eyes inside the superellipse
 */
@Composable
fun BotSilhouetteFace(
    look: ResolvedBotLook,
    mode: FaceMode,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    darkBackdrop: Boolean = true,
    seedOffset: Int = 0,
) {
    var clockMs by remember { mutableLongStateOf(0L) }
    var currentScene by remember(seedOffset) {
        mutableStateOf(ThinkingScene.entries[abs(seedOffset) % ThinkingScene.entries.size])
    }
    var sceneStartMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(animate, mode) {
        if (!animate) return@LaunchedEffect
        val startNs = System.nanoTime()
        while (true) {
            withFrameNanos { now ->
                val elapsed = (now - startNs) / 1_000_000L + (seedOffset * 730L)
                clockMs = elapsed
                if (mode == FaceMode.THINKING || mode == FaceMode.WAITING) {
                    if (elapsed - sceneStartMs >= currentScene.durationMs) {
                        currentScene = ThinkingScene.pickNext(currentScene, (elapsed / 997L).toInt() + seedOffset)
                        sceneStartMs = elapsed
                    }
                }
            }
        }
    }

    Canvas(modifier = modifier) {
        val elapsed = if (animate) clockMs else 0L
        val sceneElapsed = max(0L, elapsed - sceneStartMs)
        val sampleT = if (mode == FaceMode.THINKING || mode == FaceMode.WAITING) sceneElapsed else elapsed

        val frame = if (look.isMosenMascot) {
            MosenFaceEngine.sampleFace(
                mode = mode,
                elapsedMs = sampleT,
                thinkingScene = currentScene,
                liveIdle = animate,
                centered = false,
            )
        } else {
            MosenFaceEngine.sampleBoopFace(
                mode = mode,
                elapsedMs = sampleT,
                thinkingScene = currentScene,
                liveIdle = animate,
            )
        }

        val side = min(size.width, size.height)
        // Exact mobile viewBox framing: 240x240 for MosenBrandMark, 24..216 (192x192) for BoopFaceAvatar
        val vbSize = if (look.isMosenMascot) 240f else 192f
        val vbOffset = if (look.isMosenMascot) 0f else -24f
        val s = side / vbSize
        val ox = (size.width - side) * 0.5f
        val oy = (size.height - side) * 0.5f

        val bodyPath = BotAvatarShapes.bodyPath240(look.shape)
        val fit = if (look.isMosenMascot) ShapeEyeFit() else BotAvatarShapes.eyeFitFor(look.shape)

        translate(left = ox, top = oy) {
            scale(scaleX = s, scaleY = s, pivot = Offset.Zero) {
                translate(left = vbOffset, top = vbOffset) {
                    translate(left = frame.headX, top = frame.headY) {
                        rotate(degrees = frame.headRotate, pivot = Offset(120f, 120f)) {
                            scale(scaleX = frame.headScaleX, scaleY = frame.headScaleY, pivot = Offset(120f, 120f)) {
                                // Pure flat-matte body silhouette (exact match to mobile!)
                                drawPath(path = bodyPath, color = look.bodyColor)

                                // Eyes clipped strictly inside the silhouette (exact match to mobile!)
                                clipPath(bodyPath) {
                                    drawExpressiveEye(
                                        eye = if (look.isMosenMascot) frame.left else applyBoopEyeFit(frame.left, fit),
                                        fill = look.eyeColor,
                                    )
                                    drawExpressiveEye(
                                        eye = if (look.isMosenMascot) frame.right else applyBoopEyeFit(frame.right, fit),
                                        fill = look.eyeColor,
                                    )
                                }

                                // Liquid-Glass thinking & celebration props when legible
                                if (side >= 100f) {
                                    frame.props?.let { prop ->
                                        drawFaceProp(
                                            prop = prop,
                                            accentColor = look.bodyColor,
                                            darkSurface = darkBackdrop,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawExpressiveEye(
    eye: FaceEyeState,
    fill: Color,
) {
    if (eye.sx < 0.03f || eye.sy < 0.03f) return
    val w = max(6f, eye.w)
    val h = max(5f, eye.h)
    val hw = w / 2f
    val hh = h / 2f
    val corner = MosenFaceEngine.clamp(
        min(w, h) * (0.21f + 0.29f * MosenFaceEngine.clamp(eye.pill, 0f, 1f)),
        2f,
        min(hw, hh),
    )

    val eyePath = Path().apply {
        addRoundRect(
            RoundRect(
                left = -hw,
                top = -hh,
                right = hw,
                bottom = hh,
                cornerRadius = CornerRadius(corner, corner),
            ),
        )
    }

    val lidGap = eye.bottomY - eye.topY
    val visiblePath = if (lidGap <= 4.5f) {
        val midY = (eye.topY + eye.bottomY) * 0.5f
        val slitH = 5.0f
        Path().apply {
            addRoundRect(
                RoundRect(
                    left = -hw * 0.94f,
                    top = midY - slitH / 2f,
                    right = hw * 0.94f,
                    bottom = midY + slitH / 2f,
                    cornerRadius = CornerRadius(slitH / 2f, slitH / 2f),
                ),
            )
        }
    } else {
        var clipped = eyePath
        if (eye.topY > -hh - 2f) {
            val topShutter = Path().apply {
                val extent = max(hw, hh) * 3f
                moveTo(-extent, -extent)
                lineTo(extent, -extent)
                lineTo(extent, eye.topY)
                quadraticTo(0f, eye.topY + eye.topCurve, -extent, eye.topY)
                close()
            }
            clipped = Path.combine(PathOperation.Difference, clipped, topShutter)
        }
        if (eye.bottomY < hh + 2f) {
            val botShutter = Path().apply {
                val extent = max(hw, hh) * 3f
                moveTo(-extent, eye.bottomY)
                quadraticTo(0f, eye.bottomY - eye.bottomCurve, extent, eye.bottomY)
                lineTo(extent, extent)
                lineTo(-extent, extent)
                close()
            }
            clipped = Path.combine(PathOperation.Difference, clipped, botShutter)
        }
        clipped
    }

    translate(left = eye.cx, top = eye.cy) {
        rotate(degrees = eye.angle, pivot = Offset.Zero) {
            scale(scaleX = eye.sx, scaleY = eye.sy, pivot = Offset.Zero) {
                drawPath(path = visiblePath, color = fill)
            }
        }
    }
}

private fun DrawScope.drawFaceProp(
    prop: FaceProp,
    accentColor: Color,
    darkSurface: Boolean,
) {
    val op = MosenFaceEngine.clamp(prop.alpha, 0f, 1f)
    if (op <= 0.01f) return

    when (prop) {
        is FaceProp.Loupe -> {
            val sc = if (prop.scale <= 0f) 1f else prop.scale
            translate(left = prop.x, top = prop.y) {
                scale(scaleX = sc, scaleY = sc, pivot = Offset.Zero) {
                    drawLine(
                        color = Color(0xFF0C1220).copy(alpha = 0.34f * op),
                        start = Offset(23f, 23f),
                        end = Offset(46f, 46f),
                        strokeWidth = 10.5f,
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = Color.White.copy(alpha = op),
                        start = Offset(23f, 23f),
                        end = Offset(45f, 45f),
                        strokeWidth = 7.2f,
                        cap = StrokeCap.Round,
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.16f * op),
                        radius = 32.5f,
                        center = Offset.Zero,
                    )
                    drawCircle(
                        color = Color(0xFF0C1220).copy(alpha = 0.28f * op),
                        radius = 32.5f,
                        center = Offset.Zero,
                        style = Stroke(width = 7.5f),
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = op),
                        radius = 32.5f,
                        center = Offset.Zero,
                        style = Stroke(width = 4.8f),
                    )
                }
            }
        }

        is FaceProp.Book -> {
            translate(left = 172f, top = 180f) {
                rotate(degrees = -10f, pivot = Offset.Zero) {
                    val pages = Path().apply {
                        moveTo(0f, -13f)
                        cubicTo(-9f, -19f, -22f, -19f, -33f, -14f)
                        lineTo(-36f, 16f)
                        cubicTo(-25f, 11f, -11f, 12f, 0f, 18f)
                        cubicTo(11f, 12f, 25f, 11f, 36f, 16f)
                        lineTo(33f, -14f)
                        cubicTo(22f, -19f, 9f, -19f, 0f, -13f)
                        close()
                    }
                    translate(top = 3f) {
                        drawPath(pages, color = Color(0xFF0F172A).copy(alpha = 0.22f * op))
                    }
                    drawPath(pages, color = Color.White.copy(alpha = 0.96f * op))
                    drawPath(
                        pages,
                        color = Color(0xFF0F172A).copy(alpha = 0.22f * op),
                        style = Stroke(width = 2.2f, join = StrokeJoin.Round),
                    )
                    drawLine(
                        color = Color(0xFF0F172A).copy(alpha = 0.20f * op),
                        start = Offset(0f, -13f),
                        end = Offset(0f, 18f),
                        strokeWidth = 2f,
                        cap = StrokeCap.Round,
                    )
                    val rowYs = floatArrayOf(-6f, 0.8f, 7.6f)
                    rowYs.forEachIndexed { idx, ry ->
                        val progress = when {
                            idx < prop.activeLine -> 1f
                            idx == prop.activeLine -> prop.lineProgress
                            else -> 0f
                        }
                        val leftFrac = MosenFaceEngine.clamp(progress / 0.48f, 0f, 1f)
                        val rightFrac = MosenFaceEngine.clamp((progress - 0.52f) / 0.48f, 0f, 1f)
                        val lw = if (idx == 2) 17f else 21f
                        val rw = if (idx == 2) 15f else 21f
                        drawRoundRect(
                            color = Color(0xFF0F172A).copy(alpha = 0.16f * op),
                            topLeft = Offset(-26f, ry),
                            size = Size(lw, 3.1f),
                            cornerRadius = CornerRadius(1.55f, 1.55f),
                        )
                        if (leftFrac > 0.04f) {
                            drawRoundRect(
                                color = accentColor.copy(alpha = 0.88f * op),
                                topLeft = Offset(-26f, ry),
                                size = Size(lw * leftFrac, 3.1f),
                                cornerRadius = CornerRadius(1.55f, 1.55f),
                            )
                        }
                        drawRoundRect(
                            color = Color(0xFF0F172A).copy(alpha = 0.16f * op),
                            topLeft = Offset(5f, ry),
                            size = Size(rw, 3.1f),
                            cornerRadius = CornerRadius(1.55f, 1.55f),
                        )
                        if (rightFrac > 0.04f) {
                            drawRoundRect(
                                color = accentColor.copy(alpha = 0.88f * op),
                                topLeft = Offset(5f, ry),
                                size = Size(rw * rightFrac, 3.1f),
                                cornerRadius = CornerRadius(1.55f, 1.55f),
                            )
                        }
                    }
                }
            }
        }

        is FaceProp.Spark -> {
            val sc = if (prop.scale <= 0f) 1f else prop.scale
            val sparkColor = if (darkSurface) Color.White else BotAvatarShapes.InkBlack
            drawFourPointStar(cx = 186f, cy = 48f, radius = 17f * sc, color = sparkColor.copy(alpha = op))
        }

        is FaceProp.CelebrateSparks -> {
            val p = MosenFaceEngine.clamp(prop.phase, 0f, 1f)
            val sparkColor = if (darkSurface) Color.White else accentColor
            val items = listOf(
                Triple(Offset(198f, 44f), 0.78f, 0f),
                Triple(Offset(38f, 56f), 0.56f, 0.12f),
                Triple(Offset(180f, 22f), 0.44f, 0.20f),
            )
            items.forEach { (pt, baseSc, delay) ->
                val local = MosenFaceEngine.clamp((p - delay) / (1f - delay), 0f, 1f)
                val pop = sin(local * PI.toFloat())
                val sc = baseSc * (0.4f + 0.75f * pop)
                val alpha = MosenFaceEngine.clamp(pop * 1.25f, 0f, 1f) * op
                if (alpha > 0.02f) {
                    drawFourPointStar(
                        cx = pt.x,
                        cy = pt.y - 9f * local,
                        radius = 14f * sc,
                        color = sparkColor.copy(alpha = alpha),
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawFourPointStar(cx: Float, cy: Float, radius: Float, color: Color) {
    val c = radius * 0.24f
    val path = Path().apply {
        moveTo(cx, cy - radius)
        cubicTo(cx + c * 0.5f, cy - c, cx + c, cy - c * 0.5f, cx + radius, cy)
        cubicTo(cx + c, cy + c * 0.5f, cx + c * 0.5f, cy + c, cx, cy + radius)
        cubicTo(cx - c * 0.5f, cy + c, cx - c, cy + c * 0.5f, cx - radius, cy)
        cubicTo(cx - c, cy - c * 0.5f, cx - c * 0.5f, cy - c, cx, cy - radius)
        close()
    }
    drawPath(path, color = color)
}

private fun applyMosenGazeAndBlink(
    eye: FaceEyeState,
    gazeDx: Float,
    gazeDy: Float,
    blinkAmt: Float,
    rmsBoost: Float,
): FaceEyeState {
    val nextTop = if (blinkAmt > 0.01f) MosenFaceEngine.lerp(eye.topY, -1f, blinkAmt) else eye.topY
    val nextBot = if (blinkAmt > 0.01f) MosenFaceEngine.lerp(eye.bottomY, -1f, blinkAmt) else eye.bottomY
    return eye.copy(
        cx = eye.cx + gazeDx,
        cy = eye.cy + gazeDy,
        sy = eye.sy * (1f + rmsBoost),
        topY = nextTop,
        bottomY = nextBot,
    )
}

/** Matches `eyeCRaiseForShape()` in packages/core/src/boopface-eyes.ts 1:1. */
private fun applyBoopEyeFit(
    eye: FaceEyeState,
    fit: ShapeEyeFit,
    gazeDx: Float = 0f,
    gazeDy: Float = 0f,
    blinkAmt: Float = 0f,
    rmsBoost: Float = 0f,
): FaceEyeState {
    val scaledW = eye.w * fit.scale
    val scaledH = eye.h * fit.scale
    val topScaled = eye.topY * fit.scale
    val botScaled = eye.bottomY * fit.scale
    val nextTop = if (blinkAmt > 0.01f) MosenFaceEngine.lerp(topScaled, -1f, blinkAmt) else topScaled
    val nextBot = if (blinkAmt > 0.01f) MosenFaceEngine.lerp(botScaled, -1f, blinkAmt) else botScaled
    return eye.copy(
        cx = MosenFaceEngine.BOOP_EYE_GROUP_CX + (eye.cx - MosenFaceEngine.BOOP_EYE_GROUP_CX) * fit.scale + fit.dx + gazeDx,
        cy = MosenFaceEngine.BOOP_EYE_GROUP_CY + (eye.cy - MosenFaceEngine.BOOP_EYE_GROUP_CY) * fit.scale + fit.dy + gazeDy,
        w = scaledW,
        h = scaledH,
        sy = eye.sy * (1f + rmsBoost),
        topY = nextTop,
        bottomY = nextBot,
        topCurve = eye.topCurve * fit.scale,
        bottomCurve = eye.bottomCurve * fit.scale,
    )
}

private class InteractiveFacePhysics {
    var lookX = 0f
    var lookY = 0f
    private var vx = 0f
    private var vy = 0f
    private var pointerX = 0f
    private var pointerY = 0f
    var touchActive = false
    var lastDragX: Float? = null
    var sensorTiltX = 0f
    var sensorTiltY = 0f
    var petEnergy = 0f
    var blink = 0f
    private var nextBlinkSec = 2.4f

    fun setPointerNormalized(nx: Float, ny: Float) {
        pointerX = MosenFaceEngine.clamp(nx, -1f, 1f)
        pointerY = MosenFaceEngine.clamp(ny, -1f, 1f)
    }

    fun step(dt: Float, isSleepy: Boolean) {
        val targetX = if (touchActive) pointerX else sensorTiltX * 0.55f
        val targetY = if (touchActive) pointerY * 0.85f else sensorTiltY * 0.45f
        val k = 95f
        val damp = 13.5f
        vx += ((targetX - lookX) * k - vx * damp) * dt
        vy += ((targetY - lookY) * k - vy * damp) * dt
        lookX += vx * dt
        lookY += vy * dt

        petEnergy = max(0f, petEnergy - dt * 0.65f)

        nextBlinkSec -= dt
        if (nextBlinkSec <= 0f) {
            blink = 1f
            nextBlinkSec = if (isSleepy) 2.2f else 2.6f + Random.nextFloat() * 3.0f
        }
        blink = max(0f, blink - dt * 6.5f)
    }
}

private class SoftHaptics(context: Context) {
    private val vibrator: Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

    fun click() {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
            } else {
                v.vibrate(VibrationEffect.createOneShot(14L, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        }
    }

    fun tick() {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
            } else {
                v.vibrate(VibrationEffect.createOneShot(8L, 80))
            }
        }
    }
}
