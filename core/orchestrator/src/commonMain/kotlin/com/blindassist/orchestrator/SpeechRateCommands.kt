package com.blindassist.orchestrator

import com.blindassist.contracts.SpeechRate
import com.blindassist.orchestrator.VoiceCommandIntent.ChangeSpeechRate
import kotlin.math.roundToInt

/** Match whole requests. A room number, a walking speed or "放大两倍" must never set the narrator's rate. */
internal object SpeechRateCommands {
    private val direction = Regex(
        "(?:把)?(?:语速|朗读速度|说话速度|播报速度|播报|朗读|说话|说|读|念|讲)?" +
            "(?:给我|调得|调|再|稍微|稍|放|加|变|得)?(快|慢)(?:一点儿?|些|一些|点儿?|一档|点点|点)?",
    )
    private val faster = setOf("加快语速", "提高语速", "语速加快", "语速太慢了", "说太慢了", "faster", "speakfaster", "speedup")
    private val slower = setOf("放慢语速", "降低语速", "语速放慢", "语速太快了", "说太快了", "slower", "speakslower", "slowdown")
    private val normal = setOf("恢复语速", "还原语速", "重置语速", "正常语速", "恢复正常语速", "恢复默认语速",
        "恢复原速", "恢复正常速度", "用正常语速", "语速正常", "语速恢复默认", "语速恢复正常", "normalspeed")
    private val current = setOf("语速", "当前语速", "当前语速是多少", "语速多少", "语速是多少", "语速几倍", "语速是几倍", "语速多少倍")
    private val exact = Regex(
        "(?:把)?(?:语速|朗读速度|说话速度|播报速度|用|speechrate)(?:调整|设置|设|调|改|换)?(?:为|到|成|是)?(.+)",
    )
    private val numeric = Regex("[0-9]{1,3}(?:[.][0-9]{1,2})?")
    private val chineseDigits = "零一二三四五六七八九"

    fun parse(text: String): ChangeSpeechRate? {
        val cmd = text.removeSuffix(".").removeSuffix("吧").removeSuffix("好吗")
        if (cmd in current) return ChangeSpeechRate()
        if (cmd in normal) return ChangeSpeechRate(percent = SpeechRate.NORMAL)
        if (cmd in faster) return ChangeSpeechRate(steps = 1)
        if (cmd in slower) return ChangeSpeechRate(steps = -1)
        direction.matchEntire(cmd)?.let {
            return ChangeSpeechRate(steps = if (it.groupValues[1] == "快") 1 else -1)
        }
        val raw = exact.matchEntire(cmd)?.groupValues?.get(1)
            ?: cmd.takeIf { it.endsWith("倍速") } ?: return null
        if (raw in setOf("正常", "正常速度", "原速", "默认", "原来")) return ChangeSpeechRate(SpeechRate.NORMAL)
        if (raw in setOf("一倍半", "一倍半速")) return ChangeSpeechRate(150)
        val percent = raw.startsWith("百分之") || raw.endsWith('%') || raw.endsWith('％')
        val input = raw.removePrefix("百分之").removeSuffix("%").removeSuffix("％")
            .removeSuffix("倍速").removeSuffix("倍")
            .replace('两', '二').replace('〇', '零').replace('点', '.').replace("半", "0.5")
        val number = buildString {
            for (ch in input) {
                val digit = chineseDigits.indexOf(ch)
                if (digit >= 0) append(digit) else append(ch)
            }
        }
        val value = when {
            numeric.matches(number) -> number.toDouble()
            percent -> spokenPercent(number)?.toDouble() ?: return null
            else -> return null
        }
        if (value <= 0 || !percent && value > 9) return null
        return ChangeSpeechRate((if (percent) value else value * 100).roundToInt())
    }

    private val percentWords = Regex("([12]百)?([1-9]?十)?0?([0-9])?")
    private fun spokenPercent(text: String): Int? {
        val (hundreds, tens, units) = percentWords.matchEntire(text)?.destructured ?: return null
        return (hundreds.firstOrNull()?.digitToInt() ?: 0) * 100 +
            (when (tens) { "" -> 0; "十" -> 1; else -> tens.first().digitToInt() }) * 10 +
            (units.toIntOrNull() ?: 0)
    }
}
