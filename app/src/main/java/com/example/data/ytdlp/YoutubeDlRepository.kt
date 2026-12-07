package com.example.data.ytdlp

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.example.LiquidDropApp
import com.example.model.DownloadConfig
import com.example.model.DownloadMode
import com.example.model.MediaItem
import com.example.model.QualityOption
import com.example.model.defaultAudioQualities
import com.example.model.defaultVideoQualities
import com.example.model.formatBytes
import com.example.util.AppLog
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.cipher.PlayerConfigRepository
import com.metrolist.innertubex.cipher.RemotePlayerConfigStore
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.extraction.StreamResolveException
import com.metrolist.innertubex.extraction.YtConfigParserImpl
import com.metrolist.innertubex.models.YouTubeClient
import com.metrolist.innertubex.transcriptCues
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource

// Headers del cliente VISIONOS (el que crea las URLs de stream): el
// User-Agent y el Origin/Referer con los que googlevideo espera que se
// pidan los bytes. BitChord documenta que googlevideo mete el cliente
// en la URL y COMPARA los headers de quien descarga con los de quien
// creó la URL: si no coinciden, estrangula la descarga hasta hacerla
// lentísima o la rechaza con 403. Por eso el reproductor (PlayerManager)
// y el probe usan estos mismos headers. El resolve VISIONOS crea la URL
// con este User-Agent.
const val VISIONOS_USER_AGENT =
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 " +
        "(KHTML, like Gecko) Version/26.0 Safari/605.1.15"
const val VISIONOS_ORIGIN = "https://www.youtube.com"
const val VISIONOS_REFERER = "https://www.youtube.com/"

// User-Agents de los otros clientes que pueden crear una URL de stream
// (BitChord PlayerClient): se usan solo para vestir la petición de bytes
// de una URL creada por ESE cliente, nunca para crear URLs nuevas.
private const val ANDROID_USER_AGENT =
    "com.google.android.youtube/21.26.364 (Linux; U; Android 15; en_US; " +
        "Pixel 9 Pro; Build/AP4A.250205.002; Cronet/132.0.6834.79) gzip"
private const val IOS_USER_AGENT =
    "com.google.ios.youtube/21.26.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
private const val TV_USER_AGENT =
    "Mozilla/5.0(SMART-TV; Linux; Tizen 4.0.0.2) AppleWebkit/605.1.15 " +
        "(KHTML, like Gecko) SamsungBrowser/9.2 TV Safari/605.1.15"
private const val WEB_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36"

// ANDROID_VR (v1.8): segundo cliente de la rotación. Medido en vivo
// desde la VM: URLs directas de audio en 0.39 s (Rick Astley: itags
// 139/140/249/251). ANDROID_MUSIC pide login; TVHTML5_SIMPLY y
// WEB_EMBEDDED están muertos, así que no entran en la rotación.
const val ANDROID_VR_USER_AGENT =
    "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; " +
        "eureka-user Build/SQ3A.220605.009.A1) gzip"

// Cliente InnerTube para resolver streams por HTTP plano (sin Python):
// el contexto y los headers con los que se pide el player endpoint.
// VISIONOS y ANDROID_VR son los dos clientes que hoy devuelven URLs
// directas de audio sin login.
private data class InnerTubeClient(
    val tag: String,
    val clientName: String,
    val clientVersion: String,
    val deviceMake: String,
    val deviceModel: String,
    val osName: String,
    val osVersion: String,
    val androidSdkVersion: Int?,
    val userAgent: String,
    // X-YouTube-Client-Name/Version: solo ANDROID_VR los necesita
    // (VISIONOS hoy resuelve solo con el User-Agent; no tocarlo).
    val xClientName: String?,
    val xClientVersion: String?
)

private sealed interface PlayerOutcome {
    data class Url(val url: String) : PlayerOutcome
    data class NotPlayable(val reason: String) : PlayerOutcome
    data object NoUrl : PlayerOutcome
}

// Solo los motivos que PRUEBAN que la rola no se puede reproducir
// (borrada, privada, con edad, bloqueada por región) son permanentes:
// esos sí se memorizan 10 min. LOGIN_REQUIRED o UNPLAYABLE con
// "recargar la página" son del cliente/IP, no de la rola: devuelven
// NoUrl para que la rotación pruebe el siguiente cliente.
private fun isPermanentNotPlayable(reason: String): Boolean {
    val text = reason.lowercase()
    if (text.contains("age") || text.contains("edad")) return true
    if (text.contains("unavailable") || text.contains("no disponible")) return true
    if (text.contains("private") || text.contains("privad")) return true
    if (text.contains("removed") || text.contains("eliminad")) return true
    if (text.contains("copyright") || text.contains("derechos")) return true
    if (text.contains("country") || text.contains("país") || text.contains("pais")) return true
    if (text.contains("region") || text.contains("región")) return true
    return false
}

/**
 * Los headers con los que hay que pedir los bytes de una URL de stream:
 * los del cliente que LA CREÓ, no siempre los de VISIONOS. googlevideo
 * mete el cliente en la URL como `c=` (BitChord PlayerClient.forStreamUrl)
 * y compara los headers de quien descarga con los de quien creó la URL:
 * si no coinciden, estrangula la descarga o la rechaza con 403. Si la
 * URL no dice quién la creó, VISIONOS (el del resolve rápido). Lo usan
 * el probe (antes de darle la URL al reproductor) y el DataSource del
 * reproductor (PlayerManager), para cada URL de YouTube.
 */
fun streamClientHeaders(url: String): Map<String, String> {
    val client = Regex("[?&]c=([^&]+)").find(url)?.groupValues?.getOrNull(1)
        ?.uppercase() ?: return visionOsHeaders()
    return when {
        client.startsWith("VISIONOS") -> visionOsHeaders()
        client == "ANDROID_VR" -> mapOf(
            "User-Agent" to ANDROID_VR_USER_AGENT,
            "X-YouTube-Client-Name" to "28",
            "X-YouTube-Client-Version" to "1.65.10"
        )
        client.startsWith("ANDROID") -> mapOf("User-Agent" to ANDROID_USER_AGENT)
        client.startsWith("IOS") -> mapOf("User-Agent" to IOS_USER_AGENT)
        client.startsWith("TVHTML5") -> mapOf(
            "User-Agent" to TV_USER_AGENT,
            "Origin" to VISIONOS_ORIGIN,
            "Referer" to VISIONOS_REFERER
        )
        client.startsWith("WEB") || client == "MWEB" -> mapOf(
            "User-Agent" to WEB_USER_AGENT,
            "Origin" to VISIONOS_ORIGIN,
            "Referer" to VISIONOS_REFERER
        )
        else -> visionOsHeaders()
    }
}

private fun visionOsHeaders(): Map<String, String> = mapOf(
    "User-Agent" to VISIONOS_USER_AGENT,
    "Origin" to VISIONOS_ORIGIN,
    "Referer" to VISIONOS_REFERER
)

@Serializable
private data class YtDlpDumpDto(
    val id: String? = null,
    val title: String? = null,
    val uploader: String? = null,
    val channel: String? = null,
    val duration: Double? = null,
    val thumbnail: String? = null,
    @SerialName("webpage_url") val webpageUrl: String? = null,
    val url: String? = null,
    @SerialName("view_count") val viewCount: Long? = null,
    val formats: List<YtDlpFormatDto>? = null,
    val entries: List<YtDlpEntryDto>? = null
)

@Serializable
private data class YtDlpEntryDto(
    val id: String? = null,
    val title: String? = null,
    val uploader: String? = null,
    val channel: String? = null,
    val duration: Double? = null,
    val thumbnail: String? = null,
    val thumbnails: List<YtDlpThumbnailDto>? = null,
    @SerialName("webpage_url") val webpageUrl: String? = null,
    val url: String? = null,
    @SerialName("view_count") val viewCount: Long? = null
)

@Serializable
private data class YtDlpThumbnailDto(
    val url: String? = null,
    val width: Int? = null,
    val height: Int? = null
)

@Serializable
private data class YtDlpFormatDto(
    @SerialName("format_id") val formatId: String? = null,
    val ext: String? = null,
    val height: Int? = null,
    val width: Int? = null,
    val fps: Double? = null,
    val vcodec: String? = null,
    val acodec: String? = null,
    val abr: Double? = null,
    val filesize: Long? = null,
    @SerialName("filesize_approx") val filesizeApprox: Long? = null
)

data class DownloadedFileResult(
    val uri: Uri?,
    val absolutePath: String?,
    val fileSizeBytes: Long,
    val fileName: String
)

