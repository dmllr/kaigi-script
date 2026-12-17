package com.eillance.kaigiscript.core.pipeline

fun interface TextTranslator {
    fun translate(text: String, sourceLanguage: String, targetLanguage: String): String
}

object SentenceSplitter {
    private val BOUNDARY = Regex("(?<=[.!?。！？])\\s*")

    fun split(text: String): List<String> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return emptyList()
        return BOUNDARY.split(trimmed).map { it.trim() }.filter { it.isNotEmpty() }
    }
}

object TargetTextNormalizer {
    private val MULTI_SPACE = Regex("\\s+")
    private val CJK_SPACE = Regex("(?<=[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}、。「」！？])\\s+(?=[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}、。「」！？])")
    private val SPACE_BEFORE_JA_PUNCT = Regex("\\s+([、。！？.,!?])")

    fun normalize(targetLanguage: String, raw: String): String {
        val collapsed = MULTI_SPACE.replace(raw.trim(), " ")
        if (targetLanguage != "ja" && targetLanguage != "zh") return collapsed
        var out = collapsed
            .replace("?", "？")
            .replace("!", "！")
        out = SPACE_BEFORE_JA_PUNCT.replace(out, "$1")
        out = CJK_SPACE.replace(out, "")
        return out
    }
}

class PivotingTranslator(
    private val direct: TextTranslator,
) {
    fun translate(
        text: String,
        sourceLanguage: String,
        targetLanguage: String,
        pivotThroughEnglish: Boolean = false,
    ): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || sourceLanguage == targetLanguage) return trimmed
        val sentences = SentenceSplitter.split(trimmed)
        val translated = sentences.map { sentence ->
            val step = if (pivotThroughEnglish && sourceLanguage != "en" && targetLanguage != "en") {
                val en = direct.translate(sentence, sourceLanguage, "en")
                direct.translate(en, "en", targetLanguage)
            } else {
                direct.translate(sentence, sourceLanguage, targetLanguage)
            }
            TargetTextNormalizer.normalize(targetLanguage, step)
        }
        val joiner = if (targetLanguage == "ja" || targetLanguage == "zh") "" else " "
        return translated.joinToString(joiner)
    }
}
