#pragma once

#include "common/native_error.h"
#include "text/utf16.h"

#include <jni.h>

#include <exception>
#include <span>
#include <string>
#include <string_view>
#include <vector>

namespace kaigiscript::jni {

inline std::string toUtf8(JNIEnv* env, jstring value) {
    if (value == nullptr) return {};
    const jsize length = env->GetStringLength(value);
    std::u16string utf16(static_cast<size_t>(length), u'\0');
    env->GetStringRegion(value, 0, length, reinterpret_cast<jchar*>(utf16.data()));
    return text::utf16ToUtf8(utf16);
}

inline jstring toJava(JNIEnv* env, std::string_view utf8) {
    const std::u16string utf16 = text::utf8ToUtf16(utf8);
    return env->NewString(reinterpret_cast<const jchar*>(utf16.data()), static_cast<jsize>(utf16.size()));
}

inline std::vector<float> toVector(JNIEnv* env, jfloatArray samples) {
    if (samples == nullptr) return {};
    const jsize length = env->GetArrayLength(samples);
    std::vector<float> result(static_cast<size_t>(length));
    env->GetFloatArrayRegion(samples, 0, length, result.data());
    return result;
}

inline jfloatArray toJava(JNIEnv* env, std::span<const float> samples) {
    jfloatArray result = env->NewFloatArray(static_cast<jsize>(samples.size()));
    if (result != nullptr) env->SetFloatArrayRegion(result, 0, static_cast<jsize>(samples.size()), samples.data());
    return result;
}

inline void throwNativeError(JNIEnv* env, int code, const char* message) {
    jclass owner = env->FindClass("com/eillance/kaigiscript/engine/NativeEngineException");
    if (owner == nullptr) return;
    jmethodID constructor = env->GetMethodID(owner, "<init>", "(ILjava/lang/String;)V");
    if (constructor == nullptr) return;
    auto exception =
        static_cast<jthrowable>(env->NewObject(owner, constructor, static_cast<jint>(code), toJava(env, message)));
    if (exception != nullptr && !env->ExceptionCheck()) env->Throw(exception);
}

template <typename T, typename Body>
T guarded(JNIEnv* env, T fallback, Body body) {
    try {
        return body();
    } catch (const NativeError& error) {
        throwNativeError(env, static_cast<int>(error.code()), error.what());
    } catch (const std::exception& error) {
        throwNativeError(env, 0, error.what());
    }
    return fallback;
}

template <typename Body>
void guardedVoid(JNIEnv* env, Body body) {
    guarded(env, 0, [&] {
        body();
        return 0;
    });
}

}  // namespace kaigiscript::jni
