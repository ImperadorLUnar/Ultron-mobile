package br.dev.ultron

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipInputStream

private const val MODEL = "vosk-model-small-pt-0.3"

private object PortugueseSpeechModel {
    private var model: Model? = null

    @Synchronized
    fun load(context: Context): Model {
        model?.let { return it }
        val directory = File(context.noBackupFilesDir, MODEL)
        return try {
            if (!directory.isDirectory) extract(context, directory)
            Model(directory.absolutePath).also { model = it }
        } catch (_: IOException) {
            throw UserError("Não foi possível carregar o modelo de fala. Confira o espaço livre e tente novamente.")
        }
    }

    private fun extract(context: Context, directory: File) {
        val staging = Files.createTempDirectory(directory.parentFile!!.toPath(), "voz-").toFile()
        try {
            ZipInputStream(context.assets.open("$MODEL.zip").buffered()).use { archive ->
                while (true) {
                    val entry = archive.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val relative = entry.name.removePrefix("$MODEL/")
                    val output = staging.toPath().resolve(relative).normalize()
                    if (relative == entry.name || output == staging.toPath() || !output.startsWith(staging.toPath()))
                        throw IOException("Caminho inválido no modelo de fala")
                    Files.createDirectories(output.parent)
                    Files.newOutputStream(output).use { archive.copyTo(it) }
                }
            }
            if (!File(staging, "final.mdl").isFile) throw IOException("Modelo de fala incompleto")
            Files.move(staging.toPath(), directory.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } finally {
            staging.deleteRecursively()
        }
    }
}

suspend fun transcribe(context: Context, pcm: ShortArray): String = withContext(Dispatchers.IO) {
    val model = PortugueseSpeechModel.load(context)
    ensureActive()
    val segments = mutableListOf<String>()
    fun addSegment(result: String) {
        JSONObject(result).optString("text").trim().takeIf(String::isNotEmpty)?.let(segments::add)
    }

    Recognizer(model, VOICE_SAMPLE_RATE.toFloat()).use { recognizer ->
        val chunk = ShortArray(4_000)
        try {
            for (offset in pcm.indices step chunk.size) {
                ensureActive()
                val end = minOf(pcm.size, offset + chunk.size)
                pcm.copyInto(chunk, startIndex = offset, endIndex = end)
                if (recognizer.acceptWaveForm(chunk, end - offset)) addSegment(recognizer.result)
            }
            addSegment(recognizer.finalResult)
        } finally {
            chunk.fill(0)
        }
    }
    if (segments.isEmpty()) throw UserError("Não consegui entender a gravação. Tente falar uma frase completa em um lugar silencioso.")
    segments.joinToString(" ")
}
