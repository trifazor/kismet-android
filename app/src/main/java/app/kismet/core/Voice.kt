package app.kismet.core

import kotlin.math.*

/** What the microphone hears in one instant. Compared by identity, so every new moment counts as a change. */
class Voice(
    /** 0 silent to 1 loud. */
    val level: Float = 0f,
    /** 0 dark and round like "oh", 1 bright and wide like "ee" or "s". */
    val bright: Float = 0f,
    /** Strength of each frequency band, low to high, 0 to 1. */
    val bands: FloatArray = FloatArray(BANDS),
    /** The sound wave itself, -1 to 1. */
    val wave: FloatArray = FloatArray(WAVE),
) {
    companion object { const val BANDS = 28; const val WAVE = 96 }
}

/** Turns raw samples into [Voice]. It learns the noise of the room, so silence looks silent. */
class VoiceMeter(private val rate: Int) {
    private val re = FloatArray(SIZE)
    private val im = FloatArray(SIZE)
    private val floors = FloatArray(Voice.BANDS) { 60f }
    private var heard = 0
    private val edges = FloatArray(Voice.BANDS + 1) { (90.0 * (6500.0 / 90).pow(it / Voice.BANDS.toDouble())).toFloat() }

    /** [samples] holds at least [SIZE] values, of which the first [SIZE] are read. */
    fun hear(samples: ShortArray, level: Float): Voice {
        for (i in 0 until SIZE) {
            re[i] = samples[i] * (0.5f - 0.5f * cos(2 * PI.toFloat() * i / (SIZE - 1)))
            im[i] = 0f
        }
        fft()
        heard++
        val hz = rate / SIZE.toFloat()
        val bands = FloatArray(Voice.BANDS)
        var sum = 0f
        var weighted = 0f
        for (b in bands.indices) {
            val from = (edges[b] / hz).roundToInt().coerceIn(1, SIZE / 2 - 1)
            val to = max(from + 1, (edges[b + 1] / hz).roundToInt()).coerceAtMost(SIZE / 2)
            var peak = 0f
            for (i in from until to) peak = max(peak, hypot(re[i], im[i]) / (SIZE / 4))
            val db = 20 * log10(max(peak, 1f))
            // A microphone starts with a moment of dead silence, which says nothing about the room.
            if (heard > WARM_UP) floors[b] = max(6f, if (db < floors[b]) floors[b] + (db - floors[b]) * 0.5f else floors[b] + 0.12f)
            bands[b] = if (heard <= WARM_UP + 6) 0f else ((db - floors[b] - 13) / 30).coerceIn(0f, 1f)
            val middle = ln(sqrt(edges[b] * edges[b + 1]))
            sum += peak; weighted += peak * middle
        }
        val centre = if (sum > 0) exp(weighted / sum) else 0f
        val bright = if (centre <= 0) 0f else (ln(centre / 320) / ln(2200f / 320)).coerceIn(0f, 1f)
        // Zoomed so that a quiet voice still draws a visible line, without lifting plain noise.
        val top = max(900f, (0 until SIZE).maxOf { abs(samples[it].toInt()) }.toFloat())
        val wave = FloatArray(Voice.WAVE) { samples[it * SIZE / Voice.WAVE] / top * level.coerceAtLeast(0.02f) }
        return Voice(level, bright, bands, wave)
    }

    private fun fft() {
        var j = 0
        for (i in 1 until SIZE) {
            var bit = SIZE shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j or bit
            if (i < j) { val t = re[i]; re[i] = re[j]; re[j] = t }
        }
        var len = 2
        while (len <= SIZE) {
            val step = -2 * PI / len
            for (start in 0 until SIZE step len) for (k in 0 until len / 2) {
                val c = cos(step * k).toFloat(); val s = sin(step * k).toFloat()
                val a = start + k; val b = a + len / 2
                val x = re[b] * c - im[b] * s; val y = re[b] * s + im[b] * c
                re[b] = re[a] - x; im[b] = im[a] - y; re[a] += x; im[a] += y
            }
            len *= 2
        }
    }

    companion object { const val SIZE = 512; const val WARM_UP = 6 }
}
