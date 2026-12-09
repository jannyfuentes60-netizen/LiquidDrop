package djfaraon.pocoyitube.music.host

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import djfaraon.pocoyitube.music.data.ytdlp.YoutubeDlRepository
import djfaraon.pocoyitube.music.model.MediaItem
import djfaraon.pocoyitube.music.player.PlayerManager
import djfaraon.pocoyitube.music.player.RepeatMode
import djfaraon.pocoyitube.music.util.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Lógica de reproducción del host (fase 3).
 *
 * Espejo de `MainViewModel.playStream` + `refillAutoplay` + `recordPlayed`
 * de la app Kotlin, sin ViewModel ni Compose: Dart pide por MethodChannel
 * y este objeto maneja el PlayerManager, la cola y el autoplay.
 *
 * - `playStream`: muestra la rola al instante ("Cargando…"), resuelve
 *   el stream, suena, y rellena la cola con el autoplay REAL de YouTube
 *   Music (next "A continuación"; si falla, radio RDAMVM barajado; si
 *   eso también falla, el resto de la lista de donde salió la rola).
 * - `refillAutoplay`: cuando la rola que empieza es la última de la cola
 *   o el reproductor se quedó sin rolas, pide el autoplay de la rola que
 *   suena y lo agrega (mismo prefetch que al inicio).
 * - `playLocal`: reproduce un archivo descargado (Room) por su URI.
 * - `formatInfo`: formato/muestreo/kbps del archivo local actual, para
 *   la pastilla de formato (qualityLabel en Dart). En streams es null:
 *   el resolve solo devuelve la URL, sin metadata de formato.
 */
