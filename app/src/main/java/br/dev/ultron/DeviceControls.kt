package br.dev.ultron

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs
import android.provider.Settings
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

data class ToolResult(val status: String, val message: String, val data: JSONObject = JSONObject(), val error: String? = null) {
    fun json(): JSONObject = JSONObject().put("status",status).put("data",data)
        .put("error",error ?: JSONObject.NULL).put("message_ptbr",message)
}

fun success(message: String, data: JSONObject = JSONObject()) = ToolResult("ok",message,data)
fun failure(code: String, message: String) = ToolResult("error",message,error=code)

private val channels = mapOf("music" to AudioManager.STREAM_MUSIC, "ring" to AudioManager.STREAM_RING,
    "alarm" to AudioManager.STREAM_ALARM, "notification" to AudioManager.STREAM_NOTIFICATION)
private fun decimal(n: Double) = "%.1f".format(Locale.forLanguageTag("pt-BR"),n)
internal fun brightnessByte(percent: Int): Int {
    require(percent in 0..100)
    return (percent * 255 / 100.0).roundToInt()
}

class DeviceControls(private val ctx: Context) {
    private val resolver = ctx.contentResolver
    private val audio = ctx.getSystemService(AudioManager::class.java)

    fun brightness(args: ToolCall): ToolResult {
        if (!Settings.System.canWrite(ctx)) return failure("WRITE_SETTINGS",
            "Permita modificar configurações do sistema para ajustar o brilho.")
        val automatic = args.args["auto_mode"] == true
        val mode = if (automatic) Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC else Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        if (!Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, mode))
            return failure("WRITE_SETTINGS","O Android recusou a alteração do modo de brilho.")
        if (!automatic && !Settings.System.putInt(resolver,Settings.System.SCREEN_BRIGHTNESS,brightnessByte(args.number("level_percent")!!)))
            return failure("WRITE_SETTINGS","O modo manual foi definido, mas a alteração do brilho falhou.")
        return status("brightness")
    }

    fun volume(args: ToolCall): ToolResult {
        if (audio.isVolumeFixed) return failure("FIXED_VOLUME","Este aparelho usa volume fixo.")
        val key = args.text("stream")
        val stream = channels.getValue(key)
        val max = audio.getStreamMaxVolume(stream)
        val min = audio.getStreamMinVolume(stream)
        val value = args.number("delta")?.let { audio.getStreamVolume(stream) + it }
            ?: ((args.number("level_percent")!! / 100.0) * max).roundToInt()
        try {
            audio.setStreamVolume(stream,value.coerceIn(min,max),AudioManager.FLAG_SHOW_UI)
        } catch (_: SecurityException) {
            return failure("DND","Ajuste bloqueado pelo Android. Confira o modo Não Perturbe.")
        }
        val actual = audio.getStreamVolume(stream)
        val percent = actual * 100 / max.coerceAtLeast(1)
        return success("Volume de ${ToolCall.streams[key]} em $percent%.",
            JSONObject().put("stream",key).put("index",actual).put("percent",percent))
    }

    fun status(category: String): ToolResult {
        val data = JSONObject()
        val message = when (category) {
            "all" -> ToolCall.categories.keys.filterNot { it == "all" }.joinToString(" ") {
                val item = status(it)
                data.put(it,item.data)
                item.message
            }
            "battery" -> {
                val b = ctx.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                    ?: return failure("NO_BATTERY","Informações de bateria indisponíveis.")
                val percent = b.getIntExtra(BatteryManager.EXTRA_LEVEL,-1)*100 / b.getIntExtra(BatteryManager.EXTRA_SCALE,100).coerceAtLeast(1)
                val temp = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,Int.MIN_VALUE)
                val charging = ctx.getSystemService(BatteryManager::class.java).isCharging
                val plug = when (b.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)) {
                    BatteryManager.BATTERY_PLUGGED_USB -> "USB"
                    BatteryManager.BATTERY_PLUGGED_AC -> "tomada"
                    BatteryManager.BATTERY_PLUGGED_WIRELESS -> "sem fio"
                    BatteryManager.BATTERY_PLUGGED_DOCK -> "base"
                    else -> "desconectado"
                }
                val health = when (b.getIntExtra(BatteryManager.EXTRA_HEALTH,0)) {
                    BatteryManager.BATTERY_HEALTH_GOOD -> "boa"
                    BatteryManager.BATTERY_HEALTH_OVERHEAT -> "superaquecida"
                    BatteryManager.BATTERY_HEALTH_COLD -> "fria"
                    BatteryManager.BATTERY_HEALTH_DEAD -> "comprometida"
                    BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "sobretensão"
                    BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "falha"
                    else -> "não informada"
                }
                if (percent !in 0..100) return failure("NO_BATTERY","Nível de bateria indisponível.")
                data.put("percent",percent).put("charging",charging).put("power",plug).put("health",health)
                val degrees = if (temp == Int.MIN_VALUE) "" else {
                    data.put("temperature_c",temp/10.0)
                    ", ${decimal(temp/10.0)} graus"
                }
                "Bateria $percent%$degrees, saúde $health. " + if (charging) "Carregando via $plug." else "Sem carga ativa."
            }
            "ram" -> {
                val m = ActivityManager.MemoryInfo()
                ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(m)
                val used = m.totalMem - m.availMem
                val percent = 100 * used / m.totalMem.coerceAtLeast(1)
                data.put("total_bytes",m.totalMem).put("available_bytes",m.availMem).put("used_bytes",used).put("used_percent",percent)
                "RAM em uso $percent%, ${decimal(used/1e9)} de ${decimal(m.totalMem/1e9)} GB. Livres ${decimal(m.availMem/1e9)} GB."
            }
            "storage" -> {
                val fs = StatFs(ctx.filesDir.path)
                data.put("total_bytes",fs.totalBytes).put("available_bytes",fs.availableBytes)
                "Armazenamento com ${decimal(fs.availableBytes/1e9)} GB livres de ${decimal(fs.totalBytes/1e9)} GB."
            }
            "system" -> {
                val cores = Runtime.getRuntime().availableProcessors()
                val abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
                data.put("manufacturer",Build.MANUFACTURER).put("model",Build.MODEL).put("android",Build.VERSION.RELEASE)
                    .put("api",Build.VERSION.SDK_INT).put("abi",abi).put("cores",cores)
                "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}, $abi, $cores núcleos disponíveis."
            }
            "network" -> ctx.connectionInfo().also { data.put("connection",it) }
            "brightness" -> {
                val raw = Settings.System.getInt(resolver,Settings.System.SCREEN_BRIGHTNESS,-1)
                if (raw < 0) return failure("NO_BRIGHTNESS","Brilho indisponível.")
                val percent = (raw.coerceAtMost(255)*100.0/255).roundToInt()
                val auto = Settings.System.getInt(resolver,Settings.System.SCREEN_BRIGHTNESS_MODE,0) == 1
                data.put("percent",percent).put("auto_mode",auto)
                "Brilho configurado em $percent%, modo " + if (auto) "automático." else "manual."
            }
            "volume" -> channels.entries.joinToString(", ", "Volume de ", ".") { (key,stream) ->
                val percent = audio.getStreamVolume(stream)*100/audio.getStreamMaxVolume(stream).coerceAtLeast(1)
                data.put(key,percent)
                "${ToolCall.streams[key]} $percent%"
            }
            else -> return failure("INVALID_CATEGORY","Categoria inválida.")
        }
        return success(message,data)
    }
}
