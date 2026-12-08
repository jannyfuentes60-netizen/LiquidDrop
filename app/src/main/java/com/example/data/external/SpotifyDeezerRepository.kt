package com.example.data.external

import android.content.Context
import android.util.Base64
import com.example.data.local.UserPreferencesRepository
import com.example.data.ytdlp.YoutubeDlRepository
import com.example.model.MediaItem
import com.example.util.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

// Fuentes externas de descarga (v1.12.0): Spotify y Deezer como
// CATÁLOGO (búsqueda y resolución de links) vía sus APIs públicas.
// El AUDIO siempre se empareja con YouTube Music y se descarga con
// el yt-dlp existente (modelo spotDL). Ni Mornye ni SpotiFLAC se
// integran: Mornye no corre en Android (pydantic sin wheel,
// proveedores JS con Node) y la cadena de SpotiFLAC está rota
// (deezmate aparcado, song.link deprecado, mirrors inalcanzables).
// Ver hidden_files/v1.12.0-mornye-spotiflac-chaquopy-investigacion.md
// y v1.12.0-verificacion-mornye-spotiflac.md.
// Estilo de red del repo: HttpURLConnection + org.json, timeouts
// 15 s, sin librerías nuevas.

enum class SearchSource { YOUTUBE, SPOTIFY, DEEZER }

data class ExternalTrack(
    val id: String,
    val title: String,
    val artists: List<String>,
    val album: String,
    val coverUrl: String,
    val durationSeconds: Long,
    val isrc: String?,
    val source: SearchSource,
    val sourceUrl: String
)

sealed interface ExternalSearchUiState {
    data object Idle : ExternalSearchUiState
    data object Loading : ExternalSearchUiState
    data class Ready(
        val tracks: List<ExternalTrack>,
        val source: SearchSource,
        val title: String? = null
    ) : ExternalSearchUiState

    data class Error(val message: String) : ExternalSearchUiState
    data object NeedsSpotifyCredentials : ExternalSearchUiState
}

// Enlace externo parseado: fuente + tipo (track/album/playlist/artist)
// + id. Lo usa el ViewModel para decidir si una query es un link.
data class ParsedExternalLink(val source: SearchSource, val type: String, val id: String)

// Resultado de resolver un enlace: sus rolas + título de la
// colección (álbum/playlist/artista) o null si es una rola suelta.
data class ResolvedExternal(
    val tracks: List<ExternalTrack>,
    val source: SearchSource,
    val title: String?
)

