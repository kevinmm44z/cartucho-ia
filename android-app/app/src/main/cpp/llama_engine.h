#pragma once

#include <atomic>
#include <cstdint>
#include <functional>
#include <mutex>
#include <string>
#include <vector>

#include "engram_reader.h"
#include "engram_builder.h"

#include <llama.h>

struct ggml_tensor;

struct LlamaModelInfo {
    std::string path;
    int n_embd = 0;
    int vocab_size = 0;
    int n_ctx = 0;
};

class LLamaEngine {
public:
    ~LLamaEngine();
    using StreamCallback = std::function<void(const std::string&)>;
    using EventCallback = std::function<void(const std::string&)>;

    struct GenerationParams {
        int n_ctx = 1024;
        int n_threads = 4;
        int max_tokens = 256;
        float temperature = 0.7f;
        uint32_t seed = 42;
        bool embeddings = false;
        bool apply_chat_template = true;
        bool enable_thinking = false;
    };

    bool loadModel(const std::string& path, int nThreads, int ctxSize);
    void unloadModel();
    const std::string& lastError() const;

    bool loadCartridge(const std::string& dir);
    void unloadCartridge();
    void setCartridgeEnabled(bool enabled);
    void requestStop();

    bool generateStream(const std::string& prompt, const GenerationParams& params,
                        const StreamCallback& token_callback,
                        const EventCallback& event_callback);

    const EngramTelemetry telemetry() const;
    const LlamaModelInfo& modelInfo() const;

    bool buildCartridge(const std::string& text, const std::string& output_dir,
                        const EngramBuilder::ProgressCallback& progress);

    bool isCartridgeEnabled() const;
    bool isCartridgeCompatible() const;
    void applyResidualToTensor(ggml_tensor* tensor);

private:
    std::string formatPromptWithTemplate(const std::string& userPrompt, bool enableThinking) const;

    mutable std::mutex mutex_;
    std::atomic<bool> stop_requested_{false};

    llama_model* model_ = nullptr;
    llama_context* context_ = nullptr;
    llama_sampler* sampler_ = nullptr;

    LlamaModelInfo info_;
    EngramReader reader_;
    std::atomic<bool> cartridge_enabled_{true};
    std::atomic<bool> cartridge_open_{false};
    double tokens_per_sec_ = 0.0;
    uint64_t prompt_tokens_ = 0;
    uint64_t generated_tokens_ = 0;
    uint64_t ctx_used_ = 0;
    uint64_t ctx_max_ = 0;
    std::vector<int> current_ids_;

    void fail(const std::string& msg);
    std::string last_error_;
};
