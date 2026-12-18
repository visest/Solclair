package com.blindassist.orchestrator

import com.blindassist.contracts.*
import kotlin.test.*

class SignMemoryTest {
    private val red = VisualSignCategory.TRAFFIC_LIGHT_RED
    private val green = VisualSignCategory.TRAFFIC_LIGHT_GREEN

    private fun light(category: VisualSignCategory, x: Float, y: Float, ms: Long) =
        Salient2DDetection(category, Roi(x, y, x + .04f, y + .04f), .91f, Stamp(ms, ms * 1_000_000L, 2))

    @Test fun exitsRequireTwoDistinctExposuresAtTheSamePlace() {
        val memory = SignMemory()
        fun see(x: Float, time: Long) = memory.accept(
            listOf(light(VisualSignCategory.SIGN_EMERGENCY_EXIT, x, .2f, time)), time * 1_000_000L, true,
        )
        assertTrue(see(.1f, 0).isEmpty())
        assertTrue(see(.1f, 0).isEmpty())
        assertTrue(see(.8f, 400).isEmpty())
        assertEquals(1, see(.8f, 810).size)
        memory.clear()
        assertTrue(see(.8f, 1230).isEmpty())
    }

    @Test fun oppositeSignalsAreNotAveragedOrErasedByOnePhaseChange() {
        val memory = SignMemory()
        val left = light(red, .15f, .13f, 0)
        val right = light(red, .72f, .11f, 0)
        assertEquals(2, memory.accept(listOf(left, right), 0L, true).size)
        val now = 400_000_000L
        val leftGreen = light(green, .15f, .24f, 400)
        val lamps = memory.accept(listOf(leftGreen), now, true)
        assertEquals(setOf(leftGreen, right), lamps.toSet())
        // The red lamp survives a missed scan, then expires; the newer green lamp outlives it.
        assertEquals(setOf(leftGreen, right), memory.current(800_000_000L, true).toSet())
        assertEquals(listOf(leftGreen), memory.current(1_200_000_000L, true))
        assertTrue(memory.current(1_600_000_000L, true).isEmpty())
    }

    @Test fun aLiveSignSurvivesTwoMissedScansOnRegisteredHardware() {
        val memory = SignMemory()
        memory.accept(listOf(light(red, .5f, .2f, 0)), 0L, true)
        for (ms in listOf(350L, 700L, 1_050L)) {
            assertEquals(1, memory.current(ms * 1_000_000L, true).size, "at ${ms}ms")
        }
        assertTrue(memory.current(1_200_000_000L, true).isEmpty())
    }

    @Test fun noRangeIsCarriedOverWhenANewObservationHasNoDepth() {
        val memory = SignMemory()
        val first = light(red, .15f, .13f, 0).copy(estimatedDistanceM = 3f)
        memory.accept(listOf(first), 0L, true)
        val new = memory.accept(listOf(light(red, .16f, .14f, 350)), 350_000_000L, true)
        assertNull(new.single().estimatedDistanceM)
        memory.clear()
        assertTrue(memory.current(351_000_000L, true).isEmpty())
    }
}
