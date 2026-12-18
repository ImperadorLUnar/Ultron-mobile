package br.dev.ultron

import android.media.AudioManager

enum class ListeningState {
    IDLE, LISTENING_HOTWORD, HOTWORD_DETECTED, CAPTURING_COMMAND, THINKING, EXECUTING_ACTION, SPEAKING_RESPONSE
}

interface WakeWordEngine {
    suspend fun start()
    fun pause()
    fun resume()
    fun stop()
    fun onWakeWordDetected()
}

// One session ends when detected or suspended. The service owns retries and the microphone lease.
class LocalWakeWordEngine(
    private val templates: List<FloatArray>,
    private val interrupted: () -> Boolean,
    private val detected: () -> Unit
) : WakeWordEngine {
    @Volatile private var suspended = false
    @Volatile private var stopped = false
    override suspend fun start() {
        if (!stopped && !suspended && awaitWake(templates) { stopped || suspended || interrupted() })
            onWakeWordDetected()
    }
    override fun onWakeWordDetected() {
        if (!stopped && !suspended && !interrupted()) detected()
    }
    override fun pause() { suspended = true }
    override fun resume() { suspended = false }
    override fun stop() { stopped = true }
}

fun inCall(mode: Int) = mode != AudioManager.MODE_NORMAL && mode != AudioManager.MODE_INVALID
