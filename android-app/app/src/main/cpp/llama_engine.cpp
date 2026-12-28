#include "llama_engine.h"

#include <ggml.h>
#include <ggml-backend.h>

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstring>
#include <exception>
#include <fstream>
#include <memory>
#include <sqlite3.h>
#include <sys/stat.h>

#ifdef __ANDROID__
#include <android/log.h>
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "CartuchoNative", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "CartuchoNative", __VA_ARGS__)
#else
#define LOGI(...) do {} while (0)
#define LOGE(...) do {} while (0)
#endif

static uint16_t float_to_half(float f);
static bool eval_callback(ggml_tensor* tensor, bool ask, void* user_data);

static void android_llama_log(enum ggml_log_level level, const char* text, void* user_data) {
    (void)user_data;
    if (!text || text[0] == '\0') return;
    if (level == GGML_LOG_LEVEL_ERROR) {
        LOGE("%s", text);
    } else if (level == GGML_LOG_LEVEL_WARN) {
        LOGI("%s", text);
    }
}

// Returns how many leading bytes of `buf` form complete, valid UTF-8 sequences.
static size_t utf8_complete_prefix_len(const std::string& buf) {
    size_t i = 0;
    const size_t n = buf.size();
    while (i < n) {
        unsigned char c = static_cast<unsigned char>(buf[i]);
        size_t need = 0;
        if (c < 0x80) {
            need = 1;
        } else if ((c & 0xE0) == 0xC0) {
            need = 2;
        } else if ((c & 0xF0) == 0xE0) {
            need = 3;
        } else if ((c & 0xF8) == 0xF0) {
            need = 4;
        } else {
            ++i;
            continue;
        }
        if (i + need > n) {
            break;
        }
        i += need;
    }
    return i;
}

static std::string sanitize_utf8(const std::string& in) {
    std::string out;
    out.reserve(in.size());
    size_t i = 0;
    const size_t n = in.size();
    while (i < n) {
        unsigned char c = static_cast<unsigned char>(in[i]);
        if (c < 0x80) {
            out.push_back(static_cast<char>(c));
            ++i;
        } else if ((c & 0xE0) == 0xC0 && i + 1 < n &&
                   (static_cast<unsigned char>(in[i + 1]) & 0xC0) == 0x80) {
            out.append(in, i, 2);
            i += 2;
        } else if ((c & 0xF0) == 0xE0 && i + 2 < n &&
                   (static_cast<unsigned char>(in[i + 1]) & 0xC0) == 0x80 &&
                   (static_cast<unsigned char>(in[i + 2]) & 0xC0) == 0x80) {
            out.append(in, i, 3);
            i += 3;
        } else if ((c & 0xF8) == 0xF0 && i + 3 < n &&
                   (static_cast<unsigned char>(in[i + 1]) & 0xC0) == 0x80 &&
                   (static_cast<unsigned char>(in[i + 2]) & 0xC0) == 0x80 &&
                   (static_cast<unsigned char>(in[i + 3]) & 0xC0) == 0x80) {
            out.append(in, i, 4);
            i += 4;
        } else {
            ++i;
        }
    }
    return out;
}

LLamaEngine::~LLamaEngine() {
    unloadModel();
}

void LLamaEngine::fail(const std::string& msg) {
    last_error_ = sanitize_utf8(msg);
    LOGE("%s", last_error_.c_str());
}

const std::string& LLamaEngine::lastError() const {
    return last_error_;
}

