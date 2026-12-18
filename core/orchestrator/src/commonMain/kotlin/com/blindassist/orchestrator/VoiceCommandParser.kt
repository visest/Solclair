package com.blindassist.orchestrator

import com.blindassist.contracts.AcousticProfile
import com.blindassist.contracts.AssistUserTier
import com.blindassist.contracts.BiopticFilterMode
import com.blindassist.contracts.ClinicalColorProfile
import com.blindassist.contracts.DimmingGlarePreset
import com.blindassist.contracts.LowVisionSubType
import com.blindassist.contracts.ObstacleSensitivityTier
import com.blindassist.contracts.TargetSearchCategory
import com.blindassist.contracts.VisionImpairmentSimMode
import com.blindassist.contracts.VoiceTriggerSource

sealed interface VoiceCommandIntent {
    data class SwitchTier(val tier: AssistUserTier) : VoiceCommandIntent
    data class SwitchClinicalColor(val profile: ClinicalColorProfile?) : VoiceCommandIntent
    data class SwitchLowVisionSubType(val subType: LowVisionSubType) : VoiceCommandIntent
    data class SetObstacleSensitivity(val tier: ObstacleSensitivityTier) : VoiceCommandIntent
    data class AdjustDimmingGlare(val preset: DimmingGlarePreset? = null, val stepDelta: Int = 0) : VoiceCommandIntent
    data class SetBiopticFilter(val mode: BiopticFilterMode) : VoiceCommandIntent
    data class SetBiopticZoom(val zoomFactor: Int) : VoiceCommandIntent
    data class SearchSemanticTarget(
        val category: TargetSearchCategory?,
        val side: SceneSide = SceneSide.ANY,
    ) : VoiceCommandIntent
    data class Inspect(val query: SceneQuestion) : VoiceCommandIntent
    data object StopInspection : VoiceCommandIntent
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
    data class ChangeSpeechRate(val percent: Int? = null, val steps: Int = 0) : VoiceCommandIntent
    data class SetVoiceMuted(val muted: Boolean) : VoiceCommandIntent
    data class SetAcousticProfile(val profile: AcousticProfile) : VoiceCommandIntent
    data class SetInspectorOpen(val open: Boolean) : VoiceCommandIntent
    data class SetControlMenuOpen(val open: Boolean) : VoiceCommandIntent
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

        val directAllowed = source != VoiceTriggerSource.WAKE_WORD || commandWindowActive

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
        SpeechRateCommands.parse(cmd)?.let { return it to "播报语速" }
        if (cmd.startsWith("语速") || cmd.startsWith("把语速")) return null

        // 1. Navigation stop (check before start)
        if (containsAny(cmd, "停止导航", "结束导航", "取消导航", "退出导航", "关闭导航", "stopnav")) {
            return VoiceCommandIntent.StopNavigation to "导航已停止"
        }

