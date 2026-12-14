package com.desikaraoke.nativewhisper

object WhisperNative {
    private var loaded: Boolean = false

    init {
        loaded = runCatching {
            System.loadLibrary("desikaraoke_whisper")
            true
        }.getOrDefault(false)
    }

    fun isLibraryLoaded(): Boolean = loaded

    fun isWhisperCompiled(): Boolean {
        return loaded && nativeIsWhisperCompiled()
    }

    fun initContext(modelPath: String): Long {
        if (!loaded) return 0L
        return nativeInitContext(modelPath)
    }

    fun freeContext(contextPtr: Long) {
        if (loaded && contextPtr != 0L) {
            nativeFreeContext(contextPtr)
        }
    }

    fun transcribePcm16k(
        contextPtr: Long,
        pcm16kMono: FloatArray,
        languageCode: String,
        initialPrompt: String,
        threads: Int
    ): String {
        if (!loaded || contextPtr == 0L) return "[]"
        return nativeTranscribePcm16k(contextPtr, pcm16kMono, languageCode, initialPrompt, threads)
    }

    private external fun nativeIsWhisperCompiled(): Boolean
    private external fun nativeInitContext(modelPath: String): Long
    private external fun nativeFreeContext(contextPtr: Long)
    private external fun nativeTranscribePcm16k(
        contextPtr: Long,
        audioSamples: FloatArray,
        languageCode: String,
        initialPrompt: String,
        threads: Int
    ): String
}