bool LLamaEngine::loadModel(const std::string& path, int nThreads, int ctxSize) {
    std::lock_guard<std::mutex> lock(mutex_);
    stop_requested_.store(false);

    try {
        if (sampler_) { llama_sampler_free(sampler_); sampler_ = nullptr; }
        if (context_) { llama_free(context_); context_ = nullptr; }
        if (model_) { llama_model_free(model_); model_ = nullptr; }
        info_ = LlamaModelInfo{};
        last_error_.clear();

        struct stat st{};
        if (stat(path.c_str(), &st) != 0 || st.st_size < 64) {
            fail("El archivo GGUF no existe o está incompleto: " + path);
            return false;
        }

        // Verify GGUF magic header before passing to llama.cpp
        {
            std::ifstream f(path, std::ios::binary);
            char magic[4] = {0, 0, 0, 0};
            if (!f.read(magic, 4) || std::memcmp(magic, "GGUF", 4) != 0) {
                fail("El archivo no tiene cabecera GGUF válida: " + path);
                return false;
            }
        }

        llama_log_set(android_llama_log, nullptr);
        llama_backend_init();

        llama_model_params model_params = llama_model_default_params();
        model_params.n_gpu_layers = 0;

        LOGI("Cargando modelo GGUF: %s", path.c_str());
        model_ = llama_model_load_from_file(path.c_str(), model_params);
        if (!model_) {
            fail("No se pudo cargar el modelo GGUF (archivo corrupto o RAM insuficiente)");
            return false;
        }

        const int safe_threads = std::max(1, std::min(nThreads, 8));
        const int requested_ctx = std::max(512, ctxSize);

        // Try requested n_ctx; if memory allocation fails on mobile, fall back cleanly to 1024 -> 512
        std::vector<int> ctx_candidates = {requested_ctx};
        if (requested_ctx > 1024) ctx_candidates.push_back(1024);
        if (requested_ctx > 512) ctx_candidates.push_back(512);

        for (int candidate_ctx : ctx_candidates) {
            llama_context_params ctx_params = llama_context_default_params();
            ctx_params.n_ctx = static_cast<uint32_t>(candidate_ctx);
            ctx_params.n_batch = 256;
            ctx_params.n_ubatch = 256;
            ctx_params.n_threads = safe_threads;
            ctx_params.n_threads_batch = safe_threads;
            ctx_params.embeddings = false;
            ctx_params.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_DISABLED;
            ctx_params.type_k = GGML_TYPE_F16;
            ctx_params.type_v = GGML_TYPE_F16;
            ctx_params.no_perf = true;
            ctx_params.cb_eval = nullptr;
            ctx_params.cb_eval_user_data = nullptr;

            context_ = llama_init_from_model(model_, ctx_params);
            if (context_) {
                LOGI("Contexto llama.cpp inicializado con n_ctx=%d, threads=%d", candidate_ctx, safe_threads);
                break;
            }
            LOGE("Falló llama_init_from_model con n_ctx=%d, intentando menor contexto...", candidate_ctx);
        }

        if (!context_) {
            llama_model_free(model_);
            model_ = nullptr;
            fail("No hay suficiente RAM para inicializar el contexto del modelo");
            return false;
        }

        llama_set_n_threads(context_, safe_threads, safe_threads);

        const llama_vocab* vocab = llama_model_get_vocab(model_);
        if (!vocab) {
            llama_free(context_);
            llama_model_free(model_);
            context_ = nullptr;
            model_ = nullptr;
            fail("El modelo no expone un vocabulario válido");
            return false;
        }

        info_.path = path;
        info_.n_embd = llama_model_n_embd(model_);
        info_.vocab_size = llama_vocab_n_tokens(vocab);
        info_.n_ctx = static_cast<int>(llama_n_ctx(context_));
        ctx_max_ = static_cast<uint64_t>(info_.n_ctx);

        if (info_.n_embd <= 0 || info_.vocab_size <= 0) {
            llama_free(context_);
            llama_model_free(model_);
            context_ = nullptr;
            model_ = nullptr;
            info_ = LlamaModelInfo{};
            fail("Metadatos del modelo inválidos (n_embd o vocab_size <= 0)");
            return false;
        }

        LOGI("Modelo listo: n_embd=%d vocab=%d n_ctx=%d", info_.n_embd, info_.vocab_size, info_.n_ctx);
        return true;
    } catch (const std::exception& e) {
        fail(std::string("Excepción C++ cargando modelo: ") + e.what());
        return false;
    } catch (...) {
        fail("Error nativo desconocido cargando el modelo");
        return false;
    }
}

