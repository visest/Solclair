package com.blindassist.contracts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AssistTypesTest {
    private val stamp = Stamp(1, 0)

    @Test
    fun legacyNavigationPortsDefaultToDisconnectedTelemetry() {
        val legacy = object : NavigationPort {
            override val instructions = NavigationPort.NO_OP.instructions
            override val locationFix = NavigationPort.NO_OP.locationFix
            override suspend fun startGuidance(destination: GeoPoint) = Unit
            override fun stopGuidance() = Unit
        }
        assertEquals(NavigationTelemetry(), legacy.telemetry.value)
        assertEquals(NavigationConnectionState.DISCONNECTED, NavigationPort.NO_OP.telemetry.value.state)
        assertNull(legacy.locationFix.value)
    }

    @Test
    fun validatesLightCellBoundsAndLooksUpCoordinates() {
        val dark = LightPerceptionCell(0, 0, 0f, false, RiskLevel.LOW)
        val bright = LightPerceptionCell(4, 2, 1f, true, RiskLevel.CRITICAL)
        val grid = LightPerceptionGrid(stamp = stamp, cells = listOf(dark, bright))
        assertEquals(bright, grid.cellAt(4, 2))
        assertNull(grid.cellAt(2, 1))
        for (col in listOf(-1, 5)) assertFailsWith<IllegalArgumentException> { dark.copy(col = col) }
        for (row in listOf(-1, 3)) assertFailsWith<IllegalArgumentException> { dark.copy(row = row) }
        for (value in listOf(-0.01f, 1.01f, Float.NaN)) {
            assertFailsWith<IllegalArgumentException> { dark.copy(luminance = value) }
        }
    }

    @Test
    fun validatesRgbaBufferAndDimensions() {
        val image = CapturedImageFrame(stamp, 1, 2, ByteArray(8) { 123 })
        assertFalse(image.toString().contains("123"))
        assertFailsWith<IllegalArgumentException> { CapturedImageFrame(stamp, 1, 2, ByteArray(7)) }
        assertFailsWith<IllegalArgumentException> { CapturedImageFrame(stamp, 0, 1, byteArrayOf()) }
        assertFailsWith<IllegalArgumentException> { CapturedImageFrame(stamp, 65536, 65536, byteArrayOf()) }
    }

    @Test
    fun checksBothEndsOfHapticRanges() {
        val pulse = FeedbackEvent.HapticPulse("p", FeedbackPriority.HIGH, stamp, HapticTarget.LEFT, 0, 40, 0, "测试")
        pulse.copy(level = 255, frequencyHz = 500, durationMs = 1000)
        for (level in listOf(-1, 256)) assertFailsWith<IllegalArgumentException> { pulse.copy(level = level) }
        for (hz in listOf(39, 501)) assertFailsWith<IllegalArgumentException> { pulse.copy(frequencyHz = hz) }
        for (ms in listOf(-1, 1001)) assertFailsWith<IllegalArgumentException> { pulse.copy(durationMs = ms) }
    }

    @Test
    fun validatesSpatialBeepMidBandPitchAndTerseSignPrompts() {
        val beep = FeedbackEvent.SpatialBeep("b", FeedbackPriority.HIGH, stamp, Vec3.FORWARD, 1.9f, RiskLevel.WARN)
        assertEquals(587, beep.pitchHz)
        assertFalse(beep.doublePulse)
        val closeBeep = FeedbackEvent.SpatialBeep("b2", FeedbackPriority.CRITICAL, stamp, Vec3.FORWARD, 0.6f, RiskLevel.CRITICAL)
        assertEquals(1046, closeBeep.pitchHz)
        assertTrue(closeBeep.doublePulse)
        for (badHz in listOf(180, 1400)) assertFailsWith<IllegalArgumentException> { beep.copy(pitchHz = badHz) }

        val green = Salient2DDetection(VisualSignCategory.TRAFFIC_LIGHT_GREEN, Roi.FULL, 0.95f, stamp, 4.1f)
        val red = Salient2DDetection(VisualSignCategory.TRAFFIC_LIGHT_RED, Roi.FULL, 0.96f, stamp, 5.4f)
        assertEquals("绿灯，4米", green.formatAnnouncementZh())
        assertEquals("红灯停，5米", red.formatAnnouncementZh())
        assertEquals("半米", formatTerseDistanceZh(0.55f))
    }
}
