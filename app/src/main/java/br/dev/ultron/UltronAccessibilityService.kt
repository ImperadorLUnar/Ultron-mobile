package br.dev.ultron

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo as Node
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

object ScreenPolicy {
    val apps = linkedMapOf("WhatsApp" to "com.whatsapp","Telegram" to "org.telegram.messenger",
        "YouTube" to "com.google.android.youtube","Spotify" to "com.spotify.music")
    fun resolve(name: String): String? = apps.entries.singleOrNull {
        normalized(name) == normalized(it.key) || Target.find(name)?.appId == it.value
    }?.value
    fun allowed(pkg: String, denied: Set<String>) = pkg in apps.values && pkg !in denied
    private val privateTerms = Regex("""\b(senha|password|pin|token|cvv|cartao|pix|login|codigo|verificacao|otp|pagamento|banco|transferencia|autenticacao|carteira|biometria|passwords|payments|bank|wallet)\b""")
    fun sensitive(s: String) = privateTerms.containsMatchIn(normalized(s)) || Regex("""\d{4,}""").containsMatchIn(s)
    fun safeClick(s: String) = normalized(s) in setOf("pesquisar","pesquisa","buscar","search","inicio",
        "biblioteca","sua biblioteca","reproduzir","pausar","play","pause","voltar","proxima","anterior",
        "conversas","inscricoes","shorts","explorar","musicas","videos","home")
}

fun Context.blockedApps(): Set<String> = listenerPrefs().getStringSet("denied",emptySet()).orEmpty().toSet()

