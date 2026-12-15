package com.blindassist.orchestrator

import com.blindassist.contracts.AcousticProfile
import com.blindassist.contracts.AssistUserTier
import com.blindassist.contracts.BiopticFilterMode
import com.blindassist.contracts.ClinicalColorProfile
import com.blindassist.contracts.LowVisionSubType
import com.blindassist.contracts.TargetSearchCategory
import com.blindassist.contracts.VisionImpairmentSimMode
import com.blindassist.contracts.VoiceTriggerSource

sealed interface VoiceCommandIntent {
    data class SwitchTier(val tier: AssistUserTier) : VoiceCommandIntent
    data class SwitchClinicalColor(val profile: ClinicalColorProfile?) : VoiceCommandIntent
    data class SwitchLowVisionSubType(val subType: LowVisionSubType) : VoiceCommandIntent
    data class SetBiopticFilter(val mode: BiopticFilterMode) : VoiceCommandIntent
    data class SetBiopticZoom(val zoomFactor: Int) : VoiceCommandIntent
    data class SearchSemanticTarget(val category: TargetSearchCategory?) : VoiceCommandIntent
    data class SetImpairmentSim(val simMode: VisionImpairmentSimMode) : VoiceCommandIntent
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
    /** Wake word heard alone ("见晴" / "你好见晴") -> acknowledge ("在") and open 8s direct command window. */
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
 * Wake word: **"见晴"** (`"你好见晴"`, `"见晴"`, `"小晴"`, `"Solclair"`, plus ASR homophones `"见清"`, `"建晴"`, `"剑晴"`).
 */
object VoiceCommandParser {

