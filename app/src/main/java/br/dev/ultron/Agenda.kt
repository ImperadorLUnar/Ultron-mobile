package br.dev.ultron

import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

data class CalendarChoice(val id: Long, val name: String, val account: String)
data class Appointment(val title: String, val whenLocal: ZonedDateTime) {
    val start = whenLocal.toInstant().toEpochMilli()
    val end = whenLocal.plusHours(1).toInstant().toEpochMilli()

    fun editor() = Intent(Intent.ACTION_INSERT, Events.CONTENT_URI)
        .putExtra(Events.TITLE, title)
        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)

    fun values(id: Long) = ContentValues().apply {
        put(Events.CALENDAR_ID, id)
        put(Events.TITLE, title)
        put(Events.DTSTART, start)
        put(Events.DTEND, end)
        put(Events.EVENT_TIMEZONE, whenLocal.zone.id)
    }
}

fun Command.Event.appointment(): Appointment {
    val zone = ZoneId.systemDefault()
    if (zone.rules.getValidOffsets(start).size != 1)
        throw UserError("Horário inválido ou ambíguo neste fuso. Escolha outro horário.")
    return Appointment(title, start.atZone(zone))
}

fun Context.canWriteAgenda() = checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
    checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

suspend fun Context.calendars(): List<CalendarChoice> = withContext(Dispatchers.IO) {
    if (!canWriteAgenda()) return@withContext emptyList()
    val list = mutableListOf<CalendarChoice>()
    contentResolver.query(Calendars.CONTENT_URI,
        arrayOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME),
        "${Calendars.VISIBLE} = 1 AND ${Calendars.CALENDAR_ACCESS_LEVEL} >= ?",
        arrayOf(Calendars.CAL_ACCESS_CONTRIBUTOR.toString()), Calendars.CALENDAR_DISPLAY_NAME)?.use { rows ->
        while (rows.moveToNext()) list.add(CalendarChoice(rows.getLong(0), rows.getString(1).orEmpty(), rows.getString(2).orEmpty()))
    }
    list
}

suspend fun Activity.createEvent(event: Appointment, choice: CalendarChoice?): String {
    if (!event.whenLocal.toInstant().isAfter(Instant.now())) throw UserError("Escolha uma data e hora futuras.")
    if (choice == null) {
        if (!tryOpen(event.editor())) throw UserError("Instale um aplicativo de agenda.")
        return "Evento preparado. Toque em salvar na agenda."
    }
    return withContext(Dispatchers.IO) {
        if (choice !in calendars()) throw UserError("Essa agenda não está mais disponível.")
        if (contentResolver.insert(Events.CONTENT_URI, event.values(choice.id)) == null)
            throw UserError("A agenda não salvou o evento.")
        "Evento salvo na agenda."
    }
}
