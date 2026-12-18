package br.dev.ultron

import android.content.Context
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.*
import java.util.Locale

private class SpeechBytes(private val bytes: ByteArray) : MediaDataSource() {
    override fun getSize() = bytes.size.toLong()
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position < 0 || position >= bytes.size) return -1
        val start = position.toInt()
        val count = minOf(size, bytes.size - start)
        bytes.copyInto(buffer, offset, start, start + count)
        return count
    }
    override fun close() = bytes.fill(0)
}

private suspend fun play(bytes: ByteArray) {
    val done = CompletableDeferred<Boolean>()
    val player = MediaPlayer()
    try {
        player.setOnCompletionListener { done.complete(true) }
        player.setOnErrorListener { _, _, _ -> done.complete(false); true }
        player.setOnPreparedListener { runCatching { it.start() }.onFailure { done.complete(false) } }
        player.setDataSource(SpeechBytes(bytes))
        player.prepareAsync()
        if (withTimeoutOrNull(180000) { done.await() } != true) throw UserError("Falha ao tocar a voz Ultron.")
    } finally { player.release(); bytes.fill(0) }
}

private suspend fun Context.localVoice(text: String) {
    val ready = CompletableDeferred<Int>()
    val tts = TextToSpeech(applicationContext) { ready.complete(it) }
    try {
        val initialized = withTimeoutOrNull(5000) { ready.await() } == TextToSpeech.SUCCESS
        val voice = if (initialized) tts.voices?.firstOrNull {
            it.locale == Locale.forLanguageTag("pt-BR") && !it.isNetworkConnectionRequired &&
                !it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
        } else null
        if (voice == null || tts.setVoice(voice) != TextToSpeech.SUCCESS)
            throw UserError("Instale uma voz local pt-BR no Android.")
        for (part in text.chunked(TextToSpeech.getMaxSpeechInputLength())) {
            val done = CompletableDeferred<Boolean>()
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = Unit
                override fun onDone(id: String?) { done.complete(true) }
                @Deprecated("Android callback")
                override fun onError(id: String?) { done.complete(false) }
            })
            if (tts.speak(part, TextToSpeech.QUEUE_FLUSH, null, "ultron") != TextToSpeech.SUCCESS ||
                withTimeoutOrNull(360000) { done.await() } != true) throw UserError("Falha na voz local.")
        }
    } finally { tts.stop(); tts.shutdown() }
}

suspend fun Context.narrate(p: Preferences, text: String, warning: (String) -> Unit) = withContext(Dispatchers.Main) {
    for ((index, part) in text.chunked(1100).withIndex()) {
        if (p.fish) {
            try {
                val bytes = withContext(Dispatchers.IO) { fishAudio(p, part) }
                play(bytes)
                continue
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                warning((if (e is UserError) e.message else "Fish Audio indisponível.").orEmpty() + " Tentando voz local.")
                localVoice(text.substring(index * 1100))
                break
            }
        } else localVoice(part)
    }
}
