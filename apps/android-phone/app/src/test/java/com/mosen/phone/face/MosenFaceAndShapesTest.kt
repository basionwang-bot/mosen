package com.mosen.phone.face

import androidx.compose.ui.graphics.Color
import com.mosen.phone.voice.MosenRealtimeDictation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MosenFaceAndShapesTest {
    @Test
    fun resolvesBoopShapesColorsAndMobileDarkBlackAdaptation() {
        val cat = BotAvatarShapes.resolveBotLook("#F28A2E::shape_2009", botId = "b1", darkSurface = true)
        assertEquals(BotBodyShape.CAT, cat.shape)
        assertEquals("#F28A2E", cat.bodyHex)
        assertEquals(Color.White, cat.eyeColor)

        val withdrawnSharp = BotAvatarShapes.resolveBotLook("#22A6A1::shape_2008", botId = "b2")
        assertEquals(BotBodyShape.CIRCLE, withdrawnSharp.shape)

        // Official black (#1C1C1E) lifts to #E8E8ED with dark ink eyes on dark surfaces, matching mobile 1:1
        val darkBlack = BotAvatarShapes.resolveBotLook("#1C1C1E::shape_2001", botId = "b3", darkSurface = true)
        assertEquals("#E8E8ED", darkBlack.bodyHex)
        assertEquals(BotAvatarShapes.InkBlack, darkBlack.eyeColor)

        val lightBlack = BotAvatarShapes.resolveBotLook("#1C1C1E::shape_2001", botId = "b3", darkSurface = false)
        assertEquals("#1C1C1E", lightBlack.bodyHex)
        assertEquals(Color.White, lightBlack.eyeColor)

        // Legacy neon hexes harmonize onto softer mobile look palette
        assertEquals("#F28A2E", BotAvatarShapes.resolveDisplayColorHex("#FF781C", darkSurface = true))

        val mainMosen = BotAvatarShapes.resolveBotLook("#0D6EFD", botId = "main", isMain = true)
        assertEquals(BotBodyShape.MOSEN_HERO, mainMosen.shape)
        assertTrue(mainMosen.isMosenMascot)

        // Built-in main Mosen still wears signature Mosen face even if color encodes ::shape_
        val mainMosenWithShape = BotAvatarShapes.resolveBotLook("#2F6BD8::shape_2001", botId = "main", isMain = true)
        assertEquals(BotBodyShape.MOSEN_HERO, mainMosenWithShape.shape)
        assertEquals("#0D6EFD", mainMosenWithShape.bodyHex)
        assertTrue(mainMosenWithShape.isMosenMascot)
    }

    @Test
    fun samplesBoopTallCapsuleEyesAndMosenHorizontalEyes() {
        val mosenRest = MosenFaceEngine.sampleFace(FaceMode.IDLE, elapsedMs = 0L, liveIdle = false)
        assertTrue("Built-in Mosen eyes are wider than tall", mosenRest.left.w > mosenRest.left.h)

        val boopRest = MosenFaceEngine.sampleBoopFace(FaceMode.IDLE, elapsedMs = 0L, liveIdle = false)
        assertTrue("Partner BoopFace eyes are tall vertical capsules", boopRest.left.h > boopRest.left.w)
        assertEquals(1f, boopRest.left.pill)
        assertEquals(-5.0f, boopRest.left.angle)
        assertEquals(-3.0f, boopRest.right.angle)

        assertEquals(
            "wss://app.example.com/api/voice/stream",
            MosenRealtimeDictation.toVoiceStreamWsUrl("https://app.example.com/"),
        )
    }

    @Test
    fun cyclesThreeThemesAndFourGridModes() {
        assertEquals(FaceSurfaceTheme.OBSIDIAN, FaceSurfaceTheme.COBALT.next())
        assertEquals(FaceSurfaceTheme.CERAMIC, FaceSurfaceTheme.OBSIDIAN.next())
        assertEquals(FaceSurfaceTheme.COBALT, FaceSurfaceTheme.CERAMIC.next())
        assertEquals(FaceSurfaceTheme.CERAMIC, FaceSurfaceTheme.fromId("ceramic"))
        assertEquals(LauncherGridMode.GRID_2X2, LauncherGridMode.fromId("grid_2x2"))
        assertEquals(LauncherGridMode.GRID_3X3, LauncherGridMode.fromId("grid_3x3"))
        assertEquals(LauncherGridMode.AUTO, LauncherGridMode.fromId("unknown"))
    }

    @Test
    fun samplesAllModesThinkingVignettesAndFivePokesCleanly() {
        for (mode in FaceMode.entries) {
            val frame = MosenFaceEngine.sampleFace(mode, elapsedMs = 950L, thinkingScene = ThinkingScene.READING)
            assertTrue("Eye width positive for $mode", frame.left.w > 0f && frame.right.w > 0f)
            assertTrue("Eye height positive for $mode", frame.left.h > 0f && frame.right.h > 0f)
        }

        val reading = MosenFaceEngine.sampleFace(FaceMode.THINKING, elapsedMs = 1200L, thinkingScene = ThinkingScene.READING)
        assertTrue(reading.props is FaceProp.Book)

        val magnify = MosenFaceEngine.sampleFace(FaceMode.THINKING, elapsedMs = 1500L, thinkingScene = ThinkingScene.MAGNIFY)
        assertTrue(magnify.props is FaceProp.Loupe)

        val compare = MosenFaceEngine.sampleFace(FaceMode.THINKING, elapsedMs = 2650L, thinkingScene = ThinkingScene.COMPARE)
        assertTrue(compare.props is FaceProp.Spark)

        val rest = MosenFaceEngine.restFrame()
        for (poke in FacePoke.entries) {
            val (mid, midDone) = MosenFaceEngine.applyPoke(rest, poke, poke.durationMs / 2)
            assertFalse("Poke $poke should still be active midway", midDone)
            assertNotNull(mid)
            val (_, endDone) = MosenFaceEngine.applyPoke(rest, poke, poke.durationMs + 10L)
            assertTrue("Poke $poke should finish after duration", endDone)
        }
    }

    @Test
    fun mapsStatusToExpressiveFaceMode() {
        assertEquals(FaceMode.TOOL, MosenFaceEngine.mapBotStatusToMode("idle", virtualDisplayActive = true))
        assertEquals(FaceMode.RINGING, MosenFaceEngine.mapBotStatusToMode("idle", callPhase = "ringing"))
        assertEquals(FaceMode.SPEAKING, MosenFaceEngine.mapBotStatusToMode("idle", callPhase = "speaking"))
        assertEquals(FaceMode.APPROVAL, MosenFaceEngine.mapBotStatusToMode("waiting_approval"))
        assertEquals(FaceMode.THINKING, MosenFaceEngine.mapBotStatusToMode("running"))
        assertEquals(FaceMode.SLEEPY, MosenFaceEngine.mapBotStatusToMode("idle", isNightSleepy = true))
    }
}
