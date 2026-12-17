# sherpa-onnx for on-device VAD, speech enhancement, STT, and speaker embeddings.
# Targets: sherpa-onnx-cxx-api, sherpa-onnx-core, and imported ONNX Runtime shared library.
include_guard(GLOBAL)

set(KAIGISCRIPT_ONNXRUNTIME_DIR "$ENV{KAIGISCRIPT_ONNXRUNTIME_DIR}" CACHE PATH "Unpacked ONNX Runtime 1.31.0")
if (DEFINED ENV{KAIGISCRIPT_ONNXRUNTIME_DIR})
	set(KAIGISCRIPT_ONNXRUNTIME_DIR "$ENV{KAIGISCRIPT_ONNXRUNTIME_DIR}" CACHE PATH "Unpacked ONNX Runtime 1.31.0" FORCE)
endif()
if (NOT IS_DIRECTORY "${KAIGISCRIPT_ONNXRUNTIME_DIR}")
	message(FATAL_ERROR "KAIGISCRIPT_ONNXRUNTIME_DIR must point to an unpacked ONNX Runtime; got '${KAIGISCRIPT_ONNXRUNTIME_DIR}'")
endif()
if (ANDROID)
	set(ENV{SHERPA_ONNXRUNTIME_INCLUDE_DIR} "${KAIGISCRIPT_ONNXRUNTIME_DIR}/headers")
	set(ENV{SHERPA_ONNXRUNTIME_LIB_DIR} "${KAIGISCRIPT_ONNXRUNTIME_DIR}/jni/${ANDROID_ABI}")
else()
	set(ENV{SHERPA_ONNXRUNTIME_INCLUDE_DIR} "${KAIGISCRIPT_ONNXRUNTIME_DIR}/include")
	set(ENV{SHERPA_ONNXRUNTIME_LIB_DIR} "${KAIGISCRIPT_ONNXRUNTIME_DIR}/lib")
endif()

# Pinned FetchContent dependencies of sherpa-onnx v1.13.8 (TTS disabled, so espeak/piper omitted).
set(_kaigiscript_sherpa_dependencies
	"kaldi_native_fbank|https://github.com/csukuangfj/kaldi-native-fbank.git|v1.22.3"
	"kissfft|https://github.com/mborgerding/kissfft.git|febd4caeed32e33ad8b2e0bb5ea77542c40f18ec"
	"kaldi_decoder|https://github.com/k2-fsa/kaldi-decoder.git|v0.3.0"
	"kaldifst|https://github.com/k2-fsa/kaldifst.git|v1.8.0"
	"simple-sentencepiece|https://github.com/pkufool/simple-sentencepiece.git|v0.7"
	"json|https://github.com/nlohmann/json.git|v3.12.0"
	"hclust_cpp|https://github.com/csukuangfj/hclust-cpp.git|2026-02-25"
	"eigen|https://gitlab.com/libeigen/eigen.git|5.0.1"
	"openfst|https://github.com/csukuangfj/openfst.git|v1.8.5-2026-07-09"
)
foreach(_dependency IN LISTS _kaigiscript_sherpa_dependencies)
	string(REPLACE "|" ";" _parts "${_dependency}")
	list(GET _parts 0 _name)
	list(GET _parts 1 _url)
	list(GET _parts 2 _tag)
	import_remote("${_url}" TAG "${_tag}" ALIAS "sherpa_dep_${_name}" NO_CMAKE NO_SUBMODULES)
	string(TOUPPER "${_name}" _upper)
	set(FETCHCONTENT_SOURCE_DIR_${_upper} "${sherpa_dep_${_name}_path}" CACHE PATH "" FORCE)
endforeach()
set(FETCHCONTENT_FULLY_DISCONNECTED ON CACHE BOOL "" FORCE)

set(SHERPA_ONNX_ENABLE_C_API ON CACHE INTERNAL "" FORCE)
set(SHERPA_ONNX_ENABLE_TTS OFF CACHE INTERNAL "" FORCE)
set(SHERPA_ONNX_ENABLE_PYTHON OFF CACHE INTERNAL "" FORCE)
set(SHERPA_ONNX_ENABLE_TESTS OFF CACHE INTERNAL "" FORCE)
set(SHERPA_ONNX_ENABLE_PORTAUDIO OFF CACHE INTERNAL "" FORCE)
set(SHERPA_ONNX_ENABLE_WEBSOCKET OFF CACHE INTERNAL "" FORCE)
set(SHERPA_ONNX_ENABLE_JNI OFF CACHE INTERNAL "" FORCE)
set(SHERPA_ONNX_ENABLE_BINARY OFF CACHE INTERNAL "" FORCE)
set(SHERPA_ONNX_BUILD_C_API_EXAMPLES OFF CACHE INTERNAL "" FORCE)
set(SHERPA_ONNX_ENABLE_GPU OFF CACHE INTERNAL "" FORCE)
set(SHERPA_ONNX_ENABLE_SPEAKER_DIARIZATION OFF CACHE INTERNAL "" FORCE)
set(SHERPA_ONNX_USE_PRE_INSTALLED_ONNXRUNTIME_IF_AVAILABLE ON CACHE INTERNAL "" FORCE)

set(_kaigiscript_cxx_standard "${CMAKE_CXX_STANDARD}")
set(CMAKE_CXX_STANDARD 17)

import_remote("https://github.com/k2-fsa/sherpa-onnx.git"
  TAG "v1.13.8"
  ALIAS sherpa_onnx
  PATCH "${CMAKE_CURRENT_LIST_DIR}/patches/sherpa-onnx.patch"
  NO_SUBMODULES
)

set(CMAKE_CXX_STANDARD "${_kaigiscript_cxx_standard}")
