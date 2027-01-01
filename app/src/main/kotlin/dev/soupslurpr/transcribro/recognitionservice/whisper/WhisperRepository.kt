package dev.soupslurpr.transcribro.recognitionservice.whisper

import android.content.Context
import cz.vyvrnc.transcribronpu.npu.NpuEngine
import cz.vyvrnc.transcribronpu.npu.NpuSettings
import cz.vyvrnc.transcribronpu.npu.Replacements
import cz.vyvrnc.transcribronpu.npu.SilenceSplitter
import cz.vyvrnc.transcribronpu.npu.SpeechEngine
import cz.vyvrnc.transcribronpu.npu.SpokenCommands
import cz.vyvrnc.transcribronpu.npu.WhisperTokenizer
import cz.vyvrnc.transcribronpu.tiny.TinyEngine
import cz.vyvrnc.transcribronpu.tiny.TinyWords

/**
 * Speech -> text through Whisper on the NPU or, when chosen for the language, tinyasr on the
 * CPU ([SpeechEngine]).
 * Settings (vocabulary, replacements) are read when first needed and then kept, so create
 * one instance per recognition session.
 */
class WhisperRepository(private val context: Context, private val extraTerms: List<String> = emptyList()) {
    /** Vocabulary as a comma list, null without any. */
    private val terms: String? by lazy {
        // Words for this one recording go last: the NPU keeps the end of a long prompt.
        val global = NpuSettings.vocabularyTerms(NpuSettings.vocabulary(context))
        val extra = extraTerms.map { it.trim() }.filter { it.isNotEmpty() }
        (global.filter { g -> extra.none { it.equals(g, ignoreCase = true) } } + extra)
            .takeIf { it.isNotEmpty() }?.joinToString(", ")
    }
    private val prompt: IntArray? by lazy {
        // Whisper continues the style of the prompt, so a plain comma list keeps punctuation
        // normal; the leading space matches how the terms would appear inside a sentence.
        terms?.let { WhisperTokenizer.encode(context, " $it") }
    }
    private val replacements by lazy {
        Replacements(NpuSettings.replacementRules(NpuSettings.replacements(context)))
    }

    /** 16 kHz mono PCM16 -> text. [language] is a Whisper code ("cs", "en", ...) or "auto". */
    suspend fun transcribeAudio(data: ShortArray, language: String): String {
        val pcm = toFloat(data)
        if (tiny(language)) {
            return finish(TinyWords.text(TinyEngine.transcribe(context, pcm, language, terms)), language)
        }
        // Long dictation is cut at pauses, one Whisper window per piece.
        val pieces = SilenceSplitter.split(pcm).map { range ->
            NpuEngine.transcribe(context, pcm.copyOfRange(range.first, range.last + 1), language, prompt).trim()
        }
        return finish(pieces.filter { it.isNotEmpty() }.joinToString(" "), language)
    }

    /**
     * One window (at most [SilenceSplitter.MAX_SAMPLES]) with segment times, for stitching
     * longer recordings back together. [previous] is the text before this audio (tokens); its
     * end is fed to Whisper after the vocabulary as context (tinyasr has no use for it).
     */
    suspend fun transcribeTimed(data: ShortArray, language: String, previous: IntArray?): NpuEngine.Timed {
        val timed = if (tiny(language)) {
            TinyWords.timed(TinyEngine.transcribe(context, toFloat(data), language, terms), data.size / 16000.0)
        } else {
            val vocabulary = prompt?.takeLast(VOCABULARY_WITH_CONTEXT) ?: emptyList()
            val before = previous?.takeLast(CONTEXT_TOKENS) ?: emptyList()
            val combined = (vocabulary + before).toIntArray().takeIf { it.isNotEmpty() }
            NpuEngine.transcribeTimed(context, toFloat(data), language, combined)
        }
        return timed.copy(segments = timed.segments.map {
            it.copy(text = finish(it.text, language))
        }.filter { it.text.isNotBlank() })
    }

    fun encode(text: String): IntArray = WhisperTokenizer.encode(context, text)

    /**
     * Unfinished text for live display: the same model on the audio recorded so far. Null
     * when the model is busy (final transcriptions take priority) or the audio no longer fits
     * one window.
     */
    suspend fun transcribePartial(data: ShortArray, language: String): String? {
        if (data.size > SilenceSplitter.MAX_SAMPLES) return null
        val text = if (tiny(language)) {
            TinyEngine.tryTranscribe(context, toFloat(data), language, terms)?.let(TinyWords::text)
        } else {
            NpuEngine.tryTranscribe(context, toFloat(data), language, prompt)
        }
        return text?.let { finish(it.trim(), language) }
    }

    fun preload(language: String) = if (tiny(language)) TinyEngine.preload(context, language) else NpuEngine.preload(context)

    private fun tiny(language: String) = SpeechEngine.forLanguage(context, language) == SpeechEngine.TINY

    private fun finish(text: String, language: String) = SpokenCommands.apply(replacements.apply(text), language)

    private fun toFloat(data: ShortArray) = FloatArray(data.size) { (data[it] / 32767.0f).coerceIn(-1f..1f) }

    private companion object {
        /**
         * The native side keeps the last 64 prompt tokens, and every prompt token is one less for
         * the transcript (200 in all). Vocabulary and context share a smaller budget.
         */
        const val VOCABULARY_WITH_CONTEXT = 32
        const val CONTEXT_TOKENS = 24
    }
}
