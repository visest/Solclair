package com.blindassist.adapter.pico

/** Short OCR identifiers are dictated one digit at a time. Keep the visible transcript
 * verbatim, and leave distances, prices with units and ordinary sentences to the TTS engine. */
internal fun spokenIdentifier(text: String): String {
    val body = text.substringAfter('，')
    if (body.length !in 1..20 || !body.any { it.isDigit() } ||
        body.any { !it.isDigit() && it !in 'A'..'Z' && it !in 'a'..'z' && it !in "-－−.．/ " }
    ) return text
    val prefix = text.removeSuffix(body)
    val tokens = body.trim().mapIndexedNotNull { index, c ->
        when {
            c.isDigit() -> "零一二三四五六七八九"[c.digitToInt()].toString()
            c in "-－−" -> if (index == 0) "负" else "横杠"
            c in ".．" -> "点"
            c == '/' -> "斜杠"
            c.isWhitespace() -> null
            else -> c.toString()
        }
    }
    return prefix + tokens.joinToString(" ")
}
