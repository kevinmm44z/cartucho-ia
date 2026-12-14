#include "llama_engine.h"

#include <ggml.h>
#include <ggml-backend.h>

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstring>
#include <fstream>
#include <memory>
#include <sqlite3.h>
#include <sys/stat.h>

static uint16_t float_to_half(float f);

static bool eval_callback(ggml_tensor* tensor, bool ask, void* user_data);

LLamaEngine::~LLamaEngine() {
    unloadModel();
}

void LLamaEngine::fail(const std::string& msg) {
    last_error_ = msg;
}

const std::string& LLamaEngine::lastError() const {
    return last_error_;
}

bool LLamaEngine::loadModel(const std::string& path, int nThreads, int ctxSize) {
    unloadModel();
    last_error_.clear();

    llama_backend_init();

    llama_model_params model_params = llama_model_default_params();
    model_params.n_gpu_layers = 0;
    model_params.use_mmap = true;

    model_ = llama_model_load_from_file(path.c_str(), model_params);
    if (!model_) {
        fail("no se pudo cargar el modelo: " + path);
        return false;
    }

    llama_context_params ctx_params = llama_context_default_params();
    ctx_params.n_ctx = static_cast<uint32_t>(ctxSize);
    ctx_params.n_batch = 512;
    ctx_params.n_ubatch = 512;
    ctx_params.n_threads = nThreads;
    ctx_params.n_threads_batch = nThreads;
    ctx_params.embeddings = false;
    ctx_params.cb_eval = eval_callback;
    ctx_params.cb_eval_user_data = this;

    context_ = llama_init_from_model(model_, ctx_params);
    if (!context_) {
        llama_model_free(model_);
        model_ = nullptr;
        fail("no se pudo inicializar el contexto: " + path);
        return false;
    }
    llama_set_n_threads(context_, nThreads, nThreads);

    info_.path = path;
    info_.n_embd = llama_model_n_embd(model_);
    const llama_vocab* vocab = llama_model_get_vocab(model_);
    info_.vocab_size = llama_vocab_n_tokens(vocab);

    llama_sampler_chain_params smpl_params = llama_sampler_chain_default_params();
    sampler_ = llama_sampler_chain_init(smpl_params);
    llama_sampler_chain_add(sampler_, llama_sampler_init_greedy());

    return true;
}

void LLamaEngine::unloadModel() {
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
    return reader_.open(dir);
}

void LLamaEngine::unloadCartridge() {
    reader_.close();
}

void LLamaEngine::setCartridgeEnabled(bool enabled) {
    cartridge_enabled_ = enabled;
}

bool eval_callback(ggml_tensor* tensor, bool ask, void* user_data) {
    if (ask || !tensor || !user_data || !tensor->data) return true;

    LLamaEngine* engine = static_cast<LLamaEngine*>(user_data);
    if (!engine->isCartridgeEnabled()) return true;

    const char* name = tensor->name;
    if (!name) return true;

    bool likely_output = std::strstr(name, "output_norm") != nullptr
        || std::strstr(name, "blk.") != nullptr;
    if (!likely_output) return true;

    engine->applyResidualToTensor(tensor);
    return true;
}

bool LLamaEngine::isCartridgeEnabled() const {
    return cartridge_enabled_;
}

void LLamaEngine::applyResidualToTensor(ggml_tensor* tensor) {
    if (!tensor || !tensor->data) return;
    if (tensor->type != GGML_TYPE_F32) return;

    int64_t ne0 = tensor->ne[0];
    int64_t ne1 = tensor->ne[1];
    if (ne0 != info_.n_embd || ne1 <= 0) return;

    float* values = reinterpret_cast<float*>(tensor->data);
    std::vector<int> ids = current_ids_;
    std::vector<float> residual(info_.n_embd, 0.0f);
    double sim=0.0, gate=0.0;

    if (!reader_.lookup(ids, values + (ne1-1)*ne0, residual, sim, gate)) return;

    float* last = values + (ne1-1)*ne0;
    for (int i=0;i<info_.n_embd;++i) {
        last[i] += static_cast<float>(gate) * residual[i];
    }
}

