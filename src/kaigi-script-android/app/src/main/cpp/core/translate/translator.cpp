#include "translate/translator.h"

#include "common/model_files.h"

#include <nlohmann/json.hpp>
#include <onnxruntime_cxx_api.h>
#include <sentencepiece_processor.h>

#include <algorithm>
#include <array>
#include <chrono>
#include <fstream>
#include <limits>
#include <optional>
#include <unordered_map>
#include <unordered_set>

namespace kaigiscript::translate {

namespace {

constexpr const char* kWordBoundary = "\xE2\x96\x81";
constexpr int kMaxRepeatedToken = 8;

Ort::Env& environment() {
    static Ort::Env env(ORT_LOGGING_LEVEL_WARNING, "kaigiscript");
    return env;
}

nlohmann::json readJson(const std::filesystem::path& path) {
    std::ifstream file(path, std::ios::binary);
    try {
        return nlohmann::json::parse(file);
    } catch (const nlohmann::json::exception& error) {
        throw NativeError(NativeErrorCode::kModelLoadFailed,
                          "malformed " + path.filename().string() + ": " + error.what());
    }
}

int requireInt(const nlohmann::json& config, const char* key) {
    if (!config.contains(key) || !config[key].is_number_integer()) {
        throw NativeError(NativeErrorCode::kModelLoadFailed, std::string("config.json lacks integer ") + key);
    }
    return config[key].get<int>();
}

std::vector<std::string> namesOf(const Ort::Session& session, bool inputs) {
    Ort::AllocatorWithDefaultOptions allocator;
    const size_t count = inputs ? session.GetInputCount() : session.GetOutputCount();
    std::vector<std::string> names;
    names.reserve(count);
    for (size_t i = 0; i < count; ++i) {
        names.emplace_back(inputs ? session.GetInputNameAllocated(i, allocator).get()
                                  : session.GetOutputNameAllocated(i, allocator).get());
    }
    return names;
}

std::vector<const char*> pointersTo(const std::vector<std::string>& names) {
    std::vector<const char*> pointers;
    pointers.reserve(names.size());
    for (const auto& name : names) pointers.push_back(name.c_str());
    return pointers;
}

Ort::Value viewOf(const Ort::MemoryInfo& memory, Ort::Value& value) {
    auto info = value.GetTensorTypeAndShapeInfo();
    const auto shape = info.GetShape();
    return Ort::Value::CreateTensor<float>(memory, value.GetTensorMutableData<float>(), info.GetElementCount(),
                                           shape.data(), shape.size());
}

std::string detokenize(const std::string& pieces) {
    std::string text;
    for (size_t at = 0; at < pieces.size();) {
        if (pieces.compare(at, 3, kWordBoundary) == 0) {
            text += ' ';
            at += 3;
        } else {
            text += pieces[at++];
        }
    }
    const auto first = text.find_first_not_of(' ');
    if (first == std::string::npos) return {};
    return text.substr(first, text.find_last_not_of(' ') - first + 1);
}

enum class DecoderInput { kInputIds, kEncoderMask, kEncoderHidden, kUseCache, kDecoderPast, kEncoderPast };

}  // namespace

struct Translator::Impl {
    Ort::SessionOptions options;
    Ort::Session encoder{nullptr};
    Ort::Session decoder{nullptr};
    std::vector<std::string> encoderInputs, encoderOutputs, decoderInputs, decoderOutputs;
    std::vector<DecoderInput> decoderInputKinds;
    std::vector<int> pastSource;
    int logitsOutput = -1;
    int64_t heads = 0;
    int64_t headDim = 0;

    sentencepiece::SentencePieceProcessor pieces;
    std::unordered_map<std::string, int64_t> pieceToId;
    std::vector<std::string> idToPiece;
    int64_t unkId = 0;
    int64_t eosId = 0;
    int64_t padId = 0;
    int64_t decoderStartId = 0;
    std::unordered_set<int64_t> bannedIds;
    int maxNewTokens = 256;
    std::unordered_map<std::string, int64_t> languageTokens;
    std::unordered_set<int64_t> addedIds;

