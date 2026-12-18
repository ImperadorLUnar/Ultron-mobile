package br.dev.ultron

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.IBinder
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class WakeService : Service() {
    companion object {
        val state = MutableStateFlow("")
        val microphone = Mutex()
        @Volatile var paused = false
        @Volatile var reading = false
        @Volatile var awaiting: String? = null
        private const val channel = "wake"
        private const val id = 27
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val store by lazy { Store.get(this) }
    private var loop: Job? = null
    override fun onBind(intent: Intent?): IBinder? = null

    private fun notification(message: String): Notification {
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 0, Intent(this, WakeService::class.java).setAction("STOP"),
            PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, channel).setSmallIcon(R.drawable.ic_core)
            .setContentTitle("Ultron • microfone ativo").setContentText(message).setOngoing(true)
            .setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Parar", stop).build()).build()
    }

    private fun show(message: String) {
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            throw UserError("Permissão de notificação revogada.")
        }
        state.value = message
        getSystemService(NotificationManager::class.java).notify(id, notification(message))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") { stopSelf(); return START_NOT_STICKY }
        if (loop != null) { return START_NOT_STICKY }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(channel, "Escuta de Ultron", NotificationManager.IMPORTANCE_LOW))
        try {
            if (!manager.areNotificationsEnabled() || manager.getNotificationChannel(channel).importance == NotificationManager.IMPORTANCE_NONE) {
                throw UserError("Ative a notificação de escuta.")
            }
            startForeground(id, notification("Preparando escuta"), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (_: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        loop = scope.launch {
            try {
                val samples = withContext(Dispatchers.IO) { store.wakeSamples() }
                if (samples.size != 3) return@launch
                store.log("audit", "Escuta iniciada")
                while (isActive) {
                    if (paused || reading) show("Escuta em pausa")
                    while (paused || reading) delay(200)
                    show("Diga Ultron e aguarde o sinal")
                    val heard = microphone.withLock { awaitWake(samples) { paused || reading } }
                    if (!heard || paused || reading) continue
                    try {
                        handleWake()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val reason = if (e is UserError) e.message.orEmpty() else "Falha no pedido de voz."
                        store.log("audit", "Escuta • $reason")
                        show(reason)
                        delay(3500)
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { runCatching { store.log("audit", "Escuta interrompida. Verifique o microfone.") } }
            finally { stopSelf() }
        }
        return START_NOT_STICKY
    }

    private suspend fun handleWake() {
        show("Ouvindo comando")
        val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 70)
        try { tone.startTone(ToneGenerator.TONE_PROP_BEEP, 130); delay(180) } finally { tone.release() }
        val pcm = microphone.withLock { record {} }
        val text = try {
            show("Processando")
            withContext(Dispatchers.Default) {
                store.owner()?.let {
                    if (!Speaker.matches(it, embedding(this@WakeService, pcm))) throw UserError("Voz não reconhecida.")
                }
            }
            transcribe(this, pcm).take(3000)
        } finally { pcm.fill(0) }
        val p = withContext(Dispatchers.IO) { store.settings() }
        val command = parseCommand(text)
        val lock = getSystemService(KeyguardManager::class.java)
        val privateChat = command == Command.Chat && (lock.isDeviceLocked || !store.enrolled() || p.origin.isBlank())
        if (!command.direct(p.provider) || privateChat || (command == Command.Device && lock.isDeviceLocked)) {
            store.log("audit", "Escuta • revisão solicitada")
            awaiting = text
            show("Abra o Ultron em até 60 s para revisar")
            try { repeat(120) { if (awaiting == null) return; delay(500) } }
            finally { awaiting = null }
            return
        }
        store.log("audit", command.label + " • por voz")
        val answer = if (command == Command.Chat) {
            val reply = withContext(Dispatchers.IO) { chat(p, text, emptyList()) }
            store.log("user", text)
            store.log("assistant", reply)
            reply
        } else information(command).also { store.log("local", it) }
        store.log("audit", command.label + " • concluído")
        if (p.speak && (command != Command.Chat || !lock.isDeviceLocked)) {
            show("Falando")
            narrate(if (command == Command.Device) p.copy(fish = false) else p, answer) { show(it) }
        } else {
            show("Resposta disponível no Ultron")
            delay(2500)
        }
        delay(350)
    }

    override fun onDestroy() {
        loop?.cancel()
        scope.cancel()
        awaiting = null
        state.value = ""
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
