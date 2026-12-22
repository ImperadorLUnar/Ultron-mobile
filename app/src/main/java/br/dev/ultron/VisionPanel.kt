package br.dev.ultron

import android.annotation.SuppressLint
import android.graphics.*
import android.hardware.camera2.*
import android.view.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@SuppressLint("MissingPermission")
private class CameraPreview(private val app: MainActivity, val issue: (String) -> Unit) :
    TextureView(app), TextureView.SurfaceTextureListener {
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var target: Surface? = null
    private var closed = false
    var ready by mutableStateOf(false)
    init { surfaceTextureListener = this }
    fun release() {
        if (closed) return
        closed = true
        ready = false
        session?.close()
        device?.close()
        target?.release()
    }
    private fun fail() {
        if (!closed) issue("Câmera indisponível. Verifique a permissão e feche outros apps de câmera.")
        release()
    }
    @Suppress("DEPRECATION")
    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        try {
            val manager = app.getSystemService(CameraManager::class.java)
            val id = manager.cameraIdList.first { manager.getCameraCharacteristics(it)
                .get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK }
            val sizes = manager.getCameraCharacteristics(id)
                .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)!!.getOutputSizes(SurfaceTexture::class.java)
            val size = sizes.filter { it.width <= 1440 }.minByOrNull { kotlin.math.abs(it.width - 1280) }
                ?: sizes.minBy { it.width }
            texture.setDefaultBufferSize(size.width,size.height)
            val surface = Surface(texture)
            target = surface
            manager.openCamera(id,app.mainExecutor,object : CameraDevice.StateCallback() {
                override fun onDisconnected(camera: CameraDevice) { camera.close(); fail() }
                override fun onError(camera: CameraDevice,error: Int) { camera.close(); fail() }
                override fun onOpened(camera: CameraDevice) {
                    if (closed) { camera.close(); return }
                    device = camera
                    try {
                        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(surface) }.build()
                        camera.createCaptureSession(listOf(surface),object : CameraCaptureSession.StateCallback() {
                            override fun onConfigureFailed(s: CameraCaptureSession) { fail() }
                            override fun onConfigured(s: CameraCaptureSession) {
                                if (closed) { s.close(); return }
                                session = s
                                try { s.setRepeatingRequest(request,null,null) } catch (_: Exception) { fail() }
                            }
                        },null)
                    } catch (_: Exception) { fail() }
                }
            })
        } catch (_: Exception) { fail() }
    }
    override fun onSurfaceTextureSizeChanged(t: SurfaceTexture,w: Int,h: Int) = Unit
    override fun onSurfaceTextureUpdated(t: SurfaceTexture) { if (!closed) ready = true }
    override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean { release(); return true }
}

@Composable
fun VisionPanel(app: MainActivity) = with(app.visual) {
    val shot by ScreenShare.frame.collectAsStateWithLifecycle()
    val state by ScreenShare.status.collectAsStateWithLifecycle()
    if (state.isNotEmpty()) TextButton({
        app.stopService(android.content.Intent(app,ScreenShareService::class.java))
        ScreenShare.clear()
    }) { Text("$state  •  Fechar") }
    if (camera) {
        val cameraView = remember { CameraPreview(app) { camera = false; app.notice = it } }
        DisposableEffect(cameraView) { onDispose { cameraView.release() } }
        AlertDialog(onDismissRequest={ camera = false },title={ Text("Câmera • prévia local") },
            text={ AndroidView({ cameraView },Modifier.fillMaxWidth().aspectRatio(9f/16f)) },
            confirmButton={ Button({
                val bitmap = runCatching { cameraView.getBitmap(720,1280) }.getOrNull()
                if (bitmap != null) {
                    ScreenShare.preview(bitmap)
                    camera = false
                } else app.notice = "Não foi possível capturar a imagem."
            },enabled=cameraView.ready) { Text("Usar imagem") } },
            dismissButton={ TextButton({ camera = false }) { Text("Cancelar") } })
    }
    shot?.let { bitmap ->
        fun discard() { ScreenShare.clear(); question = "" }
        DisposableEffect(bitmap) { onDispose { question = "" } }
        AlertDialog(onDismissRequest={ discard() },title={ Text("Revisar imagem") },text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Image(bitmap.asImageBitmap(),"Imagem para análise",Modifier.fillMaxWidth().height(260.dp))
                Text("Só esta imagem e a pergunta serão enviadas ao Gemini pelo Worker.")
                OutlinedTextField(question,{ question = it.take(500) },label={ Text("O que você quer saber?") })
            }
        },confirmButton={ Button({ analyze(bitmap) },enabled=app.status.isEmpty()) { Text("Enviar ao Gemini") } },
            dismissButton={ TextButton({ discard() }) { Text("Descartar") } })
    }
    if (result.isNotBlank()) {
        fun close() { result = ""; app.stopSpeech() }
        AlertDialog(onDismissRequest={ close() },title={ Text("Visão • Gemini") },
            text={ Text(result, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton={ TextButton({ close() }) { Text("Fechar") } })
    }
}
