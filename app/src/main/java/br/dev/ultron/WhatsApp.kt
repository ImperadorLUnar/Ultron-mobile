package br.dev.ultron

import android.app.Activity
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.service.notification.StatusBarNotification

fun whatsappIntent(number: String, body: String): Intent {
    require(number.matches(Regex("[1-9][0-9]{7,14}")))
    val url = Uri.parse("https://wa.me").buildUpon().appendPath(number)
    if (body.isNotBlank()) url.appendQueryParameter("text", body)
    return Intent(Intent.ACTION_VIEW, url.build()).setPackage(Target.WHATSAPP.appId)
}

data class ReplyTarget(
    val key: String, val posted: Long, val title: String, val preview: String,
    val pending: PendingIntent, val field: RemoteInput
)

fun eligibleReply(notification: Notification, source: String): Pair<PendingIntent, RemoteInput>? {
    if (source != Target.WHATSAPP.appId || notification.visibility == Notification.VISIBILITY_SECRET ||
        notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
    return notification.actions.orEmpty().mapNotNull { action ->
        val intent = action.actionIntent ?: return@mapNotNull null
        if (intent.creatorPackage != source || intent.isImmutable || intent.creatorUserHandle != Process.myUserHandle())
            return@mapNotNull null
        if (action.semanticAction != Notification.Action.SEMANTIC_ACTION_REPLY &&
            action.semanticAction != Notification.Action.SEMANTIC_ACTION_NONE) return@mapNotNull null
        val field = action.remoteInputs?.singleOrNull { it.allowFreeFormInput } ?: return@mapNotNull null
        intent to field
    }.singleOrNull()
}

private fun target(item: StatusBarNotification): ReplyTarget? {
    if (System.currentTimeMillis() - item.postTime !in 0..900_000L || item.user != Process.myUserHandle()) return null
    val n = item.notification
    val (pending, field) = eligibleReply(n, item.packageName) ?: return null
    val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val preview = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty().take(240)
    return ReplyTarget(item.key, item.postTime, title, preview, pending, field)
}

fun Activity.findReply(person: String): ReplyTarget {
    val matches = UltronNotificationListenerService.active(this).mapNotNull(::target)
        .filter { normalized(it.title) == normalized(person) }
    return matches.singleOrNull() ?: throw UserError(if (matches.isEmpty())
        "Sem notificação respondível. Use o título exato da notificação ou abra a conversa pelo WhatsApp."
        else "Há notificações com o mesmo nome. Abra o WhatsApp para escolher a conversa.")
}

fun replyData(field: RemoteInput, text: String): Intent {
    require(text.isNotBlank() && text.length <= 1000)
    val results = Bundle().apply { putCharSequence(field.resultKey, text) }
    return Intent().also { RemoteInput.addResultsToIntent(arrayOf(field), it, results) }
}

fun Activity.replyToNotification(selected: ReplyTarget, text: String): String {
    val live = findReply(selected.title)
    if (live.key != selected.key || live.posted != selected.posted || live.pending != selected.pending ||
        live.field.resultKey != selected.field.resultKey || live.preview != selected.preview || live.title != selected.title)
        throw UserError("A notificação mudou. Confira a conversa e tente novamente.")
    try {
        live.pending.send(this, 0, replyData(live.field, text))
    } catch (_: PendingIntent.CanceledException) {
        throw UserError("Essa notificação expirou. Abra a conversa no WhatsApp.")
    }
    return "Resposta encaminhada ao WhatsApp. Confira a entrega no aplicativo."
}

fun Activity.openConversation(number: String, body: String): String {
    val request = whatsappIntent(number, body)
    val direct = Uri.parse("whatsapp://send").buildUpon().appendQueryParameter("phone", number)
    if (body.isNotBlank()) direct.appendQueryParameter("text", body)
    if (!tryOpen(request) && !tryOpen(Intent(Intent.ACTION_VIEW, direct.build()).setPackage(Target.WHATSAPP.appId)))
        throw UserError("O WhatsApp não aceitou o link. Verifique a instalação do WhatsApp.")
    return if (body.isBlank()) "Abertura solicitada ao WhatsApp." else "Revise a mensagem e toque em enviar no WhatsApp."
}
