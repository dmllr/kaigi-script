package com.eillance.kaigiscript.core.pipeline

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TranslationAndExportTest {

    @Test
    fun splitsSentencesAndNormalizesJapaneseSpacing() {
        assertEquals(listOf("Hello world.", "How are you?"), SentenceSplitter.split("Hello world. How are you?"))
        assertEquals(listOf("こんにちは。", "元気ですか？"), SentenceSplitter.split("こんにちは。元気ですか？"))
        assertEquals(emptyList(), SentenceSplitter.split("   "))

        assertEquals(
            "最寄りの駅はどこだ？",
            TargetTextNormalizer.normalize("ja", "最寄り の 駅 は どこ だ ?"),
        )
        assertEquals(
            "Hello, world!",
            TargetTextNormalizer.normalize("en", "  Hello,   world!  "),
        )
    }

    @Test
    fun pivotingTranslatorRunsDirectAndTwoHopRoutes() {
        val direct = TextTranslator { text, src, dst -> "[$src->$dst:$text]" }
        val translator = PivotingTranslator(direct)
        assertEquals("Same text", translator.translate("Same text", "ja", "ja"))
        assertEquals("", translator.translate("   ", "ja", "en"))

        val directOut = translator.translate("Hello. World!", "en", "de", pivotThroughEnglish = false)
        assertEquals("[en->de:Hello.] [en->de:World!]", directOut)

        val pivotOut = translator.translate("こんにちは。", "ja", "de", pivotThroughEnglish = true)
        assertEquals("[en->de:[ja->en:こんにちは。]]", pivotOut)

        val jaJoin = translator.translate("One. Two.", "en", "ja", pivotThroughEnglish = false)
        assertEquals("[en->ja:One.][en->ja:Two.]", jaJoin)
        assertEquals("你好！", TargetTextNormalizer.normalize("zh", "你 好 !"))
    }

    @Test
    fun exporterFormatsOriginalTranslatedAndBilingualScripts() {
        val utterances = listOf(
            TranscriptUtterance(
                id = 1,
                startSec = 5f,
                endSec = 8f,
                speakerIndex = 0,
                originalText = "おはようございます。",
                translatedText = "Good morning.",
            ),
            TranscriptUtterance(
                id = 2,
                startSec = 65f,
                endSec = 70f,
                speakerIndex = 1,
                originalText = "会議を始めましょう。",
                translatedText = null,
            ),
            TranscriptUtterance(
                id = 3,
                startSec = 3665f,
                endSec = 3670f,
                speakerIndex = -1,
                originalText = "Quote \"a\"\\b\nc\rd\te",
                translatedText = "",
            ),
        )
        val names = mapOf(0 to "Alice", 1 to "  ")

        val orig = TranscriptExporter.formatText(utterances, names, ExportScriptMode.ORIGINAL, defaultSpeakerPrefix = "Speaker")
        assertTrue(orig.contains("[00:00:05] Alice: おはようございます。"))
        assertTrue(orig.contains("[00:01:05] Speaker 2: 会議を始めましょう。"))
        assertTrue(orig.contains("[01:01:05] Speaker: Quote"))

        val trans = TranscriptExporter.formatText(utterances, names, ExportScriptMode.TRANSLATED, defaultSpeakerPrefix = "Speaker")
        assertTrue(trans.contains("[00:00:05] Alice: Good morning."))
        assertTrue(trans.contains("[00:01:05] Speaker 2: 会議を始めましょう。"))

        val both = TranscriptExporter.formatText(utterances, names, ExportScriptMode.BILINGUAL, defaultSpeakerPrefix = "Speaker")
        assertTrue(both.contains("[00:00:05] Alice: おはようございます。\n  -> Good morning."))

        val jsonl = TranscriptExporter.formatJsonl(utterances, names, defaultSpeakerPrefix = "Speaker")
        assertTrue(jsonl.contains("\"speaker\":\"Alice\""))
        assertTrue(jsonl.contains("\"translated\":\"Good morning.\""))
        assertTrue(jsonl.contains("\\\"a\\\"\\\\b\\nc\\rd\\te"))
    }
}
