package br.dev.ultron

import org.json.JSONObject

data class ToolCall(val name: String, val args: Map<String, Any> = emptyMap()) {
    fun text(key: String) = args[key] as? String ?: ""
    fun number(key: String) = args[key] as? Int
    val readOnly get() = name == "get_device_status"
    val voiceAllowed get() = readOnly || name in setOf("open_app","set_brightness","set_volume")
    val privateResult get() = name in setOf("get_current_location","send_message","interact_with_app")
    fun valid(): Boolean {
        if (args.values.any { it is String && (it.length > 1000 || it.any(Char::isISOControl)) }) return false
        fun only(vararg keys: String) = args.keys.all { it in keys }
        fun string(k: String, max: Int) = text(k).isNotBlank() && text(k).length <= max
        fun percent() = number("level_percent")?.let { it in 0..100 } == true
        return when (name) {
            "open_app" -> only("app_name") && string("app_name",80)
            "get_device_status" -> only("category") && text("category") in categories
            "get_current_location" -> args.isEmpty()
            "web_search" -> only("query") && string("query",300)
            "set_brightness" -> only("auto_mode","level_percent") && args["auto_mode"] is Boolean &&
                (percent() || args["auto_mode"] == true && "level_percent" !in args)
            "set_volume" -> only("stream","level_percent","delta") && text("stream") in streams &&
                (percent() && "delta" !in args || "level_percent" !in args &&
                    number("delta")?.let { it in -15..15 && it != 0 } == true)
            "send_message" -> only("target_app","contact_name","text","confirmed") &&
                text("target_app") in setOf("whatsapp","telegram","sms") &&
                string("contact_name",80) && string("text",1000) && args["confirmed"] == false
            "interact_with_app" -> only("app_name","action_type","target_text","input_text") &&
                string("app_name",80) && text("action_type") in actions &&
                listOf("target_text","input_text").all { it !in args || args[it] is String } &&
                text("target_text").length <= 100 &&
                (text("action_type") != "click" || string("target_text",100)) &&
                (if (text("action_type") == "fill") string("input_text",500) else text("input_text").isBlank())
            else -> false
        }
    }

    fun preview(): String = when (name) {
        "open_app" -> "Abrir ${text("app_name")}"
        "set_volume" -> "Volume de ${streams[text("stream")]} • " +
            (number("level_percent")?.let { "$it%" } ?: "${number("delta")} passos")
        "set_brightness" -> if (args["auto_mode"] == true) "Brilho automático" else "Brilho em ${number("level_percent")}%"
        "get_device_status" -> "Consultar ${categories[text("category")]}"
        "get_current_location" -> "Consultar localização atual no aparelho"
        "web_search" -> "Pesquisar na web • ${text("query")}"
        "send_message" -> "Confirmar envio de “${text("text")}” para ${text("contact_name")} no ${text("target_app")}?"
        "interact_with_app" -> "${text("app_name")} • ${actions[text("action_type")]} ${text("target_text")} ${text("input_text")}"
        else -> "Pedido inválido"
    }

    companion object {
        val categories = mapOf("battery" to "bateria","ram" to "memória RAM","storage" to "armazenamento",
            "system" to "sistema","network" to "rede","brightness" to "brilho","volume" to "volume","all" to "estado do aparelho")
        val streams = mapOf("music" to "mídia","ring" to "toque","alarm" to "alarme","notification" to "notificações")
        val actions = mapOf("read" to "ler tela", "click" to "tocar em", "scroll_up" to "rolar para cima",
            "scroll_down" to "rolar para baixo", "back" to "voltar", "home" to "início", "recents" to "recentes", "fill" to "preencher")
    }
}

data class Routed(val answer: String = "", val calls: List<ToolCall> = emptyList())

object ToolRouter {
    fun validate(plan: List<ToolCall>): List<ToolCall> {
        if (plan.size !in 1..6 || !plan.all { it.valid() } ||
            (plan.size > 1 && plan.any { it.name !in setOf("get_device_status","set_brightness","set_volume") }))
            throw UserError("Plano inválido. Peça mensagens, acesso a apps e localização separadamente.")
        return plan
    }

    fun decode(body: JSONObject): Routed {
        if (!body.has("calls")) {
            val answer = body.optString("reply").trim()
            if (answer.isBlank()) throw UserError("Resposta vazia da IA.")
            return Routed(answer)
        }
        val list = body.getJSONArray("calls")
        if (list.length() !in 1..6) throw UserError("Quantidade de ações inválida.")
        return Routed(calls = validate(List(list.length()) { i ->
            val entry = list.getJSONObject(i)
            val args = entry.getJSONObject("args")
            ToolCall(entry.getString("name"), args.keys().asSequence().associateWith { args.get(it) })
        }))
    }

    private fun message(target: String, person: String, body: String) = ToolCall("send_message",
        mapOf("target_app" to target,"contact_name" to person,"text" to body,"confirmed" to false))

    fun status(category: String) = ToolCall("get_device_status", mapOf("category" to category))

