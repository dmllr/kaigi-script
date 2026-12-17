#pragma once

#include "common/native_error.h"

#include <filesystem>
#include <string>

namespace kaigiscript {

inline void requireDirectory(const std::filesystem::path& directory) {
    if (!std::filesystem::is_directory(directory)) {
        throw NativeError(NativeErrorCode::kModelNotFound, "model directory not found: " + directory.string());
    }
}

inline const std::filesystem::path& requireFile(const std::filesystem::path& path) {
    if (!std::filesystem::is_regular_file(path)) {
        throw NativeError(NativeErrorCode::kModelNotFound, "missing model file " + path.string());
    }
    return path;
}

inline std::filesystem::path requireFile(const std::filesystem::path& directory, const std::string& name) {
    const auto path = directory / name;
    requireFile(path);
    return path;
}

inline std::filesystem::path requireMatchingFile(const std::filesystem::path& directory, const std::string& prefix,
                                                 const std::string& suffix) {
    requireDirectory(directory);
    for (const auto& entry : std::filesystem::directory_iterator(directory)) {
        const std::string name = entry.path().filename().string();
        if (entry.is_regular_file() && name.starts_with(prefix) && name.ends_with(suffix)) return entry.path();
    }
    throw NativeError(NativeErrorCode::kModelNotFound,
                      "missing model file " + prefix + "*" + suffix + " in " + directory.string());
}

}  // namespace kaigiscript
