package com.eillance.kaigiscript.data.models

enum class ScriptFamily {
    LATIN,
    JAPANESE,
    HAN,
    HANGUL,
    CYRILLIC,
    DEVANAGARI,
    ARABIC,
}

data class LanguageInfo(
    val code: String,
    val englishName: String,
    val nativeName: String,
    val script: ScriptFamily,
)

/** Major world languages supported by Kaigi Script (ADR-0004). */
object LanguageRegistry {
    val all: List<LanguageInfo> = listOf(
        LanguageInfo("ja", "Japanese", "日本語", ScriptFamily.JAPANESE),
        LanguageInfo("en", "English", "English", ScriptFamily.LATIN),
        LanguageInfo("zh", "Chinese", "中文", ScriptFamily.HAN),
        LanguageInfo("ko", "Korean", "한국어", ScriptFamily.HANGUL),
        LanguageInfo("es", "Spanish", "Español", ScriptFamily.LATIN),
        LanguageInfo("fr", "French", "Français", ScriptFamily.LATIN),
        LanguageInfo("de", "German", "Deutsch", ScriptFamily.LATIN),
        LanguageInfo("it", "Italian", "Italiano", ScriptFamily.LATIN),
        LanguageInfo("pt", "Portuguese", "Português", ScriptFamily.LATIN),
        LanguageInfo("ru", "Russian", "Русский", ScriptFamily.CYRILLIC),
        LanguageInfo("uk", "Ukrainian", "Українська", ScriptFamily.CYRILLIC),
        LanguageInfo("nl", "Dutch", "Nederlands", ScriptFamily.LATIN),
        LanguageInfo("pl", "Polish", "Polski", ScriptFamily.LATIN),
        LanguageInfo("hi", "Hindi", "हिन्दी", ScriptFamily.DEVANAGARI),
        LanguageInfo("ar", "Arabic", "العربية", ScriptFamily.ARABIC),
        LanguageInfo("id", "Indonesian", "Bahasa Indonesia", ScriptFamily.LATIN),
        LanguageInfo("vi", "Vietnamese", "Tiếng Việt", ScriptFamily.LATIN),
        LanguageInfo("tr", "Turkish", "Türkçe", ScriptFamily.LATIN),
    )

    private val byCodeMap: Map<String, LanguageInfo> = all.associateBy { it.code }

    fun byCode(rawCode: String): LanguageInfo? {
        val normalized = rawCode.trim().lowercase().substringBefore('-').substringBefore('_')
        if (normalized.isEmpty()) return null
        return byCodeMap[normalized]
    }
}