bool LLamaEngine::generateStream(const std::string& prompt,
                                 const GenerationParams& params,
                                 const StreamCallback& token_callback,
                                 const EventCallback& event_callback) {
    last_error_.clear();
    if (!model_ || !context_) {
        event_callback("ERROR: no GGUF model loaded");
        fail("no GGUF model loaded");
        return false;
    }

    if (cartridge_enabled_ && reader_.hidden_size() > 0 &&
        !reader_.compatible(info_.n_embd)) {
        event_callback("ERROR: cartridge hidden_size=" + std::to_string(reader_.hidden_size()) +
                       " incompatible with model n_embd=" + std::to_string(info_.n_embd));
        fail("cartridge incompatible");
        return false;
    }

    llama_kv_cache_clear(context_);

    const llama_vocab* vocab = llama_model_get_vocab(model_);
    std::vector<llama_token> prompt_tokens(prompt.size()+32);
    int n = llama_tokenize(vocab, prompt.c_str(), prompt.size(), prompt_tokens.data(),
                           static_cast<int>(prompt_tokens.size()), true, true);
    if (n < 0) {
        event_callback("ERROR: llama_tokenize failed");
        fail("llama_tokenize failed");
        return false;
    }
    prompt_tokens.resize(n);
    current_ids_ = std::vector<int>(prompt_tokens.begin(), prompt_tokens.end());

    llama_batch batch = llama_batch_get_one(prompt_tokens.data(), static_cast<int>(prompt_tokens.size()));
    if (llama_decode(context_, batch) != 0) {
        event_callback("ERROR: llama_decode prompt failed");
        fail("llama_decode prompt failed");
        return false;
    }

    llama_sampler_chain_params smpl_params = llama_sampler_chain_default_params();
    llama_sampler* smpl = llama_sampler_chain_init(smpl_params);
    if (!smpl) {
        event_callback("ERROR: no se pudo crear el sampler");
        fail("no se pudo crear el sampler");
        return false;
    }
    if (params.temperature <= 0.0f) {
        llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(smpl, llama_sampler_init_temp(params.temperature));
        llama_sampler_chain_add(smpl, llama_sampler_init_dist(params.seed));
    }
    llama_sampler_reset(smpl);

    auto started = std::chrono::steady_clock::now();
    int generated = 0;

    while (generated < params.max_tokens) {
        llama_token token = llama_sampler_sample(smpl, context_, -1);
        llama_sampler_accept(smpl, token);

        if (llama_vocab_is_eog(vocab, token)) break;

        char piece[256];
        int piece_n = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
        if (piece_n > 0) {
            token_callback(std::string(piece, piece_n));
        }

        current_ids_.push_back(static_cast<int>(token));
        llama_batch next = llama_batch_get_one(&token, 1);
        if (llama_decode(context_, next) != 0) break;
        ++generated;
    }

    llama_sampler_free(smpl);

    auto elapsed = std::chrono::duration<double>(std::chrono::steady_clock::now()-started).count();
    if (elapsed > 0.0) {
        tokens_per_sec_ = generated/elapsed;
        prompt_tokens_ = prompt_tokens.size();
        generated_tokens_ = generated;
        ctx_used_ = prompt_tokens.size()+generated;
        ctx_max_ = context_ ? llama_n_ctx(context_) : 0;
        event_callback("TOKS_PER_SECOND=" + std::to_string(generated/elapsed));
    }

    return true;
}

