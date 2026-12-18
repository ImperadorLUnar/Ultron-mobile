package br.dev.ultron

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val accessOptions = linkedMapOf(
    Manifest.permission.RECORD_AUDIO to "Microfone",
    Manifest.permission.POST_NOTIFICATIONS to "Exibir notificações",
    Manifest.permission.CAMERA to "Câmera para lanterna",
    Manifest.permission.READ_CALENDAR to "Listar calendários",
    Manifest.permission.WRITE_CALENDAR to "Salvar eventos"
)

@Composable
fun GuidedAccess(app: MainActivity) = with(app) {
    val missing = remember(accessRevision) { accessOptions.filterKeys {
        checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
    } }
    val selected = remember { mutableStateListOf<String>().apply { addAll(missing.keys) } }
    var listener by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = { guided = false }, title = { Text("Configurar acessos") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Escolha os acessos. O Android confirma cada grupo. Você pode recusar ou revogar depois.")
                for ((name, title) in missing) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(name in selected, { if (it) selected.add(name) else selected.remove(name) })
                        Text(title)
                    }
                }
                if (!listenerGranted()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(listener, { listener = it })
                        Text("Abrir acesso especial a notificações")
                    }
                    Text("Esse acesso permite ler notificações de todos os apps, responder no WhatsApp e controlar sessões de mídia.", fontSize = 14.sp)
                }
                if (missing.isEmpty() && listenerGranted()) Text("Todos os acessos disponíveis já estão autorizados.")
            }
        },
        confirmButton = { Button({ guided = false; configureAccess(selected.toList(), listener) }) { Text("Continuar") } },
        dismissButton = { TextButton({ guided = false }) { Text("Cancelar") } })
}

@Composable
fun ChooseCalendar(app: MainActivity) = with(app) {
    agendaSelection?.let { (event, options) ->
        AlertDialog(onDismissRequest = { agendaSelection = null }, title = { Text("Escolha a agenda") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    options.forEach { option ->
                        OutlinedButton({ confirmAppointment(event, option) }, Modifier.fillMaxWidth()) {
                            Text(option.name + "\n" + option.account)
                        }
                    }
                    TextButton({ confirmAppointment(event, null) }) { Text("Usar editor do Android") }
                }
            },
            confirmButton = { TextButton({ agendaSelection = null; audit("Criar evento • cancelado") }) { Text("Cancelar") } })
    }
}

@Composable
fun ContactAccess(app: MainActivity) = with(app) {
    val idle = status.isEmpty()
    var expanded by remember { mutableStateOf(false) }
    OutlinedButton({ expanded = !expanded }, Modifier.fillMaxWidth(), enabled = idle) {
        Text("WhatsApp • contatos autorizados (${contacts.size})")
    }
    if (expanded) {
        Text("Escolha um número ou digite abaixo. Use um apelido fácil de pronunciar. O cadastro fica cifrado neste aparelho.")
        TextButton({ pickPhone() }, enabled = idle) { Text("Escolher nos contatos") }
        OutlinedTextField(alias, { alias = it.take(60) }, Modifier.fillMaxWidth(), label = { Text("Nome para chamar") }, singleLine = true)
        OutlinedTextField(phone, { phone = it.take(50) }, Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true,
            label = { Text("Número com DDD ou + e código do país") })
        Button({ contact() }, enabled = idle && phone.isNotBlank() && alias.isNotBlank()) { Text("Autorizar contato") }
        contacts.forEach { (name, number) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$name • +$number", Modifier.weight(1f))
                TextButton({ contact(name) }, enabled = idle) { Text("Remover") }
            }
        }
        Text("Para responder a uma notificação, use o nome exato que aparece nela. A autorização é confirmada por mensagem.")
    }
}

@Composable
fun IntegrationMenu(app: MainActivity) = with(app) {
    var menu by remember { mutableStateOf(false) }
    TextButton({ menu = true }, enabled = status.isEmpty()) { Text("Apps") }
    if (menu) AlertDialog(onDismissRequest = { menu = false }, title = { Text("Aplicativos e comandos") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Toque para preencher o campo. Edite os exemplos antes de enviar.")
                for ((name, example) in listOf(
                    "Abrir WhatsApp" to "Abra o WhatsApp",
                    "Conversa autorizada" to "Abra a conversa com Ana no WhatsApp",
                    "Mensagem no WhatsApp" to "WhatsApp para Ana: Cheguei!",
                    "Responder notificação" to "Responda a Ana dizendo Estou a caminho.",
                    "Tocar no Spotify" to "Toque Imagine de John Lennon no Spotify",
                    "Pesquisa no Spotify" to "Pesquise jazz no Spotify",
                    "Pausar Spotify" to "Pausar música",
                    "Próxima faixa" to "Próxima música",
                    "Pesquisar no YouTube" to "Pesquise violão no YouTube",
                    "Pesquisar no Google" to "Pesquise parques no Google",
                    "Notícias" to "Resuma as notícias sobre ciência",
                    "Agenda" to "Evento Dentista amanhã às 14:30",
                    "Alarme" to "Alarme 07:30",
                    "Volume" to "Volume 40%",
                    "Conexão" to "Status da internet",
                    "Internet" to "Configurar internet",
                    "Bluetooth" to "Configurar Bluetooth",
                    "Aparelho" to "Informações do celular"
                )) {
                    TextButton({ draft = example; menu = false }) { Text(name) }
                }
            }
        }, confirmButton = { TextButton({ menu = false }) { Text("Fechar") } })
}
