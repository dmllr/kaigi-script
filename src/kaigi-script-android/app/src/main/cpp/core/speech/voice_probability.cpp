#include "speech/voice_probability.h"

#include "common/model_files.h"
#include "sherpa-onnx/csrc/vad-model.h"

#include <string>

namespace kaigiscript::speech {

struct VoiceProbability::Impl {
    std::unique_ptr<sherpa_onnx::VadModel> model;
};

std::unique_ptr<VoiceProbability> VoiceProbability::load(const std::filesystem::path& model) {
    requireFile(model);
    sherpa_onnx::VadModelConfig config;
    config.silero_vad.model = model.string();
    config.silero_vad.window_size = kWindowSize;
    config.sample_rate = kSampleRate;
    config.num_threads = 1;
    if (!config.Validate()) {
        throw NativeError(NativeErrorCode::kModelLoadFailed, "invalid voice detection model " + model.string());
    }
    auto vad = sherpa_onnx::VadModel::Create(config);
    if (vad == nullptr || vad->WindowSize() != kWindowSize) {
        throw NativeError(NativeErrorCode::kModelLoadFailed,
                          "failed to load voice detection model from " + model.string());
    }
    return std::unique_ptr<VoiceProbability>(new VoiceProbability(std::make_unique<Impl>(Impl{std::move(vad)})));
}

VoiceProbability::VoiceProbability(std::unique_ptr<Impl> impl) : impl_(std::move(impl)) {}
VoiceProbability::~VoiceProbability() = default;

float VoiceProbability::of(std::span<const float> window) {
    if (window.size() != kWindowSize) {
        throw NativeError(NativeErrorCode::kInvalidInput,
                          "window must have " + std::to_string(kWindowSize) + " samples, got " +
                              std::to_string(window.size()));
    }
    return impl_->model->Compute(window.data(), kWindowSize);
}

void VoiceProbability::reset() { impl_->model->Reset(); }

}  // namespace kaigiscript::speech
