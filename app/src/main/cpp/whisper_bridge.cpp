// JNI bridge to whisper.cpp: offline speech recognition with a Whisper model (ggml .bin file)
// that the user installs from the phone's storage. Audio is 16 kHz mono float PCM.

#include <android/log.h>
#include <jni.h>
#include <unistd.h>

#include <algorithm>
#include <atomic>
#include <mutex>
#include <string>

#include "ggml_setup.h"
#include "whisper.h"

#define TAG "pdfwhisper"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {

std::mutex g_mutex;
whisper_context *g_context = nullptr;
std::atomic<bool> g_cancel{false};

void log_to_android(ggml_log_level level, const char *text, void * /*data*/) {
    if (level == GGML_LOG_LEVEL_ERROR || level == GGML_LOG_LEVEL_WARN) {
        __android_log_write(level == GGML_LOG_LEVEL_ERROR ? ANDROID_LOG_ERROR : ANDROID_LOG_WARN,
                            TAG, text);
    }
}

bool should_abort(void * /*data*/) { return g_cancel.load(); }


std::string to_string(JNIEnv *env, jstring value) {
    const char *chars = env->GetStringUTFChars(value, nullptr);
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

}  // namespace

extern "C" JNIEXPORT void JNICALL
Java_app_grapheneos_pdfviewer_ai_WhisperBridge_nativeInit(JNIEnv *env, jobject /*this*/, jstring lib_dir) {
    pdfai::load_backends(to_string(env, lib_dir));
}

extern "C" JNIEXPORT jint JNICALL
Java_app_grapheneos_pdfviewer_ai_WhisperBridge_nativeLoad(JNIEnv *env, jobject /*this*/,
                                                          jstring jpath) {
    std::lock_guard<std::mutex> lock(g_mutex);
    whisper_log_set(log_to_android, nullptr);
    if (g_context != nullptr) {
        whisper_free(g_context);
        g_context = nullptr;
    }
    const std::string path = to_string(env, jpath);
    whisper_context_params params = whisper_context_default_params();
    params.use_gpu = false;
    g_context = whisper_init_from_file_with_params(path.c_str(), params);
    if (g_context == nullptr) {
        LOGE("could not load %s", path.c_str());
        return 1;
    }
    return 0;
}

// Returns the recognized text as UTF-8 bytes, or null on failure or cancellation.
extern "C" JNIEXPORT jbyteArray JNICALL
Java_app_grapheneos_pdfviewer_ai_WhisperBridge_nativeTranscribe(JNIEnv *env, jobject /*this*/,
                                                                jfloatArray jpcm,
                                                                jstring jlanguage) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_context == nullptr) {
        return nullptr;
    }
    g_cancel.store(false);
    const std::string language = to_string(env, jlanguage);

    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = pdfai::fast_core_count();
    params.language = language.c_str();
    params.translate = false;
    params.no_timestamps = true;
    params.single_segment = false;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_special = false;
    params.print_timestamps = false;
    params.abort_callback = should_abort;
    params.abort_callback_user_data = nullptr;

    const jsize count = env->GetArrayLength(jpcm);
    jfloat *pcm = env->GetFloatArrayElements(jpcm, nullptr);
    const int result = whisper_full(g_context, params, pcm, count);
    env->ReleaseFloatArrayElements(jpcm, pcm, JNI_ABORT);
    if (result != 0 || g_cancel.load()) {
        return nullptr;
    }

    std::string text;
    const int segments = whisper_full_n_segments(g_context);
    for (int i = 0; i < segments; i++) {
        text += whisper_full_get_segment_text(g_context, i);
    }
    jbyteArray bytes = env->NewByteArray(static_cast<jsize>(text.size()));
    env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(text.size()),
                            reinterpret_cast<const jbyte *>(text.data()));
    return bytes;
}

extern "C" JNIEXPORT void JNICALL
Java_app_grapheneos_pdfviewer_ai_WhisperBridge_nativeCancel(JNIEnv * /*env*/, jobject /*this*/) {
    g_cancel.store(true);
}

extern "C" JNIEXPORT void JNICALL
Java_app_grapheneos_pdfviewer_ai_WhisperBridge_nativeUnload(JNIEnv * /*env*/, jobject /*this*/) {
    g_cancel.store(true);
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_context != nullptr) {
        whisper_free(g_context);
        g_context = nullptr;
    }
}
