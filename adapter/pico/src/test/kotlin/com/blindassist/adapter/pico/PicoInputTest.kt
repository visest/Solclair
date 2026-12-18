package com.blindassist.adapter.pico

import com.blindassist.contracts.PointingSource
import com.blindassist.contracts.Pose
import com.blindassist.contracts.Quat
import com.blindassist.contracts.Ray
import com.blindassist.contracts.Vec3
import org.junit.Assert.*
import org.junit.Test

class PicoInputTest {
    private val hand = FingerPose(
        Vec3(.13f, -.22f, -.3f), Vec3(.13f, -.22f, -.38f), Vec3(.13f, -.22f, -.42f),
        Vec3(.13f, -.22f, -.46f), Vec3(.14f, -.22f, -.39f), Vec3(.15f, -.22f, -.38f),
    )
    private val ray = Ray(hand.tip, Vec3.FORWARD)
    private val trigger = AimInput(ray, true, PointingSource.CONTROLLER, primary = true)

    @Test fun thumbstickRequiresAUniqueFreshClickAndNeverUsesOrdinaryScrolling() {
        val stick = ThumbstickSpeechRate()
        fun move(y: Float, click: Boolean, right: Boolean = false, x: Float = 0f, busy: Boolean = false) =
            stick.update(click && !right, x, y, click && right, x, y, busy)
        assertNull(move(.91f, true)) // already held at connection
        assertNull(move(.91f, false))
        assertEquals(1, move(.91f, true))
        assertNull(move(-.94f, true))
        assertNull(move(0f, false))
        assertEquals(-1, move(-.82f, true, right = true))
        move(0f, false)
        assertEquals(0, move(0f, true))
        move(0f, false)
        assertNull(move(.85f, true, x = .75f))
        move(0f, false)
        assertNull(move(.95f, true, busy = true))
        move(0f, false)
        assertNull(stick.update(true, 0f, 1f, true, 0f, -1f, false))
        move(0f, false)
        stick.reset()
        assertNull(move(0f, true))
    }

    @Test fun thumbstickMenuStepperArmsOnNeutralAndStepsOncePerHorizontalPush() {
        val stepper = ThumbstickMenuStepper()
        assertNull(stepper.update(0.88f, 0f, 0f, 0f)) // held while opening -> ignored
        assertNull(stepper.update(0f, 0f, 0f, 0f)) // neutral arms stepper
        assertEquals(1, stepper.update(0.82f, 0.1f, 0f, 0f))
        assertNull(stepper.update(0.92f, 0.1f, 0f, 0f)) // held -> no repeat
        assertNull(stepper.update(0.1f, 0f, 0f, 0f)) // release re-arms
        assertEquals(-1, stepper.update(0f, 0f, -0.75f, -0.2f))
        assertNull(stepper.update(0f, 0f, 0f, 0f))
        assertNull(stepper.update(-0.8f, 0f, 0.8f, 0f)) // opposing sticks ignored
    }

    @Test fun thumbstickMenuStepper2DStepsVerticalValuesWithoutDiagonalCrossTalk() {
        val stepper = ThumbstickMenuStepper()
        assertNull(stepper.update2D(0f, 0.85f, 0f, 0f)) // held at menu open -> ignored
        assertNull(stepper.update2D(0f, 0f, 0f, 0f)) // neutral arms stepper
        assertEquals(
            ThumbstickMenuStepper.Step(ThumbstickMenuStepper.Axis.VERTICAL, 1),
            stepper.update2D(0.1f, 0.78f, 0f, 0f),
        )
        assertNull(stepper.update2D(0.1f, 0.88f, 0f, 0f)) // held -> no repeat
        assertNull(stepper.update2D(0f, 0.05f, 0f, 0f)) // re-arms
        assertEquals(
            ThumbstickMenuStepper.Step(ThumbstickMenuStepper.Axis.VERTICAL, -1),
            stepper.update2D(0f, 0f, -0.15f, -0.80f),
        )
        assertNull(stepper.update2D(0f, 0f, 0f, 0f))
        // Diagonal 45-degree push (> 0.52 cross-axis drift) is rejected to prevent cross-talk
        assertNull(stepper.update2D(0.75f, 0.75f, 0f, 0f))
    }

    @Test fun identifiersKeepLettersLeadingZerosAndDecimalPointInSpeech() {
        assertEquals("右侧，B 二 零 七", spokenIdentifier("右侧，B207"))
        assertEquals("A 横杠 零 零 七 点 五 零", spokenIdentifier("A-007.50"))
        assertEquals("负 零 点 二", spokenIdentifier("-0.2"))
        assertEquals("左侧，零 零 一", spokenIdentifier("左侧，００１"))
        assertEquals("前方2米", spokenIdentifier("前方2米"))
        assertEquals("阅览室", spokenIdentifier("阅览室"))
    }