        if (cmd in setOf("停", "停下", "停止", "取消", "算了", "别读了", "别念了", "别念", "别读", "不用读了", "收起来", "停止朗读", "停止读字", "停止识别", "停止播报", "收起", "停一下")) {
            return VoiceCommandIntent.StopInspection to "已停止"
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
                if (dest.isEmpty()) return null
                return VoiceCommandIntent.StartNavigation(dest) to "导航去$dest"
            }
        }
        if (containsAny(cmd, "开始导航", "启动导航", "打开导航", "路线播报")) {
            return null // Starting a real route requires an explicit destination.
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

        if (containsAny(cmd, "取消找", "停止找", "退出找", "不找了", "停止搜索", "取消搜索", "显示全部")) {
            return VoiceCommandIntent.SearchSemanticTarget(null) to "已停止查找"
        }
        val ordinal = ordinal(cmd)
        if (cmd.contains("第") && ordinal == null) return null
        val fromRight = ordinal != null && containsAny(cmd, "从右", "右起", "右数")
        val side = when {
            fromRight || ordinal != null && containsAny(cmd, "从左", "左起", "左数") -> SceneSide.ANY
            containsAny(cmd, "左边", "左侧", "左面", "左前", "左手边", "最左", "从左") -> SceneSide.LEFT
            containsAny(cmd, "右边", "右侧", "右面", "右前", "右手边", "最右", "从右") -> SceneSide.RIGHT
            containsAny(cmd, "中间", "正前", "中央") -> SceneSide.CENTER
            else -> SceneSide.ANY
        }
        if (containsAny(cmd, "找", "搜索", "在哪", "在哪里", "看红绿灯") && ordinal == null) {
            val category = when {
                containsAny(cmd, "门牌", "号码", "数字", "牌子") -> null
                containsAny(cmd, "出口", "门") -> TargetSearchCategory.EXIT_OR_DOOR
                containsAny(cmd, "楼梯", "台阶", "路沿") -> TargetSearchCategory.STAIRS_OR_STEP
                containsAny(cmd, "红绿灯", "信号灯") -> TargetSearchCategory.TRAFFIC_SIGNAL
                containsAny(cmd, "斑马线", "人行横道") -> TargetSearchCategory.CROSSWALK
                containsAny(cmd, "人", "行人") -> TargetSearchCategory.PEDESTRIAN
                containsAny(cmd, "路障", "施工") -> TargetSearchCategory.CAUTION_OBSTACLE
                containsAny(cmd, "椅子", "座位", "桌子") -> TargetSearchCategory.SEAT_OR_TABLE
                else -> null
            }
            if (category != null) {
                return VoiceCommandIntent.SearchSemanticTarget(category, side) to "正在找${category.labelZh}"
            }
        }

        // 6. Obstacle Sensitivity & Background Dimming / Anti-Glare Presets
        if (containsAny(cmd, "室内紧凑", "紧凑避障", "减少误报", "灵敏度低", "调低灵敏度", "近一点再报")) {
            return VoiceCommandIntent.SetObstacleSensitivity(ObstacleSensitivityTier.INDOOR_COMPACT) to "避障室内紧凑1.3米"
        }
        if (containsAny(cmd, "标准灵敏度", "标准避障", "默认灵敏度", "正常灵敏度")) {
            return VoiceCommandIntent.SetObstacleSensitivity(ObstacleSensitivityTier.STANDARD) to "避障标准距离2米"
        }
        if (containsAny(cmd, "开阔早报", "室外避障", "灵敏一点", "提高灵敏度", "调高灵敏度", "早点提醒")) {
            return VoiceCommandIntent.SetObstacleSensitivity(ObstacleSensitivityTier.OUTDOOR_EARLY) to "避障开阔早报2.8米"
        }
        if (containsAny(cmd, "防眩柔光", "防眩模式", "柔光模式", "防刺眼")) {
            return VoiceCommandIntent.AdjustDimmingGlare(preset = DimmingGlarePreset.ANTI_GLARE_SOFT) to "已开启防眩柔光"
        }
        if (containsAny(cmd, "再暗一点", "压暗一点", "更暗一点", "加深压暗", "提高对比度")) {
            return VoiceCommandIntent.AdjustDimmingGlare(stepDelta = 1) to "已加深背景压暗"
        }
        if (containsAny(cmd, "亮一点", "压暗轻一点", "浅一点", "降低压暗")) {
            return VoiceCommandIntent.AdjustDimmingGlare(stepDelta = -1) to "已减轻背景压暗"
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
        val enlargeText = containsAny(cmd, "放大", "看清") && containsAny(
            cmd, "字", "牌", "号", "编号", "价格", "数字", "价签",
        )
        if (!enlargeText && containsAny(cmd, "开启放大", "打开放大", "放大镜", "电子放大", "放大看", "双焦点")) {
            return VoiceCommandIntent.ToggleMagnifier(true) to "双焦点放大镜已开"
        }

        val pointed = containsAny(cmd, "我指", "指着", "所指", "手指", "指向", "指的")
        val kind = when {
            containsAny(cmd, "什么灯", "啥灯", "信号灯", "红绿灯", "灯什么颜色", "灯是什么颜色", "是红灯", "是绿灯") ->
                SceneQuestion.Kind.SIGNAL
            containsAny(cmd, "数字", "号码", "门牌号", "几号", "多少钱", "价格", "价签", "几点", "几路", "车牌", "编号") ->
                SceneQuestion.Kind.NUMBER
            enlargeText || containsAny(cmd, "的字", "读", "门牌", "认字", "看字", "牌子", "牌上", "文字", "写的", "写着", "写了", "念", "招牌", "ocr") ->
                SceneQuestion.Kind.TEXT
            containsAny(cmd, "多远", "距离", "测距") && (pointed || side != SceneSide.ANY) ->
                SceneQuestion.Kind.DISTANCE
            containsAny(cmd, "什么", "是啥", "识别", "识物", "看看", "认一下") ->
                SceneQuestion.Kind.OBJECT
            else -> null
        }
        if (kind != null && (pointed || side != SceneSide.ANY || ordinal != null ||
                kind == SceneQuestion.Kind.SIGNAL || kind == SceneQuestion.Kind.NUMBER)
        ) {
            return VoiceCommandIntent.Inspect(SceneQuestion(kind, side, pointed, ordinal, fromRight)) to "正在辨认"
        }

        // 9. OCR Text Reading & Object Identification
        if (kind == SceneQuestion.Kind.TEXT || containsAny(cmd, "读字", "看字", "认字", "识别文字", "朗读文字", "朗读", "念一下", "写的什么", "读一下", "ocr")) {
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
        if (cmd == "暂停播报" || cmd == "恢复播报") return VoiceCommandIntent.SetVoiceMuted(cmd == "暂停播报") to
            if (cmd == "暂停播报") "已静音" else "声音已开启"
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

        // 13. Control Menu, Inspector Drawer & Demo Scene Switching
        if (containsAny(cmd, "关闭菜单", "收起菜单", "隐藏菜单", "关闭控制", "收起控制", "隐藏控制", "关闭底栏", "收起底栏")) {
            return VoiceCommandIntent.SetControlMenuOpen(false) to "控制已收起"
        }
        if (containsAny(cmd, "打开菜单", "呼出菜单", "显示菜单", "展开菜单", "打开控制", "呼出控制", "显示控制", "展开控制", "打开底栏", "呼出底栏")) {
            return VoiceCommandIntent.SetControlMenuOpen(true) to "控制已打开"
        }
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

    private fun ordinal(text: String): Int? {
        val suffix = text.substringAfter("第", "")
        if (suffix.getOrNull(1)?.let { it.isDigit() || it == '十' } == true) return null
        val number = suffix.firstOrNull() ?: return null
        return number.digitToIntOrNull()?.takeIf { it > 0 }
            ?: ("一二三四五六七八九".indexOf(number) + 1).takeIf { it > 0 }
    }

    private fun containsAny(text: String, vararg keywords: String): Boolean =
        keywords.any { text.contains(it) }
}
