package br.dev.ultron

import org.junit.Assert.*
import org.junit.Test

class VoiceActionsTest {
    @Test fun identifySpokenAppOrAsk() {
        val apps = listOf(Launchable("YouTube","com.google.android.youtube"),
            Launchable("Calculadora","calc"),Launchable("Relógio","clock"),Launchable("Relogio","clock2"))
        assertEquals(Command.Open("YouTube"),parseCommand("Ultron, pode abrir o YouTube pra mim?"))
        assertEquals("calc",chooseApp("calcladora",apps,null)?.pkg)
        assertEquals("com.google.android.youtube",chooseApp("iu tubi",apps,null)?.pkg)
        assertNull(chooseApp("relógio",apps,null))
        assertNull(chooseApp("Relógio",apps,"removed"))
        assertEquals("clock2",chooseApp("pulso",apps,"clock2")?.pkg)
    }

    @Test fun voiceScope() {
        for (phrase in listOf("Abra Calculadora","Coloca mídia em 40%","Brilho em 25%","Uso da RAM","uso do armazenamento")) {
            assertTrue(phrase, ToolRouter.local(phrase,parseCommand(phrase))!!.single().voiceAllowed)
        }
        for (phrase in listOf("Responda a Ana dizendo oi","Leia a tela do YouTube","Onde estou?","Pesquise na web energia")) {
            assertFalse(phrase,ToolRouter.local(phrase,parseCommand(phrase))!!.single().voiceAllowed)
        }
        assertEquals(Command.Weather(""),parseCommand("Clima atual"))
        assertEquals(Command.Weather("Recife"),parseCommand("Clima atual em Recife"))
        assertEquals("screen",visualCommand("Ultron, compartilhe a tela"))
        assertNull(visualCommand("Como compartilhar tela?"))
    }

    @Test fun firstSegmentIsShortAndNoAudioTextLoss() {
        val message = "Primeira frase da resposta para o meu assistente pessoal. " + "Uma segunda frase bem mais comprida. ".repeat(67)
        val parts = speechParts(message)
        assertTrue(parts.first().endsWith("pessoal."))
        assertEquals(message.trim(),parts.joinToString(" "))
        assertTrue(parts.all { it.length <= 1000 })
        val continuous = "a".repeat(164)+"🌙"+"z".repeat(1200)
        assertEquals(continuous,speechParts(continuous).joinToString(""))
        assertFalse(speechParts(continuous).first().last().isHighSurrogate())
    }
}
