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

    return engine.buildCartridge(text_s,dir_s,[&](int,int,int){})
        && hiddenSize == engine.modelInfo().n_embd
        && vocabSize == engine.modelInfo().vocab_size;
}

JNIEXPORT jstring JNICALL
Java_com_cartuchoengram_nativebridge_EngramNative_nativeGetTelemetry(JNIEnv* env, jclass) {
    EngramTelemetry t = engine.telemetry();
    char buffer[512];
    snprintf(buffer,sizeof(buffer),
             "{\"hits\":%llu,\"misses\":%llu,\"last_sim\":%.6f,\"last_gate\":%.6f,\"mapped_bytes\":%llu,\"lookup_us\":%.3f}",
             (unsigned long long)t.hits,(unsigned long long)t.misses,t.last_sim,t.last_gate,
             (unsigned long long)t.mapped_bytes,t.lookup_us);
    return env->NewStringUTF(buffer);
}

}
