package br.dev.ultron

import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

data class Approval(val call: ToolCall, val reply: ReplyTarget? = null, val number: String? = null,
                    val created: Long = SystemClock.elapsedRealtime())

class DeviceActionExecutor(private val context: Context, private val web: WebSearchProvider) {
    private val controls = DeviceControls(context)
    private val app get() = context as? MainActivity
    private val store = Store.get(context)
    private val registry: Map<String, suspend (ToolCall, Approval?) -> ToolResult> = mapOf(
        "get_device_status" to { c, _ -> controls.status(c.text("category")) },
        "set_brightness" to { c, _ -> controls.brightness(c) },
        "set_volume" to { c, _ -> controls.volume(c) },
        "get_current_location" to { _, _ -> foreground().locate() },
        "web_search" to { c, _ -> web.search(c.text("query")) },
        "open_app" to { c, _ -> launch(c.text("app_name")) },
        "send_message" to { c, approval -> send(c,requireNotNull(approval)) },
        "interact_with_app" to { c, _ -> assisted(c,c.text("app_name")) }
    )

    private fun foreground(): MainActivity = app?.takeIf {
        it.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
    } ?: throw UserError("Abra o Ultron para concluir a ação.")

    suspend fun execute(call: ToolCall, approval: Approval? = null): ToolResult {
        if (!call.valid()) return failure("INVALID","Parâmetros inválidos.")
        val locked = context.getSystemService(KeyguardManager::class.java).isDeviceLocked
        if (locked && !(call.readOnly && call.text("category") == "battery"))
            return failure("LOCKED","Desbloqueie o aparelho para continuar.")
        if (!call.readOnly && (approval?.call != call || SystemClock.elapsedRealtime() - approval.created !in 0..90_000L))
            return ToolResult("confirmation_required",call.preview())
        val result = try {
            store.log("audit",call.name + if (call.readOnly) " • consulta" else " • autorizado")
            if (!call.readOnly) foreground()
            if (!call.readOnly && context.getSystemService(KeyguardManager::class.java).isDeviceLocked)
                throw UserError("Desbloqueie o aparelho.")
            registry.getValue(call.name)(call,approval)
        } catch (e: CancellationException) { throw e }
        catch (e: UserError) { failure("UNAVAILABLE",e.message.orEmpty()) }
        catch (_: SecurityException) { failure("DENIED","O Android negou a permissão. Revise a Central de Acessos.") }
        catch (_: Exception) { failure("FAILED","A ferramenta não respondeu. Revise as permissões e tente novamente.") }
        runCatching { store.log("audit",call.name + " • " + (result.error ?: result.status)) }
        return result
    }

    private suspend fun launch(name: String): ToolResult {
        val activity = foreground()
        val pm = context.packageManager
        val alias = Target.find(name)?.appId ?: ScreenPolicy.resolve(name)
        val list = withContext(Dispatchers.IO) {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
                .filter { it.enabled && it.packageName != context.packageName }
                .map { pm.getApplicationLabel(it).toString() to it.packageName }
                .map { it to if (it.second == alias) -1 else distance(name, it.first) }.sortedBy { it.second }.map { it.first }
                .asSequence().filter { pm.getLaunchIntentForPackage(it.second) != null }.take(5).toList()
        }
        val matches = list.filter { normalized(it.first) == normalized(name) }
        val choice = list.firstOrNull { it.second == alias } ?: matches.singleOrNull()
        if (choice == null) {
            val names = list.map { it.first }.distinct()
            val reason = if (matches.size > 1) "Há nomes repetidos." else "Não encontrei esse aplicativo."
            return ToolResult("error",reason + if (names.isEmpty()) "" else " Sugestões: " + names.joinToString(),
                JSONObject().put("suggestions",JSONArray(names)), "APP_NOT_FOUND")
        }
        val intent = pm.getLaunchIntentForPackage(choice.second)
        return if (intent != null && activity == foreground() && activity.tryOpen(intent)) success("Abertura solicitada.")
            else failure("APP_UNAVAILABLE","O Android não conseguiu abrir o aplicativo.")
    }

    private suspend fun send(c: ToolCall, approval: Approval): ToolResult {
        val activity = foreground()
        val text = c.text("text")
        val target = c.text("target_app")
        if (target == "sms") {
            val phone = phoneNumber(c.text("contact_name")) ?: return failure("NUMBER","Informe o número com DDD.")
            return success(activity.execute(Command.Sms(phone,text),store))
        }
        if (target == "whatsapp") {
            approval.reply?.let { return success(activity.replyToNotification(it,text)) }
            approval.number?.let { return success(activity.openConversation(it,text)) }
        }
        return assisted(c,target)
    }

    private suspend fun assisted(c: ToolCall, name: String): ToolResult {
        val pkg = ScreenPolicy.resolve(name)
        if (pkg == null || !ScreenPolicy.allowed(pkg,context.blockedApps()))
            return failure("BLOCKED","Acessibilidade bloqueada para este aplicativo.")
        val service = UltronAccessibilityService.current
            ?: return failure("ACCESSIBILITY","Ative a acessibilidade do Ultron para usar esta ação.")
        val activity = foreground()
        if (c.name == "send_message") {
            val launch = context.packageManager.getLaunchIntentForPackage(pkg)
            if (launch == null || !activity.tryOpen(launch)) return failure("APP_UNAVAILABLE","App indisponível.")
        } else if (!activity.moveTaskToBack(true)) {
            return failure("WINDOW","Deixe o aplicativo desejado atrás do Ultron e tente novamente.")
        }
        delay(400)
        return service.performApproved(pkg,c)
    }
}

internal fun distance(a: String, b: String): Int {
    val x = normalized(a).take(80)
    val y = normalized(b).take(80)
    var previous = IntArray(y.length + 1) { it }
    for (i in x.indices) {
        val row = IntArray(y.length+1)
        row[0] = i+1
        for (j in y.indices) row[j+1] = minOf(row[j]+1, previous[j+1]+1, previous[j]+if (x[i] == y[j]) 0 else 1)
        previous = row
    }
    return previous.last()
}
