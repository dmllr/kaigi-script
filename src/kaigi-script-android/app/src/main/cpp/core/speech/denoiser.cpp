#include "speech/denoiser.h"

#include "common/model_files.h"
#include "sherpa-onnx/c-api/cxx-api.h"

namespace kaigiscript::speech {

struct Denoiser::Impl {
    sherpa_onnx::cxx::OnlineSpeechDenoiser denoiser;
};

std::unique_ptr<Denoiser> Denoiser::load(const std::filesystem::path& model, DenoiserKind kind, int threads) {
    requireFile(model);
    sherpa_onnx::cxx::OnlineSpeechDenoiserConfig config;
    switch (kind) {
        case DenoiserKind::kGtcrn:
            config.model.gtcrn.model = model.string();
            break;
        case DenoiserKind::kDpdfNet:
            config.model.dpdfnet.model = model.string();
            break;
    }
    config.model.num_threads = threads;
    auto denoiser = sherpa_onnx::cxx::OnlineSpeechDenoiser::Create(config);
    if (denoiser.Get() == nullptr) {
        throw NativeError(NativeErrorCode::kModelLoadFailed, "failed to load denoiser from " + model.string());
    }
    if (denoiser.GetSampleRate() != kSampleRate) {
        throw NativeError(NativeErrorCode::kModelLoadFailed, "denoiser sample rate must be 16 kHz");
    }
    return std::unique_ptr<Denoiser>(new Denoiser(std::make_unique<Impl>(Impl{std::move(denoiser)})));
}

Denoiser::Denoiser(std::unique_ptr<Impl> impl) : impl_(std::move(impl)) {}
Denoiser::~Denoiser() = default;

std::vector<float> Denoiser::denoise(std::span<const float> samples) {
    if (samples.empty()) return {};
    auto audio = impl_->denoiser.Run(samples.data(), static_cast<int32_t>(samples.size()), kSampleRate);
    return std::move(audio.samples);
}

void Denoiser::reset() { impl_->denoiser.Reset(); }

}  // namespace kaigiscript::speech
