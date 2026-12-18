package com.blindassist.orchestrator

import com.blindassist.contracts.AssistantHands
import com.blindassist.contracts.HandMenuAction
import com.blindassist.contracts.HandMenuActionKind
import com.blindassist.contracts.Vec3
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Zero-aiming bare-hand gesture state machine in head-local coordinates (+X right, +Y up, -Z forward):
 *
 * 1. **Menu Closed**:
 *    - Simultaneous Two-Hand Pinch (`left >= 0.78 && right >= 0.78`, within a `160 ms` coincidence window,
 *      while stationary `allowMenuSummon == true`): emits [Outcome.Menu]`(TOGGLE)` to summon the menu.
 *    - Single-Hand Pinch (`left >= 0.78 xor right >= 0.78`): snapshots speech context on close, then emits
 *      [Outcome.Speak] on release (`>= 75 ms`) or [Outcome.HandoffAssistant] on `>= 900 ms` hold.
 * 2. **Menu Open**:
 *    - Simultaneous Two-Hand Pinch & release in place (`< 4.8 cm`): emits [Outcome.Menu]`(TOGGLE)` to close menu.
 *    - Pinched Horizontal Move (either single-hand or dual-hand, `>= 6.5 cm` per detent, `|dx| > 1.55 * |dy|`):
 *      emits [Outcome.Menu]`(STEP_ITEM, ±1)` to browse menu items with voice readout.
 *    - Pinched Vertical Move (either single-hand or dual-hand, `>= 6.5 cm` per detent, `|dy| > 1.55 * |dx|`):
 *      emits [Outcome.Menu]`(STEP_VALUE, ±1)` to adjust the focused item's value up/down.
 *    - Single-Hand Short Pinch & release in place (`>= 75 ms`, `< 4.8 cm`): emits [Outcome.Menu]`(CONFIRM)`.
 */
internal class EyesFreeHandGestureTracker {

    sealed interface Outcome {
        data object BeginSpeechSnapshot : Outcome
        data object CancelSpeechSnapshot : Outcome
        data object Speak : Outcome
        data object HandoffAssistant : Outcome
        data class Menu(val action: HandMenuAction, val cancelPendingSpeech: Boolean = false) : Outcome
    }

    private enum class Axis { NONE, HORIZONTAL, VERTICAL }

    private enum class Phase {
        IDLE,
        CLOSED_SINGLE_PINCH,
        OPENING_DUAL_HOLD,
        MENU_SINGLE_PINCH,
        MENU_DUAL_PINCH,
    }

    companion object {
        private const val READY_OPEN_MAX = 0.45f
        private const val PINCH_CLOSE_MIN = 0.78f
        private const val PINCH_RELEASE_MAX = 0.53f
        private const val DUAL_COINCIDENCE_NS = 160_000_000L
        private const val MIN_TAP_NS = 75_000_000L
        private const val ASSISTANT_HOLD_NS = 900_000_000L
        private const val MAX_SAMPLE_GAP_NS = 260_000_000L
        private const val SPEECH_COOLDOWN_NS = 550_000_000L
        private const val MENU_TOGGLE_COOLDOWN_NS = 320_000_000L
        private const val DETENT_M = 0.065f
        private const val TAP_SLOP_M = 0.048f
        private const val AXIS_DOMINANCE = 1.55f
    }

    private var phase: Phase = Phase.IDLE
    private var leftReady = false
    private var rightReady = false
    private var leftOwner = false
    private var startNs = 0L
    private var lastNs: Long? = null
    private var speechFiredAtNs: Long? = null
    private var menuToggledAtNs: Long? = null
    private var anchorX = 0f
    private var anchorY = 0f
    private var hasAnchor = false
    private var maxDisplacementM = 0f
    private var lockedAxis: Axis = Axis.NONE

    val speechPending: Boolean
        get() = phase == Phase.CLOSED_SINGLE_PINCH

    fun reset() {
        phase = Phase.IDLE
        leftReady = false
        rightReady = false
        leftOwner = false
        startNs = 0L
        lastNs = null
        speechFiredAtNs = null
        menuToggledAtNs = null
        hasAnchor = false
        maxDisplacementM = 0f
        lockedAxis = Axis.NONE
    }

