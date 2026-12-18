package br.dev.ultron

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkerConnectionTest {
    @Test
    fun showsTheWorkersHttpResponseInTheChatScreen() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val store = Store.get(context)
        val previous = store.settings()
        val device = UiDevice.getInstance(instrumentation)

        try {
            // The Worker rejects this dummy token before querying any provider.
            store.save(previous.copy(
                origin = "https://ultron-mobile.gmcorporate.workers.dev",
                token = "diagnostic-invalid-token-0123456789",
                provider = "gemini"
            ))
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            ))
            assertTrue(device.wait(Until.hasObject(By.text("GEMINI")), 15_000))
            val field = checkNotNull(device.wait(Until.findObject(By.clazz("android.widget.EditText")), 10_000))
            field.text = "Olá"
            for (label in listOf("Revisar", "Confirmar")) {
                checkNotNull(device.wait(Until.findObject(By.text(label)), 10_000)) { label }.click()
            }
            assertTrue(
                "O app deveria exibir o 401 recebido do Worker",
                device.wait(Until.hasObject(By.text("Token do Worker recusado.")), 45_000)
            )
        } finally {
            store.save(previous)
        }
    }
}
