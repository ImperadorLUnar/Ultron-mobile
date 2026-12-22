package br.dev.ultron

import android.app.*
import android.content.*
import android.graphics.*
import android.hardware.display.*
import android.media.ImageReader
import android.media.projection.*
import android.os.*
import android.view.WindowManager
import android.content.pm.ServiceInfo
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.ByteArrayOutputStream

object ScreenShare {
    val status = MutableStateFlow("")
    val frame = MutableStateFlow<Bitmap?>(null)
    private val expires = Handler(Looper.getMainLooper())
    private val timeout = Runnable { clear() }
    fun preview(bitmap: Bitmap) {
        clear()
        frame.value = bitmap
        expires.postDelayed(timeout,90000)
    }
    fun clear() {
        expires.removeCallbacks(timeout)
        frame.value = null
        status.value = ""
    }
}

// A new system consent grant is consumed for each share. No frames are written to disk.
class ScreenShareService : Service() {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private val handler = Handler(Looper.getMainLooper())
    private var completed = false
    private val callback = object : MediaProjection.Callback() {
        override fun onStop() { stopSelf() }
    }
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") {
            stopSelf()
            return START_NOT_STICKY
        }
        if (projection != null) return START_NOT_STICKY
        try {
            val grant = requireNotNull(intent?.getParcelableExtra("grant", Intent::class.java))
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel("sharing","Compartilhar tela",NotificationManager.IMPORTANCE_DEFAULT))
            val cancel = PendingIntent.getService(this,91,Intent(this,javaClass).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE)
            val note = Notification.Builder(this,"sharing").setSmallIcon(R.drawable.ic_core)
                .setContentTitle("Ultron • compartilhando tela")
                .setContentText("Uma captura em 6 segundos. Volte ao Ultron para revisar.")
                .addAction(Notification.Action.Builder(null,"Cancelar",cancel).build()).setOngoing(true).build()
            startForeground(90,note,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            val session = requireNotNull(getSystemService(MediaProjectionManager::class.java)
                .getMediaProjection(Activity.RESULT_OK,grant))
            projection = session
            session.registerCallback(callback,handler)
            val bounds = getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
            val scale = minOf(1f,1280f/maxOf(bounds.width(),bounds.height()))
            val width = (bounds.width()*scale).toInt()
            val height = (bounds.height()*scale).toInt()
            val source = ImageReader.newInstance(width,height,PixelFormat.RGBA_8888,2)
            reader = source
            ScreenShare.status.value = "Abra a tela desejada. Captura em 6 segundos."
            handler.postDelayed({
                try {
                    if (getSystemService(KeyguardManager::class.java).isDeviceLocked) {
                        stopSelf()
                        return@postDelayed
                    }
                    source.setOnImageAvailableListener({ images ->
                        if (completed) return@setOnImageAvailableListener
                        try {
                            images.acquireLatestImage()?.use { image ->
                                if (getSystemService(KeyguardManager::class.java).isDeviceLocked) {
                                    stopSelf()
                                    return@use
                                }
                                val plane = image.planes[0]
                                val padded = Bitmap.createBitmap(plane.rowStride/plane.pixelStride,height,Bitmap.Config.ARGB_8888)
                                padded.copyPixelsFromBuffer(plane.buffer)
                                val frame = Bitmap.createBitmap(padded,0,0,width,height)
                                if (frame !== padded) padded.recycle()
                                ScreenShare.preview(frame)
                                completed = true
                                stopSelf()
                            }
                        } catch (_: Exception) { stopSelf() }
                    },handler)
                    display = session.createVirtualDisplay("Ultron",width,height,resources.displayMetrics.densityDpi,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,source.surface,null,handler)
                } catch (_: Exception) { stopSelf() }
            },6000)
            handler.postDelayed({ stopSelf() },11000)
        } catch (_: Exception) { stopSelf() }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        runCatching { display?.release() }
        runCatching { reader?.close() }
        runCatching { projection?.unregisterCallback(callback) }
        runCatching { projection?.stop() }
        if (!completed) ScreenShare.status.value = "Compartilhamento encerrado sem captura."
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}

class VisualInput(private val app: MainActivity) {
    var camera by mutableStateOf(false)
    var question by mutableStateOf("")
    var result by mutableStateOf("")
    private val share = app.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { answer ->
        val grant = answer.data
        if (answer.resultCode == Activity.RESULT_OK && grant != null) {
            runCatching {
                app.startForegroundService(Intent(app,ScreenShareService::class.java).putExtra("grant",grant))
                app.audit("Compartilhamento autorizado")
            }.onFailure { app.notice = "O Android recusou compartilhar a tela." }
        } else ScreenShare.clear()
    }

    fun startScreen() {
        app.stopSpeech()
        app.permission(android.Manifest.permission.POST_NOTIFICATIONS) {
            runCatching {
                val manager = app.getSystemService(MediaProjectionManager::class.java)
                ScreenShare.clear()
                share.launch(manager.createScreenCaptureIntent())
            }.onFailure { app.notice = "Compartilhamento indisponível neste aparelho." }
        }
    }

    fun startCamera() {
        app.stopSpeech()
        app.permission(android.Manifest.permission.CAMERA) {
            camera = true
            app.audit("Câmera aberta")
        }
    }

    fun analyze(frame: Bitmap): Unit = with(app) {
        if (ScreenShare.frame.value !== frame) return@with
        val prompt = question.trim().ifEmpty { "O que aparece nesta imagem?" }
        if (containsSecret(prompt)) { notice = "Remova senhas e códigos da pergunta."; return@with }
        val settings = config
        if (settings.origin.isBlank()) { notice = "Configure o Worker em Ajustes."; return@with }
        ScreenShare.clear()
        question = ""
        runTask("Analisando imagem") {
            requireUnlocked()
            store.log("audit","Imagem • envio autorizado ao Gemini")
            val reply = withContext(Dispatchers.IO) {
                val buffer = ByteArrayOutputStream()
                if (!frame.compress(Bitmap.CompressFormat.JPEG,82,buffer) || buffer.size() > 1125000)
                    throw UserError("Imagem grande demais. Tente outro enquadramento.")
                val data = JSONObject().put("question",prompt)
                    .put("image",android.util.Base64.encodeToString(buffer.toByteArray(),android.util.Base64.NO_WRAP))
                requestWorker(settings,"vision",data.toString().toByteArray()) { conn ->
                    JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).getString("reply")
                }
            }
            requireUnlocked()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                result = reply
                if (settings.speak) say(reply,true)
            }
            audit("Imagem • análise concluída")
        }
        Unit
    }
}
