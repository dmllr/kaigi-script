cmake_minimum_required(VERSION 3.22)
project(kaigiscript_native_tests LANGUAGES C CXX)
include("${CMAKE_CURRENT_LIST_DIR}/../cmake/setup.cmake" NO_POLICY_SCOPE)
include("${REPO_ROOT}/src/cmake/libgoogletest.cmake")
include("${REPO_ROOT}/src/cmake/libsherpa-onnx.cmake")
include("${REPO_ROOT}/src/cmake/libsentencepiece.cmake")

add_subdirectory("${REPO_ROOT}/src/kaigi-script-android/app/src/main/cpp/core" kaigiscript_core)

enable_testing()
add_executable(kaigiscript_tests utf16_test.cpp)
target_link_libraries(kaigiscript_tests PRIVATE kaigiscript_core GTest::gtest_main)
include(GoogleTest)
gtest_discover_tests(kaigiscript_tests)
