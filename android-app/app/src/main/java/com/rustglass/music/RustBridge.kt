package com.rustglass.music

object RustBridge {
    init {
        System.loadLibrary("rust_music_core")
    }

    external fun nativeInit(): Boolean
    external fun nativeLoad(fileDescriptor: Int, extension: String): Boolean
    external fun nativePlay()
    external fun nativePause()
    external fun nativeSeekToMs(milliseconds: Long)
    external fun nativePositionMs(): Long
    external fun nativeDurationMs(): Long
    external fun nativeIsPlaying(): Boolean
    external fun nativeSetEqBand(band: Int, gainDb: Float)
    external fun nativeSetGain(gain: Float)
    external fun nativeSetSpeed(speed: Float)
    external fun nativeSpectrum(): FloatArray
    external fun nativeScanDirectory(rootPath: String): String
    external fun nativeLastError(): String
}
