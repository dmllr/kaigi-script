#include "jni/jni_support.h"
#include "speech/denoiser.h"
#include "speech/recognizer.h"
#include "speech/speaker_extractor.h"
#include "speech/voice_probability.h"

using namespace kaigiscript;
using namespace kaigiscript::jni;
using namespace kaigiscript::speech;

extern "C" {

// --- VoiceProbability (Silero VAD) ---

JNIEXPORT jlong JNICALL Java_com_eillance_kaigiscript_engine_NativeVoiceProbability_nativeLoad(
    JNIEnv* env, jclass, jstring modelPath) {
    return guarded<jlong>(env, 0L, [&] {
        return reinterpret_cast<jlong>(VoiceProbability::load(toUtf8(env, modelPath)).release());
    });
}

JNIEXPORT jfloat JNICALL Java_com_eillance_kaigiscript_engine_NativeVoiceProbability_nativeOf(
    JNIEnv* env, jclass, jlong handle, jfloatArray window) {
    return guarded<jfloat>(env, 0.0f, [&] {
        auto* vad = reinterpret_cast<VoiceProbability*>(handle);
        if (vad == nullptr || window == nullptr) throw NativeError(NativeErrorCode::kInvalidInput, "null handle or window");
        const jsize len = env->GetArrayLength(window);
        jfloat* ptr = env->GetFloatArrayElements(window, nullptr);
        if (ptr == nullptr) throw NativeError(NativeErrorCode::kInvalidInput, "cannot access float array");
        float prob = 0.0f;
        try {
            prob = vad->of(std::span<const float>(ptr, static_cast<size_t>(len)));
        } catch (...) {
            env->ReleaseFloatArrayElements(window, ptr, JNI_ABORT);
            throw;
        }
        env->ReleaseFloatArrayElements(window, ptr, JNI_ABORT);
        return prob;
    });
}

JNIEXPORT void JNICALL Java_com_eillance_kaigiscript_engine_NativeVoiceProbability_nativeReset(
    JNIEnv* env, jclass, jlong handle) {
    guardedVoid(env, [&] {
        if (auto* vad = reinterpret_cast<VoiceProbability*>(handle)) vad->reset();
    });
}

JNIEXPORT void JNICALL Java_com_eillance_kaigiscript_engine_NativeVoiceProbability_nativeRelease(
    JNIEnv*, jclass, jlong handle) {
    delete reinterpret_cast<VoiceProbability*>(handle);
}

// --- Denoiser (GTCRN / DPDFNet) ---

JNIEXPORT jlong JNICALL Java_com_eillance_kaigiscript_engine_NativeDenoiser_nativeLoad(
    JNIEnv* env, jclass, jstring modelPath, jint kindCode, jint threads) {
    return guarded<jlong>(env, 0L, [&] {
        const auto kind = kindCode == 2 ? DenoiserKind::kDpdfNet : DenoiserKind::kGtcrn;
        return reinterpret_cast<jlong>(Denoiser::load(toUtf8(env, modelPath), kind, threads).release());
    });
}

JNIEXPORT jfloatArray JNICALL Java_com_eillance_kaigiscript_engine_NativeDenoiser_nativeDenoise(
    JNIEnv* env, jclass, jlong handle, jfloatArray samples) {
    return guarded<jfloatArray>(env, nullptr, [&] {
        auto* denoiser = reinterpret_cast<Denoiser*>(handle);
        if (denoiser == nullptr) throw NativeError(NativeErrorCode::kInvalidState, "denoiser closed");
        const auto in = toVector(env, samples);
        const auto out = denoiser->denoise(in);
        return toJava(env, out);
    });
}

JNIEXPORT void JNICALL Java_com_eillance_kaigiscript_engine_NativeDenoiser_nativeReset(
    JNIEnv* env, jclass, jlong handle) {
    guardedVoid(env, [&] {
        if (auto* denoiser = reinterpret_cast<Denoiser*>(handle)) denoiser->reset();
    });
}

JNIEXPORT void JNICALL Java_com_eillance_kaigiscript_engine_NativeDenoiser_nativeRelease(
    JNIEnv*, jclass, jlong handle) {
    delete reinterpret_cast<Denoiser*>(handle);
}

// --- Recognizer ---

JNIEXPORT jlong JNICALL Java_com_eillance_kaigiscript_engine_NativeRecognizer_nativeLoad(
    JNIEnv* env, jclass, jstring dirPath, jint modelCode, jstring language, jint threads) {
    return guarded<jlong>(env, 0L, [&] {
        RecognizerOptions opts;
        opts.directory = toUtf8(env, dirPath);
        opts.model = static_cast<RecognizerModel>(modelCode);
        opts.language = toUtf8(env, language);
        opts.threads = threads;
        return reinterpret_cast<jlong>(Recognizer::load(opts).release());
    });
}

JNIEXPORT jobject JNICALL Java_com_eillance_kaigiscript_engine_NativeRecognizer_nativeTranscribe(
    JNIEnv* env, jclass, jlong handle, jfloatArray samples, jint sampleRate) {
    return guarded<jobject>(env, nullptr, [&] {
        auto* rec = reinterpret_cast<Recognizer*>(handle);
        if (rec == nullptr) throw NativeError(NativeErrorCode::kInvalidState, "recognizer closed");
        const auto in = toVector(env, samples);
        const auto result = rec->transcribe(in, sampleRate);
        jclass cls = env->FindClass("com/eillance/kaigiscript/engine/NativeTranscript");
        if (cls == nullptr) return static_cast<jobject>(nullptr);
        jmethodID ctor = env->GetMethodID(cls, "<init>", "(Ljava/lang/String;Ljava/lang/String;[F)V");
        if (ctor == nullptr) return static_cast<jobject>(nullptr);
        jstring text = toJava(env, result.text);
        jstring lang = toJava(env, result.language);
        jfloatArray starts = toJava(env, result.tokenStarts);
        return env->NewObject(cls, ctor, text, lang, starts);
    });
}

JNIEXPORT void JNICALL Java_com_eillance_kaigiscript_engine_NativeRecognizer_nativeRelease(
    JNIEnv*, jclass, jlong handle) {
    delete reinterpret_cast<Recognizer*>(handle);
}

// --- SpeakerExtractor ---

JNIEXPORT jlong JNICALL Java_com_eillance_kaigiscript_engine_NativeSpeakerExtractor_nativeLoad(
    JNIEnv* env, jclass, jstring modelPath, jint threads) {
    return guarded<jlong>(env, 0L, [&] {
        return reinterpret_cast<jlong>(SpeakerExtractor::load(toUtf8(env, modelPath), threads).release());
    });
}

JNIEXPORT jfloatArray JNICALL Java_com_eillance_kaigiscript_engine_NativeSpeakerExtractor_nativeExtract(
    JNIEnv* env, jclass, jlong handle, jfloatArray samples, jint sampleRate) {
    return guarded<jfloatArray>(env, nullptr, [&] {
        auto* ext = reinterpret_cast<SpeakerExtractor*>(handle);
        if (ext == nullptr) throw NativeError(NativeErrorCode::kInvalidState, "speaker extractor closed");
        const auto in = toVector(env, samples);
        const auto emb = ext->extract(in, sampleRate);
        return toJava(env, emb);
    });
}

JNIEXPORT void JNICALL Java_com_eillance_kaigiscript_engine_NativeSpeakerExtractor_nativeRelease(
    JNIEnv*, jclass, jlong handle) {
    delete reinterpret_cast<SpeakerExtractor*>(handle);
}

}  // extern "C"
