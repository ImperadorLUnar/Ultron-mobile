package br.dev.ultron

import ai.onnxruntime.*
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.*
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.*
import kotlinx.coroutines.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.*

private const val RATE = 16000

@SuppressLint("MissingPermission")
suspend fun record(level: (Float) -> Unit): ShortArray = withContext(Dispatchers.IO) {
    val mono = AudioFormat.CHANNEL_IN_MONO
    val encoding = AudioFormat.ENCODING_PCM_16BIT
    val size = AudioRecord.getMinBufferSize(RATE, mono, encoding)
    if (size < 1) throw UserError("Gravação em 16 kHz indisponível.")
    val recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, mono, encoding, max(size, 8000))
    val pcm = ShortArray(RATE * 15)
    var position = 0
    var voiced = 0
    var lastSound = 0
    try {
        recorder.startRecording()
        while (position < pcm.size) {
            ensureActive()
            val count = recorder.read(pcm, position, min(800, pcm.size - position))
            if (count <= 0) throw UserError("Erro ao ler o microfone.")
            val rms = sqrt((position until position + count).sumOf { pcm[it].toDouble() * pcm[it] } / count)
            position += count
            level((rms / 3200).toFloat().coerceIn(0f, 1f))
            if (rms > 230) {
                voiced += count
                lastSound = position
            }
            if ((voiced > RATE / 4 && position - lastSound > RATE) || (voiced == 0 && position > 5*RATE)) break
        }
        if (voiced < RATE / 4) throw UserError("Não ouvi a fala. Tente mais perto do microfone.")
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
    val model = context.assets.open("voice.onnx").use { it.readBytes() }
    OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(2)
        env.createSession(model, options).use { session ->
            val shape = longArrayOf(1, features.size.toLong() / 80, 80)
            OnnxTensor.createTensor(env, FloatBuffer.wrap(features), shape).use { input ->
                session.run(mapOf("feats" to input)).use { output ->
                    return Speaker.unit((output[0].value as Array<*>)[0] as FloatArray)
                }
            }
        }
    }
}

// Supply the captured sample to the system's local recognizer, never an HTTP service.
suspend fun transcribe(context: Context, pcm: ShortArray): String = withContext(Dispatchers.Main) {
    if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(context))
        throw UserError("Reconhecimento local indisponível. Instale a fala pt-BR no Android ou use texto.")
    val result = CompletableDeferred<String>()
    val engine = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
    val (read, write) = ParcelFileDescriptor.createPipe()
    try {
        engine.setRecognitionListener(object : RecognitionListener {
            override fun onResults(bundle: Bundle) {
                val text = bundle.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (text.isNullOrBlank()) onError(SpeechRecognizer.ERROR_NO_MATCH) else result.complete(text)
            }
            override fun onError(code: Int) {
                result.completeExceptionally(UserError("Falha de voz ($code). Confira o idioma pt-BR e o serviço local."))
            }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rms: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partial: Bundle?) {}
            override fun onEvent(type: Int, params: Bundle?) {}
        })
        engine.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, read)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
        })
        launch(Dispatchers.IO) {
            runCatching {
                ParcelFileDescriptor.AutoCloseOutputStream(write).use {
                    val bytes = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
                    bytes.asShortBuffer().put(pcm)
                    it.write(bytes.array())
                }
            }
        }
        withTimeoutOrNull(20000) { result.await() } ?: throw UserError("O serviço de voz local não respondeu.")
    } finally {
        engine.destroy()
        read.close()
        write.close()
    }
}
