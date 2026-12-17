#pragma once

#include <filesystem>
#include <memory>
#include <span>
#include <vector>

namespace kaigiscript::speech {

enum class DenoiserKind {
    kGtcrn = 1,
    kDpdfNet = 2,
};

class Denoiser {
public:
    static constexpr int kSampleRate = 16000;

    static std::unique_ptr<Denoiser> load(const std::filesystem::path& model, DenoiserKind kind, int threads = 1);
    ~Denoiser();
    Denoiser(const Denoiser&) = delete;
    Denoiser& operator=(const Denoiser&) = delete;

    std::vector<float> denoise(std::span<const float> samples);
    void reset();

private:
    struct Impl;
    explicit Denoiser(std::unique_ptr<Impl> impl);
    std::unique_ptr<Impl> impl_;
};

}  // namespace kaigiscript::speech
