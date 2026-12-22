package br.dev.ultron

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import kotlinx.coroutines.*
import org.json.JSONArray
import java.lang.ref.WeakReference

internal fun appKey(label: String) = normalized(label).filter(Char::isLetterOrDigit)

private val spokenApps = mapOf(
    "uatzap" to "whatsapp", "uatizap" to "whatsapp", "whatsappe" to "whatsapp",
    "zapzap" to "whatsapp", "uatsap" to "whatsapp", "watsap" to "whatsapp",
    "iotube" to "youtube", "iutube" to "youtube", "iutubi" to "youtube", "video" to "youtube",
    "espotifai" to "spotify", "spotifai" to "spotify", "espotifay" to "spotify",
    "gugol" to "google", "gugou" to "google", "gugle" to "google"
)

internal fun knownPackage(name: String): String? {
    val alias = spokenApps[appKey(name)] ?: name
    return Target.find(alias)?.appId ?: ScreenPolicy.resolve(alias)
}

data class Launchable(val label: String, val pkg: String)

internal fun chooseApp(name: String, apps: List<Launchable>, preferred: String?): Launchable? {
    val key = appKey(name)
    if (key.isEmpty()) return null
    if (preferred != null) return apps.singleOrNull { it.pkg == preferred }
    knownPackage(name)?.let { id -> apps.singleOrNull { it.pkg == id }?.let { return it } }
    val exact = apps.filter { appKey(it.label) == key }
    if (exact.isNotEmpty() || key.length < 6) return exact.singleOrNull()
    val ranked = apps.map { it to distance(key,appKey(it.label)) }.sortedBy { it.second }
    val first = ranked.firstOrNull() ?: return null
    return first.first.takeIf { first.second <= (key.length / 6).coerceAtMost(2) &&
        (ranked.getOrNull(1)?.second ?: 100) >= first.second + 2 }
}

suspend fun Context.launchables(): List<Launchable> = withContext(Dispatchers.IO) {
    val pm = packageManager
    pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
        PackageManager.ResolveInfoFlags.of(0)).filter { it.activityInfo.packageName != packageName }
        .map { Launchable(it.loadLabel(pm).toString(),it.activityInfo.packageName) }
        .distinctBy { it.pkg }.sortedBy { normalized(it.label) }
}

object AppLaunch {
    var visible = WeakReference<MainActivity>(null)
    suspend fun open(context: Context, name: String): ToolResult {
        val apps = context.launchables()
        val preferred = Store.get(context).aliases()[appKey(name)]
        val choice = chooseApp(name,apps,preferred)
        if (choice == null) {
            val labels = apps.sortedBy { distance(name,it.label) }.take(4).map { it.label }
            return ToolResult("error","Ouvi “$name”. Confira o apelido em Permissões. Sugestões: " +
                labels.joinToString(),org.json.JSONObject().put("suggestions",JSONArray(labels)), "APP_NOT_FOUND")
        }
        val intent = context.packageManager.getLaunchIntentForPackage(choice.pkg)
            ?: return failure("APP_UNAVAILABLE","Aplicativo indisponível.")
        if (context.getSystemService(KeyguardManager::class.java).isDeviceLocked)
            return failure("LOCKED","Desbloqueie o aparelho.")
        val activity = visible.get()
        if (activity != null && activity.tryOpen(intent)) return success("Abertura solicitada para ${choice.label}.")
        if (context !is UltronWakeWordService) return failure("FOREGROUND","Volte ao Ultron para abrir o app.")
        val access = UltronAccessibilityService.current
        // Android can silently decline background activity starts, even on OEM builds with accessibility.
        if (access != null && choice.pkg !in context.blockedApps()) {
            runCatching { access.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!context.granted(android.Manifest.permission.POST_NOTIFICATIONS))
            return failure("DENIED","Permita notificações para abrir o app pelo atalho.")
        manager.createNotificationChannel(NotificationChannel("open","Abrir aplicativo",NotificationManager.IMPORTANCE_DEFAULT))
        val action = PendingIntent.getActivity(context,84,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_CANCEL_CURRENT)
        manager.notify(84, Notification.Builder(context,"open").setSmallIcon(R.drawable.ic_core)
            .setContentTitle("Abrir ${choice.label}").setContentText("Toque se o Android bloqueou a abertura direta.")
            .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).setTimeoutAfter(45000)
            .setContentIntent(action).build())
        return success(if (access == null || choice.pkg in context.blockedApps()) "Toque na notificação para abrir o aplicativo."
            else "Se o aplicativo não abrir, toque na notificação.")
    }
}
