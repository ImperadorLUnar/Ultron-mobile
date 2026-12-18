package br.dev.ultron

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException

class UserError(message: String) : Exception(message)

fun requestPayload(settings: Preferences, text: String, history: List<Entry>): ByteArray {
    val context = JSONArray()
    history.filter { it.kind == "user" || it.kind == "assistant" }.take(6).reversed().forEach {
        context.put(JSONObject().put("role", it.kind).put("content", it.body.take(1500)))
    }
    return JSONObject().put("provider", settings.provider).put("personality", settings.personality)
        .put("message", text).put("context", context).toString().toByteArray()
}

fun planOrChat(settings: Preferences, text: String, history: List<Entry>): Routed {
    if (settings.provider != "gemini") return Routed(chat(settings, text, history))
    return requestWorker(settings, "route", requestPayload(settings, text, history)) { conn ->
        ToolRouter.decode(JSONObject(conn.inputStream.bufferedReader().use { it.readText() }))
    }
}

fun chat(settings: Preferences, text: String, history: List<Entry>): String {
    return requestWorker(settings, "chat", requestPayload(settings, text, history)) { conn ->
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val reply = JSONObject(body).optString("reply", "").trim()
        if (reply.isEmpty()) throw UserError("O Worker retornou uma resposta vazia.")
        reply
    }
}

fun fishAudio(settings: Preferences, text: String): ByteArray {
    val data = JSONObject().put("text", text).toString().toByteArray()
    return requestWorker(settings, "speech", data) { conn ->
        if (conn.contentType?.substringBefore(';') != "audio/mpeg") throw UserError("Áudio inválido.")
        val bytes = java.io.ByteArrayOutputStream()
        conn.inputStream.use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (bytes.size() + count > 6000000) throw UserError("Áudio longo demais.")
                bytes.write(buffer, 0, count)
            }
        }
        if (bytes.size() == 0) throw UserError("Sem áudio.")
        bytes.toByteArray()
    }
}

internal fun <T> requestWorker(settings: Preferences, route: String, data: ByteArray, read: (HttpsURLConnection) -> T): T {
    if (!validOrigin(settings.origin) || !settings.token.matches(Regex("[!-~]{32,512}"))) {
        throw UserError("Confira a URL HTTPS e o token do Worker em Ajustes.")
    }
    var connection: HttpsURLConnection? = null
    try {
        val conn = URL(settings.origin.trimEnd('/') + "/v1/$route").openConnection() as HttpsURLConnection
        connection = conn
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 12000
        conn.readTimeout = if (route == "speech") 28000 else 60000
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Authorization", "Bearer " + settings.token)
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setFixedLengthStreamingMode(data.size)
        conn.outputStream.use { it.write(data) }
        when (conn.responseCode) {
            200 -> return read(conn)
            422 -> throw UserError("O Gemini propôs uma ação inválida. Reformule o pedido.")
            424 -> throw UserError("A Fish Audio recusou o acesso à voz.")
            401 -> throw UserError("Token do Worker recusado.")
            429 -> throw UserError("Limite de consultas atingido. Aguarde um minuto.")
            502 -> throw UserError("O Worker recebeu o pedido, mas o provedor de IA não respondeu corretamente (HTTP 502).")
            503 -> throw UserError(if (route == "speech") "Verifique FISH_API_KEY e D1 no Worker." else "Verifique a configuração do D1 e a chave do provedor.")
            else -> throw UserError("Falha na consulta (HTTP " + conn.responseCode + ").")
        }
    } catch (e: IOException) {
        throw UserError(connectionErrorMessage(e))
    } catch (_: JSONException) {
        throw UserError("O servidor respondeu, mas não enviou a resposta no formato do Ultron.")
    } catch (_: SecurityException) {
        throw UserError("O Android bloqueou a conexão do Ultron. Confira o acesso à rede nos ajustes do app.")
    } finally {
        connection?.disconnect()
    }
}

internal fun connectionErrorMessage(error: IOException): String = when (error) {
    is UnknownHostException -> "O Android não conseguiu localizar o Worker (DNS). Confira a URL ou teste outra rede."
    is SSLException -> "Falha no HTTPS ao conectar ao Worker. Confira a data e hora do aparelho e teste outra rede."
    is SocketTimeoutException -> "O tempo de conexão ou resposta do Worker se esgotou. Tente novamente."
    is ConnectException, is NoRouteToHostException -> "O Android não conseguiu abrir uma conexão com o Worker nesta rede."
    else -> "A conexão com o Worker foi interrompida (${error.javaClass.simpleName})."
}
