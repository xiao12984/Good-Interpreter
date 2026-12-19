package com.example.translate

data class InterpretationDirection(val source: String, val target: String, val automatic: Boolean = false) {
    val requiredPacks: Set<String>
        get() = if (automatic) setOf("zh") else if (source == target) emptySet()
        else setOf(source, target) - "en"
}

data class InterpretationSession(val id: String, val direction: InterpretationDirection)

/** Conservative, on-device routing. Digits, acronyms, and single names cannot decide a direction alone. */
internal fun chineseEnglishEvidence(text: String, heard: String? = null): String? {
    // Do not mistake Japanese kana, Hangul, etc. for an English/Chinese turn.
    if (text.codePoints().anyMatch { code ->
        Character.isLetter(code) && Character.UnicodeScript.of(code) !in
            listOf(Character.UnicodeScript.HAN, Character.UnicodeScript.LATIN, Character.UnicodeScript.COMMON)
    }) return null
    val han = text.codePoints().filter { Character.UnicodeScript.of(it) == Character.UnicodeScript.HAN }.count().toInt()
    val words = Regex("[A-Za-z]+(?:['’][A-Za-z]+)?").findAll(text).map { it.value }.toList()
    val englishEvidence = words.count { it.any(Char::isLowerCase) }
    val latinLetters = words.sumOf { it.length }
    if (han == 0 && latinLetters == 0) return null
    val hint = heard?.trim('<', '>', '|')?.substringBefore('-')?.takeIf { it == "zh" || it == "en" }
    if (han >= 2 && englishEvidence <= 1) return "zh"
    if (hint == "zh" && han > 0 && englishEvidence < 3) return "zh"
    if (hint == "en" && han == 0 && latinLetters > 0) return "en"
    if (han > 0) {
        if (han >= 5 && englishEvidence <= 3) return "zh"
        if (han == 1 && englishEvidence >= 4) return "en"
        return null
    }
    if (englishEvidence >= 2 || words.singleOrNull()?.lowercase() in setOf("hello", "thanks", "yes", "no", "please", "sorry", "okay")) return "en"
    return null
}

/** Bounded per-utterance decision cache; delayed previews cannot change an earlier decision. */
internal class UtteranceDirectionRouter {
    private data class Decision(val language: String?, val isFinal: Boolean)
    private val decisions = LinkedHashMap<Pair<String?, Long>, Decision>()

    fun resolve(
        sessionId: String?, utteranceId: Long, text: String, languageHint: String?, isFinal: Boolean = false
    ): String? {
        val key = sessionId to utteranceId
        val previous = decisions[key]
        if (previous?.isFinal == true) return previous.language
        val candidate = chineseEnglishEvidence(text, languageHint)
        val chosen = if (isFinal) strongFinalLanguage(text, languageHint) ?: previous?.language ?: candidate
            else previous?.language ?: candidate
        if (chosen != null || isFinal) {
            decisions[key] = Decision(chosen, isFinal)
            if (decisions.size > 128) decisions.remove(decisions.keys.first())
        }
        return chosen
    }

    private fun strongFinalLanguage(text: String, heard: String?): String? {
        val evidence = chineseEnglishEvidence(text, heard)
        if (evidence == "zh" && text.count { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN } >= 3) return "zh"
        if (evidence == "en" && Regex("[A-Za-z]+").findAll(text).count() >= 3) return "en"
        return null
    }
}

internal fun sameCaptionText(original: String, translated: String): Boolean {
    fun comparable(text: String): String = text.replace(Regex("[\\p{Z}\\p{P}\\s]+"), "").lowercase(java.util.Locale.ROOT)
    return comparable(original) == comparable(translated)
}
