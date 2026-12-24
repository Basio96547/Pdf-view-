// JNI glue between LlamaBridge.kt and LlmEngine.

#include <android/log.h>
#include <jni.h>

#include <string>

#include "ggml_setup.h"
#include "llm_engine.h"

namespace {

pdfai::LlmEngine g_engine;

void log_to_android(ggml_log_level level, const char *text, void * /*data*/) {
    if (level == GGML_LOG_LEVEL_ERROR || level == GGML_LOG_LEVEL_WARN) {
        __android_log_write(level == GGML_LOG_LEVEL_ERROR ? ANDROID_LOG_ERROR : ANDROID_LOG_WARN, "pdfllm", text);
    }
}

std::string to_string(JNIEnv *env, jstring value) {
    const char *chars = env->GetStringUTFChars(value, nullptr);
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

std::string to_string(JNIEnv *env, jbyteArray value) {
    std::string result(static_cast<size_t>(env->GetArrayLength(value)), '\0');
    env->GetByteArrayRegion(value, 0, static_cast<jsize>(result.size()), reinterpret_cast<jbyte *>(result.data()));
    return result;
}

}  // namespace

extern "C" JNIEXPORT void JNICALL
Java_app_grapheneos_pdfviewer_ai_LlamaBridge_nativeInit(JNIEnv *env, jobject /*this*/, jstring lib_dir) {
    llama_log_set(log_to_android, nullptr);
    pdfai::load_backends(to_string(env, lib_dir));
    llama_backend_init();
}

extern "C" JNIEXPORT jint JNICALL
Java_app_grapheneos_pdfviewer_ai_LlamaBridge_nativeLoad(JNIEnv *env, jobject /*this*/, jstring path,
                                                         jint context_tokens, jboolean use_gpu,
                                                         jobject listener) {
    jmethodID on_progress = env->GetMethodID(env->GetObjectClass(listener), "onProgress", "(F)V");
    const std::function<bool(float)> progress = [&](float value) {
        env->CallVoidMethod(listener, on_progress, value);
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            return false;
        }
        return true;
    };
    return static_cast<jint>(g_engine.load(to_string(env, path), context_tokens, use_gpu == JNI_TRUE, progress));
}

extern "C" JNIEXPORT jint JNICALL
Java_app_grapheneos_pdfviewer_ai_LlamaBridge_nativeGenerate(JNIEnv *env, jobject /*this*/, jbyteArray prompt,
                                                             jint max_tokens, jfloat temperature,
                                                             jobject callback) {
    jmethodID on_token = env->GetMethodID(env->GetObjectClass(callback), "onToken", "([B)V");
    pdfai::GenerateOptions options;
    options.max_tokens = max_tokens;
    options.temperature = temperature;
    // Text crosses as bytes, in and out: JNI's modified UTF-8 cannot carry every character.
    const auto on_text = [&](const std::string &text) {
        jbyteArray bytes = env->NewByteArray(static_cast<jsize>(text.size()));
        env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(text.size()),
                                reinterpret_cast<const jbyte *>(text.data()));
        env->CallVoidMethod(callback, on_token, bytes);
        env->DeleteLocalRef(bytes);
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            return false;
        }
        return true;
    };
    return static_cast<jint>(g_engine.generate(to_string(env, prompt), options, on_text));
}

extern "C" JNIEXPORT void JNICALL
Java_app_grapheneos_pdfviewer_ai_LlamaBridge_nativeCancel(JNIEnv * /*env*/, jobject /*this*/) {
    g_engine.cancel();
}

extern "C" JNIEXPORT void JNICALL
Java_app_grapheneos_pdfviewer_ai_LlamaBridge_nativeUnload(JNIEnv * /*env*/, jobject /*this*/) {
    g_engine.unload();
}

extern "C" JNIEXPORT jstring JNICALL
Java_app_grapheneos_pdfviewer_ai_LlamaBridge_nativeGpuName(JNIEnv *env, jobject /*this*/) {
    return env->NewStringUTF(g_engine.gpu_name().c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_app_grapheneos_pdfviewer_ai_LlamaBridge_nativeSetGpuLimit(JNIEnv * /*env*/, jobject /*this*/, jint percent) {
    g_engine.set_gpu_limit(percent);
}

extern "C" JNIEXPORT jint JNICALL
Java_app_grapheneos_pdfviewer_ai_LlamaBridge_nativeContextSize(JNIEnv * /*env*/, jobject /*this*/) {
    return g_engine.context_size();
}
