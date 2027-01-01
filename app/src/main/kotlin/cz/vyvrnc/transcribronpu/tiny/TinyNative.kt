package cz.vyvrnc.transcribronpu.tiny

/** JNI of libtinyasrjni.so (app/src/main/cpp/tiny_asr.cpp). Strings cross as UTF-8 bytes. */
internal object TinyNative {
    init {
        System.loadLibrary("tinyasrjni")
    }

    /** Throws IllegalStateException with the reason. */
    @JvmStatic external fun open(model: ByteArray, vad: ByteArray, threads: Int): Long

    /** Lines of JSON arrays of {"text","start","end"[,"join":true]}, times in seconds. */
    @JvmStatic external fun transcribe(handle: Long, pcm: FloatArray, lang: ByteArray, terms: ByteArray?): ByteArray

    @JvmStatic external fun close(handle: Long)
}
