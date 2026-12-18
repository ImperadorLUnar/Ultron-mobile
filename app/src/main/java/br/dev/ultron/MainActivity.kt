package br.dev.ultron

import android.Manifest
import android.app.KeyguardManager
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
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
import java.util.Locale

enum class Page { CHAT, SETTINGS, AUDIT, MEMORY, VOICE }
data class Confirmation(val title: String, val detail: String, val perform: (Boolean) -> Unit)

class MainActivity : ComponentActivity() {
    val store by lazy { Store.get(this) }
    var config by mutableStateOf(Preferences())
    var page by mutableStateOf(Page.CHAT)
    var draft by mutableStateOf("")
    var notice by mutableStateOf("")
    var status by mutableStateOf("")
    var amplitude by mutableFloatStateOf(0f)
    var speaking by mutableStateOf(false)
    var pending by mutableStateOf<Confirmation?>(null)
    var sensitive by mutableStateOf("")
    var samples = mutableStateListOf<FloatArray>()
    var enrolled by mutableStateOf(false)

    private var micJob: Job? = null
    private var tts: TextToSpeech? = null
    private var voiceReady = false
    private var afterGrant: (() -> Unit)? = null
    private val request = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = afterGrant
        afterGrant = null
        if (granted) action?.invoke() else {
            notice = "Permissão negada. Ação cancelada."
            audit("Permissão negada")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        enrolled = store.enrolled()
        runTask("Carregando") { config = withContext(Dispatchers.IO) { store.settings() } }
        setContent { UltronScreen(this) }
        tts = TextToSpeech(this) { result ->
            if (result == TextToSpeech.SUCCESS) {
                val voice = tts?.voices?.firstOrNull {
                    it.locale == Locale.forLanguageTag("pt-BR") && !it.isNetworkConnectionRequired &&
                        !it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
                }
                voiceReady = voice != null && tts?.setVoice(voice) == TextToSpeech.SUCCESS
            }
        }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) { speaking = true }
            override fun onDone(id: String?) { speaking = false }
            @Deprecated("Android callback")
            override fun onError(id: String?) { speaking = false; notice = "Não consegui reproduzir o áudio." }
        })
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

    fun stopSpeech() { tts?.stop(); speaking = false }

    fun say(text: String) {
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        if (!voiceReady) { notice = "Instale uma voz local pt-BR para ouvir respostas."; return }
        stopSpeech()
        text.chunked(TextToSpeech.getMaxSpeechInputLength()).forEachIndexed { index, part ->
            if (tts?.speak(part, TextToSpeech.QUEUE_ADD, null, "fala-" + index) != TextToSpeech.SUCCESS)
                notice = "Falha na síntese de voz."
        }
    }

    override fun onStop() {
        micJob?.cancel()
        sensitive = ""
        stopSpeech()
        super.onStop()
    }

    override fun onDestroy() { tts?.shutdown(); super.onDestroy() }

    fun audit(message: String) {
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { store.log("audit", message) }.onFailure { notice = "Falha ao registrar ação." }
        }
    }

    private fun permission(name: String?, action: () -> Unit) {
        if (name == null || checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED) action()
        else { afterGrant = action; request.launch(name) }
    }

    private fun runTask(label: String, block: suspend () -> Unit): Job = lifecycleScope.launch {
        notice = ""
        status = label
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            notice = if (e is UserError) e.message.orEmpty() else "Falha em “$label”. Confira a conexão, permissões e serviços."
            if (label == Command.Chat.label && e is UserError) {
                audit("$label • falha • $notice")
            } else {
                audit("$label • falha")
            }
        } finally { status = "" }
    }

    fun configure(p: Preferences) {
        if ((p.origin.isNotEmpty() || p.token.isNotEmpty()) &&
            (!validOrigin(p.origin) || !p.token.matches(Regex("[!-~]{32,512}")))) {
            notice = "Use uma origem HTTPS e token de 32 a 512 caracteres sem espaços."
            return
        }
        pending = Confirmation("Salvar configurações?", p.origin.ifEmpty { "Modo local" }) {
            runTask("Configuração") {
                withContext(Dispatchers.IO) { store.save(p) }
                config = p
                audit("Configuração salva")
                page = Page.CHAT
            }
        }
    }

    fun erase() {
        pending = Confirmation("Apagar conversas e memórias?", "Mantém o registro de ações, o perfil de voz e os lembretes agendados.") {
            runTask("Limpeza") {
                store.dao.clearPersonal()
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
                val audio = record { amplitude = it }
                try {
                    status = "Processando"
                    withContext(Dispatchers.Default) {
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
                    }
                    if (!enroll) {
                        draft = transcribe(this@MainActivity, audio).take(3000)
                        status = ""
                        review()
                    }
                } finally { audio.fill(0) }
            }
        }
    }

    fun review() {
        val text = draft.trim()
        val command = parseCommand(text)
        if (command == Command.Invalid) {
            notice = "Revise o comando. Exemplo: alarme 07:30 ou lembrete em 15 min beber água."
            return
        }
        if (command == Command.Chat && config.origin.isBlank()) {
            notice = "Para conversar com a IA, informe o Worker e o token em Ajustes."
            return
        }
        val detail = when (command) {
            Command.Chat -> "Enviar para " + config.provider + " via " + config.origin + " com a personalidade configurada?\n\n" + text
            Command.Notifications -> "Exibir até oito notificações recentes nesta tela? O conteúdo não vai para a IA nem para o histórico."
            is Command.Remind -> "Depois de " + command.minutes + " min • " + command.note
            is Command.Alarm -> "Abrir Relógio para configurar %02d:%02d".format(command.hour, command.minute)
            else -> text
        }
        pending = Confirmation(command.label, detail) { history ->
            permission(command.permission()) {
                runTask(command.label) {
                    if (getSystemService(KeyguardManager::class.java).isDeviceLocked)
                        throw UserError("Desbloqueie o aparelho.")
                    store.log("audit", command.label + " • autorizado")
                    when (command) {
                        Command.Chat -> {
                            val reply = withContext(Dispatchers.IO) {
                                val recent = if (history) {
                                    entries(Page.CHAT).firstOrNull()
                                        ?: throw UserError("Não foi possível ler o histórico. Tente enviar sem incluí-lo.")
                                } else emptyList()
                                chat(config, text, recent)
                            }
                            store.log("user", text)
                            store.log("assistant", reply)
                            if (config.speak) say(reply)
                        }
                        Command.Recall -> page = Page.MEMORY
                        Command.Notifications -> sensitive = execute(command, store)
                        else -> {
                            val result = execute(command, store)
                            store.log("local", result)
                            if (config.speak) say(result)
                        }
                    }
                    draft = ""
                    audit(command.label + " • concluído")
                }
            }
        }
    }
}
