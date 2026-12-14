#pragma once

#include <cstdint>
#include <functional>
#include <string>
#include <vector>

#include "engram_reader.h"

struct LlamaModelInfo {
    std::string path;
    int n_embd = 0;
    int vocab_size = 0;
};

class LLamaEngine {
public:
    using StreamCallback = std::function<void(const std::string&)>;
    using EventCallback = std::function<void(const std::string&)>;

    bool loadModel(const std::string& path, int nThreads, int ctxSize);
    void unloadModel();

    bool loadCartridge(const std::string& dir);
    void unloadCartridge();
    void setCartridgeEnabled(bool enabled);

    bool generateStream(const std::string& prompt, const StreamCallback& token_callback,
                        const EventCallback& event_callback);

    const EngramTelemetry telemetry() const;
    const LlamaModelInfo& modelInfo() const;

private:
    LlamaModelInfo info_;
    EngramReader reader_;
    bool cartridge_enabled_ = false;
};
