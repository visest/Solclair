package com.blindassist.orchestrator

import com.blindassist.contracts.AssistantHands
import com.blindassist.contracts.VoiceTriggerSource
import com.blindassist.orchestrator.AssistantPinch.Event
import com.blindassist.orchestrator.VoiceCommandIntent.ChangeSpeechRate
import kotlin.test.*

class VoiceInteractionTest {
    private fun parse(words: String, source: VoiceTriggerSource = VoiceTriggerSource.HAND_PINCH) =
        (VoiceCommandParser.parse(words, source, false) as? VoiceParseOutcome.Matched)?.intent

    @Test fun exactRelativeAndSpokenChineseRates() {
        for ((words, rate) in mapOf(
            "见晴，语速调到1.2倍。" to 120, "请把语速设置为百分之八十" to 80,
            "语速一点二五倍" to 125, "朗读速度改为百分之一百二十" to 120,
            "语速调成一倍半" to 150, "语速半倍" to 50,
            "语速百分之一百零五" to 105, "语速改成75%" to 75,
            "语速调到零点八倍" to 80, "语速两倍" to 200,
            "恢复正常语速" to 100, "语速恢复默认" to 100, "1.5倍速" to 150,
        )) assertEquals(ChangeSpeechRate(rate), parse(words), words)
        for (words in listOf("慢一点", "语速慢一点", "说慢点", "再慢一点", "请帮我读得慢一点", "放慢语速", "speak slower")) {
            assertEquals(ChangeSpeechRate(steps = -1), parse(words), words)
        }
        for (words in listOf("说快点", "读快一点", "快一些", "加快语速", "语速调快一档", "faster")) {
            assertEquals(ChangeSpeechRate(steps = 1), parse(words), words)
        }
        assertEquals(ChangeSpeechRate(), parse("现在语速是多少"))
    }

    @Test fun doNotChangeSpeedForZoomNumbersNavigationOrBackgroundSpeech() {
        for (words in listOf("看一下B207", "把这个数字放大两倍", "读右边的号码", "音量大一点",
            "慢一点走", "步行速度一点二米", "语速-1倍", "语速一百倍", "语速0倍", "导航到慢一点咖啡馆",
        )) assertFalse(parse(words) is ChangeSpeechRate, words)
        assertEquals(VoiceCommandIntent.SetBiopticZoom(2), parse("放大两倍"))
        assertNull(parse("快一点", VoiceTriggerSource.WAKE_WORD))
        assertEquals(ChangeSpeechRate(steps = -1), parse("见晴，慢一点", VoiceTriggerSource.WAKE_WORD))
    }

    @Test fun handsCannotReleaseEachOtherOrDoubleFire() {
        val gate = AssistantPinch()
        fun sample(ms: Long, left: Float?, right: Float? = 0f) =
            gate.sample(AssistantHands(left, right), ms * 1_000_000L)
        assertNull(sample(0, .99f)) // connected with fingers already closed
        assertNull(sample(20, .12f))
        assertEquals(Event.BEGIN, sample(70, .79f))
        assertNull(sample(170, .60f, .98f))
        assertEquals(Event.CANCEL, sample(220, null, .15f))
        sample(260, .1f)
        assertEquals(Event.BEGIN, sample(300, .97f, .95f))
        assertEquals(Event.SPEAK, sample(410, .25f, .91f))
        assertNull(sample(490, 0f, .2f))
        assertNull(sample(570, .99f, .8f))
        assertNull(sample(750, .95f, .9f))
        assertNull(sample(990, .97f, .91f))
    }

    @Test fun oneSampleSpikeStalledClockAndInvalidTrackingCanNeverLaunchSpeech() {
        for ((ms, strength) in listOf(140L to .1f, 450L to .1f, 90L to .1f, 200L to Float.NaN)) {
            val gate = AssistantPinch()
            fun sample(time: Long, value: Float) = gate.sample(AssistantHands(right = value), time * 1_000_000L)
            sample(0, .1f)
            assertEquals(Event.BEGIN, sample(100, .9f))
            assertEquals(Event.CANCEL, sample(ms, strength))
            assertFalse(gate.pending)
        }
    }
}