    @Test fun requireOneExtendedIndexAndRejectOpenPalmOrBentFinger() {
        assertEquals(ray, hand.extendedIndex())
        assertNull(hand.copy(middleTip = hand.tip).extendedIndex())
        assertNull(hand.copy(knuckle = Vec3(.22f, -.22f, -.41f)).extendedIndex())
        assertNull(hand.copy(tip = hand.base).extendedIndex())
    }

    @Test fun pinchKeepsTheSameHandBearingOnlyWithHysteresisAndExpiry() {
        val policy = PicoAimPolicy()
        policy.hand(true, hand, null, 0f, 0)
        assertNull(policy.hand(false, null, null, .99f, 1))
        assertNull(policy.hand(true, null, null, .65f, 2))
        val pinch = policy.hand(true, null, ray.copy(origin = Vec3.ZERO), .92f, 3)
        assertEquals(ray, pinch?.ray)
        assertTrue(policy.hand(true, null, null, .57f, 4)?.pinch == true)
        assertNull(policy.hand(true, null, null, .55f, 300_000_000L))
        policy.reset()
        assertNull(policy.hand(true, null, null, .95f, 300_000_001L))
    }

    @Test fun oneSourceOwnsTheIntentionalActionAndItsRay() {
        val policy = PicoAimPolicy()
        val left = AimInput(ray.copy(origin = Vec3(-.15f, -.20f, -.48f)), false, PointingSource.BARE_HAND)
        val controller = trigger.copy(primary = false)
        assertEquals(left, policy.choose(Pose.IDENTITY, 0, listOf(controller, left)))
        assertEquals(trigger, policy.choose(Pose.IDENTITY, 1, listOf(trigger, left.copy(pinch = true))))
        assertEquals(controller.copy(secondary = true),
            policy.choose(Pose.IDENTITY, 2, listOf(controller.copy(secondary = true), left)))
    }

    @Test fun relaxedWristBehindOrBelowDoesNotIssueACommand() {
        val policy = PicoAimPolicy()
        val passive = trigger.copy(primary = false)
        val dropped = passive.copy(ray = ray.copy(origin = Vec3(.20f, -.93f, -.10f)))
        val behind = passive.copy(ray = ray.copy(origin = Vec3(.20f, -.3f, .10f)))
        assertNull(policy.choose(Pose.IDENTITY, 1, listOf(dropped, behind)))
        assertNull(policy.choose(Pose.IDENTITY, 2, listOf(trigger.copy(ray = ray.copy(direction = Vec3(0f, 0f, 1f))))))
    }

    @Test fun poseHistoryCannotCrossRecenterOrClockGap() {
        val history = PoseHistory()
        assertFalse(history.add(20_000_000, Pose.IDENTITY))
        assertNull(history.at(170_000_000))
        val next = Pose(Vec3(2f, 0f, 0f))
        assertTrue(history.add(140_000_000, next))
        assertNull(history.at(20_000_000))
        assertEquals(next, history.at(148_000_000))
        assertTrue(history.add(640_000_000, next))
        assertNull(history.at(140_000_000))
        assertFalse(history.add(600_000_000, Pose.IDENTITY))
        assertEquals(next, history.at(600_000_000))
        history.clear()
        assertNull(history.at(640_000_000))
    }

    @Test fun repeatedVstCaptureIsNotAnIndependentOcrConfirmation() {
        val gate = VstExposureGate()
        assertFalse(gate.accept(0, 0))
        assertTrue(gate.accept(1, 55))
        assertFalse(gate.accept(1, 55))
        assertTrue(gate.accept(1, 56))
        assertFalse(gate.accept(1, 55))
        assertTrue(gate.accept(2, 55))
    }

    @Test fun stableReadbackNeedsContinuousPoseEvenIfAQuickTurnReturnsToTheSamePlace() {
        fun history(motion: Boolean) = PoseHistory().apply {
            for (i in 0L..14L) add(i * 10_000_000L,
                if (i == 12L && motion) Pose(Vec3(.06f, 0f, 0f)) else Pose.IDENTITY)
        }
        val stationary = history(false)
        assertEquals(Pose.IDENTITY, VstExposureGate.stablePose(stationary, 100_000_000L, 140_000_000L))
        assertNull(VstExposureGate.stablePose(history(true), 100_000_000L, 140_000_000L))
        assertNull(VstExposureGate.stablePose(stationary, 100_000_000L, 200_000_000L))
        assertNull(VstExposureGate.stablePose(stationary, 100_000_000L, 340_000_000L))
        stationary.clear()
        assertNull(VstExposureGate.stablePose(stationary, 100_000_000L, 140_000_000L))
    }

