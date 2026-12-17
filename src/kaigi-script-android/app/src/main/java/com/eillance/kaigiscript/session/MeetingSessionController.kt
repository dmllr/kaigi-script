package com.eillance.kaigiscript.session

import android.content.Context
import android.net.Uri
import com.eillance.kaigiscript.audio.AudioFileDecoder
import com.eillance.kaigiscript.audio.MicCapture
import com.eillance.kaigiscript.audio.WavWriter
import com.eillance.kaigiscript.core.pipeline.MeetingPipeline
import com.eillance.kaigiscript.core.pipeline.PipelineConfig
import com.eillance.kaigiscript.core.pipeline.PipelineTelemetry
import com.eillance.kaigiscript.core.pipeline.TranscriptUtterance
import com.eillance.kaigiscript.data.models.ModelCatalog
import com.eillance.kaigiscript.data.models.ModelSelection
import com.eillance.kaigiscript.engine.EngineFactory
import com.eillance.kaigiscript.history.MeetingRepository
import com.eillance.kaigiscript.settings.AppSettings
import com.eillance.kaigiscript.settings.AppSettingsStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

enum class SessionPhase {
    IDLE,
    LOADING,
    RECORDING,
    TRANSCRIBING_FILE,
    REFINING,
}

data class LiveSessionState(
    val phase: SessionPhase = SessionPhase.IDLE,
    val sessionId: Long? = null,
    val utterances: List<TranscriptUtterance> = emptyList(),
    val speakerNames: Map<Int, String> = emptyMap(),
    val partialText: String? = null,
    val telemetry: PipelineTelemetry? = null,
    val errorMessage: String? = null,
) {
    val isActive: Boolean get() = phase != SessionPhase.IDLE
    val hasTranslations: Boolean get() = utterances.any { !it.translatedText.isNullOrBlank() }
}

