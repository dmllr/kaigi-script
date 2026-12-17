package com.eillance.kaigiscript.core.pipeline

import kotlin.test.Test
import kotlin.test.assertEquals

class TailRecoveryTest {

    @Test
    fun recoversDroppedTailWhenTailHasSpeechLevelEnergy() {
        var calls = 0
        val fake = SpeechRecognizer { samples, _ ->
            calls++
            if (calls == 1) {
                // Emits text only for the first 2 seconds of an 8-second segment
                RecognitionResult(text = "First part.", tokenStartsSec = listOf(0.2f, 1.5f))
            } else {
                RecognitionResult(text = "Second part.", tokenStartsSec = listOf(0.5f, 4.5f))
            }
        }
        val audio = FloatArray(8 * 16000) { 0.2f }
        val result = TailRecovery(fake).transcribe(audio, 16000)
        assertEquals(2, calls)
        assertEquals("First part. Second part.", result.text)
        assertEquals(4, result.tokenStartsSec.size)
        // Second part timestamps shifted by cut time (~1.8s)
        assertEquals(2.3f, result.tokenStartsSec[2], 0.05f)
    }

    @Test
    fun skipsQuietBackgroundTailBelowLevelGate() {
        var calls = 0
        val fake = SpeechRecognizer { _, _ ->
            calls++
            RecognitionResult(text = "Done.", tokenStartsSec = listOf(0.5f, 1.5f))
        }
        // Prefix at 0.3 amplitude, tail 20 dB quieter (0.03 amplitude) -> below -8 dB gate
        val audio = FloatArray(8 * 16000) { i -> if (i < 2 * 16000) 0.3f else 0.01f }
        val result = TailRecovery(fake).transcribe(audio, 16000)
        assertEquals(1, calls)
        assertEquals("Done.", result.text)
    }

    @Test
    fun respectsMaxDepthAndReturnsImmediatelyWhenCovered() {
        var calls = 0
        val alwaysEarly = SpeechRecognizer { _, _ ->
            calls++
            RecognitionResult(text = "A", tokenStartsSec = listOf(0.1f))
        }
        val audio = FloatArray(15 * 16000) { 0.2f }
        val res = TailRecovery(alwaysEarly, maxDepth = 2).transcribe(audio, 16000)
        assertEquals(3, calls)
        assertEquals("A A A", res.text)

        var coveredCalls = 0
        val covered = SpeechRecognizer { _, _ ->
            coveredCalls++
            RecognitionResult(text = "Full.", tokenStartsSec = listOf(0.2f, 4.5f))
        }
        val res2 = TailRecovery(covered).transcribe(FloatArray(5 * 16000) { 0.2f }, 16000)
        assertEquals(1, coveredCalls)
        assertEquals("Full.", res2.text)

        // Blank text, missing timestamps, and blank tail recovery return safely
        val blank = TailRecovery(SpeechRecognizer { _, _ -> RecognitionResult("", emptyList()) })
        assertEquals("", blank.transcribe(FloatArray(16000), 16000).text)
        val noTs = TailRecovery(SpeechRecognizer { _, _ -> RecognitionResult("Hi", emptyList()) })
        assertEquals("Hi", noTs.transcribe(FloatArray(8 * 16000) { 0.2f }, 16000).text)
        var tailCall = 0
        val emptyTail = TailRecovery(SpeechRecognizer { _, _ ->
            tailCall++
            if (tailCall == 1) RecognitionResult("Start", listOf(0.5f)) else RecognitionResult("  ", emptyList())
        })
        assertEquals("Start", emptyTail.transcribe(FloatArray(8 * 16000) { 0.2f }, 16000).text)
    }
}
