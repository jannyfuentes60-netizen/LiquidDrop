package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.LiquidDropApp
import com.example.data.local.DownloadEntity
import com.example.data.local.SearchHistoryEntity
import com.example.data.local.UserDownloadPreferences
import com.example.data.external.ExternalSearchUiState
import com.example.data.external.ExternalTrack
import com.example.data.external.SearchSource
import com.example.data.external.SpotifyDeezerRepository
import com.example.data.ytdlp.DownloadedFileResult
import com.example.data.ytdlp.YoutubeDlRepository.ArtistPage
import com.example.data.ytdlp.YoutubeDlRepository.HomeSection
import com.example.data.ytdlp.normalizedArtistName
import com.example.data.ytdlp.splitArtistNames
import com.example.model.AudioFormatOption
import com.example.model.DownloadConfig
import com.example.model.DownloadMode
import com.example.model.DownloadStatus
import com.example.model.QualityOption
import com.example.model.EngineInitState
import com.example.model.MediaItem
import com.example.model.VideoFormatOption
import com.example.model.defaultAudioQualities
import com.example.model.defaultVideoQualities
import com.example.player.PlayerState
import com.example.player.PlayerTrack
import com.example.player.RepeatMode
import com.example.util.AppLog
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.Locale

// Flag de la restauración de Biblioteca (una sola vez, primer arranque).
private const val LIBRARY_RESTORE_DONE_KEY = "library_restore_done_v1"

data class DiscoverUiState(
    val query: String = "",
    val isSearching: Boolean = false,
    val isAnalyzingLink: Boolean = false,
    val searchResults: List<MediaItem> = emptyList(),
    // Búsqueda de YouTube Music con tipos (v1.10): canciones en
    // tarjetas cuadradas, videos en su sección, álbumes/artistas
    // como listas. Si YTM falla, todo cae en searchResults (yt-dlp).
    val searchSongs: List<MediaItem> = emptyList(),
    val searchVideos: List<MediaItem> = emptyList(),
    val searchLists: List<MediaItem> = emptyList(),
    val searchRecommendations: List<MediaItem> = emptyList(),
    val hasSearched: Boolean = false,
    val searchError: String? = null,
    val homeSections: List<HomeSection> = emptyList(),
    val isLoadingHomeSections: Boolean = true,
    val isResolvingStream: Boolean = false,
    val resolvingTitle: String? = null,
    val selectedMediaForMenu: MediaItem? = null,
    val isLoadingMenuMetadata: Boolean = false,
    // Lista abierta (playlist/álbum de YT Music): su portada,
    // su nombre y sus rolas para elegir. Null = ninguna abierta.
    val selectedList: MediaItem? = null,
    val listTracks: List<MediaItem> = emptyList(),
    val isLoadingList: Boolean = false,
    // Artista abierto (v1.11.0, punto 6): su página real de YT
    // Music (más escuchadas, sencillos/EP, álbumes). artistItem es
    // el ítem que se abrió (título/portada mientras carga);
    // selectedArtist llega con el browse. Null = ninguno abierto.
    val artistItem: MediaItem? = null,
    val selectedArtist: ArtistPage? = null,
    val isLoadingArtist: Boolean = false,
    // Nombres de artista resueltos a browseId (clave = nombre
    // plegado): solo los resueltos son clicables en las tarjetas,
    // el reproductor y el detalle.
    val resolvedArtists: Map<String, String> = emptyMap()
)

// Letra de la rola que suena (v1.10, transcript de YouTube Music
// vía InnerTubeX): líneas con su tiempo de inicio para resaltar la
// que toca. Unavailable = la rola no trae letra o falló la petición.
sealed interface LyricsUiState {
    data object Idle : LyricsUiState
    data object Loading : LyricsUiState
    // Letra lista (v1.10.3, punto 5): source es el nombre para mostrar
    // del proveedor ganador ("LRCLIB", "lrc.red"...).
    data class Ready(
        val lines: List<com.example.data.ytdlp.YoutubeDlRepository.LyricLine>,
        val source: String
    ) : LyricsUiState
    // Sin letra (v1.10.3, punto 5): en qué fuentes se buscó, para
    // enseñarlo en la vista de letra.
    data class Unavailable(
        val attemptedProviders: List<String> =
            com.example.data.ytdlp.YoutubeDlRepository.LYRICS_PROVIDERS
    ) : LyricsUiState
}

// De dónde salió la rola que se puso (v1.10.2, punto 7): el
// respaldo de la cola solo vale si el contexto ES una lista real
// (sección de Explorar, playlist). En BÚSQUEDA los resultados NO
// son la cola: ahí el respaldo es solo el radio (o nada hasta que
// llegue). La página de artista no pasa por aquí: va por openArtist
// y su cola ya es la lista del artista (playArtistTrack).
enum class QueueOrigin { SECTION, SEARCH }

class MainViewModel(private val container: AppContainer) : ViewModel() {

    private val _discoverState = MutableStateFlow(DiscoverUiState())
    val discoverState: StateFlow<DiscoverUiState> = _discoverState.asStateFlow()

    val engineState: StateFlow<EngineInitState> = LiquidDropApp.engineState

    val downloads: StateFlow<List<DownloadEntity>> = container.downloadManager.allDownloads
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeDownloadCount: StateFlow<Int> = container.downloadManager.activeDownloads
        .combine(MutableStateFlow(Unit)) { list, _ -> list.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val recentQueries: StateFlow<List<SearchHistoryEntity>> =
        container.database.searchHistoryDao().observeRecentQueries()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val userPreferences: StateFlow<UserDownloadPreferences> =
        container.preferencesRepository.preferencesFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserDownloadPreferences())

    val playerState: StateFlow<PlayerState> = container.playerManager.state

    // Posición en su propio flujo: solo el slider/la hora del
    // reproductor la leen, para que el ticker no recomponga todo.
    val playerPositionMs: StateFlow<Long> = container.playerManager.positionMs

    // Posición a ritmo de frame SOLO para la letra (v1.10.3, punto 2):
    // la vista de letra la lee en fase de dibujo, sin recomponer.
    val playerLyricsPositionMs: StateFlow<Long> =
        container.playerManager.lyricsPositionMs

    // --- Fuentes externas: Spotify y Deezer (v1.12.0) ---
    // Catálogo por API pública; el audio se empareja con YouTube
    // Music y se descarga/reproduce con el flujo de siempre. El
    // repositorio se construye aquí porque AppContainer no se toca
    // en este batch (el coordinador lo mueve ahí si lo prefiere).
    private val externalRepository = SpotifyDeezerRepository(
        container.application,
        container.preferencesRepository,
        container.youtubeDlRepository
    )

