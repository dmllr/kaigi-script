package com.eillance.kaigiscript.core.pipeline

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MeetingPipelineTest {

    @Test
    fun processesLiveAudioWithAutoVolumeAutoDenoiseAndDualScripts() {
        var denoiserCalls = 0
        val fakeDenoiser = AudioDenoiser { samples ->
            denoiserCalls++
            samples.copyOf()
        }
        val fakeVad = VoiceProbability { window ->
            if (window.any { kotlin.math.abs(it) > 0.05f }) 0.9f else 0.05f
        }
        val fakeAsr = SpeechRecognizer { _, _ ->
            RecognitionResult("おはようございます。", listOf(0.1f, 0.8f))
        }
        val fakeSpeaker = SpeakerExtractor { floatArrayOf(1f, 0f, 0f) }
        val fakeTranslator = TextTranslator { text, src, dst ->
            assertEquals("ja", src)
            assertEquals("en", dst)
            "Good morning ($text)"
        }

        val pipeline = MeetingPipeline(
            config = PipelineConfig(
                sourceLanguage = "ja",
                targetLanguage = "en",
                autoVolume = true,
                autoDenoise = true,
                manualDenoiseMode = DenoiserMode.OFF,
                speakerIdEnabled = true,
                autoTranslate = true,
                useTailRecovery = false,
            ),
            vad = fakeVad,
            recognizer = fakeAsr,
            denoiser = fakeDenoiser,
            speakerExtractor = fakeSpeaker,
            translator = fakeTranslator,
        )

        // Feed 0.5s silence + 1.5s speech + 0.8s silence in 100ms chunks
        val chunks = mutableListOf<FloatArray>()
        repeat(5) { chunks += FloatArray(1600) }
        repeat(15) { chunks += FloatArray(1600) { 0.1f } }
        repeat(8) { chunks += FloatArray(1600) }

        val finals = mutableListOf<TranscriptUtterance>()
        val partials = mutableListOf<String>()
        for (chunk in chunks) {
            val step = pipeline.processChunk(chunk)
            step.partialText?.let { partials += it }
            finals += step.finalUtterances
        }
        finals += pipeline.finish()

        assertEquals(1, finals.size)
        val u = finals.single()
        assertEquals("おはようございます。", u.originalText)
        assertEquals("Good morning (おはようございます。)", u.translatedText)
        assertEquals(0, u.speakerIndex)
        assertTrue(partials.isNotEmpty(), "Expected at least one live partial")
        assertEquals(0, denoiserCalls, "Clean signal should keep auto denoiser off")
        assertNotNull(pipeline.telemetry())
        assertEquals(mapOf(1 to 0), pipeline.refineSpeakers())
        assertTrue(pipeline.processChunk(FloatArray(0)).finalUtterances.isEmpty())
    }

    @Test
    fun vadOnlyDenoiserAlignsMismatchedLengthAndPreservesAsrAudio() {
        var asrMaxAmplitude = 0f
        val fakeDenoiser = AudioDenoiser { samples ->
            // Return shorter attenuated array to verify alignLength + VAD-only routing
            FloatArray(samples.size - 10) { 0.01f }
        }
        val fakeVad = VoiceProbability { window ->
            if (window.any { kotlin.math.abs(it) > 0.005f }) 0.9f else 0.05f
        }
        val fakeAsr = SpeechRecognizer { samples, _ ->
            asrMaxAmplitude = samples.maxOf { kotlin.math.abs(it) }
            RecognitionResult("Clean ASR input", listOf(0.2f, 1.0f))
        }
        val pipeline = MeetingPipeline(
            config = PipelineConfig(
                sourceLanguage = "ja",
                targetLanguage = "ja",
                autoVolume = false,
                autoDenoise = false,
                manualDenoiseMode = DenoiserMode.GTCRN_VAD,
                speakerIdEnabled = false,
                autoTranslate = true,
                useTailRecovery = true,
            ),
            vad = fakeVad,
            recognizer = fakeAsr,
            denoiser = fakeDenoiser,
            translator = TextTranslator { t, _, _ -> t },
        )
        val finals = pipeline.processChunk(FloatArray(24000) { 0.5f }).finalUtterances +
            pipeline.processChunk(FloatArray(16000)).finalUtterances +
            pipeline.finish()
        assertEquals(1, finals.size)
        // ASR received original 0.5f amplitude, NOT the denoiser's 0.01f output
        assertTrue(asrMaxAmplitude > 0.4f, "Expected undenoised ASR audio, got $asrMaxAmplitude")
        assertNull(finals.single().translatedText)

        // Blank recognizer output and missing denoiser are handled cleanly
        val blankPipe = MeetingPipeline(
            config = PipelineConfig(autoVolume = true, autoDenoise = false, manualDenoiseMode = DenoiserMode.GTCRN_FULL, useTailRecovery = false),
            vad = fakeVad,
            recognizer = SpeechRecognizer { _, _ -> RecognitionResult("   ", emptyList()) },
            denoiser = null,
        )
        assertTrue(blankPipe.processChunk(FloatArray(100)).finalUtterances.isEmpty())
        assertTrue(blankPipe.processChunk(FloatArray(24000) { 0.5f }).finalUtterances.isEmpty())
        assertTrue(blankPipe.finish().isEmpty())
    }

    @Test
    fun respectsTogglesOffForAutoVolumeAutoDenoiseAndAutoTranslate() {
        var denoiserCalls = 0
        val fakeDenoiser = AudioDenoiser { samples ->
            denoiserCalls++
            samples.copyOf()
        }
        val fakeVad = VoiceProbability { window ->
            if (window.any { kotlin.math.abs(it) > 0.2f }) 0.9f else 0.05f
        }
        val fakeAsr = SpeechRecognizer { _, _ ->
            RecognitionResult("Hello team.", listOf(0.1f, 0.9f))
        }

        val pipeline = MeetingPipeline(
            config = PipelineConfig(
                sourceLanguage = "en",
                targetLanguage = "ja",
                autoVolume = false,
                autoDenoise = false,
                manualDenoiseMode = DenoiserMode.DPDFNET,
                speakerIdEnabled = false,
                autoTranslate = false,
                useTailRecovery = false,
            ),
            vad = fakeVad,
            recognizer = fakeAsr,
            denoiser = fakeDenoiser,
            speakerExtractor = null,
            translator = null,
        )

        val speech = FloatArray(24000) { 0.5f }
        val silence = FloatArray(16000)
        val out = pipeline.processChunk(speech).finalUtterances +
            pipeline.processChunk(silence).finalUtterances +
            pipeline.finish()

        assertEquals(1, out.size)
        assertEquals("Hello team.", out.single().originalText)
        assertNull(out.single().translatedText)
        assertEquals(-1, out.single().speakerIndex)
        assertTrue(denoiserCalls > 0, "Manual DPDFNet mode should invoke denoiser")
    }
}
