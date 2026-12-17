package com.eillance.kaigiscript.core.pipeline

fun interface AudioDenoiser {
    fun denoise(samples: FloatArray): FloatArray
}

data class PipelineConfig(
    val sourceLanguage: String = "ja",
    val targetLanguage: String = "en",
    val autoVolume: Boolean = true,
    val autoDenoise: Boolean = true,
    val manualDenoiseMode: DenoiserMode = DenoiserMode.OFF,
    val speakerIdEnabled: Boolean = true,
    val autoTranslate: Boolean = false,
    val pivotThroughEnglish: Boolean = false,
    val useTailRecovery: Boolean = true,
    val sampleRate: Int = 16000,
)

data class PipelineTelemetry(
    val elapsedSec: Float,
    val gainDb: Float,
    val inputDb: Float,
    val estimatedSnrDb: Float?,
    val activeDenoiserMode: DenoiserMode,
    val vadThreshold: Float,
    val isSpeaking: Boolean,
    val speakerCount: Int,
)

data class PipelineStepResult(
    val partialText: String? = null,
    val finalUtterances: List<TranscriptUtterance> = emptyList(),
)

/**
 * Pure-Kotlin real-time meeting transcription, speaker clustering, and translation pipeline.
 */
class MeetingPipeline(
    private val config: PipelineConfig,
    vad: VoiceProbability,
    recognizer: SpeechRecognizer,
    private val denoiser: AudioDenoiser? = null,
    private val speakerExtractor: SpeakerExtractor? = null,
    translator: TextTranslator? = null,
) {
    private val agc = SpeechLevelGain(sampleRate = config.sampleRate)
    private val noiseMonitor = NoiseMonitor(sampleRate = config.sampleRate)
    private val autoTuner = AutoTuner()
    private val segmenter = SpeechSegmenter(vad = vad, sampleRate = config.sampleRate)
    private val activeRecognizer: SpeechRecognizer =
        if (config.useTailRecovery) TailRecovery(recognizer) else recognizer
    private val clusterer = SpeakerClusterer()
    private val refiner = SpeakerRefiner()
    private val pivotingTranslator = translator?.let { PivotingTranslator(it) }

    private val speakerItems = mutableListOf<SpeakerRefiner.Item>()
    private var nextUtteranceId = 1
    private var processedSamples = 0L
    private var lastPartialAtSamples = 0L
    private var activeDenoiserMode: DenoiserMode =
        if (config.autoDenoise) DenoiserMode.OFF else config.manualDenoiseMode

    fun processChunk(samples: FloatArray): PipelineStepResult {
        if (samples.isEmpty()) return PipelineStepResult()
        val gained = if (config.autoVolume) agc.process(samples) else samples
        if (gained.isEmpty()) return PipelineStepResult()

        processedSamples += gained.size
        val nowSec = processedSamples.toFloat() / config.sampleRate
        noiseMonitor.push(gained)

        if (config.autoDenoise) {
            val decision = autoTuner.update(noiseMonitor.estimateSnrDb(), nowSec)
            activeDenoiserMode = decision.mode
            segmenter.threshold = decision.vadThreshold
        } else {
            activeDenoiserMode = config.manualDenoiseMode
        }

        val (asrAudio, vadAudio) = applyDenoising(gained)
        val segments = segmenter.push(asrAudio, vadAudio)
        val finals = segments.mapNotNull(::decodeFinal)

        val partial = if (finals.isEmpty() && segmenter.isSpeaking) {
            maybeDecodePartial()
        } else {
            null
        }
        return PipelineStepResult(partialText = partial, finalUtterances = finals)
    }

    fun finish(): List<TranscriptUtterance> {
        val remaining = segmenter.flush()
        return remaining.mapNotNull(::decodeFinal)
    }

    fun refineSpeakers(): Map<Int, Int> = refiner.refine(speakerItems)

    fun telemetry(): PipelineTelemetry = PipelineTelemetry(
        elapsedSec = processedSamples.toFloat() / config.sampleRate,
        gainDb = if (config.autoVolume) agc.gainDb else 0f,
        inputDb = agc.inputDb,
        estimatedSnrDb = noiseMonitor.estimateSnrDb(),
        activeDenoiserMode = activeDenoiserMode,
        vadThreshold = segmenter.threshold,
        isSpeaking = segmenter.isSpeaking,
        speakerCount = clusterer.speakerCount,
    )

    private fun applyDenoising(gained: FloatArray): Pair<FloatArray, FloatArray> {
        val activeDenoiser = denoiser ?: return gained to gained
        return when (activeDenoiserMode) {
            DenoiserMode.OFF -> gained to gained
            DenoiserMode.GTCRN_VAD -> gained to alignLength(activeDenoiser.denoise(gained), gained.size)
            DenoiserMode.GTCRN_FULL, DenoiserMode.DPDFNET -> {
                val clean = alignLength(activeDenoiser.denoise(gained), gained.size)
                clean to clean
            }
        }
    }

    private fun maybeDecodePartial(): String? {
        val open = segmenter.currentSpeech() ?: return null
        if (open.size < config.sampleRate / 2) return null
        val minIntervalSamples = maxOf(config.sampleRate, open.size / 2)
        if (processedSamples - lastPartialAtSamples < minIntervalSamples) return null
        lastPartialAtSamples = processedSamples
        return activeRecognizer.transcribe(open, config.sampleRate).text.trim().takeIf { it.isNotEmpty() }
    }

    private fun decodeFinal(segment: AudioSegment): TranscriptUtterance? {
        val result = activeRecognizer.transcribe(segment.samples, config.sampleRate)
        val text = result.text.trim()
        if (text.isEmpty()) return null
        val id = nextUtteranceId++
        val speakerIndex = if (config.speakerIdEnabled && speakerExtractor != null) {
            val emb = speakerExtractor.extract(segment.samples)
            val assigned = clusterer.assign(emb, segment.durationSec)
            speakerItems += SpeakerRefiner.Item(id, emb, segment.durationSec, segment.startSec)
            assigned
        } else {
            -1
        }
        val translated = if (config.autoTranslate && pivotingTranslator != null && config.sourceLanguage != config.targetLanguage) {
            pivotingTranslator.translate(
                text = text,
                sourceLanguage = config.sourceLanguage,
                targetLanguage = config.targetLanguage,
                pivotThroughEnglish = config.pivotThroughEnglish,
            ).takeIf { it.isNotBlank() }
        } else {
            null
        }
        return TranscriptUtterance(
            id = id,
            startSec = segment.startSec,
            endSec = segment.endSec,
            speakerIndex = speakerIndex,
            originalText = text,
            translatedText = translated,
        )
    }

    private fun alignLength(output: FloatArray, targetSize: Int): FloatArray {
        if (output.size == targetSize) return output
        val aligned = FloatArray(targetSize)
        val copyLen = minOf(output.size, targetSize)
        System.arraycopy(output, 0, aligned, 0, copyLen)
        return aligned
    }
}