    fun sample(
        hands: AssistantHands?,
        nowNs: Long,
        menuOpen: Boolean,
        allowMenuSummon: Boolean = true,
    ): Outcome? {
        val interrupted = hands == null || lastNs?.let { nowNs - it !in 0L..MAX_SAMPLE_GAP_NS } == true
        val cancelledSpeechByGap = speechPending && interrupted
        if (interrupted) {
            reset()
            lastNs = if (hands != null) nowNs else null
            if (hands == null || cancelledSpeechByGap) {
                return if (cancelledSpeechByGap) Outcome.CancelSpeechSnapshot else null
            }
        } else {
            lastNs = nowNs
        }

        val left = hands.left?.takeIf { it.isFinite() && it in 0f..1f }
        val right = hands.right?.takeIf { it.isFinite() && it in 0f..1f }
        val leftPos = hands.leftLocalPos?.takeIf { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() }
        val rightPos = hands.rightLocalPos?.takeIf { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() }

        if (phase == Phase.IDLE) {
            leftReady = left != null && (leftReady || left <= READY_OPEN_MAX)
            rightReady = right != null && (rightReady || right <= READY_OPEN_MAX)
            val closeLeft = leftReady && left != null && left >= PINCH_CLOSE_MIN
            val closeRight = rightReady && right != null && right >= PINCH_CLOSE_MIN
            if (!closeLeft && !closeRight) return null

            val toggleCooling = menuToggledAtNs?.let { nowNs - it < MENU_TOGGLE_COOLDOWN_NS } == true

            if (closeLeft && closeRight) {
                if (!menuOpen) {
                    if (!allowMenuSummon || toggleCooling) return null
                    enterOpeningDualHold(nowNs, midpoint(leftPos, rightPos))
                    menuToggledAtNs = nowNs
                    return Outcome.Menu(HandMenuAction(HandMenuActionKind.TOGGLE))
                } else {
                    if (toggleCooling) return null
                    enterMenuDragPhase(Phase.MENU_DUAL_PINCH, nowNs, midpoint(leftPos, rightPos))
                    return null
                }
            }

            if (menuOpen) {
                leftOwner = closeLeft
                val pos = if (closeLeft) leftPos else rightPos
                enterMenuDragPhase(Phase.MENU_SINGLE_PINCH, nowNs, pos)
                return null
            } else {
                if (speechFiredAtNs?.let { nowNs - it < SPEECH_COOLDOWN_NS } == true) return null
                phase = Phase.CLOSED_SINGLE_PINCH
                leftOwner = closeLeft
                startNs = nowNs
                return Outcome.BeginSpeechSnapshot
            }
        }

        return when (phase) {
            Phase.IDLE -> null

            Phase.CLOSED_SINGLE_PINCH -> {
                val otherVal = if (leftOwner) right else left
                val otherReady = if (leftOwner) rightReady else leftReady
                if (otherVal != null && otherVal <= READY_OPEN_MAX) {
                    if (leftOwner) rightReady = true else leftReady = true
                }
                val ownerVal = if (leftOwner) left else right
                val otherClosedNow = (if (leftOwner) rightReady else leftReady) &&
                    otherVal != null && otherVal >= PINCH_CLOSE_MIN
                val toggleCooling = menuToggledAtNs?.let { nowNs - it < MENU_TOGGLE_COOLDOWN_NS } == true

                if (allowMenuSummon && !toggleCooling &&
                    ownerVal != null && ownerVal >= PINCH_RELEASE_MAX &&
                    otherClosedNow && nowNs - startNs <= DUAL_COINCIDENCE_NS
                ) {
                    enterOpeningDualHold(nowNs, midpoint(leftPos, rightPos))
                    menuToggledAtNs = nowNs
                    return Outcome.Menu(
                        action = HandMenuAction(HandMenuActionKind.TOGGLE),
                        cancelPendingSpeech = true,
                    )
                }

                val duration = nowNs - startNs
                val result = when {
                    ownerVal == null -> Outcome.CancelSpeechSnapshot
                    ownerVal < PINCH_RELEASE_MAX ->
                        if (duration >= MIN_TAP_NS) Outcome.Speak else Outcome.CancelSpeechSnapshot
                    duration >= ASSISTANT_HOLD_NS -> Outcome.HandoffAssistant
                    else -> return null
                }
                finishGestureCycle()
                if (result == Outcome.Speak || result == Outcome.HandoffAssistant) {
                    speechFiredAtNs = nowNs
                }
                result
            }

            Phase.OPENING_DUAL_HOLD -> {
                val lActive = left != null && left >= PINCH_RELEASE_MAX
                val rActive = right != null && right >= PINCH_RELEASE_MAX
                if (!lActive && !rActive) {
                    finishGestureCycle()
                    return null
                }
                if (!lActive || !rActive || leftPos == null || rightPos == null) {
                    // One hand is releasing; freeze dual-midpoint drag until both release so anchor never jumps to single hand
                    return null
                }
                stepDragIfThresholdReached(midpoint(leftPos, rightPos))
            }

            Phase.MENU_SINGLE_PINCH -> {
                if (!menuOpen) {
                    finishGestureCycle()
                    return null
                }
                val otherVal = if (leftOwner) right else left
                if (otherVal != null && otherVal <= READY_OPEN_MAX) {
                    if (leftOwner) rightReady = true else leftReady = true
                }
                val ownerVal = if (leftOwner) left else right
                val otherClosed = (if (leftOwner) rightReady else leftReady) &&
                    otherVal != null && otherVal >= PINCH_CLOSE_MIN
                if (ownerVal != null && ownerVal >= PINCH_RELEASE_MAX &&
                    otherClosed && lockedAxis == Axis.NONE && nowNs - startNs <= DUAL_COINCIDENCE_NS
                ) {
                    enterMenuDragPhase(Phase.MENU_DUAL_PINCH, startNs, midpoint(leftPos, rightPos))
                    return null
                }

                if (ownerVal == null) {
                    finishGestureCycle()
                    return null
                }
                if (ownerVal < PINCH_RELEASE_MAX) {
                    val shouldConfirm = lockedAxis == Axis.NONE &&
                        nowNs - startNs >= MIN_TAP_NS &&
                        maxDisplacementM < TAP_SLOP_M
                    finishGestureCycle()
                    return if (shouldConfirm) {
                        Outcome.Menu(HandMenuAction(HandMenuActionKind.CONFIRM))
                    } else null
                }
                val pos = if (leftOwner) leftPos else rightPos
                stepDragIfThresholdReached(pos)
            }

            Phase.MENU_DUAL_PINCH -> {
                if (!menuOpen) {
                    finishGestureCycle()
                    return null
                }
                val lActive = left != null && left >= PINCH_RELEASE_MAX
                val rActive = right != null && right >= PINCH_RELEASE_MAX
                if (left == null && right == null) {
                    finishGestureCycle()
                    return null
                }
                if (!lActive || !rActive) {
                    val toggleCooling = menuToggledAtNs?.let { nowNs - it < MENU_TOGGLE_COOLDOWN_NS } == true
                    val shouldClose = !toggleCooling &&
                        lockedAxis == Axis.NONE &&
                        nowNs - startNs >= MIN_TAP_NS &&
                        maxDisplacementM < TAP_SLOP_M
                    // Wait until both hands release before re-arming via finishGestureCycle
                    finishGestureCycle()
                    return if (shouldClose) {
                        menuToggledAtNs = nowNs
                        Outcome.Menu(HandMenuAction(HandMenuActionKind.TOGGLE))
                    } else null
                }
                if (leftPos == null || rightPos == null) return null
                stepDragIfThresholdReached(midpoint(leftPos, rightPos))
            }
        }
    }

