package cz.vyvrnc.transcribronpu.file

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Evens out loudness before Whisper, for recordings where one voice is loud and another quiet
 * (a phone in a pocket, a meeting across the table). One gain per window from the peak cannot
 * do that: the loud voice sets the peak and the quiet one stays quiet.
 *
 * Steps: a high-pass against rumble and cloth noise, a gain per 100 ms frame towards a target
 * level (never lowering, at most +20 dB), smoothed over about 3 s, and a soft limiter.
 * Frames below the noise floor do not set a gain of their own: they take it from neighbouring
 * speech, so pauses are not pumped up to speech level.
 *
 * The same algorithm in Python for comparing on the PC: `tools/leveler.py`.
 */
object Leveler {
    private const val RATE = 16_000
    private const val FRAME = RATE / 10
    private const val HIGHPASS_HZ = 100.0
    /** -20 dBFS RMS: speech then peaks around -6 dBFS. */
    private const val TARGET_RMS = 0.1
    private const val MAX_GAIN = 10.0
    /** -50 dBFS RMS: quieter frames are background, not speech. */
    private const val FLOOR_RMS = 0.00316
    /** Frames on each side: the minimum and the mean are taken over about 3 s. */
    private const val SMOOTH = 15
    private const val LIMIT = 0.9

    fun level(pcm: ShortArray): ShortArray {
        if (pcm.isEmpty()) return pcm
        val x = highpass(pcm)
        val frames = (x.size + FRAME - 1) / FRAME
        val gains = DoubleArray(frames) { f ->
            val from = f * FRAME
            val to = min(x.size, from + FRAME)
            var s = 0.0
            for (i in from until to) s += x[i] * x[i]
            val rms = sqrt(s / (to - from))
            if (rms < FLOOR_RMS) Double.NaN else (TARGET_RMS / rms).coerceIn(1.0, MAX_GAIN)
        }
        if (gains.all { it.isNaN() }) return toShorts(x)
        fillGaps(gains)
        val smooth = mean(minimum(gains))
        val out = ShortArray(x.size)
        for (i in x.indices) {
            // Linear between frame centres, so the gain has no steps at frame borders.
            val pos = (i - FRAME / 2).toDouble() / FRAME
            val f = pos.toInt().coerceIn(0, frames - 1)
            val t = (pos - f).coerceIn(0.0, 1.0)
            val g = if (f + 1 < frames) smooth[f] * (1 - t) + smooth[f + 1] * t else smooth[f]
            out[i] = toShort(limit(x[i] * g))
        }
        return out
    }

    /** Second-order Butterworth high-pass, as floats in -1..1. */
    private fun highpass(pcm: ShortArray): DoubleArray {
        val w = 2 * PI * HIGHPASS_HZ / RATE
        val alpha = sin(w) / (2 * sqrt(0.5))
        val c = cos(w)
        val a0 = 1 + alpha
        val b0 = (1 + c) / 2 / a0
        val b1 = -(1 + c) / a0
        val b2 = b0
        val a1 = -2 * c / a0
        val a2 = (1 - alpha) / a0
        var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
        return DoubleArray(pcm.size) { i ->
            val x0 = pcm[i] / 32768.0
            val y0 = b0 * x0 + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x0; y2 = y1; y1 = y0
            y0
        }
    }

    /** Background frames take the gain of the nearest speech frame. */
    private fun fillGaps(g: DoubleArray) {
        var last = Double.NaN
        for (i in g.indices) if (g[i].isNaN()) g[i] = last else last = g[i]
        last = Double.NaN
        for (i in g.indices.reversed()) if (g[i].isNaN()) g[i] = last else last = g[i]
        for (i in g.indices) {
            if (g[i].isNaN()) g[i] = 1.0
        }
    }

    /** The lowest gain around each frame: speech starting loud is not raised before it starts. */
    private fun minimum(g: DoubleArray) = DoubleArray(g.size) { i ->
        var m = g[i]
        for (k in max(0, i - SMOOTH)..min(g.size - 1, i + SMOOTH)) m = min(m, g[k])
        m
    }

    private fun mean(g: DoubleArray) = DoubleArray(g.size) { i ->
        val from = max(0, i - SMOOTH)
        val to = min(g.size - 1, i + SMOOTH)
        var s = 0.0
        for (k in from..to) s += g[k]
        s / (to - from + 1)
    }

    /** Untouched below [LIMIT], above it bent smoothly towards 1.0. */
    private fun limit(v: Double): Double {
        val a = abs(v)
        if (a <= LIMIT) return v
        return sign(v) * (LIMIT + (1 - LIMIT) * tanh((a - LIMIT) / (1 - LIMIT)))
    }

    private fun toShort(v: Double): Short = (v * 32767).toInt().coerceIn(-32768, 32767).toShort()

    private fun toShorts(x: DoubleArray) = ShortArray(x.size) { toShort(x[it]) }
}
