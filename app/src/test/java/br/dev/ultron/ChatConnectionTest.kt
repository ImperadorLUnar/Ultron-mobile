package br.dev.ultron

import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class ChatConnectionTest {
    @Test
    fun explainsNetworkErrorsWithoutPrintingSensitiveDetails() {
        val failures = listOf(
            UnknownHostException("conteúdo privado") to "DNS",
            SSLHandshakeException("conteúdo privado") to "HTTPS",
            SocketTimeoutException("conteúdo privado") to "tempo",
            ConnectException("conteúdo privado") to "abrir uma conexão",
            SocketException("conteúdo privado") to "SocketException"
        )
        failures.forEach { (failure, expected) ->
            val message = connectionErrorMessage(failure)
            assertTrue(message.contains(expected))
            assertTrue(!message.contains("conteúdo privado"))
        }
    }
}
