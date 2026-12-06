package com.example.player

import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.LiquidDropApp

class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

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
}
