package br.dev.ultron

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.DateFormat
import java.util.Date
import kotlin.math.*

private val mint = Color(0xFF6AF4D9)
private val panel = Color(0xFF101E32)
private val dim = Color(0xFFA0B7C4)
private val bg = Color(0xFF060B16)

@Composable
private fun Core(app: MainActivity, modifier: Modifier) {
    val phase by UltronWakeWordService.phase.collectAsStateWithLifecycle()
    val busy = app.status.isNotEmpty() || phase !in setOf(ListeningState.IDLE,ListeningState.LISTENING_HOTWORD)
    val rotation by rememberInfiniteTransition(label = "core").animateFloat(
        0f, 360f, infiniteRepeatable(tween(12000, easing = LinearEasing)), label = "orbit")
    val wakeLevel by UltronWakeWordService.level.collectAsStateWithLifecycle()
    val level by animateFloatAsState(max(wakeLevel,app.amplitude), tween(80), label = "microphone")
    Canvas(modifier) {
        val r = size.minDimension * .39f
        val pulse = sin(rotation * PI / 180 * if (busy || app.speaking) 12 else 3).toFloat()
        val color = if (busy && app.status != "Ouvindo") Color(0xFF82AAFF) else mint
        val radius = r * (.48f + pulse * .04f + .28f * level)
        drawCircle(Brush.radialGradient(listOf(color.copy(.42f), Color.Transparent), center, r * 1.3f))
        drawCircle(color.copy(.26f), r, style = Stroke(1.dp.toPx()))
        repeat(72) { i ->
            rotate(5f * i) {
                drawLine(color.copy(if (i % 6 == 0) .7f else .25f),
                    center - Offset(0f,r*1.07f), center - Offset(0f,r*(if (i % 6 == 0) 1.16f else 1.1f)), 1.dp.toPx())
            }
        }
        repeat(3) { ring ->
            val outer = r * (.94f - ring * .071f)
            val speed = if (busy) 4 else 1
            val angle = rotation * speed * (if (ring == 1) -1 else 1)
            repeat(3) {
                drawArc(color.copy(.78f - ring * .2f), angle + 120 * it + 36 * ring, 82f, false,
                    center - Offset(outer, outer), androidx.compose.ui.geometry.Size(outer*2,outer*2),
                    style = Stroke((2f - ring * .4f).dp.toPx(), cap = StrokeCap.Round))
            }
        }
        repeat(12) {
            rotate(-rotation + it * 15f) {
                drawOval(color.copy(.34f), center - Offset(radius, radius*.63f),
                    androidx.compose.ui.geometry.Size(radius*2, radius*1.26f), style = Stroke(1.dp.toPx()))
            }
        }
        drawCircle(Brush.radialGradient(listOf(Color.White, color, Color.Transparent), center, radius*.68f),radius*.68f)
    }
}

