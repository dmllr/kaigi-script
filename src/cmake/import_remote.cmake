# import_remote(<git url or path>
#     TAG <tag | full commit SHA>            required; branches are rejected
#     [ALIAS <name>]                         sets <name>_path and <name>_binary_path
#     [DST <dir>]                            clone root; the checkout goes to <dir>/<key>/<tag>
#     [CMAKE <subdir>]                       subdirectory holding the project's CMakeLists.txt
#     [PATCH <file>]                         applied once after checkout
#     [GIT_CONFIG "<action> <key> <value>" ...]
#     [NO_CMAKE]                             clone only, do not add_subdirectory
#     [NO_SUBMODULES])                       skip the imported project's own submodules
#
# Only the pinned commit is fetched (depth 1). A relative path is resolved against the calling
# CMakeLists.txt. git never prompts for credentials and each git call is limited to
# import_remote_git_timeout seconds, so an unreachable or private remote fails the configure
# instead of hanging it.
#
# A checkout is reused across configure runs while its stamp (source, tag, patch hash, git config,
# submodule mode) matches. A changed stamp, an interrupted clone or a missing stamp triggers a
# clean re-clone.

include_guard(GLOBAL)

set(import_remote_path "${CMAKE_CURRENT_BINARY_DIR}${CMAKE_FILES_DIRECTORY}/_imported"
		CACHE STRING "Folder for importing projects")
set(import_remote_bin_path "${CMAKE_CURRENT_BINARY_DIR}${CMAKE_FILES_DIRECTORY}/_imported.build"
		CACHE STRING "Binary dir for building projects")
set(import_remote_default_cmake_root "."
		CACHE STRING "Default subdirectory where to find the main CMakeLists.txt")
set(import_remote_git_timeout 1800
		CACHE STRING "Maximum duration of a single git command in seconds")

find_package(Git REQUIRED)

function(_ir_msg text)
	message(STATUS "{import-remote} ${text}")
endfunction()

# Runs git in <destdir> and stores its trimmed stdout in <out_var>; fails the configure on error.
# GIT_TERMINAL_PROMPT and GCM_INTERACTIVE suppress terminal and Git Credential Manager prompts,
# which would otherwise block a configure running under Gradle with no visible console.
function(_ir_git_capture destdir out_var)
	execute_process(
			COMMAND "${CMAKE_COMMAND}" -E env GIT_TERMINAL_PROMPT=0 GCM_INTERACTIVE=never
					"${GIT_EXECUTABLE}" ${ARGN}
			WORKING_DIRECTORY "${destdir}"
			TIMEOUT "${import_remote_git_timeout}"
			RESULT_VARIABLE exitstatus
			OUTPUT_VARIABLE out
			ERROR_VARIABLE err
			OUTPUT_STRIP_TRAILING_WHITESPACE
	)
	if (NOT exitstatus EQUAL 0)
		list(JOIN ARGN " " cmd)
		message(FATAL_ERROR "{import-remote} 'git ${cmd}' failed in '${destdir}' (${exitstatus}):\n${err}")
	endif()
	set("${out_var}" "${out}" PARENT_SCOPE)
endfunction()

function(_ir_git destdir)
	_ir_git_capture("${destdir}" ignored ${ARGN})
endfunction()

# Remote sources are scheme URLs (https://host/path) or scp-like (user@host:path); a Windows
# drive letter (C:/path) is a local path, not an scp host.
function(_ir_is_remote out_var source)
	if (source MATCHES "^[a-zA-Z][a-zA-Z0-9+.-]*://")
		set(remote TRUE)
	elseif (source MATCHES "^[^/\\\\]+:" AND NOT source MATCHES "^[a-zA-Z]:[/\\\\]")
		set(remote TRUE)
	else()
		set(remote FALSE)
	endif()
	set("${out_var}" "${remote}" PARENT_SCOPE)
endfunction()

# git resolves a relative remote path against the checkout directory, so local paths are made
# absolute relative to the calling CMakeLists.txt first.
function(_ir_resolve_source out_var source)
	_ir_is_remote(remote "${source}")
	if (remote)
		set("${out_var}" "${source}" PARENT_SCOPE)
	else()
		get_filename_component(resolved "${source}" ABSOLUTE BASE_DIR "${CMAKE_CURRENT_SOURCE_DIR}")
		set("${out_var}" "${resolved}" PARENT_SCOPE)
	endif()
endfunction()

