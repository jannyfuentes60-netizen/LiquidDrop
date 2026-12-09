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
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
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
 * - `refillAutoplay`: cuando la rola que empieza es la penúltima de
 *   la cola (margen fase 3.1) o el reproductor se quedó sin rolas,
 *   pide el autoplay de la rola que suena y lo agrega (mismo
 *   prefetch que al inicio).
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
    // Contexto de lista de la rola que suena (rola + siguientes de su
    // sección): la "siguiente conocida" para el prefetch (H1a) y el
    // refill (H2d). Se actualiza en cada playStream.
    private var lastQueueContext: List<MediaItem> = emptyList()
    // Seed del refill en vuelo (H2b): si el aviso es para la misma
    // rola que suena, el job en curso NO se cancela.
    private var refillSeed: String? = null
    // Fase 3.3: generación de la reproducción actual. Cada tap nuevo
    // (playStream/playLocal) la sube: un re-resolve que termina
    // DESPUÉS de que el usuario picó otra rola se descarta en vez de
    // pisar la rola nueva con la URL vieja.
    private var streamGeneration = 0

    /** Formato del archivo local que suena (null en streams). */
    @Volatile
    var currentFormatInfo: Map<String, Any?>? = null
        private set

    private fun connectAutoplayRefill() {
        if (refillConnected) return
        refillConnected = true
        playerManager.onQueueRunningLow = { refillAutoplay(fromEnded = false) }
        playerManager.onPlaybackEnded = { refillAutoplay(fromEnded = true) }
        // Fase 3.3: el reproductor pide re-resolver la rola actual
        // cuando su stream falla o se queda colgado a media rola.
        playerManager.onStreamRefreshNeeded = { videoId, positionMs, isVideo ->
            refreshCurrentStream(videoId, positionMs, isVideo)
        }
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
        lastQueueContext = queueItems
        // La pastilla sale AL INSTANTE con la rola y "Cargando…": el
        // reproductor completo se abre al picar la pastilla.
        playerManager.showLoadingTrack(
            item.title, item.channel, item.thumbnailUrl, isVideo, item.id
        )
        recordPlayed(item)
        // Fase 3.2 (logs): ms desde el tap hasta que suena, para medir
        // en el log del teléfono si "tarda en cargar" es el resolve.
        val tapStarted = System.currentTimeMillis()
        streamJob = scope.launch {
            val result = repo.resolveStreamUrl(item, isVideo)
            result.fold(
                onSuccess = { url ->
                    playerManager.playStream(
                        url, item.title, item.channel, item.thumbnailUrl,
                        isVideo, item.id
                    )
                    AppLog.logAction(
                        context,
                        "carga: ${item.title} sonó en " +
                            "${System.currentTimeMillis() - tapStarted}ms"
                    )
                    onDone(true, null)
                    // Fase 3.1 (H1a): la siguiente rola conocida se
                    // resuelve EN PARALELO al fetch de autoplay, sin
                    // esperar a sus 15. Si hay contexto de lista, es
                    // queueItems[1]; si no (búsqueda), el primer item
                    // del autoplay en cuanto llegue (resolveAndAppendTail
                    // ya resuelve la primera en serie antes del resto).
                    // El dedupe vive en resolveAndAppendTail: un videoId
                    // que ya está en la cola no se apenda dos veces.
                    coroutineScope {
                        val prefetchKnown = async {
                            val nextKnown = queueItems.drop(1).firstOrNull()
                            if (nextKnown != null) {
                                resolveAndAppendTail(listOf(nextKnown), isVideo)
                            }
                        }
                        val tailJob = async {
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
                        }
                        prefetchKnown.await()
                        tailJob.await()
                    }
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
    // agrega sin cortar la que suena. Fase 3.2 (H1b, completo): TODOS
    // los resolves arrancan a la vez — la primera sin semáforo, el
    // resto en paralelo (máx. 3) — y se apendan EN ORDEN según cada
    // uno termina. Antes la primera se resolvía en serie y el resto
    // ni arrancaba hasta que llegaba: si la primera caía a yt-dlp
    // (~50 s), toda la cola esperaba. La primera se apenda en cuanto
    // SU resolve termina, sin esperar al resto. Se detiene si se paró
    // la reproducción o se picó otra rola (el job se cancela).
    private suspend fun resolveAndAppendTail(
        items: List<MediaItem>,
        isVideo: Boolean,
    ) {
        if (items.isEmpty()) return
        // Dedupe (fase 3.1, H1a): el prefetch paralelo y el tail del
        // autoplay pueden traer el mismo videoId (p. ej. el fallback
        // queueItems.drop(1)); un videoId que ya está en la cola del
        // PlayerManager no se resuelve ni se apenda dos veces.
        val queuedIds = playerManager.state.value.queue.map { it.videoId }.toSet()
        val pending = items.filter { it.id !in queuedIds }
        if (pending.isEmpty()) return
        val semaphore = Semaphore(3)
        coroutineScope {
            val deferreds = mutableListOf<Deferred<String?>>()
            deferreds += async {
                if (playerManager.state.value.current == null) null
                else repo.resolveStreamUrl(pending.first(), isVideo).getOrNull()
            }
            pending.drop(1).forEach { track ->
                deferreds += async {
                    semaphore.withPermit {
                        if (playerManager.state.value.current == null) null
                        else repo.resolveStreamUrl(track, isVideo).getOrNull()
                    }
                }
            }
            for ((index, deferred) in deferreds.withIndex()) {
                val url = deferred.await() ?: continue
                if (playerManager.state.value.current == null) {
                    deferreds.forEach { it.cancel() }
                    return@coroutineScope
                }
                val track = pending[index]
                playerManager.appendStreamTrack(
                    url, track.title, track.channel, track.thumbnailUrl,
                    isVideo, track.id
                )
            }
        }
    }

    private fun resetAutoplay() {
        autoplayJob?.cancel()
        autoplayJob = null
        lastAutoplaySeed = null
        refillSeed = null
        lastQueueContext = emptyList()
        // Fase 3.3: tap nuevo = generación nueva; un re-resolve en
        // vuelo de la rola anterior se descarta al terminar.
        streamGeneration++
    }

    // Rellena la cola con el autoplay real de la rola que suena (se lee
    // el estado al ejecutar, no al dispararse el aviso). Solo si no es
    // local (videoId vacío), no hay repetición y no se rellenó ya para
    // esta misma rola.
    // Fase 3.1 (H2): margen de 2 rolas (guarda `> 2` en
    // refillAutoplayOnce); no se cancela un refill en vuelo para la
    // misma seed (H2b); la siguiente conocida se resuelve ANTES del
    // autoplay (H2d); y si el refill disparado por ENDED falla, se
    // reintenta con backoff (5 s, 15 s) antes de rendirse (H2c).
    private fun refillAutoplay(fromEnded: Boolean = false) {
        val state = playerManager.state.value
        val seed = state.current?.takeIf { it.videoId.isNotBlank() }
            ?: return
        if (state.repeatMode != RepeatMode.OFF) return
        if (lastAutoplaySeed == seed.videoId) return
        // H2b: un refill en vuelo para la MISMA seed no se cancela: el
        // aviso nuevo (p. ej. ENDED tras RunningLow) lo deja terminar.
        if (autoplayJob?.isActive == true && refillSeed == seed.videoId) return
        refillSeed = seed.videoId
        autoplayJob?.cancel()
        autoplayJob = scope.launch {
            val added = refillAutoplayOnce(seed.videoId, seed.title, seed.isVideo)
            if (!added && fromEnded) {
                // H2c: la música está parada y el refill falló: reintento
                // con backoff antes de dejar la cola muerta en silencio.
                for (attempt in 1..2) {
                    val waitMs = if (attempt == 1) 5_000L else 15_000L
                    AppLog.logAction(
                        context,
                        "autoplay: reintento $attempt en ${waitMs / 1000}s " +
                            "(${seed.title})"
                    )
                    delay(waitMs)
                    if (playerManager.state.value.current?.videoId != seed.videoId) {
                        return@launch
                    }
                    if (refillAutoplayOnce(seed.videoId, seed.title, seed.isVideo)) {
                        return@launch
                    }
                }
                AppLog.logAction(
                    context,
                    "autoplay: refill fallido tras reintentos, se queda en ENDED"
                )
            }
            if (refillSeed == seed.videoId) refillSeed = null
        }
    }

    // Un intento de refill para [seedVideoId]. Devuelve true si la cola
    // creció (se apendó al menos una rola nueva).
    private suspend fun refillAutoplayOnce(
        seedVideoId: String,
        seedTitle: String,
        seedIsVideo: Boolean,
    ): Boolean {
        val state = playerManager.state.value
        val seed = state.current?.takeIf { it.videoId == seedVideoId }
            ?: return false
        if (state.repeatMode != RepeatMode.OFF) return false
        if (lastAutoplaySeed == seedVideoId) return false
        val before = state.queue.size
        // H2d: si la siguiente rola ya es conocida (la que sigue a la
        // seed en el contexto de lista de donde salió), se resuelve y
        // se apenda ANTES de pedir el autoplay: la sucesora no espera
        // a los 2 POSTs de youtubei/v1/next.
        val seedIndex = lastQueueContext.indexOfFirst { it.id == seedVideoId }
        val knownNext = if (seedIndex >= 0) {
            lastQueueContext.getOrNull(seedIndex + 1)?.takeIf { known ->
                state.queue.none { it.videoId == known.id }
            }
        } else {
            null
        }
        if (knownNext != null) {
            resolveAndAppendTail(listOf(knownNext), seedIsVideo)
        }
        val autoplay = repo.fetchAutoplay(seedVideoId, 15)
        val tail = if (autoplay.isNotEmpty()) {
            autoplay
        } else {
            repo.fetchRecommendations(seedVideoId, 15).shuffled()
        }
        if (tail.isEmpty()) {
            return playerManager.state.value.queue.size > before
        }
        val freshState = playerManager.state.value
        val freshCurrent = freshState.current ?: return false
        if (freshCurrent.videoId != seedVideoId) return false
        // H2a: margen de 2 rolas — rellenar cuando quedan ≤2 después de
        // la actual (antes: ≤1, solo cuando sonaba la última).
        if (freshState.queue.size - 1 - freshState.currentIndex > 2) {
            return playerManager.state.value.queue.size > before
        }
        val queuedIds = freshState.queue.map { it.videoId }.toSet()
        val fresh = tail.filter { it.id != seedVideoId && it.id !in queuedIds }
        if (fresh.isEmpty()) {
            return playerManager.state.value.queue.size > before
        }
        resolveAndAppendTail(fresh, seedIsVideo)
        val grown = playerManager.state.value.queue.size > before
        if (grown) {
            lastAutoplaySeed = seedVideoId
            AppLog.logAction(
                context,
                "autoplay: cola rellenada con ${fresh.size} similares de $seedTitle"
            )
        }
        return grown
    }

    // Fase 3.3: re-resolve de la rola actual tras error o cuelgue a
    // media rola. La caché se invalida ANTES de resolver (si no, el
    // re-resolve devolvería la misma URL muerta) y se reanuda en la
    // posición donde se quedó. Si el re-resolve falla, el reproductor
    // salta a la siguiente rola (comportamiento viejo del error).
    // Si el usuario ya picó otra rola, el resultado se descarta.
    private fun refreshCurrentStream(videoId: String, positionMs: Long, isVideo: Boolean) {
        val generation = streamGeneration
        scope.launch {
            repo.invalidateStreamCache(videoId, isVideo)
            val result = repo.resolveStreamUrl(
                MediaItem(
                    id = videoId,
                    title = "",
                    channel = "",
                    durationSeconds = 0L,
                    thumbnailUrl = "",
                    webpageUrl = "https://www.youtube.com/watch?v=$videoId"
                ),
                isVideo
            )
            if (generation != streamGeneration) {
                playerManager.abortStreamRefresh()
                return@launch
            }
            result.fold(
                onSuccess = { url ->
                    if (playerManager.state.value.current?.videoId == videoId) {
                        playerManager.refreshCurrentStream(videoId, url, positionMs)
                    } else {
                        playerManager.abortStreamRefresh()
                    }
                },
                onFailure = { error ->
                    AppLog.logAction(context, "stream: re-resolve FALLO: ${error.message}")
                    playerManager.skipAfterStreamError()
                }
            )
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
