package br.dev.ultron

import kotlin.math.*

// Compare a short isolated word to personal examples using log-mel cepstra and DTW.
object WakeWord {
    private const val bands = 16
    private val cosines = Array(bands) { k -> DoubleArray(80) { cos(PI * (it + .5) * (k + 1) / 80) } }

    fun signature(pcm: ShortArray): FloatArray? {
        val voiced = (0 until pcm.size - 320 step 320).filter { start ->
            (start until start + 320).sumOf { pcm[it].toDouble() * pcm[it] } > 320 * 230.0 * 230
        }
        if (voiced.size < 8) return null
        val size = voiced.last() - voiced.first() + 320
        if (size !in 3200..24000) return null
        val clip = pcm.copyOfRange(voiced.first(), voiced.last() + 320)
        val features = try { Speaker.features(clip) } finally { clip.fill(0) }
        val frames = features.size / 80
        val cepstra = FloatArray(frames * bands) { i ->
            val weights = cosines[i % bands]
            val pos = i / bands * 80
            weights.indices.sumOf { features[pos + it] * weights[it] }.toFloat()
        }
        val norm = sqrt(cepstra.sumOf { it.toDouble() * it } / frames).toFloat()
        if (norm < 1e-4f) return null
        return FloatArray(cepstra.size) { cepstra[it] / norm }
    }

    internal fun distance(a: FloatArray, b: FloatArray): Float {
        val m = a.size / bands
        val n = b.size / bands
        if (max(m,n) > 1.8 * min(m,n)) return Float.POSITIVE_INFINITY
        var prev = FloatArray(n+1) { Float.POSITIVE_INFINITY }.apply { this[0] = 0f }
        for (i in 1..m) {
            val row = FloatArray(n+1) { Float.POSITIVE_INFINITY }
            for (j in 1..n) {
                if (abs(i.toFloat()/m - j.toFloat()/n) > .25f) continue
                var d = 0f
                for (k in 0 until bands) {
                    val diff = a[(i-1)*bands+k] - b[(j-1)*bands+k]
                    d += diff*diff
                }
                row[j] = d + minOf(prev[j-1], prev[j], row[j-1])
            }
            prev = row
        }
        return prev[n] / max(m,n)
    }

    fun matches(samples: List<FloatArray>, candidate: FloatArray) =
        samples.size == 3 && samples.count { distance(it, candidate) < .75f } >= 2
}
