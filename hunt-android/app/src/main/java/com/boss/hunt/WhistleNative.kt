package com.boss.hunt

internal object WhistleNative {
    init { System.loadLibrary("whistle_jni") }
    external fun nativeLoadModel(modelPath: String): String
    external fun nativeTranscribe(audio: FloatArray, language: String, keywords: String): String
}
