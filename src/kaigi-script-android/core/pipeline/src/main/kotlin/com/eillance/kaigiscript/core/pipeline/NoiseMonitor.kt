package com.eillance.kaigiscript.core.pipeline

import kotlin.math.log10

/**
 * Estimates room SNR online as (p90 - p10) of 20 ms frame levels over a rolling 20 s window.
 */
class NoiseMonitor(
    sampleRate: Int = 16000,
    windowSeconds: Float = 20f,
    private val minFrames: Int = 250,
    private val floorDb: Float = -75f,
) {
    private val frameSize = (0.02f * sampleRate).toInt()
    private val history = FloatArray((windowSeconds / 0.02f).toInt())
    private val scratch = FloatArray(history.size)
    private var count = 0
    private var pos = 0
    private val pending = FloatArray(frameSize)
    private var pendingCount = 0

    fun push(samples: FloatArray) {
        var idx = 0
        while (idx < samples.size) {
            val take = minOf(frameSize - pendingCount, samples.size - idx)
            System.arraycopy(samples, idx, pending, pendingCount, take)
            pendingCount += take
            idx += take
            if (pendingCount == frameSize) {
                var energy = 0.0
                for (v in pending) energy += (v * v).toDouble()
                val db = (10.0 * log10(energy / frameSize + 1e-12)).toFloat()
                if (db > floorDb) {
                    history[pos] = db
                    pos = (pos + 1) % history.size
                    if (count < history.size) count++
                }
                pendingCount = 0
            }
        }
    }

    fun estimateSnrDb(): Float? {
        if (count < minFrames) return null
        System.arraycopy(history, 0, scratch, 0, count)
        java.util.Arrays.sort(scratch, 0, count)
        val p90 = percentile(90f)
        val p10 = percentile(10f)
        return (p90 - p10).coerceAtLeast(0f)
    }

    fun reset() {
        count = 0
        pos = 0
        pendingCount = 0
    }

    private fun percentile(p: Float): Float {
        val f = p / 100f * (count - 1)
        val lo = f.toInt()
        val hi = minOf(lo + 1, count - 1)
        val frac = f - lo
        return scratch[lo] * (1f - frac) + scratch[hi] * frac
    }
}
