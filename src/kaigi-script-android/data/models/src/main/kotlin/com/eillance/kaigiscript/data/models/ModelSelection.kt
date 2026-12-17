package com.eillance.kaigiscript.data.models

enum class AsrQuality {
    ACCURATE,
    FAST,
    ULTRA_FAST,
}

enum class DenoiseChoice {
    AUTO,
    OFF,
    GTCRN_VAD,
    GTCRN_FULL,
    DPDFNET,
}

data class TranslationStep(
    val pkg: ModelPackage,
    val sourceLanguage: String,
    val targetLanguage: String,
)

data class TranslationRoute(
    val steps: List<TranslationStep>,
) {
    val packages: List<ModelPackage> get() = steps.map { it.pkg }.distinctBy { it.id }
}

/**
 * Resolves the concrete models for each language and user setting (ADR-0004, ADR-0005).
 */
object ModelSelection {

    const val VAD_ID = "silero-vad"
    const val GTCRN_ID = "gtcrn"
    const val DPDFNET_ID = "dpdfnet2"
    const val DEFAULT_SPEAKER_ID = "campplus"
    const val MULTILINGUAL_TRANSLATOR_ID = "m2m100-418m"

    fun availableQualities(catalog: ModelCatalog, languageCode: String): List<AsrQuality> {
        val lang = normalize(languageCode)
        val qualities = mutableListOf(AsrQuality.ACCURATE, AsrQuality.FAST)
        if (lang == "ja" && catalog.find("reazon-ja-en") != null) {
            qualities += AsrQuality.ULTRA_FAST
        }
        return qualities
    }

    fun recognizer(catalog: ModelCatalog, languageCode: String, quality: AsrQuality): ModelPackage {
        val lang = normalize(languageCode)
        val preferredId = when (lang) {
            "ja" -> when (quality) {
                AsrQuality.ACCURATE -> "parakeet-ja"
                AsrQuality.FAST -> "sensevoice-small"
                AsrQuality.ULTRA_FAST -> "reazon-ja-en"
            }
            "ru" -> when (quality) {
                AsrQuality.ACCURATE -> "gigaam-v3-ru"
                AsrQuality.FAST, AsrQuality.ULTRA_FAST -> "whisper-base"
            }
            "en", "zh", "ko" -> when (quality) {
                AsrQuality.ACCURATE -> "whisper-small"
                AsrQuality.FAST, AsrQuality.ULTRA_FAST -> "sensevoice-small"
            }
            else -> when (quality) {
                AsrQuality.ACCURATE -> "whisper-small"
                AsrQuality.FAST, AsrQuality.ULTRA_FAST -> "whisper-base"
            }
        }
        return catalog.find(preferredId)
            ?: catalog.ofKind(ModelKind.RECOGNIZER).firstOrNull { lang in it.languages }
            ?: throw NoSuchElementException("No speech recognizer available for language '$lang'")
    }

    fun denoiser(catalog: ModelCatalog, choice: DenoiseChoice): ModelPackage? = when (choice) {
        DenoiseChoice.OFF -> null
        DenoiseChoice.AUTO, DenoiseChoice.GTCRN_VAD, DenoiseChoice.GTCRN_FULL -> catalog.require(GTCRN_ID)
        DenoiseChoice.DPDFNET -> catalog.require(DPDFNET_ID)
    }

    fun speakerModel(catalog: ModelCatalog, modelId: String): ModelPackage =
        catalog.find(modelId)?.takeIf { it.kind == ModelKind.SPEAKER_EMBEDDING }
            ?: catalog.require(DEFAULT_SPEAKER_ID)

    fun translationRoute(
        catalog: ModelCatalog,
        sourceLanguage: String,
        targetLanguage: String,
        preferMultilingual: Boolean,
    ): TranslationRoute {
        val from = normalize(sourceLanguage)
        val to = normalize(targetLanguage)
        if (from == to) return TranslationRoute(emptyList())

        val multilingual = catalog.find(MULTILINGUAL_TRANSLATOR_ID)
            ?.takeIf { it.multilingual && from in it.languages && to in it.languages }
        if (preferMultilingual && multilingual != null) {
            return TranslationRoute(listOf(TranslationStep(multilingual, from, to)))
        }

        val translators = catalog.ofKind(ModelKind.TRANSLATOR).filterNot { it.multilingual }
        val direct = translators.firstOrNull { it.languages == listOf(from, to) }
        if (direct != null) {
            return TranslationRoute(listOf(TranslationStep(direct, from, to)))
        }

        if (from != "en" && to != "en") {
            val toEn = translators.firstOrNull { it.languages == listOf(from, "en") }
            val fromEn = translators.firstOrNull { it.languages == listOf("en", to) }
            if (toEn != null && fromEn != null) {
                return TranslationRoute(
                    listOf(
                        TranslationStep(toEn, from, "en"),
                        TranslationStep(fromEn, "en", to),
                    ),
                )
            }
        }

        if (multilingual != null) {
            return TranslationRoute(listOf(TranslationStep(multilingual, from, to)))
        }
        throw NoSuchElementException("No translation route available for $from -> $to")
    }

    fun requiredPackages(
        catalog: ModelCatalog,
        sourceLanguage: String,
        asrQuality: AsrQuality,
        denoiseChoice: DenoiseChoice,
        speakerIdEnabled: Boolean,
        speakerModelId: String,
        autoTranslate: Boolean,
        targetLanguage: String,
        preferMultilingualTranslator: Boolean,
    ): List<ModelPackage> {
        val result = LinkedHashMap<String, ModelPackage>()
        fun add(pkg: ModelPackage) {
            result.putIfAbsent(pkg.id, pkg)
        }
        add(catalog.require(VAD_ID))
        denoiser(catalog, denoiseChoice)?.let(::add)
        add(recognizer(catalog, sourceLanguage, asrQuality))
        if (speakerIdEnabled) {
            add(speakerModel(catalog, speakerModelId))
        }
        if (autoTranslate) {
            translationRoute(catalog, sourceLanguage, targetLanguage, preferMultilingualTranslator)
                .packages
                .forEach(::add)
        }
        return result.values.toList()
    }

    private fun normalize(code: String): String =
        code.trim().lowercase().substringBefore('-').substringBefore('_')
}
