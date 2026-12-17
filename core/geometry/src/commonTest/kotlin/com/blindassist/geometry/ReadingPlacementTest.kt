package com.blindassist.geometry

import com.blindassist.contracts.Roi
import kotlin.test.*

class ReadingPlacementTest {
    private val safe = Roi(.15f, .05f, .85f, .94f)
    private val source = Roi(.54f, .38f, .62f, .43f)

    @Test fun startsAtTextMovesOffHazardAndHidesWhenBlocked() {
        val direct = ReadingPlacement.place(source, .20f, .12f, safe, emptyList())!!
        assertEquals(.58f, ImageSpace.center(direct).u, .001f)
        assertEquals(.405f, ImageSpace.center(direct).v, .001f)
        val hazard = Roi(.40f, .28f, .60f, .85f)
        val shifted = ReadingPlacement.place(source, .20f, .12f, safe, listOf(hazard))!!
        assertTrue(shifted.left > hazard.right || shifted.bottom < hazard.top)
        assertTrue(shifted.left >= safe.left && shifted.right <= safe.right)
        assertNull(ReadingPlacement.place(source, .20f, .12f, safe, listOf(Roi.FULL)))
        assertNull(ReadingPlacement.place(Roi(.01f, .1f, .13f, .2f), .2f, .1f, safe, emptyList()))
    }
}
