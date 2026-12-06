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
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL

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
    data class HomeSection(val title: String, val items: List<MediaItem>)

    // Caché corta de URLs de stream (TTL 10 min, LRU 10): las URLs de
    // googlevideo caducan, pero resolver una tarda varios segundos.
    private data class CachedStream(val url: String, val resolvedAtMs: Long)

    private val streamCache = object : LinkedHashMap<String, CachedStream>(10, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedStream>): Boolean =
            size > 10
    }

    private val streamCacheTtlMs = 10L * 60L * 1000L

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

    // Secciones del inicio, extraídas DE VERDAD de music.youtube.com con
    // la API interna de YouTube Music (youtubei, cliente WEB_REMIX): home
    // (FEmusic_home) + charts (FEmusic_charts). Sin login, sin yt-dlp
    // (que no puede con esa página: el home da "Unsupported URL"). Cada
    // página que falle o cada sección vacía simplemente no se muestra.
    suspend fun fetchHomeSections(): Result<List<HomeSection>> = withContext(Dispatchers.IO) {
        runCatching {
            val sections = mutableListOf<HomeSection>()
            for (browseId in listOf("FEmusic_home", "FEmusic_charts")) {
                runCatching {
                    val root = ytmusicBrowseJson(browseId, null)
                        ?: error("Sin respuesta de YouTube Music ($browseId)")
                    val parsed = parseYtmusicSections(root)
                    AppLog.logAction(
                        context,
                        "ytmusic home: $browseId -> ${parsed.size} secciones, " +
                            "${parsed.sumOf { it.items.size }} items"
                    )
                    sections += parsed
                }.onFailure {
                    AppLog.logAction(context, "ytmusic home FALLO ($browseId): ${it.message}")
                }
            }
            sections
        }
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
            for (j in 0 until itemsArray.length()) {
                parseYtmusicItem(itemsArray.optJSONObject(j) ?: continue)?.let { items += it }
            }
            if (items.isNotEmpty()) out += HomeSection(title, items)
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
        return bestUrl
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

    // Resuelve la URL directa de stream de una rola o video, SIN descargar
    // nada: yt-dlp solo saca la metadata y la URL (-g). Audio: mejor
    // audio-only; video: mejor mp4 progresivo ≤720p con audio (un solo
    // archivo, para que ExoPlayer lo reproduzca directo).
    // Intento 1 con el cliente android (el mismo de las descargas, que jala
    // en el teléfono); intento 2 con los clientes por defecto de yt-dlp
    // (en algunas sesiones YouTube le da al cliente android solo formatos
    // SABR sin URL de audio).
    suspend fun resolveStreamUrl(media: MediaItem, isVideo: Boolean): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                LiquidDropApp.awaitEngineReady()
                val cacheKey = "${media.id}:${if (isVideo) "v" else "a"}"
                val now = System.currentTimeMillis()
                val cached = synchronized(streamCache) {
                    streamCache[cacheKey]?.takeIf { now - it.resolvedAtMs < streamCacheTtlMs }?.url
                }
                if (cached != null) return@runCatching cached

                val targetUrl = media.webpageUrl
                val formatSelector = if (isVideo) {
                    "best[height<=720][acodec!=none]/best[acodec!=none]"
                } else {
                    "bestaudio/best"
                }
                var lastError: Throwable? = null
                for (useAndroidClient in listOf(true, false)) {
                    val request = YoutubeDLRequest(targetUrl).apply {
                        addOption("-f", formatSelector)
                        addOption("-g")
                        addOption("--no-playlist")
                        addOption("--no-warnings")
                        addOption("--skip-download")
                        if (useAndroidClient) {
                            addOption("--extractor-args", "youtube:player_client=android")
                        }
                    }
                    AppLog.logAction(
                        context,
                        "yt-dlp stream: ${media.title} (${if (isVideo) "video" else "audio"}) " +
                            "cliente=${if (useAndroidClient) "android" else "defecto"}"
                    )
                    val outcome = runCatching {
                        val response = YoutubeDL.getInstance().execute(request)
                        response.out.lines().firstOrNull { it.startsWith("http") }
                            ?.trim()?.takeIf { it.isNotEmpty() }
                            ?: error("yt-dlp no devolvió URL de stream")
                    }
                    if (outcome.isSuccess) {
                        val url = outcome.getOrThrow()
                        synchronized(streamCache) {
                            streamCache[cacheKey] = CachedStream(url, now)
                        }
                        return@runCatching url
                    }
                    lastError = outcome.exceptionOrNull()
                    AppLog.logAction(context, "yt-dlp stream FALLO: ${lastError?.message}")
                }
                throw lastError ?: error("No se pudo resolver el stream")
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
            val thumb = entry.thumbnail
                ?: entry.thumbnails?.lastOrNull()?.url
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
            thumbnailUrl = dto.thumbnail ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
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
                    "${Environment.DIRECTORY_MUSIC}/LiquidDrop"
            } else {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to
                    "${Environment.DIRECTORY_MOVIES}/LiquidDrop"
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
            "LiquidDrop"
        )
        val destDir = if (publicDir.exists() || publicDir.mkdirs()) {
            publicDir
        } else {
            File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "LiquidDrop").apply {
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
