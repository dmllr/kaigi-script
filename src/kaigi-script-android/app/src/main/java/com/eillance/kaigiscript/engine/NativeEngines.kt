package com.eillance.kaigiscript.engine

import com.eillance.kaigiscript.core.pipeline.AudioDenoiser
import com.eillance.kaigiscript.core.pipeline.RecognitionResult
import com.eillance.kaigiscript.core.pipeline.SpeakerExtractor
import com.eillance.kaigiscript.core.pipeline.SpeechRecognizer
import com.eillance.kaigiscript.core.pipeline.TextTranslator
import com.eillance.kaigiscript.core.pipeline.VoiceProbability
import com.eillance.kaigiscript.data.models.ModelPackage
import com.eillance.kaigiscript.data.models.ModelSelection
import com.eillance.kaigiscript.data.models.ModelStore
import com.eillance.kaigiscript.data.models.TranslationRoute
import com.eillance.kaigiscript.settings.AppSettings
import java.io.Closeable
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class NativeEngineException(val code: Int, message: String) : RuntimeException(message)

class NativeTranscript(
    val text: String,
    val language: String,
    val tokenStarts: FloatArray,
)

internal object NativeLibrary {
    private val loaded = AtomicBoolean(false)

    fun ensureLoaded() {
        if (loaded.compareAndSet(false, true)) {
            try {
                System.loadLibrary("kaigiscript_jni")
            } catch (e: UnsatisfiedLinkError) {
                loaded.set(false)
                throw NativeEngineException(
                    0,
                    "Native engine library is not packaged in this build: ${e.message}",
                )
            }
        }
    }
}

abstract class NativeHandle(handle: Long, private val release: (Long) -> Unit) : Closeable {
    private val ref = AtomicLong(handle)

    protected fun requireHandle(): Long {
        val value = ref.get()
        if (value == 0L) throw NativeEngineException(5, "Native resource already closed")
        return value
    }

    override fun close() {
        val value = ref.getAndSet(0L)
        if (value != 0L) release(value)
    }
}

class NativeVoiceProbability private constructor(handle: Long) :
    NativeHandle(handle, ::nativeRelease),
    VoiceProbability {

    @Synchronized
    override fun probability(window: FloatArray): Float = nativeOf(requireHandle(), window)

    @Synchronized
    fun reset() = nativeReset(requireHandle())

    companion object {
        fun load(modelFile: Path): NativeVoiceProbability {
            NativeLibrary.ensureLoaded()
            return NativeVoiceProbability(nativeLoad(modelFile.toAbsolutePath().toString()))
        }

        @JvmStatic private external fun nativeLoad(modelPath: String): Long
        @JvmStatic private external fun nativeOf(handle: Long, window: FloatArray): Float
        @JvmStatic private external fun nativeReset(handle: Long)
        @JvmStatic private external fun nativeRelease(handle: Long)
    }
}

class NativeDenoiser private constructor(handle: Long) :
    NativeHandle(handle, ::nativeRelease),
    AudioDenoiser {

    @Synchronized
    override fun denoise(samples: FloatArray): FloatArray = nativeDenoise(requireHandle(), samples)

    @Synchronized
    fun reset() = nativeReset(requireHandle())

    companion object {
        const val KIND_GTCRN = 1
        const val KIND_DPDFNET = 2

        fun load(modelFile: Path, kind: Int, threads: Int = 1): NativeDenoiser {
            NativeLibrary.ensureLoaded()
            return NativeDenoiser(nativeLoad(modelFile.toAbsolutePath().toString(), kind, threads))
        }

        @JvmStatic private external fun nativeLoad(modelPath: String, kindCode: Int, threads: Int): Long
        @JvmStatic private external fun nativeDenoise(handle: Long, samples: FloatArray): FloatArray
        @JvmStatic private external fun nativeReset(handle: Long)
        @JvmStatic private external fun nativeRelease(handle: Long)
    }
}

class NativeRecognizer private constructor(handle: Long) :
    NativeHandle(handle, ::nativeRelease),
    SpeechRecognizer {

    @Synchronized
    override fun transcribe(samples: FloatArray, sampleRate: Int): RecognitionResult {
        val raw = nativeTranscribe(requireHandle(), samples, sampleRate)
        return RecognitionResult(text = raw.text, tokenStartsSec = raw.tokenStarts.toList())
    }

    companion object {
        const val MODEL_NEMO_CTC = 1
        const val MODEL_SENSEVOICE = 2
        const val MODEL_TRANSDUCER = 3
        const val MODEL_WHISPER = 4

        fun load(dir: Path, modelCode: Int, language: String, threads: Int = 4): NativeRecognizer {
            NativeLibrary.ensureLoaded()
            return NativeRecognizer(nativeLoad(dir.toAbsolutePath().toString(), modelCode, language, threads))
        }

        @JvmStatic private external fun nativeLoad(dirPath: String, modelCode: Int, language: String, threads: Int): Long
        @JvmStatic private external fun nativeTranscribe(handle: Long, samples: FloatArray, sampleRate: Int): NativeTranscript
        @JvmStatic private external fun nativeRelease(handle: Long)
    }
}

class NativeSpeakerExtractor private constructor(handle: Long) :
    NativeHandle(handle, ::nativeRelease),
    SpeakerExtractor {

    @Synchronized
    override fun extract(samples: FloatArray): FloatArray = nativeExtract(requireHandle(), samples, 16000)

    companion object {
        fun load(modelFile: Path, threads: Int = 2): NativeSpeakerExtractor {
            NativeLibrary.ensureLoaded()
            return NativeSpeakerExtractor(nativeLoad(modelFile.toAbsolutePath().toString(), threads))
        }

        @JvmStatic private external fun nativeLoad(modelPath: String, threads: Int): Long
        @JvmStatic private external fun nativeExtract(handle: Long, samples: FloatArray, sampleRate: Int): FloatArray
        @JvmStatic private external fun nativeRelease(handle: Long)
    }
}

