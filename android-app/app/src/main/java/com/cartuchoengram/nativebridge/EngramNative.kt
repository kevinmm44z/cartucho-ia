package com.cartuchoengram.nativebridge

object EngramNative {
    init {
        try {
            System.loadLibrary("cartucho_engram")
        } catch (_: UnsatisfiedLinkError) {
            // Native library is linked when Android Gradle builds the CMake target.
        }
    }

    external fun nativeLoadModel(path: String, threads: Int, ctx: Int): Boolean
    external fun nativeUnloadModel()
    external fun nativeLoadCartridge(directory: String): Boolean
    external fun nativeUnloadCartridge()
    external fun nativeSetCartridgeEnabled(enabled: Boolean)
    external fun nativeBuildCartridge(text: String, directory: String, modelName: String, hiddenSize: Int, vocabSize: Int): Boolean
    external fun nativeGetTelemetry(): String
}
