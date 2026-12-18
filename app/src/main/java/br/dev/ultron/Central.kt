package br.dev.ultron

import android.Manifest.permission.*
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

private val MainActivity.packageUri get() = Uri.parse("package:$packageName")
fun MainActivity.markAsked(permission: String) {
    listenerPrefs().edit().putBoolean(permission,true).apply()
}

private fun MainActivity.blocked(permission: String) = !granted(permission) &&
    listenerPrefs().getBoolean(permission,false) && !shouldShowRequestPermissionRationale(permission)

fun MainActivity.fix(code: String) {
    correction = null
    when (code) {
        "LOCATION" -> if (blocked(ACCESS_COARSE_LOCATION)) fix("DENIED") else {
            markAsked(ACCESS_COARSE_LOCATION)
            locationRequest.launch(arrayOf(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION))
        }
        "GPS" -> openSettings(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        "NOTIFICATION_ACCESS" -> listenerSettings()
        "ACCESSIBILITY" -> openSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        "WRITE_SETTINGS" -> openSettings(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,packageUri))
        "DND" -> openSettings(Intent(Settings.ACTION_SOUND_SETTINGS))
        "POWER" -> openSettings(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,packageUri))
        "SEARCH" -> openSettings(Intent(Intent.ACTION_VIEW,searchUri(Target.GOOGLE,searchFallback)))
        else -> openSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,packageUri))
    }
}

@Composable
fun Correction(app: MainActivity) = with(app) {
    val code = correction
    if (code in listOf("LOCATION","GPS","NOTIFICATION_ACCESS","ACCESSIBILITY","WRITE_SETTINGS","DND","POWER","DENIED","SEARCH"))
        TextButton({ fix(requireNotNull(code)) }) {
            Text(if (code == "SEARCH") "Abrir pesquisa no navegador" else "Configurar acesso")
        }
}

@Composable
fun AccessButtons(app: MainActivity) = with(app) {
    LaunchedEffect(Unit) {
        while (true) { delay(2000); accessRevision++ }
    }
    val revision = accessRevision
    val idle = status.isEmpty()
    @Composable fun option(label: String, active: Boolean, denied: Boolean = false, click: () -> Unit) {
        val state = if (active) "Ativo" else if (denied) "Bloqueado" else "Pendente"
        OutlinedButton(click,Modifier.fillMaxWidth(),enabled=idle) { Text("$label • $state") }
    }
    for ((permission,label) in accessOptions) {
        val active = granted(permission)
        val denied = blocked(permission)
        option(label,active,denied) {
            if (denied || active) fix("DENIED") else access(permission)
        }
        if (permission == POST_NOTIFICATIONS) option("Ler notificações",listenerGranted()) { listenerSettings() }
    }
    val located = granted(ACCESS_COARSE_LOCATION)
    option(if (granted(ACCESS_FINE_LOCATION)) "Localização precisa" else "Localização aproximada",located,
        blocked(ACCESS_COARSE_LOCATION)) { fix(if (located) "DENIED" else "LOCATION") }
    option("Modificar configurações • brilho",Settings.System.canWrite(this)) { fix("WRITE_SETTINGS") }
    option("Acessibilidade",UltronAccessibilityService.current != null) { fix("ACCESSIBILITY") }
    Text("Se aparecer 'Configuração restrita', vá em Configurações → Apps → Ultron → menu de três pontos (⋮) → Permitir configurações restritas, e depois volte para ativar.")
    Text("Bloquear ações de acessibilidade nestes apps. Todos os demais já estão bloqueados.")
    val denied = remember(revision) { blockedApps() }
    for ((name,pkg) in ScreenPolicy.apps) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Checkbox(pkg in denied, { block ->
                listenerPrefs().edit().putStringSet("denied",if (block) denied + pkg else denied - pkg).apply()
                accessRevision++
            })
            Text(name)
        }
    }
    val unrestricted = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
    option("Bateria sem restrições", unrestricted) {
        if (unrestricted) openSettings(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) else fix("POWER")
    }
    Text("Realme UI • Em Bateria → Gerenciamento de bateria dos apps → Ultron, permita atividade em segundo plano. Os nomes variam conforme o modelo.")
}

@Composable
fun ListeningButton(app: MainActivity, running: Boolean) = with(app) {
    val paused by UltronWakeWordService.userPaused.collectAsStateWithLifecycle()
    Button({
        if (!running) wakeToggle()
        else runCatching { startService(Intent(this,UltronWakeWordService::class.java).setAction("TOGGLE")) }
            .onFailure { notice = "Abra o Ultron novamente para ativar a escuta." }
    }, Modifier.fillMaxWidth(), enabled=status.isEmpty()) {
        Text(if (!running) "Ativar escuta" else if (paused) "Retomar escuta" else "Pausar escuta")
    }
}
