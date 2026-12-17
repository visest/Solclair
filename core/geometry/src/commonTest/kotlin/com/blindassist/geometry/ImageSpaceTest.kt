package com.blindassist.geometry

import com.blindassist.contracts.*
import kotlin.test.*

class ImageSpaceTest {
    private val camera = ImageProjection(Pose.IDENTITY, .5f, .8f, .48f, .51f)

    @Test fun shoulderPanelSamplesTheSameSensorPixelsAsTheParentView() {
        val view = ImageProjection(Pose(Vec3(.023f, 0f, .005f), Quat(0f, .02f, 0f, .9998f)), 1.2f, 1.9f, .5f, .5f)
        val center = NormalizedPoint(.71f, .38f)
        val panel = ImageSpace.panelView(view, center, .3f, .25f)
        val warp = assertNotNull(ImageSpace.planeToImage(panel, camera, 1.5f))
        for (u in listOf(0f, .5f, .84f, 1f)) for (v in listOf(0f, .33f, .5f, 1f)) {
            val screen = NormalizedPoint(center.u + .3f * (u - .5f), center.v + .25f * (v - .5f))
            val expected = assertNotNull(ImageSpace.project(camera, ImageSpace.pointOnPlane(view, screen, 1.5f)))
            val h = SpatialMath.add(warp.corner,
                SpatialMath.add(SpatialMath.scale(warp.across, u), SpatialMath.scale(warp.down, v)))
            assertEquals(expected.u, h.x / h.z, .00001f)
            assertEquals(expected.v, h.y / h.z, .00001f)
        }
        assertNull(ImageSpace.planeToImage(view, camera, Float.NaN))
        assertNull(ImageSpace.planeToImage(view, camera.copy(pose = Pose(Vec3(.3f, 0f, 0f))), 1f))
    }

    @Test fun widthPinsMoveWithTheHeadAndAreNotClampedToTheEdge() {
        val here = camera.copy(cx = .5f, cy = .5f)
        val point = Vec3(.4f, 0f, -2f)
        val first = assertNotNull(ImageSpace.visiblePin(here, point, 1f, 1f))
        assertEquals(.6f, first.u, .0001f)
        val moved = here.copy(pose = Pose(Vec3(.4f, 0f, 0f)))
        assertEquals(.5f, assertNotNull(ImageSpace.visiblePin(moved, point, 1f, 1f)).u, .0001f)
        assertNull(ImageSpace.visiblePin(here, Vec3(0f, 1f, -2f), 4f / 3, 16f / 9))
        assertNull(ImageSpace.visiblePin(here, Vec3(0f, 0f, 1f), 1f, 1f))
    }

    @Test fun offAxisProjectionAndTranslatedRotatedPoseInvert() {
        val point = Vec3(1f, .25f, -2f)
        val pixel = assertNotNull(ImageSpace.project(camera, point))
        assertEquals(.73f, pixel.u, .001f)
        assertEquals(.41f, pixel.v, .001f)
        assertNull(ImageSpace.project(camera, Vec3(0f, 0f, 1f)))
        val rotated = camera.copy(pose = Pose(Vec3(.8f, 1.7f, -.1f), Quat(0f, .70710677f, 0f, .70710677f)))
        val world = ImageSpace.pointOnPlane(rotated, pixel, 2f)
        assertEquals(-1.2f, world.x, .001f)
        assertEquals(pixel.u, ImageSpace.project(rotated, world)!!.u, .001f)
        assertEquals(pixel.v, ImageSpace.project(rotated, world)!!.v, .001f)
        assertEquals(1f, SpatialMath.length(ImageSpace.ray(rotated, pixel).direction), .001f)
    }

    @Test fun meshApertureIsNotAnObjectAndVerticesCarryTheAnchorTransform() {
        val box = MeshBoxSummary("panel", Vec3.ZERO, Vec3(1f, 1f, .1f))
        val vertices = listOf(Vec3(0f, 0f, 0f), Vec3(1f, 0f, 0f), Vec3(0f, 1f, 0f))
        val pose = Pose(Vec3(1f, 1f, -2f), Quat(0f, 0f, .70710677f, .70710677f))
        val surface = assertNotNull(TriangleSurface.create(box, pose, vertices, listOf(0, 1, 2)))
        assertEquals(.5f, surface.bounds.center.x, .001f)
        val miss = Ray(Vec3(.2f, 1.8f, 0f), Vec3.FORWARD)
        assertNotNull(SpatialMath.rayAabbIntersect(miss, surface.bounds))
        assertNull(surface.nearestDistance(miss, 6f))
        val hit = Ray(Vec3(.8f, 1.2f, 0f), Vec3.FORWARD)
        assertEquals(2f, surface.nearestDistance(hit, 6f)!!, .001f)
        assertNull(surface.nearestDistance(hit, 1f))
        assertNull(TriangleSurface.create(box, pose, vertices, listOf(0, 1, 5)))
    }

    @Test fun nestedOcrCropUsesRoundedSourcePixelBounds() {
        val f = CapturedImageFrame(Stamp(1, 1), 100, 50, ByteArray(20000))
        val actual = VisualFrameProcessor.sampledRoi(f, Roi(.601f, .205f, .899f, .791f))
        assertEquals(Roi(.60f, .20f, .90f, .80f), actual)
        val line = ImageSpace.fromCrop(actual, Roi(.1f, .25f, .6f, .75f))
        assertEquals(.63f, line.left, .0001f)
        assertEquals(.65f, line.bottom, .0001f)
    }
}