class MeetingSessionController(
    private val context: Context,
    private val catalog: ModelCatalog,
    private val settingsStore: AppSettingsStore,
    private val repository: MeetingRepository,
    private val engineFactory: EngineFactory,
    private val scope: CoroutineScope,
    private val workerDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val _state = MutableStateFlow(LiveSessionState())
    val state: StateFlow<LiveSessionState> = _state.asStateFlow()

    private val running = AtomicBoolean(false)
    private var activeJob: Job? = null
    private var micCapture: MicCapture? = null
    private val queue = ArrayBlockingQueue<FloatArray>(64)

    fun startLiveRecording(onStarted: () -> Unit = {}, onStopped: () -> Unit = {}) {
        if (!running.compareAndSet(false, true)) return
        val settings = settingsStore.settings.value
        activeJob = scope.launch(workerDispatcher) {
            runSession(
                settings = settings,
                phase = SessionPhase.RECORDING,
                title = formatSessionTitle(Date()),
                feedAudio = { writeChunk ->
                    queue.clear()
                    val mic = MicCapture(
                        onChunk = { chunk -> queue.offer(chunk) },
                        onError = { err ->
                            _state.update { it.copy(errorMessage = err.message ?: "Microphone error") }
                            running.set(false)
                        },
                    )
                    micCapture = mic
                    mic.start()
                    onStarted()
                    try {
                        while (running.get() || queue.isNotEmpty()) {
                            val chunk = queue.poll(100L, TimeUnit.MILLISECONDS) ?: continue
                            writeChunk(chunk)
                        }
                    } finally {
                        mic.stop()
                        micCapture = null
                    }
                },
                onFinished = onStopped,
            )
        }
    }

    fun transcribeFile(uri: Uri, displayTitle: String) {
        if (!running.compareAndSet(false, true)) return
        val settings = settingsStore.settings.value
        activeJob = scope.launch(workerDispatcher) {
            runSession(
                settings = settings,
                phase = SessionPhase.TRANSCRIBING_FILE,
                title = displayTitle.ifBlank { formatSessionTitle(Date()) },
                feedAudio = { writeChunk ->
                    AudioFileDecoder.decode(context, uri) { chunk ->
                        if (running.get()) writeChunk(chunk)
                    }
                },
                onFinished = {},
            )
        }
    }

    fun stop() {
        running.set(false)
        micCapture?.stop()
    }

    fun renameSpeaker(speakerIndex: Int, name: String) {
        val sessionId = _state.value.sessionId ?: return
        val trimmed = name.trim()
        _state.update { cur ->
            val updated = cur.speakerNames.toMutableMap()
            if (trimmed.isEmpty()) updated.remove(speakerIndex) else updated[speakerIndex] = trimmed
            cur.copy(speakerNames = updated)
        }
        scope.launch {
            repository.renameSpeaker(sessionId, speakerIndex, trimmed)
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    private suspend fun runSession(
        settings: AppSettings,
        phase: SessionPhase,
        title: String,
        feedAudio: (writeChunk: (FloatArray) -> Unit) -> Unit,
        onFinished: () -> Unit,
    ) {
        _state.value = LiveSessionState(phase = SessionPhase.LOADING)
        val wavWriter = if (settings.saveRawAudio && phase == SessionPhase.RECORDING) {
            val dir = File(context.filesDir, "recordings").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            WavWriter(File(dir, "meeting-$stamp.wav"))
        } else {
            null
        }

        try {
            val vadPkg = catalog.require(ModelSelection.VAD_ID)
            val recPkg = ModelSelection.recognizer(catalog, settings.sourceLanguage, settings.asrQuality)
            val denoisePkg = ModelSelection.denoiser(catalog, settings.effectiveDenoiseChoice)
            val speakerPkg = if (settings.speakerIdEnabled) {
                ModelSelection.speakerModel(catalog, settings.speakerModelId)
            } else {
                null
            }
            val route = if (settings.autoTranslate) {
                ModelSelection.translationRoute(
                    catalog,
                    settings.sourceLanguage,
                    settings.targetLanguage,
                    settings.preferMultilingualTranslator,
                )
            } else {
                com.eillance.kaigiscript.data.models.TranslationRoute(emptyList())
            }

            engineFactory.loadFor(settings, vadPkg, recPkg, denoisePkg, speakerPkg, route).use { engines ->
                val sessionId = repository.createSession(
                    title = title,
                    startedAtEpochMs = System.currentTimeMillis(),
                    sourceLanguage = settings.sourceLanguage,
                    targetLanguage = settings.targetLanguage,
                )
                val pipeline = MeetingPipeline(
                    config = PipelineConfig(
                        sourceLanguage = settings.sourceLanguage,
                        targetLanguage = settings.targetLanguage,
                        autoVolume = settings.autoVolume,
                        autoDenoise = settings.autoDenoise,
                        manualDenoiseMode = settings.manualDenoiseMode,
                        speakerIdEnabled = settings.speakerIdEnabled,
                        autoTranslate = settings.autoTranslate,
                        pivotThroughEnglish = engines.pivotThroughEnglish,
                        useTailRecovery = engines.useTailRecovery,
                    ),
                    vad = engines.vad,
                    recognizer = engines.recognizer,
                    denoiser = engines.denoiser,
                    speakerExtractor = engines.speakerExtractor,
                    translator = engines.translator,
                )

                _state.update { it.copy(phase = phase, sessionId = sessionId) }

                feedAudio { chunk ->
                    wavWriter?.write(chunk)
                    val step = pipeline.processChunk(chunk)
                    if (step.finalUtterances.isNotEmpty()) {
                        runBlocking {
                            for (u in step.finalUtterances) {
                                repository.appendUtterance(sessionId, u)
                            }
                        }
                    }
                    _state.update { cur ->
                        cur.copy(
                            utterances = if (step.finalUtterances.isEmpty()) cur.utterances else cur.utterances + step.finalUtterances,
                            partialText = if (step.finalUtterances.isNotEmpty()) null else step.partialText ?: cur.partialText,
                            telemetry = pipeline.telemetry(),
                        )
                    }
                }

                _state.update { it.copy(phase = SessionPhase.REFINING, partialText = null) }
                val trailing = pipeline.finish()
                for (u in trailing) {
                    repository.appendUtterance(sessionId, u)
                }
                val refined = if (settings.speakerIdEnabled) pipeline.refineSpeakers() else emptyMap()
                if (refined.isNotEmpty()) {
                    repository.updateSpeakerIndices(sessionId, refined)
                }
                val finalDuration = pipeline.telemetry().elapsedSec
                repository.finishSession(sessionId, finalDuration)

                _state.update { cur ->
                    val merged = (cur.utterances + trailing).map { u ->
                        val nextSpeaker = refined[u.id]
                        if (nextSpeaker != null) u.copy(speakerIndex = nextSpeaker) else u
                    }
                    cur.copy(
                        phase = SessionPhase.IDLE,
                        utterances = merged,
                        partialText = null,
                        telemetry = pipeline.telemetry(),
                    )
                }
            }
        } catch (t: Throwable) {
            _state.update {
                it.copy(
                    phase = SessionPhase.IDLE,
                    partialText = null,
                    errorMessage = t.message ?: "Transcription failed",
                )
            }
        } finally {
            running.set(false)
            runCatching { wavWriter?.close() }
            onFinished()
        }
    }

    private fun formatSessionTitle(date: Date): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(date)
}
