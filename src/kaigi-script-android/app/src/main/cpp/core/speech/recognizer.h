#pragma once

#include <filesystem>
#include <memory>
#include <span>
#include <string>
#include <vector>

namespace kaigiscript::speech {

enum class RecognizerModel {
    kNemoCtc = 1,
    kSenseVoice = 2,
    kTransducer = 3,
    kWhisper = 4,
};

struct RecognizerOptions {
    std::filesystem::path directory;
    RecognizerModel model = RecognizerModel::kNemoCtc;
    std::string language = "auto";
    int threads = 4;
};

struct Transcript {
    std::string text;
    std::string language;
    double audioMillis = 0.0;
    double decodeMillis = 0.0;
    std::vector<float> tokenStarts;
};

class Recognizer {
public:
    static std::unique_ptr<Recognizer> load(const RecognizerOptions& options);
    ~Recognizer();
    Recognizer(const Recognizer&) = delete;
    Recognizer& operator=(const Recognizer&) = delete;

    Transcript transcribe(std::span<const float> samples, int sampleRate = 16000) const;

private:
    struct Impl;
    explicit Recognizer(std::unique_ptr<Impl> impl);
    std::unique_ptr<Impl> impl_;
};

}  // namespace kaigiscript::speech
