#pragma once

#include <filesystem>
#include <memory>
#include <span>

namespace kaigiscript::speech {

class VoiceProbability {
public:
    static constexpr int kSampleRate = 16000;
    static constexpr int kWindowSize = 512;

    static std::unique_ptr<VoiceProbability> load(const std::filesystem::path& model);
    ~VoiceProbability();
    VoiceProbability(const VoiceProbability&) = delete;
    VoiceProbability& operator=(const VoiceProbability&) = delete;

    float of(std::span<const float> window);
    void reset();

private:
    struct Impl;
    explicit VoiceProbability(std::unique_ptr<Impl> impl);
    std::unique_ptr<Impl> impl_;
};

}  // namespace kaigiscript::speech