class SpotifyDeezerRepository(
    private val context: Context,
    private val preferencesRepository: UserPreferencesRepository,
    private val youtubeDlRepository: YoutubeDlRepository
) {

    private val spotify = SpotifyApi()
    private val deezer = DeezerApi()

    suspend fun search(source: SearchSource, query: String): Result<List<ExternalTrack>> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(query.isNotBlank()) { "La búsqueda está vacía" }
                when (source) {
                    SearchSource.SPOTIFY -> spotify.searchTracks(query)
                    SearchSource.DEEZER -> deezer.searchTracks(query)
                    SearchSource.YOUTUBE ->
                        error("Usa la búsqueda de YouTube para esa fuente")
                }
            }.onFailure {
                AppLog.logAction(context, "externo buscar FALLO ($source): ${it.message}")
            }
        }

    suspend fun resolveLink(url: String): Result<ResolvedExternal> =
        withContext(Dispatchers.IO) {
            runCatching {
                val parsed = parseExternalLink(url)
                    ?: error("Ese enlace no es de Spotify ni de Deezer")
                when (parsed.source) {
                    SearchSource.SPOTIFY -> spotify.resolve(parsed.type, parsed.id)
                    SearchSource.DEEZER -> deezer.resolve(parsed.type, parsed.id)
                    SearchSource.YOUTUBE ->
                        error("Ese enlace no es de Spotify ni de Deezer")
                }
            }.onFailure {
                AppLog.logAction(context, "externo enlace FALLO: ${it.message}")
            }
        }

    // Pide un token nuevo (para "Probar" en Ajustes): "OK" si
    // Spotify lo acepta, el error si no.
    suspend fun testSpotifyCredentials(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            spotify.accessToken(forceRefresh = true)
            "OK"
        }.onFailure {
            AppLog.logAction(context, "spotify probar FALLO: ${it.message}")
        }
    }

    // Empareja una rola externa con YouTube Music: busca
    // "{primer artista} - {título}" en YTM y puntúa candidatos por
    // duración (≤5 s ideal, ≤15 s aceptable, >30 s se descarta) y por
    // palabras del título + artista. Null = no hay audio equivalente.
    suspend fun matchToYtm(track: ExternalTrack): MediaItem? = withContext(Dispatchers.IO) {
        runCatching {
            val artist = track.artists.firstOrNull().orEmpty()
            val query = if (artist.isNotBlank()) "$artist - ${track.title}" else track.title
            val found = youtubeDlRepository.searchYtmusic(query, limit = 8).getOrNull()
                ?: return@runCatching null
            val candidates = found.songs + found.videos
            if (candidates.isEmpty()) return@runCatching null
            val best = candidates.maxByOrNull { matchScore(track, it) }
                ?: return@runCatching null
            val bestScore = matchScore(track, best)
            val durationDiff =
                if (track.durationSeconds > 0 && best.durationSeconds > 0) {
                    abs(track.durationSeconds - best.durationSeconds)
                } else {
                    null
                }
            val accepted = if (durationDiff != null) {
                durationDiff <= 30 && bestScore >= 60
            } else {
                bestScore >= 40
            }
            if (!accepted) {
                AppLog.logAction(
                    context,
                    "externo emparejar: sin candidato para ${track.title} " +
                        "(mejor $bestScore, dif ${durationDiff ?: "?"})"
                )
                return@runCatching null
            }
            best
        }.onFailure {
            AppLog.logAction(context, "externo emparejar FALLO: ${it.message}")
        }.getOrNull()
    }

    // Duración: ≤5 s = 50, ≤15 s = 30, ≤30 s = 10. Título: 10 por
    // palabra (≥3 letras) que aparece en el candidato, máx. 40.
    // Artista: 10 si alguna palabra del primer artista aparece en
    // el canal del candidato.
    private fun matchScore(track: ExternalTrack, candidate: MediaItem): Int {
        var score = 0
        if (track.durationSeconds > 0 && candidate.durationSeconds > 0) {
            val diff = abs(track.durationSeconds - candidate.durationSeconds)
            score += when {
                diff <= 5 -> 50
                diff <= 15 -> 30
                diff <= 30 -> 10
                else -> 0
            }
        }
        val titleWords = normalizeForMatch(track.title).split(" ")
            .filter { it.length > 2 }.toSet()
        val candidateWords = normalizeForMatch(candidate.title).split(" ")
            .filter { it.isNotEmpty() }.toSet()
        score += minOf(titleWords.count { it in candidateWords } * 10, 40)
        val firstArtist = track.artists.firstOrNull()
            ?.let { normalizeForMatch(it) }.orEmpty()
        if (firstArtist.isNotBlank()) {
            val channelWords = normalizeForMatch(candidate.channel).split(" ")
                .filter { it.isNotEmpty() }.toSet()
            if (firstArtist.split(" ").any { it.length > 2 && it in channelWords }) {
                score += 10
            }
        }
        return score
    }

    // Plegado para comparar títulos/artistas: minúsculas, sin
    // acentos, solo letras/números/espacios (mismo criterio que
    // normalizedArtistName en YoutubeDlRepository).
    private fun normalizeForMatch(raw: String): String =
        Normalizer.normalize(raw, Normalizer.Form.NFD)
            .replace(Regex("""\p{InCombiningDiacriticalMarks}+"""), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("""[^\p{L}\p{N} ]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

    // open.spotify.com/{track,album,playlist,artist}/{id} y
    // deezer.com/{track,album,playlist,artist}/{id} (también
    // www.deezer.com). Se quitan query params y se busca el
    // segmento de tipo en cualquier posición, así aguantan prefijos
    // de locale (intl-es, us) y /embed/.
    fun parseExternalLink(rawUrl: String): ParsedExternalLink? {
        val text = rawUrl.trim()
        if (text.isEmpty()) return null
        val withoutQuery = text.substringBefore('?').substringBefore('#')
        val url = runCatching { URL(withoutQuery) }.getOrNull() ?: return null
        val host = url.host.lowercase(Locale.ROOT)
        val source = when {
            host == "open.spotify.com" || host.endsWith(".spotify.com") ->
                SearchSource.SPOTIFY
            host == "deezer.com" || host.endsWith(".deezer.com") ->
                SearchSource.DEEZER
            else -> return null
        }
        val segments = url.path.split('/').map { it.trim() }.filter { it.isNotEmpty() }
        for (i in segments.indices) {
            val type = segments[i]
            if (type in setOf("track", "album", "playlist", "artist")) {
                val id = segments.getOrNull(i + 1)?.takeIf { it.isNotBlank() } ?: return null
                return ParsedExternalLink(source, type, id)
            }
        }
        return null
    }

    // --- Spotify (API oficial, client-credentials) ---

    private inner class SpotifyApi {
        @Volatile
        private var cachedToken: String? = null

        @Volatile
        private var tokenExpiresAtMs: Long = 0L

        // Flujo client-credentials verificado contra
        // developer.spotify.com/documentation/web-api/tutorials/
        // client-credentials-flow: POST
        // https://accounts.spotify.com/api/token, header Authorization
        // Basic Base64(client_id:client_secret), Content-Type
        // application/x-www-form-urlencoded, body
        // grant_type=client_credentials. Respuesta: access_token,
        // token_type Bearer, expires_in (3600). Se cachea hasta
        // expires_in - 60 s. Credenciales SOLO de DataStore, nunca
        // hardcodeadas.
        suspend fun accessToken(forceRefresh: Boolean = false): String {
            val now = System.currentTimeMillis()
            val cached = cachedToken
            if (!forceRefresh && cached != null && now < tokenExpiresAtMs) return cached
            val prefs = preferencesRepository.preferencesFlow.first()
            val clientId = prefs.spotifyClientId.trim()
            val clientSecret = prefs.spotifyClientSecret.trim()
            if (clientId.isEmpty() || clientSecret.isEmpty()) {
                error(
                    "Faltan las credenciales de Spotify: pon tu Client ID y " +
                        "Client Secret en Ajustes."
                )
            }
            val connection =
                (URL("https://accounts.spotify.com/api/token").openConnection()
                    as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 15000
                    doOutput = true
                    setRequestProperty(
                        "Content-Type",
                        "application/x-www-form-urlencoded"
                    )
                    val basic = Base64.encodeToString(
                        "$clientId:$clientSecret".toByteArray(Charsets.UTF_8),
                        Base64.NO_WRAP
                    )
                    setRequestProperty("Authorization", "Basic $basic")
                }
            try {
                connection.outputStream.use {
                    it.write("grant_type=client_credentials".toByteArray(Charsets.UTF_8))
                }
                val code = connection.responseCode
                val text = (if (code == HttpURLConnection.HTTP_OK) {
                    connection.inputStream
                } else {
                    connection.errorStream
                })?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (code != HttpURLConnection.HTTP_OK) {
                    val detail = runCatching {
                        JSONObject(text).optString("error_description")
                    }.getOrNull().orEmpty()
                    error(
                        "Spotify rechazó las credenciales (HTTP $code)" +
                            if (detail.isNotBlank()) ": $detail" else ""
                    )
                }
                val json = JSONObject(text)
                val token = json.optString("access_token").takeIf { it.isNotBlank() }
                    ?: error("Spotify no devolvió token")
                val expiresIn = json.optLong("expires_in", 3600L)
                cachedToken = token
                tokenExpiresAtMs =
                    now + (expiresIn - 60).coerceAtLeast(60L) * 1000L
                return token
            } finally {
                connection.disconnect()
            }
        }

        // GET a api.spotify.com con Bearer. Un 401 se reintenta una
        // vez con token nuevo (pudo caducar entre el chequeo y la
        // llamada).
        private suspend fun spotifyGet(url: String): JSONObject {
            var attempt = 0
            while (true) {
                attempt++
                val token = if (attempt == 1) accessToken() else accessToken(true)
                val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15000
                    readTimeout = 15000
                    setRequestProperty("Authorization", "Bearer $token")
                    setRequestProperty("Accept", "application/json")
                }
                try {
                    val code = connection.responseCode
                    if (code == HttpURLConnection.HTTP_UNAUTHORIZED && attempt == 1) {
                        cachedToken = null
                        continue
                    }
                    val text = (if (code == HttpURLConnection.HTTP_OK) {
                        connection.inputStream
                    } else {
                        connection.errorStream
                    })?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    if (code != HttpURLConnection.HTTP_OK) {
                        val detail = runCatching {
                            JSONObject(text).optJSONObject("error")
                                ?.optString("message")
                        }.getOrNull().orEmpty()
                        error(
                            "Spotify HTTP $code" +
                                if (detail.isNotBlank()) ": $detail" else ""
                        )
                    }
                    return JSONObject(text)
                } finally {
                    connection.disconnect()
                }
            }
        }

        suspend fun searchTracks(query: String): List<ExternalTrack> {
            val url = "https://api.spotify.com/v1/search" +
                "?q=${URLEncoder.encode(query, "UTF-8")}" +
                "&type=track&market=MX&limit=20"
            val root = spotifyGet(url)
            val items = root.optJSONObject("tracks")?.optJSONArray("items")
                ?: return emptyList()
            return (0 until items.length()).mapNotNull { i ->
                items.optJSONObject(i)?.let { parseSpotifyTrack(it) }
            }
        }

        suspend fun resolve(type: String, id: String): ResolvedExternal {
            return when (type) {
                "track" -> {
                    val track = parseSpotifyTrack(
                        spotifyGet("https://api.spotify.com/v1/tracks/$id?market=MX")
                    ) ?: error("Spotify no devolvió esa rola")
                    ResolvedExternal(listOf(track), SearchSource.SPOTIFY, null)
                }
                "album" -> {
                    val album = spotifyGet(
                        "https://api.spotify.com/v1/albums/$id?market=MX"
                    )
                    val name = album.optString("name")
                    val cover = album.optJSONArray("images")
                        ?.optJSONObject(0)?.optString("url").orEmpty()
                    val tracks = mutableListOf<ExternalTrack>()
                    var next: String? =
                        "https://api.spotify.com/v1/albums/$id/tracks?market=MX&limit=50"
                    while (next != null && tracks.size < 200) {
                        val page = spotifyGet(next)
                        val items = page.optJSONArray("items") ?: break
                        for (i in 0 until items.length()) {
                            items.optJSONObject(i)
                                ?.let { parseSpotifyTrack(it, name, cover) }
                                ?.let { tracks += it }
                        }
                        next = page.optString("next").takeIf { it.isNotBlank() }
                    }
                    ResolvedExternal(tracks, SearchSource.SPOTIFY, name.ifBlank { null })
                }
                "playlist" -> {
                    val playlist = spotifyGet(
                        "https://api.spotify.com/v1/playlists/$id?market=MX"
                    )
                    val name = playlist.optString("name")
                    val tracks = mutableListOf<ExternalTrack>()
                    var next: String? =
                        "https://api.spotify.com/v1/playlists/$id/tracks?market=MX&limit=50"
                    while (next != null && tracks.size < 200) {
                        val page = spotifyGet(next)
                        val items = page.optJSONArray("items") ?: break
                        for (i in 0 until items.length()) {
                            items.optJSONObject(i)?.optJSONObject("track")
                                ?.let { parseSpotifyTrack(it) }
                                ?.let { tracks += it }
                        }
                        next = page.optString("next").takeIf { it.isNotBlank() }
                    }
                    ResolvedExternal(tracks, SearchSource.SPOTIFY, name.ifBlank { null })
                }
                "artist" -> {
                    val artist = spotifyGet("https://api.spotify.com/v1/artists/$id")
                    val name = artist.optString("name")
                    val top = spotifyGet(
                        "https://api.spotify.com/v1/artists/$id/top-tracks?market=MX"
                    )
                    val items = top.optJSONArray("tracks") ?: JSONArray()
                    val tracks = (0 until items.length()).mapNotNull { i ->
                        items.optJSONObject(i)?.let { parseSpotifyTrack(it) }
                    }
                    ResolvedExternal(tracks, SearchSource.SPOTIFY, name.ifBlank { null })
                }
                else -> error("Tipo de enlace no soportado: $type")
            }
        }

        // Objeto track completo de Spotify (búsqueda, /tracks, top
        // de artista, tracks de playlist). Las rolas de álbum son
        // simplificadas (sin album ni external_ids): ahí valen los
        // fallbacks del álbum padre. images[0] es la más grande.
        private fun parseSpotifyTrack(
            json: JSONObject,
            albumFallback: String? = null,
            coverFallback: String? = null
        ): ExternalTrack? {
            val id = json.optString("id").takeIf { it.isNotBlank() } ?: return null
            val title = json.optString("name").takeIf { it.isNotBlank() } ?: return null
            val artists = json.optJSONArray("artists")?.let { arr ->
                (0 until arr.length()).mapNotNull { i ->
                    arr.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }
                }
            }.orEmpty()
            val albumObj = json.optJSONObject("album")
            val album = albumObj?.optString("name")?.takeIf { it.isNotBlank() }
                ?: albumFallback.orEmpty()
            val cover = albumObj?.optJSONArray("images")?.optJSONObject(0)
                ?.optString("url").orEmpty().ifBlank { coverFallback.orEmpty() }
            val duration = json.optLong("duration_ms", 0L) / 1000L
            val isrc = json.optJSONObject("external_ids")?.optString("isrc")
                ?.takeIf { it.isNotBlank() }
            val url = json.optJSONObject("external_urls")?.optString("spotify")
                .orEmpty().ifBlank { "https://open.spotify.com/track/$id" }
            return ExternalTrack(
                id = id,
                title = title,
                artists = artists,
                album = album,
                coverUrl = cover,
                durationSeconds = duration,
                isrc = isrc,
                source = SearchSource.SPOTIFY,
                sourceUrl = url
            )
        }
    }

    // --- Deezer (API pública, sin auth; verificada viva) ---

    private inner class DeezerApi {

        private fun deezerGet(url: String): JSONObject {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15000
                readTimeout = 15000
                setRequestProperty("Accept", "application/json")
            }
            try {
                val code = connection.responseCode
                val text = (if (code == HttpURLConnection.HTTP_OK) {
                    connection.inputStream
                } else {
                    connection.errorStream
                })?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (code != HttpURLConnection.HTTP_OK) {
                    val detail = runCatching {
                        JSONObject(text).optJSONObject("error")?.optString("message")
                    }.getOrNull().orEmpty()
                    error(
                        "Deezer HTTP $code" +
                            if (detail.isNotBlank()) ": $detail" else ""
                    )
                }
                return JSONObject(text)
            } finally {
                connection.disconnect()
            }
        }

        fun searchTracks(query: String): List<ExternalTrack> {
            val url = "https://api.deezer.com/search" +
                "?q=${URLEncoder.encode(query, "UTF-8")}&limit=20"
            val root = deezerGet(url)
            val data = root.optJSONArray("data") ?: return emptyList()
            return (0 until data.length()).mapNotNull { i ->
                data.optJSONObject(i)?.let { parseDeezerTrack(it) }
            }
        }

        fun resolve(type: String, id: String): ResolvedExternal {
            return when (type) {
                "track" -> {
                    val track = parseDeezerTrack(deezerGet("https://api.deezer.com/track/$id"))
                        ?: error("Deezer no devolvió esa rola")
                    ResolvedExternal(listOf(track), SearchSource.DEEZER, null)
                }
                "album" -> {
                    val album = deezerGet("https://api.deezer.com/album/$id")
                    val title = album.optString("title")
                    val cover = album.optString("cover_xl")
                    val tracks = mutableListOf<ExternalTrack>()
                    var next: String? =
                        "https://api.deezer.com/album/$id/tracks?limit=50"
                    while (next != null && tracks.size < 200) {
                        val page = deezerGet(next)
                        val data = page.optJSONArray("data") ?: break
                        for (i in 0 until data.length()) {
                            data.optJSONObject(i)
                                ?.let { parseDeezerTrack(it, title, cover) }
                                ?.let { tracks += it }
                        }
                        next = page.optString("next").takeIf { it.isNotBlank() }
                    }
                    ResolvedExternal(tracks, SearchSource.DEEZER, title.ifBlank { null })
                }
                "playlist" -> {
                    val playlist = deezerGet("https://api.deezer.com/playlist/$id")
                    val title = playlist.optString("title")
                    val cover = playlist.optString("picture_xl")
                    val tracks = mutableListOf<ExternalTrack>()
                    var next: String? =
                        "https://api.deezer.com/playlist/$id/tracks?limit=50"
                    while (next != null && tracks.size < 200) {
                        val page = deezerGet(next)
                        val data = page.optJSONArray("data") ?: break
                        for (i in 0 until data.length()) {
                            data.optJSONObject(i)
                                ?.let { parseDeezerTrack(it, coverFallback = cover) }
                                ?.let { tracks += it }
                        }
                        next = page.optString("next").takeIf { it.isNotBlank() }
                    }
                    ResolvedExternal(tracks, SearchSource.DEEZER, title.ifBlank { null })
                }
                "artist" -> {
                    val artist = deezerGet("https://api.deezer.com/artist/$id")
                    val name = artist.optString("name")
                    val top = deezerGet("https://api.deezer.com/artist/$id/top?limit=50")
                    val data = top.optJSONArray("data") ?: JSONArray()
                    val tracks = (0 until data.length()).mapNotNull { i ->
                        data.optJSONObject(i)?.let { parseDeezerTrack(it) }
                    }
                    ResolvedExternal(tracks, SearchSource.DEEZER, name.ifBlank { null })
                }
                else -> error("Tipo de enlace no soportado: $type")
            }
        }

        // Objeto track de Deezer (búsqueda, /track, /top, tracks de
        // álbum/playlist): title, artist.name, album.title,
        // album.cover_xl, duration (s), isrc, link. Las rolas de
        // álbum/playlist a veces vienen sin album: valen los
        // fallbacks del padre.
        private fun parseDeezerTrack(
            json: JSONObject,
            albumFallback: String? = null,
            coverFallback: String? = null
        ): ExternalTrack? {
            val id = json.optString("id").takeIf { it.isNotBlank() } ?: return null
            val title = json.optString("title").takeIf { it.isNotBlank() } ?: return null
            val artistName = json.optJSONObject("artist")?.optString("name").orEmpty()
            val artists = if (artistName.isNotBlank()) listOf(artistName) else emptyList()
            val albumObj = json.optJSONObject("album")
            val album = albumObj?.optString("title")?.takeIf { it.isNotBlank() }
                ?: albumFallback.orEmpty()
            val cover = albumObj?.optString("cover_xl")?.takeIf { it.isNotBlank() }
                ?: albumObj?.optString("cover_big")?.takeIf { it.isNotBlank() }
                ?: coverFallback.orEmpty()
            val duration = json.optLong("duration", 0L)
            val isrc = json.optString("isrc").takeIf { it.isNotBlank() }
            val url = json.optString("link").takeIf { it.isNotBlank() }
                ?: "https://www.deezer.com/track/$id"
            return ExternalTrack(
                id = id,
                title = title,
                artists = artists,
                album = album,
                coverUrl = cover,
                durationSeconds = duration,
                isrc = isrc,
                source = SearchSource.DEEZER,
                sourceUrl = url
            )
        }
    }
}
