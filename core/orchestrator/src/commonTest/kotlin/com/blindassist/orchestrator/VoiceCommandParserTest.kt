package com.blindassist.orchestrator

import com.blindassist.contracts.AssistUserTier
import com.blindassist.contracts.VoiceTriggerSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class VoiceCommandParserTest {

    @Test
    fun passiveWakeWordIgnoresAmbientSpeechWithoutWakePrefixAndAcceptsWakePrefix() {
        assertEquals(
            VoiceParseOutcome.Ignored,
            VoiceCommandParser.parse("今天天气真不错我们去吃饭吧", VoiceTriggerSource.WAKE_WORD, commandWindowActive = false),
        )

        assertEquals(
            VoiceParseOutcome.WakeAcknowledged,
            VoiceCommandParser.parse("你好澄明", VoiceTriggerSource.WAKE_WORD, commandWindowActive = false),
        )

        val compound = VoiceCommandParser.parse(
            "澄明，帮我切换到弱视泡沫模式",
            VoiceTriggerSource.WAKE_WORD,
            commandWindowActive = false,
        )
        val matched = assertIs<VoiceParseOutcome.Matched>(compound)
        assertEquals(VoiceCommandIntent.SwitchTier(AssistUserTier.LOW_VISION), matched.intent)
    }

    @Test
    fun controllerPushToTalkAndActiveCommandWindowAcceptDirectCommandsWithoutWakeWord() {
        val severe = assertIs<VoiceParseOutcome.Matched>(
            VoiceCommandParser.parse("切到重度压黑", VoiceTriggerSource.CONTROLLER_PTT, commandWindowActive = false),
        )
        assertEquals(VoiceCommandIntent.SwitchTier(AssistUserTier.SEVERE_DARK), severe.intent)

        val nav = assertIs<VoiceParseOutcome.Matched>(
            VoiceCommandParser.parse("导航去北京协和医院", VoiceTriggerSource.WAKE_WORD, commandWindowActive = true),
        )
        assertEquals(VoiceCommandIntent.StartNavigation("北京协和医院"), nav.intent)

        val ocr = assertIs<VoiceParseOutcome.Matched>(
            VoiceCommandParser.parse("帮我读一下上面的文字", VoiceTriggerSource.SCREEN_PTT, commandWindowActive = false),
        )
        assertEquals(VoiceCommandIntent.ReadTextOcr, ocr.intent)

        val road = assertIs<VoiceParseOutcome.Matched>(
            VoiceCommandParser.parse("前面有什么", VoiceTriggerSource.CONTROLLER_PTT, commandWindowActive = false),
        )
        assertEquals(VoiceCommandIntent.AnnounceRoadBrief, road.intent)
    }
}
