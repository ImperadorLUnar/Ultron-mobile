package br.dev.ultron

import android.app.RemoteInput
import android.app.SearchManager
import android.content.Intent
import android.provider.CalendarContract
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime

class AppActionsTest {
    private val registry = InstrumentationRegistry.getInstrumentation()

    @Test fun messageAndDirectReplyPayload() {
        val text = "Olá + café? &phone=1234"
        val open = whatsappIntent("5511999999999", text)
        assertEquals("com.whatsapp", open.`package`)
        assertEquals("5511999999999", open.data?.lastPathSegment)
        assertEquals(text, open.data?.getQueryParameter("text"))
        assertNull(open.data?.getQueryParameter("phone"))
        val field = RemoteInput.Builder("response").build()
        val intent = replyData(field, text)
        assertEquals(text, RemoteInput.getResultsFromIntent(intent)?.getCharSequence("response")?.toString())
    }

    @Test fun searchAndPlaybackTargets() {
        val text = "A & B/Ç?x=y"
        assertEquals(text, searchUri(Target.YOUTUBE, text).getQueryParameter("search_query"))
        assertEquals("www.google.com", searchUri(Target.GOOGLE, text).host)
        assertEquals(text, searchUri(Target.SPOTIFY, text).lastPathSegment)
        val request = playRequest(text)
        assertEquals("com.spotify.music", request.`package`)
        assertEquals(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH, request.action)
        assertEquals(text, request.getStringExtra(SearchManager.QUERY))
    }

    @Test fun eventEditorAndCalendarValuesAgree() {
        val event = Command.Event("Café", LocalDateTime.now().plusDays(2).withHour(12)).appointment()
        val intent = event.editor()
        assertEquals(Intent.ACTION_INSERT, intent.action)
        assertEquals(CalendarContract.Events.CONTENT_URI, intent.data)
        val values = event.values(42L)
        assertEquals("Café", values.getAsString(CalendarContract.Events.TITLE))
        assertEquals(42L, values.getAsLong(CalendarContract.Events.CALENDAR_ID).toLong())
        assertEquals(event.start, intent.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, 0))
        assertEquals(event.end, values.getAsLong(CalendarContract.Events.DTEND).toLong())
        assertEquals(3600000L, event.end - event.start)
    }

    @Test fun localContactStorageAndAppMenu() {
        val context = registry.targetContext
        val store = Store.get(context)
        val original = store.contacts()
        try {
            val data = mapOf("Teste" to "5511999999999")
            store.saveContacts(data)
            assertEquals(data, store.contacts())
            val device = UiDevice.getInstance(registry)
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            checkNotNull(device.wait(Until.findObject(By.text("Apps")), 10000)).click()
            checkNotNull(device.wait(Until.findObject(By.text("Mensagem no WhatsApp")), 10000)).click()
            assertTrue(device.wait(Until.hasObject(By.textContains("WhatsApp para Ana")), 5000))
            assertTrue(device.hasObject(By.text("Enviar")))
        } finally { store.saveContacts(original) }
    }
}
