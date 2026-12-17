package com.blindassist.feature.obstacle

import com.blindassist.contracts.*
import kotlin.test.*

class DepthAssociationTest {
    @Test fun removedSpatialAnchorsDisappearOnTheFirstUpdatedSnapshot() {
        val engine = DefaultObstaclePerceptionEngine()
        val post = MeshBoxSummary("post", Vec3(0f, .75f, -1.1f), Vec3(.25f, 1.5f, .25f))
        fun observe(i: Long, boxes: List<MeshBoxSummary>): List<Hazard> {
            val stamp = Stamp(i, i * 100_000_000L)
            return engine.evaluate(SensorFrame(stamp, Pose(Vec3(0f, 1.5f, 0f)),
                meshSnapshot = MeshSnapshot(stamp, boxes), registration = FrameRegistration(camera = null)))
        }
        repeat(5) { assertTrue(observe(it.toLong(), listOf(post)).any { it.id == "post" }) }
        assertTrue(observe(5, emptyList()).none { it.id == "post" })
    }

    @Test fun aPersonHalfAMetreInFrontOfAWallNeverSharesTheWallTrack() {
        val engine = DefaultObstaclePerceptionEngine()
        var id: String? = null
        for (i in 0..4) {
            val raw = ShortArray(80 * 60) { 2450 }
            for (row in 24..59) for (x in 31 + i..48 + i) raw[row * 80 + x] = 1900
            val stamp = Stamp(i.toLong(), i * 100_000_000L)
            val frame = SensorFrame(stamp, Pose(Vec3(0f, 1.55f, 0f)),
                depthFrame = DepthFrame(stamp, 80, 60, .25f, 5f, raw))
            val hazards = engine.evaluate(frame)
            assertEquals(2, hazards.size)
            assertEquals(2, hazards.map { it.id }.toSet().size)
            val person = hazards.single { it.semantic == SemanticClass.HUMAN }
            if (id == null) id = person.id
            assertEquals(id, person.id)
            assertTrue(person.size.x < .85f)
            assertTrue(hazards.single { it.semantic != SemanticClass.HUMAN }.size.x >= 1.2f)
        }
    }
}
