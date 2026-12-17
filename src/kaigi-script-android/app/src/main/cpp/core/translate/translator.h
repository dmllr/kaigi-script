#pragma once

#include <filesystem>
#include <memory>
#include <string>
#include <vector>

namespace kaigiscript::translate {

struct TranslatorOptions {
    std::filesystem::path directory;
    int threads = 2;
    int maxNewTokens = 256;
};

struct LanguageDirection {
    std::string source;
    std::string target;
};

struct Translation {
    std::string text;
    int inputTokens = 0;
    int outputTokens = 0;
    double millis = 0.0;
};

class Translator {
public:
    static std::unique_ptr<Translator> load(const TranslatorOptions& options);
    ~Translator();
    Translator(const Translator&) = delete;
    Translator& operator=(const Translator&) = delete;

    Translation translate(const std::string& text, const LanguageDirection& direction = {}) const;
    std::vector<long long> encode(const std::string& text, const std::string& sourceLanguage = {}) const;
    bool multilingual() const;

private:
    struct Impl;
    explicit Translator(std::unique_ptr<Impl> impl);
    std::unique_ptr<Impl> impl_;
};

}  // namespace kaigiscript::translate
