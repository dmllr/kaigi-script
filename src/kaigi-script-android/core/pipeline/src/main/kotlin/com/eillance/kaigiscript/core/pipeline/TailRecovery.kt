package com.eillance.kaigiscript.core.pipeline

import kotlin.math.log10

data class RecognitionResult(
    val text: String,
    val tokenStartsSec: List<Float> = emptyList(),
)

fun interface SpeechRecognizer {
    fun transcribe(samples: FloatArray, sampleRate: Int): RecognitionResult
}

/**
 * Recovers dropped tails from NeMo CTC recognizers (such as parakeet-ja) that occasionally stop
 * emitting after a sentence-final pause (ADR-0003).
 */
class TailRecovery(
    private val delegate: SpeechRecognizer,
    private val maxDepth: Int = 3,
    private val minGapSec: Float = 2.0f,
    private val guardSec: Float = 0.3f,
    private val maxLevelDropDb: Float = 8.0f,
) : SpeechRecognizer {

    override fun transcribe(samples: FloatArray, sampleRate: Int): RecognitionResult =
        decodeRecursive(samples, sampleRate, depth = 0)

    private fun decodeRecursive(samples: FloatArray, sampleRate: Int, depth: Int): RecognitionResult {
        val first = delegate.transcribe(samples, sampleRate)
        if (depth >= maxDepth || first.text.isBlank() || first.tokenStartsSec.isEmpty()) {
            return first
        }
        val durationSec = samples.size.toFloat() / sampleRate
        val cutSec = first.tokenStartsSec.last() + guardSec
        if (durationSec - cutSec <= minGapSec) {
            return first
        }
        val cutSample = (cutSec * sampleRate).toInt().coerceIn(0, samples.size)
        if (samples.size - cutSample < sampleRate) return first

        val prefixDb = p90FrameDb(samples, 0, cutSample, sampleRate)
        val tailDb = p90FrameDb(samples, cutSample, samples.size, sampleRate)
        if (tailDb < prefixDb - maxLevelDropDb) {
            return first
        }

        val tail = decodeRecursive(samples.copyOfRange(cutSample, samples.size), sampleRate, depth + 1)
        if (tail.text.isBlank()) return first
        val combinedText = listOf(first.text.trim(), tail.text.trim()).filter { it.isNotEmpty() }.joinToString(" ")
        val shiftedTimes = first.tokenStartsSec + tail.tokenStartsSec.map { it + cutSec }
        return RecognitionResult(combinedText, shiftedTimes)
    }

    private fun p90FrameDb(samples: FloatArray, from: Int, to: Int, sampleRate: Int): Float {
        val frameSize = maxOf(1, (0.02f * sampleRate).toInt())
        val frameCount = (to - from) / frameSize
        if (frameCount <= 0) return -100f
        val levels = FloatArray(frameCount)
        for (f in 0 until frameCount) {
            val base = from + f * frameSize
            var e = 0.0
            for (k in 0 until frameSize) {
                val s = samples[base + k]
                e += (s * s).toDouble()
            }
            levels[f] = (10.0 * log10(e / frameSize + 1e-12)).toFloat()
        }
        levels.sort()
        val idx = ((frameCount - 1) * 0.9f).toInt().coerceIn(0, frameCount - 1)
        return levels[idx]
    }
}