    private fun enterOpeningDualHold(nowNs: Long, pos: Vec3?) {
        phase = Phase.OPENING_DUAL_HOLD
        startNs = nowNs
        maxDisplacementM = 0f
        lockedAxis = Axis.NONE
        if (pos != null) {
            anchorX = pos.x
            anchorY = pos.y
            hasAnchor = true
        } else {
            hasAnchor = false
        }
    }

    private fun enterMenuDragPhase(targetPhase: Phase, nowNs: Long, pos: Vec3?) {
        phase = targetPhase
        startNs = nowNs
        maxDisplacementM = 0f
        lockedAxis = Axis.NONE
        if (pos != null) {
            anchorX = pos.x
            anchorY = pos.y
            hasAnchor = true
        } else {
            hasAnchor = false
        }
    }

    private fun stepDragIfThresholdReached(pos: Vec3?): Outcome? {
        if (pos == null) return null
        if (!hasAnchor) {
            anchorX = pos.x
            anchorY = pos.y
            hasAnchor = true
            return null
        }
        val dx = pos.x - anchorX
        val dy = pos.y - anchorY
        val dist = hypot(dx, dy)
        if (dist > maxDisplacementM) maxDisplacementM = dist

        if (lockedAxis == Axis.NONE) {
            if (abs(dx) >= DETENT_M && abs(dx) > AXIS_DOMINANCE * abs(dy)) {
                lockedAxis = Axis.HORIZONTAL
            } else if (abs(dy) >= DETENT_M && abs(dy) > AXIS_DOMINANCE * abs(dx)) {
                lockedAxis = Axis.VERTICAL
            } else {
                return null
            }
        }

        return when (lockedAxis) {
            Axis.HORIZONTAL -> when {
                dx >= DETENT_M -> {
                    anchorX += DETENT_M
                    anchorY = pos.y
                    Outcome.Menu(HandMenuAction(HandMenuActionKind.STEP_ITEM, delta = 1))
                }
                dx <= -DETENT_M -> {
                    anchorX -= DETENT_M
                    anchorY = pos.y
                    Outcome.Menu(HandMenuAction(HandMenuActionKind.STEP_ITEM, delta = -1))
                }
                else -> null
            }
            Axis.VERTICAL -> when {
                dy >= DETENT_M -> {
                    anchorY += DETENT_M
                    anchorX = pos.x
                    Outcome.Menu(HandMenuAction(HandMenuActionKind.STEP_VALUE, delta = 1))
                }
                dy <= -DETENT_M -> {
                    anchorY -= DETENT_M
                    anchorX = pos.x
                    Outcome.Menu(HandMenuAction(HandMenuActionKind.STEP_VALUE, delta = -1))
                }
                else -> null
            }
            Axis.NONE -> null
        }
    }

    private fun finishGestureCycle() {
        phase = Phase.IDLE
        leftOwner = false
        leftReady = false
        rightReady = false
        hasAnchor = false
        maxDisplacementM = 0f
        lockedAxis = Axis.NONE
    }

    private fun midpoint(a: Vec3?, b: Vec3?): Vec3? = when {
        a != null && b != null -> Vec3((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f, (a.z + b.z) * 0.5f)
        a != null -> a
        else -> b
    }
}
