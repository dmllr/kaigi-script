package com.eillance.kaigiscript.data.models

import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ModelSelectionTest {

    private val catalog: ModelCatalog by lazy {
        val path = Path.of(requireNotNull(System.getProperty("kaigiscript.catalog")))
        ModelCatalog.parse(path.readText())
    }

    @Test
    fun japaneseUsesExactAudioExperimentsModels() {
        assertEquals("parakeet-ja", ModelSelection.recognizer(catalog, "ja", AsrQuality.ACCURATE).id)
        assertEquals("sensevoice-small", ModelSelection.recognizer(catalog, "ja", AsrQuality.FAST).id)
        assertEquals("reazon-ja-en", ModelSelection.recognizer(catalog, "ja", AsrQuality.ULTRA_FAST).id)
        assertEquals(
            listOf(AsrQuality.ACCURATE, AsrQuality.FAST, AsrQuality.ULTRA_FAST),
            ModelSelection.availableQualities(catalog, "ja"),
        )
    }

    @Test
    fun otherMajorLanguagesUseEducatedGuessAccurateAndFast() {
        // English, Chinese, Korean: Whisper Small for Accurate, SenseVoice Small for Fast
        for (code in listOf("en", "zh", "ko")) {
            assertEquals("whisper-small", ModelSelection.recognizer(catalog, code, AsrQuality.ACCURATE).id)
            assertEquals("sensevoice-small", ModelSelection.recognizer(catalog, code, AsrQuality.FAST).id)
            assertEquals(
                listOf(AsrQuality.ACCURATE, AsrQuality.FAST),
                ModelSelection.availableQualities(catalog, code),
            )
        }
        // Russian: GigaAM v3 Accurate, Whisper Base Fast
        assertEquals("gigaam-v3-ru", ModelSelection.recognizer(catalog, "ru", AsrQuality.ACCURATE).id)
        assertEquals("whisper-base", ModelSelection.recognizer(catalog, "ru", AsrQuality.FAST).id)
        // Other European / world languages: Whisper Small Accurate, Whisper Base Fast
        for (code in listOf("de", "fr", "es", "it", "pt", "uk", "nl", "pl", "hi", "ar", "id", "vi", "tr")) {
            assertEquals("whisper-small", ModelSelection.recognizer(catalog, code, AsrQuality.ACCURATE).id)
            assertEquals("whisper-base", ModelSelection.recognizer(catalog, code, AsrQuality.FAST).id)
        }
    }

    @Test
    fun translationRoutePrefersDirectThenPivotThenMultilingual() {
        // Direct pair
        val jaToEn = ModelSelection.translationRoute(catalog, "ja", "en", preferMultilingual = false)
        assertEquals(listOf("opus-mt-ja-en"), jaToEn.steps.map { it.pkg.id })

        // Pivot through English when both directions have OPUS-MT
        val jaToDe = ModelSelection.translationRoute(catalog, "ja", "de", preferMultilingual = false)
        assertEquals(listOf("opus-mt-ja-en", "opus-mt-en-de"), jaToDe.steps.map { it.pkg.id })

        // Fallback to M2M100 when language lacks OPUS-MT pair
        val jaToZh = ModelSelection.translationRoute(catalog, "ja", "zh", preferMultilingual = false)
        assertEquals(listOf("m2m100-418m"), jaToZh.steps.map { it.pkg.id })

        // Explicit M2M100 higher-quality mode uses single direct step
        val jaToDeLarge = ModelSelection.translationRoute(catalog, "ja", "de", preferMultilingual = true)
        assertEquals(listOf("m2m100-418m"), jaToDeLarge.steps.map { it.pkg.id })

        // Same language needs no translation models
        val jaToJa = ModelSelection.translationRoute(catalog, "ja", "ja", preferMultilingual = false)
        assertTrue(jaToJa.steps.isEmpty())
    }

    @Test
    fun requiredPackagesReflectSettings() {
        val base = ModelSelection.requiredPackages(
            catalog = catalog,
            sourceLanguage = "ja",
            asrQuality = AsrQuality.ACCURATE,
            denoiseChoice = DenoiseChoice.AUTO,
            speakerIdEnabled = true,
            speakerModelId = "campplus",
            autoTranslate = false,
            targetLanguage = "en",
            preferMultilingualTranslator = false,
        ).map { it.id }
        assertEquals(listOf("silero-vad", "gtcrn", "parakeet-ja", "campplus"), base)

        val withDpdfAndTranslate = ModelSelection.requiredPackages(
            catalog = catalog,
            sourceLanguage = "ja",
            asrQuality = AsrQuality.FAST,
            denoiseChoice = DenoiseChoice.DPDFNET,
            speakerIdEnabled = false,
            speakerModelId = "campplus",
            autoTranslate = true,
            targetLanguage = "de",
            preferMultilingualTranslator = false,
        ).map { it.id }
        assertEquals(
            listOf("silero-vad", "dpdfnet2", "sensevoice-small", "opus-mt-ja-en", "opus-mt-en-de"),
            withDpdfAndTranslate,
        )

        val offDenoiser = ModelSelection.denoiser(catalog, DenoiseChoice.OFF)
        assertEquals(null, offDenoiser)
        assertEquals("gtcrn", ModelSelection.denoiser(catalog, DenoiseChoice.GTCRN_VAD)?.id)
        assertEquals("gtcrn", ModelSelection.denoiser(catalog, DenoiseChoice.GTCRN_FULL)?.id)
        assertEquals("eres2netv2", ModelSelection.speakerModel(catalog, "eres2netv2").id)
        assertEquals("campplus", ModelSelection.speakerModel(catalog, "unknown-id").id)
        assertEquals("campplus", ModelSelection.speakerModel(catalog, "gtcrn").id)

        // Direct English -> Hindi and Hindi -> Japanese pivot
        val enToHi = ModelSelection.translationRoute(catalog, "en", "hi", preferMultilingual = false)
        assertEquals(listOf("opus-mt-en-hi"), enToHi.packages.map { it.id })
        val zhToEn = ModelSelection.translationRoute(catalog, "zh", "en", preferMultilingual = false)
        assertEquals(listOf("m2m100-418m"), zhToEn.packages.map { it.id })
    }

    @Test
    fun throwsForUnsupportedLanguageWithoutModels() {
        val empty = ModelCatalog(1, emptyList())
        kotlin.test.assertFailsWith<NoSuchElementException> {
            ModelSelection.recognizer(empty, "xx", AsrQuality.ACCURATE)
        }
        kotlin.test.assertFailsWith<NoSuchElementException> {
            ModelSelection.translationRoute(empty, "xx", "yy", preferMultilingual = false)
        }
        assertEquals(listOf(AsrQuality.ACCURATE, AsrQuality.FAST), ModelSelection.availableQualities(empty, "ja"))
        assertEquals("sensevoice-small", ModelSelection.recognizer(catalog, "en", AsrQuality.ULTRA_FAST).id)
        assertEquals("whisper-base", ModelSelection.recognizer(catalog, "ru", AsrQuality.ULTRA_FAST).id)
        assertEquals("whisper-base", ModelSelection.recognizer(catalog, "de", AsrQuality.ULTRA_FAST).id)
    }
}
