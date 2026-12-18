package br.dev.ultron

import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

class UserError(message: String) : Exception(message)

fun chat(settings: Preferences, text: String, history: List<Entry>): String {
    require(validOrigin(settings.origin) && settings.token.length in 32..512)
    val context = JSONArray()
    history.filter { it.kind == "user" || it.kind == "assistant" }.take(6).reversed().forEach {
        context.put(JSONObject().put("role", it.kind).put("content", it.body.take(1500)))
    }
    val data = JSONObject().put("provider", settings.provider).put("personality", settings.personality)
        .put("message", text).put("context", context).toString().toByteArray()
    val conn = URL(settings.origin.trimEnd('/') + "/v1/chat").openConnection() as HttpsURLConnection
    try {
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 12000
        conn.readTimeout = 60000
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Authorization", "Bearer " + settings.token)
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setFixedLengthStreamingMode(data.size)
        conn.outputStream.use { it.write(data) }
        when (conn.responseCode) {
            200 -> {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                return JSONObject(body).getString("reply").also { require(it.isNotBlank()) }
            }
            401 -> throw UserError("Token do Worker recusado.")
            429 -> throw UserError("Limite de consultas atingido. Aguarde um minuto.")
            503 -> throw UserError("Verifique a configuração do D1 e a chave do provedor.")
            else -> throw UserError("Falha na consulta (HTTP " + conn.responseCode + ").")
        }
    } finally { conn.disconnect() }
}