void LLamaEngine::unloadModel() {
    stop_requested_.store(true);
    std::lock_guard<std::mutex> lock(mutex_);
    if (sampler_) {
        llama_sampler_free(sampler_);
        sampler_ = nullptr;
    }
    if (context_) {
        llama_free(context_);
        context_ = nullptr;
    }
    if (model_) {
        llama_model_free(model_);
        model_ = nullptr;
    }
    info_ = LlamaModelInfo{};
}

bool LLamaEngine::loadCartridge(const std::string& dir) {
    std::lock_guard<std::mutex> lock(mutex_);
    bool ok = reader_.open(dir);
    cartridge_open_.store(ok);
    return ok;
}

void LLamaEngine::unloadCartridge() {
    std::lock_guard<std::mutex> lock(mutex_);
    reader_.close();
    cartridge_open_.store(false);
}

void LLamaEngine::setCartridgeEnabled(bool enabled) {
    cartridge_enabled_.store(enabled);
}

void LLamaEngine::requestStop() {
    stop_requested_.store(true);
}

bool LLamaEngine::isCartridgeEnabled() const {
    return cartridge_enabled_.load();
}

bool LLamaEngine::isCartridgeCompatible() const {
    return cartridge_open_.load() && info_.n_embd > 0 && reader_.compatible(info_.n_embd);
}

bool eval_callback(ggml_tensor* tensor, bool ask, void* user_data) {
    if (!tensor || !user_data) return true;
    LLamaEngine* engine = static_cast<LLamaEngine*>(user_data);

    // When ask == true, tell ggml we ONLY want to observe the final normalized tensor
    // (and only when a compatible cartridge is active). Returning false skips callback
    // overhead for all other intermediate tensors without cancelling graph compute.
    if (ask) {
        if (!engine->isCartridgeEnabled() || !engine->isCartridgeCompatible()) {
            return false;
        }
        const char* name = tensor->name;
        if (!name) return false;
        return std::strcmp(name, "result_norm") == 0 ||
               std::strcmp(name, "output_norm") == 0;
    }

    if (!tensor->data) return true;
    if (!engine->isCartridgeEnabled() || !engine->isCartridgeCompatible()) return true;

    const char* name = tensor->name;
    if (!name) return true;

    const bool is_final_norm =
        std::strcmp(name, "result_norm") == 0 ||
        std::strcmp(name, "output_norm") == 0;
    if (!is_final_norm) return true;

    engine->applyResidualToTensor(tensor);
    return true;
}

void LLamaEngine::applyResidualToTensor(ggml_tensor* tensor) {
    if (!tensor || !tensor->data) return;
    if (tensor->type != GGML_TYPE_F32) return;

    int64_t ne0 = tensor->ne[0];
    int64_t ne1 = tensor->ne[1];
    if (ne0 != info_.n_embd || ne1 <= 0) return;

    // Verify contiguous row stride before writing
    if (tensor->nb[0] != sizeof(float)) return;

    float* base_ptr = reinterpret_cast<float*>(tensor->data);
    float* last = reinterpret_cast<float*>(
        reinterpret_cast<char*>(base_ptr) + static_cast<size_t>(ne1 - 1) * tensor->nb[1]
    );

    std::vector<float> residual(info_.n_embd, 0.0f);
    double sim = 0.0, gate = 0.0;

    if (!reader_.lookup(current_ids_, last, residual, sim, gate)) return;

    const float g = static_cast<float>(gate);
    for (int i = 0; i < info_.n_embd; ++i) {
        last[i] += g * residual[i];
    }
}