@Composable
fun UltronScreen(app: MainActivity) = with(app) {
    MaterialTheme(colorScheme = darkColorScheme(primary = mint, onPrimary = bg,
        background = bg, surface = panel, surfaceContainerHigh = panel, onSurface = Color.White)) {
        val idle = status.isEmpty()
        val listening by UltronWakeWordService.state.collectAsStateWithLifecycle()
        LaunchedEffect(listening, draft.isEmpty()) { checkReview() }
        fun go(destination: Page) {
            if (idle) {
                notice = ""
                correction = null
                if (page == Page.VOICE) samples.clear()
                if (page == Page.ACCESS) wakeSamples.clear()
                page = destination
            }
        }
        BackHandler(page != Page.CHAT) { go(Page.CHAT) }
        Surface(Modifier.fillMaxSize(), color = bg) {
            Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 18.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("ULTRON", color = mint, letterSpacing = 4.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    if (page == Page.CHAT) {
                        IntegrationMenu(app)
                        TextButton({ go(Page.AUDIT) }, enabled = idle) { Text("Registro") }
                        TextButton({ go(Page.SETTINGS) }, enabled = idle) { Text("Ajustes") }
                    } else TextButton({ go(Page.CHAT) }, enabled = idle) { Text("Voltar") }
                }
                if (notice.isNotEmpty()) Text(notice, color = Color(0xFFFFCC93), fontSize = 14.sp,
                    modifier = Modifier.padding(bottom = 8.dp))
                Correction(app)
                VisionPanel(app)
                when (page) {
                    Page.ACCESS -> Access(app, listening)
                    Page.SETTINGS -> Settings(app)
                    Page.VOICE -> VoiceSetup(app)
                    else -> {
                        val flow = remember(page) { entries(page) }
                        val rows by key(page) { flow.collectAsStateWithLifecycle(initialValue = emptyList()) }
                        val chat = page == Page.CHAT
                        if (chat) {
                            BoxWithConstraints(Modifier.weight(if (rows.isEmpty()) .9f else .42f).fillMaxWidth()) {
                                Core(app, Modifier.align(Alignment.Center).size(minOf(280.dp, maxHeight)))
                            }
                            VoiceTrace(app)
                            Text(status.ifEmpty {
                                if (speaking) "Falando" else if (config.origin.isBlank()) "Modo local" else config.provider
                            }.uppercase(), color = mint, fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                                letterSpacing = 2.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                        } else Text(if (page == Page.AUDIT) "Registro de ações" else "Memórias locais", fontSize = 23.sp)
                        val list = rememberLazyListState()
                        LaunchedEffect(rows.firstOrNull()?.id, page) { list.scrollToItem(0) }
                        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, reverseLayout = chat,
                            contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (rows.isEmpty()) item {
                                if (chat) {
                                    Text("O que deseja consultar?", fontSize = 23.sp, fontWeight = FontWeight.Medium)

                                    listOf("Uso da RAM", "Uso do armazenamento", "Clima atual").forEach {
                                        SuggestionChip({ draft = it }, { Text(it) }, enabled = idle)
                                        Spacer(Modifier.height(2.dp))
                                    }
                                } else Text("Nenhum registro.", color = dim)
                            }
                            items(rows, key = { it.id }) { entry ->
                                val mine = entry.kind == "user"
                                Column(Modifier.fillMaxWidth().padding(start = if (mine) 38.dp else 0.dp,
                                    end = if (mine) 0.dp else 14.dp)
                                    .border(1.dp,if(mine) mint.copy(.23f) else Color(0xFF233854),RoundedCornerShape(18.dp))
                                    .background(if (mine) Color(0xFF133A40) else panel, RoundedCornerShape(18.dp)).padding(14.dp)) {
                                    Text(when (entry.kind) {
                                        "user" -> "VOCÊ"
                                        "assistant" -> "ULTRON"
                                        "local" -> "ANDROID"
                                        else -> DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(entry.at))
                                    }, color = if (mine) dim else mint, fontSize = 11.sp, letterSpacing = 1.sp)
                                    ResultBody(entry)
                                    if (entry.kind == "memory") TextButton({
                                        draft = ("Considere esta memória: " + entry.body + "\n").take(3000)
                                        go(Page.CHAT)
                                    }) { Text("Usar no rascunho") }
                                }
                            }
                        }
                        if (chat) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                TextButton({ go(Page.ACCESS) }, enabled = idle) { Text("Permissões") }
                                var menu by remember { mutableStateOf(false) }
                                Box {
                                    TextButton({ menu = true },enabled=idle) { Text("Visão") }
                                    DropdownMenu(expanded=menu,onDismissRequest={ menu = false }) {
                                        DropdownMenuItem(text={ Text("Ver pela câmera") },onClick={ menu=false; visual.startCamera() })
                                        DropdownMenuItem(text={ Text("Compartilhar tela • 6 s") },onClick={ menu=false; visual.startScreen() })
                                    }
                                }
                                Spacer(Modifier.weight(1f))
                                if (config.provider == "gemini" && config.origin.isNotEmpty()) {
                                    Checkbox(nextHistory, { nextHistory = it }, enabled = idle)
                                    Text("Histórico", fontSize = 13.sp)
                                }
                            }
                            if (listening.isNotEmpty()) Text(listening, color = mint, fontSize = 13.sp)
                            OutlinedTextField(draft, { draft = it.take(3000) }, Modifier.fillMaxWidth(), enabled = idle,
                                placeholder = { Text("Mensagem ou comando") }, maxLines = 3, shape = RoundedCornerShape(18.dp))
                            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                OutlinedButton({ if (speaking) stopSpeech() else listen(false) }, enabled = idle) {
                                    Text(if (speaking) "Parar" else "Falar")
                                }
                                TextButton({ go(Page.MEMORY) }, enabled = idle) { Text("Memórias") }
                                Button({ review() }, enabled = idle && draft.isNotBlank()) { Text("Enviar") }
                            }
                        }
                    }
                }
            }
        }
        if (guided) GuidedAccess(app)
        ChooseCalendar(app)
        pending?.let { action ->
            var includeHistory by remember(action) { mutableStateOf(action.offerSummary) }
            fun cancel() { stopSpeech(); pending = null; audit(action.title + " • cancelado") }
            AlertDialog(onDismissRequest = { cancel() }, title = { Text(action.title) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text(action.detail)
                        if (action.offerSummary) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(includeHistory, { includeHistory = it })
                                Text("Resumir manchetes com ${config.provider}. Apenas títulos, fontes e horários vão à IA.")
                            }
                        }
                        if (action.title == Command.Chat.label) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(includeHistory, { includeHistory = it })
                                Text("Incluir até 6 mensagens anteriores da IA e do usuário")
                            }
                        }
                    }
                },
                confirmButton = { Button({ pending = null; action.perform(includeHistory) }) { Text("Confirmar") } },
                dismissButton = { TextButton({ cancel() }) { Text("Cancelar") } })
        }
        if (screenPreview.isNotBlank()) AlertDialog(
            onDismissRequest = { stopSpeech(); screenPreview = "" },
            title = { Text("Trecho da tela") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(screenPreview)
                    TextButton({ say(screenPreview,true) }) { Text("Ouvir localmente") }
                    if (config.provider == "gemini" && config.origin.isNotBlank())
                        TextButton({ stopSpeech(); reviewSummary() }) { Text("Revisar envio para resumo com Gemini") }
                }
            },
            confirmButton = { TextButton({ stopSpeech(); screenPreview = "" }) { Text("Fechar") } })
        if (sensitive.isNotBlank()) AlertDialog(onDismissRequest = { stopSpeech(); sensitive = "" },
            title = { Text("Consulta privada") }, text = { Text(sensitive, Modifier.verticalScroll(rememberScrollState())) },
            dismissButton = { TextButton({ if (speaking) stopSpeech() else say(sensitive, localOnly = true) }) { Text(if (speaking) "Parar" else "Ouvir localmente") } },
            confirmButton = { TextButton({ stopSpeech(); sensitive = "" }) { Text("Fechar") } })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Settings(app: MainActivity) = with(app) {
    var p by remember(config) { mutableStateOf(config) }
    val idle = status.isEmpty()
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Ajustes", fontSize = 26.sp)
        Text("Use apenas seu próprio Worker HTTPS. As chaves de IA ficam na Cloudflare.", color = dim)
        OutlinedTextField(p.origin, { p = p.copy(origin = it.trim(), token = "") }, Modifier.fillMaxWidth(),
            singleLine = true, label = { Text("URL do Worker") }, placeholder = { Text("https://…workers.dev") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        OutlinedTextField(p.token, { p = p.copy(token = it.trim()) }, Modifier.fillMaxWidth(), singleLine = true,
            visualTransformation = PasswordVisualTransformation(), label = { Text("Token do Worker") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((id, name) in listOf("nvidia" to "Nemotron", "openrouter" to "OpenRouter", "gemini" to "Gemini")) {
                FilterChip(p.provider == id, { p = p.copy(provider = id) }, { Text(name) })
            }
        }
        if (p.provider == "gemini") {
            Text("GEMINI_API_KEY no Worker. Perguntas são enviadas direto. Histórico inclui até 6 mensagens.", color = dim)
        }
        OutlinedTextField(p.personality, { p = p.copy(personality = it.take(500)) }, Modifier.fillMaxWidth(),
            label = { Text("Personalidade da IA") }, maxLines = 5)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Ouvir respostas em pt-BR", Modifier.weight(1f))
            Switch(p.speak, { p = p.copy(speak = it) })
        }
        Button({ configure(p) }, enabled = idle, modifier = Modifier.fillMaxWidth()) { Text("Salvar ajustes") }
        if (p.speak) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Voz Ultron • Fish Audio", Modifier.weight(1f))
                Switch(p.fish, { p = p.copy(fish = it) })
            }
            Text("A Fish Audio recebe as respostas, incluindo dados de bateria, RAM, brilho e clima. Em caso de falha, a resposta fica em texto. Dados privados usam voz local. Salve acima.", color = dim)
            OutlinedButton({ say("Olá. Ultron pronto para receber seus comandos.") }, enabled = idle && p == config) {
                Text("Testar voz salva")
            }
        }
        HorizontalDivider()
        OutlinedButton({ notice = ""; page = Page.VOICE }, enabled = idle) {
            Text(if (enrolled) "Voz do proprietário • ativa" else "Cadastrar minha voz")
        }
        Text("Comandos locais", color = mint)
        Text("Abra Calculadora\nLigar a lanterna / Desligar a lanterna\nAlarme 07:30\nLembrete em 15 min beber água\nLer notificações\nMemorize meu café favorito\nMinhas memórias", color = dim)
        TextButton({ erase() }, enabled = idle) { Text("Apagar conversas e memórias", color = Color(0xFFFFAB91)) }
        Text("WeSpeaker • VoxCeleb ResNet34 LM • CC BY 4.0\nAdaptação de OpenUltron • Apache 2.0", color = dim, fontSize = 12.sp)
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun VoiceSetup(app: MainActivity) = with(app) {
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Voz do proprietário", fontSize = 24.sp)
        Core(app, Modifier.size(170.dp).align(Alignment.CenterHorizontally))
        Text("O perfil cifrado fica no aparelho. A verificação só filtra pedidos de voz. Gravações podem enganá-la. Mantenha o bloqueio de tela ativo.", color = dim)
        if (enrolled) {
            Text("Verificação ativada", color = mint)
            OutlinedButton({ forgetVoice() }, enabled = status.isEmpty()) { Text("Excluir perfil de voz") }
        } else {
            Text("Em um lugar silencioso, toque em gravar e leia a frase até o fim. Aguarde uma pausa para encerrar.")
            val sentences = listOf("Ultron, como vai ser o meu dia amanhã?", "Quero organizar meus lembretes para a próxima semana.", "Vamos começar uma conversa em português do Brasil.")
            Text(sentences[samples.size], color = mint, fontSize = 20.sp)
            Button({ listen(true) }, enabled = status.isEmpty()) {
                Text(status.ifBlank { "Gravar amostra " + (samples.size+1) + " de 3" })
            }
        }
    }
}

