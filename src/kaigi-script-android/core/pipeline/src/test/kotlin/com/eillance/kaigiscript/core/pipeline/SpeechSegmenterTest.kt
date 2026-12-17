package com.eillance.kaigiscript.core.pipeline

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpeechSegmenterTest {

    private fun probFromAmplitude(): VoiceProbability = VoiceProbability { window ->
        if (window.any { kotlin.math.abs(it) > 0.2f }) 0.9f else 0.05f
    }

    @Test
    fun ignoresShortClicksBelowSustainedTrigger() {
        val segmenter = SpeechSegmenter(probFromAmplitude())
        // 0.1 s burst (< 0.25 s sustained trigger) surrounded by silence
        val audio = FloatArray(16000)
        for (i in 3200 until 4800) audio[i] = 0.5f
        val emitted = segmenter.push(audio, audio) + segmenter.flush()
        assertTrue(emitted.isEmpty())
        assertFalse(segmenter.isSpeaking)
    }

    @Test
    fun emitsPaddedSegmentAfterSustainedSpeechAndSilence() {
        val segmenter = SpeechSegmenter(probFromAmplitude())
        // 0.5s silence + 1.0s speech + 1.0s silence
        val audio = FloatArray(40000)
        for (i in 8000 until 24000) audio[i] = 0.5f
        val emitted = segmenter.push(audio, audio)
        assertEquals(1, emitted.size)
        val seg = emitted.single()
        // Pre-pad 0.2s and post-pad 0.4s -> roughly 1.6s total
        assertTrue(seg.startSec in 0.2f..0.4f, "Unexpected startSec=${seg.startSec}")
        assertTrue(seg.durationSec in 1.4f..1.8f, "Unexpected duration=${seg.durationSec}")
    }

    @Test
    fun smartSplitsLongSpeechAtQuietestWindow() {
        val segmenter = SpeechSegmenter(probFromAmplitude())
        // 22 seconds of continuous speech with a quiet dip at 14.0..14.3 s
        val audio = FloatArray(22 * 16000) { 0.5f }
        for (i in (14 * 16000) until (14 * 16000 + 4800)) audio[i] = 0.25f
        val emitted = segmenter.push(audio, audio)
        assertTrue(emitted.isNotEmpty(), "Expected smart split before 22s")
        val first = emitted.first()
        // Split should happen near 14s (quietest window in [10s, 20s]), not at 20s
        assertTrue(first.endSec in 13.5f..15.0f, "Expected split near 14s, got endSec=${first.endSec}")
        val flushed = segmenter.flush()
        assertEquals(1, flushed.size)
    }

    @Test
    fun returnsOpenSpeechSnapshotWhileSpeaking() {
        val segmenter = SpeechSegmenter(probFromAmplitude())
        assertNull(segmenter.currentSpeech())
        val speech = FloatArray(16000) { 0.5f }
        segmenter.push(speech, speech)
        assertTrue(segmenter.isSpeaking)
        val partial = segmenter.currentSpeech()
        assertNotNull(partial)
        assertTrue(partial.size >= 12000)
        segmenter.reset()
        assertFalse(segmenter.isSpeaking)
        assertNull(segmenter.currentSpeech())

        // Brief pause (< 0.4s) during speech does not split segment
        val speechPauseSpeech = FloatArray(48000)
        for (i in 0 until 12000) speechPauseSpeech[i] = 0.5f
        // 0.2s pause (3200 samples < 0.4s)
        for (i in 15200 until 28000) speechPauseSpeech[i] = 0.5f
        val merged = segmenter.push(speechPauseSpeech, speechPauseSpeech) + segmenter.flush()
        assertEquals(1, merged.size)

        // Mismatched lengths rejected
        kotlin.test.assertFailsWith<IllegalArgumentException> {
            segmenter.push(FloatArray(10), FloatArray(20))
        }
    }
}
