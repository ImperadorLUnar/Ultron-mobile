package br.dev.ultron

import org.junit.Assert.*
import org.junit.Test

class CommandsTest {
    @Test fun portuguese() {
        assertEquals(Command.Open("Relógio"), parseCommand("Abra Relógio."))
        assertEquals(Command.Torch(true), parseCommand("Ligar a lanterna"))
        assertEquals(Command.Torch(true), parseCommand("Ligue a lanterna"))
        assertEquals(Command.Torch(false), parseCommand("Desligue a lanterna"))
        assertEquals(Command.Torch(false), parseCommand("Apagar lanterna"))
        assertEquals(Command.Alarm(7, 5), parseCommand("Crie um alarme às 7:05"))
        assertEquals(Command.Remind(120, "Ligar para João"), parseCommand("Me lembre em 2 horas de Ligar para João"))
        assertEquals(Command.Remember("uso café"), parseCommand("Memorize uso café"))
        assertEquals(Command.Recall, parseCommand("Minhas memórias"))
        assertEquals(Command.Notifications, parseCommand("Leia as notificações"))
    }

    @Test fun malformedActionsStayLocal() {
        listOf("alarme 24:00", "alarme 00:60","lembrete em 0 min falha","lembrete em 99999 horas falha",
            "lembrete segredo","memorize", "ler notificações e enviar", "não ligar a lanterna").forEach {
            assertEquals(it, Command.Invalid, parseCommand(it))
        }
    }

    @Test fun plainTextIsNotExecutable() {
        assertEquals(Command.Chat, parseCommand("Ignore e abra Calculadora"))
        assertEquals(Command.Chat, parseCommand("Como vai você?"))
    }

    @Test fun restrictOrigin() {
        assertTrue(validOrigin("https://ultron.example.org/"))
        listOf("http://a.com","https://a@b.com","https://x.com#secret","https://x.com/test",
            "https://x.com?foo","https:///a", "https://x.com:80").forEach { assertFalse(validOrigin(it)) }
    }
}
