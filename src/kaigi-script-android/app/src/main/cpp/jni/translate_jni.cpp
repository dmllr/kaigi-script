#include "jni/jni_support.h"
#include "translate/translator.h"

using namespace kaigiscript;
using namespace kaigiscript::jni;
using namespace kaigiscript::translate;

extern "C" {

JNIEXPORT jlong JNICALL Java_com_eillance_kaigiscript_engine_NativeTranslator_nativeLoad(
    JNIEnv* env, jclass, jstring dirPath, jint threads, jint maxNewTokens) {
    return guarded<jlong>(env, 0L, [&] {
        TranslatorOptions opts;
        opts.directory = toUtf8(env, dirPath);
        opts.threads = threads;
        opts.maxNewTokens = maxNewTokens;
        return reinterpret_cast<jlong>(Translator::load(opts).release());
    });
}

JNIEXPORT jstring JNICALL Java_com_eillance_kaigiscript_engine_NativeTranslator_nativeTranslate(
    JNIEnv* env, jclass, jlong handle, jstring text, jstring sourceLang, jstring targetLang) {
    return guarded<jstring>(env, nullptr, [&] {
        auto* tr = reinterpret_cast<Translator*>(handle);
        if (tr == nullptr) throw NativeError(NativeErrorCode::kInvalidState, "translator closed");
        const auto out = tr->translate(toUtf8(env, text),
                                       LanguageDirection{.source = toUtf8(env, sourceLang),
                                                         .target = toUtf8(env, targetLang)});
        return toJava(env, out.text);
    });
}

JNIEXPORT void JNICALL Java_com_eillance_kaigiscript_engine_NativeTranslator_nativeRelease(
    JNIEnv*, jclass, jlong handle) {
    delete reinterpret_cast<Translator*>(handle);
}

}  // extern "C"
