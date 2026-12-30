#include <jni.h>
#include <android/log.h>
#include <cstdint>
#include <fstream>
#include <iterator>
#include <string>
#include <vector>
#include <algorithm>
#include "cactus.h"

#define LOG_TAG "WhistlePoc"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static jstring toJava(JNIEnv* env, const std::string& value) {
    return env->NewStringUTF(value.c_str());
}

static std::string lastError() {
    const char* error = cactus_last_error();
    return error ? std::string(error) : std::string("Unknown Cactus runtime error");
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_boss_whistlepoc_MainActivity_nativeLoadModel(
        JNIEnv* env, jobject /* thiz */, jstring modelPath) {
    const char* path = env->GetStringUTFChars(modelPath, nullptr);
    if (!path) return toJava(env, "Could not read model path");

    std::ifstream input(path, std::ios::binary);
    env->ReleaseStringUTFChars(modelPath, path);
    if (!input) return toJava(env, "Whistle model file could not be opened");

    std::vector<unsigned char> weights(
        (std::istreambuf_iterator<char>(input)),
        std::istreambuf_iterator<char>());
    if (weights.empty()) return toJava(env, "Whistle model file is empty");

    const int result = cactus_load(weights.data(), static_cast<uint64_t>(weights.size()));
    if (result < 0) return toJava(env, lastError());
    return toJava(env, "");
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_boss_whistlepoc_MainActivity_nativeTranscribe(
        JNIEnv* env, jobject /* thiz */, jfloatArray audioArray,
        jstring language, jstring keywords) {
    if (!audioArray) return toJava(env, "No audio samples supplied");

    const jsize count = env->GetArrayLength(audioArray);
    if (count <= 0) return toJava(env, "Audio recording was empty");

    std::vector<float> samples(static_cast<size_t>(count));
    env->GetFloatArrayRegion(audioArray, 0, count, samples.data());
    if (env->ExceptionCheck()) return toJava(env, "Could not read audio samples");

    const char* languageChars = language
        ? env->GetStringUTFChars(language, nullptr) : nullptr;
    if (language && !languageChars) return toJava(env, "Could not read language setting");

    const char* keywordChars = keywords
        ? env->GetStringUTFChars(keywords, nullptr) : nullptr;
    if (keywords && !keywordChars) {
        if (languageChars) env->ReleaseStringUTFChars(language, languageChars);
        return toJava(env, "Could not read vocabulary hints");
    }

    const size_t capacity = std::max<size_t>(
        16384, (static_cast<size_t>(count) / 16000 + 2) * 4096);
    std::vector<char> output(capacity, '\0');

    // Cactus 4 C ABI: audio, sample count, language, keyword phrases,
    // word-timestamp flag, output buffer and output capacity.
    const int result = cactus_transcribe(
        samples.data(), static_cast<int>(count),
        languageChars, keywordChars, 0,
        output.data(), static_cast<int>(output.size()));

    if (keywordChars) env->ReleaseStringUTFChars(keywords, keywordChars);
    if (languageChars) env->ReleaseStringUTFChars(language, languageChars);

    if (result < 0) return toJava(env, lastError());
    return toJava(env, std::string(output.data()));
}
