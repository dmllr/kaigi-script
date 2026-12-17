#pragma once

#include <filesystem>
#include <memory>
#include <span>
#include <vector>

namespace kaigiscript::speech {

class SpeakerExtractor {
public:
    static std::unique_ptr<SpeakerExtractor> load(const std::filesystem::path& model, int threads = 2);
    ~SpeakerExtractor();
    SpeakerExtractor(const SpeakerExtractor&) = delete;
    SpeakerExtractor& operator=(const SpeakerExtractor&) = delete;

    int dimension() const;
    std::vector<float> extract(std::span<const float> samples, int sampleRate = 16000) const;

private:
    struct Impl;
    explicit SpeakerExtractor(std::unique_ptr<Impl> impl);
    std::unique_ptr<Impl> impl_;
};

}  // namespace kaigiscript::speech