std::string LLamaEngine::formatPromptWithTemplate(const std::string& userPrompt, bool enableThinking) const {
    if (!model_) return userPrompt;

    if (userPrompt.find("<|im_start|>") != std::string::npos ||
        userPrompt.find("<|start_header_id|>") != std::string::npos) {
        return userPrompt;
    }

    const char* tmpl = llama_model_chat_template(model_, nullptr);
    const std::string effective_user = enableThinking ? userPrompt : (userPrompt + " /no_think");
    llama_chat_message msgs[2] = {
        {"system", "Eres un asistente útil, claro y conciso. Responde en el mismo idioma del usuario."},
        {"user", effective_user.c_str()}
    };

    std::string result;
    if (tmpl && tmpl[0] != '\0') {
        std::vector<char> formatted(effective_user.size() * 2 + 512);
        int32_t res = llama_chat_apply_template(tmpl, msgs, 2, true, formatted.data(), static_cast<int32_t>(formatted.size()));
        if (res > static_cast<int32_t>(formatted.size())) {
            formatted.resize(static_cast<size_t>(res) + 1);
            res = llama_chat_apply_template(tmpl, msgs, 2, true, formatted.data(), static_cast<int32_t>(formatted.size()));
        }
        if (res > 0) {
            result.assign(formatted.data(), static_cast<size_t>(res));
        }
    }

    if (result.empty()) {
        result = "<|im_start|>system\nEres un asistente útil y conciso.<|im_end|>\n"
                 "<|im_start|>user\n" + effective_user + "<|im_end|>\n"
                 "<|im_start|>assistant\n";
    }

    // For Qwen3 / Qwen3.5 thinking models: when thinking is OFF ("No razonar"),
    // prefill an empty <think></think> block if not already present so the model
    // jumps directly to the final answer without wasting tokens.
    if (!enableThinking && result.find("<think>") == std::string::npos) {
        result += "<think>\n\n</think>\n\n";
    }
    return result;
}

