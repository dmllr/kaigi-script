# GoogleTest and GoogleMock for host-side native unit tests (ADR-0002).
include_guard(GLOBAL)

set(BUILD_GMOCK ON CACHE INTERNAL "" FORCE)
set(INSTALL_GTEST OFF CACHE INTERNAL "" FORCE)
set(GTEST_HAS_ABSL OFF CACHE INTERNAL "" FORCE)
set(gtest_build_tests OFF CACHE INTERNAL "" FORCE)
set(gtest_build_samples OFF CACHE INTERNAL "" FORCE)
set(gmock_build_tests OFF CACHE INTERNAL "" FORCE)
set(gtest_force_shared_crt OFF CACHE INTERNAL "" FORCE)

import_remote("https://github.com/google/googletest.git"
  TAG "v1.18.0"
  ALIAS googletest
  NO_SUBMODULES
)
