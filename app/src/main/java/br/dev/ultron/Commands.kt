package br.dev.ultron

import java.net.URI
import java.text.Normalizer

fun normalized(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
    .replace(Regex("\\p{M}+"), "")

sealed class Command(val label: String) {
    data class Open(val name: String) : Command("Abrir aplicativo")
    data class Torch(val on: Boolean) : Command(if (on) "Ligar lanterna" else "Desligar lanterna")
    data class Alarm(val hour: Int, val minute: Int) : Command("Configurar alarme")
    data class Remind(val minutes: Int, val note: String) : Command("Agendar lembrete")
    data class Remember(val note: String) : Command("Guardar memória")
    data object Recall : Command("Ver memórias")
    data object Notifications : Command("Ler notificações")
    data object Invalid : Command("Comando incompleto ou inválido")
    data object Chat : Command("Consultar IA")
}

fun parseCommand(input: String): Command {
    val text = input.trim().trimEnd('.', '!', '?').replace(Regex("\\s+"), " ")
    val key = normalized(text)
    fun match(pattern: String) = Regex(pattern).matchEntire(key)?.groupValues
    fun payload(prefix: String) = text.split(" ").drop(prefix.trim().count { it == ' ' } + 1).joinToString(" ")
    match("(abrir|abra) (.+)")?.let { return Command.Open(payload(it[1])) }
    match("(ligar?|ligue|acender?|acenda|desligar?|desligue|apagar?|apague) (?:a )?lanterna")?.let {
        return Command.Torch(it[1].startsWith("li") || it[1].startsWith("ac"))
    }
    match("(?:(?:criar?|definir|crie) (?:um )?)?alarme (?:as |para )?(\\d{1,2})(?:[:h ](\\d{2}))?(?: horas?)?")?.let {
        val h = it[1].toInt()
        val m = it[2].toIntOrNull() ?: 0
        return if (h < 24 && m < 60) Command.Alarm(h, m) else Command.Invalid
    }
    match("((?:lembrete|me lembre|lembre-me) (?:em |daqui a )?(\\d{1,5}) (minutos?|min|horas?)(?: de)?) (.+)")?.let {
        val minutes = it[2].toInt() * if (it[3].startsWith("h")) 60 else 1
        return if (minutes in 1..43200) Command.Remind(minutes, payload(it[1])) else Command.Invalid
    }
    match("(memorize|memorizar|guarde que) (.+)")?.let { return Command.Remember(payload(it[1])) }
    if (key in setOf("memorias", "minhas memorias", "ver memorias")) return Command.Recall
    if (match("(?:ler |leia )?(?:as |minhas )?notificacoes") != null) return Command.Notifications
    return if (key.isBlank() || Regex("^(abrir|abra|alarme|memorize|memorizar|guarde|lembrete|me lembre|lembre-me)\\b|\\b(lanterna|notificacoes|alarme)\\b")
            .containsMatchIn(key)) Command.Invalid else Command.Chat
}

fun validOrigin(value: String): Boolean = runCatching {
    val uri = URI(value)
    uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.rawUserInfo == null &&
        uri.rawPath in listOf("", "/") && uri.rawQuery == null && uri.rawFragment == null &&
        uri.port in listOf(-1, 443)
}.getOrDefault(false)
