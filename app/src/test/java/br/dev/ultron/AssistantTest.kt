package br.dev.ultron

import org.junit.Assert.*
import org.junit.Test

class AssistantTest {
    @Test fun directQuestions() {
        assertEquals(Command.Battery, parseCommand("Ultron, como está a bateria?"))
        assertEquals(Command.Time, parseCommand("Que horas são?"))
        assertEquals(Command.ScreenOn, parseCommand("Ligue a tela"))
        assertEquals(Command.Device, parseCommand("Espaço livre"))
        assertEquals(Command.Weather("São Paulo"), parseCommand("Como está o clima em São Paulo?"))
        assertEquals(Command.News("tecnologia"), parseCommand("Pesquise as últimas notícias sobre tecnologia"))
        assertEquals(Command.News(""), parseCommand("Notícias de hoje"))
        assertTrue(Command.Chat.direct("gemini"))
        assertFalse(Command.Chat.direct("nvidia"))
    }

    @Test fun privateCommands() {
        assertEquals(Command.Dial("11987654321"), parseCommand("Ligue para (11) 98765-4321"))
        assertEquals(Command.Sms("116", "Tudo bem?"), parseCommand("Envie mensagem para um um meia dizendo Tudo bem?"))
        assertEquals(Command.Sms("+5511999999999", "Olá!"), parseCommand("SMS para +5511999999999: Olá!"))
        for (s in listOf("Ligue para João", "Ligar *123#", "SMS para Ana: segredo", "Envie mensagem para 9999",
            "Envie mensagem para 123?body=abc: segredo")) assertEquals(s, Command.Invalid, parseCommand(s))
        for (s in listOf("Ligue para 123", "SMS para 999: oi", "Abra o relógio", "Leia notificações", "Me lembre em 2 min de sair"))
            assertFalse(s, parseCommand(s).direct("gemini"))
    }
}
