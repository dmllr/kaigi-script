package com.eillance.kaigiscript.core.pipeline

fun interface VoiceProbability {
    fun probability(window: FloatArray): Float
}

data class AudioSegment(
    val samples: FloatArray,
    val startSec: Float,
    val endSec: Float,
) {
    val durationSec: Float get() = endSec - startSec
}

/**
 * Streaming Silero VAD segmenter (ADR-0003): sustained trigger, hysteresis silence closing,
 * smart splitting at the quietest 100 ms window for long turns, and 0.2 s / 0.4 s padding.
 */
class SpeechSegmenter(
    private val vad: VoiceProbability,
    private val sampleRate: Int = 16000,
    private val windowSize: Int = 512,
    var threshold: Float = 0.6f,
    private val hysteresis: Float = 0.15f,
    minSpeechSec: Float = 0.25f,
    minSilenceSec: Float = 0.40f,
    maxLengthSec: Float = 20.0f,
    padPreSec: Float = 0.20f,
    padPostSec: Float = 0.40f,
) {
    private val minSpeechSamples = (minSpeechSec * sampleRate).toInt()
    private val minSilenceSamples = (minSilenceSec * sampleRate).toInt()
    private val maxLengthSamples = (maxLengthSec * sampleRate).toInt()
    private val padPreSamples = (padPreSec * sampleRate).toInt()
    private val padPostSamples = (padPostSec * sampleRate).toInt()
    private val splitWindowSamples = (0.10f * sampleRate).toInt()

    private val ringCapacity = (40 * sampleRate)
    private val ring = FloatArray(ringCapacity)
    private var totalSamples: Long = 0L

    private val vadPending = FloatArray(windowSize)
    private var vadPendingCount = 0
    private var vadSampleCursor: Long = 0L

    private var triggerStart: Long = -1L
    private var speechStart: Long = -1L
    private var silenceStart: Long = -1L

    private data class PendingEmit(val start: Long, val end: Long)
    private val pendingEmits = ArrayDeque<PendingEmit>()

    val isSpeaking: Boolean get() = speechStart >= 0L

    fun push(asrAudio: FloatArray, vadAudio: FloatArray): List<AudioSegment> {
        require(asrAudio.size == vadAudio.size) { "asrAudio and vadAudio must have equal length" }
        appendRing(asrAudio)

        var idx = 0
        while (idx < vadAudio.size) {
            val take = minOf(windowSize - vadPendingCount, vadAudio.size - idx)
            System.arraycopy(vadAudio, idx, vadPending, vadPendingCount, take)
            vadPendingCount += take
            idx += take
            if (vadPendingCount == windowSize) {
                val p = vad.probability(vadPending)
                stepVad(p, vadSampleCursor, vadSampleCursor + windowSize)
                vadSampleCursor += windowSize
                vadPendingCount = 0
            }
        }
        return drainReadyEmits()
    }

    fun currentSpeech(): FloatArray? {
        if (speechStart < 0L) return null
        val from = maxOf(0L, speechStart - padPreSamples)
        return sliceRing(from, totalSamples)
    }

    fun flush(): List<AudioSegment> {
        if (speechStart >= 0L) {
            val end = if (silenceStart >= 0L) silenceStart else totalSamples
            if (end > speechStart) {
                pendingEmits.addLast(PendingEmit(speechStart, end))
            }
            speechStart = -1L
            silenceStart = -1L
            triggerStart = -1L
        }
        val out = mutableListOf<AudioSegment>()
        while (pendingEmits.isNotEmpty()) {
            val emit = pendingEmits.removeFirst()
            out += buildSegment(emit.start, emit.end)
        }
        return out
    }

    fun reset() {
        totalSamples = 0L
        vadPendingCount = 0
        vadSampleCursor = 0L
        triggerStart = -1L
        speechStart = -1L
        silenceStart = -1L
        pendingEmits.clear()
    }

    private fun stepVad(prob: Float, winStart: Long, winEnd: Long) {
        if (speechStart < 0L) {
            if (prob >= threshold) {
                if (triggerStart < 0L) triggerStart = winStart
                if (winEnd - triggerStart >= minSpeechSamples) {
                    speechStart = triggerStart
                    silenceStart = -1L
                }
            } else {
                triggerStart = -1L
            }
            return
        }

        if (prob >= threshold) {
            silenceStart = -1L
        } else if (prob < threshold - hysteresis) {
            if (silenceStart < 0L) silenceStart = winStart
            if (winEnd - silenceStart >= minSilenceSamples) {
                pendingEmits.addLast(PendingEmit(speechStart, silenceStart))
                speechStart = -1L
                silenceStart = -1L
                triggerStart = -1L
                return
            }
        }

        if (winEnd - speechStart >= maxLengthSamples) {
            val splitAt = findQuietestSplit(speechStart + maxLengthSamples / 2, winEnd)
            pendingEmits.addLast(PendingEmit(speechStart, splitAt))
            speechStart = splitAt
            silenceStart = -1L
        }
    }

    private fun findQuietestSplit(from: Long, to: Long): Long {
        val searchLen = (to - from).toInt()
        if (searchLen <= splitWindowSamples) return to
        var bestPos = to - splitWindowSamples / 2
        var bestEnergy = Double.MAX_VALUE
        var pos = from
        while (pos + splitWindowSamples <= to) {
            var energy = 0.0
            for (k in 0 until splitWindowSamples) {
                val sample = ring[((pos + k) % ringCapacity).toInt()]
                energy += (sample * sample).toDouble()
            }
            if (energy < bestEnergy) {
                bestEnergy = energy
                bestPos = pos + splitWindowSamples / 2
            }
            pos += splitWindowSamples
        }
        return bestPos
    }

    private fun drainReadyEmits(): List<AudioSegment> {
        val out = mutableListOf<AudioSegment>()
        while (pendingEmits.isNotEmpty() && totalSamples >= pendingEmits.first().end + padPostSamples) {
            val emit = pendingEmits.removeFirst()
            out += buildSegment(emit.start, emit.end)
        }
        return out
    }

    private fun buildSegment(rawStart: Long, rawEnd: Long): AudioSegment {
        val earliest = maxOf(0L, totalSamples - ringCapacity)
        val paddedStart = maxOf(earliest, rawStart - padPreSamples)
        val paddedEnd = minOf(totalSamples, rawEnd + padPostSamples)
        val samples = sliceRing(paddedStart, paddedEnd)
        return AudioSegment(
            samples = samples,
            startSec = paddedStart.toFloat() / sampleRate,
            endSec = paddedEnd.toFloat() / sampleRate,
        )
    }

    private fun appendRing(samples: FloatArray) {
        for (s in samples) {
            ring[(totalSamples % ringCapacity).toInt()] = s
            totalSamples++
        }
    }

    private fun sliceRing(from: Long, to: Long): FloatArray {
        val len = maxOf(0, (to - from).toInt())
        val out = FloatArray(len)
        for (i in 0 until len) {
            out[i] = ring[((from + i) % ringCapacity).toInt()]
        }
        return out
    }
}
