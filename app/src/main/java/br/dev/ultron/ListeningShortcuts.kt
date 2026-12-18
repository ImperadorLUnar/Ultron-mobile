package br.dev.ultron

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

fun Context.listenerPrefs(): SharedPreferences = getSharedPreferences("listening", Context.MODE_PRIVATE)
fun Context.accessIntent() = Intent(this, MainActivity::class.java)
    .setAction("br.dev.ultron.ACCESS")
    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)

class BootReminder : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED || !context.listenerPrefs().getBoolean("remind", false)) return
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        runCatching {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel("reactivate", "Após reiniciar", NotificationManager.IMPORTANCE_DEFAULT))
            val action = PendingIntent.getActivity(context, 71, context.accessIntent(), PendingIntent.FLAG_IMMUTABLE)
            manager.notify(71, Notification.Builder(context, "reactivate").setSmallIcon(R.drawable.ic_core)
                .setContentTitle("Toque para reativar a escuta do Ultron")
                .setContentText("Abra a Central e inicie o microfone.").setContentIntent(action).setAutoCancel(true).build())
        }
    }
}

class ListeningTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = if (UltronWakeWordService.active()) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = if (state == Tile.STATE_ACTIVE) "Pausar Ultron" else "Escuta Ultron"
            updateTile()
        }
    }

    // Only API 33 lacks startActivityAndCollapse(PendingIntent).
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun openOnAndroid13() {
        if (Build.VERSION.SDK_INT == 33) startActivityAndCollapse(accessIntent())
    }

    override fun onClick() {
        super.onClick()
        runCatching {
            if (UltronWakeWordService.state.value.isNotBlank()) {
                startService(Intent(this, UltronWakeWordService::class.java).setAction("TOGGLE"))
            } else {
                // Start a microphone FGS only from a visible activity.
                if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(
                    PendingIntent.getActivity(this, 72, accessIntent(), PendingIntent.FLAG_IMMUTABLE))
                else openOnAndroid13()
            }
        }
    }
}