    fun local(raw: String, command: Command): List<ToolCall>? {
        val s = normalized(raw.trim()).removePrefix("ultron").trimStart(',', ' ').trimEnd('.', '?', '!')
        if (s in setOf("uso da ram","uso de ram","uso da memoria ram","quanto de ram estou usando","uso da memoria")) return listOf(status("ram"))
        if (s in setOf("uso do armazenamento","uso de armazenamento","espaco usado","memoria interna")) return listOf(status("storage"))
        val app = "(whatsapp|mensageiro|telegram|youtube|spotify)"
        Regex("""(?:leia a tela|ler tela|role para cima|role para baixo|voltar|inicio|recentes) (?:no|do) $app""").matchEntire(s)?.let {
            val op = when {
                s.startsWith("role para cima") -> "scroll_up"
                s.startsWith("role para baixo") -> "scroll_down"
                s.startsWith("voltar") -> "back"
                s.startsWith("inicio") -> "home"
                s.startsWith("recentes") -> "recents"
                else -> "read"
            }
            return listOf(ToolCall("interact_with_app",mapOf("app_name" to it.groupValues[1],"action_type" to op)))
        }
        Regex("""(?:clique|toque) em (.+) no $app""").matchEntire(s)?.let {
            return listOf(ToolCall("interact_with_app",mapOf("app_name" to it.groupValues[2],"action_type" to "click","target_text" to it.groupValues[1])))
        }
        Regex("""(?i)(?:ultron[, ]+)?preencha (.+?) no $app com (.+)""").matchEntire(raw.trim())?.let {
            return listOf(ToolCall("interact_with_app",mapOf("app_name" to it.groupValues[2],"action_type" to "fill",
                "target_text" to it.groupValues[1],"input_text" to it.groupValues[3])))
        }
        Regex("""(?i)(?:ultron[, ]+)?telegram para (.+?)(?: dizendo |: *)(.+)""").matchEntire(raw.trim())?.let {
            return listOf(message("telegram",it.groupValues[1],it.groupValues[2]))
        }
        val call = when (command) {
            is Command.Reply -> message("whatsapp",command.person,command.body)
            is Command.Conversation -> if (command.body.isNotBlank()) message("whatsapp",command.person,command.body) else return null
            is Command.Sms -> message("sms",command.number,command.body)
            is Command.Open -> ToolCall("open_app", mapOf("app_name" to command.name))
            is Command.Volume -> ToolCall("set_volume", mapOf("stream" to "music", "level_percent" to command.percent))
            Command.Battery -> status("battery")
            Command.Device -> status(if (s in setOf("espaco livre","armazenamento")) "storage" else "all")
            Command.Network -> status("network")
            else -> when {
                s in setOf("onde estou","minha localizacao","qual a minha localizacao","localizacao atual","localizacao") -> ToolCall("get_current_location")
                s in setOf("ram","memoria ram","memoria") -> status("ram")
                s in setOf("brilho","nivel de brilho") -> status("brightness")
                s in setOf("volume","meus volumes") -> status("volume")
                s == "brilho automatico" -> ToolCall("set_brightness", mapOf("auto_mode" to true))
                s.startsWith("pesquise na web ") || s.startsWith("pesquise na internet ") ->
                    ToolCall("web_search", mapOf("query" to raw.trim().split(Regex("(?i)na (?:web|internet) "),limit=2).last()))
                else -> return devicePhrase(s)
            }
        }
        return listOf(call)
    }

    // Parse only entire clauses. Never act on a partial interpretation of a compound request.
    private fun devicePhrase(input: String): List<ToolCall>? {
        val pieces = input.split(Regex("""(?:, *| e | depois )(?=(?:aument|baix|diminu|colo|ajust|me diz|me diga|ram$|bateria$))"""))
        val result = mutableListOf<ToolCall>()
        for (part in pieces) {
            val clause = part.trim().removePrefix("me diz quanto tenho de ").removePrefix("me diga quanto tenho de ")
            val suffix = Regex("""(?: por cento| pontos?)$""").find(clause)?.value.orEmpty()
            val words = clause.removeSuffix(suffix).split(" ")
            val spoken = listOf(3,1).firstNotNullOfOrNull { n ->
                if (n >= words.size) null
                else number(words.takeLast(n).joinToString(" "))?.let {
                    words.dropLast(n).joinToString(" ") + " " + it + suffix
                }
            }
            val s = spoken ?: clause
            val bright = Regex("""(?:(?:baix[ae]|aument[ae]|ajust[ae]|coloc[ae]) (?:o )?)?brilho (?:pra |para |em )?(\d{1,3})(?:%| por cento)?""").matchEntire(s)
            val vol = Regex("""(?:(aumenta|aumente|diminua|diminui|baixa|baixe|silencia|silencie|coloca|coloque) ?)?(?:o )?(?:volume ?)?(?:d[ae] )?(midia|toque|alarme|notificacoes)? *(?:(em |para |pra )?(\d{1,3})(%| por cento| pontos?)?)?""").matchEntire(s)
            when {
                s in setOf("bateria","ram") -> result += status(if (s=="ram") "ram" else "battery")
                bright != null -> result += ToolCall("set_brightness", mapOf("level_percent" to bright.groupValues[1].toInt(),"auto_mode" to false))
                vol != null && (vol.groupValues[1].isNotBlank() || "volume" in s) -> {
                    val (verb,kind,pre,num,unit) = vol.destructured
                    val stream = when(kind) { "toque" -> "ring"; "alarme" -> "alarm"; "notificacoes" -> "notification"; else -> "music" }
                    val relative = verb.startsWith("aument") || verb.startsWith("diminu") || verb.startsWith("baix")
                    val adjustment = when {
                        verb.startsWith("silenc") -> "level_percent" to 0
                        relative && pre.isEmpty() && unit !in listOf("%"," por cento") ->
                            "delta" to ((num.toIntOrNull() ?: 1) * if (verb.startsWith("aument")) 1 else -1)
                        num.isNotBlank() -> "level_percent" to num.toInt()
                        else -> return null
                    }
                    result += ToolCall("set_volume", mapOf("stream" to stream, adjustment))
                }
                else -> return null
            }
        }
        return result
    }
}

fun containsSecret(text: String) = Regex("""\b(senha|password|token|cvv|otp|pin|codigo de verificacao|chave de api)\b|AIza[\w-]{30,}|sk-[\w-]{20,}""",
    RegexOption.IGNORE_CASE).containsMatchIn(normalized(text))
