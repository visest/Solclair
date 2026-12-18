package com.blindassist.orchestrator

import com.blindassist.contracts.AssistantHands
import com.blindassist.contracts.DimmingGlarePreset
import com.blindassist.contracts.HandMenuAction
import com.blindassist.contracts.HandMenuActionKind
import com.blindassist.contracts.ObstacleSensitivityTier
import com.blindassist.contracts.Vec3
import com.blindassist.contracts.VoiceTriggerSource
import com.blindassist.orchestrator.EyesFreeHandGestureTracker.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class EyesFreeHandGestureTrackerTest {

    @Test
    fun singleHandPinchTriggersVoiceWhenMenuClosed() {
        val tracker = EyesFreeHandGestureTracker()
        fun sample(ms: Long, left: Float?, right: Float? = 0.1f, menuOpen: Boolean = false) =
            tracker.sample(AssistantHands(left, right), ms * 1_000_000L, menuOpen = menuOpen)

        assertNull(sample(0, 0.95f)) // ignored when already closed on first observation
        assertNull(sample(30, 0.15f)) // arms left & right
        assertEquals(Outcome.BeginSpeechSnapshot, sample(80, 0.85f))
        assertEquals(Outcome.Speak, sample(190, 0.20f))
        assertFalse(tracker.speechPending)

        // Long hold >= 900 ms (sampled at realistic 100 ms sensor intervals) triggers OS assistant handoff after cooldown
        for (t in 300L..800L step 100L) assertNull(sample(t, 0.10f))
        assertEquals(Outcome.BeginSpeechSnapshot, sample(840, 0.10f, 0.90f))
        for (t in 940L..1640L step 100L) assertNull(sample(t, 0.10f, 0.90f))
        assertEquals(Outcome.HandoffAssistant, sample(1760, 0.10f, 0.90f))
    }

    @Test
    fun simultaneousAndSkewedTwoHandPinchOpensMenuWithoutTriggeringSpeech() {
        val tracker = EyesFreeHandGestureTracker()
        fun sample(
            ms: Long,
            left: Float?,
            right: Float?,
            lPos: Vec3? = Vec3(-0.15f, -0.15f, -0.45f),
            rPos: Vec3? = Vec3(0.15f, -0.15f, -0.45f),
            menuOpen: Boolean = false,
            allowSummon: Boolean = true,
        ) = tracker.sample(
            hands = AssistantHands(left, right, lPos, rPos),
            nowNs = ms * 1_000_000L,
            menuOpen = menuOpen,
            allowMenuSummon = allowSummon,
        )

        // Walking fast blocks menu summon, while stationary allows it
        assertNull(sample(0, 0.1f, 0.1f))
        assertNull(sample(50, 0.9f, 0.9f, allowSummon = false))
        assertNull(sample(100, 0.1f, 0.1f))

        // Skewed human two-hand pinch: left closes at 140 ms, right joins 90 ms later at 230 ms
        assertEquals(Outcome.BeginSpeechSnapshot, sample(140, 0.88f, 0.15f))
        assertEquals(
            Outcome.Menu(HandMenuAction(HandMenuActionKind.TOGGLE), cancelPendingSpeech = true),
            sample(230, 0.90f, 0.86f),
        )
        assertFalse(tracker.speechPending)

        // Trailing release of both hands does NOT emit speech or re-toggle
        assertNull(sample(310, 0.20f, 0.85f, menuOpen = true))
        assertNull(sample(360, 0.15f, 0.15f, menuOpen = true))
    }

    @Test
    fun menuOpenSupportsSingleAndDualHorizontalSwitchVerticalAdjustAndPinchConfirm() {
        val tracker = EyesFreeHandGestureTracker()
        fun sample(
            ms: Long,
            left: Float?,
            right: Float?,
            lPos: Vec3? = Vec3(-0.15f, -0.15f, -0.45f),
            rPos: Vec3? = Vec3(0.15f, -0.15f, -0.45f),
            menuOpen: Boolean = true,
        ) = tracker.sample(
            hands = AssistantHands(left, right, lPos, rPos),
            nowNs = ms * 1_000_000L,
            menuOpen = menuOpen,
        )

        // 1. Single-hand right drag (+7 cm X) switches to next item; second +7 cm steps again
        assertNull(sample(0, 0.1f, 0.1f))
        assertNull(sample(40, 0.1f, 0.9f, rPos = Vec3(0.15f, -0.15f, -0.45f)))
        assertEquals(
            Outcome.Menu(HandMenuAction(HandMenuActionKind.STEP_ITEM, delta = 1)),
            sample(120, 0.1f, 0.9f, rPos = Vec3(0.225f, -0.155f, -0.45f)),
        )
        assertEquals(
            Outcome.Menu(HandMenuAction(HandMenuActionKind.STEP_ITEM, delta = 1)),
            sample(200, 0.1f, 0.9f, rPos = Vec3(0.295f, -0.15f, -0.45f)),
        )
        // Releasing after horizontal drag does NOT emit CONFIRM
        assertNull(sample(260, 0.1f, 0.15f, rPos = Vec3(0.295f, -0.15f, -0.45f)))

        // 2. Single-hand vertical drag (+7.5 cm Y, then -7.5 cm Y) adjusts value up and down
        assertNull(sample(310, 0.1f, 0.1f))
        assertNull(sample(350, 0.88f, 0.1f, lPos = Vec3(-0.15f, -0.20f, -0.45f)))
        assertEquals(
            Outcome.Menu(HandMenuAction(HandMenuActionKind.STEP_VALUE, delta = 1)),
            sample(430, 0.90f, 0.1f, lPos = Vec3(-0.15f, -0.125f, -0.45f)),
        )
        assertEquals(
            Outcome.Menu(HandMenuAction(HandMenuActionKind.STEP_VALUE, delta = -1)),
            sample(520, 0.90f, 0.1f, lPos = Vec3(-0.15f, -0.205f, -0.45f)),
        )
        assertNull(sample(580, 0.1f, 0.1f))

        // 3. Single-hand short pinch & release in place (< 4.8 cm) emits CONFIRM
        assertNull(sample(620, 0.1f, 0.1f))
        assertNull(sample(660, 0.1f, 0.88f, rPos = Vec3(0.15f, -0.15f, -0.45f)))
        assertEquals(
            Outcome.Menu(HandMenuAction(HandMenuActionKind.CONFIRM)),
            sample(760, 0.1f, 0.15f, rPos = Vec3(0.16f, -0.155f, -0.45f)),
        )

        // 4. Dual-hand horizontal drag also steps items without closing menu
        assertNull(sample(800, 0.1f, 0.1f))
        assertNull(
            sample(
                840, 0.88f, 0.89f,
                lPos = Vec3(-0.15f, -0.15f, -0.45f),
                rPos = Vec3(0.15f, -0.15f, -0.45f),
            ),
        )
        assertEquals(
            Outcome.Menu(HandMenuAction(HandMenuActionKind.STEP_ITEM, delta = -1)),
            sample(
                920, 0.90f, 0.90f,
                lPos = Vec3(-0.23f, -0.15f, -0.45f),
                rPos = Vec3(0.07f, -0.15f, -0.45f),
            ),
        )
        assertNull(sample(990, 0.1f, 0.1f))

        // 5. Dual-hand short pinch & release in place closes menu (TOGGLE)
        assertNull(sample(1040, 0.1f, 0.1f))
        assertNull(sample(1080, 0.90f, 0.91f))
        assertEquals(
            Outcome.Menu(HandMenuAction(HandMenuActionKind.TOGGLE)),
            sample(1200, 0.15f, 0.90f),
        )
        // Trailing second hand release while menu is now closed cannot trigger speech
        assertNull(sample(1250, 0.15f, 0.15f, menuOpen = false))
    }

    @Test
    fun voiceParserRecognizesSensitivityAndDimmingGlareCommands() {
        fun parse(words: String) =
            (VoiceCommandParser.parse(words, VoiceTriggerSource.CONTROLLER_PTT, true) as? VoiceParseOutcome.Matched)?.intent

        assertEquals(
            VoiceCommandIntent.SetObstacleSensitivity(ObstacleSensitivityTier.INDOOR_COMPACT),
            parse("减少误报"),
        )
        assertEquals(
            VoiceCommandIntent.SetObstacleSensitivity(ObstacleSensitivityTier.OUTDOOR_EARLY),
            parse("灵敏一点"),
        )
        assertEquals(
            VoiceCommandIntent.SetObstacleSensitivity(ObstacleSensitivityTier.STANDARD),
            parse("标准灵敏度"),
        )
        assertEquals(
            VoiceCommandIntent.AdjustDimmingGlare(preset = DimmingGlarePreset.ANTI_GLARE_SOFT),
            parse("防眩柔光"),
        )
        assertEquals(
            VoiceCommandIntent.AdjustDimmingGlare(stepDelta = 1),
            parse("再暗一点"),
        )
        assertEquals(
            VoiceCommandIntent.AdjustDimmingGlare(stepDelta = -1),
            parse("亮一点"),
        )
    }
}
