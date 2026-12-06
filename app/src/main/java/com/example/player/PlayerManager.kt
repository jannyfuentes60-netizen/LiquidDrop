package com.example.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlayerTrack(
    val title: String,
    val channel: String,
    val thumbnailUrl: String,
    val uri: String,
    val isVideo: Boolean
)

data class PlayerState(
    val current: PlayerTrack? = null,
    val queue: List<PlayerTrack> = emptyList(),
    val currentIndex: Int = -1,
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false
)

class PlayerManager(private val context: Context) {

    val player: ExoPlayer = ExoPlayer.Builder(context).build()

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tickerJob: Job? = null

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.update { it.copy(isPlaying = isPlaying) }
                if (isPlaying) startTicker() else stopTicker()
                updatePosition()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                _state.update { it.copy(isBuffering = playbackState == Player.STATE_BUFFERING) }
                updatePosition()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val index = mediaItem?.mediaId?.toIntOrNull() ?: return
                val queue = _state.value.queue
                if (index in queue.indices) {
                    _state.update { it.copy(current = queue[index], currentIndex = index) }
                }
                updatePosition()
            }
        })
    }

    fun playQueue(tracks: List<PlayerTrack>, index: Int) {
        if (tracks.isEmpty() || index !in tracks.indices) return
        _state.update {
            it.copy(queue = tracks, current = tracks[index], currentIndex = index)
        }
        player.setMediaItems(tracks.mapIndexed { i, track -> track.toMediaItem(i.toString()) }, index, 0L)
        player.prepare()
        player.play()
        startPlaybackService()
    }

    fun playStream(url: String, title: String, channel: String, thumbnail: String, isVideo: Boolean) {
        val track = PlayerTrack(
            title = title,
            channel = channel,
            thumbnailUrl = thumbnail,
            uri = url,
            isVideo = isVideo
        )
        _state.update { it.copy(queue = listOf(track), current = track, currentIndex = 0) }
        player.setMediaItem(track.toMediaItem("0"))
        player.prepare()
        player.play()
        startPlaybackService()
    }

    fun togglePlay() {
        if (_state.value.current == null) return
        if (player.isPlaying) player.pause() else player.play()
    }

    fun seekTo(ms: Long) {
        player.seekTo(ms.coerceIn(0L, player.duration.coerceAtLeast(0L)))
        updatePosition()
    }

    fun next() {
        if (player.hasNextMediaItem()) player.seekToNextMediaItem()
    }

    fun previous() {
        if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem()
    }

    fun stop() {
        stopTicker()
        player.stop()
        _state.update { PlayerState() }
        runCatching { context.stopService(Intent(context, PlaybackService::class.java)) }
    }

    fun release() {
        stopTicker()
        player.release()
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (true) {
                updatePosition()
                delay(500)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun updatePosition() {
        _state.update {
            it.copy(
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = player.duration.coerceAtLeast(0L)
            )
        }
    }

    private fun startPlaybackService() {
        runCatching {
            context.startForegroundService(Intent(context, PlaybackService::class.java))
        }
    }

    private fun PlayerTrack.toMediaItem(id: String): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(channel)
            .setArtworkUri(thumbnailUrl.takeIf { it.isNotBlank() }?.let { Uri.parse(it) })
            .build()
        return MediaItem.Builder()
            .setUri(uri)
            .setMediaId(id)
            .setMediaMetadata(metadata)
            .build()
    }
}
