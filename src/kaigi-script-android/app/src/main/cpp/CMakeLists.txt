cmake_minimum_required(VERSION 3.22)
project(kaigiscript_jni LANGUAGES C CXX)
include("${CMAKE_CURRENT_LIST_DIR}/../../../../../cmake/setup.cmake" NO_POLICY_SCOPE)
include("${REPO_ROOT}/src/cmake/libsherpa-onnx.cmake")
include("${REPO_ROOT}/src/cmake/libsentencepiece.cmake")

add_subdirectory(core)

add_library(kaigiscript_jni SHARED
    jni/speech_jni.cpp
    jni/translate_jni.cpp
)
target_include_directories(kaigiscript_jni PRIVATE "${CMAKE_CURRENT_LIST_DIR}")
target_link_libraries(kaigiscript_jni PRIVATE kaigiscript_core android log)
target_link_options(kaigiscript_jni PRIVATE "-Wl,--exclude-libs,ALL" "-Wl,-z,max-page-size=16384")
