package br.dev.ultron

import android.app.Activity
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings

fun Activity.tryOpen(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

fun Activity.openNamedApp(name: String): String {
    Target.find(name)?.let { app ->
        val launch = packageManager.getLaunchIntentForPackage(app.appId)
        if (launch != null && tryOpen(launch)) return "Abertura solicitada."
    }
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val choices = packageManager.queryIntentActivities(launcher, android.content.pm.PackageManager.ResolveInfoFlags.of(0))
        .filter { normalized(it.loadLabel(packageManager).toString()) == normalized(name) }
    val info = choices.singleOrNull()?.activityInfo ?: throw UserError(
        if (choices.isEmpty()) "Aplicativo não encontrado. Confira o nome no iniciador." else "Mais de um app tem esse nome.")
    if (!tryOpen(launcher.setClassName(info.packageName, info.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)))
        throw UserError("O Android bloqueou a abertura do app.")
    return "Abertura solicitada."
}

fun searchUri(target: Target, query: String): Uri = when (target) {
    Target.YOUTUBE -> Uri.parse("https://www.youtube.com/results").buildUpon()
        .appendQueryParameter("search_query", query).build()
    Target.GOOGLE -> Uri.parse("https://www.google.com/search").buildUpon()
        .appendQueryParameter("q", query).build()
    Target.SPOTIFY -> Uri.parse("https://open.spotify.com/search").buildUpon().appendPath(query).build()
    else -> throw UserError("Pesquisa indisponível para este app.")
}

fun Activity.searchApp(app: Target, query: String): String {
    val url = searchUri(app, query)
    val native = when (app) {
        Target.YOUTUBE -> Intent(Intent.ACTION_SEARCH).putExtra(SearchManager.QUERY, query)
        Target.GOOGLE -> Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query)
        else -> Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:" + Uri.encode(query)))
    }.setPackage(app.appId)
    if (tryOpen(native) || tryOpen(Intent(Intent.ACTION_VIEW, url).setPackage(app.appId)))
        return "Pesquisa encaminhada ao aplicativo."
    if (tryOpen(Intent(Intent.ACTION_VIEW, url))) return "Pesquisa encaminhada pelo link oficial."
    throw UserError("Instale o app ou um navegador para pesquisar.")
}

private fun Context.spotifySession(): MediaController? {
    val reader = ComponentName(this, UltronNotificationListenerService::class.java)
    if (!getSystemService(android.app.NotificationManager::class.java).isNotificationListenerAccessGranted(reader))
        return null
    return getSystemService(MediaSessionManager::class.java).getActiveSessions(reader)
        .singleOrNull { it.packageName == Target.SPOTIFY.appId }
}

fun playRequest(query: String) = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
    .setPackage(Target.SPOTIFY.appId)
    .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, MediaStore.Audio.Media.ENTRY_CONTENT_TYPE)
    .putExtra(MediaStore.EXTRA_MEDIA_TITLE, query)
    .putExtra(SearchManager.QUERY, query)

fun Activity.playMusic(query: String): String {
    val session = spotifySession()
    if (session != null && (session.playbackState?.actions ?: 0L) and PlaybackState.ACTION_PLAY_FROM_SEARCH != 0L) {
        session.transportControls.playFromSearch(query, null)
        return "Pedido de reprodução enviado à sessão do Spotify."
    }
    if (tryOpen(playRequest(query))) return "Pedido de reprodução enviado ao Spotify."
    searchApp(Target.SPOTIFY, query)
    return "O Spotify não aceitou reprodução direta. Selecione a faixa nos resultados."
}

fun Context.controlMusic(operation: Transport): String {
    val session = spotifySession() ?: throw UserError("Autorize a leitura de notificações e inicie uma música no Spotify.")
    val actions = session.playbackState?.actions ?: 0L
    val required = when (operation) {
        Transport.PAUSE -> PlaybackState.ACTION_PAUSE
        Transport.RESUME -> PlaybackState.ACTION_PLAY
        Transport.NEXT -> PlaybackState.ACTION_SKIP_TO_NEXT
        Transport.PREVIOUS -> PlaybackState.ACTION_SKIP_TO_PREVIOUS
    }
    if (actions and required == 0L) throw UserError("O Spotify não disponibilizou esse controle.")
    with(session.transportControls) {
        when (operation) {
            Transport.PAUSE -> pause()
            Transport.RESUME -> play()
            Transport.NEXT -> skipToNext()
            Transport.PREVIOUS -> skipToPrevious()
        }
    }
    return "Controle enviado ao Spotify."
}

fun Context.mediaVolume(percent: Int): String {
    val audio = getSystemService(AudioManager::class.java)
    if (audio.isVolumeFixed) throw UserError("Este aparelho usa volume fixo.")
    val stream = AudioManager.STREAM_MUSIC
    val max = audio.getStreamMaxVolume(stream)
    if (max <= 0) throw UserError("Volume indisponível.")
    val index = ((percent * max + 50) / 100).coerceIn(audio.getStreamMinVolume(stream), max)
    audio.setStreamVolume(stream, index, AudioManager.FLAG_SHOW_UI)
    return "Volume de mídia em ${audio.getStreamVolume(stream)*100/max}%."
}

fun Context.connectionInfo(): String {
    val manager = getSystemService(ConnectivityManager::class.java)
    val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return "Sem rede ativa."
    val type = when {
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Dados móveis"
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Cabo de rede"
        else -> "Rede ativa"
    }
    return type + if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
        " com internet verificada pelo Android." else " sem internet confirmada pelo Android."
}

fun Activity.openPanel(internet: Boolean): String {
    val action = if (internet) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_BLUETOOTH_SETTINGS
    if (!tryOpen(Intent(action))) throw UserError("Painel indisponível neste aparelho.")
    return "Confira as configurações no Android."
}
