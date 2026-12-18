package br.dev.ultron

import kotlin.math.*

// Log-mel preprocessing adapted from OpenUltron voice_id.py, Apache-2.0.
// Kotlin port with radix-2 FFT and sparse weights. See assets/Attribution.txt.
object Speaker {
    private val window = DoubleArray(400) { (0.5 - 0.5 * cos(2 * PI * it / 399)).pow(0.85) }
    private val cosine = DoubleArray(256) { cos(-2 * PI * it / 512) }
    private val sine = DoubleArray(256) { sin(-2 * PI * it / 512) }
    private fun mel(hz: Double) = 1127 * ln(1 + hz / 700)
    private val filters = Array(80) { band ->
        (0..255).mapNotNull { bin ->
            val position = (mel(bin * 16000.0 / 512) - mel(20.0)) * 81 / (mel(8000.0) - mel(20.0))
            val weight = 1 - abs(position - band - 1)
            if (weight > 0) bin to weight else null
        }
    }

    private fun spectrum(pcm: ShortArray, offset: Int): DoubleArray {
        val re = DoubleArray(512)
        val im = DoubleArray(512)
        val average = (0 until 400).sumOf { pcm[offset + it].toInt() } / 400.0
        for (i in 0 until 400) {
            val x = pcm[offset+i] - average
            val previous = if (i == 0) x else pcm[offset+i-1] - average
            re[Integer.reverse(i) ushr 23] = (x - 0.97 * previous) * window[i]
        }
        var half = 1
        while (half <= 256) {
            for (base in 0 until 512 step half * 2) {
                for (j in 0 until half) {
                    val k = j * 256 / half
                    val a = base + j
                    val b = a + half
                    val x = re[b] * cosine[k] - im[b] * sine[k]
                    val y = re[b] * sine[k] + im[b] * cosine[k]
                    re[b] = re[a] - x
                    im[b] = im[a] - y
                    re[a] += x
                    im[a] += y
                }
            }
            half *= 2
        }
        return DoubleArray(256) { re[it]*re[it] + im[it]*im[it] }
    }

    fun features(pcm: ShortArray): FloatArray {
        require(pcm.size >= 16000)
        val frames = 1 + (pcm.size - 400) / 160
        val raw = DoubleArray(frames * 80)
        val mean = DoubleArray(80)
        repeat(frames) { frame ->
            val power = spectrum(pcm, frame * 160)
            filters.forEachIndexed { band, weights ->
                val value = ln(max(1.19e-7, weights.sumOf { (bin, weight) -> power[bin] * weight }))
                raw[frame * 80 + band] = value
                mean[band] += value / frames
            }
        }
        return FloatArray(raw.size) { (raw[it] - mean[it % 80]).toFloat() }
    }

    fun unit(vector: FloatArray): FloatArray {
        val length = sqrt(vector.sumOf { it.toDouble() * it }).toFloat()
        require(vector.size == 256 && length.isFinite() && length > 1e-6)
        return FloatArray(256) { vector[it] / length }
    }

    fun matches(owner: FloatArray, sample: FloatArray): Boolean {
        val a = unit(owner)
        val b = unit(sample)
        return a.indices.sumOf { a[it].toDouble() * b[it] } >= 0.40
    }

    fun combine(samples: List<FloatArray>): FloatArray {
        require(samples.size == 3)
        for (i in samples.indices) for (j in 0 until i) {
            if (!matches(samples[i], samples[j])) throw UserError("Vozes inconsistentes. Refaça as três amostras em silêncio.")
        }
        val vectors = samples.map(::unit)
        return unit(FloatArray(256) { i -> vectors.sumOf { it[i].toDouble() }.toFloat() })
    }
}
