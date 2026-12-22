package br.dev.ultron

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ToolsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val executor = DeviceActionExecutor(context) { error("A rede não deve ser usada") }

    @Test fun realDeviceData() = runBlocking {
        val reply = executor.execute(ToolRouter.status("ram")).json()
        assertEquals("ok",reply.getString("status"))
        assertTrue(reply.getJSONObject("data").getLong("total_bytes") > 0L)
        assertTrue(reply.isNull("error"))
        assertTrue(reply.getString("message_ptbr").contains("RAM"))
        val hardware = executor.execute(ToolRouter.status("system"))
        assertEquals(android.os.Build.VERSION.SDK_INT,hardware.data.getInt("api"))
    }

    @Test fun permissionCannotComeFromModel() = runBlocking {
        val proposal = """{"calls":[{"name":"send_message","args":{"target_app":"whatsapp","contact_name":"Ana","text":"Oi","confirmed":false}}]}"""
        val call = ToolRouter.decode(JSONObject(proposal)).calls.single()
        assertEquals("confirmation_required",executor.execute(call).status)
        assertEquals("confirmation_required",executor.execute(call,Approval(ToolRouter.status("ram"))).status)
        assertEquals("confirmation_required",executor.execute(call,Approval(call,created=-100000)).status)
        assertTrue(runCatching { ToolRouter.decode(JSONObject(proposal.replace("false","true"))) }.isFailure)
    }

    @Test fun brightnessNeedsAccess() {
        if (!android.provider.Settings.System.canWrite(context)) {
            val result = DeviceControls(context).brightness(ToolCall("set_brightness",
                mapOf("auto_mode" to false,"level_percent" to 40)))
            assertEquals("WRITE_SETTINGS",result.error)
        }
    }

    @Test fun voiceGrantDoesNotSendMessages() = runBlocking {
        val msg = ToolRouter.local("WhatsApp para Ana dizendo Oi",Command.Conversation("Ana","Oi"))!!.single()
        assertEquals("DENIED",executor.execute(msg,Approval(msg,byVoice=true)).error)
    }

    @Test fun dashboardKeepsRealReadingsAndLegacyText() = runBlocking {
        val reading = executor.execute(ToolRouter.status("storage"))
        val body = dashboardText(reading.message,listOf("storage" to reading.data))
        assertEquals(reading.data.getLong("total_bytes"),JSONObject(body.substringAfter("/")).getJSONArray("tiles")
            .getJSONObject(0).getJSONObject("data").getLong("total_bytes"))
        assertEquals("Mensagem",dashboardText("Mensagem", emptyList()))
        assertTrue(context.launchables().isNotEmpty())
    }
}