    @Test fun walkingSignGateAllowsSteadyForwardWalkingButRejectsSharpTurnOrMissingSamples() {
        val walking = PoseHistory().apply {
            for (i in 0L..14L) add(i * 10_000_000L, Pose(Vec3(0f, 0f, -i * 0.01f)))
        }
        assertNull(VstExposureGate.stablePose(walking, 100_000_000L, 140_000_000L))
        assertEquals(Pose(Vec3(0f, 0f, -10L * 0.01f)), VstExposureGate.walkingSignPose(walking, 100_000_000L, 140_000_000L))
        assertNull(VstExposureGate.walkingSignPose(walking, 100_000_000L, 200_000_000L))

        val whipTurn = PoseHistory().apply {
            for (i in 0L..14L) {
                val pose = if (i == 12L) {
                    Pose(Vec3(0f, 0f, -i * 0.01f), Quat(0f, 0.2588f, 0f, 0.9659f))
                } else {
                    Pose(Vec3(0f, 0f, -i * 0.01f))
                }
                add(i * 10_000_000L, pose)
            }
        }
        assertNull(VstExposureGate.walkingSignPose(whipTurn, 100_000_000L, 140_000_000L))

        val gapped = PoseHistory().apply {
            for (i in listOf(0L, 1L, 2L, 10L, 11L, 12L, 13L, 14L)) {
                add(i * 10_000_000L, Pose(Vec3(0f, 0f, -i * 0.01f)))
            }
        }
        assertNull(VstExposureGate.walkingSignPose(gapped, 100_000_000L, 140_000_000L))

        walking.clear()
        assertNull(VstExposureGate.walkingSignPose(walking, 100_000_000L, 140_000_000L))
    }

    @Test fun vstRejectsBadCalibrationAndEmptyServiceFrames() {
        val matrix = floatArrayOf(624f, 0f, 500f, 0f, 640f, 512f, 0f, 0f, 1f)
        val view = VstExposureGate.projection(Pose.IDENTITY, 1024, matrix)!!
        assertTrue(view.approximate)
        assertEquals(624f/1024, view.fx, 1e-6f)
        assertEquals(.5f, view.cy, 1e-6f)
        assertNull(VstExposureGate.projection(Pose.IDENTITY, 1024, matrix.copyOf().also { it[2] = Float.NaN }))
        assertNull(VstExposureGate.projection(Pose.IDENTITY, 1024, FloatArray(9)))
        assertNull(VstExposureGate.projection(Pose.IDENTITY, 1024, matrix.copyOf(8)))
        val pixels = ByteArray(64*64*4) { if (it % 4 == 3) -1 else 0 }
        assertFalse(VstExposureGate.hasImage(pixels, 64))
        pixels[0] = 54
        assertTrue(VstExposureGate.hasImage(pixels, 64))
        assertFalse(VstExposureGate.hasImage(pixels, 512))
    }

    @Test fun principalPointAndFocalLengthsFollowTheYuvRotationAndCenterCrop() {
        val c = CameraRegistration(4000f, 3000f, 2300f, 2460f, 2150f, 1660f)
        val upright = c.projection(Pose.IDENTITY, 1280, 720, 0)!!
        val quarter = c.projection(Pose.IDENTITY, 1280, 720, 90)!!
        val half = c.projection(Pose.IDENTITY, 1280, 720, 180)!!
        val inverse = c.projection(Pose.IDENTITY, 1280, 720, 270)!!
        assertTrue(upright.approximate)
        assertEquals(.5f + 160f / 2250f, upright.cy, .00001f)
        assertEquals(.5375f, upright.cx, .00001f)
        assertEquals(upright.fx, quarter.fy, .00001f)
        assertEquals(upright.fy, quarter.fx, .00001f)
        assertEquals(1f - upright.cy, quarter.cx, .00001f)
        assertEquals(upright.cx, quarter.cy, .00001f)
        assertEquals(1f - upright.cx, half.cx, .00001f)
        assertEquals(1f - upright.cx, inverse.cy, .00001f)
        assertNull(c.projection(Pose.IDENTITY, 1280, 720, 45))
        assertNull(c.copy(fx = Float.NaN).projection(Pose.IDENTITY, 1280, 720, 90))
    }
}
