package com.blindassist.geometry

import com.blindassist.contracts.*
import kotlin.test.*

class SceneSurfacesTest {
    private val camera = ImageProjection(Pose.IDENTITY, .6f, .95f, .5f, .5f)
    private val line = Roi(.3f, .44f, .7f, .56f)
    private fun quad(name: String, left: Float, right: Float, z: Float): TriangleSurface =
        TriangleSurface.create(
            MeshBoxSummary(name, Vec3.ZERO, Vec3.ZERO, SemanticClass.WALL), Pose.IDENTITY,
            listOf(Vec3(left, -1f, z), Vec3(right, -1f, z), Vec3(right, 1f, z), Vec3(left, 1f, z)),
            listOf(0, 1, 2, 0, 2, 3),
        )!!

    @Test fun plateIsBoundToTheNearestWallAcrossMeshSeams() {
        val near = quad("sheet", -.65f, .26f, -2f)
        val right = quad("right", .26f, 1.5f, -2f)
        val far = quad("rear", -2f, 2f, -3f)
        val scene = SceneSurfaces(listOf(far, near, right))
        val hit = assertNotNull(SceneSurfaces.locateLine(scene, camera, line))
        assertEquals("sheet", hit.anchorId)
        assertEquals(-2f, hit.point.z, .0001f)
    }

    @Test fun angularSizeAndChosenPixelRemainStableAcrossDepth() {
        val frame = Roi(.45f, .35f, .75f, .51f)
        for (z in listOf(.55f, 1.3f, 2.5f, 2.88f, 5.7f)) {
            val sheet = assertNotNull(ReadingPlacement.panel(camera, Vec3(.1f, .2f, -z), frame, 2.55f))
            assertEquals(.6f, ImageSpace.project(camera, sheet.position)!!.u, .0001f)
            assertEquals(.43f, ImageSpace.project(camera, sheet.position)!!.v, .0001f)
            assertEquals(minOf(z, 2.55f) - .025f, -sheet.position.z, .0001f)
            assertEquals(1f / 2.55f, sheet.scale / -sheet.position.z, .0001f)
        }
        assertNull(ReadingPlacement.panel(camera, Vec3(0f, 0f, -.13f), frame, 2.55f))
    }

    @Test fun foregroundOcclusionAndHolesDoNotProduceAnAnchor() {
        val post = quad("post", -.1f, .12f, -1f)
        val wall = quad("wall", -3f, 3f, -2f)
        val left = quad("edge", -1f, .12f, -2f)
        assertNull(SceneSurfaces.locateLine(SceneSurfaces(listOf(post, wall)), camera, line))
        assertNull(SceneSurfaces.locateLine(SceneSurfaces(listOf(left)), camera, line))
        assertNull(SceneSurfaces.locateLine(SceneSurfaces(emptyList()), camera, line))
    }
}
