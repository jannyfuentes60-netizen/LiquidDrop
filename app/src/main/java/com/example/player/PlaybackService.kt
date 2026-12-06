package com.example.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.LiquidDropApp

class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        // Android exige startForeground() poco después de
        // startForegroundService(). Si eso se deja solo en manos del
        // notification manager de Media3 y la reproducción tarda en
        // arrancar, el sistema mata la app con
        // ForegroundServiceDidNotStartInTimeException (eso pasó al dar
        // play a una local). Por eso el servicio se pone en primer plano
        // aquí mismo, con una notificación básica que Media3 reemplaza
        // por la del medio en cuanto empieza a sonar.
        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        if (mediaSession == null) {
            val player = (application as LiquidDropApp).container.playerManager.player
            mediaSession = MediaSession.Builder(this, player).build()
        }
        return mediaSession
    }

    override fun onDestroy() {
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Reproducción",
                NotificationManager.IMPORTANCE_LOW
            )
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("PocoyiTUBE Music")
            .setContentText("Reproduciendo")
            .setOngoing(true)
            .build()

    companion object {
        private const val CHANNEL_ID = "pocoyitube_playback"
        private const val NOTIFICATION_ID = 1001
    }
}
