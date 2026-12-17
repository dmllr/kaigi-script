package com.eillance.kaigiscript.core.pipeline

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.tanh

/**
 * Causal speech-level AGC (ADR-0003). Tracks the 90th percentile of 20 ms frame levels over a
 * rolling 6 s window so quiet/distant speakers are lifted without pumping the noise floor.
 */
class SpeechLevelGain(
    sampleRate: Int = 16000,
    private val targetDb: Float = -22f,
    private val maxGainDb: Float = 40f,
    private val minGainDb: Float = 0f,
    windowSeconds: Float = 6f,
    private val percentile: Float = 90f,
    attackSeconds: Float = 0.15f,
    releaseSeconds: Float = 1.5f,
    private val floorDb: Float = -75f,
    private val initialGainDb: Float = 20f,
) {
    private val frameSize = (0.02f * sampleRate).toInt()
    private val history = FloatArray((windowSeconds / 0.02f).toInt())
    private var historyCount = 0
    private var historyPos = 0
    private val sortScratch = FloatArray(history.size)
    private val attack = exp(-0.02f / attackSeconds)
    private val release = exp(-0.02f / releaseSeconds)
    private val pending = FloatArray(frameSize)
    private var pendingCount = 0
    private val frameBuf = FloatArray(frameSize)

    @Volatile
    var gainDb: Float = initialGainDb
        private set

    @Volatile
    var inputDb: Float = -100f
        private set

    fun process(input: FloatArray): FloatArray {
        val total = pendingCount + input.size
        val frames = total / frameSize
        val out = FloatArray(frames * frameSize)
        var inPos = 0
        for (f in 0 until frames) {
            if (pendingCount > 0) {
                System.arraycopy(pending, 0, frameBuf, 0, pendingCount)
            }
            val need = frameSize - pendingCount
            System.arraycopy(input, inPos, frameBuf, pendingCount, need)
            inPos += need
            pendingCount = 0
            processFrame(frameBuf, out, f * frameSize)
        }
        val rest = input.size - inPos
        if (rest > 0) {
            System.arraycopy(input, inPos, pending, pendingCount, rest)
            pendingCount += rest
        }
        return out
    }

    fun reset() {
        historyCount = 0
        historyPos = 0
        pendingCount = 0
        gainDb = initialGainDb
        inputDb = -100f
    }

    private fun processFrame(buf: FloatArray, out: FloatArray, offset: Int) {
        var e = 0.0
        for (v in buf) e += (v * v).toDouble()
        val level = (10.0 * log10(e / buf.size + 1e-12)).toFloat()
        inputDb = level
        if (level > floorDb) {
            history[historyPos] = level
            historyPos = (historyPos + 1) % history.size
            if (historyCount < history.size) historyCount++
        }
        if (historyCount >= 10) {
            val speechLevel = percentileOfHistory()
            val want = (targetDb - speechLevel).coerceIn(minGainDb, maxGainDb)
            val coeff = if (want < gainDb) attack else release
            gainDb = coeff * gainDb + (1f - coeff) * want
        }
        val gain = 10f.pow(gainDb / 20f)
        for (i in buf.indices) {
            out[offset + i] = softLimit(buf[i] * gain)
        }
    }

    private fun percentileOfHistory(): Float {
        System.arraycopy(history, 0, sortScratch, 0, historyCount)
        java.util.Arrays.sort(sortScratch, 0, historyCount)
        val pos = percentile / 100f * (historyCount - 1)
        val lo = pos.toInt()
        val hi = minOf(lo + 1, historyCount - 1)
        val frac = pos - lo
        return sortScratch[lo] * (1f - frac) + sortScratch[hi] * frac
    }

    companion object {
        private const val KNEE = 0.7f

        fun softLimit(y: Float): Float {
            val a = abs(y)
            if (a <= KNEE) return y
            val compressed = KNEE + (1f - KNEE) * tanh((a - KNEE) / (1f - KNEE))
            return if (y < 0f) -compressed else compressed
        }
    }
}
