package br.dev.ultron

import org.junit.Assert.*
import org.junit.Test

class SpeakerTest {
    private val a = FloatArray(256).apply { this[0] = 2f }
    private val b = FloatArray(256).apply { this[1] = 3f }

    @Test fun verifiesNormalizedVectors() {
        val owner = Speaker.combine(listOf(a, a, a))
        assertTrue(Speaker.matches(owner, a))
        assertFalse(Speaker.matches(owner, b))
    }
    @Test fun rejectsMissingOrInconsistentSamples() {
        assertThrows(UserError::class.java) { Speaker.combine(listOf(a, b, a)) }
        assertThrows(IllegalArgumentException::class.java) { Speaker.unit(FloatArray(256)) }
        assertThrows(IllegalArgumentException::class.java) { Speaker.features(ShortArray(100)) }
    }
    @Test fun kaldiReference() {
        val pcm = ShortArray(16000) { (it * it % 1021 - 510).toShort() }
        val features = Speaker.features(pcm)
        assertEquals(98 * 80, features.size)
        // Independent NumPy reference using a 512-point real FFT.
        val expected = floatArrayOf(-.675984f,-1.880392f,-.573953f,-.385113f,-.738002f,-.538215f,.082001f,.609440f)
        expected.forEachIndexed { i, f -> assertEquals(f, features[i*10], .00001f) }
    }
}
