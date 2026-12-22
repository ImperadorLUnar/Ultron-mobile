package br.dev.ultron

import java.time.LocalDate
import java.time.LocalTime

enum class Target(val title: String, val appId: String, vararg val aliases: String) {
    WHATSAPP("WhatsApp", "com.whatsapp", "zap", "whats", "whattsapp", "mensageiro", "whatsap"),
    YOUTUBE("YouTube", "com.google.android.youtube", "videos"),
    SPOTIFY("Spotify", "com.spotify.music", "musica", "musicas"),
    GOOGLE("Google", "com.google.android.googlequicksearchbox"),
    CLOCK("Relógio", "com.google.android.deskclock", "despertador"),
    CALENDAR("Agenda", "com.google.android.calendar", "calendario");

    companion object {
        fun find(name: String): Target? {
            val key = normalized(name).replace(" ", "")
            return entries.firstOrNull { key == normalized(it.title) || key in it.aliases }
        }
    }
}

enum class Transport { PAUSE, RESUME, NEXT, PREVIOUS }

private val small = "zero um dois tres quatro cinco seis sete oito nove dez onze doze treze quatorze quinze dezesseis dezessete dezoito dezenove vinte".split(' ')

internal fun number(value: String): Int? {
    val key = value.trim()
    if (key.matches(Regex("[0-9]{1,2}"))) return key.toInt()
    val first = key.substringBefore(" e ")
    val unit = when (first) {
        "uma" -> 1
        "duas" -> 2
        "catorze" -> 14
        "trinta" -> 30
        "quarenta" -> 40
        "cinquenta" -> 50
        "sessenta" -> 60
        "setenta" -> 70
        "oitenta" -> 80
        "noventa" -> 90
        "cem" -> 100
        else -> small.indexOf(first).takeIf { it >= 0 } ?: return null
    }
    if (first == key) return unit
    val last = when (val tail = key.substringAfter(" e ")) { "uma" -> 1; "duas" -> 2; else -> small.indexOf(tail) }
    return if (unit in 20..90 && last in 1..9) unit + last else null
}

internal fun clockTime(raw: String): LocalTime? {
    val value = raw.removeSuffix(" minutos").replace(Regex(" horas?(?= e |$)"), "")
    val parts = Regex("""(\d{1,2})[:h ](\d{2})""").matchEntire(value)?.groupValues
    if (parts != null) return runCatching { LocalTime.of(parts[1].toInt(), parts[2].toInt()) }.getOrNull()
    val hourOnly = number(value)
    if (hourOnly != null) return if (hourOnly < 24) LocalTime.of(hourOnly, 0) else null
    for (split in Regex(" e ").findAll(value).toList().asReversed()) {
        val h = number(value.substring(0, split.range.first)) ?: continue
        val tail = value.substring(split.range.last + 1)
        val m = if (tail == "meia") 30 else number(tail) ?: continue
        if (h in 0..23 && m in 0..59) return LocalTime.of(h, m)
    }
    return null
}

internal fun whatsappNumber(raw: String): String? {
    val digits = phoneNumber(raw) ?: return null
    val international = when {
        digits.startsWith("+") -> digits.drop(1)
        digits.length in 10..11 -> "55$digits"
        digits.startsWith("55") && digits.length in 12..13 -> digits
        else -> return null
    }
    return international.takeIf { it.matches(Regex("[1-9][0-9]{7,14}")) }
}

