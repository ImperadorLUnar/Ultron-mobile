package br.dev.ultron

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class IntegrationTest {
    @Test fun launchAndSearch() {
        assertEquals(Target.WHATSAPP, Target.find("WhattsApp"))
        assertEquals(Target.WHATSAPP, Target.find("mensageiro"))
        assertEquals(Target.SPOTIFY, Target.find("Música"))
        assertEquals(Command.Open("YouTube"), parseCommand("Abra o aplicativo YouTube"))
        assertEquals(Command.Search(Target.YOUTUBE, "jazz"), parseCommand("Abra o YouTube e pesquise jazz"))
        assertEquals(Command.Search(Target.GOOGLE, "mapas"), parseCommand("Pesquise mapas no Google"))
        assertEquals(Command.Play("believer"), parseCommand("Toque Believer no Spotify"))
        assertEquals(Command.Playback(Transport.NEXT), parseCommand("Próxima música"))
        assertEquals(Command.News("esportes"), parseCommand("Resuma as notícias sobre esportes"))
        assertFalse(Command.News("").direct("gemini"))
    }

    @Test fun recipientsAndPrivacy() {
        assertEquals(Command.Reply("Maria", "Estou bem!"), parseCommand("Responda a Maria no WhatsApp dizendo Estou bem!"))
        assertEquals(Command.Conversation("joao"), parseCommand("Abra a conversa com João no WhatsApp"))
        assertEquals(Command.Conversation("Ana", "Cheguei!"), parseCommand("WhatsApp para Ana: Cheguei!"))
        assertEquals("5511987654321", whatsappNumber("(11) 98765-4321"))
        assertEquals("14155552671", whatsappNumber("+14155552671"))
        assertNull(whatsappNumber("11987654321?text=teste"))
        for (s in listOf("responda Maria", "envie no WhatsApp para alguém", "evento texto secreto", "agende exame",
            "responder a Maria no zap", "responda a Ana dizendo ok", "WhatsApp para Ana: teste")) {
            val c = parseCommand(s)
            assertNotEquals(s, Command.Chat, c)
            assertFalse(s, c.direct("gemini"))
        }
    }

    @Test fun naturalRequests() {
        for (request in listOf("Envie uma mensagem para Ana no WhatsApp dizendo Oi",
                "Abra o WhatsApp e mande uma mensagem para Ana dizendo Oi",
                "Envie uma mensagem pelo WhatsApp para Ana dizendo Oi",
                "Mensageiro para Ana dizendo Oi")) {
            assertEquals(request, Command.Conversation("Ana","Oi"), parseCommand(request))
        }
        assertEquals(Command.Reply("Ana","Obrigada"), parseCommand("Responda a notificação de Ana dizendo Obrigada"))
        assertEquals(Command.Remind(15, "ver agenda"), parseCommand("Lembrete em 15 min ver agenda"))
        assertEquals(Command.Search(Target.YOUTUBE,"piano"), parseCommand("Pesquise vídeos de piano"))
        assertEquals(Command.Play("imagine"), parseCommand("Toque a música Imagine"))
        assertEquals(Command.News(""), parseCommand("Quais são as principais notícias agora?"))
        assertEquals(Command.News("tecnologia"), parseCommand("Resumo das notícias sobre tecnologia"))
    }

    @Test fun schedule() {
        val day = LocalDate.of(2026,12,31)
        assertEquals(Command.Event("Dentista", day.plusDays(1).atTime(14,30)),
            parseIntegration("Crie um evento Dentista amanhã às 14:30", day))
        assertEquals(Command.Event("Café", day.atTime(9,0)), parseIntegration("Evento Café hoje às nove horas", day))
        assertEquals(Command.Alarm(7,30), parseCommand("Crie um alarme para as sete e meia"))
        assertEquals(Command.Alarm(22,15), parseCommand("Alarme às vinte e duas e quinze"))
        for (s in listOf("Evento A 30/02/2027 às 08:00","Evento B amanhã às 25:20","volume 101%"))
            assertEquals(s, Command.Invalid, parseCommand(s))
        assertEquals(Command.Volume(75), parseCommand("Volume 75%"))
    }
}
