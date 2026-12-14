#include <jni.h>
#include <android/log.h>
#include <string>
#include <vector>
#include <mutex>

#if DESI_HAS_WHISPER_CPP
#include "whisper.h"
#endif

#define LOG_TAG "DesiWhisperJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {
std::mutex g_whisper_mutex;
}

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_desikaraoke_nativewhisper_WhisperNative_nativeIsWhisperCompiled(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
#if DESI_HAS_WHISPER_CPP
    return JNI_TRUE;
#else
    return JNI_FALSE;
#endif
}

JNIEXPORT jlong JNICALL
Java_com_desikaraoke_nativewhisper_WhisperNative_nativeInitContext(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring modelPath
) {
    if (modelPath == nullptr) return 0L;
    const char* pathChars = env->GetStringUTFChars(modelPath, nullptr);
    std::string path(pathChars ? pathChars : "");
    if (pathChars) env->ReleaseStringUTFChars(modelPath, pathChars);

#if DESI_HAS_WHISPER_CPP
    std::lock_guard<std::mutex> lock(g_whisper_mutex);
    struct whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;
    struct whisper_context* ctx = whisper_init_from_file_with_params(path.c_str(), cparams);
    if (!ctx) {
        LOGE("Failed to load whisper model at %s", path.c_str());
        return 0L;
    }
    LOGI("Loaded whisper context from %s", path.c_str());
    return reinterpret_cast<jlong>(ctx);
#else
    LOGI("Whisper stub init called for %s", path.c_str());
    return 0L;
#endif
}

JNIEXPORT void JNICALL
Java_com_desikaraoke_nativewhisper_WhisperNative_nativeFreeContext(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong contextPtr
) {
#if DESI_HAS_WHISPER_CPP
    if (contextPtr != 0L) {
        std::lock_guard<std::mutex> lock(g_whisper_mutex);
        auto* ctx = reinterpret_cast<struct whisper_context*>(contextPtr);
        whisper_free(ctx);
    }
#else
    (void)contextPtr;
#endif
}

/**
 * Returns a JSON array string of segments with word/token timestamps:
 * [{"startSec": 0.20, "endSec": 2.10, "text": "..."}]
 */
JNIEXPORT jstring JNICALL
Java_com_desikaraoke_nativewhisper_WhisperNative_nativeTranscribePcm16k(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong contextPtr,
    jfloatArray audioSamples,
    jstring languageCode,
    jstring initialPrompt,
    jint threads
) {
#if DESI_HAS_WHISPER_CPP
    if (contextPtr == 0L || audioSamples == nullptr) {
        return env->NewStringUTF("[]");
    }

    auto* ctx = reinterpret_cast<struct whisper_context*>(contextPtr);
    jsize len = env->GetArrayLength(audioSamples);
    std::vector<float> pcm(static_cast<size_t>(len));
    env->GetFloatArrayRegion(audioSamples, 0, len, pcm.data());

    const char* langChars = languageCode ? env->GetStringUTFChars(languageCode, nullptr) : nullptr;
    std::string lang(langChars ? langChars : "auto");
    if (langChars) env->ReleaseStringUTFChars(languageCode, langChars);

    const char* promptChars = initialPrompt ? env->GetStringUTFChars(initialPrompt, nullptr) : nullptr;
    std::string prompt(promptChars ? promptChars : "");
    if (promptChars) env->ReleaseStringUTFChars(initialPrompt, promptChars);

    struct whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = threads > 0 ? threads : 4;
    params.translate = false;
    params.token_timestamps = true;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;
    if (lang != "auto" && !lang.empty()) {
        params.language = lang.c_str();
    } else {
        params.language = "auto";
    }
    if (!prompt.empty()) {
        params.initial_prompt = prompt.c_str();
    }

    std::lock_guard<std::mutex> lock(g_whisper_mutex);
    if (whisper_full(ctx, params, pcm.data(), static_cast<int>(pcm.size())) != 0) {
        LOGE("whisper_full failed");
        return env->NewStringUTF("[]");
    }

    int nSegments = whisper_full_n_segments(ctx);
    std::string json = "[";
    for (int i = 0; i < nSegments; ++i) {
        const char* segText = whisper_full_get_segment_text(ctx, i);
        int64_t t0 = whisper_full_get_segment_t0(ctx, i);
        int64_t t1 = whisper_full_get_segment_t1(ctx, i);
        double startSec = static_cast<double>(t0) / 100.0;
        double endSec = static_cast<double>(t1) / 100.0;

        if (i > 0) json += ",";
        json += "{\"startSec\":" + std::to_string(startSec) +
                ",\"endSec\":" + std::to_string(endSec) +
                ",\"text\":\"";
        if (segText) {
            for (const char* p = segText; *p != '\0'; ++p) {
                if (*p == '\"') json += "\\\"";
                else if (*p == '\\') json += "\\\\";
                else if (*p == '\n') json += " ";
                else if (*p != '\r') json += *p;
            }
        }
        json += "\"}";
    }
    json += "]";
    return env->NewStringUTF(json.c_str());
#else
    (void)contextPtr;
    (void)audioSamples;
    (void)languageCode;
    (void)initialPrompt;
    (void)threads;
    return env->NewStringUTF("[]");
#endif
}

} // extern "C"
