package br.dev.ultron

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

private const val CARD = "ultron.dashboard.1/"
private val aqua = Color(0xFF6AF4D9)
private val blue = Color(0xFF8ABEFF)

fun dashboardText(text: String, readings: List<Pair<String,JSONObject>>): String {
    val tiles = JSONArray()
    for ((type,data) in readings) {
        if (type == "all") {
            for (key in listOf("ram","storage","battery")) data.optJSONObject(key)?.let {
                tiles.put(JSONObject().put("type",key).put("data",it))
            }
        } else if (type in listOf("ram","storage","battery","weather","brightness","volume") && data.length()>0) {
            tiles.put(JSONObject().put("type",type).put("data",data))
        }
    }
    if (tiles.length() == 0) return text
    return CARD + JSONObject().put("text",text).put("tiles",tiles)
}

fun ToolCall.reading() = when(name) {
    "get_device_status" -> text("category")
    "set_brightness" -> "brightness"
    "set_volume" -> "volume"
    else -> ""
}

@Composable
private fun GaugeIcon(type: String, tint: Color) {
    Canvas(Modifier.size(34.dp)) {
        val u = size.width/32f
        val stroke = Stroke(1.7f*u)
        fun line(x: Int,y: Int,x2: Int,y2: Int) =
            drawLine(tint,Offset(x*u,y*u),Offset(x2*u,y2*u),stroke.width,StrokeCap.Round)
        fun rect(x:Int,y:Int,w:Int,h:Int) =
            drawRoundRect(tint,Offset(x*u,y*u),Size(w*u,h*u),CornerRadius(2*u),stroke)
        when(type) {
            "ram" -> {
                rect(6,6,20,20); rect(11,11,10,10)
                for (a in 10..22 step 6) {
                    line(a,2,a,6); line(a,26,a,30); line(2,a,6,a); line(26,a,30,a)
                }
            }
            "storage" -> for (y in listOf(4,13,22)) {
                rect(3,y,26,7); line(7,y+3,12,y+3)
                drawCircle(tint,1.2f*u,Offset(24*u,(y+3)*u))
            }
            "battery" -> { rect(2,8,25,16); line(30,13,30,19); line(8,12,8,20); line(13,12,13,20) }
            "volume" -> for (x in 4..28 step 6) {
                val h = listOf(4,9,13,7,3)[(x-4)/6]
                line(x,16-h,x,16+h)
            }
            else -> {
                drawCircle(tint,7*u,style=stroke)
                for (angle in 0..315 step 45) {
                    rotate(angle.toFloat()) { line(16,2,16,5) }
                }
            }
        }
    }
}

@Composable
fun ResultBody(entry: Entry) {
    val card = remember(entry.body) {
        if (entry.kind == "local" && entry.body.startsWith(CARD))
            runCatching { JSONObject(entry.body.removePrefix(CARD)) }.getOrNull() else null
    }
    if (card != null) {
        val tiles = card.getJSONArray("tiles")
        repeat(tiles.length()) { i ->
            val tile = tiles.getJSONObject(i)
            val type = tile.getString("type")
            val data = tile.getJSONObject("data")
            val tint = when(type) {
                "storage" -> blue
                "weather","brightness" -> Color(0xFFFFC778)
                else -> aqua
            }
            val percent = when(type) {
                "storage" -> (100.0*(1-data.optLong("available_bytes")/data.optLong("total_bytes").coerceAtLeast(1).toDouble())).roundToInt()
                "ram" -> data.optInt("used_percent")
                "volume" -> data.optInt("percent",data.optInt("music"))
                else -> data.optInt("percent",-1)
            }
            val title = when(type) {
                "weather" -> data.optString("city")
                "ram" -> "RAM em uso"
                "storage" -> "Armazenamento em uso"
                else -> ToolCall.categories[type].orEmpty().replaceFirstChar { it.uppercase() }
            }
            val value = if (type=="weather") data.optString("temp").replace('.',',')+"°C" else "$percent%"
            Column(Modifier.fillMaxWidth().padding(vertical=7.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    GaugeIcon(type,tint)
                    Text(title,Modifier.weight(1f).padding(horizontal=12.dp),fontWeight=FontWeight.Medium)
                    Text(value,color=tint,fontSize=22.sp,fontFamily=FontFamily.Monospace)
                }
                if (percent >= 0) {
                    val progress by animateFloatAsState(percent.coerceIn(0,100)/100f,label="medida")
                    LinearProgressIndicator({ progress },Modifier.fillMaxWidth().padding(top=8.dp),color=tint,trackColor=tint.copy(.13f))
                }
            }
        }
    }
    Text(card?.optString("text") ?: entry.body,lineHeight=22.sp)
}

@Composable
fun VoiceTrace(app: MainActivity) {
    val background by UltronWakeWordService.level.collectAsStateWithLifecycle()
    val samples = remember { mutableStateListOf<Float>().apply { repeat(37) { add(0f) } } }
    val live by rememberUpdatedState(maxOf(background,app.amplitude))
    LaunchedEffect(live > 0f) {
        while (live > 0f || samples.any { it>0f }) {
            samples.removeAt(0)
            samples.add(live)
            delay(45)
        }
    }
    Canvas(Modifier.fillMaxWidth().height(38.dp)) {
        val step = size.width/75f
        for (i in -36..36) {
            val v = samples[36-kotlin.math.abs(i)]
            val x = center.x + step*i
            val h = 1.dp.toPx()+v*center.y*.86f
            drawLine(lerp(blue,aqua,v),Offset(x,center.y-h),Offset(x,center.y+h),step*.45f,StrokeCap.Round)
        }
    }
}

@Composable
fun AliasPanel(app: MainActivity) {
    var expanded by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var aliases by remember { mutableStateOf<Map<String,String>>(emptyMap()) }
    var apps by remember { mutableStateOf<List<Launchable>>(emptyList()) }
    OutlinedButton({ expanded = !expanded },Modifier.fillMaxWidth()) { Text("Apelidos de voz para apps") }
    if (!expanded) return
    LaunchedEffect(Unit) {
        runCatching {
            apps = app.launchables()
            aliases = app.store.aliases()
        }.onFailure { app.notice = "Falha ao listar aplicativos." }
    }
    fun save(values: Map<String,String>) {
        runCatching { app.store.saveAliases(values); aliases=values; name="" }
            .onFailure { app.notice = "Falha ao salvar apelido." }
    }
    Text("Digite o que o Ultron entendeu depois de “abra” e selecione o aplicativo correto.")
    for ((key,pkg) in aliases) {
        TextButton({ save(aliases-key) }) { Text("$key → ${apps.find { it.pkg==pkg }?.label ?: pkg} • remover") }
    }
    OutlinedTextField(name,{ name=it.take(50) },label={ Text("Apelido falado") },singleLine=true)
    val key = appKey(name)
    if (key.length >= 2 && key !in aliases) {
        var selecting by remember { mutableStateOf(false) }
        Box {
            Button({ selecting=true }) { Text("Escolher aplicativo") }
            DropdownMenu(expanded=selecting,onDismissRequest={ selecting=false }) {
                for (item in apps) DropdownMenuItem(text={ Text(item.label+" • "+item.pkg) },onClick={
                    selecting=false
                    save(aliases+(key to item.pkg))
                })
            }
        }
    }
}