class NativeTranslator private constructor(handle: Long) :
    NativeHandle(handle, ::nativeRelease),
    TextTranslator {

    @Synchronized
    override fun translate(text: String, sourceLanguage: String, targetLanguage: String): String =
        nativeTranslate(requireHandle(), text, sourceLanguage, targetLanguage)

    companion object {
        fun load(dir: Path, threads: Int = 2, maxNewTokens: Int = 256): NativeTranslator {
            NativeLibrary.ensureLoaded()
            return NativeTranslator(nativeLoad(dir.toAbsolutePath().toString(), threads, maxNewTokens))
        }

        @JvmStatic private external fun nativeLoad(dirPath: String, threads: Int, maxNewTokens: Int): Long
        @JvmStatic private external fun nativeTranslate(handle: Long, text: String, sourceLang: String, targetLang: String): String
        @JvmStatic private external fun nativeRelease(handle: Long)
    }
}

class LoadedEngines(
    val vad: VoiceProbability,
    val recognizer: SpeechRecognizer,
    val useTailRecovery: Boolean,
    val denoiser: AudioDenoiser?,
    val speakerExtractor: SpeakerExtractor?,
    val translator: TextTranslator?,
    val pivotThroughEnglish: Boolean,
    private val closeables: List<Closeable>,
) : Closeable {
    override fun close() {
        closeables.forEach { runCatching { it.close() } }
    }
}

interface EngineFactory {
    fun loadFor(
        settings: AppSettings,
        vadPkg: ModelPackage,
        recognizerPkg: ModelPackage,
        denoiserPkg: ModelPackage?,
        speakerPkg: ModelPackage?,
        translationRoute: TranslationRoute,
    ): LoadedEngines
}

class NativeEngineFactory(private val store: ModelStore) : EngineFactory {
    override fun loadFor(
        settings: AppSettings,
        vadPkg: ModelPackage,
        recognizerPkg: ModelPackage,
        denoiserPkg: ModelPackage?,
        speakerPkg: ModelPackage?,
        translationRoute: TranslationRoute,
    ): LoadedEngines {
        val closeables = mutableListOf<Closeable>()
        try {
            val vadDir = requireInstalled(vadPkg)
            val vad = NativeVoiceProbability.load(vadDir.resolve("silero_vad.onnx")).also { closeables += it }

            val recDir = requireInstalled(recognizerPkg)
            val modelCode = when (recognizerPkg.engine) {
                "nemo_ctc" -> NativeRecognizer.MODEL_NEMO_CTC
                "sensevoice" -> NativeRecognizer.MODEL_SENSEVOICE
                "transducer" -> NativeRecognizer.MODEL_TRANSDUCER
                else -> NativeRecognizer.MODEL_WHISPER
            }
            val recognizer = NativeRecognizer.load(recDir, modelCode, settings.sourceLanguage, threads = 4)
                .also { closeables += it }

            val denoiser = denoiserPkg?.let { pkg ->
                val dir = requireInstalled(pkg)
                val (file, kind) = if (pkg.engine == "dpdfnet") {
                    dir.resolve("dpdfnet2.onnx") to NativeDenoiser.KIND_DPDFNET
                } else {
                    dir.resolve("gtcrn_simple.onnx") to NativeDenoiser.KIND_GTCRN
                }
                NativeDenoiser.load(file, kind, threads = 1).also { closeables += it }
            }

            val speaker = if (settings.speakerIdEnabled && speakerPkg != null) {
                val dir = requireInstalled(speakerPkg)
                NativeSpeakerExtractor.load(dir.resolve("speaker.onnx"), threads = 2).also { closeables += it }
            } else {
                null
            }

            val translator = if (settings.autoTranslate && translationRoute.steps.isNotEmpty()) {
                val byDirection = LinkedHashMap<Pair<String, String>, NativeTranslator>()
                val loadedByPkg = LinkedHashMap<String, NativeTranslator>()
                for (step in translationRoute.steps) {
                    val tr = loadedByPkg.getOrPut(step.pkg.id) {
                        NativeTranslator.load(requireInstalled(step.pkg), threads = 2).also { closeables += it }
                    }
                    byDirection[step.sourceLanguage to step.targetLanguage] = tr
                }
                TextTranslator { text, src, dst ->
                    val tr = byDirection[src to dst]
                        ?: loadedByPkg[ModelSelection.MULTILINGUAL_TRANSLATOR_ID]
                        ?: throw NativeEngineException(3, "No translator loaded for $src -> $dst")
                    tr.translate(text, src, dst)
                }
            } else {
                null
            }

            return LoadedEngines(
                vad = vad,
                recognizer = recognizer,
                useTailRecovery = recognizerPkg.engine == "nemo_ctc",
                denoiser = denoiser,
                speakerExtractor = speaker,
                translator = translator,
                pivotThroughEnglish = translationRoute.steps.size > 1,
                closeables = closeables,
            )
        } catch (t: Throwable) {
            closeables.forEach { runCatching { it.close() } }
            throw t
        }
    }

    private fun requireInstalled(pkg: ModelPackage): Path =
        store.installedDirectory(pkg)
            ?: throw NativeEngineException(1, "Model '${pkg.displayName}' is not downloaded yet")
}
