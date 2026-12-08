package com.example.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.example.audio.RemoteSink
import com.example.data.ytdlp.VISIONOS_USER_AGENT
import com.example.data.ytdlp.streamClientHeaders
import com.example.util.AppLog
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
    val isVideo: Boolean,
    // Id de YouTube de la rola (vacío en locales): con él se pide la
    // letra (transcript de YouTube Music) y el radio. Sin él no hay letra.
    val videoId: String = ""
)

enum class RepeatMode { OFF, ALL, ONE }

data class PlayerState(
    val current: PlayerTrack? = null,
    val queue: List<PlayerTrack> = emptyList(),
    val currentIndex: Int = -1,
    val durationMs: Long = 0L,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isLoadingStream: Boolean = false,
    // Adelantando (v1.10): el usuario está moviendo el slider. El
    // reproductor sigue en play y solo carga: el icono de play NO
    // debe cambiar a "pausa" y volver, como hacía antes (ExoPlayer
    // pone isPlaying=false mientras busca la posición).
    val isSeeking: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val shuffle: Boolean = false,
    val playbackSpeed: Float = 1f,
    val volume: Float = 1f,
    val isLiked: Boolean = false
)

class PlayerManager(private val context: Context) {

    // Las descargas de stream (googlevideo) se piden vestidas como el
    // cliente que CREÓ la URL: mismo User-Agent, Origin y Referer de ese
    // cliente (BitChord PlayerClient.forStreamUrl — la URL lleva el
    // cliente en `c=`). googlevideo compara esos headers con los de la
    // petición que creó la URL y si no coinciden estrangula la descarga
    // (la rola tardaba en cargar aunque el resolve fuera de 0.5 s). La
    // URL de VISIONOS se pide con headers VISIONOS; la de yt-dlp (plan
    // B, cliente android) con headers android. Los archivos locales
    // (content:// y file://) no pasan por HTTP: DefaultDataSource los
    // resuelve con sus fuentes locales, así que estos headers solo
    // afectan a los streams de YouTube.
    private val streamHttpDataSourceFactory = ClientAwareHttpDataSourceFactory()

