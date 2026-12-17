#pragma once

#include <stdexcept>
#include <string>

namespace kaigiscript {

enum class NativeErrorCode {
    kModelNotFound = 1,
    kModelLoadFailed = 2,
    kInvalidInput = 3,
    kInferenceFailed = 4,
    kInvalidState = 5,
};

class NativeError : public std::runtime_error {
public:
    NativeError(NativeErrorCode code, const std::string& message) : std::runtime_error(message), code_(code) {}
    NativeErrorCode code() const noexcept { return code_; }

private:
    NativeErrorCode code_;
};

}  // namespace kaigiscript