class PlayerHost(
    private val context: Context,
    private val container: djfaraon.pocoyitube.music.AppContainer,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val playerManager: PlayerManager get() = container.playerManager
    private val repo: YoutubeDlRepository get() = container.youtubeDlRepository

    private var streamJob: Job? = null
    private var autoplayJob: Job? = null
    private var lastAutoplaySeed: String? = null
    private var refillConnected = false

    /** Formato del archivo local que suena (null en streams). */
    @Volatile
    var currentFormatInfo: Map<String, Any?>? = null
        private set

    private fun connectAutoplayRefill() {
        if (refillConnected) return
        refillConnected = true
        playerManager.onQueueRunningLow = { refillAutoplay() }
        playerManager.onPlaybackEnded = { refillAutoplay() }
    }

    fun playStream(
        item: MediaItem,
        isVideo: Boolean,
        queueContext: List<MediaItem>,
        fromSearch: Boolean,
        onDone: (Boolean, String?) -> Unit,
    ) {
        connectAutoplayRefill()
        streamJob?.cancel()
        resetAutoplay()
        currentFormatInfo = null
        // Cola de respaldo: la rola tocada + las siguientes canciones
        // de su lista (máx. 10). En búsqueda no hay respaldo.
        val startIndex =
            queueContext.indexOfFirst { it.id == item.id }.takeIf { it >= 0 } ?: 0
        val queueItems = if (queueContext.isEmpty() || fromSearch) {
            listOf(item)
        } else {
            listOf(item) + queueContext.drop(startIndex + 1)
                .filter { it.browseId == null && it.id != item.id }
                .take(10)
        }
        // La pastilla sale AL INSTANTE con la rola y "Cargando…": el
        // reproductor completo se abre al picar la pastilla.
        playerManager.showLoadingTrack(
            item.title, item.channel, item.thumbnailUrl, isVideo, item.id
        )
        recordPlayed(item)
        streamJob = scope.launch {
            val result = repo.resolveStreamUrl(item, isVideo)
            result.fold(
                onSuccess = { url ->
                    playerManager.playStream(
                        url, item.title, item.channel, item.thumbnailUrl,
                        isVideo, item.id
                    )
                    onDone(true, null)
                    val autoplay = repo.fetchAutoplay(item.id, 15)
                    val recommendations = if (autoplay.isEmpty()) {
                        repo.fetchRecommendations(item.id, 15)
                    } else {
                        emptyList()
                    }
                    val tail = when {
                        autoplay.isNotEmpty() -> autoplay
                        recommendations.isNotEmpty() -> recommendations.shuffled()
                        else -> queueItems.drop(1)
                    }
                    resolveAndAppendTail(tail, isVideo)
                },
                onFailure = { error ->
                    failStream(item, error.message ?: "error")
                    onDone(false, error.message ?: "No se pudo cargar la rola")
                }
            )
        }
    }

    /** Reproduce un archivo descargado (por id de Room). */
    fun playLocal(downloadId: String, onDone: (Boolean, String?) -> Unit) {
        connectAutoplayRefill()
        streamJob?.cancel()
        resetAutoplay()
        currentFormatInfo = null
        scope.launch {
            val entity = runCatching {
                container.database.downloadDao().getById(downloadId)
            }.getOrNull()
            val uri = entity?.fileUri ?: entity?.filePath
            if (entity == null || uri.isNullOrBlank()) {
                onDone(false, "Archivo no encontrado")
                return@launch
            }
            currentFormatInfo = readLocalFormatInfo(uri)
            playerManager.showLoadingTrack(
                entity.title, entity.channel, entity.thumbnailUrl, false, ""
            )
            recordPlayed(
                MediaItem(
                    id = "local:${entity.id}",
                    title = entity.title,
                    channel = entity.channel,
                    durationSeconds = 0L,
                    thumbnailUrl = entity.thumbnailUrl,
                    webpageUrl = uri
                )
            )
            playerManager.playStream(
                uri, entity.title, entity.channel, entity.thumbnailUrl,
                false, ""
            )
            onDone(true, null)
        }
    }

    // Resuelve en segundo plano las siguientes rolas de la cola y las
    // agrega sin cortar la que suena. La INMEDIATA siguiente se resuelve
    // primero (una sola, esperando a que llegue); el resto va en paralelo
    // (máx. 3 a la vez). Se detiene si se paró la reproducción o se picó
    // otra rola (el job se cancela).
    private suspend fun resolveAndAppendTail(
        items: List<MediaItem>,
        isVideo: Boolean,
    ) {
        if (items.isEmpty()) return
        val next = items.first()
        if (playerManager.state.value.current != null) {
            val url = repo.resolveStreamUrl(next, isVideo).getOrNull()
            if (url != null && playerManager.state.value.current != null) {
                playerManager.appendStreamTrack(
                    url, next.title, next.channel, next.thumbnailUrl,
                    isVideo, next.id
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
                        if (playerManager.state.value.current == null) {
                            return@withPermit
                        }
                        val url = repo.resolveStreamUrl(track, isVideo).getOrNull()
                            ?: return@withPermit
                        if (playerManager.state.value.current == null) {
                            return@withPermit
                        }
                        playerManager.appendStreamTrack(
                            url, track.title, track.channel, track.thumbnailUrl,
                            isVideo, track.id
                        )
                    }
                }
            }.awaitAll()
        }
    }

    private fun resetAutoplay() {
        autoplayJob?.cancel()
        autoplayJob = null
        lastAutoplaySeed = null
    }

    // Rellena la cola con el autoplay real de la rola que suena (se lee
    // el estado al ejecutar, no al dispararse el aviso). Solo si no es
    // local (videoId vacío), no hay repetición y no se rellenó ya para
    // esta misma rola.
    private fun refillAutoplay() {
        autoplayJob?.cancel()
        autoplayJob = scope.launch {
            val state = playerManager.state.value
            val seed = state.current?.takeIf { it.videoId.isNotBlank() }
                ?: return@launch
            if (state.repeatMode != RepeatMode.OFF) return@launch
            if (lastAutoplaySeed == seed.videoId) return@launch
            val before = state.queue.size
            val autoplay = repo.fetchAutoplay(seed.videoId, 15)
            val tail = if (autoplay.isNotEmpty()) {
                autoplay
            } else {
                repo.fetchRecommendations(seed.videoId, 15).shuffled()
            }
            if (tail.isEmpty()) return@launch
            val freshState = playerManager.state.value
            val freshCurrent = freshState.current ?: return@launch
            if (freshCurrent.videoId != seed.videoId) return@launch
            if (freshState.queue.size - 1 - freshState.currentIndex > 1) {
                return@launch
            }
            val queuedIds = freshState.queue.map { it.videoId }.toSet()
            val fresh = tail.filter { it.id != seed.videoId && it.id !in queuedIds }
            if (fresh.isEmpty()) return@launch
            resolveAndAppendTail(fresh, seed.isVideo)
            if (playerManager.state.value.queue.size > before) {
                lastAutoplaySeed = seed.videoId
                AppLog.logAction(
                    context,
                    "autoplay: cola rellenada con ${fresh.size} similares " +
                        "de ${seed.title}"
                )
            }
        }
    }

    private fun failStream(item: MediaItem, detail: String) {
        if (playerManager.state.value.isLoadingStream) {
            playerManager.stop()
        }
        AppLog.logAction(context, "player fallo al cargar ${item.title}: $detail")
    }

    // Registra una rola en el historial real (máx. 10, sin duplicados,
    // la más reciente primero). Mismo formato que MainViewModel: 6
    // campos separados por \t por línea.
    private fun recordPlayed(item: MediaItem) {
        scope.launch {
            runCatching {
                val prefs = container.preferencesRepository.preferencesFlow
                val current = prefs.first().recentlyPlayedRaw
                val entries = current.lines().filter { it.isNotBlank() }.toMutableList()
                val clean = { s: String -> s.replace("\t", " ").replace("\n", " ") }
                val encoded = listOf(
                    item.id, clean(item.title), clean(item.channel),
                    item.thumbnailUrl, item.webpageUrl,
                    item.durationSeconds.toString()
                ).joinToString("\t")
                entries.removeAll { it.split("\t").firstOrNull() == item.id }
                entries.add(0, encoded)
                container.preferencesRepository.setRecentlyPlayed(
                    entries.take(10).joinToString("\n")
                )
            }
        }
    }

    // Metadata de formato de un archivo local (MediaMetadataRetriever):
    // formato (de la MIME), sampleRate en Hz, bitDepth, bitrate en kbps.
    // Null si no se pudo leer. En streams no se llama: el resolve solo
    // devuelve la URL, sin metadata de formato.
    private fun readLocalFormatInfo(uri: String): Map<String, Any?>? {
        return runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                val parsed = Uri.parse(uri)
                if (parsed.scheme == "content" || parsed.scheme == "file") {
                    retriever.setDataSource(context, parsed)
                } else {
                    retriever.setDataSource(uri)
                }
                val mime = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_MIMETYPE
                ).orEmpty()
                val format = when {
                    mime.contains("mpeg", ignoreCase = true) -> "MP3"
                    mime.contains("mp4", ignoreCase = true) ||
                        mime.contains("aac", ignoreCase = true) -> "M4A"
                    mime.contains("flac", ignoreCase = true) -> "FLAC"
                    mime.contains("opus", ignoreCase = true) -> "OPUS"
                    mime.contains("ogg", ignoreCase = true) -> "OGG"
                    mime.contains("wav", ignoreCase = true) -> "WAV"
                    else -> return null
                }
                val sampleRate = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_SAMPLERATE
                )?.toIntOrNull()
                val bitDepth = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE
                )?.toIntOrNull()
                val bitrateKbps = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_BITRATE
                )?.toLongOrNull()?.let { it / 1000L }
                mapOf<String, Any?>(
                    "format" to format,
                    "sampleRateHz" to sampleRate,
                    "bitDepth" to bitDepth,
                    "bitrateKbps" to bitrateKbps
                )
            } finally {
                runCatching { retriever.release() }
            }
        }.getOrNull()
    }
}