internal fun parseIntegration(raw: String, today: LocalDate = LocalDate.now()): Command? {
    val cleaned = raw.trim().replace(Regex("\\s+"), " ")
    val text = cleaned.trimEnd('.', '!', '?')
    val key = normalized(text)
    fun match(s: String) = Regex(s).matchEntire(key)?.groupValues
    val wa = """(?:whatt?s ?app?|zap|mensageiro)"""
    val reply = """(?:responda|responder|responde)(?: (?:no|pelo) $wa)?(?: a| ao| para)? (?:notificação de |notificacao de )?"""
    val send = """(?:(?:envie|enviar|mande|mandar) (?:uma )?(?:mensagem )?(?:(?:pelo|no) )?|mensagem no )?$wa para """
    val fromApp = """(?:abra|abrir) (?:o )?$wa e (?:envie|mande) (?:uma )?mensagem para """
    val viaApp = """(?:envie|mande|enviar|mandar) (?:uma )?mensagem para (?=.+? (?:pelo|no) $wa(?: *:| dizendo | com o texto ))"""
    val message = Regex("""(?i)^($reply|$send|$fromApp|$viaApp)(.+?)(?: *: *| dizendo | com o texto )(.+)$""").matchEntire(cleaned)
    if (message != null) {
        val (_, prefix, to, body) = message.groupValues
        val person = to.replace(Regex("(?i) (?:no|pelo) $wa$"), "").trim()
        if (person.length !in 1..80 || body.length !in 1..1000) return Command.Invalid
        return if (prefix.startsWith("resp", true)) Command.Reply(person, body)
            else Command.Conversation(person, body)
    }
    match("""(?:abra|abrir|abre) (?:a |o )?(?:conversa (?:com |de ))(.+?) (?:no|pelo) $wa""")?.let {
        return Command.Conversation(it[1])
    }
    match("""(?:(?:abra|abrir|abre) (?:o )?)?$wa (?:com |para |de )(.+)""")?.let {
        return Command.Conversation(it[1])
    }

    if (key == "abrir internet" || key == "abra a internet") return Command.InternetPanel
    val app = "(?:youtube|you tube|google|spotify)"
    val search = "(?:pesquise|pesquisa|pesquisar|busque|buscar|procure)"
    fun searchCommand(target: String, query: String): Command {
        val platform = Target.find(target) ?: return Command.Invalid
        return if (query.length in 1..200) Command.Search(platform, query) else Command.Invalid
    }
    match("""$search (?:por )?(.+) (?:no|pelo) ($app)""")?.let { return searchCommand(it[2], it[1]) }
    match("""(?:(?:abra|abrir) (?:o )?($app) e $search|$search no ($app)) (?:por )?(.+)""")?.let {
        return searchCommand(it[1].ifBlank { it[2] }, it[3])
    }
    match("""$search videos? (?:de |sobre )?(.+)""")?.let { return searchCommand("youtube", it[1]) }
    val transport = when (key) {
        "pausar musica", "pause a musica", "pausar spotify", "pause o spotify" -> Transport.PAUSE
        "continuar musica", "retomar musica", "continuar spotify", "retome a musica" -> Transport.RESUME
        "proxima musica", "pular musica" -> Transport.NEXT
        "musica anterior", "voltar musica" -> Transport.PREVIOUS
        else -> null
    }
    if (transport != null) return Command.Playback(transport)
    match("""(?:(?:abra|abrir) (?:o )?spotify e )?(?:tocar|toque|toca|reproduza) (?:a musica |musica )?(.+?)(?: no spotify)?""")?.let {
        return if (it[1].length in 1..180) Command.Play(it[1]) else Command.Invalid
    }
    match("""(?:(?:por favor|pode|quero que voce) )?(?:abra|abrir|abre|iniciar|inicie) (?:o |a )?(?:app |aplicativo )?(?:o |a )?(.+?)(?: por favor| pra mim| para mim)?""")?.let {
        val start = key.lastIndexOf(it[1])
        if (it[1].length !in 1..80 || start < 0 || start + it[1].length > text.length) return Command.Invalid
        return Command.Open(text.substring(start,start + it[1].length))
    }
    match("""(?:(?:crie|criar|marque|agende|agendar) (?:um )?)?(?:evento|compromisso|reuniao) (.+?) (?:para )?(hoje|amanha|\d{1,2}/\d{1,2}/\d{4}) (?:as |a )?(.+)""")?.let {
        val date = when (it[2]) {
            "hoje" -> today
            "amanha" -> today.plusDays(1)
            else -> {
                val (day, month, year) = it[2].split('/').map(String::toInt)
                runCatching { LocalDate.of(year,month,day) }.getOrNull() ?: return Command.Invalid
            }
        }
        val time = clockTime(it[3]) ?: return Command.Invalid
        if (it[1].length !in 1..160 || date < today || date.year > 2100) return Command.Invalid
        val start = key.indexOf(it[1], key.indexOf(' ') + 1)
        if (start < 0 || start + it[1].length > text.length) return Command.Invalid
        return Command.Event(text.substring(start, start + it[1].length), date.atTime(time))
    }
    match("""(?:(?:cria|crie|criar|defina|definir|coloque) (?:um )?)?(?:alarme|despertador) (?:para )?(?:as )?(.+)""")?.let {
        val time = clockTime(it[1]) ?: return Command.Invalid
        return Command.Alarm(time.hour, time.minute)
    }
    match("""(?:ajuste (?:o )?)?volume (?:de midia )?(?:para |em )?(\d{1,3})(?:%| por cento)?""")?.let {
        val level = it[1].toInt()
        return if (level <= 100) Command.Volume(level) else Command.Invalid
    }
    if (key in setOf("configurar internet","painel de internet","configurar wi-fi")) return Command.InternetPanel
    if (key in setOf("configurar bluetooth","ajustes de bluetooth")) return Command.Bluetooth
    if (key in setOf("minha conexao","status da internet","como esta minha internet","informacoes de rede")) return Command.Network
    match("""(?:resumo (?:das? )?|(?:(?:resuma|me conte|ver|pesquise|pesquisar|leia|me diga|quais sao) )?(?:as )?)(?:ultimas |principais )?noticias(?: de hoje| agora)?(?: (?:sobre|de|do|da) (.+))?""")?.let {
        return if (it[1].length <= 100) Command.News(it[1]) else Command.Invalid
    }
    if (key.startsWith("lembrete ") || key.startsWith("me lembre ") || key.startsWith("memorize ")) return null
    if (Regex("""\b($wa|spotify|youtube|evento|compromisso|agenda|despertador|responda|responder|responde)\b|^(?:agende|agendar|marque|volume|tocar|toque|pesquise|pesquisar)\b""").containsMatchIn(key))
        return Command.Invalid
    return null
}
