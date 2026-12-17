#include "speech/recognizer.h"

#include "common/model_files.h"
#include "sherpa-onnx/c-api/cxx-api.h"

#include <cctype>
#include <chrono>

namespace kaigiscript::speech {

struct Recognizer::Impl {
    sherpa_onnx::cxx::OfflineRecognizer recognizer;
};

namespace {

sherpa_onnx::cxx::OfflineRecognizerConfig configFor(const RecognizerOptions& options) {
    requireDirectory(options.directory);
    const auto& dir = options.directory;
    sherpa_onnx::cxx::OfflineRecognizerConfig config;
    config.model_config.num_threads = options.threads;
    config.decoding_method = "greedy_search";
    switch (options.model) {
        case RecognizerModel::kNemoCtc:
            config.model_config.nemo_ctc.model = requireMatchingFile(dir, "model", ".onnx").string();
            config.model_config.tokens = requireFile(dir, "tokens.txt").string();
            break;
        case RecognizerModel::kSenseVoice:
            config.model_config.sense_voice.model = requireMatchingFile(dir, "model", ".onnx").string();
            config.model_config.sense_voice.language = options.language;
            config.model_config.sense_voice.use_itn = true;
            config.model_config.tokens = requireFile(dir, "tokens.txt").string();
            break;
        case RecognizerModel::kTransducer:
            config.model_config.transducer.encoder = requireMatchingFile(dir, "encoder", ".onnx").string();
            config.model_config.transducer.decoder = requireMatchingFile(dir, "decoder", ".onnx").string();
            config.model_config.transducer.joiner = requireMatchingFile(dir, "joiner", ".onnx").string();
            config.model_config.tokens = requireFile(dir, "tokens.txt").string();
            break;
        case RecognizerModel::kWhisper:
            config.model_config.whisper.encoder = requireMatchingFile(dir, "", "encoder.int8.onnx").string();
            config.model_config.whisper.decoder = requireMatchingFile(dir, "", "decoder.int8.onnx").string();
            config.model_config.whisper.language = options.language == "auto" ? "" : options.language;
            config.model_config.tokens = requireMatchingFile(dir, "", "tokens.txt").string();
            break;
    }
    return config;
}

std::string normalizeLanguageTag(const std::string& reported) {
    std::string code;
    for (char c : reported) {
        const auto byte = static_cast<unsigned char>(c);
        if (std::isalpha(byte)) code += static_cast<char>(std::tolower(byte));
    }
    return code;
}

}  // namespace

std::unique_ptr<Recognizer> Recognizer::load(const RecognizerOptions& options) {
    auto recognizer = sherpa_onnx::cxx::OfflineRecognizer::Create(configFor(options));
    if (recognizer.Get() == nullptr) {
        throw NativeError(NativeErrorCode::kModelLoadFailed,
                          "failed to load recognizer from " + options.directory.string());
    }
    return std::unique_ptr<Recognizer>(new Recognizer(std::make_unique<Impl>(Impl{std::move(recognizer)})));
}

Recognizer::Recognizer(std::unique_ptr<Impl> impl) : impl_(std::move(impl)) {}
Recognizer::~Recognizer() = default;

Transcript Recognizer::transcribe(std::span<const float> samples, int sampleRate) const {
    if (samples.empty()) throw NativeError(NativeErrorCode::kInvalidInput, "no audio to transcribe");
    if (sampleRate < 8000 || sampleRate > 192000) {
        throw NativeError(NativeErrorCode::kInvalidInput, "unsupported sample rate " + std::to_string(sampleRate));
    }
    const auto start = std::chrono::steady_clock::now();
    auto stream = impl_->recognizer.CreateStream();
    stream.AcceptWaveform(sampleRate, samples.data(), static_cast<int32_t>(samples.size()));
    impl_->recognizer.Decode(&stream);
    const auto result = impl_->recognizer.GetResult(&stream);
    const double millis = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - start).count();
    return Transcript{
        .text = result.text,
        .language = normalizeLanguageTag(result.lang),
        .audioMillis = 1000.0 * static_cast<double>(samples.size()) / sampleRate,
        .decodeMillis = millis,
        .tokenStarts = result.timestamps.size() == result.tokens.size() ? result.timestamps : std::vector<float>{},
    };
}

}  // namespace kaigiscript::speech
