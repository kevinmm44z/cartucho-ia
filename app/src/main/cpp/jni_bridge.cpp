#include <jni.h>
#include <string>

#include "llama_engine.h"
#include "engram_reader.h"

static LLamaEngine engine;

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_cartuchoengram_nativebridge_EngramNative_nativeLoadModel(JNIEnv* env, jclass, jstring path,
                                                                  jint threads, jint ctx) {
    const char* p = env->GetStringUTFChars(path, nullptr);
    std::string s(p ? p : "");
    env->ReleaseStringUTFChars(path,p);
    return engine.loadModel(s, threads, ctx);
}

JNIEXPORT void JNICALL
Java_com_cartuchoengram_nativebridge_EngramNative_nativeUnloadModel(JNIEnv*, jclass) {
    engine.unloadModel();
}

JNIEXPORT jboolean JNICALL
Java_com_cartuchoengram_nativebridge_EngramNative_nativeLoadCartridge(JNIEnv* env, jclass, jstring dir) {
    const char* p = env->GetStringUTFChars(dir, nullptr);
    std::string s(p ? p : "");
    env->ReleaseStringUTFChars(dir,p);
    return engine.loadCartridge(s);
}

JNIEXPORT void JNICALL
Java_com_cartuchoengram_nativebridge_EngramNative_nativeUnloadCartridge(JNIEnv*, jclass) {
    engine.unloadCartridge();
}

JNIEXPORT void JNICALL
Java_com_cartuchoengram_nativebridge_EngramNative_nativeSetCartridgeEnabled(JNIEnv*, jclass, jboolean enabled) {
    engine.setCartridgeEnabled(enabled);
}

JNIEXPORT jboolean JNICALL
Java_com_cartuchoengram_nativebridge_EngramNative_nativeBuildCartridge(
    JNIEnv* env, jclass, jstring text, jstring directory,
    jstring modelName, jint hiddenSize, jint vocabSize) {

    const char* t=env->GetStringUTFChars(text,nullptr);
    const char* d=env->GetStringUTFChars(directory,nullptr);
    const char* m=env->GetStringUTFChars(modelName,nullptr);

    std::string text_s(t?t:"");
    std::string dir_s(d?d:"");
    std::string model_s(m?m:"");

    env->ReleaseStringUTFChars(text,t);
    env->ReleaseStringUTFChars(directory,d);
    env->ReleaseStringUTFChars(modelName,m);

    if (!engine.modelInfo().n_embd) {
        return false;
    }

    return engine.buildCartridge(text_s,dir_s,[&](int,int,int){});
}

JNIEXPORT jstring JNICALL
Java_com_cartuchoengram_nativebridge_EngramNative_nativeGenerateStream(JNIEnv* env, jclass,
                                                                      jstring prompt, jfloat temperature,
                                                                       jint maxTokens, jint nThreads,
                                                                       jobject callback) {
    const char* p=env->GetStringUTFChars(prompt,nullptr);
    std::string prompt_s(p?p:"");
    env->ReleaseStringUTFChars(prompt,p);

    jclass callback_class=env->GetObjectClass(callback);
    jmethodID on_token=env->GetMethodID(callback_class,"onToken","(Ljava/lang/String;)V");

    std::string generated;
    LLamaEngine::GenerationParams params;
    params.temperature = static_cast<float>(temperature);
    params.max_tokens = static_cast<int>(maxTokens);
    params.n_threads = static_cast<int>(nThreads);
    params.embeddings = false;
    engine.generateStream(prompt_s, params,
        [&](const std::string& piece){
            generated += piece;
            if(on_token) {
                jstring js=env->NewStringUTF(piece.c_str());
                env->CallVoidMethod(callback,on_token,js);
                env->DeleteLocalRef(js);
            }
        },
        [&](const std::string& event){
            if(event.rfind("ERROR:",0)==0) generated = event;
        });

    env->DeleteLocalRef(callback_class);
    return env->NewStringUTF(generated.c_str());
}

JNIEXPORT jstring JNICALL
Java_com_cartuchoengram_nativebridge_EngramNative_nativeGetModelInfo(JNIEnv* env, jclass) {
    const LlamaModelInfo& info=engine.modelInfo();
    char buffer[512];
    snprintf(buffer,sizeof(buffer),
             "{\"loaded\":%s,\"n_embd\":%d,\"vocab_size\":%d,\"ctx_size\":%d}",
             info.n_embd>0?"true":"false",info.n_embd,info.vocab_size,
             info.n_embd>0?2048:0);
    return env->NewStringUTF(buffer);
}

JNIEXPORT jstring JNICALL
Java_com_cartuchoengram_nativebridge_EngramNative_nativeGetTelemetry(JNIEnv* env, jclass) {
    EngramTelemetry t = engine.telemetry();
    char buffer[512];
    snprintf(buffer,sizeof(buffer),
             "{\"hits\":%llu,\"misses\":%llu,\"last_sim\":%.6f,\"last_gate\":%.6f,\"mapped_bytes\":%llu,\"lookup_us\":%.3f,\"tokens_per_sec\":%.3f,\"prompt_tokens\":%llu,\"generated_tokens\":%llu,\"ctx_used\":%llu,\"ctx_max\":%llu}",
             (unsigned long long)t.hits,(unsigned long long)t.misses,t.last_sim,t.last_gate,
             (unsigned long long)t.mapped_bytes,t.lookup_us,t.tokens_per_sec,
             (unsigned long long)t.prompt_tokens,(unsigned long long)t.generated_tokens,
             (unsigned long long)t.ctx_used,(unsigned long long)t.ctx_max);
    return env->NewStringUTF(buffer);
}

}
