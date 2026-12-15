package com.blindassist.orchestrator

import com.blindassist.contracts.AcousticProfile
import com.blindassist.contracts.AssistUserTier
import com.blindassist.contracts.VoiceTriggerSource

sealed interface VoiceCommandIntent {
    data class SwitchTier(val tier: AssistUserTier) : VoiceCommandIntent
    data object AnnounceRoadBrief : VoiceCommandIntent
    data object AnnounceRange : VoiceCommandIntent
    data class SetRangefinder(val enabled: Boolean) : VoiceCommandIntent
    data object MeasureWidth : VoiceCommandIntent
    data object ReadTextOcr : VoiceCommandIntent
    data object IdentifyObject : VoiceCommandIntent
    data class ToggleMagnifier(val enabled: Boolean?) : VoiceCommandIntent
    data class StartNavigation(val destinationName: String) : VoiceCommandIntent
    data object StopNavigation : VoiceCommandIntent
    data class SetVoiceMuted(val muted: Boolean) : VoiceCommandIntent
    data class SetAcousticProfile(val profile: AcousticProfile) : VoiceCommandIntent
    data class SetInspectorOpen(val open: Boolean) : VoiceCommandIntent
    data object NextDemoScene : VoiceCommandIntent
}

sealed interface VoiceParseOutcome {
    /** Wake word heard alone ("澄明" / "你好澄明") -> acknowledge ("在") and open 8s direct command window. */
    data object WakeAcknowledged : VoiceParseOutcome

    /** Parsed actionable full-app voice command. */
    data class Matched(val intent: VoiceCommandIntent, val confirmationZh: String) : VoiceParseOutcome

    /** Ambient chatter without wake word, or empty/unmatched noise. */
    data object Ignored : VoiceParseOutcome
}

/**
 * Pure-Kotlin natural-language Chinese/English voice command parser shared identically across
 * PICO Spatial OS and iPadOS (`BlindAssistShared.framework`).
 *
 * Supports:
 * 1. **Always-On Wake Word** (`"你好澄明"`, `"澄明"`, `"小澄"`, `"Solclair"`, plus common ASR homophones `"晨明"`, `"成明"`)
 *    both as single-breath compound utterances (`"澄明切到弱视模式"`) and two-turn wake windows (`"澄明"` -> `"前面有什么"`).
 * 2. **Instant Push-To-Talk (PTT)** via PICO Controller button or iPad screen gesture (no wake word required).
 */
object VoiceCommandParser {

    private val WAKE_PREFIXES = listOf(
        "你好澄明", "嗨澄明", "小澄小澄", "你好小澄", "小澄",
        "澄明", "晨明", "成明", "清明",
        "hey solclair", "hi solclair", "solclair",
        "导盲助手", "视觉助手",
    )

    private val PUNCTUATION_REGEX = Regex("[\\s,，。！？!?、·:：;；\"'“”‘’]+")

    fun parse(
        rawTranscript: String,
        source: VoiceTriggerSource,
        commandWindowActive: Boolean,
    ): VoiceParseOutcome {
        val trimmed = rawTranscript.trim()
        if (trimmed.isEmpty()) return VoiceParseOutcome.Ignored

        val lower = trimmed.lowercase()
        val normalized = lower.replace(PUNCTUATION_REGEX, "")
        if (normalized.isEmpty()) return VoiceParseOutcome.Ignored

        var payload = normalized
        var wakeDetected = false
        for (wake in WAKE_PREFIXES) {
            val cleanWake = wake.replace(" ", "")
            val idx = payload.indexOf(cleanWake)
            if (idx in 0..4) {
                wakeDetected = true
                payload = payload.substring(idx + cleanWake.length)
                break
            }
        }

        val directAllowed = source == VoiceTriggerSource.CONTROLLER_PTT ||
            source == VoiceTriggerSource.SCREEN_PTT ||
            commandWindowActive

        if (!wakeDetected && !directAllowed) {
            return VoiceParseOutcome.Ignored
        }

        // Strip polite filler prefixes ("请帮我", "帮我", "麻烦")
        for (filler in listOf("请帮我", "麻烦帮我", "帮我", "请", "麻烦", "我想", "我要", "现在")) {
            if (payload.startsWith(filler)) {
                payload = payload.removePrefix(filler)
            }
        }

        if (payload.isEmpty() || payload in setOf("在吗", "你好", "在不在", "听得到吗")) {
            return if (wakeDetected || directAllowed) {
                VoiceParseOutcome.WakeAcknowledged
            } else {
                VoiceParseOutcome.Ignored
            }
        }

        val matched = matchIntent(payload)
        return if (matched != null) {
            VoiceParseOutcome.Matched(matched.first, matched.second)
        } else if (wakeDetected && payload.length <= 2) {
            VoiceParseOutcome.WakeAcknowledged
        } else {
            VoiceParseOutcome.Ignored
        }
    }

