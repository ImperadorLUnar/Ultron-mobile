package br.dev.ultron

import org.junit.Assert.*
import org.junit.Test

class RouterTest {
    private fun local(s: String) = ToolRouter.local(s, parseCommand(s))!!
    @Test fun compound() {
        val commands = ToolRouter.validate(local("Ultron, baixa o brilho pra 25%, aumenta o volume da mídia e me diz quanto tenho de bateria e RAM"))
        assertEquals(listOf("set_brightness","set_volume","get_device_status","get_device_status"),commands.map { it.name })
        assertEquals(25,commands[0].number("level_percent"))
        assertEquals(1,commands[1].number("delta"))
        assertEquals("ram",commands[3].text("category"))
    }
    @Test fun streams() {
        assertEquals(40,local("Coloca mídia em 40%").single().number("level_percent"))
        assertEquals(2,local("aumenta 2 pontos").single().number("delta"))
        assertEquals(0,local("silencia").single().number("level_percent"))
        assertEquals("alarm",local("Volume de alarme em 35%").single().text("stream"))
    }
    @Test fun dictatedNumbers() {
        assertEquals(25,local("Brilho em vinte e cinco por cento").single().number("level_percent"))
        assertEquals(80,local("Volume de toque em oitenta por cento").single().number("level_percent"))
        assertEquals(-2,local("Diminua dois pontos").single().number("delta"))
        assertEquals("storage",local("Espaço livre").single().text("category"))
    }
    @Test fun invalidPlans() {
        val reject = listOf(ToolCall("shell"),ToolCall("get_current_location", mapOf("id" to 7)),
            ToolCall("set_brightness",mapOf("auto_mode" to false,"level_percent" to -1)),
            ToolCall("set_volume",mapOf("stream" to "ring","delta" to 0)),
            ToolCall("send_message",mapOf("contact_name" to "Ana","text" to "oi","target_app" to "whatsapp","confirmed" to true)))
        reject.forEach { assertThrows(UserError::class.java) { ToolRouter.validate(listOf(it)) } }
        assertThrows(UserError::class.java) { ToolRouter.validate(List(7){ ToolRouter.status("battery") }) }
        assertThrows(UserError::class.java) { ToolRouter.validate(listOf(ToolRouter.status("ram"),ToolCall("get_current_location"))) }
    }
    @Test fun restrictedAppsAndFields() {
        assertEquals("com.whatsapp",ScreenPolicy.resolve("zap"))
        assertTrue(ScreenPolicy.allowed("com.whatsapp",emptySet()))
        assertFalse(ScreenPolicy.allowed("com.whatsapp",setOf("com.whatsapp")))
        assertFalse(ScreenPolicy.allowed("org.example.bank",emptySet()))
        assertFalse(ScreenPolicy.safeClick("Confirmar compra"))
        assertFalse(ScreenPolicy.safeClick("Enviar"))
        assertTrue(ScreenPolicy.safeClick("Pesquisar"))
        assertTrue(ScreenPolicy.sensitive("Código de verificação"))
        assertTrue(containsSecret("minha senha é"))
    }
    @Test fun nativeIntentParameters() {
        assertEquals(0,brightnessByte(0))
        assertEquals(64,brightnessByte(25))
        assertEquals(255,brightnessByte(100))
        assertEquals(1,distance("calcladora","Calculadora"))
        assertEquals(0,distance("midia","Mídia"))
        assertEquals("read",local("Leia a tela do YouTube").single().text("action_type"))
        assertEquals("energia solar",local("Pesquise na web energia solar").single().text("query"))
        assertEquals("get_current_location",local("Onde estou?").single().name)
        assertEquals(false,local("WhatsApp para Ana dizendo Oi").single().args["confirmed"])
    }
}
