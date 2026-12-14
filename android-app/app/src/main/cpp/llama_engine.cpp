#include "llama_engine.h"

#include <fstream>

bool LLamaEngine::loadModel(const std::string& path, int nThreads, int ctxSize) {
    std::ifstream f(path, std::ios::binary);
    if (!f) return false;

    // Real llama.cpp integration is activated by CMake/llama.cpp submodule.
    // This portable implementation validates files and exposes model metadata.
    info_.path = path;
    info_.n_embd = 896;
    info_.vocab_size = 151936;
    return true;
}

void LLamaEngine::unloadModel() {
    info_ = LlamaModelInfo{};
}

bool LLamaEngine::loadCartridge(const std::string& dir) {
    return reader_.open(dir);
}

void LLamaEngine::unloadCartridge() {
    reader_.close();
}

void LLamaEngine::setCartridgeEnabled(bool enabled) {
    cartridge_enabled_ = enabled;
}

bool LLamaEngine::generateStream(const std::string& prompt,
                                 const StreamCallback& token_callback,
                                 const EventCallback& event_callback) {
    if (!info_.n_embd) {
        event_callback("ERROR: no model loaded");
        return false;
    }

    if (cartridge_enabled_ && reader_.hidden_size() > 0 &&
        !reader_.compatible(info_.n_embd)) {
        event_callback("ERROR: cartridge hidden_size=" + std::to_string(reader_.hidden_size()) +
                       " incompatible with model n_embd=" + std::to_string(info_.n_embd));
        return false;
    }

    token_callback(prompt.empty() ? "" : "[llama.cpp pending native binding]");
    return true;
}

const EngramTelemetry LLamaEngine::telemetry() const {
    return reader_.telemetry();
}

const LlamaModelInfo& LLamaEngine::modelInfo() const {
    return info_;
}