    private val _searchSource = MutableStateFlow(SearchSource.YOUTUBE)
    val searchSource: StateFlow<SearchSource> = _searchSource.asStateFlow()

    fun setSearchSource(source: SearchSource) {
        _searchSource.value = source
        if (source != SearchSource.YOUTUBE) {
            _externalSearchState.value = ExternalSearchUiState.Idle
        }
    }

    private val _externalSearchState =
        MutableStateFlow<ExternalSearchUiState>(ExternalSearchUiState.Idle)
    val externalSearchState: StateFlow<ExternalSearchUiState> =
        _externalSearchState.asStateFlow()

    // Spotify configurado = Client ID y Secret no vacíos en DataStore.
    val spotifyConfigured: StateFlow<Boolean> = userPreferences
        .map {
            it.spotifyClientId.isNotBlank() && it.spotifyClientSecret.isNotBlank()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun setSpotifyClientId(id: String) = viewModelScope.launch {
        container.preferencesRepository.setSpotifyClientId(id.trim())
    }

    fun setSpotifyClientSecret(secret: String) = viewModelScope.launch {
        container.preferencesRepository.setSpotifyClientSecret(secret.trim())
    }

    // Pide un token con las credenciales guardadas: "OK" o el error.
    suspend fun testSpotifyCredentials(): Result<String> =
        externalRepository.testSpotifyCredentials()

    private var externalSearchJob: Job? = null

    // Búsqueda en la fuente activa (Spotify/Deezer). Si la query es
    // un enlace de Spotify/Deezer, se resuelve como tal; si la
    // fuente es YouTube, es la búsqueda normal de siempre.
    fun submitExternalQuery(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        if (_searchSource.value == SearchSource.YOUTUBE) {
            submitQuery(trimmed)
            return
        }
        if (externalRepository.parseExternalLink(trimmed) != null) {
            resolveExternalLink(trimmed)
            return
        }
        if (_searchSource.value == SearchSource.SPOTIFY && !spotifyConfigured.value) {
            _externalSearchState.value = ExternalSearchUiState.NeedsSpotifyCredentials
            return
        }
        externalSearchJob?.cancel()
        _externalSearchState.value = ExternalSearchUiState.Loading
        externalSearchJob = viewModelScope.launch {
            val source = _searchSource.value
            val result = externalRepository.search(source, trimmed)
            _externalSearchState.value = result.fold(
                onSuccess = { tracks ->
                    if (tracks.isEmpty()) {
                        ExternalSearchUiState.Error("No se encontraron resultados.")
                    } else {
                        ExternalSearchUiState.Ready(tracks, source)
                    }
                },
                onFailure = { error ->
                    externalErrorState(error.message ?: "Error al buscar.")
                }
            )
        }
    }

    // Resuelve un enlace de Spotify/Deezer: rola suelta -> Ready de
    // 1; álbum/playlist/artista -> Ready con sus rolas y el título
    // de la colección.
    fun resolveExternalLink(url: String) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return
        externalSearchJob?.cancel()
        _externalSearchState.value = ExternalSearchUiState.Loading
        externalSearchJob = viewModelScope.launch {
            val result = externalRepository.resolveLink(trimmed)
            _externalSearchState.value = result.fold(
                onSuccess = { resolved ->
                    if (resolved.tracks.isEmpty()) {
                        ExternalSearchUiState.Error("Ese enlace no trae rolas.")
                    } else {
                        ExternalSearchUiState.Ready(
                            resolved.tracks,
                            resolved.source,
                            resolved.title
                        )
                    }
                },
                onFailure = { error ->
                    externalErrorState(error.message ?: "No se pudo abrir ese enlace.")
                }
            )
        }
    }

    // Sin credenciales de Spotify -> NeedsSpotifyCredentials (para
    // que la UI abra Ajustes); cualquier otro fallo -> Error.
    private fun externalErrorState(message: String): ExternalSearchUiState =
        if (message.contains("Faltan las credenciales de Spotify")) {
            ExternalSearchUiState.NeedsSpotifyCredentials
        } else {
            ExternalSearchUiState.Error(message)
        }