    private val WAKE_PREFIXES = listOf(
        "你好见晴", "嗨见晴", "小晴小晴", "你好小晴", "小晴",
        "见晴", "见清", "建晴", "剑晴", "健晴",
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

        payload = payload
            .replace("找一下", "找")
            .replace("寻找", "找")
            .replace("查一下", "找")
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

        // 2. Navigation to named destination ("导航去中关村地铁站")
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

        // 3. Developer Clinical Vision-Impairment Simulation Layer (check before subtype keywords)
        if (containsAny(cmd, "关闭仿真", "关闭模拟", "退出仿真", "退出视障模拟", "正常裸眼")) {
            return VoiceCommandIntent.SetImpairmentSim(VisionImpairmentSimMode.OFF) to "已关闭视障仿真"
        }
        if (containsAny(cmd, "模拟黄斑", "仿真黄斑")) {
            return VoiceCommandIntent.SetImpairmentSim(VisionImpairmentSimMode.MACULAR_SCOTOMA_AMD) to "已开启黄斑中心暗斑仿真"
        }
        if (containsAny(cmd, "模拟管状", "仿真管状", "模拟青光眼", "仿真青光眼")) {
            return VoiceCommandIntent.SetImpairmentSim(VisionImpairmentSimMode.TUNNEL_GLAUCOMA) to "已开启管状视野仿真"
        }
        if (containsAny(cmd, "模拟白内障", "仿真白内障")) {
            return VoiceCommandIntent.SetImpairmentSim(VisionImpairmentSimMode.CATARACT_HAZE_BLUE_LOSS) to "已开启白内障雾化吸蓝仿真"
        }
        if (containsAny(cmd, "模拟全色盲", "仿真全色盲", "模拟色盲", "仿真色盲")) {
            return VoiceCommandIntent.SetImpairmentSim(VisionImpairmentSimMode.ACHROMATOPSIA_GRAY) to "已开启全色盲灰阶仿真"
        }

        // 4. Clinical Color Contrast Profiles (5 presets)
        if (containsAny(cmd, "黑底黄", "黑底纯黄")) {
            return VoiceCommandIntent.SwitchClinicalColor(ClinicalColorProfile.YELLOW_ON_BLACK) to "黑底纯黄配色"
        }
        if (containsAny(cmd, "黑底白", "黑底纯白")) {
            return VoiceCommandIntent.SwitchClinicalColor(ClinicalColorProfile.WHITE_ON_BLACK) to "黑底纯白配色"
        }
        if (containsAny(cmd, "黑底绿", "黑底荧光绿", "荧光绿")) {
            return VoiceCommandIntent.SwitchClinicalColor(ClinicalColorProfile.NEON_GREEN_ON_BLACK) to "黑底荧光绿配色"
        }
        if (containsAny(cmd, "白底黑", "白底纯黑", "反色白底")) {
            return VoiceCommandIntent.SwitchClinicalColor(ClinicalColorProfile.BLACK_ON_WHITE) to "白底纯黑反色"
        }
        if (containsAny(cmd, "深蓝底黄", "蓝底黄")) {
            return VoiceCommandIntent.SwitchClinicalColor(ClinicalColorProfile.YELLOW_ON_NAVY) to "深蓝底纯黄配色"
        }
        if (containsAny(cmd, "换配色", "切换配色", "换个颜色", "切换颜色")) {
            return VoiceCommandIntent.SwitchClinicalColor(null) to "已切换高对比配色"
        }

        // 5. Clinical Low-Vision Sub-Types (AMD Eccentric PRL / Tunnel Minification / Cataract Anti-Glare)
        if (containsAny(cmd, "黄斑变性", "中心盲区", "偏心注视", "中心缺损")) {
            return VoiceCommandIntent.SwitchLowVisionSubType(LowVisionSubType.CENTRAL_SCOTOMA_AMD) to "黄斑偏心映射模式"
        }
        if (containsAny(cmd, "管状视野", "青光眼", "广角微缩", "视野缩小")) {
            return VoiceCommandIntent.SwitchLowVisionSubType(LowVisionSubType.TUNNEL_VISION_MINIFY) to "管状视野中心微缩模式"
        }
        if (containsAny(cmd, "白内障", "强轮廓", "去眩光")) {
            return VoiceCommandIntent.SwitchLowVisionSubType(LowVisionSubType.CONTRAST_GLARE) to "去眩光强轮廓模式"
        }

        // 6. On-Device Semantic Target Search De-noising ("找出口 / 找楼梯 / 找红绿灯 / 找斑马线 / 找行人")
        if (containsAny(cmd, "取消寻找", "停止寻找", "退出寻找", "显示全部")) {
            return VoiceCommandIntent.SearchSemanticTarget(null) to "已恢复全场景显示"
        }
        if (containsAny(cmd, "找出口", "找安全出口", "找门", "门在哪")) {
            return VoiceCommandIntent.SearchSemanticTarget(TargetSearchCategory.EXIT_OR_DOOR) to "正在寻找出口与门"
        }
        if (containsAny(cmd, "找楼梯", "找台阶", "楼梯在哪", "台阶在哪")) {
            return VoiceCommandIntent.SearchSemanticTarget(TargetSearchCategory.STAIRS_OR_STEP) to "正在寻找楼梯与台阶"
        }
        if (containsAny(cmd, "找红绿灯", "看红绿灯", "信号灯在哪")) {
            return VoiceCommandIntent.SearchSemanticTarget(TargetSearchCategory.TRAFFIC_SIGNAL) to "正在寻找红绿灯"
        }
        if (containsAny(cmd, "找斑马线", "人行横道在哪")) {
            return VoiceCommandIntent.SearchSemanticTarget(TargetSearchCategory.CROSSWALK) to "正在寻找斑马线"
        }
        if (containsAny(cmd, "找人", "找行人")) {
            return VoiceCommandIntent.SearchSemanticTarget(TargetSearchCategory.PEDESTRIAN) to "正在寻找行人"
        }
        if (containsAny(cmd, "找路障", "找施工")) {
            return VoiceCommandIntent.SearchSemanticTarget(TargetSearchCategory.CAUTION_OBSTACLE) to "正在寻找路障"
        }
        if (containsAny(cmd, "找椅子", "找座位", "找桌子")) {
            return VoiceCommandIntent.SearchSemanticTarget(TargetSearchCategory.SEAT_OR_TABLE) to "正在寻找桌椅"
        }

        // 7. 4-Tier Visual / Guidance Mode Switching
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

        // 8. Bioptic Zoom & Binarization + Magnifier Control
        if (containsAny(cmd, "二值化", "反色字", "去噪读字")) {
            return VoiceCommandIntent.SetBiopticFilter(BiopticFilterMode.ADAPTIVE_BINARIZED) to "二值化高对比阅读"
        }
        if (containsAny(cmd, "放大两倍", "2倍放大", "二倍放大")) {
            return VoiceCommandIntent.SetBiopticZoom(2) to "双焦点2倍放大"
        }
        if (containsAny(cmd, "放大四倍", "4倍放大", "四倍放大")) {
            return VoiceCommandIntent.SetBiopticZoom(4) to "双焦点4倍放大"
        }
        if (containsAny(cmd, "放大六倍", "6倍放大", "六倍放大")) {
            return VoiceCommandIntent.SetBiopticZoom(6) to "双焦点6倍放大"
        }
        if (containsAny(cmd, "关闭放大", "退出放大", "收起放大镜")) {
            return VoiceCommandIntent.ToggleMagnifier(false) to "放大镜已关"
        }
        if (containsAny(cmd, "开启放大", "打开放大", "放大镜", "电子放大", "放大看", "双焦点")) {
            return VoiceCommandIntent.ToggleMagnifier(true) to "双焦点放大镜已开"
        }

        // 9. OCR Text Reading & Object Identification
        if (containsAny(cmd, "读字", "看字", "认字", "识别文字", "朗读文字", "朗读", "念一下", "写的什么", "读一下", "ocr")) {
            return VoiceCommandIntent.ReadTextOcr to "正在识读文字"
        }
        if (containsAny(cmd, "识物", "这是什么", "前面是什么东西", "识别物体", "识别物品", "看看这是啥")) {
            return VoiceCommandIntent.IdentifyObject to "正在识别物品"
        }

        // 10. Laser Rangefinder & Passage Width Ruler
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

        // 11. Immediate Road / Obstacle / Elevation Summary
        if (containsAny(cmd, "播报路况", "路况", "前面有什么", "前方情况", "周围有什么", "安全吗", "能走吗", "高差", "台阶", "播报")) {
            return VoiceCommandIntent.AnnounceRoadBrief to "播报路况"
        }

        // 12. Audio / Mute / Acoustic Profile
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

        // 13. Inspector Drawer & Demo Scene Switching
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
