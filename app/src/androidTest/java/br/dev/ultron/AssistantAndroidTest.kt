package br.dev.ultron

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

class AssistantAndroidTest {
    private val registry = InstrumentationRegistry.getInstrumentation()

    @Test fun dateAndDevice() = runBlocking {
        val context = registry.targetContext
        assertTrue(context.information(Command.Device).contains("Android"))
        assertTrue(context.information(Command.Time).contains(":"))
    }

    @Test fun recentHeadlinesOnly() {
        val now = ZonedDateTime.now()
        fun item(days: Long, title: String) = "<item><title>$title</title><pubDate>" +
            now.minusDays(days).format(DateTimeFormatter.RFC_1123_DATE_TIME) + "</pubDate></item>"
        val xml = "<rss><channel><title>Canal</title>" + item(2, "Vencida") +
            item(0, "Hoje &amp; agora - Fonte") + "</channel></rss>"
        val result = headlines(xml.byteInputStream())
        assertTrue(result.contains("Hoje & agora - Fonte"))
        assertFalse(result.contains("Vencida"))
    }

    @Test fun permissionsAndVoiceStorage() {
        val context = registry.targetContext
        val store = Store.get(context)
        val previous = store.settings()
        val wake = store.wakeSamples()
        try {
            store.save(previous.copy(fish = true))
            assertTrue(store.settings().fish)
            val samples = List(3) { floatArrayOf(1f,2f,3f) }
            store.saveWake(samples)
            assertArrayEquals(samples.first(), store.wakeSamples().first(), 0f)
            val device = UiDevice.getInstance(registry)
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            checkNotNull(device.wait(Until.findObject(By.text("Permissões")), 10000)).click()
            assertTrue(device.wait(Until.hasObject(By.textContains("Microfone")), 10000))
            assertTrue(device.hasObject(By.textContains("Ler notificações")))
        } finally {
            store.save(previous)
            store.saveWake(wake)
        }
    }

    @Test fun verifiedCommandOpensInstalledAppWithoutDialog() {
        val context = registry.targetContext
        val apps = runBlocking { context.launchables() }
        val settings = apps.first { it.pkg == "com.android.settings" }
        val activity = registry.startActivitySync(Intent(context,MainActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MainActivity
        val device = UiDevice.getInstance(registry)
        try {
            assertTrue(device.wait(Until.hasObject(By.text("Permissões")),10000))
            registry.runOnMainSync {
                activity.config = activity.config.copy(speak=false)
                activity.draft = "Uso da RAM"
                activity.review(verified=true)
            }
            assertTrue(device.wait(Until.hasObject(By.text("RAM em uso")),10000))
            registry.runOnMainSync {
                activity.draft = "Abra o aplicativo " + settings.label
                activity.review(verified=true)
            }
            assertTrue(device.wait(Until.hasObject(By.pkg(settings.pkg).depth(0)),10000))
        } finally {
            device.pressBack()
            registry.runOnMainSync { activity.finish() }
        }
    }
}