bool LLamaEngine::generateStream(const std::string& prompt,
                                 const GenerationParams& params,
                                 const StreamCallback& token_callback,
                                 const EventCallback& event_callback) {
    std::lock_guard<std::mutex> lock(mutex_);
    stop_requested_.store(false);
    last_error_.clear();

    try {
        if (!model_ || !context_) {
            event_callback("ERROR: No hay ningún modelo GGUF cargado");
            fail("No hay ningún modelo GGUF cargado");
            return false;
        }

        if (cartridge_enabled_ && reader_.is_open() && !reader_.compatible(info_.n_embd)) {
            event_callback("WARN: Cartucho incompatible con modelo; usando modelo base");
        }

        const int safe_threads = std::max(1, std::min(params.n_threads, 8));
        llama_set_n_threads(context_, safe_threads, safe_threads);
        llama_memory_clear(llama_get_memory(context_), true);

        const std::string effective_prompt = params.apply_chat_template
            ? formatPromptWithTemplate(prompt, params.enable_thinking)
            : prompt;

        const llama_vocab* vocab = llama_model_get_vocab(model_);
        if (!vocab) {
            event_callback("ERROR: Vocabulario del modelo no disponible");
            fail("Vocabulario del modelo no disponible");
            return false;
        }

        int32_t est = static_cast<int32_t>(effective_prompt.size()) + 64;
        std::vector<llama_token> prompt_tokens(est);
        // Disable add_special when prompt already starts with ChatML special token (<|im_start|>)
        const bool already_templated = effective_prompt.find("<|im_start|>") != std::string::npos ||
                                       effective_prompt.find("<|start_header_id|>") != std::string::npos;
        int n = llama_tokenize(vocab, effective_prompt.c_str(), static_cast<int32_t>(effective_prompt.size()),
                               prompt_tokens.data(), static_cast<int32_t>(prompt_tokens.size()), !already_templated, true);
        if (n < 0) {
            prompt_tokens.resize(static_cast<size_t>(-n) + 8);
            n = llama_tokenize(vocab, effective_prompt.c_str(), static_cast<int32_t>(effective_prompt.size()),
                               prompt_tokens.data(), static_cast<int32_t>(prompt_tokens.size()), !already_templated, true);
        }
        if (n <= 0) {
            event_callback("ERROR: Falló la tokenización del prompt");
            fail("Falló la tokenización del prompt");
            return false;
        }
        prompt_tokens.resize(static_cast<size_t>(n));

        const int n_ctx = static_cast<int>(llama_n_ctx(context_));
        if (static_cast<int>(prompt_tokens.size()) >= n_ctx - 8) {
            size_t keep = static_cast<size_t>(std::max(16, n_ctx - 64));
            prompt_tokens.erase(prompt_tokens.begin(), prompt_tokens.end() - keep);
        }

        current_ids_.assign(prompt_tokens.begin(), prompt_tokens.end());
        LOGI("Prefill prompt_tokens=%zu (first=%d, last=%d, thinking=%d, cart=%d)",
             prompt_tokens.size(),
             prompt_tokens.empty() ? -1 : prompt_tokens.front(),
             prompt_tokens.empty() ? -1 : prompt_tokens.back(),
             params.enable_thinking ? 1 : 0,
             cartridge_enabled_.load() ? 1 : 0);

        const int chunk_size = 128;
        for (size_t offset = 0; offset < prompt_tokens.size(); offset += chunk_size) {
            if (stop_requested_.load()) {
                event_callback("STOPPED");
                return true;
            }
            int cur_n = static_cast<int>(std::min(static_cast<size_t>(chunk_size), prompt_tokens.size() - offset));
            llama_batch batch = llama_batch_get_one(prompt_tokens.data() + offset, cur_n);
            if (llama_decode(context_, batch) != 0) {
                event_callback("ERROR: Falló llama_decode durante el prefill del prompt");
                fail("Falló llama_decode durante el prefill del prompt");
                return false;
            }
        }

        llama_sampler_chain_params smpl_params = llama_sampler_chain_default_params();
        llama_sampler* smpl = llama_sampler_chain_init(smpl_params);
        if (!smpl) {
            event_callback("ERROR: No se pudo crear el sampler");
            fail("No se pudo crear el sampler");
            return false;
        }
        llama_sampler_chain_add(smpl, llama_sampler_init_penalties(info_.vocab_size, 64, 1.12f, 0.0f, 0.0f));
        if (params.temperature <= 0.01f) {
            llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
        } else {
            llama_sampler_chain_add(smpl, llama_sampler_init_top_k(40));
            llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.92f, 1));
            llama_sampler_chain_add(smpl, llama_sampler_init_min_p(0.05f, 1));
            llama_sampler_chain_add(smpl, llama_sampler_init_temp(params.temperature));
            llama_sampler_chain_add(smpl, llama_sampler_init_dist(params.seed));
        }

        auto started = std::chrono::steady_clock::now();
        int generated = 0;
        const int max_gen = std::min(params.max_tokens, std::max(1, n_ctx - static_cast<int>(prompt_tokens.size()) - 2));
        std::string utf8_pending;

        while (generated < max_gen) {
            if (stop_requested_.load()) break;

            if (generated == 0) {
                const float* lg = llama_get_logits_ith(context_, -1);
                if (lg) {
                    int n_nan = 0, n_inf = 0, argmax = 0;
                    float lmin = lg[0], lmax = lg[0];
                    for (int vi = 0; vi < info_.vocab_size; ++vi) {
                        float v = lg[vi];
                        if (std::isnan(v)) ++n_nan;
                        else if (std::isinf(v)) ++n_inf;
                        else {
                            if (v < lmin) lmin = v;
                            if (v > lmax) { lmax = v; argmax = vi; }
                        }
                    }
                    LOGI("Logits[0]: min=%.3f max=%.3f argmax=%d nan=%d inf=%d", lmin, lmax, argmax, n_nan, n_inf);
                }
            }

            llama_token token = llama_sampler_sample(smpl, context_, -1);
            llama_sampler_accept(smpl, token);

            if (generated < 5) {
                char dbg[64] = {0};
                llama_token_to_piece(vocab, token, dbg, sizeof(dbg) - 1, 0, false);
                LOGI("Sampled[%d] id=%d piece='%s'", generated, token, dbg);
            }

            if (llama_vocab_is_eog(vocab, token)) break;

            char piece[256];
            int piece_n = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
            if (piece_n > 0) {
                utf8_pending.append(piece, static_cast<size_t>(piece_n));
                size_t valid_len = utf8_complete_prefix_len(utf8_pending);
                if (valid_len > 0) {
                    std::string ready = sanitize_utf8(utf8_pending.substr(0, valid_len));
                    utf8_pending.erase(0, valid_len);
                    if (!ready.empty()) {
                        token_callback(ready);
                    }
                }
            }

            current_ids_.push_back(static_cast<int>(token));
            llama_batch next = llama_batch_get_one(&token, 1);
            if (llama_decode(context_, next) != 0) break;
            ++generated;
        }

        if (!utf8_pending.empty()) {
            std::string tail = sanitize_utf8(utf8_pending);
            if (!tail.empty()) token_callback(tail);
        }

        llama_sampler_free(smpl);

        auto elapsed = std::chrono::duration<double>(std::chrono::steady_clock::now() - started).count();
        prompt_tokens_ = prompt_tokens.size();
        generated_tokens_ = static_cast<uint64_t>(generated);
        ctx_used_ = prompt_tokens_ + generated_tokens_;
        ctx_max_ = static_cast<uint64_t>(n_ctx);
        tokens_per_sec_ = (elapsed > 1e-6) ? (static_cast<double>(generated) / elapsed) : 0.0;
        event_callback("TOKS_PER_SECOND=" + std::to_string(tokens_per_sec_));

        return true;
    } catch (const std::exception& e) {
        fail(std::string("Excepción C++ generando respuesta: ") + e.what());
        event_callback("ERROR: " + last_error_);
        return false;
    } catch (...) {
        fail("Error nativo desconocido generando respuesta");
        event_callback("ERROR: " + last_error_);
        return false;
    }
}

