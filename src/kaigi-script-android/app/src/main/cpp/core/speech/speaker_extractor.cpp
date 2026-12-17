#include "speech/speaker_extractor.h"

#include "common/model_files.h"
#include "sherpa-onnx/c-api/c-api.h"

#include <cstring>

namespace kaigiscript::speech {

struct SpeakerExtractor::Impl {
    const SherpaOnnxSpeakerEmbeddingExtractor* extractor = nullptr;
    int dim = 0;

    ~Impl() {
        if (extractor != nullptr) SherpaOnnxDestroySpeakerEmbeddingExtractor(extractor);
    }
};

std::unique_ptr<SpeakerExtractor> SpeakerExtractor::load(const std::filesystem::path& model, int threads) {
    requireFile(model);
    SherpaOnnxSpeakerEmbeddingExtractorConfig config;
    std::memset(&config, 0, sizeof(config));
    const std::string modelPath = model.string();
    config.model = modelPath.c_str();
    config.num_threads = threads;
    config.debug = 0;
    config.provider = "cpu";
    const auto* raw = SherpaOnnxCreateSpeakerEmbeddingExtractor(&config);
    if (raw == nullptr) {
        throw NativeError(NativeErrorCode::kModelLoadFailed,
                          "failed to load speaker embedding model from " + model.string());
    }
    auto impl = std::make_unique<Impl>();
    impl->extractor = raw;
    impl->dim = SherpaOnnxSpeakerEmbeddingExtractorDim(raw);
    return std::unique_ptr<SpeakerExtractor>(new SpeakerExtractor(std::move(impl)));
}

SpeakerExtractor::SpeakerExtractor(std::unique_ptr<Impl> impl) : impl_(std::move(impl)) {}
SpeakerExtractor::~SpeakerExtractor() = default;

int SpeakerExtractor::dimension() const { return impl_->dim; }

std::vector<float> SpeakerExtractor::extract(std::span<const float> samples, int sampleRate) const {
    if (samples.empty()) throw NativeError(NativeErrorCode::kInvalidInput, "no audio for speaker embedding");
    const auto* stream = SherpaOnnxSpeakerEmbeddingExtractorCreateStream(impl_->extractor);
    if (stream == nullptr) {
        throw NativeError(NativeErrorCode::kInferenceFailed, "failed to create speaker embedding stream");
    }
    SherpaOnnxOnlineStreamAcceptWaveform(stream, sampleRate, samples.data(), static_cast<int32_t>(samples.size()));
    SherpaOnnxOnlineStreamInputFinished(stream);
    std::vector<float> out;
    if (SherpaOnnxSpeakerEmbeddingExtractorIsReady(impl_->extractor, stream)) {
        const float* vec = SherpaOnnxSpeakerEmbeddingExtractorComputeEmbedding(impl_->extractor, stream);
        if (vec != nullptr) {
            out.assign(vec, vec + impl_->dim);
            SherpaOnnxSpeakerEmbeddingExtractorDestroyEmbedding(vec);
        }
    }
    SherpaOnnxDestroyOnlineStream(stream);
    if (out.empty()) {
        throw NativeError(NativeErrorCode::kInferenceFailed, "audio too short for speaker embedding");
    }
    return out;
}

}  // namespace kaigiscript::speech