// No event history. Inspect one foreground window only after a user-approved command.
class UltronAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile var current: UltronAccessibilityService? = null
            private set
    }
    override fun onServiceConnected() { current = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
    override fun onDestroy() { if (current === this) current = null; super.onDestroy() }

    private fun safeRoot(pkg: String): Node? {
        if (current !== this || !ScreenPolicy.allowed(pkg,blockedApps()) ||
            getSystemService(KeyguardManager::class.java).isDeviceLocked) return null
        return rootInActiveWindow?.takeIf { it.packageName?.toString() == pkg }
    }

    private fun nodes(pkg: String): List<Node>? {
        val root = safeRoot(pkg) ?: return null
        val queue = ArrayDeque<Node>()
        val visible = mutableListOf<Node>()
        queue.add(root)
        while (queue.isNotEmpty() && visible.size < 120) {
            val node = queue.removeFirst()
            if (node.packageName?.toString() != pkg || !node.isVisibleToUser) continue
            val variation = node.inputType and InputType.TYPE_MASK_VARIATION
            if (node.isPassword || variation in setOf(InputType.TYPE_TEXT_VARIATION_PASSWORD,
                    InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
                    InputType.TYPE_NUMBER_VARIATION_PASSWORD)) return null
            if (ScreenPolicy.sensitive(label(node))) return null
            visible.add(node)
            for (i in 0 until minOf(node.childCount,120 - visible.size - queue.size))
                node.getChild(i)?.let(queue::addLast)
        }
        return visible
    }

    private fun label(node: Node) = listOf(node.text,node.contentDescription,node.hintText)
        .firstOrNull { !it.isNullOrBlank() }?.toString()?.take(160).orEmpty()
    private fun act(pkg: String, node: Node, action: Int, data: Bundle? = null): Boolean {
        val root = safeRoot(pkg) ?: return false
        return root.windowId == node.windowId && node.refresh() && node.isVisibleToUser && node.isEnabled &&
            !node.isPassword && node.packageName?.toString() == pkg && node.performAction(action,data)
    }

    private fun click(pkg: String, node: Node): Boolean {
        var current = node
        repeat(3) {
            if (current.isClickable) return act(pkg,current,Node.ACTION_CLICK)
            current = current.parent ?: return false
            if (label(current).isNotBlank() && normalized(label(current)) != normalized(label(node))) return false
        }
        return false
    }

    private fun fill(pkg: String, node: Node, value: String): Boolean {
        if (!node.isEditable || node.isPassword || ScreenPolicy.sensitive(value) ||
            (!node.text.isNullOrBlank() && !node.isShowingHintText)) return false
        return act(pkg,node, Node.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,value)
        })
    }

    private suspend fun waitNodes(pkg: String, ok: (List<Node>) -> Boolean): List<Node>? {
        repeat(8) {
            val visible = nodes(pkg)
            if (visible != null && ok(visible)) return visible
            delay(200)
        }
        return null
    }

    private suspend fun draft(pkg: String, person: String, text: String): Boolean {
        if (!person.matches(Regex("[\\p{L} .'-]{2,60}")) || ScreenPolicy.sensitive(person)) return false
        val start = waitNodes(pkg) { it.isNotEmpty() } ?: return false
        val search = start.singleOrNull { normalized(label(it)) in setOf("pesquisar","buscar","pesquisa","search") } ?: return false
        if (!search.isEditable && !click(pkg,search)) return false
        val field = waitNodes(pkg) { list -> list.count { it.isEditable } == 1 }
            ?.singleOrNull { it.isEditable } ?: return false
        if (!fill(pkg,field,person)) return false
        val results = waitNodes(pkg) { list -> list.any { !it.isEditable && normalized(label(it)) == normalized(person) } } ?: return false
        val match = results.singleOrNull { !it.isEditable && normalized(label(it)) == normalized(person) } ?: return false
        if (!click(pkg,match)) return false
        val chat = waitNodes(pkg) { list -> list.any { !it.isEditable && normalized(label(it)) == normalized(person) } &&
            list.any { it.isEditable && normalized(label(it)) in setOf("mensagem","message","digite uma mensagem") } } ?: return false
        return fill(pkg, chat.singleOrNull { it.isEditable } ?: return false,text)
    }

    suspend fun performApproved(pkg: String, tool: ToolCall): ToolResult {
        val unavailable = failure("WINDOW","Janela protegida, ambígua ou indisponível. Deixe o aplicativo autorizado em primeiro plano.")
        if (!ScreenPolicy.allowed(pkg,blockedApps())) return failure("BLOCKED","Aplicativo bloqueado para acessibilidade.")
        return withTimeoutOrNull(8500L) {
            if (tool.name == "send_message") {
                return@withTimeoutOrNull if (draft(pkg,tool.text("contact_name"),tool.text("text")))
                    success("Rascunho preparado. Confira o contato e envie no aplicativo.") else unavailable
            }
            val visible = waitNodes(pkg) { it.isNotEmpty() } ?: return@withTimeoutOrNull unavailable
            val target = normalized(tool.text("target_text"))
            val operation = tool.text("action_type")
            val ok = when (operation) {
                "read" -> {
                    val summary = visible.filterNot { it.isEditable }.map(::label).filter { it.isNotBlank() }
                        .distinct().take(12).joinToString(". ").take(600)
                    return@withTimeoutOrNull if (summary.isBlank()) unavailable else success(summary)
                }
                "click" -> ScreenPolicy.safeClick(target) && visible.singleOrNull { normalized(label(it)) == target }
                    ?.let { click(pkg,it) } == true
                "fill" -> visible.singleOrNull { it.isEditable && (target.isBlank() || normalized(label(it)) == target) }
                    ?.let { fill(pkg,it,tool.text("input_text")) } == true
                "scroll_up", "scroll_down" -> visible.firstOrNull { it.isScrollable }?.let {
                    act(pkg,it,if (operation == "scroll_up") Node.ACTION_SCROLL_BACKWARD else Node.ACTION_SCROLL_FORWARD)
                } == true
                "back","home","recents" -> safeRoot(pkg) != null && performGlobalAction(when(operation) {
                    "back" -> GLOBAL_ACTION_BACK
                    "home" -> GLOBAL_ACTION_HOME
                    else -> GLOBAL_ACTION_RECENTS
                })
                else -> false
            }
            if (ok) success("Ação encaminhada ao Android.") else unavailable
        } ?: failure("TIMEOUT","O aplicativo não respondeu a tempo.")
    }
}
