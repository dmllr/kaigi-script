add_library(kaigiscript_core STATIC
    speech/denoiser.cpp
    speech/recognizer.cpp
    speech/speaker_extractor.cpp
    speech/voice_probability.cpp
    text/utf16.cpp
    translate/translator.cpp
)
target_include_directories(kaigiscript_core PUBLIC "${CMAKE_CURRENT_LIST_DIR}")
target_compile_features(kaigiscript_core PUBLIC cxx_std_20)
target_compile_options(kaigiscript_core PUBLIC $<$<CXX_COMPILER_ID:MSVC>:/utf-8>)

if (NOT TARGET kaigiscript_onnxruntime)
    add_library(kaigiscript_onnxruntime SHARED IMPORTED)
    if (ANDROID)
        set_target_properties(kaigiscript_onnxruntime PROPERTIES
            IMPORTED_LOCATION "${KAIGISCRIPT_ONNXRUNTIME_DIR}/jni/${ANDROID_ABI}/libonnxruntime.so"
            INTERFACE_INCLUDE_DIRECTORIES "${KAIGISCRIPT_ONNXRUNTIME_DIR}/headers")
    elseif (WIN32)
        set_target_properties(kaigiscript_onnxruntime PROPERTIES
            IMPORTED_LOCATION "${KAIGISCRIPT_ONNXRUNTIME_DIR}/lib/onnxruntime.dll"
            IMPORTED_IMPLIB "${KAIGISCRIPT_ONNXRUNTIME_DIR}/lib/onnxruntime.lib"
            INTERFACE_INCLUDE_DIRECTORIES "${KAIGISCRIPT_ONNXRUNTIME_DIR}/include")
    else()
        set_target_properties(kaigiscript_onnxruntime PROPERTIES
            IMPORTED_LOCATION "${KAIGISCRIPT_ONNXRUNTIME_DIR}/lib/libonnxruntime.so"
            INTERFACE_INCLUDE_DIRECTORIES "${KAIGISCRIPT_ONNXRUNTIME_DIR}/include")
    endif()
endif()
target_include_directories(kaigiscript_core PRIVATE "${sherpa_dep_json_path}/include")
target_link_libraries(kaigiscript_core PRIVATE sherpa-onnx-cxx-api sherpa-onnx-core sentencepiece-static kaigiscript_onnxruntime)
