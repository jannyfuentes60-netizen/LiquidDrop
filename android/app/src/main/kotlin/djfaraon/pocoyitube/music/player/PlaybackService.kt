package djfaraon.pocoyitube.music.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import djfaraon.pocoyitube.music.LiquidDropApp
import djfaraon.pocoyitube.music.MainActivity
import djfaraon.pocoyitube.music.util.AppLog

// Multimedia REAL (v1.10): la sesión de Media3 con su notificación
// de medios. Antes el servicio solo tenía su notificación básica
// ("PocoyiTUBE Music / Reproduciendo") y la sesión se creaba perezosa
// al primer controlador, así que la rola NO aparecía en la pantalla de
// bloqueo, la bandeja de notificaciones, el Bluetooth ni Android Auto.
// Ahora la sesión se crea al arrancar el servicio y Media3 publica la
// notificación MediaStyle con portada en alta resolución, título,
// artista, duración, posición y controles (play/pausa, anterior,
// siguiente), y el sistema la muestra en todos sus controles de medios.
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        // (v1.12.0) Cierre limpio por falta de RAM: si el sistema
        // reinicia el servicio tras matar el proceso y algo falla al
        // arrancar (sesión, notificación, reproductor), el servicio se
        // apaga solo con stopSelf() en vez de tumbar la app — un crash
        // aquí es el que produce el diálogo "continúa fallando" al
        // morir por RAM. El fallo queda en last_action.log.
        try {
            onCreateInner()
        } catch (e: Exception) {
            AppLog.logAction(this, "PlaybackService onCreate FALLO: ${e.message} (cierre limpio)")
            runCatching { mediaSession?.release() }
            mediaSession = null
            stopSelf()
        }
    }

    private fun onCreateInner() {
        super.onCreate()
        // Android exige startForeground() poco después de
        // startForegroundService(). Si eso se deja solo en manos del
        // notification manager de Media3 y la reproducción tarda en
        // arrancar, el sistema mata la app con
        // ForegroundServiceDidNotStartInTimeException (eso pasó al dar
        // play a una local). Por eso el servicio se pone en primer plano
        // aquí mismo, con una notificación básica que Media3 reemplaza
        // por la del medio en cuanto empieza a sonar (mismo id 1001).
        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
        // Notificación de medios de Media3 en el mismo canal y con el
        // mismo id: al sonar la primera rola reemplaza a la básica.
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setNotificationId(NOTIFICATION_ID)
                .setChannelId(CHANNEL_ID)
                .setChannelName("PocoyiTUBE Music")
                .build()
        )
        // Sesión creada desde el arranque (no perezosa): los controles
        // del sistema la ven en cuanto hay algo sonando. Tocar la
        // notificación abre la app.
        val player = (application as LiquidDropApp).container.playerManager.player
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivity)
            .build()
        // REGISTRAR la sesión en el servicio (v1.10.1): construirla NO
        // basta. Sin addSession(), el MediaNotificationManager de Media3
        // jamás se crea (es lazy y solo nace en addSession/onGetSession)
        // y la notificación MediaStyle nunca se publica: One UI no ve
        // tarjeta viva y cae al slot de reanudación ("última canción",
        // sin título ni portada). El startForeground manual de arriba
        // se queda: el manager reemplaza esa notificación plana por la
        // de medios con el mismo id 1001 en cuanto suena la rola.
        addSession(mediaSession!!)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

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
