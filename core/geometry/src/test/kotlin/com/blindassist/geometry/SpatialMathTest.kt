package com.blindassist.geometry

import com.blindassist.contracts.MeshBoxSummary
import com.blindassist.contracts.Ray
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpatialMathTest {

    @Test
    fun azimuthFollowsRightHandedStageConvention() {
        val origin = Vec3(0f, 1.6f, 0f)
        val forward = Vec3(0f, 0f, -1f)

        assertEquals(0f, SpatialMath.horizontalAzimuthDeg(forward, origin, Vec3(0f, 1f, -2f)), 0.1f)
        assertEquals(45f, SpatialMath.horizontalAzimuthDeg(forward, origin, Vec3(2f, 1f, -2f)), 0.1f)
        assertEquals(-45f, SpatialMath.horizontalAzimuthDeg(forward, origin, Vec3(-2f, 1f, -2f)), 0.1f)
        assertEquals("正前方", SpatialMath.describeDirectionZh(0f))
        assertEquals("右前方", SpatialMath.describeDirectionZh(35f))
        assertEquals("左前方", SpatialMath.describeDirectionZh(-35f))
    }

    @Test
    fun rayAabbHitsFrontBoxAndMissesSideBox() {
        val ray = Ray(origin = Vec3(0f, 1.2f, 0f), direction = Vec3(0f, 0f, -1f))
        val frontBox = MeshBoxSummary(
            id = "chair",
            center = Vec3(0f, 1.0f, -2.0f),
            size = Vec3(0.6f, 0.9f, 0.6f),
            semantic = SemanticClass.CHAIR,
        )
        val sideBox = MeshBoxSummary(
            id = "far_right",
            center = Vec3(3.0f, 1.0f, -2.0f),
            size = Vec3(0.5f, 0.5f, 0.5f),
            semantic = SemanticClass.TABLE,
        )

        val hit = SpatialMath.rayAabbIntersect(ray, frontBox)
        assertNotNull(hit)
        assertEquals(1.7f, hit!!, 0.05f)
        assertNull(SpatialMath.rayAabbIntersect(ray, sideBox))
    }

    @Test
    fun ttcEstimatesClosingTimeAccurately() {
        val ttc = SpatialMath.estimateTtcSec(
            userPos = Vec3(0f, 1.6f, 0f),
            velocity = Vec3(0f, 0f, -1.4f),
            obstaclePos = Vec3(0f, 1.0f, -2.0f),
            clearanceDistanceM = 1.4f,
        )
        assertNotNull(ttc)
        assertEquals(1.0f, ttc!!, 0.01f)
        assertTrue(
            SpatialMath.bodyClearanceDistanceM(
                Vec3(0f, 1.6f, 0f),
                MeshBoxSummary("b", Vec3(0f, 0.8f, -1.5f), Vec3(0.4f, 1.0f, 0.4f)),
            ) < 1.1f,
        )
    }
}
