package br.dev.ultron

import ai.onnxruntime.*
import android.annotation.SuppressLint
import android.content.Context
import android.media.*
import kotlinx.coroutines.*
import java.nio.FloatBuffer
import kotlin.math.*

internal const val VOICE_SAMPLE_RATE = 16_000

@SuppressLint("MissingPermission")
suspend fun record(interrupted: () -> Boolean = { false }, level: (Float) -> Unit): ShortArray = withContext(Dispatchers.IO) {
    val mono = AudioFormat.CHANNEL_IN_MONO
    val encoding = AudioFormat.ENCODING_PCM_16BIT
    val size = AudioRecord.getMinBufferSize(VOICE_SAMPLE_RATE, mono, encoding)
    if (size < 1) throw UserError("Gravação em 16 kHz indisponível.")
    val recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, VOICE_SAMPLE_RATE, mono, encoding, max(size, 8000))
    val pcm = ShortArray(VOICE_SAMPLE_RATE * 15)
    var position = 0
    var voiced = 0
    var lastSound = 0
    try {
        recorder.startRecording()
        while (position < pcm.size) {
            ensureActive()
            if (interrupted() || recorder.activeRecordingConfiguration?.isClientSilenced == true)
                throw UserError("Microfone ocupado. Aguarde o fim da chamada ou gravação.")
            val count = recorder.read(pcm, position, min(800, pcm.size - position))
            if (count <= 0) throw UserError("Erro ao ler o microfone.")
            val rms = sqrt((position until position + count).sumOf { pcm[it].toDouble() * pcm[it] } / count)
            position += count
            level((rms / 3200).toFloat().coerceIn(0f, 1f))
            if (rms > 230) {
                voiced += count
                lastSound = position
            }
            if ((voiced > VOICE_SAMPLE_RATE / 4 && position - lastSound > VOICE_SAMPLE_RATE * 4 / 5) || (voiced == 0 && position > 5*VOICE_SAMPLE_RATE)) break
        }
        if (voiced < VOICE_SAMPLE_RATE / 4) throw UserError("Não ouvi a fala. Tente mais perto do microfone.")
        pcm.copyOf(position)
    } finally {
        recorder.release()
        pcm.fill(0)
        level(0f)
    }
}

fun embedding(context: Context, audio: ShortArray): FloatArray {
    val sound = audio.asList().chunked(400).count { frame ->
        frame.sumOf { it.toDouble() * it } > frame.size * 230.0 * 230.0
    }
    if (sound < 36) throw UserError("Fala curta demais para verificar a voz. Use uma frase completa.")
    val features = Speaker.features(audio)
    val env = OrtEnvironment.getEnvironment()
    val shape = longArrayOf(1, features.size.toLong() / 80, 80)
    OnnxTensor.createTensor(env, FloatBuffer.wrap(features), shape).use { input ->
        SpeakerModel.load(context).run(mapOf("feats" to input)).use { output ->
            return Speaker.unit((output[0].value as Array<*>)[0] as FloatArray)
        }
    }
}

private object SpeakerModel {
    private var session: OrtSession? = null
    @Synchronized fun load(context: Context): OrtSession {
        session?.let { return it }
        val model = context.assets.open("voice.onnx").use { it.readBytes() }
        return OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(2)
            OrtEnvironment.getEnvironment().createSession(model,options).also { session = it }
        }
    }
}

// Detect a short, isolated call. Only keep the current utterance in RAM.
@SuppressLint("MissingPermission")
suspend fun awaitWake(samples: List<FloatArray>, paused: () -> Boolean): Boolean = withContext(Dispatchers.IO) {
    val mono = AudioFormat.CHANNEL_IN_MONO
    val encoding = AudioFormat.ENCODING_PCM_16BIT
    val size = AudioRecord.getMinBufferSize(VOICE_SAMPLE_RATE, mono, encoding)
    if (size < 1) throw UserError("Microfone indisponível.")
    val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, VOICE_SAMPLE_RATE, mono, encoding, max(size, 16000))
    val block = ShortArray(320)
    val buffer = ShortArray(32000)
    var used = 0
    var quiet = 0
    var tooLong = false
    try {
        var blocks = 0
        mic.startRecording()
        while (!paused()) {
            ensureActive()
            if (blocks++ % 8 == 0 && mic.activeRecordingConfiguration?.isClientSilenced == true)
                throw UserError("Microfone em uso por outro app.")
            val n = mic.read(block, 0, block.size)
            if (n <= 0) throw UserError("Microfone interrompido.")
            val loud = (0 until n).sumOf { block[it].toDouble()*block[it] } > n * 230.0 * 230
            if (!loud && used == 0) continue
            quiet = if (loud) 0 else quiet + n
            if (used+n <= buffer.size) {
                block.copyInto(buffer, used, 0, n)
                used += n
            } else tooLong = true
            if (quiet >= 4800) {
                val candidate = if (tooLong) null else WakeWord.signature(buffer)
                if (candidate != null && WakeWord.matches(samples, candidate)) return@withContext true
                buffer.fill(0)
                used = 0
                tooLong = false
            }
        }
        false
    } finally { mic.release(); buffer.fill(0); block.fill(0) }
}