bool LLamaEngine::buildCartridge(const std::string& text, const std::string& output_dir,
                                 const EngramBuilder::ProgressCallback& progress) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!model_ || !context_) {
        fail("Carga un modelo GGUF antes de compilar un cartucho");
        return false;
    }

    mkdir(output_dir.c_str(), 0755);

    llama_context_params emb_params = llama_context_default_params();
    emb_params.n_ctx = 512;
    emb_params.n_batch = 256;
    emb_params.n_ubatch = 256;
    emb_params.n_threads = 4;
    emb_params.n_threads_batch = 4;
    emb_params.embeddings = true;
    emb_params.pooling_type = LLAMA_POOLING_TYPE_NONE;
    emb_params.no_perf = true;

    llama_context* emb_ctx = llama_init_from_model(model_, emb_params);
    if (!emb_ctx) {
        fail("No se pudo inicializar contexto de embeddings para compilar cartucho");
        return false;
    }

    sqlite3* db = nullptr;
    if (sqlite3_open((output_dir + "/index.sqlite").c_str(), &db) != SQLITE_OK) {
        llama_free(emb_ctx);
        fail("No se pudo abrir index.sqlite");
        return false;
    }
    sqlite3_exec(db, "CREATE TABLE IF NOT EXISTS engram_index(prefix BLOB PRIMARY KEY, row_id INTEGER)", nullptr, nullptr, nullptr);
    sqlite3_exec(db, "DELETE FROM engram_index", nullptr, nullptr, nullptr);
    sqlite3_exec(db, "BEGIN TRANSACTION", nullptr, nullptr, nullptr);

    std::ofstream vf(output_dir + "/vectors.bin", std::ios::binary | std::ios::trunc);
    std::ofstream kf(output_dir + "/keys.bin", std::ios::binary | std::ios::trunc);

    const llama_vocab* vocab = llama_model_get_vocab(model_);
    std::vector<llama_token> ids(text.size() + 64);
    int nt = llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.size()),
                            ids.data(), static_cast<int32_t>(ids.size()), true, true);
    if (nt < 0) {
        ids.resize(static_cast<size_t>(-nt) + 8);
        nt = llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.size()),
                            ids.data(), static_cast<int32_t>(ids.size()), true, true);
    }
    if (nt < 4) {
        sqlite3_exec(db, "ROLLBACK", nullptr, nullptr, nullptr);
        sqlite3_close(db);
        llama_free(emb_ctx);
        fail("El documento es demasiado corto (< 4 tokens)");
        return false;
    }
    ids.resize(static_cast<size_t>(nt));

    std::vector<std::vector<llama_token>> chunks;
    for (size_t start = 0; start < ids.size(); start += 96) {
        size_t end = std::min(ids.size(), start + 96);
        if (end - start >= 4) {
            chunks.emplace_back(ids.begin() + start, ids.begin() + end);
        }
    }

    int selected = 0;
    sqlite3_stmt* ins_stmt = nullptr;
    sqlite3_prepare_v2(db, "INSERT OR REPLACE INTO engram_index(prefix, row_id) VALUES(?, ?)", -1, &ins_stmt, nullptr);

    for (size_t ci = 0; ci < chunks.size(); ++ci) {
        const auto& chunk = chunks[ci];
        llama_token sep_tok = llama_vocab_nl(vocab);
        if (sep_tok == LLAMA_TOKEN_NULL) sep_tok = llama_vocab_eot(vocab);
        if (sep_tok == LLAMA_TOKEN_NULL) sep_tok = chunk.front();

        std::vector<llama_token> double_ids;
        double_ids.reserve(chunk.size() * 2 + 1);
        double_ids.insert(double_ids.end(), chunk.begin(), chunk.end());
        double_ids.push_back(sep_tok);
        double_ids.insert(double_ids.end(), chunk.begin(), chunk.end());

        llama_memory_clear(llama_get_memory(emb_ctx), true);
        llama_batch base_batch = llama_batch_init(static_cast<int>(chunk.size()), 0, 1);
        for (int i = 0; i < static_cast<int>(chunk.size()); ++i) {
            base_batch.token[i] = chunk[i];
            base_batch.pos[i] = i;
            base_batch.n_seq_id[i] = 1;
            base_batch.seq_id[i][0] = 0;
            base_batch.logits[i] = 1;
        }
        base_batch.n_tokens = static_cast<int32_t>(chunk.size());
        bool ok_base = (llama_decode(emb_ctx, base_batch) == 0);

        std::vector<std::vector<float>> h_base;
        if (ok_base) {
            h_base.reserve(chunk.size());
            for (int i = 0; i < static_cast<int>(chunk.size()); ++i) {
                float* e = llama_get_embeddings_ith(emb_ctx, i);
                if (!e) { ok_base = false; break; }
                h_base.emplace_back(e, e + info_.n_embd);
            }
        }
        llama_batch_free(base_batch);
        if (!ok_base) continue;

        llama_memory_clear(llama_get_memory(emb_ctx), true);
        llama_batch ctx_batch = llama_batch_init(static_cast<int>(double_ids.size()), 0, 1);
        for (int i = 0; i < static_cast<int>(double_ids.size()); ++i) {
            ctx_batch.token[i] = double_ids[i];
            ctx_batch.pos[i] = i;
            ctx_batch.n_seq_id[i] = 1;
            ctx_batch.seq_id[i][0] = 0;
            ctx_batch.logits[i] = 1;
        }
        ctx_batch.n_tokens = static_cast<int32_t>(double_ids.size());
        bool ok_ctx = (llama_decode(emb_ctx, ctx_batch) == 0);

        if (ok_ctx) {
            int second_start = static_cast<int>(chunk.size()) + 1;
            for (int pos = 3; pos < static_cast<int>(chunk.size()); ++pos) {
                float* ectx = llama_get_embeddings_ith(emb_ctx, second_start + pos);
                if (!ectx) continue;

                std::vector<float> m(info_.n_embd);
                std::vector<float> k(info_.n_embd);
                float norm_sq = 0.0f;
                for (int d = 0; d < info_.n_embd; ++d) {
                    m[d] = ectx[d] - h_base[pos][d];
                    k[d] = h_base[pos][d];
                    norm_sq += k[d] * k[d];
                }
                float inv_norm = 1.0f / (std::sqrt(norm_sq) + 1e-9f);
                for (float& x : k) x *= inv_norm;

                int row = selected;
                for (float x : m) {
                    uint16_t h = float_to_half(x);
                    vf.write(reinterpret_cast<const char*>(&h), sizeof(h));
                }
                for (float x : k) {
                    uint16_t h = float_to_half(x);
                    kf.write(reinterpret_cast<const char*>(&h), sizeof(h));
                }

                std::string p4 = std::to_string(chunk[pos - 3]) + " " + std::to_string(chunk[pos - 2]) + " " +
                                 std::to_string(chunk[pos - 1]) + " " + std::to_string(chunk[pos]);
                std::string p3 = std::to_string(chunk[pos - 2]) + " " + std::to_string(chunk[pos - 1]) + " " +
                                 std::to_string(chunk[pos]);

                if (ins_stmt) {
                    sqlite3_reset(ins_stmt);
                    sqlite3_bind_blob(ins_stmt, 1, p4.data(), static_cast<int>(p4.size()), SQLITE_TRANSIENT);
                    sqlite3_bind_int(ins_stmt, 2, row);
                    sqlite3_step(ins_stmt);

                    sqlite3_reset(ins_stmt);
                    sqlite3_bind_blob(ins_stmt, 1, p3.data(), static_cast<int>(p3.size()), SQLITE_TRANSIENT);
                    sqlite3_bind_int(ins_stmt, 2, row);
                    sqlite3_step(ins_stmt);
                }
                ++selected;
            }
        }
        llama_batch_free(ctx_batch);
        if (progress) progress(static_cast<int>(ci) + 1, static_cast<int>(chunks.size()), selected);
    }

    if (ins_stmt) sqlite3_finalize(ins_stmt);
    sqlite3_exec(db, "COMMIT", nullptr, nullptr, nullptr);
    sqlite3_close(db);
    vf.close();
    kf.close();
    llama_free(emb_ctx);

    if (selected <= 0) {
        fail("No se pudieron extraer vectores del documento");
        return false;
    }

    std::ofstream mf(output_dir + "/manifest.json", std::ios::trunc);
    mf << "{\n  \"model_id\": \"" << info_.path << "\",\n"
       << "  \"hidden_size\": " << info_.n_embd << ",\n"
       << "  \"vocab_size\": " << info_.vocab_size << ",\n"
       << "  \"dtype\": \"float16\",\n"
       << "  \"window_size\": 12,\n"
       << "  \"num_vectors\": " << selected << "\n}\n";
    mf.close();
    return true;
}

