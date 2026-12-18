package br.dev.ultron

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PortugueseVoiceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun recognizesPortugueseCommandFromRecordedPcm() = runBlocking {
        val bytes = instrumentation.context.assets.open("lanterna-pt-br.pcm").use { it.readBytes() }
        val pcm = ShortArray(bytes.size / 2)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm)
        val text = transcribe(instrumentation.targetContext, pcm)
        assertEquals(text, Command.Torch(true), parseCommand(text))
    }

    @Test
    fun silenceDoesNotProduceACommand() = runBlocking {
        val result = runCatching { transcribe(instrumentation.targetContext, ShortArray(16_000)) }
        assertTrue(result.exceptionOrNull() is UserError)
    }
}
