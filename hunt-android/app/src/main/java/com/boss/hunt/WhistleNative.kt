package com.boss.hunt

internal object WhistleNative {
    @Volatile private var loaded = false
    init { System.loadLibrary("whistle_jni") }

    external fun nativeLoadModel(modelPath: String): String
    external fun nativeTranscribe(audio: FloatArray, language: String, keywords: String): String

    @Synchronized
    fun loadModel(path: String): String {
        if (loaded) return ""
        val error = nativeLoadModel(path)
        if (error.isBlank()) loaded = true
        return error
    }
}