    private fun matchIntent(cmd: String): Pair<VoiceCommandIntent, String>? {
        // 1. Navigation stop (check before start)
        if (containsAny(cmd, "停止导航", "结束导航", "取消导航", "退出导航", "关闭导航", "stopnav")) {
            return VoiceCommandIntent.StopNavigation to "导航已停止"
        }

        // 2. Navigation to named destination ("导航去中关村地铁站", "带我去医院")
        val navPrefixes = listOf("导航到", "导航去", "步行去", "步行到", "带我去", "带我到", "前往", "去往")
        for (prefix in navPrefixes) {
            val idx = cmd.indexOf(prefix)
            if (idx >= 0) {
                val dest = cmd.substring(idx + prefix.length)
                    .removeSuffix("吧")
                    .removeSuffix("啊")
                    .removeSuffix("的路线")
                    .trim()
                val finalDest = dest.ifEmpty { "中关村地铁站A口" }
                return VoiceCommandIntent.StartNavigation(finalDest) to "导航去$finalDest"
            }
        }
        if (containsAny(cmd, "开始导航", "启动导航", "打开导航", "路线播报")) {
            return VoiceCommandIntent.StartNavigation("中关村地铁站A口") to "步行导航开启"
        }

        // 3. 4-Tier Visual / Guidance Mode Switching
        if (containsAny(cmd, "重度压黑", "重度压暗", "压黑模式", "压暗模式", "极暗模式", "88压暗", "高光隔离")) {
            return VoiceCommandIntent.SwitchTier(AssistUserTier.SEVERE_DARK) to "重度压黑模式"
        }
        if (containsAny(cmd, "弱视", "若视", "泡沫模式", "泡沫高光", "视觉增强", "低视力", "云雾模式")) {
            return VoiceCommandIntent.SwitchTier(AssistUserTier.LOW_VISION) to "弱视泡沫模式"
        }
        if (containsAny(cmd, "全盲", "盲人模式", "听触模式", "纯语音导盲", "听觉导盲", "盲操模式")) {
            return VoiceCommandIntent.SwitchTier(AssistUserTier.TOTALLY_BLIND) to "全盲听触模式"
        }
        if (containsAny(cmd, "健全", "正常视野", "正常模式", "陪护模式", "测试模式", "选框模式")) {
            return VoiceCommandIntent.SwitchTier(AssistUserTier.SIGHTED) to "健全视界模式"
        }

        // 4. OCR Text Reading & Object Identification
        if (containsAny(cmd, "读字", "看字", "认字", "识别文字", "朗读文字", "朗读", "念一下", "写的什么", "读一下", "ocr")) {
            return VoiceCommandIntent.ReadTextOcr to "正在识读文字"
        }
        if (containsAny(cmd, "识物", "这是什么", "前面是什么东西", "识别物体", "识别物品", "看看这是啥")) {
            return VoiceCommandIntent.IdentifyObject to "正在识别物品"
        }

        // 5. Magnifier Control
        if (containsAny(cmd, "关闭放大", "退出放大", "收起放大镜")) {
            return VoiceCommandIntent.ToggleMagnifier(false) to "放大镜已关"
        }
        if (containsAny(cmd, "开启放大", "打开放大", "放大镜", "电子放大", "放大看")) {
            return VoiceCommandIntent.ToggleMagnifier(true) to "放大镜已开"
        }

        // 6. Laser Rangefinder & Passage Width Ruler
        if (containsAny(cmd, "关闭测距", "隐藏测距")) {
            return VoiceCommandIntent.SetRangefinder(false) to "测距已关"
        }
        if (containsAny(cmd, "开启测距", "打开测距")) {
            return VoiceCommandIntent.SetRangefinder(true) to "测距已开"
        }
        if (containsAny(cmd, "测宽", "通道宽度", "有多宽", "能过吗", "测量宽度")) {
            return VoiceCommandIntent.MeasureWidth to "已记录测宽点"
        }
        if (containsAny(cmd, "测距", "多远", "距离多少", "离我多远", "净空多少")) {
            return VoiceCommandIntent.AnnounceRange to "播报距离"
        }

        // 7. Immediate Road / Obstacle / Elevation Summary
        if (containsAny(cmd, "播报路况", "路况", "前面有什么", "前方情况", "周围有什么", "安全吗", "能走吗", "高差", "台阶", "播报")) {
            return VoiceCommandIntent.AnnounceRoadBrief to "播报路况"
        }

        // 8. Audio / Mute / Acoustic Profile
        if (containsAny(cmd, "开启声音", "打开声音", "恢复声音", "恢复播报", "取消静音")) {
            return VoiceCommandIntent.SetVoiceMuted(false) to "声音已开启"
        }
        if (containsAny(cmd, "静音", "关闭声音", "别说话", "暂停播报")) {
            return VoiceCommandIntent.SetVoiceMuted(true) to "已静音"
        }
        if (containsAny(cmd, "仅震动", "只震动")) {
            return VoiceCommandIntent.SetAcousticProfile(AcousticProfile.HAPTIC_ONLY) to "仅震动模式"
        }
        if (containsAny(cmd, "安静模式", "防扰模式", "安静防扰")) {
            return VoiceCommandIntent.SetAcousticProfile(AcousticProfile.QUIET_EDGE_ONLY) to "安静防扰模式"
        }
        if (containsAny(cmd, "标准声音", "标准引导", "开启声呐")) {
            return VoiceCommandIntent.SetAcousticProfile(AcousticProfile.STANDARD) to "标准声呐引导"
        }

        // 9. Inspector Drawer & Demo Scene Switching
        if (containsAny(cmd, "关闭检视", "收起检视", "关闭调试", "收起面板")) {
            return VoiceCommandIntent.SetInspectorOpen(false) to "检视窗已收起"
        }
        if (containsAny(cmd, "打开检视", "检视窗", "打开调试", "展开面板")) {
            return VoiceCommandIntent.SetInspectorOpen(true) to "检视窗已展开"
        }
        if (containsAny(cmd, "换场景", "下一个场景", "切换场景", "下一段视频")) {
            return VoiceCommandIntent.NextDemoScene to "已切换场景"
        }

        return null
    }

    private fun containsAny(text: String, vararg keywords: String): Boolean =
        keywords.any { text.contains(it) }
}