# Maps a source or tag to a directory name. All spellings of one repository (https or ssh,
# with or without .git, trailing slash) produce the same key, so duplicate imports are detected.
function(_ir_make_key out_var value)
	set(key "${value}")
	_ir_is_remote(remote "${key}")
	if (key MATCHES "^[a-zA-Z][a-zA-Z0-9+.-]*://")
		string(REGEX REPLACE "^[a-zA-Z][a-zA-Z0-9+.-]*://" "" key "${key}")
	elseif (remote)
		string(REGEX REPLACE "^([^:]+):" "\\1/" key "${key}")
	endif()
	string(REGEX REPLACE "^[^@/]+@" "" key "${key}")
	string(REGEX REPLACE "/+$" "" key "${key}")
	string(REGEX REPLACE "\\.git$" "" key "${key}")
	string(REGEX REPLACE "[^a-zA-Z0-9/_-]+" "-" key "${key}")
	string(REGEX REPLACE "-+" "-" key "${key}")
	string(REGEX REPLACE "^[-/]+" "" key "${key}")
	set("${out_var}" "${key}" PARENT_SCOPE)
endfunction()

function(_ir_checkout)
	set(options NO_SUBMODULES)
	set(one_value URL TAG DESTDIR PATCH PROJECT_ID)
	set(multi_value GIT_CONFIG)
	cmake_parse_arguments(ARG "${options}" "${one_value}" "${multi_value}" ${ARGN})

	get_filename_component(destdir "${ARG_DESTDIR}" ABSOLUTE)
	get_filename_component(parent "${destdir}" DIRECTORY)
	file(MAKE_DIRECTORY "${parent}")

	set(patch_hash "none")
	if (ARG_PATCH)
		if (NOT EXISTS "${ARG_PATCH}")
			message(FATAL_ERROR "{import-remote} patch '${ARG_PATCH}' not found")
		endif()
		file(SHA256 "${ARG_PATCH}" patch_hash)
	endif()
	set(stamp "source=${ARG_URL}|tag=${ARG_TAG}|patch=${patch_hash}|git_config=${ARG_GIT_CONFIG}|no_submodules=${ARG_NO_SUBMODULES}")
	set(stamp_file "${destdir}.stamp")

	# Several ABIs configure in parallel under Gradle; serialize work on the same checkout.
	file(LOCK "${destdir}.lock" GUARD FUNCTION TIMEOUT 600)

	set(current_stamp "")
	if (EXISTS "${stamp_file}" AND EXISTS "${destdir}/.git")
		file(READ "${stamp_file}" current_stamp)
	endif()
	if ("${current_stamp}" STREQUAL "${stamp}")
		return()
	endif()

	if (EXISTS "${destdir}")
		_ir_msg("re-cloning ${ARG_PROJECT_ID} [${ARG_TAG}]: checkout is stale or incomplete")
		file(REMOVE_RECURSE "${destdir}")
	endif()
	file(REMOVE "${stamp_file}")

	_ir_msg("cloning ${ARG_PROJECT_ID} [${ARG_TAG}]")
	file(MAKE_DIRECTORY "${destdir}")
	_ir_git("${destdir}" init --quiet .)
	# Keep upstream line endings and allow deep source trees regardless of the user's git config.
	_ir_git("${destdir}" config core.autocrlf false)
	_ir_git("${destdir}" config core.longpaths true)
	_ir_git("${destdir}" remote add origin "${ARG_URL}")
	foreach(config_entry IN LISTS ARG_GIT_CONFIG)
		separate_arguments(config_args UNIX_COMMAND "${config_entry}")
		list(LENGTH config_args config_len)
		if (NOT config_len EQUAL 3)
			message(FATAL_ERROR "{import-remote} GIT_CONFIG entry must be '<action> <key> <value>': '${config_entry}'")
		endif()
		list(GET config_args 0 action)
		list(GET config_args 1 key)
		list(GET config_args 2 value)
		_ir_git("${destdir}" config "--${action}" "${key}" "${value}")
	endforeach()

	string(LENGTH "${ARG_TAG}" tag_length)
	if (ARG_TAG MATCHES "^[0-9a-f]+$" AND (tag_length EQUAL 40 OR tag_length EQUAL 64))
		set(fetch_ref "${ARG_TAG}")
	else()
		_ir_git_capture("${destdir}" remote_tag ls-remote --tags origin "refs/tags/${ARG_TAG}")
		if (remote_tag STREQUAL "")
			message(FATAL_ERROR "{import-remote} '${ARG_TAG}' is not a tag in ${ARG_URL}: pin a release tag or a full commit SHA")
		endif()
		# The full ref name avoids picking a branch that happens to share the tag's name.
		set(fetch_ref "refs/tags/${ARG_TAG}")
	endif()
	_ir_git("${destdir}" fetch --depth 1 --no-tags origin "${fetch_ref}")
	_ir_git("${destdir}" -c advice.detachedHead=false checkout --detach "FETCH_HEAD^{commit}")

	if (NOT ARG_NO_SUBMODULES)
		_ir_git("${destdir}" submodule sync --recursive)
		_ir_git("${destdir}" submodule update --init --recursive)
	endif()
	if (ARG_PATCH)
		_ir_msg("applying ${ARG_PATCH} to ${ARG_PROJECT_ID}")
		_ir_git("${destdir}" apply --ignore-space-change --ignore-whitespace "${ARG_PATCH}")
	endif()

	file(WRITE "${stamp_file}" "${stamp}")
