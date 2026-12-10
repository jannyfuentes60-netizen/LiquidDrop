package djfaraon.pocoyitube.music.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import djfaraon.pocoyitube.music.LiquidDropApp
import djfaraon.pocoyitube.music.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Servicio en primer plano de las descargas (fase 4.0): port del
 * `DownloadForegroundService` de la versión Kotlin
 * (`~/workspace/liquiddrop/`, SIN tocarlo).
 *
 * Muestra la notificación de progreso (canal `liquiddrop_downloads`,
 * id 4201) y se apaga solo cuando ya no hay descargas activas. Sin
 * él, Android mata la descarga al pasar la app a segundo plano.
 * `START_NOT_STICKY`: si el proceso muere, no se reinicia solo; las
 * descargas que quedaron a medias se marcan FAILED al abrir la app
 * (`DownloadManager.markStaleActiveAsFailed`).
 *
 * Sin `R.string.*`: el scaffold Flutter no trae strings.xml propio;
 * el nombre del canal y de la app van literales en español.
 */
class DownloadForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat("Preparando descarga...", 0, indeterminate = true)

        if (observerJob == null) {
            val container = (application as LiquidDropApp).container
            observerJob = serviceScope.launch {
                container.downloadManager.activeDownloads.collectLatest { active ->
                    if (active.isEmpty()) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else {
                        val current = active.first()
                        val pct = current.progress.toInt().coerceIn(0, 100)
                        val subtitle = if (active.size > 1) {
                            "${current.title} (+${active.size - 1} en cola)"
                        } else {
                            current.title
                        }
                        updateNotification(
                            title = subtitle,
                            progress = pct,
                            indeterminate = pct == 0
                        )
                    }
                }
            }
        }

        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startForegroundCompat(title: String, progress: Int, indeterminate: Boolean) {
        val notification = buildNotification(title, progress, indeterminate)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(title: String, progress: Int, indeterminate: Boolean) {
        val manager = getSystemService(NotificationManager::class.java)
        manager?.notify(NOTIFICATION_ID, buildNotification(title, progress, indeterminate))
    }

    private fun buildNotification(title: String, progress: Int, indeterminate: Boolean) =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("PocoyiTUBE Music")
            .setContentText(title)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress, indeterminate)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
                    },
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
            .build()

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Descargas",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Progreso de las descargas de PocoyiTUBE Music"
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val CHANNEL_ID = "liquiddrop_downloads"
        private const val NOTIFICATION_ID = 4201
    }
}
