#include <jni.h>
#include <cstdio>
#include <string>

#include "llama_engine.h"
#include "engram_reader.h"

static LLamaEngine engine;

static std::string jni_safe_utf8(const std::string& in) {
    std::string out;
    out.reserve(in.size());
    size_t i = 0;
    const size_t n = in.size();
    while (i < n) {
        unsigned char c = static_cast<unsigned char>(in[i]);
        if (c > 0 && c < 0x80) {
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

static jobject makeModelLoadResult(JNIEnv* env, bool ok, const std::string& msg) {
    jclass cls = env->FindClass("com/cartuchoengram/nativebridge/ModelLoadResult");
    if (!cls) return nullptr;
    jmethodID ctor = env->GetMethodID(cls, "<init>", "(ZLjava/lang/String;)V");
    if (!ctor) {
        env->DeleteLocalRef(cls);
        return nullptr;
    }
    std::string safe = jni_safe_utf8(msg);
    jstring jmsg = env->NewStringUTF(safe.c_str());
    jobject obj = env->NewObject(cls, ctor, static_cast<jboolean>(ok ? JNI_TRUE : JNI_FALSE), jmsg);
    if (jmsg) env->DeleteLocalRef(jmsg);
    env->DeleteLocalRef(cls);
    return obj;
}

extern "C" {

JNIEXPORT jobject JNICALL
Java_com_cartuchoengram_nativebridge_EngramNative_nativeLoadModel(JNIEnv* env, jclass, jstring path,
                                                                 jint threads, jint ctx) {
    if (!path) {
        return makeModelLoadResult(env, false, "Ruta de modelo nula");
    }
    const char* p = env->GetStringUTFChars(path, nullptr);
    std::string s(p ? p : "");
    if (p) env->ReleaseStringUTFChars(path, p);

    if (s.empty()) {
        return makeModelLoadResult(env, false, "Ruta de modelo vacía");
    }

    int safe_threads = threads > 0 ? static_cast<int>(threads) : 4;
    int safe_ctx = ctx > 0 ? static_cast<int>(ctx) : 1024;
    bool ok = engine.loadModel(s, safe_threads, safe_ctx);
    std::string msg = ok ? "Modelo cargado correctamente"
                         : (engine.lastError().empty() ? "Error al cargar el modelo GGUF" : engine.lastError());
    return makeModelLoadResult(env, ok, msg);
}

JNIEXPORT void JNICALL
Java_com_cartuchoengram_nativebridge_EngramNative_nativeUnloadModel(JNIEnv*, jclass) {
    engine.unloadModel();
}

JNIEXPORT void JNICALL
Java_com_cartuchoengram_nativebridge_EngramNative_nativeStopGeneration(JNIEnv*, jclass) {
    engine.requestStop();
}

JNIEXPORT jboolean JNICALL
Java_com_cartuchoengram_nativebridge_EngramNative_nativeLoadCartridge(JNIEnv* env, jclass, jstring dir) {
    if (!dir) return JNI_FALSE;
    const char* p = env->GetStringUTFChars(dir, nullptr);
    std::string s(p ? p : "");
    if (p) env->ReleaseStringUTFChars(dir, p);
    return engine.loadCartridge(s) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_cartuchoengram_nativebridge_EngramNative_nativeUnloadCartridge(JNIEnv*, jclass) {
    engine.unloadCartridge();
}

JNIEXPORT void JNICALL
Java_com_cartuchoengram_nativebridge_EngramNative_nativeSetCartridgeEnabled(JNIEnv*, jclass, jboolean enabled) {
    engine.setCartridgeEnabled(enabled == JNI_TRUE);
}

JNIEXPORT jboolean JNICALL
Java_com_cartuchoengram_nativebridge_EngramNative_nativeBuildCartridge(
    JNIEnv* env, jclass, jstring text, jstring directory,
    jstring modelName, jint hiddenSize, jint vocabSize) {
    (void)modelName;
    (void)hiddenSize;
    (void)vocabSize;

    const char* t = text ? env->GetStringUTFChars(text, nullptr) : nullptr;
    const char* d = directory ? env->GetStringUTFChars(directory, nullptr) : nullptr;

    std::string text_s(t ? t : "");
    std::string dir_s(d ? d : "");

    if (t) env->ReleaseStringUTFChars(text, t);
    if (d) env->ReleaseStringUTFChars(directory, d);

    if (engine.modelInfo().n_embd <= 0) {
        return JNI_FALSE;
    }

    return engine.buildCartridge(text_s, dir_s, [&](int, int, int) {}) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_cartuchoengram_nativebridge_EngramNative_nativeGenerateStream(JNIEnv* env, jclass,
                                                                     jstring prompt, jfloat temperature,
                                                                     jint maxTokens, jint nThreads,
                                                                     jboolean enableThinking,
                                                                     jobject callback) {
    if (!prompt) {
        return env->NewStringUTF("ERROR: Prompt nulo");
    }
    const char* p = env->GetStringUTFChars(prompt, nullptr);
    std::string prompt_s(p ? p : "");
    if (p) env->ReleaseStringUTFChars(prompt, p);

    jclass callback_class = nullptr;
    jmethodID on_token = nullptr;
    if (callback != nullptr) {
        callback_class = env->GetObjectClass(callback);
        if (callback_class != nullptr) {
            on_token = env->GetMethodID(callback_class, "onToken", "(Ljava/lang/String;)V");
        }
    }

    std::string generated;
    LLamaEngine::GenerationParams params;
    params.temperature = static_cast<float>(temperature);
    params.max_tokens = maxTokens > 0 ? static_cast<int>(maxTokens) : 256;
    params.n_threads = nThreads > 0 ? static_cast<int>(nThreads) : 4;
    params.embeddings = false;
    params.apply_chat_template = true;
    params.enable_thinking = (enableThinking == JNI_TRUE);

    bool ok = engine.generateStream(
        prompt_s,
        params,
        [&](const std::string& piece) {
            std::string clean_piece = jni_safe_utf8(piece);
            generated += clean_piece;
            if (callback != nullptr && on_token != nullptr && !clean_piece.empty() && !env->ExceptionCheck()) {
                jstring js = env->NewStringUTF(clean_piece.c_str());
                if (js != nullptr) {
                    env->CallVoidMethod(callback, on_token, js);
                    env->DeleteLocalRef(js);
                }
            }
        },
        [&](const std::string& event) {
            if (event.rfind("ERROR:", 0) == 0) {
                generated = jni_safe_utf8(event);
            }
        }
    );

    if (callback_class != nullptr) {
        env->DeleteLocalRef(callback_class);
    }

    if (!ok && generated.empty()) {
        generated = engine.lastError().empty()
            ? "ERROR: Fallo al generar respuesta"
            : ("ERROR: " + jni_safe_utf8(engine.lastError()));
    }
    return env->NewStringUTF(jni_safe_utf8(generated).c_str());
}

JNIEXPORT jstring JNICALL
Java_com_cartuchoengram_nativebridge_EngramNative_nativeGetModelInfo(JNIEnv* env, jclass) {
    const LlamaModelInfo& info = engine.modelInfo();
    char buffer[512];
    std::snprintf(buffer, sizeof(buffer),
                  "{\"loaded\":%s,\"n_embd\":%d,\"vocab_size\":%d,\"ctx_size\":%d}",
                  info.n_embd > 0 ? "true" : "false", info.n_embd, info.vocab_size,
                  info.n_ctx);
    return env->NewStringUTF(buffer);
}

JNIEXPORT jstring JNICALL
Java_com_cartuchoengram_nativebridge_EngramNative_nativeGetTelemetry(JNIEnv* env, jclass) {
    EngramTelemetry t = engine.telemetry();
    const LlamaModelInfo& info = engine.modelInfo();
    char buffer[768];
    std::snprintf(
        buffer, sizeof(buffer),
        "{\"hits\":%llu,\"misses\":%llu,\"cache_hits\":%llu,\"cache_misses\":%llu,"
        "\"cache_evictions\":%llu,\"cache_bytes\":%llu,"
        "\"last_sim\":%.4f,\"last_gate\":%.4f,"
        "\"lookup_us\":%.2f,\"mapped_bytes\":%llu,\"tokens_per_sec\":%.2f,"
        "\"prompt_tokens\":%llu,\"generated_tokens\":%llu,\"ctx_used\":%llu,\"ctx_max\":%llu,"
        "\"cartridge_loaded\":%s,\"cartridge_enabled\":%s,\"cartridge_compatible\":%s,"
        "\"cartridge_hidden_size\":%d,\"cartridge_num_vectors\":%d,\"model_n_embd\":%d}",
        static_cast<unsigned long long>(t.hits),
        static_cast<unsigned long long>(t.misses),
        static_cast<unsigned long long>(t.cache_hits),
        static_cast<unsigned long long>(t.cache_misses),
        static_cast<unsigned long long>(t.cache_evictions),
        static_cast<unsigned long long>(t.cache_bytes),
        t.last_sim,
        t.last_gate,
        t.lookup_us,
        static_cast<unsigned long long>(t.mapped_bytes),
        t.tokens_per_sec,
        static_cast<unsigned long long>(t.prompt_tokens),
        static_cast<unsigned long long>(t.generated_tokens),
        static_cast<unsigned long long>(t.ctx_used),
        static_cast<unsigned long long>(t.ctx_max),
        t.cartridge_loaded ? "true" : "false",
        t.cartridge_enabled ? "true" : "false",
        t.cartridge_compatible ? "true" : "false",
        t.cartridge_hidden_size,
        t.cartridge_num_vectors,
        info.n_embd);
    return env->NewStringUTF(buffer);
}

}
