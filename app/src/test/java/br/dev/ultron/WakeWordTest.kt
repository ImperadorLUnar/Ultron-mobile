package br.dev.ultron

import org.junit.Assert.*
import org.junit.Test
import java.nio.*

class WakeWordTest {
    private fun signature(i: Int): FloatArray {
        val bytes = javaClass.getResourceAsStream("/wake$i.pcm")!!.use { it.readBytes() }
        val pcm = ShortArray(bytes.size/2)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm)
        return checkNotNull(WakeWord.signature(pcm))
    }

    @Test fun isolatedWord() {
        val samples = (0..2).map(::signature)
        assertNull(WakeWord.signature(ShortArray(32000)))
        for (i in listOf(3,4,5,7)) {
            val word = signature(i)
            val costs = samples.map { WakeWord.distance(it, word) }
            println("word $i $costs")
            assertEquals("word $i $costs", i == 3, WakeWord.matches(samples, word))
        }
    }
}
