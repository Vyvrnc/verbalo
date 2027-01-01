// JNI of libtinyasrjni.so: tinyasr (github.com/dkaraush/tinyasr, Apache 2.0) on the CPU.
// The library is linked statically from libtinyasr.a (tools/fetch-tinyasr.sh).

#include <jni.h>

#include <algorithm>
#include <string>

#include "tinyasr.h"

#define TINY_FN(ret, name) extern "C" JNIEXPORT ret JNICALL Java_cz_vyvrnc_transcribronpu_tiny_TinyNative_##name

namespace {

void fail(JNIEnv* env, const std::string& message) {
    if (jclass c = env->FindClass("java/lang/IllegalStateException")) env->ThrowNew(c, message.c_str());
}

// Real UTF-8 (the JNI string functions use "modified UTF-8"), so text crosses as bytes.
std::string bytes(JNIEnv* env, jbyteArray a) {
    if (!a) return {};
    std::string s(env->GetArrayLength(a), '\0');
    env->GetByteArrayRegion(a, 0, static_cast<jsize>(s.size()), reinterpret_cast<jbyte*>(s.data()));
    return s;
}

}  // namespace

TINY_FN(jlong, open)(JNIEnv* env, jclass, jbyteArray model, jbyteArray vad, jint threads) {
    char err[512] = {0};
    tinyasr_models* m = tinyasr_load_file(bytes(env, model).c_str(), bytes(env, vad).c_str(), err, sizeof err);
    if (!m) { fail(env, std::string("tinyasr: ") + err); return 0; }
    tinyasr_set_threads(m, static_cast<uint32_t>(threads));
    return reinterpret_cast<jlong>(m);
}

// One JSON array of words per line: [{"text","start","end"[,"join":true]}, ...]
TINY_FN(jbyteArray, transcribe)(JNIEnv* env, jclass, jlong handle, jfloatArray pcm, jbyteArray lang, jbyteArray terms) {
    char err[512] = {0};
    auto* m = reinterpret_cast<tinyasr_models*>(handle);
    tinyasr_file* f = tinyasr_file_new(m, bytes(env, lang).c_str(), 0, err, sizeof err);
    if (!f) { fail(env, std::string("tinyasr: ") + err); return nullptr; }
    const std::string context = bytes(env, terms);
    if (!context.empty()) tinyasr_file_set_context(f, context.c_str(), nullptr, nullptr, 0.0f);

    std::string out;
    auto drain = [&] {
        while (const char* words = tinyasr_file_next(f)) { out += words; out += '\n'; }
    };
    // A second at a time: the library then keeps only its sliding window.
    constexpr jsize kChunk = 16000;
    float chunk[kChunk];
    const jsize total = env->GetArrayLength(pcm);
    for (jsize at = 0; at < total; at += kChunk) {
        const jsize n = std::min(kChunk, total - at);
        env->GetFloatArrayRegion(pcm, at, n, chunk);
        tinyasr_file_push(f, chunk, static_cast<size_t>(n));
        drain();
    }
    tinyasr_file_finish(f);
    drain();
    tinyasr_file_free(f);

    jbyteArray result = env->NewByteArray(static_cast<jsize>(out.size()));
    if (result) env->SetByteArrayRegion(result, 0, static_cast<jsize>(out.size()), reinterpret_cast<const jbyte*>(out.data()));
    return result;
}

TINY_FN(void, close)(JNIEnv*, jclass, jlong handle) {
    tinyasr_free(reinterpret_cast<tinyasr_models*>(handle));
}
