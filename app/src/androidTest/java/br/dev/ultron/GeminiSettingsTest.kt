package br.dev.ultron

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiSettingsTest {
    @Test
    fun selectsGeminiAndSavesTheProvider() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val store = Store.get(context)
        val previous = store.settings()
        val device = UiDevice.getInstance(instrumentation)
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        ))

        try {
            fun tap(label: String) {
                val button = checkNotNull(device.wait(Until.findObject(By.text(label)), 10_000)) {
                    "Controle ausente: $label"
                }
                button.click()
            }

            tap("Ajustes")
            tap("Gemini")
            assertTrue(device.wait(Until.hasObject(By.textContains("GEMINI_API_KEY")), 5_000))
            tap("Salvar ajustes")
            tap("Confirmar")
            assertTrue(device.wait(Until.hasObject(By.text("Memórias")), 10_000))
            assertEquals(previous.copy(provider = "gemini"), store.settings())
        } finally {
            store.save(previous)
        }
    }
}