const EngramTelemetry LLamaEngine::telemetry() const {
    EngramTelemetry t = reader_.telemetry();
    t.tokens_per_sec = tokens_per_sec_;
    t.prompt_tokens = prompt_tokens_;
    t.generated_tokens = generated_tokens_;
    t.ctx_used = ctx_used_;
    t.ctx_max = ctx_max_;
    t.cartridge_loaded = reader_.is_open();
    t.cartridge_enabled = cartridge_enabled_;
    t.cartridge_compatible = isCartridgeCompatible();
    t.cartridge_hidden_size = reader_.hidden_size();
    t.cartridge_num_vectors = reader_.num_vectors();
    return t;
}

const LlamaModelInfo& LLamaEngine::modelInfo() const { return info_; }

static uint16_t float_to_half(float f) {
    uint32_t bits;
    std::memcpy(&bits, &f, sizeof(bits));
    uint32_t sign = (bits >> 16) & 0x8000;
    int exp = ((bits >> 23) & 0xff) - 127 + 15;
    uint32_t mant = bits & 0x7fffff;
    if (exp >= 31) return static_cast<uint16_t>(sign | 0x7c00);
    if (exp <= 0) {
        if (exp < -10) return static_cast<uint16_t>(sign);
        mant = (mant | 0x800000) >> (1 - exp);
        return static_cast<uint16_t>(sign | ((mant + 0x1000) >> 13));
    }
    return static_cast<uint16_t>(sign | (exp << 10) | ((mant + 0x1000) >> 13));
}
