// JNI bridge between Kotlin TtsEngine and Gaurav-code7/Tts_gen (libtts_engine.so).
//
// Mirrors the conventions in llama-jni.cpp:
//   1. RegisterNatives in JNI_OnLoad so linkage does not rely on mangled names.
//   2. UTF-16 <-> UTF-8 conversion avoids modified-UTF-8 bugs on Devanagari/emoji.
//   3. Zero C++ exceptions cross the JNI boundary.

#include <jni.h>
#include <android/log.h>

#include <cstdint>
#include <mutex>
#include <string>
#include <vector>

#include "tts_engine.h"

#define TAG "localmind-tts"
#define LOGi(...) __android_log_print(ANDROID_LOG_INFO,  TAG, __VA_ARGS__)
#define LOGw(...) __android_log_print(ANDROID_LOG_WARN,  TAG, __VA_ARGS__)
#define LOGe(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {

std::mutex g_err_mutex;
std::string g_last_init_error;

void set_init_error(const std::string &msg) {
    std::lock_guard<std::mutex> lock(g_err_mutex);
    g_last_init_error = msg;
}

std::string get_init_error() {
    std::lock_guard<std::mutex> lock(g_err_mutex);
    return g_last_init_error;
}

std::string jstring_to_utf8(JNIEnv *env, jstring s) {
    if (!s) return {};
    const jsize len = env->GetStringLength(s);
    const jchar *u16 = env->GetStringChars(s, nullptr);
    if (!u16) return {};
    std::string out;
    out.reserve(static_cast<size_t>(len) * 2);
    for (jsize i = 0; i < len; ++i) {
        unsigned int cp = u16[i];
        if (cp >= 0xD800 && cp <= 0xDBFF && i + 1 < len) {
            const unsigned int lo = u16[i + 1];
            if (lo >= 0xDC00 && lo <= 0xDFFF) {
                cp = 0x10000 + ((cp - 0xD800) << 10) + (lo - 0xDC00);
                ++i;
            }
        }
        if (cp < 0x80) {
            out.push_back(static_cast<char>(cp));
        } else if (cp < 0x800) {
            out.push_back(static_cast<char>(0xC0 | (cp >> 6)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else if (cp < 0x10000) {
            out.push_back(static_cast<char>(0xE0 | (cp >> 12)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else {
            out.push_back(static_cast<char>(0xF0 | (cp >> 18)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 12) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        }
    }
    env->ReleaseStringChars(s, u16);
    return out;
}

jstring utf8_to_jstring(JNIEnv *env, const char *cstr) {
    static const jchar kEmpty[1] = {0};
    if (!cstr || cstr[0] == '\0') return env->NewString(kEmpty, 0);
    const std::string s(cstr);
    std::vector<jchar> u16;
    u16.reserve(s.size());
    size_t i = 0;
    while (i < s.size()) {
        const unsigned char c = static_cast<unsigned char>(s[i]);
        unsigned int cp = 0;
        size_t n = 1;
        if (c < 0x80)      { cp = c;        n = 1; }
        else if (c < 0xC0) { cp = 0xFFFD;   n = 1; }
        else if (c < 0xE0) { cp = c & 0x1F; n = 2; }
        else if (c < 0xF0) { cp = c & 0x0F; n = 3; }
        else               { cp = c & 0x07; n = 4; }
        if (i + n > s.size()) break;
        for (size_t k = 1; k < n; ++k) {
            cp = (cp << 6) | (static_cast<unsigned char>(s[i + k]) & 0x3F);
        }
        i += n;
        if (cp < 0x10000) {
            u16.push_back(static_cast<jchar>(cp));
        } else {
            cp -= 0x10000;
            u16.push_back(static_cast<jchar>(0xD800 + (cp >> 10)));
            u16.push_back(static_cast<jchar>(0xDC00 + (cp & 0x3FF)));
        }
    }
    if (u16.empty()) return env->NewString(kEmpty, 0);
    return env->NewString(u16.data(), static_cast<jsize>(u16.size()));
}

tts_handle_t *to_handle(jlong ptr) {
    return reinterpret_cast<tts_handle_t *>(static_cast<uintptr_t>(ptr));
}

jlong native_init(JNIEnv *env, jobject /*thiz*/,
                  jstring j_manifest, jstring j_voices_dir,
                  jstring j_backend, jstring j_language,
                  jint threads, jfloat speed) {
    const std::string manifest = jstring_to_utf8(env, j_manifest);
    const std::string voices_dir = jstring_to_utf8(env, j_voices_dir);
    const std::string backend = jstring_to_utf8(env, j_backend);
    const std::string language = jstring_to_utf8(env, j_language);

    if (manifest.empty()) {
        set_init_error("TTS manifest path must not be empty.");
        return 0;
    }

    tts_config_t cfg;
    tts_default_config(&cfg);
    cfg.model_manifest_path = manifest.c_str();
    cfg.voices_dir = voices_dir.empty() ? "voices" : voices_dir.c_str();
    cfg.backend_type = backend.empty() ? "auto" : backend.c_str();
    cfg.execution_provider = "cpu";
    cfg.language = language.empty() ? "auto" : language.c_str();
    cfg.intra_op_threads = threads > 0 ? threads : 2;
    cfg.inter_op_threads = 1;
    cfg.speed = speed > 0.0f ? speed : 1.0f;

    tts_handle_t *handle = nullptr;
    const tts_status_t st = tts_init(&cfg, &handle);
    if (st != TTS_OK || !handle) {
        const char *msg = handle ? tts_get_last_error(handle) : "tts_init failed";
        LOGe("tts_init failed (%d): %s", static_cast<int>(st), msg ? msg : "unknown");
        set_init_error(msg ? msg : "tts_init failed");
        if (handle) tts_destroy(handle);
        return 0;
    }

    set_init_error("");
    LOGi("tts_init ok: sample_rate=%d", tts_get_sample_rate(handle));
    return static_cast<jlong>(reinterpret_cast<uintptr_t>(handle));
}

void native_destroy(JNIEnv * /*env*/, jobject /*thiz*/, jlong ptr) {
    tts_handle_t *handle = to_handle(ptr);
    if (handle) {
        tts_destroy(handle);
    }
}

jstring native_last_error(JNIEnv *env, jobject /*thiz*/, jlong ptr) {
    tts_handle_t *handle = to_handle(ptr);
    if (!handle) {
        const std::string err = get_init_error();
        return utf8_to_jstring(env, err.c_str());
    }
    return utf8_to_jstring(env, tts_get_last_error(handle));
}

jint native_sample_rate(JNIEnv * /*env*/, jobject /*thiz*/, jlong ptr) {
    tts_handle_t *handle = to_handle(ptr);
    if (!handle) return 0;
    return tts_get_sample_rate(handle);
}

jint native_load_voice(JNIEnv *env, jobject /*thiz*/, jlong ptr,
                       jstring j_voice_id, jstring j_mood) {
    tts_handle_t *handle = to_handle(ptr);
    if (!handle) return static_cast<jint>(TTS_ERR_INVALID_ARGUMENT);
    const std::string voice_id = jstring_to_utf8(env, j_voice_id);
    const std::string mood = jstring_to_utf8(env, j_mood);
    return static_cast<jint>(tts_load_voice(
        handle, voice_id.c_str(), mood.empty() ? nullptr : mood.c_str()));
}

jint native_register_voice(JNIEnv *env, jobject /*thiz*/, jlong ptr,
                           jstring j_voice_id, jstring j_ref_wav,
                           jstring j_transcript) {
    tts_handle_t *handle = to_handle(ptr);
    if (!handle) return static_cast<jint>(TTS_ERR_INVALID_ARGUMENT);
    const std::string voice_id = jstring_to_utf8(env, j_voice_id);
    const std::string ref_wav = jstring_to_utf8(env, j_ref_wav);
    const std::string transcript = jstring_to_utf8(env, j_transcript);
    return static_cast<jint>(tts_register_voice(
        handle, voice_id.c_str(), ref_wav.c_str(), transcript.c_str()));
}

jint native_push_stream_text(JNIEnv *env, jobject /*thiz*/, jlong ptr,
                             jstring j_text) {
    tts_handle_t *handle = to_handle(ptr);
    if (!handle) return static_cast<jint>(TTS_ERR_INVALID_ARGUMENT);
    const std::string text = jstring_to_utf8(env, j_text);
    if (text.empty()) return static_cast<jint>(TTS_OK);
    return static_cast<jint>(tts_push_stream_text(handle, text.c_str()));
}

jint native_flush_stream(JNIEnv * /*env*/, jobject /*thiz*/, jlong ptr) {
    tts_handle_t *handle = to_handle(ptr);
    if (!handle) return static_cast<jint>(TTS_ERR_INVALID_ARGUMENT);
    return static_cast<jint>(tts_flush_stream(handle));
}

jint native_pop_audio_pcm(JNIEnv *env, jobject /*thiz*/, jlong ptr,
                          jshortArray j_out, jint max_samples) {
    tts_handle_t *handle = to_handle(ptr);
    if (!handle || !j_out || max_samples <= 0) {
        return -static_cast<jint>(TTS_ERR_INVALID_ARGUMENT);
    }
    const jsize arr_len = env->GetArrayLength(j_out);
    const int32_t cap = max_samples < arr_len ? max_samples : static_cast<int32_t>(arr_len);
    std::vector<int16_t> buf(static_cast<size_t>(cap));
    const int32_t count = tts_pop_audio_pcm(handle, buf.data(), cap);
    if (count > 0) {
        env->SetShortArrayRegion(j_out, 0, count, reinterpret_cast<const jshort *>(buf.data()));
    }
    return count;
}

jint native_synthesize_text(JNIEnv *env, jobject /*thiz*/, jlong ptr,
                            jstring j_text, jstring j_out_path) {
    tts_handle_t *handle = to_handle(ptr);
    if (!handle) return static_cast<jint>(TTS_ERR_INVALID_ARGUMENT);
    const std::string text = jstring_to_utf8(env, j_text);
    const std::string out_path = jstring_to_utf8(env, j_out_path);
    return static_cast<jint>(tts_synthesize_text(
        handle, text.c_str(), out_path.c_str(), nullptr, nullptr, nullptr));
}

jint native_cancel(JNIEnv * /*env*/, jobject /*thiz*/, jlong ptr) {
    tts_handle_t *handle = to_handle(ptr);
    if (!handle) return static_cast<jint>(TTS_ERR_INVALID_ARGUMENT);
    return static_cast<jint>(tts_cancel(handle));
}

const JNINativeMethod kMethods[] = {
    {"nativeInit", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;IF)J",
     reinterpret_cast<void *>(native_init)},
    {"nativeDestroy", "(J)V", reinterpret_cast<void *>(native_destroy)},
    {"nativeLastError", "(J)Ljava/lang/String;", reinterpret_cast<void *>(native_last_error)},
    {"nativeSampleRate", "(J)I", reinterpret_cast<void *>(native_sample_rate)},
    {"nativeLoadVoice", "(JLjava/lang/String;Ljava/lang/String;)I",
     reinterpret_cast<void *>(native_load_voice)},
    {"nativeRegisterVoice", "(JLjava/lang/String;Ljava/lang/String;Ljava/lang/String;)I",
     reinterpret_cast<void *>(native_register_voice)},
    {"nativePushStreamText", "(JLjava/lang/String;)I",
     reinterpret_cast<void *>(native_push_stream_text)},
    {"nativeFlushStream", "(J)I", reinterpret_cast<void *>(native_flush_stream)},
    {"nativePopAudioPcm", "(J[SI)I", reinterpret_cast<void *>(native_pop_audio_pcm)},
    {"nativeSynthesizeText", "(JLjava/lang/String;Ljava/lang/String;)I",
     reinterpret_cast<void *>(native_synthesize_text)},
    {"nativeCancel", "(J)I", reinterpret_cast<void *>(native_cancel)},
};

}  // namespace

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void * /*reserved*/) {
    JNIEnv *env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) != JNI_OK || !env) {
        return JNI_ERR;
    }
    jclass cls = env->FindClass("com/localmind/app/engine/TtsEngine");
    if (!cls) {
        LOGe("Could not find com/localmind/app/engine/TtsEngine");
        return JNI_ERR;
    }
    if (env->RegisterNatives(cls, kMethods, sizeof(kMethods) / sizeof(kMethods[0])) != JNI_OK) {
        LOGe("RegisterNatives failed for TtsEngine");
        return JNI_ERR;
    }
    LOGi("TtsEngine JNI bridge registered");
    return JNI_VERSION_1_6;
}
