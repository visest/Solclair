package com.blindassist.orchestrator

import com.blindassist.contracts.AssistUserTier
import com.blindassist.contracts.ClinicalColorProfile
import com.blindassist.contracts.LowVisionSubType
import com.blindassist.contracts.TargetSearchCategory
import com.blindassist.contracts.VisionImpairmentSimMode
import com.blindassist.contracts.VoiceTriggerSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class VoiceCommandParserTest {

    @Test
    fun passiveWakeWordIgnoresAmbientSpeechWithoutWakePrefixAndAcceptsJianQingWakePrefix() {
        assertEquals(
            VoiceParseOutcome.Ignored,
            VoiceCommandParser.parse("今天天气真不错我们去吃饭吧", VoiceTriggerSource.WAKE_WORD, commandWindowActive = false),
        )

        assertEquals(
            VoiceParseOutcome.WakeAcknowledged,
            VoiceCommandParser.parse("你好见晴", VoiceTriggerSource.WAKE_WORD, commandWindowActive = false),
        )

        val compound = VoiceCommandParser.parse(
            "见晴，帮我切换到弱视泡沫模式",
            VoiceTriggerSource.WAKE_WORD,
            commandWindowActive = false,
        )
        val matched = assertIs<VoiceParseOutcome.Matched>(compound)
        assertEquals(VoiceCommandIntent.SwitchTier(AssistUserTier.LOW_VISION), matched.intent)
    }

    @Test
    fun controllerPushToTalkAndClinicalLowVisionVoiceCommandsParseAccurately() {
        val severe = assertIs<VoiceParseOutcome.Matched>(
            VoiceCommandParser.parse("切到重度压黑", VoiceTriggerSource.CONTROLLER_PTT, commandWindowActive = false),
        )
        assertEquals(VoiceCommandIntent.SwitchTier(AssistUserTier.SEVERE_DARK), severe.intent)

        val palette = assertIs<VoiceParseOutcome.Matched>(
            VoiceCommandParser.parse("见晴切换黑底荧光绿", VoiceTriggerSource.WAKE_WORD, commandWindowActive = false),
        )
        assertEquals(VoiceCommandIntent.SwitchClinicalColor(ClinicalColorProfile.NEON_GREEN_ON_BLACK), palette.intent)

        val tunnel = assertIs<VoiceParseOutcome.Matched>(
            VoiceCommandParser.parse("切到管状视野模式", VoiceTriggerSource.CONTROLLER_PTT, commandWindowActive = false),
        )
        assertEquals(VoiceCommandIntent.SwitchLowVisionSubType(LowVisionSubType.TUNNEL_VISION_MINIFY), tunnel.intent)

        val search = assertIs<VoiceParseOutcome.Matched>(
            VoiceCommandParser.parse("见晴找一下楼梯", VoiceTriggerSource.WAKE_WORD, commandWindowActive = false),
        )
        assertEquals(VoiceCommandIntent.SearchSemanticTarget(TargetSearchCategory.STAIRS_OR_STEP), search.intent)

        val sim = assertIs<VoiceParseOutcome.Matched>(
            VoiceCommandParser.parse("模拟黄斑变性", VoiceTriggerSource.SCREEN_PTT, commandWindowActive = false),
        )
        assertEquals(VoiceCommandIntent.SetImpairmentSim(VisionImpairmentSimMode.MACULAR_SCOTOMA_AMD), sim.intent)

        val nav = assertIs<VoiceParseOutcome.Matched>(
            VoiceCommandParser.parse("导航去北京协和医院", VoiceTriggerSource.WAKE_WORD, commandWindowActive = true),
        )
        assertEquals(VoiceCommandIntent.StartNavigation("北京协和医院"), nav.intent)

        val ocr = assertIs<VoiceParseOutcome.Matched>(
            VoiceCommandParser.parse("帮我读一下上面的文字", VoiceTriggerSource.SCREEN_PTT, commandWindowActive = false),
        )
        assertEquals(VoiceCommandIntent.ReadTextOcr, ocr.intent)

        val openMenu = assertIs<VoiceParseOutcome.Matched>(
            VoiceCommandParser.parse("打开菜单", VoiceTriggerSource.CONTROLLER_PTT, commandWindowActive = false),
        )
        assertEquals(VoiceCommandIntent.SetControlMenuOpen(true), openMenu.intent)

        val closeMenu = assertIs<VoiceParseOutcome.Matched>(
            VoiceCommandParser.parse("见晴关闭控制", VoiceTriggerSource.WAKE_WORD, commandWindowActive = false),
        )
        assertEquals(VoiceCommandIntent.SetControlMenuOpen(false), closeMenu.intent)
    }
}
