package com.blindassist.contracts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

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
}
