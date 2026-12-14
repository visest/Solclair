package com.blindassist.feature.input

import com.blindassist.contracts.MeshSnapshot
import com.blindassist.contracts.Pose
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.TrackingHealth
import com.blindassist.contracts.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultSensorInputNormalizerTest {

    @Test
    fun estimatesForwardVelocityAndResetsOnEpochChange() {
        val normalizer = DefaultSensorInputNormalizer()

        val f1 = normalizer.normalize(
            SensorFrame(
                stamp = Stamp(1L, 1_000_000_000L, worldEpoch = 1L),
                headPose = Pose(Vec3(0f, 1.6f, 0f)),
            ),
        )
        assertEquals(0f, f1.velocityHint!!.z, 0.001f)

        val f2 = normalizer.normalize(
            SensorFrame(
                stamp = Stamp(2L, 1_500_000_000L, worldEpoch = 1L),
                headPose = Pose(Vec3(0f, 1.6f, -0.5f)),
            ),
        )
        assertTrue("Expected negative Z velocity", f2.velocityHint!!.z < -0.2f)

        val f3 = normalizer.normalize(
            SensorFrame(
                stamp = Stamp(3L, 2_000_000_000L, worldEpoch = 2L),
                headPose = Pose(Vec3(0f, 1.6f, -1.0f)),
            ),
        )
        assertEquals(0f, f3.velocityHint!!.z, 0.001f)
    }

    @Test
    fun downgradesHealthWhenMeshSnapshotIsStale() {
        val normalizer = DefaultSensorInputNormalizer(maxMeshAgeNs = 1_000_000_000L)
        val frame = normalizer.normalize(
            SensorFrame(
                stamp = Stamp(1L, 5_000_000_000L),
                headPose = Pose.IDENTITY,
                meshSnapshot = MeshSnapshot(Stamp(0L, 1_000_000_000L), emptyList()),
                health = TrackingHealth.TRACKING,
            ),
        )
        assertEquals(TrackingHealth.LIMITED, frame.health)
    }
}
