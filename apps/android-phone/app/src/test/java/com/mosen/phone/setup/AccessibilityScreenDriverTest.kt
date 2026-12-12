package com.mosen.phone.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityScreenDriverTest {
    @Test
    fun scalesHighResPhoneTo720LogicalSpaceAndMapsBackAccurately() {
        // OnePlus 15T physical resolution: 1216 x 2640
        val space = AccessibilityScreenDriver.computeCoordSpace(
            realWidth = 1216,
            realHeight = 2640,
            densityDpi = 480,
            maxCoordWidth = 720,
        )
        assertEquals(720, space.coordWidth)
        assertEquals(1563, space.coordHeight)

        // Round-trip center coordinate stays within 2 physical pixels
        val centerLogicalX = space.toLogicalX(608)
        val centerLogicalY = space.toLogicalY(1320)
        assertEquals(360, centerLogicalX)
        assertEquals(782, centerLogicalY)

        val physX = space.toPhysicalX(centerLogicalX.toFloat())
        val physY = space.toPhysicalY(centerLogicalY.toFloat())
        assertTrue(kotlin.math.abs(physX - 608f) < 2.5f)
        assertTrue(kotlin.math.abs(physY - 1320f) < 2.5f)

        // Out-of-bounds tap coordinates clamp safely inside physical screen
        assertEquals(1f, space.toPhysicalX(-50f))
        assertEquals(1214f, space.toPhysicalX(9999f))
        assertEquals(1f, space.toPhysicalY(-10f))
        assertEquals(2638f, space.toPhysicalY(9999f))
    }

    @Test
    fun preservesNativeResolutionOnCompactSquarePhone() {
        // Dedicated small square Android phone (e.g. 640 x 640)
        val space = AccessibilityScreenDriver.computeCoordSpace(
            realWidth = 640,
            realHeight = 640,
            densityDpi = 320,
            maxCoordWidth = 720,
        )
        assertEquals(640, space.coordWidth)
        assertEquals(640, space.coordHeight)
        assertEquals(320, space.toLogicalX(320))
        assertEquals(320f, space.toPhysicalY(320f))
    }

    @Test
    fun readinessCountsAccessibilityAsPhoneControlReadyWithoutWirelessDebugging() {
        val snap = OnboardingSnapshot(
            accountPaired = true,
            wifiConnected = false,
            accessibilityEnabled = true,
            helperConnected = false,
            helperPreviouslyPaired = false,
            isDefaultDialer = true,
            isDefaultLauncher = true,
        )
        val (done, total) = OnboardingStateMachine.readinessScore(snap)
        assertEquals(4, done)
        assertEquals(4, total)
    }
}
