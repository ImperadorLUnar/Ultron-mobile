package br.dev.ultron

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.provider.AlarmClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.work.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

fun Command.permission() = when (this) {
    is Command.Torch -> Manifest.permission.CAMERA
    is Command.Remind -> Manifest.permission.POST_NOTIFICATIONS
    else -> null
}

private const val CHANNEL = "reminders"

private fun notifications(context: Context): NotificationManager {
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(NotificationChannel(CHANNEL, "Lembretes", NotificationManager.IMPORTANCE_HIGH))
    if (!manager.areNotificationsEnabled() || manager.getNotificationChannel(CHANNEL).importance == NotificationManager.IMPORTANCE_NONE)
        throw UserError("Ative as notificações de lembretes nas configurações do Android.")
    return manager
}

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    @SuppressLint("MissingPermission")
    override suspend fun doWork(): Result {
        val store = Store.get(applicationContext)
        return try {
            val manager = notifications(applicationContext)
            val text = store.unseal("reminder", checkNotNull(inputData.getString("note")))
            val notification = Notification.Builder(applicationContext, CHANNEL)
                .setSmallIcon(R.drawable.ic_core).setContentTitle("Ultron • Lembrete")
                .setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
                .setVisibility(Notification.VISIBILITY_PRIVATE).build()
            manager.notify(id.toString(), 1, notification)
            store.log("audit", "Lembrete publicado")
            Result.success()
        } catch (_: Exception) {
            runCatching { store.log("audit", "Falha ao publicar lembrete") }
            Result.failure()
        }
    }
}

class NotificationReader : NotificationListenerService() {
    override fun onListenerConnected() { current = this }
    override fun onListenerDisconnected() { if (current === this) current = null }
    override fun onDestroy() { if (current === this) current = null; super.onDestroy() }

    companion object {
        @Volatile private var current: NotificationReader? = null
        fun read(context: Context): String {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (!manager.isNotificationListenerAccessGranted(ComponentName(context, NotificationReader::class.java))) {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                throw UserError("Autorize o Ultron no Android e repita o pedido para ler.")
            }
            val active = current?.activeNotifications ?: throw UserError("O leitor ainda não foi conectado pelo Android.")
            return active.filter { it.packageName != context.packageName && it.notification.visibility != Notification.VISIBILITY_SECRET }
                .sortedByDescending { it.postTime }.take(8).mapNotNull {
                    val extras = it.notification.extras
                    listOfNotNull(extras.getCharSequence(Notification.EXTRA_TITLE), extras.getCharSequence(Notification.EXTRA_TEXT))
                        .joinToString(" — ").take(300).ifBlank { null }
                }.joinToString("\n\n").ifEmpty { "Nenhuma notificação legível." }
        }
    }
}

suspend fun Activity.execute(command: Command, store: Store): String = when (command) {
    is Command.Dial -> {
        startActivity(Intent(Intent.ACTION_DIAL, android.net.Uri.fromParts("tel", command.number, null)))
        "Confirme a ligação no telefone."
    }
    is Command.Sms -> {
        startActivity(Intent(Intent.ACTION_SENDTO, android.net.Uri.fromParts("smsto", command.number, null))
            .putExtra("sms_body", command.body))
        "Confira o destinatário e envie pelo aplicativo de mensagens."
    }
    is Command.Open -> {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val choices = packageManager.queryIntentActivities(launcher, PackageManager.ResolveInfoFlags.of(0))
            .filter { normalized(it.loadLabel(packageManager).toString()) == normalized(command.name) }
        val info = choices.singleOrNull()?.activityInfo ?: throw UserError(
            if (choices.isEmpty()) "Use o nome exato do aplicativo na tela inicial." else "Mais de um app tem esse nome.")
        startActivity(launcher.setClassName(info.packageName, info.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        "Abertura solicitada."
    }
    is Command.Torch -> {
        val manager = getSystemService(CameraManager::class.java)
        val camera = manager.cameraIdList.firstOrNull {
            manager.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: throw UserError("Este aparelho não tem flash disponível.")
        manager.setTorchMode(camera, command.on)
        if (command.on) "Lanterna ligada." else "Lanterna desligada."
    }
    is Command.Alarm -> {
        startActivity(Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, command.hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, command.minute)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, false))
        "Pedido enviado ao Relógio. Confira o alarme no aplicativo."
    }
    is Command.Remind -> withContext(Dispatchers.IO) {
        if (command.note.length > 500) throw UserError("Limite o lembrete a 500 caracteres.")
        notifications(this@execute)
        val work = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(command.minutes.toLong(), TimeUnit.MINUTES)
            .setInputData(workDataOf("note" to store.seal("reminder", command.note))).build()
        WorkManager.getInstance(this@execute).enqueue(work).result.get()
        "Lembrete agendado para daqui a " + command.minutes + " min. O Android pode atrasar a entrega."
    }
    is Command.Remember -> {
        store.log("memory", command.note)
        "Memória salva neste aparelho."
    }
    Command.Notifications -> NotificationReader.read(this)
    else -> information(command)
}
