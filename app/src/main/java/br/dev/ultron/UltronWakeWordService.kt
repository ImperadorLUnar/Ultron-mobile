package br.dev.ultron

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.IBinder
import android.os.PowerManager
import android.service.quicksettings.TileService
import android.content.ComponentName
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class UltronWakeWordService : Service() {
    companion object {
        val level = MutableStateFlow(0f)
        val state = MutableStateFlow("")
        val phase = MutableStateFlow(ListeningState.IDLE)
        val userPaused = MutableStateFlow(false)
        fun active() = state.value.isNotBlank() && !userPaused.value
        val microphone = Mutex()
        @Volatile var paused = false
        @Volatile var reading = false
        @Volatile var proposed: List<ToolCall>? = null
        @Volatile var awaiting: String? = null
        private const val channel = "wake"
        private const val id = 27
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val store by lazy { Store.get(this) }
    private var loop: Job? = null
    private var engine: WakeWordEngine? = null
    @Volatile private var manual = false
    @Volatile private var call = false
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private val modeListener = AudioManager.OnModeChangedListener {
        call = inCall(it)
        if (call) commandJob?.cancel()
    }
    private val cpu by lazy {
        getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ultron:listen")
            .apply { setReferenceCounted(false) }
    }
    private fun releaseCpu() { if (cpu.isHeld) cpu.release() }
    private fun busy() = paused || reading || call || userPaused.value
    private fun tile() = runCatching {
        TileService.requestListeningState(this, ComponentName(this, ListeningTile::class.java))
    }
    override fun onBind(intent: Intent?): IBinder? = null

    private fun notification(message: String): Notification {
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE)
        fun control(action: String, title: String): Notification.Action {
            val tap = PendingIntent.getService(this, 0, Intent(this, UltronWakeWordService::class.java)
                .setAction(action), PendingIntent.FLAG_IMMUTABLE)
            return Notification.Action.Builder(null, title, tap).build()
        }
        return Notification.Builder(this, channel).setSmallIcon(R.drawable.ic_core)
            .setContentTitle(if (userPaused.value) "Ultron • em pausa" else "Ultron • escuta").setContentText(message).setOngoing(true)
            .setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open)
            .addAction(control("TOGGLE", if (userPaused.value) "Retomar" else "Pausar escuta"))
            .addAction(control("COMMAND", "Ativar comando agora"))
            .addAction(control("STOP", "Desligar serviço")).build()
    }

    private fun show(message: String, next: ListeningState = phase.value) {
        phase.value = next
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            throw UserError("Permissão de notificação revogada.")
        }
        state.value = message
        getSystemService(NotificationManager::class.java).notify(id, notification(message))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") {
            listenerPrefs().edit().putBoolean("remind", false).apply()
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action in setOf("TOGGLE", "COMMAND")) {
            if (loop == null) stopSelf()
            else {
                manual = intent?.action == "COMMAND"
                userPaused.value = !manual && !userPaused.value
                listenerPrefs().edit().putBoolean("remind", !userPaused.value).apply()
                if (userPaused.value) {
                    engine?.pause()
                    commandJob?.cancel()
                    releaseCpu()
                }
                tile()
            }
            return START_NOT_STICKY
        }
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
        listenerPrefs().edit().putBoolean("remind", true).apply()
        userPaused.value = false
        loop = scope.launch {
            try {
                call = inCall(audio.mode)
                audio.addOnModeChangedListener(mainExecutor, modeListener)
                val samples = withContext(Dispatchers.IO) { store.wakeSamples() }
                if (samples.size != 3) return@launch
                var heard = false
                val detector = LocalWakeWordEngine(samples, { busy() || manual }) { heard = true }
                engine = detector
                store.log("audit", "Escuta iniciada")
                show("Preparando escuta")
                tile()
                launch {
                    while (isActive) {
                        if (!busy()) cpu.acquire(10 * 60_000L)
                        delay(8 * 60_000L)
                    }
                }
                while (isActive) {
                    if (busy()) {
                        detector.pause()
                        releaseCpu()
                        show(if (call) "Chamada em andamento" else "Escuta em pausa", ListeningState.IDLE)
                        while (busy()) delay(250)
                    }
                    if (!cpu.isHeld) cpu.acquire(10 * 60_000L)
                    show("Diga Ultron e aguarde o sinal", ListeningState.LISTENING_HOTWORD)
                    heard = false
                    detector.resume()
                    try {
                        if (!manual) microphone.withLock { detector.start() }
                        if ((!heard && !manual) || busy()) continue
                        manual = false
                        detector.pause()
                        commandJob = scope.launch {
                            try { handleWake() }
                            catch (e: CancellationException) { throw e }
                            catch (e: Exception) {
                                val reason = if (e is UserError) e.message.orEmpty() else "Falha no pedido de voz."
                                runCatching {
                                    store.log("audit", "Escuta • falha")
                                    show(reason, ListeningState.IDLE)
                                    delay(2200)
                                }
                            }
                        }
                        commandJob?.join()
                        commandJob = null
                    } catch (e: CancellationException) { throw e }
                    catch (_: SecurityException) { break }
                    catch (_: Exception) {
                        releaseCpu()
                        show("Microfone ocupado. Tentando novamente.", ListeningState.IDLE)
                        delay(2200)
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { runCatching { store.log("audit", "Escuta interrompida. Verifique as permissões.") } }
            finally { stopSelf() }
        }
        return START_NOT_STICKY
    }

    private var commandJob: Job? = null
    private suspend fun handleWake() {
        show("Ultron ativado", ListeningState.HOTWORD_DETECTED)
        val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 70)
        try { tone.startTone(ToneGenerator.TONE_PROP_BEEP, 130); delay(180) } finally { tone.release() }
        show("Ouvindo comando", ListeningState.CAPTURING_COMMAND)
        val pcm = microphone.withLock { record({ busy() }) { level.value = it } }
        var verified = false
        val text = try {
            show("Processando", ListeningState.THINKING)
            withContext(Dispatchers.Default) {
                store.owner()?.let {
                    if (!Speaker.matches(it, embedding(this@UltronWakeWordService, pcm))) throw UserError("Voz não reconhecida.")
                    verified = true
                }
            }
            transcribe(this, pcm).take(3000)
        } finally { pcm.fill(0) }
        val p = withContext(Dispatchers.IO) { store.settings() }
        val command = parseCommand(text)
        val lock = getSystemService(KeyguardManager::class.java)
        if (containsSecret(text)) throw UserError("Remova senhas e códigos do pedido.")
        suspend fun review(plan: List<ToolCall>?) {
            store.log("audit", "Escuta • revisão solicitada")
            proposed = plan
            awaiting = text
            try {
                show("Abra o Ultron em até 60 s para revisar")
                repeat(120) { if (awaiting == null) return; delay(500) }
            } finally { awaiting = null; proposed = null }
        }
        if (visualCommand(text) != null) return review(null)
        val local = ToolRouter.local(text,command)
        if (verified && command is Command.Torch && !lock.isDeviceLocked && !busy()) {
            show("Executando",ListeningState.EXECUTING_ACTION)
            store.log("audit", command.label + " • voz verificada")
            val result = try { toggleFlash(command.on) } catch (_: Exception) {
                store.log("audit", command.label + " • bloqueado")
                return review(null)
            }
            store.log("local",result)
            if (p.speak && !busy()) {
                show("Falando",ListeningState.SPEAKING_RESPONSE)
                narrate(p,result) { show(it) }
            }
            return
        }
        val chat = local == null && command == Command.Chat
        if (local == null && (!command.direct(p.provider) ||
                chat && (lock.isDeviceLocked || !store.enrolled() || p.origin.isBlank()) ||
                lock.isDeviceLocked && command !in listOf(Command.Time,Command.ScreenOn,Command.Battery)))
            return review(null)
        val routed = if (chat) withContext(Dispatchers.IO) { planOrChat(p,text,emptyList()) }
            else Routed(calls = local.orEmpty())
        val plan = routed.calls
        val direct = verified && local != null && plan.all { it.voiceAllowed }
        if (plan.any { (!it.readOnly && !direct) || lock.isDeviceLocked && it.text("category") != "battery" })
            return review(plan)
        if (busy()) return
        show("Executando", ListeningState.EXECUTING_ACTION)
        val answer = when {
            plan.isNotEmpty() -> {
                val executor = DeviceActionExecutor(this,PublicSearch(p))
                val results = mutableListOf<String>()
                val readings = mutableListOf<Pair<String,org.json.JSONObject>>()
                for (action in ToolRouter.validate(plan)) {
                    if (busy()) return
                    val approval = if (direct) Approval(action,byVoice=true) else null
                    val result = executor.execute(action,approval)
                    results += result.message
                    if (result.status == "ok") readings += action.reading() to result.data
                    if (result.status != "ok") break
                }
                results.joinToString(" ").also { store.log("local",dashboardText(it,readings)) }
            }
            chat -> {
                store.log("user",text)
                store.log("assistant",routed.answer)
                routed.answer
            }
            command is Command.Weather -> store.weatherReport(command)
            else -> information(command).also { store.log("local", it) }
        }
        store.log("audit", "Escuta • concluído")
        val safeLocked = command in listOf(Command.Time,Command.ScreenOn,Command.Battery)
        if (p.speak && !busy() && (safeLocked || !lock.isDeviceLocked)) {
            show("Falando", ListeningState.SPEAKING_RESPONSE)
            narrate(p, answer) { show(it) }
        } else {
            show("Resposta disponível no Ultron")
            delay(2500)
        }
        delay(350)
    }

    override fun onDestroy() {
        engine?.stop()
        runCatching { audio.removeOnModeChangedListener(modeListener) }
        loop?.cancel()
        releaseCpu()
        phase.value = ListeningState.IDLE
        userPaused.value = false
        scope.cancel()
        awaiting = null
        proposed = null
        state.value = ""
        tile()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
