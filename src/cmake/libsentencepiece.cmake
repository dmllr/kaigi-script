# SentencePiece for the translation models' tokenizers (ADR-0005). Target: sentencepiece-static.
include_guard(GLOBAL)

set(SPM_ENABLE_SHARED OFF CACHE INTERNAL "" FORCE)
set(SPM_BUILD_TEST OFF CACHE INTERNAL "" FORCE)
set(SPM_ENABLE_TCMALLOC OFF CACHE INTERNAL "" FORCE)
set(SPM_ENABLE_NFKC_COMPILE OFF CACHE INTERNAL "" FORCE)
set(SPM_PROTOBUF_PROVIDER "internal" CACHE INTERNAL "" FORCE)
set(SPM_ABSL_PROVIDER "internal" CACHE INTERNAL "" FORCE)

import_remote("https://github.com/google/sentencepiece.git"
  TAG "v0.2.1"
  ALIAS sentencepiece
  NO_SUBMODULES
)

target_include_directories(sentencepiece-static INTERFACE "${sentencepiece_path}/src")

foreach(_kaigiscript_spm_target spm_encode spm_decode spm_normalize spm_train spm_export_vocab sentencepiece_train-static)
	if (TARGET ${_kaigiscript_spm_target})
		set_target_properties(${_kaigiscript_spm_target} PROPERTIES EXCLUDE_FROM_ALL ON)
	endif()
endforeach()
if (ANDROID)
	target_link_libraries(sentencepiece-static INTERFACE log)
endif()