    // Wake lock parcial: la CPU no se duerme a mitad de una rola local en
    // segundo plano; sin esto la reproducción se corta al apagar la pantalla.
    // Audio focus (v1.12.0): contenido música / uso media y
    // handleAudioFocus = true — ExoPlayer pide el foco al sonar y lo
    // suelta al parar. Si otra app suena (llamada, video, otro
    // reproductor), la pérdida de foco PAUSA nuestra música; la
    // pérdida transitoria pausa y reanuda sola al recuperar el foco;
    // "can duck" solo baja el volumen mientras dura. La MediaSession
    // de PlaybackService no necesita nada más: el foco vive en el
    // reproductor que la sesión envuelve.
    val player: ExoPlayer = ExoPlayer.Builder(context)
        .setWakeMode(C.WAKE_MODE_LOCAL)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .setUsage(C.USAGE_MEDIA)
                .build(),
            true
        )
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(context)
                .setDataSourceFactory(
                    DefaultDataSource.Factory(context, streamHttpDataSourceFactory)
                )
        )
        .build()

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    // La posición va en su propio flujo (v1.8): el ticker la actualiza
    // cada 500 ms y SOLO el slider/la hora del reproductor la leen. Si
    // fuera parte de PlayerState, cada tick recompondría el reproductor
    // completo — incluido el fondo a pantalla completa — y el A07 se
    // lagueaba.
    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    // Posición a ritmo de frame SOLO para la letra (v1.10.3, punto 2):
    // el ticker de 500 ms hacía que el barrido de la letra saltara a
    // ~2 fps. Este flujo se actualiza cada ~16 ms y solo lo lee la
    // vista de letra (en fase de dibujo), así no recompone el resto
    // del reproductor.
    private val _lyricsPositionMs = MutableStateFlow(0L)
    val lyricsPositionMs: StateFlow<Long> = _lyricsPositionMs.asStateFlow()

    // Likes solo en memoria (sin persistir): la clave es título+canal,
    // porque la URL del stream cambia en cada resolve.
    private val likedKeys = mutableSetOf<String>()
    private fun likeKey(track: PlayerTrack) = "${track.title}|${track.channel}"
    private fun isLiked(track: PlayerTrack) = likeKey(track) in likedKeys

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tickerJob: Job? = null
    private var lyricsTickerJob: Job? = null
    private var originalQueue: List<PlayerTrack> = emptyList()

    // Salida de audio remota (v1.12.0, Mornye §10): mientras hay un
    // sink activo (Cast/DLNA/FCast), la reproducción va por él y NO
    // por el ExoPlayer. El tempo/pitch NO se aplica al castear: el
    // receptor suena normal. El refill de autoplay no corre mientras
    // se castea (los avisos onQueueRunningLow/onPlaybackEnded solo
    // los dispara el ExoPlayer, que está parado). Al desconectar,
    // resumeLocalAfterCast vuelve al ExoPlayer en la posición del sink.
    var remoteSink: RemoteSink? = null

    /** Traduce un uri de la app a URL servible por el receptor
     * (remota tal cual, local por el servidor HTTP embebido). */
    var remoteUrlResolver: ((String) -> String?)? = null

    private val isCasting: Boolean get() = remoteSink?.isCasting == true

    private fun remoteUrlFor(track: PlayerTrack): String? =
        remoteUrlResolver?.invoke(track.uri) ?: track.uri

    /** Carga una rola en el receptor (si se puede servir su URL) y
     * actualiza el estado visible. Devuelve false si no se pudo. */
    private fun loadRemote(track: PlayerTrack): Boolean {
        val sink = remoteSink ?: return false
        val url = remoteUrlFor(track) ?: return false
        sink.load(url, track)
        startTicker()
        return true
    }

    /** Vuelve al ExoPlayer tras desconectar el receptor: misma cola,
     * misma rola, posición del sink; suena si sonaba. Si la rola
     * actual es el placeholder de carga (uri vacía), no se toca el
     * ExoPlayer: la resolución pendiente la pondrá al llegar. */
    fun resumeLocalAfterCast(positionMs: Long, wasPlaying: Boolean) {
        remoteSink = null
        stopTicker()
        val tracks = _state.value.queue
        val index = _state.value.currentIndex
        if (tracks.isEmpty() || index !in tracks.indices) return
        val track = tracks[index]
        if (track.uri.isBlank()) return
        applyToPlayer(tracks, index, positionMs)
        player.prepare()
        if (wasPlaying) player.play() else player.pause()
        updatePosition()
    }

    // Autoplay (v1.11.0): avisos para que el ViewModel rellene la
    // cola con el autoplay real de YouTube Music antes de que se
    // acabe. onQueueRunningLow se dispara cuando la rola que
    // empieza a sonar es la última de la cola (ya no queda ninguna
    // después): el ViewModel pide el next del video actual y agrega
    // las similares. onPlaybackEnded se dispara cuando el
    // reproductor se quedó sin rolas (STATE_ENDED): último intento
    // de rellenar y seguir. Las pone el ViewModel en su init.
    var onQueueRunningLow: ((PlayerTrack) -> Unit)? = null
    var onPlaybackEnded: (() -> Unit)? = null

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.update { it.copy(isPlaying = isPlaying) }
                if (isPlaying) startTicker() else stopTicker()
                updatePosition()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                _state.update {
                    it.copy(
                        isBuffering = playbackState == Player.STATE_BUFFERING,
                        // Al llegar a READY después de un adelanto, el
                        // seek ya terminó: el icono vuelve a ser el real.
                        isSeeking = if (playbackState == Player.STATE_READY) false else it.isSeeking
                    )
                }
                // Autoplay (v1.11.0): sin rolas que seguir, avisar
                // para un último intento de rellenar con el autoplay
                // real y seguir sonando.
                if (playbackState == Player.STATE_ENDED) {
                    onPlaybackEnded?.invoke()
                }
                updatePosition()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val index = mediaItem?.mediaId?.toIntOrNull() ?: return
                val queue = _state.value.queue
                if (index in queue.indices) {
                    _state.update {
                        it.copy(
                            current = queue[index],
                            currentIndex = index,
                            isLiked = isLiked(queue[index])
                        )
                    }
                    // Autoplay (v1.11.0): la rola que empieza es la
                    // última de la cola: avisar para rellenar con
                    // similares del autoplay real antes de que se
                    // acabe la música.
                    if (index == queue.size - 1) {
                        onQueueRunningLow?.invoke(queue[index])
                    }
                }
                updatePosition()
            }

            override fun onPlayerError(error: PlaybackException) {
                // Un archivo local malo no debe cerrar la app: se registra y
                // se salta a la siguiente rola; si no hay más, se queda parado.
                AppLog.logAction(
                    context,
                    "player ERROR: ${error.errorCodeName} ${error.message} " +
                        "(rola=${_state.value.current?.title})"
                )
                if (player.hasNextMediaItem()) {
                    player.seekToNextMediaItem()
                    player.prepare()
                    player.play()
                } else {
                    stopTicker()
                    _state.update { it.copy(isPlaying = false, isBuffering = false, isSeeking = false) }
                }
            }
        })
    }

    fun playQueue(tracks: List<PlayerTrack>, index: Int) {
        if (tracks.isEmpty() || index !in tracks.indices) return
        AppLog.logAction(
            context,
            "player playQueue: ${tracks[index].title} (${tracks.size} en cola)"
        )
        originalQueue = tracks
        _state.update {
            it.copy(
                queue = tracks,
                current = tracks[index],
                currentIndex = index,
                shuffle = false,
                isLoadingStream = false,
                isLiked = isLiked(tracks[index])
            )
        }
        if (isCasting) {
            loadRemote(tracks[index])
            _state.update { it.copy(isPlaying = true) }
            startPlaybackService()
            return
        }
        applyToPlayer(tracks, index, 0L)
        player.prepare()
        player.play()
        startPlaybackService()
    }

    private fun applyToPlayer(tracks: List<PlayerTrack>, index: Int, positionMs: Long) {
        player.setMediaItems(
            tracks.mapIndexed { i, track -> track.toMediaItem(i.toString()) },
            index,
            positionMs
        )
    }

    fun playStream(url: String, title: String, channel: String, thumbnail: String, isVideo: Boolean, videoId: String = "") {
        val track = PlayerTrack(
            title = title,
            channel = channel,
            thumbnailUrl = thumbnail,
            uri = url,
            isVideo = isVideo,
            videoId = videoId
        )
        AppLog.logAction(
            context,
            "player playStream: $title (${if (isVideo) "video" else "audio"})"
        )
        originalQueue = listOf(track)
        _state.update { it.copy(queue = listOf(track), current = track, currentIndex = 0, shuffle = false, isLoadingStream = false) }
        if (isCasting) {
            loadRemote(track)
            _state.update { it.copy(isPlaying = true) }
            startPlaybackService()
            return
        }
        player.setMediaItem(track.toMediaItem("0"))
        player.prepare()
        player.play()
        startPlaybackService()
    }

    // Muestra la rola en el reproductor ANTES de que se resuelva su
    // stream: el reproductor completo se abre al instante con la imagen
    // y "Cargando…", y la reproducción arranca cuando llega la URL. No
    // toca el ExoPlayer (uri vacía): solo es el estado visible.
    fun showLoadingTrack(title: String, channel: String, thumbnail: String, isVideo: Boolean, videoId: String = "") {
        val track = PlayerTrack(title, channel, thumbnail, "", isVideo, videoId)
        originalQueue = listOf(track)
        _state.update {
            it.copy(
                queue = listOf(track),
                current = track,
                currentIndex = 0,
                shuffle = false,
                isLoadingStream = true,
                isBuffering = true,
                isLiked = isLiked(track)
            )
        }
    }

    // Agrega una rola resuelta por stream al final de la cola sin cortar
    // la que está sonando (para las playlists de YT Music, que se van
    // resolviendo en segundo plano mientras suena la primera).
    fun appendStreamTrack(url: String, title: String, channel: String, thumbnail: String, isVideo: Boolean, videoId: String = "") {
        val track = PlayerTrack(title, channel, thumbnail, url, isVideo, videoId)
        val queue = _state.value.queue + track
        val index = queue.size - 1
        originalQueue = originalQueue + track
        _state.update { it.copy(queue = queue) }
        if (isCasting) return
        runCatching {
            player.addMediaItem(track.toMediaItem(index.toString()))
            // Autoplay (v1.11.0): si el reproductor ya se había
            // quedado sin rolas (STATE_ENDED) y acaba de llegar una
            // nueva, seguir con ella en vez de quedarse parado con
            // cola nueva.
            if (player.playbackState == Player.STATE_ENDED && player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
                player.play()
            }
        }
    }

    fun togglePlay() {
        if (_state.value.current == null) return
        if (isCasting) {
            val sink = remoteSink ?: return
            val playing = _state.value.isPlaying
            if (playing) sink.pause() else sink.play()
            _state.update { it.copy(isPlaying = !playing) }
            if (playing) stopTicker() else startTicker()
            return
        }
        if (player.isPlaying) player.pause() else player.play()
    }

    fun seekTo(ms: Long) {
        if (isCasting) {
            remoteSink?.seekTo(ms.coerceAtLeast(0L))
            updatePosition()
            return
        }
        // Adelanto sin pausa (v1.10): si estaba sonando, el seek NO
        // pausa el reproductor — solo queda cargando (isSeeking) hasta
        // que ExoPlayer llega a READY en la posición nueva. El
        // playWhenReady se queda en true todo el tiempo.
        if (player.isPlaying) {
            _state.update { it.copy(isSeeking = true) }
        }
        player.seekTo(ms.coerceIn(0L, player.duration.coerceAtLeast(0L)))
        updatePosition()
    }

    fun next() {
        if (isCasting) {
            val state = _state.value
            val nextIndex = state.currentIndex + 1
            if (nextIndex !in state.queue.indices) return
            val track = state.queue[nextIndex]
            _state.update { it.copy(current = track, currentIndex = nextIndex, isLiked = isLiked(track)) }
            loadRemote(track)
            return
        }
        if (player.hasNextMediaItem()) player.seekToNextMediaItem()
    }

    fun previous() {
        if (isCasting) {
            val state = _state.value
            val prevIndex = state.currentIndex - 1
            if (prevIndex !in state.queue.indices) return
            val track = state.queue[prevIndex]
            _state.update { it.copy(current = track, currentIndex = prevIndex, isLiked = isLiked(track)) }
            loadRemote(track)
            return
        }
        if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem()
    }

    fun cycleRepeatMode() {
        val next = when (_state.value.repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        _state.update { it.copy(repeatMode = next) }
        player.repeatMode = when (next) {
            RepeatMode.OFF -> Player.REPEAT_MODE_OFF
            RepeatMode.ALL -> Player.REPEAT_MODE_ALL
            RepeatMode.ONE -> Player.REPEAT_MODE_ONE
        }
    }

    fun toggleShuffle() {
        val state = _state.value
        val current = state.current
        if (current == null) {
            _state.update { it.copy(shuffle = !it.shuffle) }
            return
        }
        if (isCasting) {
            // Solo se reordena el estado: el receptor sigue con la
            // rola actual y next/previous usan el orden nuevo.
            if (!state.shuffle) {
                val rest = state.queue.filterIndexed { i, _ -> i != state.currentIndex }.shuffled()
                _state.update { it.copy(queue = listOf(current) + rest, currentIndex = 0, shuffle = true) }
            } else {
                val restored = originalQueue
                val index = restored.indexOfFirst { it == current }.takeIf { it >= 0 } ?: 0
                _state.update { it.copy(queue = restored, currentIndex = index, shuffle = false) }
            }
            return
        }
        val position = player.currentPosition
        val wasPlaying = player.isPlaying
        if (!state.shuffle) {
            val rest = state.queue.filterIndexed { i, _ -> i != state.currentIndex }.shuffled()
            val newQueue = listOf(current) + rest
            _state.update { it.copy(queue = newQueue, currentIndex = 0, shuffle = true) }
            applyToPlayer(newQueue, 0, position)
        } else {
            val restored = originalQueue
            val index = restored.indexOfFirst { it == current }.takeIf { it >= 0 } ?: 0
            _state.update { it.copy(queue = restored, currentIndex = index, shuffle = false) }
            applyToPlayer(restored, index, position)
        }
        player.prepare()
        if (wasPlaying) player.play()
    }

    fun setPlaybackSpeed(speed: Float) {
        _state.update { it.copy(playbackSpeed = speed) }
        // Al castear el tempo se ignora: el receptor suena normal.
        if (!isCasting) player.setPlaybackSpeed(speed)
    }

    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        _state.update { it.copy(volume = clamped) }
        if (isCasting) {
            remoteSink?.setVolume(clamped)
        } else {
            player.volume = clamped
        }
    }

    fun toggleLike() {
        val current = _state.value.current ?: return
        val key = likeKey(current)
        if (key in likedKeys) likedKeys.remove(key) else likedKeys.add(key)
        _state.update { it.copy(isLiked = key in likedKeys) }
    }

    fun seekRelative(seconds: Long) {
        seekTo(player.currentPosition + seconds * 1000L)
    }

    fun playAt(index: Int) {
        val queue = _state.value.queue
        if (index !in queue.indices) return
        if (isCasting) {
            val track = queue[index]
            _state.update { it.copy(current = track, currentIndex = index, isLiked = isLiked(track)) }
            loadRemote(track)
            return
        }
        player.seekTo(index, 0L)
        player.prepare()
        player.play()
    }

    fun stop() {
        AppLog.logAction(context, "player stop")
        stopTicker()
        if (isCasting) remoteSink?.stop()
        player.stop()
        originalQueue = emptyList()
        _positionMs.value = 0L
        _lyricsPositionMs.value = 0L
        // El volumen es propiedad del player (persiste entre rolas): no
        // resetearlo al parar.
        _state.update { PlayerState(volume = it.volume) }
        runCatching { context.stopService(Intent(context, PlaybackService::class.java)) }
    }

    fun release() {
        AppLog.logAction(context, "player release")
        stopTicker()
        runCatching { context.stopService(Intent(context, PlaybackService::class.java)) }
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
        // Bucle a ritmo de frame para el barrido de la letra (v1.10.3,
        // punto 2): lee la posición real del player en cada vuelta, sin
        // acumular deriva (el valor se lee fresco; el delay solo marca
        // el ritmo). Solo lo consume la vista de letra.
        lyricsTickerJob?.cancel()
        lyricsTickerJob = scope.launch {
            while (true) {
                runCatching {
                    // Mientras se castea, la posición viene del receptor.
                    val sink = remoteSink
                    _lyricsPositionMs.value = if (sink != null && sink.isCasting) {
                        sink.positionMs.coerceAtLeast(0L)
                    } else {
                        player.currentPosition.coerceAtLeast(0L)
                    }
                }
                delay(16)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
        lyricsTickerJob?.cancel()
        lyricsTickerJob = null
    }

    private fun updatePosition() {
        // Mientras se castea, la posición/duración/estado vienen del
        // receptor, no del ExoPlayer (que está parado).
        val sink = remoteSink
        if (sink != null && sink.isCasting) {
            _positionMs.value = sink.positionMs.coerceAtLeast(0L)
            _lyricsPositionMs.value = _positionMs.value
            val duration = sink.durationMs.coerceAtLeast(0L)
            _state.update {
                it.copy(
                    durationMs = if (duration != it.durationMs) duration else it.durationMs,
                    isPlaying = sink.isPlaying
                )
            }
            return
        }
        // Tras release() el player ya no admite consultas: no dejar que un
        // ticker tardío tumbe la app con IllegalStateException. La
        // posición va a su propio flujo (el slider la lee solo); la
        // duración solo toca el estado si cambió, para no recomponer el
        // reproductor entero en cada tick.
        runCatching {
            _positionMs.value = player.currentPosition.coerceAtLeast(0L)
            // El seek / cambio de rola / pausa actualiza también la
            // posición de la letra al instante (el bucle de 16 ms solo
            // corre mientras suena).
            _lyricsPositionMs.value = _positionMs.value
            val duration = player.duration.coerceAtLeast(0L)
            if (duration != _state.value.durationMs) {
                _state.update { it.copy(durationMs = duration) }
            }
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

/**
 * Factoría HTTP que viste cada petición con los headers del cliente que
 * creó la URL que se va a descargar (ver `streamClientHeaders`): el
 * delegado se crea en [ClientAwareHttpDataSource.open], cuando ya se
 * conoce la URI. Solo se usa para http(s); los archivos locales los
 * resuelve DefaultDataSource por otro camino y nunca llegan aquí.
 */
private class ClientAwareHttpDataSourceFactory : DataSource.Factory {
    override fun createDataSource(): DataSource = ClientAwareHttpDataSource()
}

private class ClientAwareHttpDataSource : DataSource {

    private var delegate: DataSource? = null
    private var openedUri: Uri? = null
    private val pendingListeners = mutableListOf<TransferListener>()

    override fun open(dataSpec: DataSpec): Long {
        val headers = streamClientHeaders(dataSpec.uri.toString())
        val factory = DefaultHttpDataSource.Factory()
            .setUserAgent(headers["User-Agent"] ?: VISIONOS_USER_AGENT)
            .setDefaultRequestProperties(headers.filterKeys { it != "User-Agent" })
        val created = factory.createDataSource()
        pendingListeners.forEach { created.addTransferListener(it) }
        delegate = created
        openedUri = dataSpec.uri
        return created.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        delegate?.read(buffer, offset, length) ?: -1

    override fun getUri(): Uri? = openedUri

    override fun getResponseHeaders(): Map<String, List<String>> =
        delegate?.responseHeaders ?: emptyMap()

    override fun close() {
        delegate?.close()
        delegate = null
        openedUri = null
    }

    override fun addTransferListener(transferListener: TransferListener) {
        pendingListeners += transferListener
        delegate?.addTransferListener(transferListener)
    }
}