class YoutubeDlRepository(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val youtubeUrlRegex = Regex(
        """https?://(?:www\.|m\.|music\.)?(?:youtube\.com/(?:watch\?[^\s]*v=[\w-]+[^\s]*|shorts/[\w-]+[^\s]*|live/[\w-]+[^\s]*|playlist\?[^\s]*)|youtu\.be/[\w-]+[^\s]*)""",
        RegexOption.IGNORE_CASE
    )

    // Caché de detalles del video (LRU, 10 entradas): re-compartir el mismo
    // enlace no vuelve a llamar a yt-dlp.
    private val detailsCache = object : LinkedHashMap<String, MediaItem>(10, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MediaItem>): Boolean =
            size > 10
    }

    // Una sección del inicio: título + rolas reales de esa búsqueda.
    // Si la búsqueda falla o viene vacía, la sección simplemente no se muestra.
    // source es la página de donde salió (FEmusic_home / FEmusic_charts):
    // el pull-to-refresh reemplaza solo las de esa página, sin duplicar.
    // isList es true cuando el servidor la mandó como estantería de
    // LISTA (musicShelfRenderer: "Listen again", "Quick picks") o es la
    // primera estantería y se llama "Recents" — en Home de BitChord
    // esas van como lista de filas compactas en pager, no como tarjetas.
    data class HomeSection(
        val title: String,
        val items: List<MediaItem>,
        val source: String = "",
        val isList: Boolean = false
    )

    // Caché corta de URLs de stream (TTL 10 min, LRU 10): las URLs de
    // googlevideo caducan, pero resolver una tarda varios segundos.
    private data class CachedStream(val url: String, val resolvedAtMs: Long)

    private val streamCache = object : LinkedHashMap<String, CachedStream>(10, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedStream>): Boolean =
            size > 10
    }

    private val streamCacheTtlMs = 10L * 60L * 1000L

    // Resolve COALESCIDO (BitChord StreamResolver.coalescedResolve): una
    // sola resolución en vuelo por videoId, aunque varios lo pidan a la
    // vez (el prefetch y el tap del usuario, o dos taps seguidos). El
    // segundo que llega espera al primero en vez de arrancar otro walk.
    // El Deferred cuelga de resolveScope (no del llamador): si quien
    // llamó cancela su espera, el walk sigue para el otro que espera.
    private val resolveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlightResolves = ConcurrentHashMap<String, Deferred<Result<String>>>()

    // Memoria de "no reproducible" (BitChord StreamResolver.unplayable):
    // un video que ya falló no se vuelve a pedir en 10 min — ni por el
    // tap, ni por el prefetch, ni por el reintento del reproductor. Sin
    // esto, una rola con age gate o borrada se queda en "Cargando…"
    // pidiendo youtubei una y otra vez. 10 min es el mismo presupuesto
    // que el TTL de la caché de streams: si el usuario arregla la causa,
    // no tiene que reiniciar la app.
    private data class UnplayableVerdict(val reason: String, val atMs: Long)

    private val unplayable = ConcurrentHashMap<String, UnplayableVerdict>()
    private val unplayableTtlMs = 10L * 60L * 1000L

    private fun unplayableReason(cacheKey: String): String? {
        val verdict = unplayable[cacheKey] ?: return null
        if (System.currentTimeMillis() - verdict.atMs < unplayableTtlMs) return verdict.reason
        unplayable.remove(cacheKey)
        return null
    }

    private fun rememberUnplayable(cacheKey: String, reason: String) {
        if (unplayable.size > 32) unplayable.clear()
        unplayable[cacheKey] = UnplayableVerdict(reason, System.currentTimeMillis())
    }

    fun extractYoutubeUrl(rawText: String?): String? {
        if (rawText.isNullOrBlank()) return null
        val match = youtubeUrlRegex.find(rawText.trim())
        return match?.value?.trimEnd('.', ',', ';', ')', ']')
    }

    fun isYoutubeOrDirectUrl(input: String): Boolean {
        val trimmed = input.trim()
        return trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            youtubeUrlRegex.containsMatchIn(trimmed)
    }

    suspend fun fetchVideoDetails(rawUrl: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            LiquidDropApp.awaitEngineReady()
            val cleanUrl = extractYoutubeUrl(rawUrl) ?: rawUrl.trim()
            val videoId = extractVideoId(cleanUrl)
            val cached = videoId?.let { synchronized(detailsCache) { detailsCache[it] } }
            if (cached != null) return@runCatching cached
            val request = YoutubeDLRequest(cleanUrl).apply {
                addOption("--dump-single-json")
                addOption("--no-playlist")
                addOption("--no-warnings")
                addOption("--skip-download")
                // Cliente android (sin bloqueo 403). Sin player_skip: en
                // algunos videos saltarse la página deja sin formatos y la
                // descarga falla con "Requested format is not available".
                addOption(
                    "--extractor-args",
                    "youtube:player_client=android"
                )
            }
            AppLog.logAction(context, "yt-dlp dump-json: $cleanUrl")
            val response = YoutubeDL.getInstance().execute(request)
            val dto = json.decodeFromString<YtDlpDumpDto>(response.out)
            val media = mapDumpToMediaItem(dto, cleanUrl)
            videoId?.let { synchronized(detailsCache) { detailsCache[it] = media } }
            media
        }.onFailure { AppLog.logAction(context, "yt-dlp dump-json FALLO: ${it.message}") }
    }

    private fun extractVideoId(url: String): String? {
        Regex("[?&]v=([\\w-]{6,})").find(url)?.let { return it.groupValues[1] }
        Regex("youtu\\.be/([\\w-]{6,})").find(url)?.let { return it.groupValues[1] }
        Regex("youtube\\.com/shorts/([\\w-]{6,})").find(url)?.let { return it.groupValues[1] }
        return null
    }

    suspend fun searchYouTube(query: String, limit: Int = 12): Result<List<MediaItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                LiquidDropApp.awaitEngineReady()
                val trimmed = query.trim()
                require(trimmed.isNotEmpty()) { "La búsqueda está vacía" }
                val searchTarget = "ytsearch$limit:$trimmed"
                val request = YoutubeDLRequest(searchTarget).apply {
                    addOption("--dump-single-json")
                    addOption("--flat-playlist")
                    addOption("--no-warnings")
                    addOption("--skip-download")
                }
                AppLog.logAction(context, "yt-dlp buscar: $trimmed (limit $limit)")
                val response = YoutubeDL.getInstance().execute(request)
                val dump = json.decodeFromString<YtDlpDumpDto>(response.out)
                parseEntries(dump)
            }.onFailure { AppLog.logAction(context, "yt-dlp buscar FALLO: ${it.message}") }
        }

    // Búsqueda en YouTube Music con TIPOS (v1.10): el endpoint
    // youtubei "search" (WEB_REMIX) devuelve los resultados como
    // musicResponsiveListItemRenderer sueltos, uno por
    // itemSectionRenderer, SIN estantes con título. El tipo viene en
    // el subtítulo: "Canción • Artista", "Video • Artista", "Álbum •
    // Artista • año", "Single • ...", "Artista • ...". Verificado
    // 2026-12-07 contra music.youtube.com en vivo (query "payaso de
    // rodeo": 28 secciones, subtítulos con el tipo). Con eso las
    // canciones van en tarjetas cuadradas, los videos en su propia
    // sección 16:9 y los álbumes/artistas abren su lista. Si falla,
    // el ViewModel cae a searchYouTube (yt-dlp, todo como canción).
    enum class YtmKind { SONG, VIDEO, LIST }

    data class YtmSearchResult(
        val songs: List<MediaItem>,
        val videos: List<MediaItem>,
        val lists: List<MediaItem>
    )

    suspend fun searchYtmusic(query: String, limit: Int = 12): Result<YtmSearchResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = URL(
                    "https://music.youtube.com/youtubei/v1/search" +
                        "?key=AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8"
                )
                val bodyObj = JSONObject().apply {
                    put("context", JSONObject().apply {
                        put("client", JSONObject().apply {
                            put("clientName", "WEB_REMIX")
                            put("clientVersion", "1.20240122.01.00")
                            put("hl", "es")
                            put("gl", "MX")
                        })
                    })
                    put("query", query)
                }
                val connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 15000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty(
                        "User-Agent",
                        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                            "(KHTML, like Gecko) Chrome/120.0 Safari/537.36"
                    )
                    setRequestProperty("Origin", "https://music.youtube.com")
                    setRequestProperty("Referer", "https://music.youtube.com/")
                }
                val root = try {
                    connection.outputStream.use {
                        it.write(bodyObj.toString().toByteArray(Charsets.UTF_8))
                    }
                    if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                        error("HTTP ${connection.responseCode}")
                    }
                    val text = connection.inputStream.bufferedReader(Charsets.UTF_8)
                        .use { it.readText() }
                    JSONObject(text)
                } finally {
                    connection.disconnect()
                }
                val sections = root.optJSONObject("contents")
                    ?.optJSONObject("tabbedSearchResultsRenderer")
                    ?.optJSONArray("tabs")?.optJSONObject(0)
                    ?.optJSONObject("tabRenderer")
                    ?.optJSONObject("content")
                    ?.optJSONObject("sectionListRenderer")
                    ?.optJSONArray("contents") ?: error("sin resultados")
                val songs = mutableListOf<MediaItem>()
                val videos = mutableListOf<MediaItem>()
                val lists = mutableListOf<MediaItem>()
                for (i in 0 until sections.length()) {
                    val inner = sections.optJSONObject(i)
                        ?.optJSONObject("itemSectionRenderer")
                        ?.optJSONArray("contents") ?: continue
                    for (j in 0 until inner.length()) {
                        val wrapper = inner.optJSONObject(j) ?: continue
                        val renderer = wrapper
                            .optJSONObject("musicResponsiveListItemRenderer") ?: continue
                        val subtitle = subtitleOf(renderer)
                        val item = parseYtmusicItem(wrapper) ?: continue
                        val (kind, artist) = classifyYtmSubtitle(subtitle)
                        val fixed = when {
                            kind == YtmKind.LIST && subtitle.startsWith("Artista") ->
                                item.copy(channel = "Artista")
                            artist.isNotBlank() -> item.copy(channel = artist)
                            else -> item
                        }
                        when (kind) {
                            YtmKind.SONG -> if (songs.size < limit) songs += fixed
                            YtmKind.VIDEO -> if (videos.size < 8) videos += fixed
                            YtmKind.LIST -> if (lists.size < 8) lists += fixed
                        }
                    }
                }
                AppLog.logAction(
                    context,
                    "ytmusic buscar: $query -> ${songs.size} rolas, " +
                        "${videos.size} videos, ${lists.size} listas"
                )
                YtmSearchResult(songs, videos, lists)
            }.onFailure {
                AppLog.logAction(context, "ytmusic buscar FALLO: ${it.message}")
            }
        }

    // Subtítulo de un musicResponsiveListItemRenderer (columna 1):
    // "Canción • Artista • duración", "Álbum • Artista • año", etc.
    private fun subtitleOf(renderer: JSONObject): String {
        val col1 = renderer.optJSONArray("flexColumns")?.optJSONObject(1)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
        return runsText(col1?.optJSONObject("text"))
    }

    // Tipo + artista del subtítulo de búsqueda. Sin prefijo conocido
    // se trata como canción y el subtítulo entero queda de artista.
    private fun classifyYtmSubtitle(subtitle: String): Pair<YtmKind, String> {
        val parts = subtitle.split(" • ").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return YtmKind.SONG to ""
        val kind = when (parts[0]) {
            "Video" -> YtmKind.VIDEO
            "Álbum", "Single", "Lista de reproducción", "Lista", "Artista" -> YtmKind.LIST
            else -> YtmKind.SONG
        }
        // "Canción • Artista • 3:12" -> artista = partes[1]. En
        // "Canción • Artista" sin duración, igual. Si solo viene el
        // tipo ("Canción"), no hay artista.
        val artist = parts.getOrNull(1).orEmpty()
        return kind to artist
    }

    // Una página de secciones del inicio de music.youtube.com con la
    // API interna de YouTube Music (youtubei, cliente WEB_REMIX): home
    // (FEmusic_home) o charts (FEmusic_charts). Sin login, sin yt-dlp
    // (que no puede con esa página: el home da "Unsupported URL"). El
    // ViewModel pide las dos páginas en paralelo y muestra cada una en
    // cuanto llega; la que falle simplemente no aporta nada.
    suspend fun fetchYtmusicPage(browseId: String): Result<List<HomeSection>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val root = ytmusicBrowseJson(browseId, null)
                    ?: error("Sin respuesta de YouTube Music ($browseId)")
                val parsed = parseYtmusicSections(root)
                    .map { it.copy(source = browseId) }
                AppLog.logAction(
                    context,
                    "ytmusic home: $browseId -> ${parsed.size} secciones, " +
                        "${parsed.sumOf { it.items.size }} items"
                )
                parsed
            }.onFailure {
                AppLog.logAction(context, "ytmusic home FALLO ($browseId): ${it.message}")
                throw it
            }
        }

    // Recomendaciones ("A continuación") de YouTube Music para un video:
    // el endpoint youtubei "next" con la radio automática RDAMVM<videoId>
    // devuelve la cola que YouTube pondría después. Verificado 2026-12-06:
    // music.youtube.com + WEB_REMIX + playlistId RDAMVM<id> da ~50 rolas
    // (sin playlistId da 0). Es lo que hace que "siguiente" funcione
    // cuando la rola se tocó sola, sin lista ni playlist detrás: sin
    // esto la cola tiene una sola rola y el botón no hace nada. Las rolas
    // vienen con título, artista, miniatura y duración; la URL de stream
    // se resuelve después, con el mismo prefetch de siempre.
    suspend fun fetchRecommendations(videoId: String, limit: Int = 10): List<MediaItem> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = URL(
                    "https://music.youtube.com/youtubei/v1/next" +
                        "?key=AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8"
                )
                val body = "{\"context\":{\"client\":{\"clientName\":\"WEB_REMIX\"," +
                    "\"clientVersion\":\"1.20240122.01.00\",\"hl\":\"es\",\"gl\":\"MX\"}}," +
                    "\"videoId\":\"$videoId\",\"playlistId\":\"RDAMVM$videoId\"}"
                val connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 15000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty(
                        "User-Agent",
                        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                            "(KHTML, like Gecko) Chrome/120.0 Safari/537.36"
                    )
                    setRequestProperty("Origin", "https://music.youtube.com")
                    setRequestProperty("Referer", "https://music.youtube.com/")
                }
                try {
                    if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                        AppLog.logAction(
                            context,
                            "ytmusic recomendaciones FALLO: HTTP ${connection.responseCode}"
                        )
                        return@runCatching emptyList<MediaItem>()
                    }
                    val text = connection.inputStream.bufferedReader(Charsets.UTF_8)
                        .use { it.readText() }
                    val root = JSONObject(text)
                    val panel = root.optJSONObject("contents")
                        ?.optJSONObject("singleColumnMusicWatchNextResultsRenderer")
                        ?.optJSONObject("tabbedRenderer")
                        ?.optJSONObject("watchNextTabbedResultsRenderer")
                        ?.optJSONArray("tabs")?.optJSONObject(0)
                        ?.optJSONObject("tabRenderer")
                        ?.optJSONObject("content")
                        ?.optJSONObject("musicQueueRenderer")
                        ?.optJSONObject("content")
                        ?.optJSONObject("playlistPanelRenderer")
                        ?.optJSONArray("contents") ?: return@runCatching emptyList<MediaItem>()
                    val out = mutableListOf<MediaItem>()
                    val seen = HashSet<String>()
                    for (i in 0 until panel.length()) {
                        if (out.size >= limit) break
                        val r = panel.optJSONObject(i)
                            ?.optJSONObject("playlistPanelVideoRenderer") ?: continue
                        val id = r.optString("videoId").takeIf { it.isNotBlank() }
                            ?: r.optJSONObject("navigationEndpoint")
                                ?.optJSONObject("watchEndpoint")
                                ?.optString("videoId")
                        if (id.isNullOrBlank() || id == videoId || !seen.add(id)) continue
                        val title = runsText(r.optJSONObject("title"))
                        if (title.isBlank()) continue
                        // El artista es el primer run de longBylineText
                        // ("Rick Astley • 1 M de visualizaciones • ...").
                        val artist = r.optJSONObject("longBylineText")
                            ?.optJSONArray("runs")?.optJSONObject(0)
                            ?.optString("text", "").orEmpty()
                            .ifBlank { r.optJSONObject("shortBylineText")?.let { runsText(it) }.orEmpty() }
                        val thumbs = r.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                        out += MediaItem(
                            id = id,
                            title = title,
                            channel = artist.ifBlank { "YouTube" },
                            durationSeconds = parseLengthText(
                                runsText(r.optJSONObject("lengthText"))
                            ),
                            thumbnailUrl = largestThumbnail(thumbs)
                                .ifBlank { "https://i.ytimg.com/vi/$id/hqdefault.jpg" },
                            webpageUrl = "https://music.youtube.com/watch?v=$id"
                        )
                    }
                    AppLog.logAction(
                        context,
                        "ytmusic recomendaciones: $videoId -> ${out.size} rolas"
                    )
                    out
                } finally {
                    connection.disconnect()
                }
            }.onFailure {
                AppLog.logAction(context, "ytmusic recomendaciones FALLO: ${it.message}")
            }.getOrDefault(emptyList())
        }

    // "3:15" o "1:02:30" a segundos; lo que no se entienda es 0.
    private fun parseLengthText(text: String): Long {
        val parts = text.trim().split(":").mapNotNull { it.toLongOrNull() }
        if (parts.isEmpty()) return 0L
        var total = 0L
        for (part in parts) total = total * 60 + part
        return total
    }

    // Canciones de una playlist/álbum/artista de YouTube Music: segundo
    // POST browse con su browseId (+ params). Se recorre todo el JSON en
    // orden y se juntan las rolas reproducibles (videoId), sin duplicados.
    suspend fun fetchBrowseTracks(browseId: String, params: String?): Result<List<MediaItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                AppLog.logAction(context, "ytmusic browse lista: $browseId")
                val root = ytmusicBrowseJson(browseId, params)
                    ?: error("Sin respuesta de YouTube Music")
                val tracks = mutableListOf<MediaItem>()
                collectYtmusicSongs(root, tracks, HashSet())
                AppLog.logAction(context, "ytmusic browse lista: ${tracks.size} rolas")
                tracks
            }.onFailure {
                AppLog.logAction(context, "ytmusic browse lista FALLO: ${it.message}")
                throw it
            }
        }

    // --- Cliente de la API interna de YouTube Music (youtubei) ---

    private fun ytmusicBrowseJson(browseId: String, params: String?): JSONObject? {
        // La key es la pública del cliente web de YouTube Music.
        val url = URL(
            "https://music.youtube.com/youtubei/v1/browse" +
                "?key=AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8"
        )
        val body = buildString {
            append("{\"context\":{\"client\":{\"clientName\":\"WEB_REMIX\",")
            append("\"clientVersion\":\"1.20240122.01.00\",\"hl\":\"es\",\"gl\":\"MX\"}},")
            append("\"browseId\":\"")
            append(browseId)
            append("\"")
            if (!params.isNullOrBlank()) {
                append(",\"params\":\"")
                append(params)
                append("\"")
            }
            append("}")
        }
        AppLog.logAction(context, "ytmusic browse: $browseId")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 15000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/120.0 Safari/537.36"
            )
            setRequestProperty("Origin", "https://music.youtube.com")
            setRequestProperty("Referer", "https://music.youtube.com/")
        }
        try {
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                AppLog.logAction(
                    context,
                    "ytmusic browse FALLO: HTTP ${connection.responseCode} ($browseId)"
                )
                return null
            }
            val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return JSONObject(text)
        } finally {
            connection.disconnect()
        }
    }

    private fun parseYtmusicSections(root: JSONObject): List<HomeSection> {
        val out = mutableListOf<HomeSection>()
        val contents = root.optJSONObject("contents")
            ?.optJSONObject("singleColumnBrowseResultsRenderer")
            ?.optJSONArray("tabs")?.optJSONObject(0)
            ?.optJSONObject("tabRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("sectionListRenderer")
            ?.optJSONArray("contents") ?: return out
        for (i in 0 until contents.length()) {
            val sectionObj = contents.optJSONObject(i) ?: continue
            // musicTastebuilderShelfRenderer y otras sin contenido se ignoran solas.
            // musicShelfRenderer = estantería de LISTA (filas); el
            // carrusel es musicCarouselShelfRenderer.
            val isListRenderer = sectionObj.optJSONObject("musicShelfRenderer") != null
            val shelf = sectionObj.optJSONObject("musicCarouselShelfRenderer")
                ?: sectionObj.optJSONObject("musicShelfRenderer")
                ?: continue
            val header = shelf.optJSONObject("header")
            var title = ""
            header?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")?.let {
                title = runsText(it.optJSONObject("title"))
            }
            if (title.isBlank()) {
                header?.optJSONObject("musicShelfHeaderRenderer")?.let {
                    title = runsText(it.optJSONObject("title"))
                }
            }
            if (title.isBlank()) continue
            val itemsArray = shelf.optJSONArray("contents") ?: continue
            val items = mutableListOf<MediaItem>()
            // Máx. 20 por sección: la respuesta de charts pesa 3.5 MB.
            for (j in 0 until minOf(itemsArray.length(), 20)) {
                parseYtmusicItem(itemsArray.optJSONObject(j) ?: continue)?.let { items += it }
            }
            if (items.isNotEmpty()) {
                // (v1.10.5, Home de BitChord): LISTA si el renderer es
                // de lista, si el título es de los de lista ("Listen
                // again", "Quick picks") o si es la primera estantería
                // y se llama "Recents".
                val isList = isListRenderer ||
                    title.equals("Listen again", ignoreCase = true) ||
                    title.equals("Quick picks", ignoreCase = true) ||
                    (out.isEmpty() && title.equals("Recents", ignoreCase = true))
                out += HomeSection(title, items, isList = isList)
            }
        }
        return out
    }

    // Junta en orden todas las rolas con videoId que haya en cualquier
    // parte del JSON (los tracks de una playlist/álbum vienen como
    // musicResponsiveListItemRenderer). Las playlists dentro de la página
    // no se juntan (browseId != null se filtra aquí).
    private fun collectYtmusicSongs(node: Any?, out: MutableList<MediaItem>, seen: HashSet<String>) {
        when (node) {
            is JSONObject -> {
                parseYtmusicItem(node)?.let { item ->
                    if (item.browseId == null && seen.add(item.id)) out += item
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    collectYtmusicSongs(node.opt(keys.next()), out, seen)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) collectYtmusicSongs(node.opt(i), out, seen)
            }
        }
    }

    // Un item de sección de YT Music: canción (watchEndpoint.videoId) o
    // playlist/álbum/artista (browseEndpoint). Devuelve null si no trae
    // nada útil (título vacío y sin video ni browseId).
    private fun parseYtmusicItem(wrapper: JSONObject): MediaItem? {
        wrapper.optJSONObject("musicTwoRowItemRenderer")?.let { r ->
            val title = runsText(r.optJSONObject("title"))
            val channel = runsText(r.optJSONObject("subtitle"))
            val nav = r.optJSONObject("navigationEndpoint")
            val videoId = nav?.optJSONObject("watchEndpoint")?.optString("videoId")
            val browse = nav?.optJSONObject("browseEndpoint")
            return buildYtmusicItem(
                title, channel, videoId,
                browse?.optString("browseId"), browse?.optString("params"),
                thumbnailsOf(r, "thumbnailRenderer")
            )
        }
        wrapper.optJSONObject("musicResponsiveListItemRenderer")?.let { r ->
            val columns = r.optJSONArray("flexColumns")
            val col0 = columns?.optJSONObject(0)
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            val col1 = columns?.optJSONObject(1)
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            val title = runsText(col0?.optJSONObject("text"))
            val channel = runsText(col1?.optJSONObject("text"))
            var videoId = col0?.optJSONObject("text")?.optJSONArray("runs")?.optJSONObject(0)
                ?.optJSONObject("navigationEndpoint")
                ?.optJSONObject("watchEndpoint")?.optString("videoId")
            if (videoId.isNullOrBlank()) {
                videoId = r.optJSONObject("overlay")
                    ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                    ?.optJSONObject("content")
                    ?.optJSONObject("musicPlayButtonRenderer")
                    ?.optJSONObject("playNavigationEndpoint")
                    ?.optJSONObject("watchEndpoint")?.optString("videoId")
            }
            val browse = r.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
            return buildYtmusicItem(
                title, channel, videoId,
                browse?.optString("browseId"), browse?.optString("params"),
                thumbnailsOf(r, "thumbnail")
            )
        }
        return null
    }

    private fun buildYtmusicItem(
        title: String,
        channel: String,
        videoId: String?,
        browseId: String?,
        browseParams: String?,
        thumbnailUrl: String
    ): MediaItem? {
        if (title.isBlank() && videoId.isNullOrBlank() && browseId.isNullOrBlank()) return null
        return if (!videoId.isNullOrBlank()) {
            MediaItem(
                id = videoId,
                title = title,
                channel = channel,
                durationSeconds = 0L,
                thumbnailUrl = thumbnailUrl,
                webpageUrl = "https://music.youtube.com/watch?v=$videoId"
            )
        } else if (!browseId.isNullOrBlank()) {
            MediaItem(
                id = browseId,
                title = title,
                channel = channel,
                durationSeconds = 0L,
                thumbnailUrl = thumbnailUrl,
                webpageUrl = "https://music.youtube.com/playlist?list=$browseId",
                browseId = browseId,
                browseParams = browseParams
            )
        } else {
            null
        }
    }

    // Texto de un objeto con "runs": se concatenan tal cual (los
    // separadores ", " o " • " ya vienen en los runs).
    private fun runsText(obj: JSONObject?): String {
        if (obj == null) return ""
        val runs = obj.optJSONArray("runs") ?: return obj.optString("simpleText", "")
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            sb.append(runs.optJSONObject(i)?.optString("text", "") ?: "")
        }
        return sb.toString()
    }

    private fun largestThumbnail(thumbnails: JSONArray?): String {
        if (thumbnails == null) return ""
        var bestUrl = ""
        var bestWidth = -1
        for (i in 0 until thumbnails.length()) {
            val t = thumbnails.optJSONObject(i) ?: continue
            val width = t.optInt("width", 0)
            val url = t.optString("url", "")
            if (url.isNotBlank() && width >= bestWidth) {
                bestWidth = width
                bestUrl = url
            }
        }
        // La portada en ALTA resolución (v1.10): YouTube Music sirve la
        // miniatura al tamaño que se pida con el sufijo =wNNN-hNNN
        // (verificado 2026-12-07: =w1080-h1080-l90-rj devuelve una
        // imagen real de 1080x1074, 223 KB, en vez de la de 544).
        // Sin esto la portada de 544 se estira en el reproductor y se
        // ve borrosa ("dlv").
        return upgradeThumbnailUrl(bestUrl)
    }

    // Sube la resolución de una miniatura conocida: las de
    // googleusercontent (YouTube Music) se piden a 1080 con el sufijo
    // =w1080-h1080-l90-rj; las demás se dejan tal cual (las de yt-dlp
    // ya vienen con su mayor tamaño elegido por ancho).
    private fun upgradeThumbnailUrl(url: String): String {
        if (url.isBlank()) return url
        if (!url.contains("googleusercontent.com/")) return url
        val idx = url.indexOf("=w")
        if (idx < 0) return url
        return url.substring(0, idx) + "=w1080-h1080-l90-rj"
    }

    // La miniatura vive en "thumbnailRenderer" (tarjetas twoRow) o en
    // "thumbnail" (items de lista); ambas con la misma forma adentro.
    private fun thumbnailsOf(renderer: JSONObject, key: String): String {
        val thumbnails = renderer.optJSONObject(key)
            ?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails")
        return largestThumbnail(thumbnails)
    }

    /** Lo que devolvió el resolve InnerTube: URL directa, "no reproducible"
     * PERMANENTE (rola borrada, privada, con edad, bloqueada por región:
     * reintentar no lo arregla) o sin URL (fallo del cliente, red o sin
     * formatos con URL: probar el siguiente cliente de la rotación). */
    private sealed interface PlayerOutcome {
        data class Url(val url: String) : PlayerOutcome
        data class NotPlayable(val reason: String) : PlayerOutcome
        data object NoUrl : PlayerOutcome
    }

    // Los dos clientes de la rotación rápida (v1.8). VISIONOS: medido
    // 0.45-0.71 s con 5 audios con URL (251, 250, 140, 139, 249).
    // ANDROID_VR: medido 0.39 s con 4 audios con URL (251, 140, 139, 249).
    private val visionOsClient = InnerTubeClient(
        tag = "visionOS",
        clientName = "VISIONOS",
        clientVersion = "1.02",
        deviceMake = "Apple",
        deviceModel = "RealityDevice17,1",
        osName = "visionOS",
        osVersion = "26.5.23O471",
        androidSdkVersion = null,
        userAgent = VISIONOS_USER_AGENT,
        xClientName = null,
        xClientVersion = null
    )
    private val androidVrClient = InnerTubeClient(
        tag = "androidVR",
        clientName = "ANDROID_VR",
        clientVersion = "1.65.10",
        deviceMake = "Oculus",
        deviceModel = "Quest 3",
        osName = "Android",
        osVersion = "12L",
        androidSdkVersion = 32,
        userAgent = ANDROID_VR_USER_AGENT,
        xClientName = "28",
        xClientVersion = "1.65.10"
    )

    // InnerTubeX v0.13.2 (v1.9, GPL-3.0 — el repo ya es público): el
    // extractor que usa BitChord. Hace en proceso lo que el resolve a
    // mano no puede: elegir el cliente que sí da URL directa, descifrar
    // el player (QuackJS, sin motor JS en la app) y sacar los PO tokens.
    // Singleton perezoso: el extractor guarda la config del player
    // (TTL 3 h) y los programas compilados, así que crearlo por resolve
    // sería pagar la descarga del player en cada rola. Si la creación
    // falla (sin red al primer uso), el stack queda en null y el
    // resolve cae a la rotación de siempre sin romper nada.
    private data class InnerTubeXStack(
        val extractor: InnerTubeExtractor,
        val innerTube: InnerTube
    )

    private val innerTubeXStack: InnerTubeXStack? by lazy {
        runCatching {
            // InnerTubeX manda el body del player como JSON (PlayerBody):
            // sin ContentNegotiation Ktor no puede serializarlo y el
            // extract falla con NETWORK antes de tocar YouTube. Es el
            // mismo setup que usan los tests de la librería.
            val httpClient = HttpClient(OkHttp) {
                install(ContentNegotiation) {
                    json(Json { ignoreUnknownKeys = true })
                }
            }
            val innerTube = InnerTube(httpClient = httpClient)
            val configStore = RemotePlayerConfigStore(
                httpClient = innerTube.httpClient,
                repository = PlayerConfigRepository.disabled(),
            )
            val cipher = YouTubeCipherService(innerTube.httpClient, configStore)
            val extractor = InnerTubeExtractor(
                configParser = YtConfigParserImpl(
                    innerTube.httpClient, innerTube, configStore, cipherService = cipher
                ),
                cipherService = cipher,
                innerTube = innerTube,
            )
            InnerTubeXStack(extractor, innerTube)
        }.onFailure {
            AppLog.logAction(context, "innertubeX: no se pudo crear (${it.message})")
        }.getOrNull()
    }

    // LETRAS (v1.10.2, cadena de BitChord, verificada en vivo
    // 2026-12-07: LRCLIB /api/get + /api/search, lrc.red
    // search.json + /s/{ISRC}.ttml y Unison responden; YTM y el
    // transcript de InnerTubeX se conservan como fuentes). pick()
    // de BitChord: gana el primer resultado con tiempos por palabra,
    // si no el primer line-synced, si no el primer plano. Las 5
    // fuentes se piden EN PARALELO (cada una con su timeout de 6 s)
    // para no sumar latencias.
    data class LyricWord(val text: String, val startMs: Long, val endMs: Long)
    data class LyricLine(
        val text: String,
        val startMs: Long,
        val endMs: Long? = null,
        val words: List<LyricWord> = emptyList()
    )

    // Resultado del fetch de letra (v1.10.3, punto 5): además de las
    // líneas, el nombre para mostrar del proveedor ganador, para
    // enseñarlo en la vista de letra ("Lyrics by LRCLIB").
    data class LyricsResult(val lines: List<LyricLine>, val source: String)

    suspend fun fetchLyrics(
        videoId: String,
        title: String,
        artist: String,
        durationMs: Long
    ): Result<LyricsResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val results = coroutineScope {
                    listOf(
                        async { runCatching { fetchLyricsLrcRed(title, artist, durationMs) }.getOrNull() },
                        async { runCatching { fetchLyricsLrclib(title, artist, durationMs) }.getOrNull() },
                        async { runCatching { fetchLyricsUnison(title, artist, durationMs) }.getOrNull() },
                        async { runCatching { fetchLyricsYtm(videoId) }.getOrNull() },
                        async { runCatching { fetchLyricsTranscript(videoId) }.getOrNull() }
                    ).awaitAll()
                }
                // pick(): word-synced primero, luego line-synced, luego plano.
                val picked = results.firstOrNull { lines ->
                    !lines.isNullOrEmpty() && lines.any { it.words.isNotEmpty() }
                } ?: results.firstOrNull { lines ->
                    !lines.isNullOrEmpty() && lines.any { it.startMs > 0 }
                } ?: results.firstOrNull { !it.isNullOrEmpty() }
                if (picked.isNullOrEmpty()) error("sin letra para esta rola")
                val source = when {
                    results.getOrNull(0) === picked -> "lrc.red"
                    results.getOrNull(1) === picked -> "LRCLIB"
                    results.getOrNull(2) === picked -> "Unison"
                    results.getOrNull(3) === picked -> "YouTube Music"
                    else -> "InnerTubeX"
                }
                // (v1.10.5, F1): el TTML word-synced del ganador a
                // veces empieza tarde — el de Unison para "OLIVIA LA
                // FLAKA" arranca en 10.32 s y faltan las 4 primeras
                // líneas, que LRCLIB sí trae desde 0.03 s. Si el
                // ganador word-synced empieza después de 3 s y alguna
                // fuente line-synced cubre antes de ese instante, se
                // fusionan sus líneas previas delante del ganador y se
                // re-normaliza. El crédito sigue siendo el del ganador.
                val firstStart = picked.minOfOrNull { it.startMs } ?: 0L
                val merged = if (picked.any { it.words.isNotEmpty() } && firstStart > 3000L) {
                    val lineSynced = results.firstOrNull { lines ->
                        !lines.isNullOrEmpty() && lines.none { it.words.isNotEmpty() } &&
                            lines.any { it.startMs > 0 }
                    }
                    val prefix = lineSynced
                        ?.filter { it.startMs < firstStart }.orEmpty()
                    if (prefix.isNotEmpty()) prefix + picked else picked
                } else picked
                // (v1.10.4): normalizar intervalos antes de entregar.
                val normalized = normalizeLyricLines(merged)
                AppLog.logAction(
                    context,
                    "letras $source: $videoId -> ${normalized.size} líneas " +
                        "(wordSync=${normalized.any { it.words.isNotEmpty() }})"
                )
                LyricsResult(normalized, source)
            }.onFailure {
                AppLog.logAction(context, "letras FALLO ($videoId): ${it.message}")
            }
        }

    // Normalización de intervalos (v1.10.4, como BitChord LyricLine.kt
    // y LyricFocus.kt): ordena por startMs; si dos líneas comparten el
    // mismo startMs se queda una sola (la que trae tiempos por palabra,
    // si no la más larga); recorta cada endMs al startMs de la siguiente
    // línea para que NUNCA se solapen; si falta endMs usa el startMs de
    // la siguiente línea como fin (última línea: fin de su última palabra
    // + 2 s). La activa es la única cuyo intervalo [startMs, endMs)
    // contiene la posición; en los huecos, ninguna. La distancia a la
    // siguiente línea NO es evidencia de fin (BitChord es explícito),
    // así que un endMs del proveedor más corto que el siguiente inicio
    // se respeta tal cual.
    private fun normalizeLyricLines(lines: List<LyricLine>): List<LyricLine> {
        val sorted = lines.filter { it.text.isNotBlank() }.sortedBy { it.startMs }
        val deduped = sorted.groupBy { it.startMs }.values.map { group ->
            group.maxWithOrNull(
                compareBy<LyricLine> { it.words.isNotEmpty() }.thenBy { it.text.length }
            ) ?: group.first()
        }.sortedBy { it.startMs }
        return deduped.mapIndexed { index, line ->
            val nextStart = deduped.getOrNull(index + 1)?.startMs
            val end = when {
                line.endMs != null && line.endMs > line.startMs &&
                    (nextStart == null || line.endMs <= nextStart) -> line.endMs
                nextStart != null && nextStart > line.startMs -> nextStart
                else -> {
                    val lastWordEnd = line.words.maxOfOrNull { it.endMs }
                    if (lastWordEnd != null && lastWordEnd > line.startMs) lastWordEnd + 2000L
                    else null
                }
            }
            line.copy(endMs = end)
        }
    }

    // Transcript de InnerTubeX (respaldo de la v1.10): líneas con tiempo.
    private suspend fun fetchLyricsTranscript(videoId: String): List<LyricLine>? {
        val stack = innerTubeXStack ?: return null
        val cues = stack.innerTube.transcriptCues(YouTubeClient.WEB_REMIX, videoId)
        val lines = cues
            .filter { it.text.isNotBlank() }
            .map { LyricLine(text = it.text.trim(), startMs = it.startMs) }
        return lines.takeIf { it.isNotEmpty() }
    }

    // ---- HTTP común de los proveedores de letras (BitChord
    // LyricsHttp.kt: timeout corto, 6 s; una letra que llega tarde no
    // sirve y los respaldos son mejor respuesta). ----
    private fun lyricsGetText(url: String): String? {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6000
            readTimeout = 6000
            setRequestProperty("User-Agent", LYRICS_USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            return connection.inputStream.bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
        } catch (_: Exception) {
            return null
        } finally {
            connection.disconnect()
        }
    }

    // ---- LRCLIB (https://lrclib.net/docs, verificado en vivo):
    // GET /api/get?track_name&artist_name&duration (segundos, ±2 s)
    // y si falla GET /api/search?track_name&artist_name (gana la de
    // duración más cercana). Respuesta: syncedLyrics en LRC
    // [mm:ss.xx] (a veces enhanced con <mm:ss.xx> por palabra) o
    // plainLyrics. Sin key. ----
    private fun fetchLyricsLrclib(
        title: String,
        artist: String,
        durationMs: Long
    ): List<LyricLine>? {
        val cleanTitle = cleanTrackTitle(title)
        val cleanArtist = artist.trim()
        if (cleanTitle.isBlank() || cleanArtist.isBlank()) return null
        val seconds = (durationMs / 1000).toInt()
        val exactUrl = "https://lrclib.net/api/get" +
            "?track_name=${URLEncoder.encode(cleanTitle, "UTF-8")}" +
            "&artist_name=${URLEncoder.encode(cleanArtist, "UTF-8")}" +
            "&duration=$seconds"
        var synced = lyricsGetText(exactUrl)
            ?.let { runCatching { parseLrclibRecord(JSONObject(it)) }.getOrNull() }
        if (synced.isNullOrEmpty()) {
            val searchUrl = "https://lrclib.net/api/search" +
                "?track_name=${URLEncoder.encode(cleanTitle, "UTF-8")}" +
                "&artist_name=${URLEncoder.encode(cleanArtist, "UTF-8")}"
            val body = lyricsGetText(searchUrl) ?: return null
            val hits = runCatching { JSONArray(body) }.getOrNull() ?: return null
            var best: List<LyricLine>? = null
            var bestDiff = Double.MAX_VALUE
            for (i in 0 until hits.length()) {
                val rec = hits.optJSONObject(i) ?: continue
                val lines = parseLrclibRecord(rec) ?: continue
                // Sin duración conocida no hay con qué desempatar: gana
                // el primer hit (el orden del buscador), no el más corto.
                val diff = if (seconds > 0) {
                    kotlin.math.abs(rec.optDouble("duration", 0.0) - seconds)
                } else 0.0
                if (diff < bestDiff) {
                    bestDiff = diff
                    best = lines
                }
            }
            synced = best
        }
        return synced?.takeIf { it.isNotEmpty() }
    }

    private fun parseLrclibRecord(rec: JSONObject): List<LyricLine>? {
        val synced = rec.optString("syncedLyrics").takeIf { it.isNotBlank() }
        if (synced != null) return parseLrc(synced).takeIf { it.isNotEmpty() }
        val plain = rec.optString("plainLyrics").takeIf { it.isNotBlank() } ?: return null
        return plain.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { LyricLine(it, 0L) }
            .toList()
            .takeIf { it.isNotEmpty() }
    }

    // ---- lrc.red (BitChord LrcRed.kt, verificado en vivo):
    // GET /search.json?q={título artista} -> hits con isrc, title,
    // artist, duration (seg). best() estricto: mismo título base,
    // mismas palabras de versión, ≥1 artista compartido, duración
    // ±3 s. Luego GET /s/{ISRC}.ttml (TTML de Apple, por sílaba). ----
    private fun fetchLyricsLrcRed(
        title: String,
        artist: String,
        durationMs: Long
    ): List<LyricLine>? {
        val query = "${cleanTrackTitle(title)} ${artist.trim()}".trim()
        if (query.isBlank()) return null
        val body = lyricsGetText(
            "https://lrc.red/search.json?q=${URLEncoder.encode(query, "UTF-8")}"
        ) ?: return null
        val hits = runCatching { JSONObject(body).optJSONArray("hits") }.getOrNull()
            ?: return null
        val seconds = durationMs / 1000.0
        var best: JSONObject? = null
        var bestDiff = Double.MAX_VALUE
        for (i in 0 until hits.length()) {
            val hit = hits.optJSONObject(i) ?: continue
            val isrc = hit.optString("isrc")
                .takeIf { ISRC_REGEX.matches(it) } ?: continue
            if (!sameRecording(
                    hit.optString("title"), title,
                    hit.optString("artist"), artist
                )
            ) continue
            val hitDuration = hit.optDouble("duration", -1.0)
            val diff = if (durationMs > 0 && hitDuration > 0) {
                kotlin.math.abs(hitDuration - seconds)
            } else 0.0
            if (diff > 3.0) continue
            if (diff < bestDiff) {
                bestDiff = diff
                best = hit
            }
        }
        val isrc = best?.optString("isrc") ?: return null
        val ttml = lyricsGetText("https://lrc.red/s/$isrc.ttml") ?: return null
        return parseTtml(ttml).takeIf { it.isNotEmpty() }
    }

    // ---- Unison (BitChord Unison.kt, verificado en vivo: el endpoint
    // responde; para esta rola devolvió NOT_FOUND, que es un miss
    // válido): GET /lyrics?song&artist&duration (seg) -> JSON
    // {success, data{lyrics, format ttml|lrc, syncType
    // wordsync|linesync|plain}}. ----
    private fun fetchLyricsUnison(
        title: String,
        artist: String,
        durationMs: Long
    ): List<LyricLine>? {
        val seconds = durationMs / 1000
        val url = StringBuilder("https://unison.boidu.dev/lyrics")
            .append("?song=${URLEncoder.encode(cleanTrackTitle(title), "UTF-8")}")
            .append("&artist=${URLEncoder.encode(artist.trim(), "UTF-8")}")
        if (seconds > 0) url.append("&duration=$seconds")
        val body = lyricsGetText(url.toString()) ?: return null
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        if (!root.optBoolean("success", false)) return null
        val data = root.optJSONObject("data") ?: return null
        val lyrics = data.optString("lyrics").takeIf { it.isNotBlank() } ?: return null
        val lines = when {
            data.optString("format").equals("ttml", ignoreCase = true) ->
                parseTtml(lyrics)
            data.optString("syncType").equals("plain", ignoreCase = true) ->
                lyrics.lineSequence()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .map { LyricLine(it, 0L) }
                    .toList()
            else -> parseLrc(lyrics)
        }
        return lines.takeIf { it.isNotEmpty() }
    }

    // ---- LRC (BitChord LrcLib.parseLrc, simplificado): [mm:ss.xx]
    // por línea, varios stamps por línea (coro repetido) y stamps de
    // palabra <mm:ss.xx> (enhanced A2) que se agrupan en palabras.
    // El end de cada palabra es el inicio de la siguiente; la última
    // palabra de la línea termina donde empieza la siguiente línea. ----
    private fun parseLrc(lrc: String): List<LyricLine> {
        val raw = mutableListOf<Triple<Long, String, List<LyricWord>>>()
        for (line in lrc.lineSequence()) {
            val stamps = LRC_STAMP.findAll(line).toList()
            if (stamps.isEmpty()) continue
            val body = line.substring(stamps.last().range.last + 1)
            val text = body.replace(LRC_WORD_STAMP, "").trim()
            if (text.isEmpty()) continue
            val words = parseLrcWords(body)
            for (match in stamps) {
                val (minutes, seconds, fraction) = match.destructured
                raw += Triple(lrcMs(minutes, seconds, fraction), text, words)
            }
        }
        val sorted = raw.sortedBy { it.first }
        return sorted.mapIndexed { index, (start, text, words) ->
            val nextStart = sorted.getOrNull(index + 1)?.first
            val fixedWords = words.mapIndexed { wi, word ->
                val end = when {
                    wi + 1 < words.size -> words[wi + 1].startMs
                    nextStart != null -> minOf(nextStart, word.startMs + 4000L)
                    else -> word.startMs + 2000L
                }
                word.copy(endMs = maxOf(end, word.startMs + 100L))
            }
            LyricLine(text, start, endMs = nextStart, words = fixedWords)
        }
    }

    private fun parseLrcWords(body: String): List<LyricWord> {
        val marks = LRC_WORD_STAMP.findAll(body).toList()
        if (marks.isEmpty()) return emptyList()
        val runs = marks.mapIndexed { index, mark ->
            val until = marks.getOrNull(index + 1)?.range?.first ?: body.length
            val (minutes, seconds, fraction) = mark.destructured
            lrcMs(minutes, seconds, fraction) to
                body.substring(mark.range.last + 1, until)
        }
        val words = mutableListOf<LyricWord>()
        val current = StringBuilder()
        var currentStart = 0L
        var started = false
        fun flush(endMs: Long) {
            val text = current.toString().trim()
            current.setLength(0)
            if (text.isNotEmpty() && started) {
                words += LyricWord(text, currentStart, endMs)
            }
            started = false
        }
        for ((index, run) in runs.withIndex()) {
            val (startMs, text) = run
            if (text.isBlank()) continue
            if (text.first().isWhitespace() && started) flush(startMs)
            if (!started) {
                currentStart = startMs
                started = true
            }
            current.append(text.trim())
            if (text.last().isWhitespace()) {
                flush(runs.getOrNull(index + 1)?.first ?: startMs)
            }
        }
        flush(runs.last().first + 1000L)
        return words
    }

    private fun lrcMs(minutes: String, seconds: String, fraction: String): Long {
        val fractionMs = when (fraction.length) {
            2 -> fraction.toLong() * 10
            3 -> fraction.toLong()
            else -> 0L
        }
        return minutes.toLong() * 60_000 + seconds.toLong() * 1_000 + fractionMs
    }

    // ---- TTML de Apple (BitChord TtmlLyrics.kt, simplificado): <p>
    // por línea, <span begin/end> por sílaba; las sílabas pegadas sin
    // espacio son una sola palabra. Se ignoran traducción,
    // romanización y coros (x-bg): el barrido sigue solo la voz
    // principal. Parser DOM con endurecimiento XXE (como BitChord). ----
    private fun parseTtml(ttml: String): List<LyricLine> {
        return runCatching {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                runCatching {
                    setFeature(
                        "http://apache.org/xml/features/disallow-doctype-decl",
                        true
                    )
                }
                runCatching {
                    setFeature(
                        "http://xml.org/sax/features/external-general-entities",
                        false
                    )
                }
                runCatching {
                    setFeature(
                        "http://xml.org/sax/features/external-parameter-entities",
                        false
                    )
                }
                runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
                runCatching { isExpandEntityReferences = false }
            }
            val document = factory.newDocumentBuilder()
                .parse(InputSource(StringReader(ttml)))
            val paragraphs = document.getElementsByTagName("p")
            val lines = mutableListOf<LyricLine>()
            for (i in 0 until paragraphs.length) {
                val paragraph = paragraphs.item(i) as? Element ?: continue
                ttmlLineFrom(paragraph)?.let { lines += it }
            }
            val sorted = lines.sortedBy { it.startMs }
            sorted.mapIndexed { index, line ->
                line.copy(endMs = sorted.getOrNull(index + 1)?.startMs ?: line.endMs)
            }
        }.getOrDefault(emptyList())
    }

    private fun ttmlLineFrom(paragraph: Element): LyricLine? {
        val pieces = mutableListOf<TtmlPiece>()
        collectTtml(paragraph, pieces)
        val words = mergeTtmlWords(pieces)
        if (words.isEmpty()) {
            // TTML por línea: <p> con stamp y texto sin spans.
            val text = paragraph.textContent?.trim().orEmpty()
            val begin = ttmlTime(paragraph.getAttribute("begin")) ?: return null
            if (text.isEmpty()) return null
            val end = ttmlTime(paragraph.getAttribute("end"))?.takeIf { it > begin }
            return LyricLine(text, begin, endMs = end)
        }
        val begin = ttmlTime(paragraph.getAttribute("begin")) ?: words.first().startMs
        return LyricLine(
            text = words.joinToString(" ") { it.text },
            startMs = minOf(begin, words.first().startMs),
            endMs = ttmlTime(paragraph.getAttribute("end")),
            words = words
        )
    }

    private fun collectTtml(node: Node, out: MutableList<TtmlPiece>) {
        val children = node.childNodes
        for (i in 0 until children.length) {
            when (val child = children.item(i)) {
                is Element -> {
                    val role = ttmlRole(child)
                    if (role in setOf("x-translation", "x-roman", "x-bg")) continue
                    val begin = ttmlTime(child.getAttribute("begin"))
                    val end = ttmlTime(child.getAttribute("end"))
                    if (begin != null && end != null && !hasTtmlTimedChild(child)) {
                        out += TtmlPiece.Timed(child.textContent.orEmpty(), begin, end)
                    } else {
                        collectTtml(child, out)
                    }
                }
                else -> if (child.nodeType == Node.TEXT_NODE) {
                    val text = child.textContent.orEmpty()
                    if (text.isNotEmpty()) out += TtmlPiece.Text(text)
                }
            }
        }
    }

    private fun hasTtmlTimedChild(element: Element): Boolean {
        val children = element.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i) as? Element ?: continue
            if (child.getAttribute("begin").isNotEmpty() || hasTtmlTimedChild(child)) {
                return true
            }
        }
        return false
    }

    private fun ttmlRole(element: Element): String {
        element.getAttribute("ttm:role").takeIf { it.isNotEmpty() }?.let { return it }
        val attributes = element.attributes ?: return ""
        for (i in 0 until attributes.length) {
            val attribute = attributes.item(i) ?: continue
            if (attribute.nodeName == "ttm:role" || attribute.localName == "role") {
                return attribute.nodeValue.orEmpty()
            }
        }
        return ""
    }

    private fun mergeTtmlWords(pieces: List<TtmlPiece>): List<LyricWord> {
        val words = mutableListOf<LyricWord>()
        val current = StringBuilder()
        var start = 0L
        var end = 0L
        var timed = false
        fun flush() {
            val text = current.toString().trim()
            current.setLength(0)
            if (text.isNotEmpty() && timed) words += LyricWord(text, start, end)
            timed = false
        }
        for (piece in pieces) {
            when (piece) {
                is TtmlPiece.Text -> when {
                    piece.text.isBlank() -> flush()
                    timed -> current.append(piece.text)
                    else -> Unit
                }
                is TtmlPiece.Timed -> {
                    if (piece.text.isBlank()) continue
                    if (piece.text.first().isWhitespace()) flush()
                    if (current.isEmpty()) start = piece.start
                    current.append(piece.text.trim())
                    end = piece.end
                    timed = true
                    if (piece.text.last().isWhitespace()) flush()
                }
            }
        }
        flush()
        return words
    }

    // Reloj TTML: 27.395, 1:05.20, 1:02:03.4, o número con s/ms.
    private fun ttmlTime(value: String?): Long? {
        val raw = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (raw.endsWith("ms")) return raw.dropLast(2).toDoubleOrNull()?.toLong()
        val stripped = raw.removeSuffix("s")
        val parts = stripped.split(':')
        val seconds = when (parts.size) {
            1 -> parts[0].toDoubleOrNull()
            2 -> parts[0].toDoubleOrNull()?.let { m ->
                parts[1].toDoubleOrNull()?.let { m * 60 + it }
            }
            3 -> parts[0].toDoubleOrNull()?.let { h ->
                parts[1].toDoubleOrNull()?.let { m ->
                    parts[2].toDoubleOrNull()?.let { h * 3600 + m * 60 + it }
                }
            }
            else -> null
        } ?: return null
        return (seconds * 1000).toLong()
    }

    private sealed interface TtmlPiece {
        data class Text(val text: String) : TtmlPiece
        data class Timed(val text: String, val start: Long, val end: Long) : TtmlPiece
    }

    // ---- matching de grabación (BitChord LrcRed.best): título base
    // igual, mismas palabras de versión, ≥1 artista compartido. ----
    private fun sameRecording(
        hitTitle: String,
        title: String,
        hitArtist: String,
        artist: String
    ): Boolean {
        if (coreTitle(hitTitle) != coreTitle(title)) return false
        if (versionWordsOf(hitTitle) != versionWordsOf(title)) return false
        val wanted = splitArtists(artist)
        if (wanted.isEmpty()) return true
        return splitArtists(hitArtist).any { it in wanted }
    }

    private fun coreTitle(title: String): String {
        val noBracket = title
            .replace(Regex("""[(\[][^)\]]*[)\]]"""), " ")
            .substringBefore(" - ")
        return normalizeText(noBracket).ifEmpty { normalizeText(title) }
    }

    private fun versionWordsOf(title: String): Set<String> {
        val extras = Regex("""[(\[][^)\]]*[)\]]""")
            .findAll(title).joinToString(" ") { it.value } +
            " " + title.substringAfter(" - ", "")
        return normalizeText(extras).split(' ').filter { it in VERSION_WORDS }.toSet()
    }

    private fun splitArtists(artist: String): Set<String> =
        artist.split(ARTIST_SEPARATORS).map(::normalizeText)
            .filter { it.isNotEmpty() }.toSet()

    private fun normalizeText(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFD)
            .replace(Regex("""\p{Mn}+"""), "")
            .lowercase(Locale.ROOT)
            .map { if (it.isLetterOrDigit()) it else ' ' }
            .joinToString("")
            .replace(Regex("""\s+"""), " ")
            .trim()

    // Limpieza de título ruidoso de YouTube (BitChord LrcLib.clean).
    private fun cleanTrackTitle(title: String): String = title
        .replace(TITLE_NOISE, " ")
        .substringBefore(" | ")
        .replace(Regex("""\s+"""), " ")
        .trim()
        .ifBlank { title }

    // Letra por la pestaña de YouTube Music (BitChord
    // YouTubeMusicLyrics.timedLyrics). Null si la rola no tiene
    // pestaña de letra o el browse no trae timedLyricsData.
    private fun fetchLyricsYtm(videoId: String): List<LyricLine>? {
        val nextRoot = ytmusicNextJson(videoId) ?: return null
        val tabs = nextRoot.optJSONObject("contents")
            ?.optJSONObject("singleColumnMusicWatchNextResultsRenderer")
            ?.optJSONObject("tabbedRenderer")
            ?.optJSONObject("watchNextTabbedResultsRenderer")
            ?.optJSONArray("tabs") ?: return null
        var browseId: String? = null
        var params: String? = null
        // La pestaña de letra tiene título "Letra" (es) o "Lyrics" (en)
        // y trae endpoint (no content). Respaldo (BitChord): el primer
        // browseEndpoint que aparezca.
        var fallback: JSONObject? = null
        for (i in 0 until tabs.length()) {
            val tab = tabs.optJSONObject(i)?.optJSONObject("tabRenderer") ?: continue
            val endpoint = tab.optJSONObject("endpoint")
                ?.optJSONObject("browseEndpoint") ?: continue
            if (fallback == null) fallback = endpoint
            val title = tab.optString("title", "")
            if (title.equals("Lyrics", ignoreCase = true) ||
                title.equals("Letra", ignoreCase = true)
            ) {
                browseId = endpoint.optString("browseId").takeIf { it.isNotBlank() }
                params = endpoint.optString("params").takeIf { it.isNotBlank() }
                break
            }
        }
        if (browseId == null) {
            browseId = fallback?.optString("browseId")?.takeIf { it.isNotBlank() }
                ?: return null
            params = fallback?.optString("params")?.takeIf { it.isNotBlank() }
        }
        val page = ytmusicBrowseMobileJson(browseId, params) ?: return null
        val timed = findJsonArray(page, "timedLyricsData") ?: return null
        val lines = mutableListOf<LyricLine>()
        for (i in 0 until timed.length()) {
            val line = timed.optJSONObject(i) ?: continue
            val text = line.optString("lyricLine", "").trim()
            if (text.isEmpty()) continue
            val cue = line.optJSONObject("cueRange")
            val start = cue?.optString("startTimeMilliseconds")?.toLongOrNull() ?: continue
            val end = cue?.optString("endTimeMilliseconds")?.toLongOrNull()
                ?.takeIf { it > start }
            lines += LyricLine(text, start, endMs = end)
        }
        return lines.sortedBy { it.startMs }.takeIf { it.isNotEmpty() }
    }

    // POST next de YouTube Music (radio RDAMVM + solo audio), como en
    // fetchRecommendations. Es el que trae las pestañas (A
    // continuación / Letra / Comentarios / Relacionado).
    private fun ytmusicNextJson(videoId: String): JSONObject? {
        val url = URL(
            "https://music.youtube.com/youtubei/v1/next" +
                "?key=AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8"
        )
        val body = "{\"context\":{\"client\":{\"clientName\":\"WEB_REMIX\"," +
            "\"clientVersion\":\"1.20240122.01.00\",\"hl\":\"es\",\"gl\":\"MX\"}}," +
            "\"videoId\":\"$videoId\",\"playlistId\":\"RDAMVM$videoId\"," +
            "\"isAudioOnly\":true}"
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 15000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/120.0 Safari/537.36"
            )
            setRequestProperty("Origin", "https://music.youtube.com")
            setRequestProperty("Referer", "https://music.youtube.com/")
        }
        try {
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            val text = connection.inputStream.bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
            return JSONObject(text)
        } finally {
            connection.disconnect()
        }
    }

    // POST browse como el cliente de teléfono (BitChord browseMobile):
    // ANDROID_MUSIC 7.21.50, SIN key en la URL, con los headers
    // X-YouTube-Client-Name 21 / X-YouTube-Client-Version 7.21.50.
    // Solo este cliente devuelve timedLyricsData; el web devuelve la
    // letra sin tiempos.
    private fun ytmusicBrowseMobileJson(browseId: String, params: String?): JSONObject? {
        val url = URL("https://music.youtube.com/youtubei/v1/browse")
        val bodyObj = JSONObject().apply {
            put("context", JSONObject().apply {
                put("client", JSONObject().apply {
                    put("clientName", "ANDROID_MUSIC")
                    put("clientVersion", "7.21.50")
                    put("hl", "es")
                    put("gl", "MX")
                })
            })
            put("browseId", browseId)
            if (!params.isNullOrBlank()) put("params", params)
        }
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 15000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/120.0 Safari/537.36"
            )
            setRequestProperty("Origin", "https://music.youtube.com")
            setRequestProperty("Referer", "https://music.youtube.com/")
            setRequestProperty("X-YouTube-Client-Name", "21")
            setRequestProperty("X-YouTube-Client-Version", "7.21.50")
        }
        try {
            connection.outputStream.use {
                it.write(bodyObj.toString().toByteArray(Charsets.UTF_8))
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            val text = connection.inputStream.bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
            return JSONObject(text)
        } finally {
            connection.disconnect()
        }
    }

    // Primer arreglo con este nombre en cualquier parte del JSON
    // (para timedLyricsData, que vive anidado en el browse).
    private fun findJsonArray(node: Any?, name: String): JSONArray? {
        return when (node) {
            is JSONObject -> {
                node.optJSONArray(name)?.let { return it }
                val keys = node.keys()
                while (keys.hasNext()) {
                    findJsonArray(node.opt(keys.next()), name)?.let { return it }
                }
                null
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    findJsonArray(node.opt(i), name)?.let { return it }
                }
                null
            }
            else -> null
        }
    }

    // Precalienta InnerTubeX al abrir la app (mientras él navega el
    // inicio): la primera extracción descarga la config del player y
    // compila el descifrador; si eso pasara al primer tap, la rola
    // tardaría segundos de más. Best-effort con timeout de 20 s: si
    // falla o no termina, el primer resolve lo hace igual en caliente.
    suspend fun prewarmInnerTubeX() {
        val stack = innerTubeXStack ?: return
        val ok = runCatching {
            withTimeout(20_000L) { stack.extractor.prewarm() }
            true
        }.getOrDefault(false)
        AppLog.logAction(context, "innertubeX: prewarm ${if (ok) "listo" else "no listo"}")
    }

    // Intento 1 (v1.9): InnerTubeX. Solo audio: para video el extractor
    // devuelve video y audio por separado y el reproductor toca una
    // sola URL (el video quedaría sin sonido); el video sigue por la
    // rotación VISIONOS → ANDROID_VR, que devuelve progresivo con
    // audio. SABR (sabrBootstrap != null) tampoco es URL directa:
    // ExoPlayer no lo reproduce con el DataSource normal, así que cae
    // a la escalera. Los fallos permanentes (borrada, edad, explícito
    // no soportado) son NotPlayable; red, timeout o sin stream son
    // NoUrl y cae al siguiente intento.
    private suspend fun resolveViaInnerTubeX(videoId: String): PlayerOutcome {
        val stack = innerTubeXStack
            ?: return PlayerOutcome.NoUrl.also {
                AppLog.logAction(context, "innertubeX: sin stack, cae a la rotación")
            }
        val started = System.currentTimeMillis()
        val stream = try {
            withTimeout(20_000L) {
                stack.extractor.extract(
                    videoId = videoId,
                    hints = ContentHints(wantVideo = false).withStreamCapabilities(
                        allowHls = true,
                        allowSabr = false,
                        allowBoundedRange = true,
                        allowProgressive = false,
                    ),
                    audioQuality = AudioQuality.HIGH,
                )
            }
        } catch (e: TimeoutCancellationException) {
            AppLog.logAction(context, "innertubeX: timeout 20 s")
            return PlayerOutcome.NoUrl
        } catch (e: StreamResolveException) {
            val reason = when (e.reason) {
                StreamResolveException.Reason.UNAVAILABLE -> "video no disponible"
                StreamResolveException.Reason.AGE_RESTRICTED ->
                    "contenido con restricción de edad"
                StreamResolveException.Reason.EXPLICIT_UNSUPPORTED ->
                    "contenido explícito no soportado"
                else -> null
            }
            if (reason != null) {
                AppLog.logAction(context, "innertubeX: no reproducible ($reason)")
                return PlayerOutcome.NotPlayable(reason)
            }
            AppLog.logAction(context, "innertubeX FALLO: ${e.reason} (${e.message}; causa: ${e.cause?.message})")
            return PlayerOutcome.NoUrl
        } catch (e: Exception) {
            AppLog.logAction(context, "innertubeX FALLO: ${e.message} (causa: ${e.cause?.message})")
            return PlayerOutcome.NoUrl
        }
        val elapsed = System.currentTimeMillis() - started
        if (stream == null) {
            AppLog.logAction(context, "innertubeX: sin stream (${elapsed}ms)")
            return PlayerOutcome.NoUrl
        }
        if (stream.sabrBootstrap != null) {
            AppLog.logAction(context, "innertubeX: solo SABR, sin URL directa (${elapsed}ms)")
            return PlayerOutcome.NoUrl
        }
        val url = stream.audioUrl
        if (url.isBlank()) {
            AppLog.logAction(context, "innertubeX: sin URL de audio (${elapsed}ms)")
            return PlayerOutcome.NoUrl
        }
        AppLog.logAction(
            context,
            "innertubeX stream: itag ${stream.itag} en ${elapsed}ms " +
                "(cliente ${stream.clientName})"
        )
        return PlayerOutcome.Url(url)
    }

    // Resolve RÁPIDO con la API interna de YouTube (youtubei player):
    // un solo POST HTTP en Kotlin por cliente, sin Python ni yt-dlp.
    // Verificado: VISIONOS ~0.7 s con 5 audios con URL directa (251,
    // 140, 250, 139, 249); ANDROID_VR 0.39 s con 4 audios (251, 140,
    // 139, 249). Los clientes ANDROID/IOS/WEB_REMIX ya NO dan URL (solo
    // SABR, formatos sin URL), por eso el yt-dlp viejo fallaba y el
    // resolve con Python tarda ~25 s. Si el cliente no da URL, se usa
    // el siguiente de la rotación; solo como último recurso, yt-dlp
    // (plan B). La key es la pública embebida de YouTube (la usan todos
    // los clientes).
    private fun resolveViaPlayerClient(
        videoId: String,
        isVideo: Boolean,
        client: InnerTubeClient
    ): PlayerOutcome {
        val url = URL(
            "https://www.youtube.com/youtubei/v1/player" +
                "?key=AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8"
        )
        val body = "{\"context\":{\"client\":{\"clientName\":\"${client.clientName}\"," +
            "\"clientVersion\":\"${client.clientVersion}\",\"deviceMake\":\"${client.deviceMake}\"," +
            "\"deviceModel\":\"${client.deviceModel}\",\"osName\":\"${client.osName}\"," +
            "\"osVersion\":\"${client.osVersion}\"" +
            (client.androidSdkVersion?.let { ",\"androidSdkVersion\":$it" } ?: "") +
            ",\"hl\":\"es\",\"gl\":\"MX\"}}," +
            "\"videoId\":\"$videoId\",\"contentCheckOk\":true,\"racyCheckOk\":true}"
        val started = System.currentTimeMillis()
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10000
            readTimeout = 10000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("User-Agent", client.userAgent)
            client.xClientName?.let { setRequestProperty("X-YouTube-Client-Name", it) }
            client.xClientVersion?.let { setRequestProperty("X-YouTube-Client-Version", it) }
        }
        try {
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                AppLog.logAction(context, "${client.tag} player FALLO: HTTP ${connection.responseCode}")
                return PlayerOutcome.NoUrl
            }
            val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONObject(text)
            // (a) LOGUEAR el status real: con "no reproducible" a secas
            // no se podía distinguir si la rola está borrada, si pide
            // login o si YouTube solo pidió recargar la página. (b) Solo
            // lo permanente es NotPlayable; LOGIN_REQUIRED o UNPLAYABLE
            // ("recargar la página") devuelven NoUrl para que la rotación
            // pruebe el siguiente cliente en vez de fallar de inmediato.
            val playability = root.optJSONObject("playabilityStatus")
            val statusValue = playability?.optString("status") ?: ""
            if (statusValue != "OK") {
                val reason = playability?.optString("reason") ?: ""
                AppLog.logAction(
                    context,
                    "${client.tag} player: status=$statusValue reason=$reason"
                )
                return if (isPermanentNotPlayable(reason)) {
                    PlayerOutcome.NotPlayable(reason.ifBlank { statusValue })
                } else {
                    PlayerOutcome.NoUrl
                }
            }
            val sd = root.optJSONObject("streamingData") ?: return PlayerOutcome.NoUrl
            val formats = mutableListOf<JSONObject>()
            sd.optJSONArray("adaptiveFormats")?.let { arr ->
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { formats += it }
            }
            sd.optJSONArray("formats")?.let { arr ->
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { formats += it }
            }
            val elapsed = System.currentTimeMillis() - started
            if (!isVideo) {
                val audio = formats.filter {
                    it.optString("mimeType").startsWith("audio/") &&
                        it.optString("url").isNotBlank()
                }
                // Preferir opus 251, luego 250, luego aac 140, o mayor bitrate.
                val preferred = intArrayOf(251, 250, 140, 139, 249)
                val chosen = preferred.toList().firstNotNullOfOrNull { itag ->
                    audio.firstOrNull { it.optInt("itag") == itag }
                } ?: audio.maxByOrNull { it.optInt("bitrate") }
                val chosenUrl = chosen?.optString("url")
                if (!chosenUrl.isNullOrBlank()) {
                    AppLog.logAction(
                        context,
                        "${client.tag} stream: itag ${chosen.optInt("itag")} en ${elapsed}ms"
                    )
                    return PlayerOutcome.Url(chosenUrl)
                }
                AppLog.logAction(context, "${client.tag} stream: sin audio con URL (${elapsed}ms)")
                return PlayerOutcome.NoUrl
            } else {
                // Video: progresivo ≤720p con audio (mimeType con mp4a) y URL.
                val video = formats.filter {
                    val mime = it.optString("mimeType")
                    mime.startsWith("video/") && it.optString("url").isNotBlank() &&
                        it.optInt("width", 0) in 1..720 && mime.contains("mp4a")
                }.maxByOrNull { it.optInt("width") }
                val videoUrl = video?.optString("url")
                if (!videoUrl.isNullOrBlank()) {
                    AppLog.logAction(
                        context,
                        "${client.tag} video: ${video.optInt("width")}p en ${elapsed}ms"
                    )
                    return PlayerOutcome.Url(videoUrl)
                }
                // Sin progresivo: manifest DASH o HLS (ExoPlayer los reproduce).
                val manifest = sd.optString("dashManifestUrl").takeIf { it.isNotBlank() }
                    ?: sd.optString("hlsManifestUrl").takeIf { it.isNotBlank() }
                if (manifest != null) {
                    AppLog.logAction(context, "${client.tag} video: manifest en ${elapsed}ms")
                    return PlayerOutcome.Url(manifest)
                }
                AppLog.logAction(context, "${client.tag} video: sin formato con URL (${elapsed}ms)")
                return PlayerOutcome.NoUrl
            }
        } catch (e: Exception) {
            AppLog.logAction(context, "${client.tag} player FALLO: ${e.message}")
            return PlayerOutcome.NoUrl
        } finally {
            connection.disconnect()
        }
    }

    // Probe: antes de pasarle la URL a ExoPlayer, pedir bytes con LOS
    // headers del cliente que creó la URL (BitChord StreamResolver.probe
    // + PlayerClient.forStreamUrl): googlevideo compara los headers de
    // quien descarga con los de quien creó la URL; si no coinciden,
    // estrangula la descarga hasta hacerla lentísima o la rechaza con
    // 403 (eso es lo que hacía lenta la rola aunque el resolve fuera
    // de 0.5 s). El rango es de hasta 1 MB (no un token de 1 KB): una
    // URL con reservas sirve rangos chicos y niega los grandes, así que
    // un probe chico pasa y la reproducción muere a los ~50 s. Si el
    // archivo es largo, el rango empieza pasado el primer MB, que es
    // donde algunas URLs cortan. Se exigen 2xx + Content-Type de
    // audio/video/manifest + 16 KB reales leídos (una respuesta que se
    // queda en headers es un fallo). Si falla, el resolve cae al
    // siguiente perfil en vez de dejar la rola en "Cargando…" para siempre.
    private fun probeStreamUrl(url: String, isVideo: Boolean): Boolean {
        val started = System.currentTimeMillis()
        // Longitud del archivo, si la URL la trae (parámetro clen).
        val contentLength = Regex("[?&]clen=(\\d+)").find(url)
            ?.groupValues?.getOrNull(1)?.toLongOrNull()
        val rangeStart = if (contentLength != null &&
            contentLength > PROBE_AUTH_BOUNDARY_BYTES + PROBE_READ_BYTES
        ) {
            PROBE_AUTH_BOUNDARY_BYTES
        } else {
            0L
        }
        val rangeEnd = if (contentLength != null) {
            minOf(rangeStart + PROBE_RANGE_BYTES - 1, contentLength - 1)
        } else {
            rangeStart + PROBE_RANGE_BYTES - 1
        }
        val headers = streamClientHeaders(url)
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5000
            readTimeout = 5000
            setRequestProperty("Range", "bytes=$rangeStart-$rangeEnd")
            headers.forEach { (name, value) -> setRequestProperty(name, value) }
        }
        try {
            val code = connection.responseCode
            val contentType = connection.contentType.orEmpty()
            val okType = if (isVideo) {
                contentType.startsWith("video/") ||
                    contentType.contains("dash") ||
                    contentType.contains("mpegurl") ||
                    contentType.contains("mpd") ||
                    contentType.contains("m3u8")
            } else {
                // Audio: se acepta audio/* y también video/* (mp4/webm
                // progresivo). Cuando no hay URL directa de audio, yt-dlp
                // devuelve el mp4 progresivo (video+audio) y ExoPlayer
                // toca su pista de audio; antes el probe lo rechazaba y
                // la rola no sonaba aunque había URL válida. El probe
                // solo descarta respuestas que no son media (HTML/error).
                contentType.startsWith("audio/") ||
                    contentType.startsWith("video/")
            }
            // Cuántos bytes hay que leer de verdad: 16 KB, o el archivo
            // entero si es más chico (un manifest, por ejemplo).
            val needBytes = minOf(
                PROBE_READ_BYTES,
                connection.contentLength.takeIf { it > 0 } ?: PROBE_READ_BYTES
            )
            var readTotal = 0
            val buffer = ByteArray(8192)
            runCatching {
                connection.inputStream.use { input ->
                    while (readTotal < needBytes) {
                        val n = input.read(buffer, 0, minOf(buffer.size, needBytes - readTotal))
                        if (n <= 0) break
                        readTotal += n
                    }
                }
            }
            val ok = code in 200..299 && okType && readTotal >= needBytes
            val elapsed = System.currentTimeMillis() - started
            AppLog.logAction(
                context,
                "probe stream: ${if (ok) "OK" else "RECHAZADO"} " +
                    "($code, $contentType, ${readTotal}B, ${elapsed}ms)"
            )
            return ok
        } catch (e: Exception) {
            AppLog.logAction(context, "probe stream FALLO: ${e.message}")
            return false
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        /** La frontera tras la que algunas URLs niegan los rangos. */
        private const val PROBE_AUTH_BOUNDARY_BYTES = 1024L * 1024
        /** Ventana máxima del probe (y bytes que hay que leer de verdad). */
        private const val PROBE_RANGE_BYTES = 1024L * 1024
        private const val PROBE_READ_BYTES = 16 * 1024

        // Constantes de los proveedores de letras (v1.10.2).
        const val LYRICS_USER_AGENT =
            "PocoyiTUBE (https://github.com/jannyfuentes60-netizen/LiquidDrop)"
        // Proveedores de letras en orden de intento (v1.10.3, punto 5):
        // se enseña esta lista cuando ningún proveedor trae letra.
        val LYRICS_PROVIDERS = listOf(
            "lrc.red", "LRCLIB", "Unison", "YouTube Music", "InnerTubeX"
        )
        val ISRC_REGEX = Regex("""[A-Z]{2}[A-Z0-9]{3}\d{7}""")
        val LRC_STAMP = Regex("""\[(\d{1,2}):(\d{2})[.:](\d{2,3})]""")
        val LRC_WORD_STAMP = Regex("""<(\d{1,3}):(\d{2})[.:](\d{2,3})>""")
        val ARTIST_SEPARATORS = Regex(
            """\s*(?:,|&|;|/|\s+and\s+|\s+x\s+|\s+with\s+|\s+feat\.?\s+|\s+ft\.?\s+)\s*""",
            RegexOption.IGNORE_CASE
        )
        val VERSION_WORDS = setOf(
            "live", "remix", "remixed", "mix", "acoustic", "unplugged",
            "instrumental", "karaoke", "cappella", "acapella", "demo", "edit",
            "version", "cover", "sped", "slowed", "reverb", "nightcore",
            "lofi", "orchestral", "extended"
        )
        val TITLE_NOISE = Regex(
            """\((?:from|feat\.?|official|lyrical|video|audio|remix)[^)]*\)|\[[^]]*]|""" +
                """\b(?:official (?:video|audio|music video)|lyrical|full song|4k video)\b""",
            RegexOption.IGNORE_CASE
        )
    }

    // Resuelve la URL directa de stream de una rola o video, SIN descargar
    // nada. Primero la caché (TTL 10 min); luego la memoria de "no
    // reproducible" (10 min); y si hay que resolver de verdad, COALESCIDO:
    // una sola resolución por videoId aunque varios lo pidan a la vez.
    suspend fun resolveStreamUrl(media: MediaItem, isVideo: Boolean): Result<String> {
        val cacheKey = "${media.id}:${if (isVideo) "v" else "a"}"
        unplayableReason(cacheKey)?.let { reason ->
            AppLog.logAction(context, "stream no reproducible (memoria 10 min): $reason")
            // La razón guardada ya lleva el prefijo ("No reproducible:
            // <motivo>"): no volver a ponerlo o saldría duplicado.
            return Result.failure(IllegalStateException(reason))
        }
        // putIfAbsent: el que pierde la carrera espera al walk del ganador
        // en vez de arrancar el suyo. Lazy para que el Deferred descartado
        // no haya corrido ni una línea.
        val existing = inFlightResolves[cacheKey]
        if (existing != null) return existing.await()
        val created = resolveScope.async(start = CoroutineStart.LAZY) {
            doResolveStreamUrl(media, isVideo)
        }
        val winner = inFlightResolves.putIfAbsent(cacheKey, created) ?: created
        if (winner !== created) {
            created.cancel()
        } else {
            created.invokeOnCompletion { inFlightResolves.remove(cacheKey, created) }
        }
        return winner.await()
    }

    // El resolve de verdad: escalera de 5 intentos (1 InnerTubeX + 2
    // InnerTube + 2 yt-dlp), cada URL con su probe antes de aceptarla.
    // Verificado 2026-12-06 contra youtubei: de los perfiles crudos
    // VISIONOS y ANDROID_VR devuelven URL directa de audio (TVHTML5 y
    // WEB dan UNPLAYABLE sin PoToken; IOS y ANDROID dan OK pero solo
    // SABR, sin URL), así que los intentos 4 y 5 son yt-dlp con sus
    // clientes android y web. Solo si un intento dice "no reproducible"
    // PERMANENTE (age gate, borrada, región) se falla DE INMEDIATO sin
    // quemar yt-dlp; un fallo de cliente (LOGIN_REQUIRED, UNPLAYABLE
    // "recargar la página") cae al siguiente intento.
    private suspend fun doResolveStreamUrl(media: MediaItem, isVideo: Boolean): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cacheKey = "${media.id}:${if (isVideo) "v" else "a"}"
                val now = System.currentTimeMillis()
                val cached = synchronized(streamCache) {
                    streamCache[cacheKey]?.takeIf { now - it.resolvedAtMs < streamCacheTtlMs }?.url
                }
                if (cached != null) return@runCatching cached

                val videoId = media.id.takeIf { it.matches(Regex("[\\w-]{11}")) }
                    ?: extractVideoId(media.webpageUrl)

                // 1) InnerTubeX (v1.9, solo audio): el extractor de
                // BitChord — cliente, cifrado y PO tokens en proceso,
                // sin Python. Si da URL directa pasa por el probe igual
                // que las demás; si falla o no da URL, cae a la
                // rotación de siempre. El video no pasa por aquí (el
                // extractor separa video y audio y el reproductor toca
                // una sola URL: el video quedaría sin sonido).
                if (!isVideo && videoId != null) {
                    val xOutcome = runCatching {
                        resolveViaInnerTubeX(videoId)
                    }.getOrNull()
                    when (xOutcome) {
                        is PlayerOutcome.Url -> {
                            if (probeStreamUrl(xOutcome.url, isVideo)) {
                                synchronized(streamCache) {
                                    streamCache[cacheKey] = CachedStream(xOutcome.url, now)
                                }
                                return@runCatching xOutcome.url
                            }
                            AppLog.logAction(
                                context,
                                "innertubeX URL no pasó el probe, cae a la rotación"
                            )
                        }
                        is PlayerOutcome.NotPlayable -> {
                            error("No reproducible: ${xOutcome.reason}")
                        }
                        else -> {
                            AppLog.logAction(
                                context,
                                "innertubeX: sin URL, cae a la rotación"
                            )
                        }
                    }
                }

                // 2) y 3) InnerTube por HTTP plano (VISIONOS → ANDROID_VR):
                // rápido y sin motor. La URL pasa por el probe (headers
                // del cliente que la creó): si googlevideo no sirve los
                // bytes, se cae al siguiente intento en vez de dejar la
                // rola cargando para siempre.
                if (videoId != null) {
                    for (client in listOf(visionOsClient, androidVrClient)) {
                        val fastOutcome = runCatching {
                            resolveViaPlayerClient(videoId, isVideo, client)
                        }.getOrNull()
                        when (fastOutcome) {
                            is PlayerOutcome.Url -> {
                                if (probeStreamUrl(fastOutcome.url, isVideo)) {
                                    synchronized(streamCache) {
                                        streamCache[cacheKey] = CachedStream(fastOutcome.url, now)
                                    }
                                    return@runCatching fastOutcome.url
                                }
                                AppLog.logAction(
                                    context,
                                    "${client.tag} URL no pasó el probe, cae al siguiente intento"
                                )
                            }
                            is PlayerOutcome.NotPlayable -> {
                                error("No reproducible: ${fastOutcome.reason}")
                            }
                            else -> {
                                // NoUrl: el cliente no dio URL pero la rola
                                // puede existir; cae al siguiente cliente.
                                AppLog.logAction(
                                    context,
                                    "${client.tag} player: sin URL, cae al siguiente cliente"
                                )
                            }
                        }
                    }
                }

                // 4) y 5) Plan B: yt-dlp -g con dos perfiles de cliente
                // (android, luego web). Cada URL pasa por el probe con
                // LOS headers de su cliente: si googlevideo no sirve los
                // bytes con esos headers, el intento cuenta como fallido
                // y se pasa al siguiente perfil (o se devuelve error
                // visible en vez de dejar la rola cargando).
                LiquidDropApp.awaitEngineReady()
                val targetUrl = media.webpageUrl
                val formatSelector = if (isVideo) {
                    "best[height<=720][acodec!=none]/best[acodec!=none]"
                } else {
                    "bestaudio/best"
                }
                var lastError: Throwable? = null
                for ((attempt, playerClient) in listOf("android", "web").withIndex()) {
                    val request = YoutubeDLRequest(targetUrl).apply {
                        addOption("-f", formatSelector)
                        addOption("-g")
                        addOption("--no-playlist")
                        addOption("--no-warnings")
                        addOption("--skip-download")
                        addOption(
                            "--extractor-args",
                            "youtube:player_client=$playerClient"
                        )
                    }
                    AppLog.logAction(
                        context,
                        "yt-dlp stream: ${media.title} (${if (isVideo) "video" else "audio"}) " +
                            "perfil $playerClient (intento ${attempt + 4}/5)"
                    )
                    val outcome = runCatching {
                        val response = YoutubeDL.getInstance().execute(request)
                        response.out.lines().firstOrNull { it.startsWith("http") }
                            ?.trim()?.takeIf { it.isNotEmpty() }
                            ?: error("yt-dlp no devolvió URL de stream")
                    }
                    if (outcome.isSuccess) {
                        val url = outcome.getOrThrow()
                        if (probeStreamUrl(url, isVideo)) {
                            synchronized(streamCache) {
                                streamCache[cacheKey] = CachedStream(url, now)
                            }
                            return@runCatching url
                        }
                        lastError = error("yt-dlp URL no pasó el probe")
                        AppLog.logAction(context, "yt-dlp stream FALLO: URL no pasó el probe")
                    } else {
                        lastError = outcome.exceptionOrNull()
                        AppLog.logAction(context, "yt-dlp stream FALLO: ${lastError?.message}")
                    }
                }
                throw lastError ?: error("No se pudo resolver el stream")
            }.onFailure {
                // Memoria de "no reproducible" SOLO para el fallo
                // permanente (un cliente InnerTube dijo NotPlayable: age gate, borrada,
                // región): un fallo de red o de probe es transitorio y NO
                // se memoriza — si no, un parpadeo de red dejaría la rola
                // bloqueada 10 min aunque ya haya vuelto la conexión.
                if (it.message?.startsWith("No reproducible") == true) {
                    val cacheKey = "${media.id}:${if (isVideo) "v" else "a"}"
                    rememberUnplayable(cacheKey, it.message ?: "sin stream")
                }
            }
        }

    suspend fun executeDownload(
        downloadId: String,
        config: DownloadConfig,
        onProgress: (progress: Float, etaSeconds: Long, statusLine: String) -> Unit
    ): Result<DownloadedFileResult> = withContext(Dispatchers.IO) {
        runCatching {
            LiquidDropApp.awaitEngineReady()
            val stagingDir = File(context.getExternalFilesDir("staging"), downloadId)
            if (stagingDir.exists()) stagingDir.deleteRecursively()
            stagingDir.mkdirs()

            val targetUrl = config.media.webpageUrl
            val request = YoutubeDLRequest(targetUrl).apply {
                addOption("--no-playlist")
                addOption("--no-warnings")
                addOption("--newline")
                // Cliente android (sin bloqueo 403). Sin player_skip: en
                // algunos videos saltarse la página deja sin formatos y la
                // descarga falla con "Requested format is not available".
                addOption(
                    "--extractor-args",
                    "youtube:player_client=android"
                )

                if (config.mode == DownloadMode.VIDEO) {
                    val height = config.selectedQuality.heightLimit
                    val selector = if (height != null) {
                        "bestvideo[height<=$height]+bestaudio/best[height<=$height]/best"
                    } else {
                        "bestvideo+bestaudio/best"
                    }
                    addOption("-f", selector)
                    addOption("--merge-output-format", config.videoFormat.ext)
                    if (config.includeSubtitles) {
                        addOption("--write-subs")
                        addOption("--write-auto-subs")
                        addOption("--sub-langs", "es.*,en.*")
                        if (config.videoFormat.ext in listOf("mp4", "mkv", "webm")) {
                            addOption("--embed-subs")
                        }
                    }
                } else {
                    addOption("-x")
                    addOption("--audio-format", config.audioFormat.ext)
                    val qualityFlag = when (config.selectedQuality.audioBitrate) {
                        "320K" -> "0"
                        "256K" -> "2"
                        "192K" -> "5"
                        "128K" -> "7"
                        else -> "0"
                    }
                    addOption("--audio-quality", qualityFlag)
                }

                if (config.embedMetadata) {
                    addOption("--add-metadata")
                    val ext = if (config.mode == DownloadMode.VIDEO) {
                        config.videoFormat.ext
                    } else {
                        config.audioFormat.ext
                    }
                    if (ext in listOf("mp4", "m4a", "mp3", "opus")) {
                        addOption("--embed-thumbnail")
                    }
                }

                addOption("-o", "${stagingDir.absolutePath}/%(title).80s.%(ext)s")
            }

            AppLog.logAction(
                context,
                "yt-dlp descargar: ${config.media.title} (${config.media.webpageUrl}) modo=${config.mode}"
            )
            YoutubeDL.getInstance().execute(request, downloadId) { progress, etaInSeconds, line ->
                val cleanProgress = progress.coerceIn(0f, 100f)
                onProgress(cleanProgress, etaInSeconds, line ?: "")
            }

            val producedFile = stagingDir.listFiles()
                ?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
                ?.maxByOrNull { it.length() }
                ?: error("yt-dlp finalizó pero no se encontró el archivo resultante.")

            val savedResult = publishToDeviceLibrary(
                sourceFile = producedFile,
                isAudio = config.mode == DownloadMode.AUDIO
            )
            stagingDir.deleteRecursively()
            savedResult
        }.onFailure { AppLog.logAction(context, "yt-dlp descargar FALLO: ${it.message}") }
    }

    fun cancelDownload(downloadId: String) {
        runCatching {
            YoutubeDL.getInstance().destroyProcessById(downloadId)
        }
    }

    private fun parseEntries(dump: YtDlpDumpDto): List<MediaItem> {
        val rawEntries = dump.entries.orEmpty()
        return rawEntries.mapNotNull { entry ->
            val videoId = entry.id ?: return@mapNotNull null
            val title = entry.title?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val webpage = entry.webpageUrl
                ?: entry.url?.takeIf { it.startsWith("http") }
                ?: "https://www.youtube.com/watch?v=$videoId"
            // La mayor por ancho real (v1.10): la lista de yt-dlp no
            // garantiza orden, y lastOrNull a veces dejaba una chica.
            val thumb = entry.thumbnail?.let { upgradeThumbnailUrl(it) }
                ?: entry.thumbnails?.maxByOrNull { it.width ?: 0 }?.url?.let { upgradeThumbnailUrl(it) }
                ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
            MediaItem(
                id = videoId,
                title = title,
                channel = entry.channel ?: entry.uploader ?: "YouTube",
                durationSeconds = entry.duration?.toLong() ?: 0L,
                thumbnailUrl = thumb,
                webpageUrl = webpage,
                viewCount = entry.viewCount,
                hasExactFormatMetadata = false
            )
        }
    }

    private fun mapDumpToMediaItem(dto: YtDlpDumpDto, fallbackUrl: String): MediaItem {
        val videoId = dto.id ?: fallbackUrl.hashCode().toString()
        val formats = dto.formats.orEmpty()

        val bestAudioSize = formats
            .filter { (it.vcodec == "none" || it.vcodec == null) && it.acodec != "none" }
            .maxOfOrNull { it.filesize ?: it.filesizeApprox ?: 0L } ?: 0L

        val videoHeights = listOf(2160, 1440, 1080, 720, 480, 360)
        val parsedVideoQualities = videoHeights.mapNotNull { h ->
            val matching = formats.filter { it.height == h && it.vcodec != "none" }
            if (matching.isEmpty()) return@mapNotNull null
            val maxVideoSize = matching.maxOfOrNull { it.filesize ?: it.filesizeApprox ?: 0L } ?: 0L
            val estTotal = if (maxVideoSize > 0L) maxVideoSize + bestAudioSize else 0L
            val label = when (h) {
                2160 -> "2160p 4K UHD"
                1440 -> "1440p 2K QHD"
                1080 -> "1080p Full HD"
                720 -> "720p HD"
                480 -> "480p SD"
                else -> "${h}p Ligero"
            }
            val badge = when (h) {
                2160 -> "4K"
                1440 -> "2K"
                else -> "${h}p"
            }
            QualityOption(
                id = "v_$h",
                label = label,
                shortBadge = badge,
                heightLimit = h,
                estimatedSizeLabel = formatBytes(estTotal).takeIf { it.isNotBlank() }
            )
        }

        val finalVideoQualities = if (parsedVideoQualities.isNotEmpty()) {
            listOf(
                QualityOption(
                    id = "v_best",
                    label = "Mejor disponible",
                    shortBadge = "MAX",
                    heightLimit = null,
                    estimatedSizeLabel = parsedVideoQualities.firstOrNull()?.estimatedSizeLabel
                )
            ) + parsedVideoQualities
        } else {
            defaultVideoQualities()
        }

        val durationSec = dto.duration?.toLong() ?: 0L
        val audioQualities = defaultAudioQualities().map { opt ->
            val kbps = opt.audioBitrate?.removeSuffix("K")?.toLongOrNull() ?: 192L
            val estBytes = if (durationSec > 0L) (kbps * 1000L / 8L) * durationSec else 0L
            opt.copy(estimatedSizeLabel = formatBytes(estBytes).takeIf { it.isNotBlank() })
        }

        return MediaItem(
            id = videoId,
            title = dto.title ?: "Video de YouTube",
            channel = dto.channel ?: dto.uploader ?: "Canal de YouTube",
            durationSeconds = durationSec,
            thumbnailUrl = upgradeThumbnailUrl(dto.thumbnail ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"),
            webpageUrl = dto.webpageUrl ?: fallbackUrl,
            viewCount = dto.viewCount,
            availableVideoQualities = finalVideoQualities,
            availableAudioQualities = audioQualities,
            hasExactFormatMetadata = true
        )
    }

    private fun publishToDeviceLibrary(
        sourceFile: File,
        isAudio: Boolean
    ): DownloadedFileResult {
        val ext = sourceFile.extension.lowercase()
        val mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: if (isAudio) "audio/*" else "video/*"
        val fileSize = sourceFile.length()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val (collection, relativePath) = if (isAudio) {
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to
                    "${Environment.DIRECTORY_MUSIC}/PocoyiTUBE Music"
            } else {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to
                    "${Environment.DIRECTORY_MOVIES}/PocoyiTUBE Music"
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, sourceFile.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            val targetUri = resolver.insert(collection, values)
                ?: return fallbackSaveToAppDownloads(sourceFile, mimeType)

            resolver.openOutputStream(targetUri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out)
                }
            }

            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(targetUri, values, null, null)

            return DownloadedFileResult(
                uri = targetUri,
                absolutePath = "$relativePath/${sourceFile.name}",
                fileSizeBytes = fileSize,
                fileName = sourceFile.name
            )
        } else {
            return fallbackSaveToAppDownloads(sourceFile, mimeType)
        }
    }

    private fun fallbackSaveToAppDownloads(
        sourceFile: File,
        mimeType: String
    ): DownloadedFileResult {
        val publicDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "PocoyiTUBE Music"
        )
        val destDir = if (publicDir.exists() || publicDir.mkdirs()) {
            publicDir
        } else {
            File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "PocoyiTUBE Music").apply {
                mkdirs()
            }
        }
        val destFile = File(destDir, sourceFile.name)
        sourceFile.copyTo(destFile, overwrite = true)
        MediaScannerConnection.scanFile(
            context,
            arrayOf(destFile.absolutePath),
            arrayOf(mimeType),
            null
        )
        return DownloadedFileResult(
            uri = Uri.fromFile(destFile),
            absolutePath = destFile.absolutePath,
            fileSizeBytes = destFile.length(),
            fileName = destFile.name
        )
    }
}
