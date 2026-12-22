package br.dev.ultron

import java.net.URI
import java.text.Normalizer

fun normalized(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
    .replace(Regex("\\p{M}+"), "")

sealed class Command(val label: String) {
    data class Search(val app: Target, val query: String) : Command("Pesquisar em ${app.title}")
    data class Play(val query: String) : Command("Tocar no Spotify")
    data class Playback(val operation: Transport) : Command("Controlar Spotify")
    data class Conversation(val person: String, val body: String = "") : Command("Abrir conversa no WhatsApp")
    data class Reply(val person: String, val body: String) : Command("Responder notificação do WhatsApp")
    data class Event(val title: String, val start: java.time.LocalDateTime) : Command("Criar evento")
    data class Volume(val percent: Int) : Command("Ajustar volume de mídia")
    data object Network : Command("Consultar conexão")
    data object InternetPanel : Command("Abrir controles de internet")
    data object Bluetooth : Command("Abrir Bluetooth")
    data class Dial(val number: String) : Command("Preparar ligação")
    data class Sms(val number: String, val body: String) : Command("Preparar SMS")
    data class Weather(val city: String) : Command("Consultar Open-Meteo")
    data class News(val topic: String) : Command("Consultar Google Notícias")
    data object Battery : Command("Consultar bateria")
    data object Time : Command("Consultar horário")
    data object Device : Command("Consultar aparelho")
    data object ScreenOn : Command("Acender tela")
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

private val digits = mapOf("zero" to 0, "um" to 1, "uma" to 1, "dois" to 2, "duas" to 2,
    "tres" to 3, "quatro" to 4, "cinco" to 5, "seis" to 6, "meia" to 6, "sete" to 7,
    "oito" to 8, "nove" to 9)

internal fun phoneNumber(raw: String): String? {
    val number = normalized(raw).split(' ').joinToString("") { digits[it]?.toString() ?: it }
        .replace(Regex("[() -]"), "")
    return number.takeIf { it.matches(Regex("[+]?[0-9]{3,15}")) }
}

fun Command.direct(provider: String) = when (this) {
    Command.Chat -> provider == "gemini"
    Command.Battery, Command.Time, Command.Device, Command.ScreenOn, is Command.Weather -> true
    else -> false
}

fun parseCommand(input: String): Command {
    val raw = input.trim().replace(Regex("(?i)^ultron[, ]+"), "")
    val text = raw.trimEnd('.', '!', '?').replace(Regex("\\s+"), " ")
    val key = normalized(text)
    fun match(pattern: String) = Regex(pattern).matchEntire(key)?.groupValues
    fun payload(prefix: String) = text.split(" ").drop(prefix.trim().count { it == ' ' } + 1).joinToString(" ")
    parseIntegration(raw)?.let { return it }
    match("(ligar?|ligue|acender?|acenda|desligar?|desligue|apagar?|apague) (?:a )?lanterna")?.let {
        return Command.Torch(it[1].startsWith("li") || it[1].startsWith("ac"))
    }
    if (match("(?:ligar?|ligue|acenda|acender|ative|ativar) (?:a |o |meu )?(?:tela|celular)") != null) return Command.ScreenOn
    if (match("(?:(?:que|quais|qual|me diga|ver) )?(?:o |as |sao |a )?(?:horas?|horario|data)(?: sao| e agora| agora| de hoje)?") != null) return Command.Time
    if (match("(?:(?:quanto|quanta|qual|como|ver|verifique|checar) )?(?:esta |tem |resta |e |de ){0,3}(?:o nivel d[ae] |a |minha )?(?:carga|bateria)(?: do (?:meu )?celular| restante| eu tenho| tenho)?") != null) return Command.Battery
    if (key in setOf("meu celular", "informacoes do celular", "dados do aparelho", "armazenamento", "espaco livre")) return Command.Device
    match("(?:ligar?|ligue|telefone|disque|discar)(?: para| pro)? (.+)")?.let {
        return phoneNumber(it[1])?.let(Command::Dial) ?: Command.Invalid
    }
    val sms = Regex("""(?i)^(?:(?:envie|enviar|mande|mandar) (?:uma |um )?)?(?:sms|mensagem) para (.+?)(?: *: *| dizendo | com o texto )(.+)$""").matchEntire(raw)
    if (sms != null) {
        val number = phoneNumber(sms.groupValues[1]) ?: return Command.Invalid
        val body = sms.groupValues[2].trim()
        return if (body.length in 1..1000) Command.Sms(number, body) else Command.Invalid
    }
    if (Regex("^(?:ligar?|ligue|telefone|disque|discar|envie|enviar|mande|mandar|mensagem|sms)\\b").containsMatchIn(key)) return Command.Invalid
    if (Regex("\\b(sms|mensagem|mensagens|ligacao|discar)\\b").containsMatchIn(key) &&
        Regex("\\b(envia|envie|enviar|mande|manda|mandar|faca|fazer|discar|para)\\b").containsMatchIn(key))
        return Command.Invalid
    match("((?:(?:como esta|qual e|qual|ver|consulte) (?:o )?)?(?:clima|tempo|temperatura|previsao do tempo)(?: agora| atual)? (?:em|de)) (.+)")?.let {
        val city = payload(it[1])
        return if (city.length in 2..80 && city.matches(Regex("[\\p{L} '-]+"))) Command.Weather(city) else Command.Invalid
    }
    if (key in setOf("clima atual","como esta o clima","clima agora","tempo agora","temperatura atual"))
        return Command.Weather("")
    if (key in setOf("clima","tempo","temperatura","previsao do tempo")) return Command.Invalid
    match("((?:lembrete|me lembre|lembre-me) (?:em |daqui a )?(\\d{1,5}) (minutos?|min|horas?)(?: de)?) (.+)")?.let {
        val minutes = it[2].toInt() * if (it[3].startsWith("h")) 60 else 1
        return if (minutes in 1..43200) Command.Remind(minutes, payload(it[1])) else Command.Invalid
    }
    match("(memorize|memorizar|guarde que) (.+)")?.let { return Command.Remember(payload(it[1])) }
    if (key in setOf("memorias", "minhas memorias", "ver memorias")) return Command.Recall
    if (match("(?:ler |leia )?(?:as )?(?:minhas )?notificacoes") != null) return Command.Notifications
    return if (key.isBlank() || Regex("^(abrir|abra|alarme|memorize|memorizar|guarde|lembrete|me lembre|lembre-me)\\b|\\b(lanterna|notificacoes|alarme)\\b")
            .containsMatchIn(key)) Command.Invalid else Command.Chat
}

fun validOrigin(value: String): Boolean = runCatching {
    val uri = URI(value)
    uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.rawUserInfo == null &&
        uri.rawPath in listOf("", "/") && uri.rawQuery == null && uri.rawFragment == null &&
        uri.port in listOf(-1, 443)
}.getOrDefault(false)

fun visualCommand(text: String): String? = when (normalized(text.trim()).removePrefix("ultron").trimStart(' ', ',').trimEnd('.', '?')) {
    "ver pela camera","olhe pela camera","o que voce esta vendo","camera do ultron","analisar imagem" -> "camera"
    "compartilhar tela","compartilhe a tela","compartilhar a tela","veja minha tela" -> "screen"
    else -> null
}
