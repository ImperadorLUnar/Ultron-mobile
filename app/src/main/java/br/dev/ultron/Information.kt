package br.dev.ultron

import android.content.Context
import android.app.ActivityManager
import android.os.*
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.net.URL
import java.net.URLEncoder
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

private val brazil = Locale.forLanguageTag("pt-BR")
private fun encode(s: String) = URLEncoder.encode(s, "UTF-8")
private fun <T> get(url: String, parse: (InputStream) -> T): T {
    val connection = URL(url).openConnection() as HttpsURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 5000
        connection.readTimeout = 7000
        if (connection.responseCode != 200) throw UserError("Fonte indisponível (HTTP ${connection.responseCode}).")
        return connection.inputStream.buffered().use(parse)
    } finally { connection.disconnect() }
}

private fun json(url: String) = get(url) { JSONObject(it.reader().readText()) }

private fun weather(city: String): ToolResult {
    val locations = json("https://geocoding-api.open-meteo.com/v1/search?name=${encode(city)}&count=1&language=pt&countryCode=BR")
    val place = locations.optJSONArray("results")?.optJSONObject(0)
        ?: throw UserError("Cidade não encontrada. Diga, por exemplo, clima em Recife.")
    val coords = "latitude=${place.getDouble("latitude")}&longitude=${place.getDouble("longitude")}"
    val now = json("https://api.open-meteo.com/v1/forecast?$coords&current=temperature_2m,weather_code,apparent_temperature&timezone=auto")
        .getJSONObject("current")
    val sky = when (now.getInt("weather_code")) {
        0 -> "Céu limpo"
        1, 2 -> "Poucas nuvens"
        3 -> "Nublado"
        45, 48 -> "Neblina"
        in 51..57 -> "Garoa"
        in 61..67, in 80..82 -> "Chuva"
        in 71..77, 85, 86 -> "Neve"
        in 95..99 -> "Trovoadas"
        else -> "Condições atuais"
    }
    val answer = "${place.getString("name")}, ${place.optString("admin1")}. $sky, ${now.getDouble("temperature_2m")} °C, " +
        "sensação de ${now.getDouble("apparent_temperature")} °C. Open-Meteo, ${now.getString("time").substringAfter('T')} locais."
    return success(answer,JSONObject().put("city",place.getString("name"))
        .put("temp",now.getDouble("temperature_2m")).put("sky",sky))
}

suspend fun Store.weatherReport(command: Command.Weather): String = withContext(Dispatchers.IO) {
    val city = command.city.ifBlank { weatherCity() }
    if (city.isBlank()) throw UserError("Informe a cidade na primeira consulta. Diga clima em Recife, por exemplo.")
    val result = weather(city)
    saveCity(city)
    log("local",dashboardText(result.message,listOf("weather" to result.data)))
    result.message
}

fun headlines(stream: InputStream): String {
    val parser = Xml.newPullParser()
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
    parser.setInput(stream, "UTF-8")
    val titles = linkedSetOf<String>()
    var item = false
    var title = ""
    var date: ZonedDateTime? = null
    val now = ZonedDateTime.now()
    val display = DateTimeFormatter.ofPattern("dd/MM HH:mm", brazil)
    while (titles.size < 3 && parser.next() != XmlPullParser.END_DOCUMENT) {
        if (parser.eventType == XmlPullParser.START_TAG) {
            when (parser.name) {
                "item" -> { item = true; title = ""; date = null }
                "title" -> if (item) title = parser.nextText().trim().take(260)
                "pubDate" -> if (item) {
                    val raw = parser.nextText()
                    date = runCatching { ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME) }.getOrNull()
                }
            }
        } else if (parser.eventType == XmlPullParser.END_TAG && parser.name == "item") {
            val published = date?.withZoneSameInstant(now.zone)
            if (published != null && published.isAfter(now.minusDays(1)) && !published.isAfter(now.plusMinutes(5)) && title.isNotEmpty())
                titles.add("${published.format(display)} • $title")
            item = false
        }
    }
    if (titles.isEmpty()) throw UserError("Sem manchetes nas últimas 24 horas para este pedido.")
    return "Google Notícias\n" + titles.joinToString("\n\n")
}

@Suppress("DEPRECATION")
private fun Context.wakeScreen(): String {
    val power = getSystemService(PowerManager::class.java)
    if (power.isInteractive) return "A tela já está acesa."
    power.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
        "ultron:screen").acquire(4000L)
    return "Solicitei a ativação da tela."
}

suspend fun Context.information(command: Command): String = when (command) {
    Command.ScreenOn -> wakeScreen()
    Command.Battery -> {
        val battery = getSystemService(BatteryManager::class.java)
        val percent = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (percent !in 0..100) throw UserError("Nível de bateria indisponível.")
        "Bateria em $percent%." + if (battery.isCharging) " Carregando." else ""
    }
    Command.Time -> ZonedDateTime.now().format(DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM 'de' yyyy, HH:mm", brazil))
    Command.Device -> {
        val gb = StatFs(filesDir.path).availableBytes / 1e9
        val memory = ActivityManager.MemoryInfo()
        getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
        "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}. " +
            "Espaço livre de %.1f GB. RAM disponível de %.1f GB em %.1f GB.".format(
                brazil, gb, memory.availMem / 1e9, memory.totalMem / 1e9)
    }
    is Command.Weather -> withContext(Dispatchers.IO) { weather(command.city).message }
    is Command.News -> withContext(Dispatchers.IO) {
        val query = encode((command.topic + " when:1d").trim())
        val path = if (command.topic.isBlank()) "rss?" else "rss/search?q=$query&"
        get("https://news.google.com/${path}hl=pt-BR&gl=BR&ceid=BR:pt-419", ::headlines)
    }
    else -> error("Consulta inválida")
}