    int64_t languageToken(const std::string& code) const {
        const auto found = languageTokens.find(code);
        if (found == languageTokens.end()) {
            throw NativeError(NativeErrorCode::kInvalidInput, "model does not support language \"" + code + "\"");
        }
        return found->second;
    }
};

std::unique_ptr<Translator> Translator::load(const TranslatorOptions& options) {
    requireDirectory(options.directory);
    const auto& dir = options.directory;
    auto impl = std::make_unique<Impl>();
    impl->maxNewTokens = options.maxNewTokens;

    const nlohmann::json config = readJson(requireFile(dir, "config.json"));
    impl->eosId = requireInt(config, "eos_token_id");
    impl->padId = requireInt(config, "pad_token_id");
    impl->decoderStartId = requireInt(config, "decoder_start_token_id");
    impl->bannedIds.insert(impl->padId);
    if (config.contains("bad_words_ids") && config["bad_words_ids"].is_array()) {
        for (const auto& ids : config["bad_words_ids"]) {
            if (ids.is_array() && ids.size() == 1 && ids[0].is_number_integer()) {
                impl->bannedIds.insert(ids[0].get<int64_t>());
            }
        }
    }

    const nlohmann::json vocab = readJson(requireFile(dir, "vocab.json"));
    if (!vocab.is_object() || vocab.empty()) {
        throw NativeError(NativeErrorCode::kModelLoadFailed, "vocab.json is not a piece-to-id object");
    }
    for (const auto& [piece, id] : vocab.items()) {
        if (!id.is_number_integer() || id.get<int64_t>() < 0) {
            throw NativeError(NativeErrorCode::kModelLoadFailed, "vocab.json has a non-integer id");
        }
        const auto value = id.get<int64_t>();
        impl->pieceToId.emplace(piece, value);
        if (static_cast<size_t>(value) >= impl->idToPiece.size()) {
            impl->idToPiece.resize(static_cast<size_t>(value) + 1);
        }
        impl->idToPiece[static_cast<size_t>(value)] = piece;
    }
    const auto unk = impl->pieceToId.find("<unk>");
    if (unk == impl->pieceToId.end()) throw NativeError(NativeErrorCode::kModelLoadFailed, "vocab.json lacks <unk>");
    impl->unkId = unk->second;

    if (std::filesystem::is_regular_file(dir / "tokenizer.json")) {
        const nlohmann::json tokenizer = readJson(dir / "tokenizer.json");
        if (tokenizer.contains("added_tokens") && tokenizer["added_tokens"].is_array()) {
            for (const auto& token : tokenizer["added_tokens"]) {
                if (!token.contains("id") || !token["id"].is_number_integer() ||
                    !token.contains("content") || !token["content"].is_string()) continue;
                const auto id = token["id"].get<int64_t>();
                const auto content = token["content"].get<std::string>();
                impl->addedIds.insert(id);
                if (content.size() > 4 && content.starts_with("__") && content.ends_with("__")) {
                    impl->languageTokens.emplace(content.substr(2, content.size() - 4), id);
                }
            }
        }
        if (impl->languageTokens.empty()) {
            throw NativeError(NativeErrorCode::kModelLoadFailed, "tokenizer.json has no language tokens");
        }
    }

    const auto status = impl->pieces.Load(requireFile(dir, "source.spm").string());
    if (!status.ok()) throw NativeError(NativeErrorCode::kModelLoadFailed, "source.spm: " + status.ToString());

    try {
        impl->options.SetIntraOpNumThreads(options.threads);
        impl->options.SetInterOpNumThreads(1);
        impl->options.SetExecutionMode(ExecutionMode::ORT_SEQUENTIAL);
        impl->options.SetGraphOptimizationLevel(GraphOptimizationLevel::ORT_ENABLE_ALL);
        impl->encoder = Ort::Session(environment(), requireFile(dir, "encoder.onnx").c_str(), impl->options);
        impl->decoder = Ort::Session(environment(), requireFile(dir, "decoder.onnx").c_str(), impl->options);
    } catch (const Ort::Exception& error) {
        throw NativeError(NativeErrorCode::kModelLoadFailed, std::string("ONNX Runtime: ") + error.what());
    }

    impl->encoderInputs = namesOf(impl->encoder, true);
    impl->encoderOutputs = namesOf(impl->encoder, false);
    impl->decoderInputs = namesOf(impl->decoder, true);
    impl->decoderOutputs = namesOf(impl->decoder, false);
    for (size_t i = 0; i < impl->decoderOutputs.size(); ++i) {
        if (impl->decoderOutputs[i] == "logits") impl->logitsOutput = static_cast<int>(i);
    }
    if (impl->logitsOutput < 0) {
        throw NativeError(NativeErrorCode::kModelLoadFailed, "decoder has no logits output");
    }

    for (size_t i = 0; i < impl->decoderInputs.size(); ++i) {
        const std::string& name = impl->decoderInputs[i];
        int source = -1;
        DecoderInput kind;
        if (name == "input_ids") {
            kind = DecoderInput::kInputIds;
        } else if (name == "encoder_attention_mask") {
            kind = DecoderInput::kEncoderMask;
        } else if (name == "encoder_hidden_states") {
            kind = DecoderInput::kEncoderHidden;
        } else if (name == "use_cache_branch") {
            kind = DecoderInput::kUseCache;
        } else if (name.starts_with("past_key_values.")) {
            kind = name.find(".encoder.") != std::string::npos ? DecoderInput::kEncoderPast : DecoderInput::kDecoderPast;
            const std::string present = "present." + name.substr(std::string("past_key_values.").size());
            const auto found = std::find(impl->decoderOutputs.begin(), impl->decoderOutputs.end(), present);
            if (found == impl->decoderOutputs.end()) {
                throw NativeError(NativeErrorCode::kModelLoadFailed, "decoder lacks output " + present);
            }
            source = static_cast<int>(found - impl->decoderOutputs.begin());
            if (impl->heads == 0) {
                const auto shape = impl->decoder.GetInputTypeInfo(i).GetTensorTypeAndShapeInfo().GetShape();
                if (shape.size() != 4 || shape[1] <= 0 || shape[3] <= 0) {
                    throw NativeError(NativeErrorCode::kModelLoadFailed, "unexpected past shape of " + name);
                }
                impl->heads = shape[1];
                impl->headDim = shape[3];
            }
        } else {
            throw NativeError(NativeErrorCode::kModelLoadFailed, "unexpected decoder input " + name);
        }
        impl->decoderInputKinds.push_back(kind);
        impl->pastSource.push_back(source);
    }
    return std::unique_ptr<Translator>(new Translator(std::move(impl)));
}

Translator::Translator(std::unique_ptr<Impl> impl) : impl_(std::move(impl)) {}
Translator::~Translator() = default;

bool Translator::multilingual() const { return !impl_->languageTokens.empty(); }

std::vector<long long> Translator::encode(const std::string& text, const std::string& sourceLanguage) const {
    std::vector<std::string> pieces;
    const auto status = impl_->pieces.Encode(text, &pieces);
    if (!status.ok()) throw NativeError(NativeErrorCode::kInvalidInput, "tokenization failed: " + status.ToString());
    std::vector<long long> ids;
    ids.reserve(pieces.size() + 2);
    if (multilingual()) ids.push_back(impl_->languageToken(sourceLanguage));
    for (size_t i = 0; i < pieces.size() && i < 510; ++i) {
        const auto found = impl_->pieceToId.find(pieces[i]);
        ids.push_back(found == impl_->pieceToId.end() ? impl_->unkId : found->second);
    }
    ids.push_back(impl_->eosId);
    return ids;
}

Translation Translator::translate(const std::string& text, const LanguageDirection& direction) const {
    const auto start = std::chrono::steady_clock::now();
    auto& m = *impl_;
    const std::optional<int64_t> forcedFirst =
        multilingual() ? std::optional(m.languageToken(direction.target)) : std::nullopt;
    const std::vector<long long> encoded = encode(text, direction.source);
    const size_t framing = multilingual() ? 2 : 1;
    if (encoded.size() <= framing) throw NativeError(NativeErrorCode::kInvalidInput, "nothing to translate");

    const auto memory = Ort::MemoryInfo::CreateCpu(OrtArenaAllocator, OrtMemTypeDefault);
    std::vector<int64_t> sourceIds(encoded.begin(), encoded.end());
    std::vector<int64_t> mask(sourceIds.size(), 1);
    const std::array<int64_t, 2> sourceShape{1, static_cast<int64_t>(sourceIds.size())};

    std::vector<int64_t> generated;
    try {
        std::vector<Ort::Value> encoderFeeds;
        for (const auto& name : m.encoderInputs) {
            auto& data = name == "input_ids" ? sourceIds : mask;
            encoderFeeds.push_back(
                Ort::Value::CreateTensor<int64_t>(memory, data.data(), data.size(), sourceShape.data(), sourceShape.size()));
        }
        const auto encoderInputNames = pointersTo(m.encoderInputs);
        const auto encoderOutputNames = pointersTo(m.encoderOutputs);
        auto encoderResult = m.encoder.Run(Ort::RunOptions{nullptr}, encoderInputNames.data(), encoderFeeds.data(),
                                           encoderFeeds.size(), encoderOutputNames.data(), encoderOutputNames.size());
        Ort::Value& hidden = encoderResult.front();

        const auto decoderInputNames = pointersTo(m.decoderInputs);
        const auto decoderOutputNames = pointersTo(m.decoderOutputs);
        const std::array<int64_t, 4> emptyPastShape{1, m.heads, 0, m.headDim};
        float emptyPast = 0.0f;
        const std::array<int64_t, 2> tokenShape{1, 1};
        const std::array<int64_t, 1> flagShape{1};

        std::vector<Ort::Value> stepZero;
        std::vector<Ort::Value> previous;
        int64_t token = m.decoderStartId;
        int repeats = 0;
        const int limit = std::min(m.maxNewTokens, 2 * static_cast<int>(sourceIds.size()) + 16);
        for (int step = 0; step < limit; ++step) {
            const bool useCache = step > 0;
            std::array<int64_t, 1> tokenData{token};
            std::array<bool, 1> flag{useCache};
            std::vector<Ort::Value> feeds;
            feeds.reserve(m.decoderInputs.size());
            for (size_t i = 0; i < m.decoderInputs.size(); ++i) {
                switch (m.decoderInputKinds[i]) {
                    case DecoderInput::kInputIds:
                        feeds.push_back(Ort::Value::CreateTensor<int64_t>(memory, tokenData.data(), 1,
                                                                          tokenShape.data(), tokenShape.size()));
                        break;
                    case DecoderInput::kEncoderMask:
                        feeds.push_back(Ort::Value::CreateTensor<int64_t>(memory, mask.data(), mask.size(),
                                                                          sourceShape.data(), sourceShape.size()));
                        break;
                    case DecoderInput::kEncoderHidden:
                        feeds.push_back(viewOf(memory, hidden));
                        break;
                    case DecoderInput::kUseCache:
                        feeds.push_back(Ort::Value::CreateTensor<bool>(memory, flag.data(), 1, flagShape.data(),
                                                                       flagShape.size()));
                        break;
                    case DecoderInput::kDecoderPast:
                        feeds.push_back(useCache ? viewOf(memory, (step == 1 ? stepZero : previous)[m.pastSource[i]])
                                                 : Ort::Value::CreateTensor<float>(memory, &emptyPast, 0,
                                                                                   emptyPastShape.data(),
                                                                                   emptyPastShape.size()));
                        break;
                    case DecoderInput::kEncoderPast:
                        feeds.push_back(useCache ? viewOf(memory, stepZero[m.pastSource[i]])
                                                 : Ort::Value::CreateTensor<float>(memory, &emptyPast, 0,
                                                                                   emptyPastShape.data(),
                                                                                   emptyPastShape.size()));
                        break;
                }
            }
            auto outputs = m.decoder.Run(Ort::RunOptions{nullptr}, decoderInputNames.data(), feeds.data(),
                                         feeds.size(), decoderOutputNames.data(), decoderOutputNames.size());
            auto& logits = outputs[m.logitsOutput];
            const auto logitsShape = logits.GetTensorTypeAndShapeInfo().GetShape();
            const int64_t vocabulary = logitsShape.back();
            const float* last =
                logits.GetTensorData<float>() + (logits.GetTensorTypeAndShapeInfo().GetElementCount() - vocabulary);
            int64_t best = -1;
            if (step == 0 && forcedFirst) {
                best = *forcedFirst;
            } else {
                float bestScore = -std::numeric_limits<float>::infinity();
                for (int64_t id = 0; id < vocabulary; ++id) {
                    if (last[id] > bestScore && !m.bannedIds.contains(id)) {
                        bestScore = last[id];
                        best = id;
                    }
                }
            }
            if (best < 0 || best == m.eosId) break;
            repeats = (!generated.empty() && generated.back() == best) ? repeats + 1 : 0;
            if (repeats >= kMaxRepeatedToken) break;
            generated.push_back(best);
            token = best;

            feeds.clear();
            if (step == 0) {
                stepZero = std::move(outputs);
            } else {
                previous = std::move(outputs);
            }
        }
    } catch (const Ort::Exception& error) {
        throw NativeError(NativeErrorCode::kInferenceFailed, std::string("ONNX Runtime: ") + error.what());
    }

    std::string pieces;
    for (int64_t id : generated) {
        if (id == m.eosId || id == m.padId || id == m.unkId || m.addedIds.contains(id)) continue;
        if (static_cast<size_t>(id) < m.idToPiece.size()) pieces += m.idToPiece[static_cast<size_t>(id)];
    }
    const double millis = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - start).count();
    return Translation{
        .text = detokenize(pieces),
        .inputTokens = static_cast<int>(sourceIds.size()),
        .outputTokens = static_cast<int>(generated.size()),
        .millis = millis,
    };
}

}  // namespace kaigiscript::translate