bool LLamaEngine::buildCartridge(const std::string& text, const std::string& output_dir,
                                 const EngramBuilder::ProgressCallback& progress) {
    if (!model_ || !context_) return false;

    mkdir(output_dir.c_str(), 0755);
    sqlite3* db = nullptr;
    if (sqlite3_open((output_dir+"/index.sqlite").c_str(), &db) != SQLITE_OK) return false;
    sqlite3_exec(db,"CREATE TABLE IF NOT EXISTS engram_index(prefix BLOB PRIMARY KEY,row_id INTEGER)",nullptr,nullptr,nullptr);

    std::ofstream vf(output_dir+"/vectors.bin", std::ios::binary);
    std::ofstream kf(output_dir+"/keys.bin", std::ios::binary);

    const llama_vocab* vocab = llama_model_get_vocab(model_);
    std::vector<llama_token> ids(text.size()+64);
    int nt = llama_tokenize(vocab,text.c_str(),text.size(),ids.data(),static_cast<int>(ids.size()),true,true);
    if (nt < 4) { sqlite3_close(db); return false; }
    ids.resize(nt);

    std::vector<std::vector<llama_token>> chunks;
    for (size_t start=0;start<ids.size();start+=100) {
        size_t end=std::min(ids.size(),start+100);
        chunks.emplace_back(ids.begin()+start,ids.begin()+end);
    }

    int selected=0;
    for (size_t ci=0;ci<chunks.size();++ci) {
        std::vector<llama_token> chunk=chunks[ci];
        std::vector<llama_token> sep;
        sep.push_back(llama_vocab_eot(vocab));
        std::vector<llama_token> double_ids;
        double_ids.insert(double_ids.end(),chunk.begin(),chunk.end());
        double_ids.insert(double_ids.end(),sep.begin(),sep.end());
        double_ids.insert(double_ids.end(),chunk.begin(),chunk.end());

        llama_batch base_batch=llama_batch_init(static_cast<int>(chunk.size()),0,1);
        for (int i=0;i<(int)chunk.size();++i) {
            base_batch.token[i]=chunk[i]; base_batch.pos[i]=i;
            base_batch.n_seq_id[i]=1; base_batch.seq_id[i][0]=0;
            base_batch.logits[i]=1;
        }
        llama_decode(context_,base_batch);

        std::vector<std::vector<float>> h_base;
        for (int i=0;i<(int)chunk.size();++i) {
            float* e=llama_get_embeddings_ith(context_,i);
            h_base.emplace_back(e,e+info_.n_embd);
        }
        llama_batch_free(base_batch);

        llama_batch ctx_batch=llama_batch_init(static_cast<int>(double_ids.size()),0,1);
        for (int i=0;i<(int)double_ids.size();++i) {
            ctx_batch.token[i]=double_ids[i]; ctx_batch.pos[i]=i;
            ctx_batch.n_seq_id[i]=1; ctx_batch.seq_id[i][0]=0;
            ctx_batch.logits[i]=1;
        }
        llama_decode(context_,ctx_batch);

        int second_start=(int)chunk.size()+1;
        for (int pos=3;pos<(int)chunk.size();++pos) {
            float* ectx=llama_get_embeddings_ith(context_,second_start+pos);
            std::vector<float> m(info_.n_embd);
            std::vector<float> k(info_.n_embd);
            for (int d=0;d<info_.n_embd;++d) {
                m[d]=ectx[d]-h_base[pos][d]; k[d]=h_base[pos][d];
            }
            float norm=0.0f; for(float x:k) norm+=x*x;
            norm=std::sqrt(norm)+1e-9f; for(float& x:k) x/=norm;

            int row=selected;
            for(float x:m) {
                uint16_t h=float_to_half(x);
                vf.write(reinterpret_cast<const char*>(&h),sizeof(h));
            }
            for(float x:k) {
                uint16_t h=float_to_half(x);
                kf.write(reinterpret_cast<const char*>(&h),sizeof(h));
            }

            std::vector<int> prefix4;
            for(int j=pos-3;j<=pos;++j) prefix4.push_back(static_cast<int>(chunk[j]));
            std::vector<int> prefix3;
            for(int j=pos-2;j<=pos;++j) prefix3.push_back(static_cast<int>(chunk[j]));

            sqlite3_stmt* stmt=nullptr;
            sqlite3_prepare_v2(db,"INSERT OR REPLACE INTO engram_index(prefix,row_id) VALUES(?,?)",-1,&stmt,nullptr);
            std::string p4=std::to_string(prefix4[0]); for(int j=1;j<4;++j) p4+=' '+std::to_string(prefix4[j]);
            sqlite3_bind_text(stmt,1,p4.c_str(),-1,SQLITE_TRANSIENT); sqlite3_bind_int(stmt,2,row); sqlite3_step(stmt); sqlite3_finalize(stmt);

            sqlite3_prepare_v2(db,"INSERT OR REPLACE INTO engram_index(prefix,row_id) VALUES(?,?)",-1,&stmt,nullptr);
            std::string p3=std::to_string(prefix3[0]); for(int j=1;j<3;++j) p3+=' '+std::to_string(prefix3[j]);
            sqlite3_bind_text(stmt,1,p3.c_str(),-1,SQLITE_TRANSIENT); sqlite3_bind_int(stmt,2,row); sqlite3_step(stmt); sqlite3_finalize(stmt);

            ++selected;
        }
        llama_batch_free(ctx_batch);
        progress((int)ci+1,(int)chunks.size(),selected);
    }

    sqlite3_close(db); vf.close(); kf.close();

    std::ofstream mf(output_dir+"/manifest.json",std::ios::trunc);
    mf << "{\n  \"model_id\": \""<<info_.path<<"\",\n"
       << "  \"hidden_size\": "<<info_.n_embd<<",\n"
       << "  \"vocab_size\": "<<info_.vocab_size<<",\n"
       << "  \"dtype\": \"float16\",\n"
       << "  \"window_size\": 12,\n"
       << "  \"num_vectors\": "<<selected<<"\n}\n";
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
    return t;
}
const LlamaModelInfo& LLamaEngine::modelInfo() const { return info_; }

static uint16_t float_to_half(float f) {
    uint32_t bits;
    std::memcpy(&bits,&f,sizeof(bits));
    uint32_t sign=(bits>>16)&0x8000;
    int exp=((bits>>23)&0xff)-127+15;
    uint32_t mant=bits&0x7fffff;
    if(exp>=31) return static_cast<uint16_t>(sign|0x7c00);
    if(exp<=0) {
        if(exp<-10) return static_cast<uint16_t>(sign);
        mant=(mant|0x800000)>> (1-exp);
        return static_cast<uint16_t>(sign|((mant+0x1000)>>13));
    }
    return static_cast<uint16_t>(sign|(exp<<10)|((mant+(0x1000))>>13));
}