    // Descarga una rola externa: se empareja con YouTube Music y se
    // encola en el MISMO DownloadManager que las descargas de
    // YouTube (misma entidad en Room, mismo servicio en primer
    // plano, mismo executeDownload con titleOverride = título de la
    // fuente, mismo publishToDeviceLibrary). El progreso llega por
    // onProgress desde la entidad y el Result trae el archivo
    // guardado cuando la descarga termina. Si se cancela la espera,
    // se cancela también la descarga.
    suspend fun downloadExternalTrack(
        track: ExternalTrack,
        mode: DownloadMode,
        videoFormat: VideoFormatOption? = null,
        audioFormat: AudioFormatOption? = null,
        selectedQuality: QualityOption? = null,
        onProgress: (Float, Long, String) -> Unit
    ): Result<DownloadedFileResult> {
        val matched = externalRepository.matchToYtm(track)
            ?: return Result.failure(
                IllegalStateException(
                    "No se encontró audio en YouTube Music para esta rola"
                )
            )
        val prefs = userPreferences.value
        // Formato/calidad: los que el usuario eligió en el menú; si
        // vienen null (p. ej. desde Compartir sin menú), las prefs.
        val resolvedVideoFormat = videoFormat ?: prefs.defaultVideoFormat
        val resolvedAudioFormat = audioFormat ?: prefs.defaultAudioFormat
        val resolvedQuality = selectedQuality ?: defaultQualityFor(mode, prefs)
        val config = DownloadConfig(
            media = matched.copy(
                title = track.title,
                channel = track.artists.joinToString(", ")
                    .ifBlank { matched.channel },
                thumbnailUrl = track.coverUrl.ifBlank { matched.thumbnailUrl }
            ),
            mode = mode,
            videoFormat = resolvedVideoFormat,
            audioFormat = resolvedAudioFormat,
            selectedQuality = resolvedQuality,
            embedMetadata = prefs.embedMetadata,
            includeSubtitles = false,
            titleOverride = track.title
        )
        val downloadId = container.downloadManager.enqueueDownload(config)
        return try {
            coroutineScope {
                val progressJob = launch {
                    container.downloadManager.allDownloads.collect { list ->
                        val entity = list.firstOrNull { it.id == downloadId }
                            ?: return@collect
                        onProgress(entity.progress, entity.etaSeconds, entity.statusLine)
                    }
                }
                try {
                    val terminal = container.downloadManager.allDownloads.first { list ->
                        val entity = list.firstOrNull { it.id == downloadId }
                        entity != null && entity.status in setOf(
                            DownloadStatus.COMPLETED.value,
                            DownloadStatus.FAILED.value,
                            DownloadStatus.CANCELLED.value
                        )
                    }.first { it.id == downloadId }
                    when (terminal.status) {
                        DownloadStatus.COMPLETED.value -> Result.success(
                            DownloadedFileResult(
                                uri = terminal.fileUri?.let { Uri.parse(it) },
                                absolutePath = terminal.filePath,
                                fileSizeBytes = terminal.fileSizeBytes,
                                fileName = terminal.filePath?.substringAfterLast('/')
                                    ?: "${track.title}.${
                                        if (mode == DownloadMode.VIDEO) {
                                            resolvedVideoFormat.ext
                                        } else {
                                            resolvedAudioFormat.ext
                                        }
                                    }"
                            )
                        )
                        DownloadStatus.CANCELLED.value -> Result.failure(
                            CancellationException("Descarga cancelada")
                        )
                        else -> Result.failure(
                            IllegalStateException(
                                terminal.errorMessage ?: "Falló la descarga"
                            )
                        )
                    }
                } finally {
                    progressJob.cancel()
                }
            }
        } catch (e: CancellationException) {
            container.downloadManager.cancelDownload(downloadId)
            throw e
        }
    }

    // Calidad por defecto según las prefs (igual que el menú de
    // formato de YouTube): altura para video, bitrate para audio.
    private fun defaultQualityFor(
        mode: DownloadMode,
        prefs: UserDownloadPreferences
    ): com.example.model.QualityOption {
        return if (mode == DownloadMode.VIDEO) {
            defaultVideoQualities()
                .firstOrNull { it.heightLimit == prefs.defaultVideoHeight }
                ?: defaultVideoQualities().first()
        } else {
            defaultAudioQualities()
                .firstOrNull { it.audioBitrate == prefs.defaultAudioBitrate }
                ?: defaultAudioQualities().first()
        }
    }

    // Reproduce una rola externa: se empareja con YouTube Music y
    // suena con el playStream existente (misma cola/autoplay).
    fun playExternalTrack(track: ExternalTrack) {
        viewModelScope.launch {
            val matched = externalRepository.matchToYtm(track)
            if (matched == null) {
                Toast.makeText(
                    container.application,
                    "No se encontró audio en YouTube Music para esta rola",
                    Toast.LENGTH_LONG
                ).show()
                AppLog.logAction(
                    container.application,
                    "externo reproducir FALLO (${track.title}): sin emparejado"
                )
                return@launch
            }
            playStream(
                matched.copy(
                    title = track.title,
                    channel = track.artists.joinToString(", ")
                        .ifBlank { matched.channel },
                    thumbnailUrl = track.coverUrl.ifBlank { matched.thumbnailUrl }
                ),
                isVideo = false
            )
        }
    }

    val player: ExoPlayer
        get() = container.playerManager.player

    // Letra de la rola actual (v1.10.2). Se pide cuando cambia la rola
    // que suena; el videoId viene del PlayerTrack (vacío en locales,
    // que no tienen letra). El título/artista/duración alimentan los
    // proveedores externos (LRCLIB, lrc.red, Unison).
    private val _lyricsState = MutableStateFlow<LyricsUiState>(LyricsUiState.Idle)
    val lyricsState: StateFlow<LyricsUiState> = _lyricsState.asStateFlow()
    private var lyricsJob: Job? = null

    fun loadLyrics(videoId: String, title: String = "", artist: String = "", durationMs: Long = 0L) {
        lyricsJob?.cancel()
        if (videoId.isBlank()) {
            _lyricsState.value = LyricsUiState.Unavailable()
            return
        }
        lyricsJob = viewModelScope.launch {
            _lyricsState.value = LyricsUiState.Loading
            val result = container.youtubeDlRepository.fetchLyrics(
                videoId, title, artist, durationMs
            )
            _lyricsState.value = result.fold(
                onSuccess = { LyricsUiState.Ready(it.lines, it.source) },
                onFailure = { LyricsUiState.Unavailable() }
            )
        }
    }

    fun clearLyrics() {
        lyricsJob?.cancel()
        _lyricsState.value = LyricsUiState.Idle
    }

    private val _isPlayerExpanded = MutableStateFlow(false)
    val isPlayerExpanded: StateFlow<Boolean> = _isPlayerExpanded.asStateFlow()

    fun togglePlay() = container.playerManager.togglePlay()

    fun seekTo(ms: Long) = container.playerManager.seekTo(ms)

    fun playNext() = container.playerManager.next()

    fun playPrevious() = container.playerManager.previous()

    fun cycleRepeatMode() = container.playerManager.cycleRepeatMode()

    fun toggleShuffle() = container.playerManager.toggleShuffle()

    fun setPlaybackSpeed(speed: Float) = container.playerManager.setPlaybackSpeed(speed)

    fun setVolume(volume: Float) = container.playerManager.setVolume(volume)

    fun toggleLike() = container.playerManager.toggleLike()

    fun seekRelative(seconds: Long) = container.playerManager.seekRelative(seconds)

    fun playQueueTrack(index: Int) = container.playerManager.playAt(index)

    fun expandPlayer() {
        _isPlayerExpanded.update { true }
    }

    fun collapsePlayer() {
        _isPlayerExpanded.update { false }
    }

    fun stopPlayback() {
        container.playerManager.stop()
        collapsePlayer()
    }

    fun playDownload(entity: DownloadEntity) {
        val playable = downloads.value.filter { record ->
            DownloadStatus.fromValue(record.status) == DownloadStatus.COMPLETED &&
                (!record.fileUri.isNullOrBlank() || !record.filePath.isNullOrBlank())
        }
        val index = playable.indexOfFirst { it.id == entity.id }
        if (index < 0) return
        val tracks = playable.map { record ->
            val uri = record.fileUri?.takeIf { it.startsWith("content://") }
                ?: record.filePath.orEmpty()
            PlayerTrack(
                title = record.title,
                channel = record.channel,
                thumbnailUrl = record.thumbnailUrl,
                uri = uri,
                isVideo = record.mode == DownloadMode.VIDEO.name
            )
        }
        resetAutoplay()
        container.playerManager.playQueue(tracks, index)
    }

    // Reproduce por STREAM (sin descargar nada): resuelve la URL directa
    // con yt-dlp y la pasa al ExoPlayer que ya existe. Canción = solo
    // sonido con la imagen; video = video en el reproductor completo.
    // La cola es la rola + el autoplay REAL de YouTube Music para esa
    // rola (next "A continuación", rolas similares en su orden,
    // v1.11.0); si el autoplay falla, el radio RDAMVM (v1.10), y
    // queueContext solo queda como respaldo si el radio falla — y
    // solo cuando el contexto es una lista real (SECTION). En SEARCH
    // el respaldo es vacío: la cola NO es los resultados de la
    // búsqueda. La siguiente rola se resuelve PRIMERO (antes que el
    // resto) para que esté lista cuanto antes. Cuando la cola se
    // acaba, el autoplay se vuelve a pedir para la rola actual
    // (refillAutoplay), así la música no se agota nunca.
    private var streamJob: Job? = null

    fun playStream(
        item: MediaItem,
        isVideo: Boolean,
        queueContext: List<MediaItem> = emptyList(),
        queueOrigin: QueueOrigin = QueueOrigin.SECTION
    ) {
        // Una playlist/álbum/artista de YT Music no es una rola: se abre
        // su pantalla para elegir qué escuchar, no suena sola. El
        // artista va a su página propia (openArtist), lo demás a la
        // lista genérica (openList).
        if (item.browseId != null) {
            if (isArtistItem(item)) openArtist(item) else openList(item)
            return
        }
        streamJob?.cancel()
        resetAutoplay()
        // Cola de respaldo: la rola tocada + las siguientes canciones
        // de su lista (máx. 10). Las playlists dentro de la lista se
        // saltan: no son una rola suelta y se abren por su propio
        // camino (openList). En SEARCH no hay respaldo de contexto.
        val startIndex = queueContext.indexOfFirst { it.id == item.id }.takeIf { it >= 0 } ?: 0
        val queueItems = if (queueContext.isEmpty() || queueOrigin == QueueOrigin.SEARCH) {
            listOf(item)
        } else {
            listOf(item) + queueContext.drop(startIndex + 1)
                .filter { it.browseId == null && it.id != item.id }
                .take(10)
        }
        // El reproductor se abre AL INSTANTE con la rola y "Cargando…";
        // la URL se resuelve en segundo plano y suena cuando llega.
        container.playerManager.showLoadingTrack(
            item.title, item.channel, item.thumbnailUrl, isVideo, item.id
        )
        expandPlayer()
        streamJob = viewModelScope.launch {
            _discoverState.update {
                it.copy(isResolvingStream = true, resolvingTitle = item.title, searchError = null)
            }
            val result = container.youtubeDlRepository.resolveStreamUrl(item, isVideo)
            result.fold(
                onSuccess = { url ->
                    _discoverState.update {
                        it.copy(isResolvingStream = false, resolvingTitle = null)
                    }
                    container.playerManager.playStream(
                        url,
                        item.title,
                        item.channel,
                        item.thumbnailUrl,
                        isVideo,
                        item.id
                    )
                    // Cola (v1.11.0, punto 13): primero el autoplay
                    // REAL de YouTube Music para esa rola (next "A
                    // continuación", en su orden, NO barajado). Si el
                    // autoplay falla o viene vacío, el radio RDAMVM
                    // (v1.10, barajado como siempre). Si eso también
                    // falla, el resto de la lista de donde salió la
                    // rola. La cola ya no se agota en la sección:
                    // cuando se acabe, refillAutoplay pide el autoplay
                    // de la rola que suene en ese momento.
                    val autoplay =
                        container.youtubeDlRepository.fetchAutoplay(item.id, 15)
                    val recommendations = if (autoplay.isEmpty()) {
                        container.youtubeDlRepository.fetchRecommendations(item.id, 15)
                    } else {
                        emptyList<MediaItem>()
                    }
                    val tail = when {
                        autoplay.isNotEmpty() -> autoplay
                        recommendations.isNotEmpty() -> recommendations.shuffled()
                        else -> queueItems.drop(1)
                    }
                    resolveAndAppendTail(tail, isVideo)
                },
                onFailure = { error ->
                    _discoverState.update {
                        it.copy(
                            isResolvingStream = false,
                            resolvingTitle = null,
                            searchError = "No se pudo cargar la rola, inténtalo de nuevo."
                        )
                    }
                    failStream(item, error.message ?: "error")
                }
            )
        }
    }

    // Resuelve en segundo plano las siguientes rolas de la cola y las
    // agrega al reproductor sin cortar la que suena. La INMEDIATA
    // siguiente se resuelve primero (una sola, esperando a que llegue)
    // para que el botón "siguiente" funcione cuanto antes; el resto va
    // en paralelo (máx. 3 a la vez). Se detiene solo si se paró la
    // reproducción o se picó otra rola (el job se cancela).
    private suspend fun resolveAndAppendTail(items: List<MediaItem>, isVideo: Boolean) {
        if (items.isEmpty()) return
        val next = items.first()
        if (container.playerManager.state.value.current != null) {
            val url = container.youtubeDlRepository
                .resolveStreamUrl(next, isVideo).getOrNull()
            if (url != null && container.playerManager.state.value.current != null) {
                container.playerManager.appendStreamTrack(
                    url,
                    next.title,
                    next.channel,
                    next.thumbnailUrl,
                    isVideo,
                    next.id
                )
            }
        }
        val rest = items.drop(1)
        if (rest.isEmpty()) return
        val semaphore = Semaphore(3)
        coroutineScope {
            rest.map { track ->
                async {
                    semaphore.withPermit {
                        if (container.playerManager.state.value.current == null) return@withPermit
                        val url = container.youtubeDlRepository
                            .resolveStreamUrl(track, isVideo).getOrNull()
                            ?: return@withPermit
                        if (container.playerManager.state.value.current == null) return@withPermit
                        container.playerManager.appendStreamTrack(
                            url,
                            track.title,
                            track.channel,
                            track.thumbnailUrl,
                            isVideo,
                            track.id
                        )
                    }
                }
            }.awaitAll()
        }
    }

    // Autoplay real (v1.11.0, punto 13): la cola ya no se agota en
    // la sección original. El PlayerManager avisa cuando la rola
    // que empieza es la última de la cola (onQueueRunningLow) o
    // cuando el reproductor se quedó sin rolas (onPlaybackEnded):
    // aquí se pide el autoplay REAL de YouTube Music para la rola
    // que suena en ese momento (next "A continuación", rolas
    // similares en el orden de YouTube) y se agrega a "A
    // continuación" con el mismo prefetch de siempre. Si el
    // autoplay falla o viene vacío, cae en el radio RDAMVM (v1.10);
    // si eso también falla, la cola queda como está. La forma del
    // estado de la cola NO cambia: siguen siendo PlayerTrack en
    // PlayerState.queue, como siempre (PlayerUi.kt no se toca).
    private var autoplayJob: Job? = null
    private var lastAutoplaySeed: String? = null

    private fun connectAutoplayRefill() {
        container.playerManager.onQueueRunningLow = {
            refillAutoplay()
        }
        container.playerManager.onPlaybackEnded = {
            refillAutoplay()
        }
    }

    // Nueva sesión de escucha: se cancela cualquier relleno de
    // autoplay pendiente de la sesión anterior (sus rolas no deben
    // caer en la cola nueva) y se olvida para qué rola se rellenó.
    private fun resetAutoplay() {
        autoplayJob?.cancel()
        autoplayJob = null
        lastAutoplaySeed = null
    }

    // Rellena la cola con el autoplay real de la rola que suena
    // (se lee el estado al ejecutar, no al dispararse el aviso: el
    // usuario pudo haber cambiado de rola mientras se pedía). Solo
    // si no es local (videoId vacío), no hay repetición (con
    // repetidor la cola no se agota) y no se rellenó ya para esta
    // misma rola. Si el usuario cambia de rola mientras se pide el
    // autoplay, se descarta: la rola nueva dispara su propio
    // relleno cuando llegue al final de la cola.
    private fun refillAutoplay() {
        autoplayJob?.cancel()
        autoplayJob = viewModelScope.launch {
            val state = container.playerManager.state.value
            val seed = state.current?.takeIf { it.videoId.isNotBlank() }
                ?: return@launch
            if (state.repeatMode != RepeatMode.OFF) return@launch
            if (lastAutoplaySeed == seed.videoId) return@launch
            val before = state.queue.size
            val autoplay = container.youtubeDlRepository
                .fetchAutoplay(seed.videoId, 15)
            val tail = if (autoplay.isNotEmpty()) {
                autoplay
            } else {
                container.youtubeDlRepository
                    .fetchRecommendations(seed.videoId, 15).shuffled()
            }
            if (tail.isEmpty()) return@launch
            // La cola puede haber crecido mientras llegaba el
            // autoplay: si ya quedan más de 1 después de la actual,
            // no hace falta.
            val freshState = container.playerManager.state.value
            val freshCurrent = freshState.current ?: return@launch
            if (freshCurrent.videoId != seed.videoId) return@launch
            if (freshState.queue.size - 1 - freshState.currentIndex > 1) return@launch
            // Sin duplicados con lo que ya hay en cola ni con la
            // rola que suena.
            val queuedIds = freshState.queue.map { it.videoId }.toSet()
            val fresh = tail.filter { it.id != seed.videoId && it.id !in queuedIds }
            if (fresh.isEmpty()) return@launch
            resolveAndAppendTail(fresh, seed.isVideo)
            if (container.playerManager.state.value.queue.size > before) {
                lastAutoplaySeed = seed.videoId
                AppLog.logAction(
                    container.application,
                    "autoplay: cola rellenada con ${fresh.size} similares " +
                        "de ${seed.title}"
                )
            }
        }
    }

    // Fallo al reproducir: se cierra el reproductor en "Cargando…", se
    // avisa con Toast (visible) y queda en el log. Nunca silencioso.
    private fun failStream(item: MediaItem, detail: String) {
        if (container.playerManager.state.value.isLoadingStream) {
            container.playerManager.stop()
        }
        Toast.makeText(
            container.application,
            "No se pudo cargar la rola, inténtalo de nuevo",
            Toast.LENGTH_LONG
        ).show()
        AppLog.logAction(container.application, "stream FALLO (${item.title}): $detail")
    }

    private var listJob: Job? = null

    // Abre la pantalla de una playlist/álbum/artista de YT Music: su
    // portada, su nombre y su lista de rolas para elegir. No suena nada
    // sola: el usuario elige desde la lista (botón Reproducir o picarle
    // a una rola). Si no se puede abrir, se avisa (nunca silencioso).
    fun openList(item: MediaItem) {
        val browseId = item.browseId ?: return
        streamJob?.cancel()
        listJob?.cancel()
        _discoverState.update {
            it.copy(selectedList = item, listTracks = emptyList(), isLoadingList = true, searchError = null)
        }
        listJob = viewModelScope.launch {
            val tracks = container.youtubeDlRepository
                .fetchBrowseTracks(browseId, item.browseParams)
                .getOrNull().orEmpty()
            if (tracks.isEmpty()) {
                _discoverState.update {
                    it.copy(selectedList = null, isLoadingList = false)
                }
                Toast.makeText(
                    container.application,
                    "No se pudo abrir la lista, inténtalo de nuevo",
                    Toast.LENGTH_LONG
                ).show()
                AppLog.logAction(container.application, "lista FALLO (${item.title}): vacía")
            } else {
                _discoverState.update {
                    it.copy(listTracks = tracks, isLoadingList = false)
                }
            }
        }
    }

    fun closeList() {
        listJob?.cancel()
        _discoverState.update {
            it.copy(selectedList = null, listTracks = emptyList(), isLoadingList = false)
        }
    }

    // Reproducir la lista abierta (botón grande de su pantalla): suena
    // en orden desde la primera, con el resto en cola. El reproductor
    // se abre al instante; si la primera rola no resuelve, se avisa.
    fun playListFromDetail() {
        val tracks = _discoverState.value.listTracks
        if (tracks.isEmpty()) return
        val first = tracks.first()
        streamJob?.cancel()
        resetAutoplay()
        container.playerManager.showLoadingTrack(
            first.title, first.channel, first.thumbnailUrl, isVideo = false, first.id
        )
        expandPlayer()
        streamJob = viewModelScope.launch {
            _discoverState.update {
                it.copy(isResolvingStream = true, resolvingTitle = first.title, searchError = null)
            }
            val firstUrl = container.youtubeDlRepository
                .resolveStreamUrl(first, isVideo = false).getOrNull()
            if (firstUrl == null) {
                _discoverState.update { it.copy(isResolvingStream = false, resolvingTitle = null) }
                failStream(first, "sin URL de stream")
                return@launch
            }
            _discoverState.update { it.copy(isResolvingStream = false, resolvingTitle = null) }
            container.playerManager.playStream(
                firstUrl,
                first.title,
                first.channel,
                first.thumbnailUrl,
                isVideo = false,
                first.id
            )
            // Prefetch: la siguiente rola primero y el resto en segundo
            // plano (máx. 20), igual que en playStream.
            resolveAndAppendTail(tracks.drop(1).take(20), isVideo = false)
        }
    }

    // Picarle a una rola de la lista abierta: suena con las siguientes
    // de esa lista en cola.
    fun playListTrack(index: Int) {
        playTracksAt(_discoverState.value.listTracks, index)
    }

    // Picarle a una rola de las más escuchadas del artista: suena
    // con las siguientes de esa lista en cola.
    fun playArtistTrack(index: Int) {
        val tracks = _discoverState.value.selectedArtist?.topSongs ?: return
        playTracksAt(tracks, index)
    }

    // Botón "Reproducir" del artista (v1.11.0, punto 6): suena
    // ALEATORIA (las más escuchadas barajadas) aunque el botón solo
    // diga "Reproducir", como el shuffle del detalle de BitChord.
    fun playArtistShuffle() {
        val tracks = _discoverState.value.selectedArtist?.topSongs ?: return
        if (tracks.isEmpty()) return
        playTracksAt(tracks.shuffled(), 0)
    }

    // Suena la rola [index] de [tracks] con las siguientes en cola
    // (el cuerpo que antes vivía en playListTrack).
    private fun playTracksAt(tracks: List<MediaItem>, index: Int) {
        if (index !in tracks.indices) return
        val item = tracks[index]
        streamJob?.cancel()
        resetAutoplay()
        container.playerManager.showLoadingTrack(
            item.title, item.channel, item.thumbnailUrl, isVideo = false, item.id
        )
        expandPlayer()
        streamJob = viewModelScope.launch {
            _discoverState.update {
                it.copy(isResolvingStream = true, resolvingTitle = item.title, searchError = null)
            }
            val url = container.youtubeDlRepository
                .resolveStreamUrl(item, isVideo = false).getOrNull()
            if (url == null) {
                _discoverState.update { it.copy(isResolvingStream = false, resolvingTitle = null) }
                failStream(item, "sin URL de stream")
                return@launch
            }
            _discoverState.update { it.copy(isResolvingStream = false, resolvingTitle = null) }
            container.playerManager.playStream(
                url,
                item.title,
                item.channel,
                item.thumbnailUrl,
                isVideo = false,
                item.id
            )
            resolveAndAppendTail(tracks.drop(index + 1).take(10), isVideo = false)
        }
    }

    private var artistJob: Job? = null
    private var artistResolveJob: Job? = null

    // Abre la pantalla de un artista de YT Music (v1.11.0, punto 6):
    // su foto, sus más escuchadas, sencillos/EP y álbumes reales.
    // Si no se puede abrir, se avisa (nunca silencioso).
    fun openArtist(item: MediaItem) {
        val browseId = item.browseId ?: return
        streamJob?.cancel()
        artistJob?.cancel()
        _discoverState.update {
            it.copy(
                artistItem = item,
                selectedArtist = null,
                isLoadingArtist = true,
                searchError = null
            )
        }
        artistJob = viewModelScope.launch {
            val page = container.youtubeDlRepository.fetchArtistPage(browseId).getOrNull()
            if (page == null || (page.topSongs.isEmpty() && page.sections.isEmpty())) {
                _discoverState.update {
                    it.copy(artistItem = null, selectedArtist = null, isLoadingArtist = false)
                }
                Toast.makeText(
                    container.application,
                    "No se pudo abrir el artista, inténtalo de nuevo",
                    Toast.LENGTH_LONG
                ).show()
                AppLog.logAction(container.application, "artista FALLO (${item.title}): vacío")
            } else {
                _discoverState.update {
                    it.copy(selectedArtist = page, isLoadingArtist = false)
                }
            }
        }
    }

    fun closeArtist() {
        artistJob?.cancel()
        _discoverState.update {
            it.copy(artistItem = null, selectedArtist = null, isLoadingArtist = false)
        }
    }

    // Abre un artista por su browseId (desde un nombre clicable).
    fun openArtistById(browseId: String, name: String) {
        openArtist(
            MediaItem(
                id = browseId,
                title = name,
                channel = "Artista",
                durationSeconds = 0L,
                thumbnailUrl = "",
                webpageUrl = "https://music.youtube.com/channel/$browseId",
                browseId = browseId
            )
        )
    }

    // Abre un artista por su NOMBRE (v1.11.0, punto 6): se resuelve
    // a su browseId y solo se abre si el nombre es exacto (misma
    // regla que BitChord); si no se encuentra, se avisa.
    fun openArtistByName(name: String) {
        viewModelScope.launch {
            val browseId = container.youtubeDlRepository.findArtistPageId(name).getOrNull()
            if (browseId.isNullOrBlank()) {
                Toast.makeText(
                    container.application,
                    "No se encontró al artista $name",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                openArtistById(browseId, name)
            }
        }
    }

    // Resuelve nombres de artista a su browseId para volverlos
    // clicables (v1.11.0, punto 6): en paralelo, solo los que
    // faltan; el que no resuelve queda sin enlace, sin romper nada.
    fun resolveArtistNames(channels: List<String>) {
        val names = channels.flatMap { splitArtistNames(it) }.distinct()
            .filter { normalizedArtistName(it).isNotEmpty() }
            .filter { normalizedArtistName(it) !in _discoverState.value.resolvedArtists }
        if (names.isEmpty()) return
        artistResolveJob?.cancel()
        artistResolveJob = viewModelScope.launch {
            val found = mutableMapOf<String, String>()
            coroutineScope {
                names.map { name ->
                    async {
                        val id = container.youtubeDlRepository
                            .findArtistPageId(name).getOrNull()
                        if (!id.isNullOrBlank()) {
                            synchronized(found) { found[normalizedArtistName(name)] = id }
                        }
                    }
                }.awaitAll()
            }
            if (found.isNotEmpty()) {
                _discoverState.update { it.copy(resolvedArtists = it.resolvedArtists + found) }
            }
        }
    }

    // Tap en un ítem de una sección del artista (álbum, sencillo,
    // video): si trae browseId abre su detalle (artista o lista);
    // si es rola suelta, suena.
    fun openSection(item: MediaItem) {
        if (item.browseId != null) {
            if (isArtistItem(item)) openArtist(item) else openList(item)
            return
        }
        playStream(item, isVideo = false)
    }

    // ¿Es este ítem un artista? En búsqueda el canal dice
    // "Artista"; si no, el browseId de canal (UC...). Los perfiles
    // de usuario también son UC, así que los de canal "@..." no.
    private fun isArtistItem(item: MediaItem): Boolean {
        val browseId = item.browseId ?: return false
        return item.channel == "Artista" ||
            (container.youtubeDlRepository.isArtistBrowseId(browseId) &&
                !item.channel.startsWith("@"))
    }

    private var homeSectionsJob: Job? = null
    private var menuMetadataJob: Job? = null

    init {
        loadHomeSections()
        warmUpEngine()
        restoreLibraryIfEmpty()
        connectAutoplayRefill()
    }

    // Biblioteca tras la última desinstalación: la DB interna (Room) se
    // borra al desinstalar, pero los archivos descargados siguen en el
    // almacenamiento compartido (Music/"LiquidDrop" y Music/"PocoyiTUBE
    // Music"). En el primer arranque se escanean esas dos carpetas por
    // MediaStore y se vuelven a registrar las rolas que falten, una sola
    // vez (flag en SharedPreferences). El título sale del metadata de
    // MediaStore y si no hay, del nombre del archivo. Sin el permiso de
    // lectura de medios, MediaStore devuelve solo los archivos que creó
    // esta misma app (mismo paquete), que son justo los descargados.
    private fun restoreLibraryIfEmpty() {
        viewModelScope.launch {
            runCatching {
                val prefs = container.application
                    .getSharedPreferences("liquiddrop", Context.MODE_PRIVATE)
                if (prefs.getBoolean(LIBRARY_RESTORE_DONE_KEY, false)) return@launch
                val restored = withContext(Dispatchers.IO) { scanAndRestoreLibrary() }
                prefs.edit().putBoolean(LIBRARY_RESTORE_DONE_KEY, true).apply()
                if (restored > 0) {
                    AppLog.logAction(
                        container.application,
                        "biblioteca restaurada: $restored rolas de Music/"
                    )
                }
            }.onFailure { error ->
                AppLog.logAction(
                    container.application,
                    "restaurar biblioteca FALLO: ${error.message}"
                )
            }
        }
    }

    private suspend fun scanAndRestoreLibrary(): Int {
        val dao = container.database.downloadDao()
        val existingUris = dao.getAllFileUris().toSet()
        val resolver = container.application.contentResolver
        var restored = 0
        val folders = listOf("Music/LiquidDrop", "Music/PocoyiTUBE Music")
        for (folder in folders) {
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.DATA
            )
            val selection = "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?"
            val args = arrayOf("$folder/%")
            resolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection, selection, args, null
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val titleIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val dataIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                while (cursor.moveToNext()) {
                    val mediaId = cursor.getLong(idIdx)
                    val uri = Uri.withAppendedPath(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        mediaId.toString()
                    ).toString()
                    if (uri in existingUris) continue
                    val displayName = cursor.getString(nameIdx).orEmpty()
                    val title = cursor.getString(titleIdx)?.takeIf { it.isNotBlank() }
                        ?: displayName.substringBeforeLast('.').takeIf { it.isNotBlank() }
                        ?: displayName
                    val artist = cursor.getString(artistIdx)?.takeIf { it.isNotBlank() }
                        ?: "Desconocido"
                    val size = cursor.getLong(sizeIdx)
                    val path = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                    val ext = displayName.substringAfterLast('.', "")
                        .uppercase(Locale.US)
                    dao.upsert(
                        DownloadEntity(
                            id = "restored_$mediaId",
                            videoId = "",
                            title = title,
                            channel = artist,
                            thumbnailUrl = "",
                            sourceUrl = "",
                            mode = DownloadMode.AUDIO.name,
                            formatExt = ext,
                            qualityLabel = ext,
                            status = DownloadStatus.COMPLETED.value,
                            progress = 100f,
                            statusLine = "Restaurado de Music/",
                            fileUri = uri,
                            filePath = path,
                            fileSizeBytes = size
                        )
                    )
                    restored++
                }
            }
        }
        return restored
    }

    // Calienta el motor en segundo plano al abrir la app: el init de
    // yt-dlp + FFmpeg y el update de yt-dlp (si toca) corren mientras
    // él navega el inicio, y la primera rola ya no espera ese minuto.
    // No bloquea el arranque: si le pica a una rola antes de que
    // termine, el resolve espera como siempre. Si falla, no pasa nada:
    // el motor arranca igual al primer uso real.
    private fun warmUpEngine() {
        viewModelScope.launch {
            AppLog.logAction(container.application, "motor yt-dlp: calentando en segundo plano (al abrir)")
            runCatching { LiquidDropApp.awaitEngineReady() }
            // InnerTubeX también se precalienta al abrir: la primera
            // extracción descarga la config del player y compila el
            // descifrador; si eso pasara al primer tap, la rola
            // tardaría segundos de más. Best-effort, no bloquea nada.
            runCatching { container.youtubeDlRepository.prewarmInnerTubeX() }
        }
    }

    fun onQueryChange(newQuery: String) {
        _discoverState.update { it.copy(query = newQuery, searchError = null) }
    }

    fun clearSearch() {
        _discoverState.update {
            it.copy(
                query = "",
                hasSearched = false,
                searchResults = emptyList(),
                searchError = null
            )
        }
    }

    fun submitQuery(explicitQuery: String? = null) {
        val raw = (explicitQuery ?: _discoverState.value.query).trim()
        if (raw.isEmpty()) return

        _discoverState.update { it.copy(query = raw, searchError = null) }

        if (container.youtubeDlRepository.isYoutubeOrDirectUrl(raw)) {
            analyzeLinkAndOpenMenu(raw)
        } else {
            executeSearch(raw)
        }
    }

    private fun analyzeLinkAndOpenMenu(url: String) {
        viewModelScope.launch {
            _discoverState.update { it.copy(isAnalyzingLink = true, searchError = null) }
            val result = container.youtubeDlRepository.fetchVideoDetails(url)
            result.fold(
                onSuccess = { media ->
                    _discoverState.update {
                        it.copy(
                            isAnalyzingLink = false,
                            selectedMediaForMenu = media,
                            isLoadingMenuMetadata = false
                        )
                    }
                },
                onFailure = { error ->
                    _discoverState.update {
                        it.copy(
                            isAnalyzingLink = false,
                            searchError = error.message ?: "No se pudo analizar ese enlace con yt-dlp."
                        )
                    }
                }
            )
        }
    }

    private fun executeSearch(query: String) {
        viewModelScope.launch {
            _discoverState.update {
                it.copy(
                    isSearching = true,
                    hasSearched = true,
                    searchError = null,
                    searchSongs = emptyList(),
                    searchVideos = emptyList(),
                    searchLists = emptyList(),
                    searchRecommendations = emptyList()
                )
            }
            container.database.searchHistoryDao().upsert(SearchHistoryEntity(query = query))
            // Búsqueda con tipos (v1.10): primero YouTube Music, que
            // separa canciones, videos y listas. Si falla, yt-dlp.
            val ytm = container.youtubeDlRepository.searchYtmusic(query)
            if (ytm.isSuccess) {
                val found = ytm.getOrThrow()
                val total = found.songs.size + found.videos.size + found.lists.size
                _discoverState.update {
                    it.copy(
                        isSearching = false,
                        searchSongs = found.songs,
                        searchVideos = found.videos,
                        searchLists = found.lists,
                        searchResults = found.songs + found.videos + found.lists,
                        searchError = if (total == 0) "No se encontraron resultados." else null
                    )
                }
                // Música recomendada/similar a la búsqueda (v1.10): el
                // radio de la primera rola, en su propia sección.
                val firstSong = found.songs.firstOrNull()
                if (firstSong != null) {
                    val recs = container.youtubeDlRepository
                        .fetchRecommendations(firstSong.id, 10)
                    if (recs.isNotEmpty()) {
                        _discoverState.update { it.copy(searchRecommendations = recs) }
                    }
                }
                return@launch
            }
            val result = container.youtubeDlRepository.searchYouTube(query)
            result.fold(
                onSuccess = { items ->
                    _discoverState.update {
                        it.copy(
                            isSearching = false,
                            searchSongs = items,
                            searchResults = items,
                            searchError = if (items.isEmpty()) "No se encontraron resultados." else null
                        )
                    }
                    val first = items.firstOrNull()
                    if (first != null) {
                        val recs = container.youtubeDlRepository
                            .fetchRecommendations(first.id, 10)
                        if (recs.isNotEmpty()) {
                            _discoverState.update { it.copy(searchRecommendations = recs) }
                        }
                    }
                },
                onFailure = { error ->
                    _discoverState.update {
                        it.copy(
                            isSearching = false,
                            searchError = error.message ?: "Error al buscar en YouTube con yt-dlp."
                        )
                    }
                }
            )
        }
    }

    // Secciones del inicio: home y charts se piden EN PARALELO y cada
    // una se muestra en cuanto llega (el home primero); la que falle o
    // venga vacía simplemente no se muestra, sin errores ni placeholders.
    // Es HTTP puro, no espera al motor yt-dlp. Con keepExisting (el
    // pull-to-refresh, v1.10) las secciones viejas se quedan visibles
    // mientras llegan las nuevas, en vez de vaciar la pantalla.
    fun loadHomeSections(keepExisting: Boolean = false) {
        homeSectionsJob?.cancel()
        homeSectionsJob = viewModelScope.launch {
            _discoverState.update {
                it.copy(
                    isLoadingHomeSections = true,
                    homeSections = if (keepExisting) it.homeSections else emptyList()
                )
            }
            val jobs = listOf("FEmusic_home", "FEmusic_charts").map { browseId ->
                launch {
                    container.youtubeDlRepository.fetchYtmusicPage(browseId)
                        .onSuccess { sections ->
                            _discoverState.update { state ->
                                // Reemplaza solo las secciones de ESTA
                                // página (por source): al refrescar no se
                                // duplican, y el home siempre va primero.
                                val rest = state.homeSections
                                    .filter { it.source != browseId }
                                val merged = if (browseId == "FEmusic_home") {
                                    sections + rest
                                } else {
                                    rest + sections
                                }
                                state.copy(homeSections = merged)
                            }
                        }
                }
            }
            jobs.joinAll()
            _discoverState.update { it.copy(isLoadingHomeSections = false) }
        }
    }

    // Pull-to-refresh de Recomendados (v1.10): vuelve a pedir las
    // secciones a music.youtube.com sin vaciar las que ya se ven.
    fun refreshHomeSections() = loadHomeSections(keepExisting = true)

    fun openFormatMenu(item: MediaItem) {
        menuMetadataJob?.cancel()
        _discoverState.update {
            it.copy(
                selectedMediaForMenu = item,
                isLoadingMenuMetadata = !item.hasExactFormatMetadata
            )
        }
        if (!item.hasExactFormatMetadata) {
            menuMetadataJob = viewModelScope.launch {
                val detailed = container.youtubeDlRepository.fetchVideoDetails(item.webpageUrl)
                detailed.onSuccess { fullMedia ->
                    _discoverState.update { current ->
                        if (current.selectedMediaForMenu?.id == item.id) {
                            current.copy(
                                selectedMediaForMenu = fullMedia,
                                isLoadingMenuMetadata = false
                            )
                        } else {
                            current
                        }
                    }
                }.onFailure {
                    _discoverState.update { it.copy(isLoadingMenuMetadata = false) }
                }
            }
        }
    }

    fun dismissFormatMenu() {
        menuMetadataJob?.cancel()
        _discoverState.update {
            it.copy(selectedMediaForMenu = null, isLoadingMenuMetadata = false)
        }
    }

    fun startDownload(config: DownloadConfig) {
        container.downloadManager.enqueueDownload(config)
        dismissFormatMenu()
    }

    fun cancelDownload(downloadId: String) {
        container.downloadManager.cancelDownload(downloadId)
    }

    fun deleteDownload(downloadId: String) {
        container.downloadManager.deleteRecord(downloadId)
    }

    fun clearFinishedDownloads() {
        container.downloadManager.clearFinished()
    }

    fun retryDownload(entity: DownloadEntity) {
        analyzeLinkAndOpenMenu(entity.sourceUrl)
    }

    fun removeSearchHistory(query: String) {
        viewModelScope.launch {
            container.database.searchHistoryDao().delete(query)
        }
    }

    fun updateDefaultMode(mode: DownloadMode) = viewModelScope.launch {
        container.preferencesRepository.setDefaultMode(mode)
    }

    fun updateDefaultVideoFormat(format: VideoFormatOption) = viewModelScope.launch {
        container.preferencesRepository.setDefaultVideoFormat(format)
    }

    fun updateDefaultAudioFormat(format: AudioFormatOption) = viewModelScope.launch {
        container.preferencesRepository.setDefaultAudioFormat(format)
    }

    fun updateDefaultVideoHeight(height: Int) = viewModelScope.launch {
        container.preferencesRepository.setDefaultVideoHeight(height)
    }

    fun updateDefaultAudioBitrate(bitrate: String) = viewModelScope.launch {
        container.preferencesRepository.setDefaultAudioBitrate(bitrate)
    }

    fun updateEmbedMetadata(enabled: Boolean) = viewModelScope.launch {
        container.preferencesRepository.setEmbedMetadata(enabled)
    }

    fun updateIncludeSubtitles(enabled: Boolean) = viewModelScope.launch {
        container.preferencesRepository.setIncludeSubtitles(enabled)
    }

    fun updateGlassEnabled(enabled: Boolean) = viewModelScope.launch {
        container.preferencesRepository.setGlassEnabled(enabled)
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(container) as T
        }
    }
}
