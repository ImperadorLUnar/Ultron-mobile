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

fun chat(settings: Preferences, text: String, history: List<Entry>): String {
    if (!validOrigin(settings.origin) || !settings.token.matches(Regex("[!-~]{32,512}"))) {
        throw UserError("Confira a URL HTTPS e o token do Worker em Ajustes.")
    }
    val context = JSONArray()
    history.filter { it.kind == "user" || it.kind == "assistant" }.take(6).reversed().forEach {
        context.put(JSONObject().put("role", it.kind).put("content", it.body.take(1500)))
    }
    val data = JSONObject().put("provider", settings.provider).put("personality", settings.personality)
        .put("message", text).put("context", context).toString().toByteArray()
    var connection: HttpsURLConnection? = null
    try {
        val conn = URL(settings.origin.trimEnd('/') + "/v1/chat").openConnection() as HttpsURLConnection
        connection = conn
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
                val reply = JSONObject(body).optString("reply", "").trim()
                if (reply.isEmpty()) throw UserError("O Worker retornou uma resposta vazia.")
                return reply
            }
            401 -> throw UserError("Token do Worker recusado.")
            429 -> throw UserError("Limite de consultas atingido. Aguarde um minuto.")
            502 -> throw UserError("O Worker recebeu o pedido, mas o provedor de IA não respondeu corretamente (HTTP 502).")
            503 -> throw UserError("Verifique a configuração do D1 e a chave do provedor.")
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
