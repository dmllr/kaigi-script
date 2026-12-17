package com.eillance.kaigiscript.core.pipeline

import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpeechFrontEndTest {

    private fun sineWave(seconds: Float, amplitude: Float, sampleRate: Int = 16000): FloatArray {
        val n = (seconds * sampleRate).toInt()
        return FloatArray(n) { i -> (amplitude * sin(2.0 * Math.PI * 440.0 * i / sampleRate)).toFloat() }
    }

    @Test
    fun speechLevelGainLiftsQuietAudioAndSoftLimitsPeaks() {
        val agc = SpeechLevelGain()
        val quiet = sineWave(seconds = 3f, amplitude = 0.002f)
        val out = agc.process(quiet)
        assertEquals(quiet.size, out.size)
        assertTrue(agc.gainDb > 22f, "Expected AGC to boost quiet audio, gain=${agc.gainDb}")
        assertTrue(out.maxOf { abs(it) } > quiet.maxOf { abs(it) } * 5f)

        assertEquals(0.5f, SpeechLevelGain.softLimit(0.5f), 1e-6f)
        assertTrue(SpeechLevelGain.softLimit(10f) in 0.7f..1.0f)
        assertTrue(SpeechLevelGain.softLimit(-10f) in -1.0f..-0.7f)

        // Sudden loud speech triggers attack (gain decreases)
        val loud = sineWave(seconds = 7f, amplitude = 0.4f)
        agc.process(loud)
        assertTrue(agc.gainDb < 20f, "Expected AGC attack to reduce gain on loud input, gain=${agc.gainDb}")
        agc.reset()
        assertEquals(20f, agc.gainDb, 0.01f)
    }

    @Test
    fun speechLevelGainHandlesPartialFramesAndSilence() {
        val agc = SpeechLevelGain()
        val first = agc.process(FloatArray(100))
        assertEquals(0, first.size)
        val second = agc.process(FloatArray(220))
        assertEquals(320, second.size)
        // Pure digital silence stays below floor and keeps initial gain
        assertEquals(20f, agc.gainDb, 0.01f)
    }

    @Test
    fun noiseMonitorEstimatesSnrAfterWarmup() {
        val monitor = NoiseMonitor()
        // Feed 6 seconds alternating quiet floor (-50 dBFS) and speech (-20 dBFS)
        val quiet = sineWave(0.1f, 0.004f)
        val loud = sineWave(0.1f, 0.14f)
        assertNull(monitor.estimateSnrDb())
        repeat(30) {
            monitor.push(quiet)
            monitor.push(loud)
        }
        val snr = monitor.estimateSnrDb()
        assertNotNull(snr)
        assertTrue(snr in 20f..40f, "Expected ~30 dB SNR, got $snr")
        // Push more than 20s to wrap circular buffer, then reset
        repeat(80) { monitor.push(loud) }
        monitor.push(FloatArray(320)) // below floor ignored
        assertNotNull(monitor.estimateSnrDb())
        monitor.reset()
        assertNull(monitor.estimateSnrDb())
    }

    @Test
    fun autoTunerSwitchesToVadOnlyGtcrnBelow16DbWithHoldAndDeadZone() {
        val tuner = AutoTuner()
        // Null SNR keeps current state
        assertEquals(DenoiserMode.OFF, tuner.update(snrDb = null, nowSec = 0f).mode)
        // Initial clean state
        assertEquals(DenoiserMode.OFF, tuner.update(snrDb = 24f, nowSec = 0f).mode)
        // Brief noisy dip then clean cancels pending transition
        assertEquals(DenoiserMode.OFF, tuner.update(snrDb = 12f, nowSec = 1f).mode)
        assertEquals(DenoiserMode.OFF, tuner.update(snrDb = 24f, nowSec = 3f).mode)
        // Sustained drop below 16 dB -> waits 8 s hold time
        assertEquals(DenoiserMode.OFF, tuner.update(snrDb = 12f, nowSec = 4f).mode)
        assertEquals(DenoiserMode.OFF, tuner.update(snrDb = 12f, nowSec = 10f).mode)
        assertEquals(DenoiserMode.GTCRN_VAD, tuner.update(snrDb = 12f, nowSec = 12.5f).mode)

        // Inside dead zone (16..18 dB) stays GTCRN_VAD
        assertEquals(DenoiserMode.GTCRN_VAD, tuner.update(snrDb = 17f, nowSec = 20f).mode)
        // Above 18 dB for > 8 s switches back to OFF
        assertEquals(DenoiserMode.GTCRN_VAD, tuner.update(snrDb = 22f, nowSec = 21f).mode)
        assertEquals(DenoiserMode.OFF, tuner.update(snrDb = 22f, nowSec = 30f).mode)

        tuner.reset()
        assertEquals(DenoiserMode.OFF, tuner.current.mode)
    }
}
