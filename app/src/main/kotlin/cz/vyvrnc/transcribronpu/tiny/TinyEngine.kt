package cz.vyvrnc.transcribronpu.tiny

import android.content.Context
import android.util.Log
import cz.vyvrnc.transcribronpu.history.AppLog
import cz.vyvrnc.transcribronpu.npu.NpuEngine
import dev.soupslurpr.transcribro.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Process-wide tinyasr on the CPU, the counterpart of [NpuEngine]. It needs about 120 MB, so it
 * may stay loaded next to Gemma; it is still released after [IDLE_RELEASE_MS] without use.
 */
object TinyEngine {
    private const val TAG = "TinyEngine"
    private const val IDLE_RELEASE_MS = 10 * 60 * 1000L
    /** The two prime cores; the library's authors measured no gain from more on this chip. */
    private const val THREADS = 2

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var handle = 0L
    private var loaded: TinyModel.Pack? = null
    private var idleJob: Job? = null

    fun preload(context: Context, language: String) {
        val app = context.applicationContext
        val pack = TinyModel.pack(language) ?: return
        if (!TinyModel.ready(app, pack)) return
        scope.launch {
            runCatching { mutex.withLock { ensureLoaded(app, pack) } }.onFailure { Log.w(TAG, "preload failed", it) }
            scheduleIdleRelease()
        }
    }

    /**
     * 16 kHz mono PCM of any length -> words. [language] must have a pack in
     * [TinyModel]; [terms] are names and words to prefer. Throws IllegalStateException when the model is
     * missing or cannot be loaded.
     */
    suspend fun transcribe(context: Context, pcm: FloatArray, language: String, terms: String?): List<TinyWords.Word> =
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            try {
                mutex.withLock {
                    val t0 = System.nanoTime()
                    run(app, pcm, language, terms).also {
                        AppLog.i(app, "tinyasr", "%.1f s zvuku přepsáno za %d ms".format(
                            pcm.size / 16000f, (System.nanoTime() - t0) / 1_000_000))
                    }
                }
            } catch (e: Exception) {
                AppLog.e(app, "tinyasr", "přepis selhal", e)
                throw e
            } finally {
                scheduleIdleRelease()
            }
        }

    /** Like [transcribe] but null at once when busy or not loaded yet (live previews). */
    suspend fun tryTranscribe(context: Context, pcm: FloatArray, language: String, terms: String?): List<TinyWords.Word>? =
        withContext(Dispatchers.IO) {
            if (!mutex.tryLock()) return@withContext null
            try {
                if (handle == 0L || loaded != TinyModel.pack(language)) null else run(context.applicationContext, pcm, language, terms)
            } finally {
                mutex.unlock()
                scheduleIdleRelease()
            }
        }

    /** Call with [mutex] held. */
    private fun run(app: Context, pcm: FloatArray, language: String, terms: String?): List<TinyWords.Word> {
        val pack = TinyModel.pack(language) ?: throw IllegalStateException("tinyasr: $language")
        val code = TinyModel.modelCode(language).toByteArray()
        return TinyWords.parse(TinyNative.transcribe(ensureLoaded(app, pack), pcm, code, terms?.toByteArray()).decodeToString())
    }

    /** Call with [mutex] held. */
    private fun ensureLoaded(context: Context, pack: TinyModel.Pack): Long {
        if (handle != 0L && loaded == pack) return handle
        close()
        if (!TinyModel.ready(context, pack)) throw IllegalStateException(context.getString(R.string.file_error_tiny_missing))
        val t0 = System.nanoTime()
        handle = TinyNative.open(
            TinyModel.model(context, pack).absolutePath.toByteArray(), TinyModel.vad(context).absolutePath.toByteArray(), THREADS)
        loaded = pack
        AppLog.i(context, "tinyasr", "model ${pack.name} načten za ${(System.nanoTime() - t0) / 1_000_000} ms")
        return handle
    }

    /** Call with [mutex] held. */
    private fun close() {
        if (handle == 0L) return
        TinyNative.close(handle)
        handle = 0L
        loaded = null
    }

    @Synchronized
    private fun scheduleIdleRelease() {
        idleJob?.cancel()
        idleJob = scope.launch {
            delay(IDLE_RELEASE_MS)
            mutex.withLock {
                if (handle != 0L) {
                    close()
                    Log.i(TAG, "released after idle")
                }
            }
        }
    }
}
