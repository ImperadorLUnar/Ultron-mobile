package br.dev.ultron

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.*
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

class UltronNotificationListenerService : NotificationListenerService() {
    override fun onListenerConnected() { current = this }
    override fun onListenerDisconnected() { if (current === this) current = null }
    override fun onDestroy() { if (current === this) current = null; super.onDestroy() }

    companion object {
        @Volatile private var current: UltronNotificationListenerService? = null
        fun active(context: Context): Array<android.service.notification.StatusBarNotification> {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (!manager.isNotificationListenerAccessGranted(ComponentName(context, UltronNotificationListenerService::class.java))) {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                throw UserError("Autorize o Ultron no Android e repita o pedido para ler.")
            }
            return current?.activeNotifications ?: throw UserError("O leitor ainda não foi conectado pelo Android.")
        }
        fun read(context: Context): String {
            return active(context).filter { it.packageName != context.packageName && it.notification.visibility != Notification.VISIBILITY_SECRET }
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
    is Command.Open -> openNamedApp(command.name)
    is Command.Search -> searchApp(command.app, command.query)
    is Command.Play -> playMusic(command.query)
    is Command.Playback -> controlMusic(command.operation)
    is Command.Volume -> mediaVolume(command.percent)
    Command.Network -> connectionInfo()
    Command.InternetPanel, Command.Bluetooth -> openPanel(command == Command.InternetPanel)
    is Command.Torch -> toggleFlash(command.on)
    is Command.Alarm -> {
        startActivity(Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, command.hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, command.minute)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true))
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
    Command.Notifications -> UltronNotificationListenerService.read(this)
    else -> information(command)
}

fun Context.toggleFlash(on: Boolean): String {
    if (!granted(Manifest.permission.CAMERA)) throw UserError("Ative Câmera em Permissões.")
    val manager = getSystemService(CameraManager::class.java)
    val camera = manager.cameraIdList.firstOrNull {
        manager.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
    } ?: throw UserError("Este aparelho não tem flash disponível.")
    manager.setTorchMode(camera,on)
    return if (on) "Lanterna ligada." else "Lanterna desligada."
}
