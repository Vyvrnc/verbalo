package cz.vyvrnc.transcribronpu.tiny

import cz.vyvrnc.transcribronpu.npu.NpuEngine
import org.json.JSONArray

/** The words tinyasr returns, and their text. */
object TinyWords {
    /** Times in seconds from the start of the audio; [join]: no space before this word. */
    data class Word(val text: String, val startSec: Double, val endSec: Double, val join: Boolean)

    /** A pause this long starts a new segment even inside a sentence. */
    private const val PAUSE_SEC = 0.6

    /** One JSON array of words per line. */
    fun parse(lines: String): List<Word> = lines.lineSequence().filter { it.isNotBlank() }.flatMap { line ->
        val a = JSONArray(line)
        (0 until a.length()).asSequence().map { i ->
            val w = a.getJSONObject(i)
            Word(w.getString("text"), w.getDouble("start"), w.getDouble("end"), w.optBoolean("join"))
        }
    }.toList()

    fun text(words: List<Word>): String =
        words.joinToString("") { (if (it.join) "" else " ") + it.text }.trim()

    /**
     * Sentences (or parts between pauses) with times. Unlike Whisper, nothing is ever cut short,
     * so the whole [audioSec] counts as closed.
     */
    fun timed(words: List<Word>, audioSec: Double): NpuEngine.Timed {
        val segments = ArrayList<NpuEngine.Segment>()
        val open = ArrayList<Word>()
        fun close() {
            val text = text(open)
            if (text.isNotEmpty()) segments.add(NpuEngine.Segment(open.first().startSec, open.last().endSec, text))
            open.clear()
        }
        for (w in words) {
            val last = open.lastOrNull()
            if (last != null && !w.join && (w.startSec - last.endSec >= PAUSE_SEC || last.text.last() in ".?!…。？！।۔؟។")) close()
            open.add(w)
        }
        close()
        return NpuEngine.Timed(segments, audioSec, cut = false)
    }
}
