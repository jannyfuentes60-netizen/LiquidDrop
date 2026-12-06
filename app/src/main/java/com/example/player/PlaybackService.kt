package com.example.player

import androidx.media3.common.Player
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.LiquidDropApp

class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var idleListener: Player.Listener? = null

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        if (mediaSession == null) {
            val player = (application as LiquidDropApp).container.playerManager.player
            mediaSession = MediaSession.Builder(this, player).build()
            // Cuando el reproductor queda inactivo (stop o cola vacía), el
            // servicio se detiene solo en vez de quedarse vivo en segundo plano.
            val listener = object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_IDLE) stopSelf()
                }
            }
            player.addListener(listener)
            idleListener = listener
        }
        return mediaSession
    }

    override fun onDestroy() {
        idleListener?.let { listener ->
            runCatching {
                (application as LiquidDropApp).container.playerManager.player
                    .removeListener(listener)
            }
        }
        idleListener = null
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }
}