endfunction()

function(import_remote url)
	set(options NO_CMAKE NO_SUBMODULES)
	set(one_value TAG ALIAS CMAKE DST PATCH)
	set(multi_value GIT_CONFIG)
	cmake_parse_arguments(ARG "${options}" "${one_value}" "${multi_value}" ${ARGN})

	if (NOT url)
		message(FATAL_ERROR "{import-remote} repository URL is required")
	endif()
	if (NOT ARG_TAG)
		message(FATAL_ERROR "{import-remote} TAG is required for '${url}': pin a tag or commit SHA")
	endif()
	if (ARG_UNPARSED_ARGUMENTS)
		message(FATAL_ERROR "{import-remote} unknown arguments for '${url}': ${ARG_UNPARSED_ARGUMENTS}")
	endif()

	set(alias "${ARG_ALIAS}")
	if (NOT alias)
		set(alias "${url}")
	endif()
	set(dst_root "${ARG_DST}")
	if (NOT dst_root)
		set(dst_root "${import_remote_path}")
	endif()
	set(cmake_root "${ARG_CMAKE}")
	if (NOT cmake_root)
		set(cmake_root "${import_remote_default_cmake_root}")
	endif()

	_ir_resolve_source(source "${url}")
	_ir_make_key(key "${source}")
	set(binary_dir "${import_remote_bin_path}/${key}")

	# Global properties live for exactly one configure run, so a changed tag is picked up next time.
	get_property(previous_tag GLOBAL PROPERTY "_ir_tag:${key}")
	if (NOT "${previous_tag}" STREQUAL "")
		if (NOT "${previous_tag}" STREQUAL "${ARG_TAG}")
			message(FATAL_ERROR "{import-remote} ${url} already imported at '${previous_tag}', requested '${ARG_TAG}'")
		endif()
		_ir_msg("${url} [${ARG_TAG}] already imported, skipping")
		get_property(destdir GLOBAL PROPERTY "_ir_dir:${key}")
		set("${alias}_path" "${destdir}" CACHE STRING "" FORCE)
		set("${alias}_binary_path" "${binary_dir}" CACHE STRING "" FORCE)
		return()
	endif()

	_ir_make_key(tag_dir "${ARG_TAG}")
	set(destdir "${dst_root}/${key}/${tag_dir}")
	set_property(GLOBAL PROPERTY "_ir_tag:${key}" "${ARG_TAG}")
	set_property(GLOBAL PROPERTY "_ir_dir:${key}" "${destdir}")

	set(checkout_args URL "${source}" TAG "${ARG_TAG}" DESTDIR "${destdir}" PROJECT_ID "${url}")
	if (ARG_PATCH)
		list(APPEND checkout_args PATCH "${ARG_PATCH}")
	endif()
	if (ARG_GIT_CONFIG)
		list(APPEND checkout_args GIT_CONFIG ${ARG_GIT_CONFIG})
	endif()
	if (ARG_NO_SUBMODULES)
		list(APPEND checkout_args NO_SUBMODULES)
	endif()
	_ir_checkout(${checkout_args})

	set("${alias}_path" "${destdir}" CACHE STRING "" FORCE)
	set("${alias}_binary_path" "${binary_dir}" CACHE STRING "" FORCE)
	if (NOT ARG_NO_CMAKE)
		add_subdirectory("${destdir}/${cmake_root}" "${binary_dir}" EXCLUDE_FROM_ALL)
	endif()
endfunction()