@Composable
private fun Access(app: MainActivity, listening: String) = with(app) {
    val idle = status.isEmpty()
    val running = listening.isNotEmpty()
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Central de Acessos do Ultron", fontSize = 24.sp)
        Text("Ative apenas o que quiser usar. O Android controla cada acesso.", color = dim)
        Button({ guided = true }, enabled = idle, modifier = Modifier.fillMaxWidth()) { Text("Configurar acessos") }
        if (wakeReady) ListeningButton(app,running)
        AccessButtons(app)
        AliasPanel(app)
        ContactAccess(app)
        Text("Internet, abertura de apps, volume e alarmes não exigem autorização adicional. Acesso às notificações permite responder no WhatsApp e controlar o Spotify.", color = dim)
        TextButton({ openSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }) {
            Text("Gerenciar acessos no Android")
        }
        HorizontalDivider()
        Text("Chamar em segundo plano", color = mint, fontSize = 20.sp)
        Text("Com o perfil cadastrado e o aparelho desbloqueado, sua voz autoriza abertura de apps, brilho, volume e lanterna. Gravações podem enganar o reconhecimento.", color=dim)
        Text("Grave apenas “Ultron” três vezes, no mesmo tom. Inicie a escuta, diga Ultron, faça uma pausa e aguarde o sinal antes do pedido.", color = dim)
        Text("O microfone permanece ativo com notificação e consome bateria. Pode haver ativações por engano. Pare pela notificação. Após reiniciar ou forçar parada, ative aqui novamente.", color = dim)
        Text("Hora, bateria e tela funcionam bloqueadas. O clima envia a cidade ao Open-Meteo. Notícias exigem revisão. Gemini direto em segundo plano exige voz cadastrada e tela desbloqueada. Outros pedidos ficam para revisão por 60 segundos.", color = dim)
        if (!wakeReady) {
            Button({ trainWake() }, enabled = idle && !running) {
                Text(status.ifEmpty { "Gravar Ultron • ${wakeSamples.size + 1} de 3" })
            }
        } else {
            if (running) Text(listening, color = mint)
            if (running) OutlinedButton({ wakeToggle() }, enabled = idle) { Text("Desligar serviço") }
            if (!running) TextButton({ eraseWake() }, enabled = idle) { Text("Apagar amostras de Ultron") }
        }
        OutlinedButton({ page = Page.VOICE }, enabled = idle && !running) {
            Text(if (enrolled) "Voz do proprietário • ativa" else "Cadastrar minha voz")
        }
        HorizontalDivider()
        Text("Comandos", color = mint)
        Text("Brilho 25%\nAumenta 2 pontos\nBateria e RAM\nOnde estou?\nPesquise na web energia solar\nLeia a tela do YouTube\nAbra o mensageiro\nResponda a Ana dizendo cheguei\nToque Imagine no Spotify\nPesquise vídeos de jazz\nEvento Dentista amanhã às duas e meia\nQue horas são?\nComo está a bateria?\nAcenda a tela\nEspaço livre\nClima em Salvador\nNotícias sobre tecnologia\nAbra Calculadora\nLeia minhas notificações\nLigue para 11999999999\nSMS para 11999999999 dizendo cheguei", color = dim)
        Text("Diga o número dígito por dígito. Confirme no telefone ou no app de SMS. Abrir apps e consultar bateria não exigem acesso especial. Clima por cidade brasileira via Open-Meteo. Manchetes via Google Notícias.", color = dim)
        Spacer(Modifier.height(12.dp))
    }
}
