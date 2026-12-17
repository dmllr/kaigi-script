# Shared CMake setup for paialt native code. Include it right after project() from every CMake
# entry point (Android app JNI build, host-side native tests):
#
#   include("<relative path>/src/cmake/setup.cmake" NO_POLICY_SCOPE)
#
# NO_POLICY_SCOPE is required: without it the cmake_policy() calls below are reverted when the
# include returns.

include_guard(GLOBAL)

# The repository root is derived from this file's location (src/cmake), so configuring works
# in any checkout, export or CI workspace without depending on git.
get_filename_component(REPO_ROOT "${CMAKE_CURRENT_LIST_DIR}/../.." ABSOLUTE)
set(REPO_ROOT "${REPO_ROOT}" CACHE INTERNAL "Repository root")
set(PAIALT_IMPORTED_DIR "${REPO_ROOT}/_imported" CACHE INTERNAL "Third-party sources cloned by import_remote")

if (MSVC)
  # Static runtime everywhere, consistent with imported dependencies.
  set(CMAKE_MSVC_RUNTIME_LIBRARY "MultiThreaded$<$<CONFIG:Debug>:Debug>")
  # Defaults may still inject /MD or /MDd; strip them so CMAKE_MSVC_RUNTIME_LIBRARY is the only
  # source of truth and D9025 override warnings do not appear.
  string(REGEX REPLACE "/MDd?" "" CMAKE_CXX_FLAGS_DEBUG "${CMAKE_CXX_FLAGS_DEBUG}")
  string(REGEX REPLACE "/MDd?" "" CMAKE_CXX_FLAGS_RELEASE "${CMAKE_CXX_FLAGS_RELEASE}")
  string(APPEND CMAKE_CXX_FLAGS " /bigobj")
  add_compile_definitions(_CRT_SECURE_NO_WARNINGS)
endif()

enable_language(C)
enable_language(CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)
set(CMAKE_C_STANDARD 17)
set(CMAKE_C_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# Policies: honour normal variables for option() in imported projects (CMP0077), visibility
# presets for all target types (CMP0063), extraction timestamps for archives (CMP0135).
# The CMAKE_POLICY_DEFAULT_* variables reach imported projects that call
# cmake_minimum_required() with an older version.
set(CMAKE_POLICY_DEFAULT_CMP0063 NEW)
set(CMAKE_POLICY_DEFAULT_CMP0077 NEW)
cmake_policy(SET CMP0063 NEW)
cmake_policy(SET CMP0077 NEW)
if (CMAKE_VERSION VERSION_GREATER_EQUAL "3.24.0")
  set(CMAKE_POLICY_DEFAULT_CMP0135 NEW)
  cmake_policy(SET CMP0135 NEW)
endif()

list(PREPEND CMAKE_MODULE_PATH "${CMAKE_CURRENT_LIST_DIR}/modules")

# Clone third-party sources once per repository, shared by all ABIs and build types.
set(import_remote_path "${PAIALT_IMPORTED_DIR}" CACHE STRING "Folder for importing projects")
include("${CMAKE_CURRENT_LIST_DIR}/import_remote.cmake")
