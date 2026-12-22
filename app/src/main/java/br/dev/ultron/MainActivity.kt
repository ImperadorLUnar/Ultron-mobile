package br.dev.ultron

import android.Manifest
import android.app.KeyguardManager
import android.content.pm.PackageManager
import android.os.Bundle
import android.content.Intent
import android.provider.ContactsContract
import android.provider.Settings
import android.app.NotificationManager
import android.content.ComponentName
import java.time.format.DateTimeFormatter
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.withLock

enum class Page { CHAT, SETTINGS, AUDIT, MEMORY, VOICE, ACCESS }
data class Confirmation(val title: String, val detail: String, val offerSummary: Boolean = false, val clearOnStop: Boolean = false, val perform: (Boolean) -> Unit)

class MainActivity : ComponentActivity() {
    val visual = VisualInput(this)
    val store by lazy { Store.get(this) }
    var config by mutableStateOf(Preferences())
    var page by mutableStateOf(Page.CHAT)
    var draft by mutableStateOf("")
    var notice by mutableStateOf("")
    var status by mutableStateOf("")
    var amplitude by mutableFloatStateOf(0f)
    var speaking by mutableStateOf(false)
    var pending by mutableStateOf<Confirmation?>(null)
    var correction by mutableStateOf<String?>(null)
    var searchFallback by mutableStateOf("")
    var screenPreview by mutableStateOf("")
    val locationRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        accessRevision++
        notice = if (granted(Manifest.permission.ACCESS_COARSE_LOCATION)) "Localização ativa. Repita a consulta."
            else "Permissão de localização negada."
        audit(if (granted(Manifest.permission.ACCESS_COARSE_LOCATION)) "Localização autorizada" else "Localização recusada")
    }
    var sensitive by mutableStateOf("")
    var samples = mutableStateListOf<FloatArray>()
    var enrolled by mutableStateOf(false)

    var contacts by mutableStateOf<Map<String, String>>(emptyMap())
    var alias by mutableStateOf("")
    var phone by mutableStateOf("")
    var agendaSelection by mutableStateOf<Pair<Appointment,List<CalendarChoice>>?>(null)
    var guided by mutableStateOf(false)
    private val contactPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode == RESULT_OK && uri != null && uri.authority == ContactsContract.AUTHORITY) {
            runTask("Importar contato") {
                val contact = withContext(Dispatchers.IO) {
                    contentResolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0).orEmpty() to it.getString(1).orEmpty() else null
                    }
                } ?: throw UserError("Não consegui ler o número escolhido. Digite-o manualmente.")
                alias = contact.first.take(60)
                phone = contact.second.take(50)
            }
        }
    }

    private var micJob: Job? = null
    private var narration: Job? = null
    var wakeReady by mutableStateOf(false)
    val wakeSamples = mutableStateListOf<FloatArray>()
    var accessRevision by mutableIntStateOf(0)
    var nextHistory by mutableStateOf(false)
    private var requested = ""
    private var afterGrant: (() -> Unit)? = null
    private var setupQueue: List<String>? = null
    private var setupListener = false
    private val request = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = afterGrant
        afterGrant = null
        accessRevision++
        if (setupQueue != null) {
            audit(if (granted) "Acesso concedido" else "Acesso recusado")
            window.decorView.post { nextAccess() }
        } else if (granted) action?.invoke() else {
            val access = accessOptions[requested] ?: "Acesso"
            offerAccess("DENIED","$access • permissão negada. Abra as configurações para autorizar.")
            audit("Permissão negada")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        enrolled = store.enrolled()
        runTask("Carregando") {
            config = withContext(Dispatchers.IO) { store.settings() }
            contacts = withContext(Dispatchers.IO) { store.contacts() }
        }
        setContent { UltronScreen(this) }
        wakeReady = store.wakeReady()
        if (intent.action == "br.dev.ultron.ACCESS") page = Page.ACCESS
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == "br.dev.ultron.ACCESS") page = Page.ACCESS
    }

    override fun onResume() {
        super.onResume()
        AppLaunch.visible = java.lang.ref.WeakReference(this)
        accessRevision++
        lifecycleScope.launch {
            yield()
            checkReview()
        }
    }

    fun checkReview() {
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || status.isNotEmpty() ||
            pending != null || agendaSelection != null || guided || getSystemService(KeyguardManager::class.java).isDeviceLocked) return
        val request = UltronWakeWordService.awaiting ?: return
        if (draft.isNotBlank()) { notice = "Há um pedido de voz. Limpe o rascunho para revisar."; return }
        val plan = UltronWakeWordService.proposed
        UltronWakeWordService.awaiting = null
        page = Page.CHAT
        draft = request
        val command = parseCommand(request)
        if (visualCommand(request) != null) review()
        else if (plan != null) reviewPlan(plan,command)
        else if (command != Command.Chat && command != Command.Invalid && !command.direct(config.provider)) {
            review()
        } else notice = "Confira a transcrição e toque em Enviar."
    }

    fun configureAccess(options: List<String>, reader: Boolean) {
        setupQueue = options
        setupListener = reader
        nextAccess()
    }

    private fun nextAccess() {
        val remaining = setupQueue?.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED } ?: return
        if (remaining.isEmpty()) {
            setupQueue = null
            notice = "Confira abaixo os acessos ativos."
            if (setupListener && !listenerGranted()) listenerSettings()
        } else {
            setupQueue = remaining.drop(1)
            markAsked(remaining.first())
            request.launch(remaining.first())
        }
    }

    fun access(name: String) = permission(name) { notice = "Permissão ativa."; audit("Permissão ativa • " + name.substringAfterLast('.')) }
    fun openSettings(intent: Intent) {
        runCatching { startActivity(intent) }.onFailure { notice = "Abra as configurações do Android para conceder o acesso." }
    }

    fun pickPhone() {
        val pick = Intent(Intent.ACTION_PICK).setType(ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE)
        runCatching { contactPicker.launch(pick) }.onFailure { notice = "Preencha o nome e o número manualmente." }
    }

    fun contact(remove: String? = null) {
        val name = remove ?: alias.trim()
        val number = if (remove != null) null else whatsappNumber(phone)
        if (remove == null && (number == null || !name.matches(Regex("[\\p{L} .'-]{1,60}")))) {
            notice = "Informe um nome e telefone com DDD ou prefixo internacional com +."
            return
        }
        val duplicate = contacts.keys.firstOrNull { normalized(it) == normalized(name) }
        val label = if (remove != null) "Remover contato" else if (duplicate != null) "Substituir contato" else "Autorizar contato"
        pending = Confirmation(label, name + (number?.let { " • +$it" } ?: "")) {
            runTask(label) {
                requireUnlocked()
                val values = contacts.toMutableMap()
                if (duplicate != null) values.remove(duplicate)
                if (number != null) values[name] = number
                withContext(Dispatchers.IO) { store.saveContacts(values) }
                contacts = values
                alias = ""
                phone = ""
                audit("$label • concluído")
            }
        }
    }

    fun listenerGranted() = getSystemService(NotificationManager::class.java)
        .isNotificationListenerAccessGranted(ComponentName(this, UltronNotificationListenerService::class.java))

    fun listenerSettings() = openSettings(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))

    internal fun requireUnlocked() {
        if (getSystemService(KeyguardManager::class.java).isDeviceLocked)
            throw UserError("Desbloqueie o aparelho.")
    }

    fun wakeToggle() {
        if (UltronWakeWordService.state.value.isNotEmpty()) {
            listenerPrefs().edit().putBoolean("remind", false).apply()
            stopService(Intent(this, UltronWakeWordService::class.java))
            audit("Parada da escuta solicitada")
            return
        }
        if (!wakeReady) { notice = "Grave a palavra Ultron três vezes."; return }
        permission(Manifest.permission.RECORD_AUDIO) {
            permission(Manifest.permission.POST_NOTIFICATIONS) {
                runCatching { startForegroundService(Intent(this, UltronWakeWordService::class.java)) }
                    .onFailure { notice = "O Android bloqueou a escuta. Confira as permissões." }
            }
        }
    }

    fun trainWake() {
        stopSpeech()
        permission(Manifest.permission.RECORD_AUDIO) {
            micJob = runTask("Diga Ultron uma vez") {
                val pcm = UltronWakeWordService.microphone.withLock { record({ inCall(getSystemService(android.media.AudioManager::class.java).mode) }) { amplitude = it } }
                val sample = try { withContext(Dispatchers.Default) { WakeWord.signature(pcm) } }
                    finally { pcm.fill(0) }
                if (sample == null) throw UserError("Diga somente Ultron, sem ruído ao redor.")
                if (wakeSamples.size < 2) wakeSamples.add(sample)
                else {
                    val all = wakeSamples.toList() + listOf(sample)
                    wakeSamples.clear()
                    if (!all.all { WakeWord.matches(all, it) }) throw UserError("Amostras diferentes. Repita no mesmo tom.")
                    withContext(Dispatchers.IO) { store.saveWake(all) }
                    wakeReady = true
                    audit("Palavra de ativação cadastrada")
                }
            }
        }
    }

    fun eraseWake() {
        pending = Confirmation("Excluir chamada de voz?", "Será preciso gravar Ultron novamente.") {
            runTask("Excluir chamada") {
                withContext(Dispatchers.IO) { store.saveWake(emptyList()) }
                wakeReady = false
                wakeSamples.clear()
                audit("Palavra de ativação excluída")
            }
        }
    }

    fun entries(page: Page): Flow<List<Entry>> {
        val data = when (page) {
            Page.MEMORY -> store.dao.memories()
            Page.AUDIT -> store.dao.actions()
            else -> store.dao.chat()
        }
        return data.map { rows -> rows.map { it.copy(body = store.read(it)) } }
            .catch { notice = "Não foi possível abrir os dados locais." }.flowOn(Dispatchers.IO)
    }

    fun stopSpeech() {
        narration?.cancel()
        narration = null
        speaking = false
        UltronWakeWordService.reading = false
    }

    fun say(text: String, localOnly: Boolean = false) {
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        stopSpeech()
        speaking = true
        UltronWakeWordService.reading = true
        narration = lifecycleScope.launch(start = CoroutineStart.LAZY) {
            try {
                narrate(if (localOnly) config.copy(fish = false) else config, text) {
                    notice = it
                    audit("Voz • $it")
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { notice = if (e is UserError) e.message.orEmpty() else "Falha na voz." }
            finally { if (narration == coroutineContext[Job]) { speaking = false; UltronWakeWordService.reading = false } }
        }
        narration?.start()
    }

    override fun onPause() {
        if (AppLaunch.visible.get() === this) AppLaunch.visible.clear()
        super.onPause()
    }

    override fun onStop() {
        visual.camera = false
        visual.result = ""
        visual.question = ""
        if (ScreenShare.frame.value != null) ScreenShare.clear()
        micJob?.cancel()
        sensitive = ""
        screenPreview = ""
        if (pending?.clearOnStop == true) pending = null
        stopSpeech()
        super.onStop()
    }

    fun audit(message: String) {
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { store.log("audit", message) }.onFailure { notice = "Falha ao registrar ação." }
        }
    }

    internal fun permission(name: String?, action: () -> Unit) {
        if (name == null || checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED) action()
        else { requested = name; markAsked(name); afterGrant = action; request.launch(name) }
    }

    private var activeTask = 0L
    internal fun runTask(label: String, block: suspend () -> Unit): Job = lifecycleScope.launch {
        notice = ""
        correction = null
        searchFallback = ""
        val taskId = ++activeTask
        UltronWakeWordService.paused = true
        status = label
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            notice = if (e is UserError) e.message.orEmpty() else "Falha em “$label”. Confira a conexão, permissões e serviços."
            if (e is UserError) {
                if (config.speak) say(notice, true)
                audit("$label • falha")
            } else {
                audit("$label • falha")
            }
        } finally {
            if (taskId == activeTask) {
                status = ""
                UltronWakeWordService.paused = false
                checkReview()
            }
        }
    }

    fun configure(p: Preferences) {
        if ((p.origin.isNotEmpty() || p.token.isNotEmpty()) &&
            (!validOrigin(p.origin) || !p.token.matches(Regex("[!-~]{32,512}")))) {
            notice = "Use uma origem HTTPS e token de 32 a 512 caracteres sem espaços."
            return
        }
        if (p.fish && p.origin.isEmpty()) { notice = "Configure o Worker para usar a voz Ultron."; return }
        val disclosure = p.origin.ifEmpty { "Modo local" } +
            (if (p.provider == "gemini") "\nPerguntas vão ao Gemini sem outra confirmação. Histórico opcional." else "") +
            (if (p.fish && p.speak) "\nA Fish Audio recebe as respostas para gerar voz. Pode haver limites de uso." else "")
        pending = Confirmation("Salvar configurações?", disclosure) {
            runTask("Configuração") {
                withContext(Dispatchers.IO) { store.save(p) }
                config = p
                nextHistory = false
                audit("Configuração salva")
                page = Page.CHAT
            }
        }
    }

    fun erase() {
        pending = Confirmation("Apagar conversas e memórias?", "Mantém o registro de ações, o perfil de voz e os lembretes agendados.") {
            runTask("Limpeza") {
                store.dao.clearPersonal()
                store.saveCity("")
                audit("Conversas e memórias apagadas")
                draft = ""
                page = Page.CHAT
            }
        }
    }

    fun forgetVoice() {
        pending = Confirmation("Excluir perfil de voz?", "A verificação de locutor ficará desligada.") {
            runTask("Excluir voz") {
                withContext(Dispatchers.IO) { store.enroll(null) }
                samples.clear()
                enrolled = false
                audit("Perfil de voz excluído")
            }
        }
    }

    fun listen(enroll: Boolean) {
        if (status.isNotEmpty()) return
        stopSpeech()
        permission(Manifest.permission.RECORD_AUDIO) {
            micJob = runTask("Ouvindo") {
                val audio = UltronWakeWordService.microphone.withLock { record({ inCall(getSystemService(android.media.AudioManager::class.java).mode) }) { amplitude = it } }
                try {
                    status = "Processando"
                    val verified = withContext(Dispatchers.Default) {
                        val owner = store.owner()
                        if (enroll || owner != null) {
                            val vector = embedding(this@MainActivity, audio)
                            ensureActive()
                            if (enroll) {
                                if (samples.size < 2) samples.add(vector)
                                else {
                                    val combined = try { Speaker.combine(samples + listOf(vector)) }
                                        finally { samples.clear() }
                                    store.enroll(combined)
                                    enrolled = true
                                    audit("Perfil de voz cadastrado")
                                }
                            } else if (owner == null || !Speaker.matches(owner, vector)) {
                                throw UserError("A voz não corresponde ao perfil. Pedido bloqueado.")
                            }
                        }
                        owner != null && !enroll
                    }
                    if (!enroll) {
                        draft = transcribe(this@MainActivity, audio).take(3000)
                        status = ""
                        review(verified)
                    }
                } finally { audio.fill(0) }
            }
        }
    }

    private fun confirmLocal(command: Command, detail: String, operation: suspend () -> String) {
        pending = Confirmation(command.label, detail, clearOnStop = command is Command.Reply) {
            runTask(command.label) {
                requireUnlocked()
                stopSpeech()
                store.log("audit", command.label + " • autorizado")
                requireUnlocked()
                if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) throw UserError("Volte ao Ultron para revisar.")
                val result = operation()
                draft = ""
                store.log("local", result)
                audit(command.label + " • concluído")
                if (config.speak) say(result, localOnly = true)
            }
        }
    }

    fun confirmAppointment(event: Appointment, calendar: CalendarChoice?) {
        agendaSelection = null
        val format = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
        val destination = calendar?.let { "Salvar em ${it.name} • ${it.account}" } ?: "Abrir o editor para escolher a agenda e salvar"
        confirmLocal(Command.Event(event.title, event.whenLocal.toLocalDateTime()),
            "${event.title}\n${event.whenLocal.format(format)} • 1 hora • ${event.whenLocal.zone}\n$destination") {
            createEvent(event, calendar)
        }
    }

    private fun prepare(command: Command) {
        runTask(command.label) {
            requireUnlocked()
            when (command) {
                is Command.Conversation -> {
                    val number = contacts.entries.singleOrNull { normalized(it.key) == normalized(command.person) }?.value
                        ?: whatsappNumber(command.person)
                        ?: throw UserError("Autorize esse contato em Permissões → WhatsApp ou informe o número com DDD.")
                    confirmLocal(command, "${command.person} • +$number\n${command.body}\nO envio é concluído no WhatsApp.") {
                        openConversation(number, command.body)
                    }
                }
                is Command.Event -> {
                    val appointment = command.appointment()
                    if (!appointment.whenLocal.toInstant().isAfter(java.time.Instant.now()))
                        throw UserError("Escolha uma data e hora futuras.")
                    val choices = calendars()
                    if (choices.isEmpty()) confirmAppointment(appointment, null)
                    else agendaSelection = appointment to choices
                }
                else -> error("Comando inesperado")
            }
        }
    }

    fun review(verified: Boolean = false) {
        val text = draft.trim()
        when (visualCommand(text)) {
            "camera" -> { draft = ""; visual.startCamera(); return }
            "screen" -> { draft = ""; visual.startScreen(); return }
        }
        val command = parseCommand(text)
        if (containsSecret(text)) {
            notice = "Por segurança, remova senhas, tokens e códigos do pedido."
            return
        }
        ToolRouter.local(text,command)?.let { reviewPlan(it,command,verified); return }
        if (command == Command.Notifications && !listenerGranted()) {
            offerAccess("NOTIFICATION_ACCESS", "Ative Ler notificações na Central de Acessos.")
            return
        }
        if (command is Command.Playback && !listenerGranted()) {
            offerAccess("NOTIFICATION_ACCESS","Ative Ler notificações para controlar a sessão do Spotify.")
            return
        }
        if (command == Command.Invalid) {
            notice = "Confira o pedido. Exemplos em Permissões. Para clima, diga a cidade. Para ligação ou SMS, use o número."
            return
        }
        if (command == Command.Chat && config.origin.isBlank()) {
            notice = "Para conversar com a IA, informe o Worker e o token em Ajustes."
            return
        }
        if (command is Command.Conversation || command is Command.Event) {
            prepare(command)
            return
        }
        val detail = when (command) {
            Command.Chat -> "Enviar para " + config.provider + " via " + config.origin + " com a personalidade configurada?\n\n" + text
            Command.Notifications -> "Exibir até oito notificações recentes nesta tela? O conteúdo não vai para a IA nem para o histórico."
            is Command.Remind -> "Depois de " + command.minutes + " min • " + command.note
            is Command.News -> "Consultar o Google Notícias sobre " + command.topic.ifBlank { "as manchetes gerais" } +
                "? Vou verificar até três manchetes das últimas 24 horas."
            is Command.Alarm -> "Solicitar ao Relógio um alarme para %02d:%02d".format(command.hour, command.minute)
            else -> text
        }
        val action = Confirmation(command.label, detail, offerSummary = command is Command.News && config.origin.isNotBlank()) { history ->
            permission(command.permission()) {
                runTask(command.label) {
                    if (getSystemService(KeyguardManager::class.java).isDeviceLocked)
                        throw UserError("Desbloqueie o aparelho.")
                    stopSpeech()
                    store.log("audit", command.label + if (command.direct(config.provider)) " • direto" else " • autorizado")
                    when (command) {
                        Command.Chat -> {
                            val routed = withContext(Dispatchers.IO) {
                                val recent = if (history) {
                                    entries(Page.CHAT).firstOrNull()
                                        ?: throw UserError("Não foi possível ler o histórico. Tente enviar sem incluí-lo.")
                                } else emptyList()
                                planOrChat(config, text, recent)
                            }
                            if (routed.calls.isNotEmpty()) {
                                reviewPlan(routed.calls, command)
                                return@runTask
                            }
                            val reply = routed.answer
                            store.log("user", text)
                            store.log("assistant", reply)
                            if (config.speak) say(reply)
                        }
                        is Command.Weather -> {
                            val result = store.weatherReport(command)
                            if (config.speak) say(result)
                        }
                        is Command.News -> {
                            val result = briefing(command, config, history)
                            store.log("local", result.screen)
                            if (config.speak) say(result.voice)
                        }
                        Command.Recall -> page = Page.MEMORY
                        Command.Notifications -> sensitive = execute(command, store)
                        else -> {
                            val result = execute(command, store)
                            store.log("local", result)
                            if (config.speak) say(result, localOnly = command == Command.Device || command == Command.Network)
                        }
                    }
                    draft = ""
                    audit(command.label + " • concluído")
                }
            }
        }
        if (command.direct(config.provider) || (verified && command is Command.Torch)) {
            val include = command == Command.Chat && nextHistory
            nextHistory = false
            action.perform(include)
        } else pending = action
    }
}
