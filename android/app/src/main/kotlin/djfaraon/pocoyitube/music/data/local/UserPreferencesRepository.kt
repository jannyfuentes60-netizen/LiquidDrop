package djfaraon.pocoyitube.music.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import djfaraon.pocoyitube.music.model.AudioFormatOption
import djfaraon.pocoyitube.music.model.DownloadMode
import djfaraon.pocoyitube.music.model.VideoFormatOption
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "liquiddrop_prefs")

data class UserDownloadPreferences(
    val defaultMode: DownloadMode = DownloadMode.VIDEO,
    val defaultVideoFormat: VideoFormatOption = VideoFormatOption.MP4,
    val defaultAudioFormat: AudioFormatOption = AudioFormatOption.MP3,
    val defaultVideoHeight: Int = 1080,
    val defaultAudioBitrate: String = "320K",
    val embedMetadata: Boolean = true,
    val includeSubtitles: Boolean = false,
    // Vidrio líquido en barra, pastilla, mini reproductor y reproductor
    // (v1.8): apagado deja las superficies en sólido, más rápido en
    // teléfonos lentos. El esmerilado al desplazar es automático aparte.
    val glassEnabled: Boolean = true,
    // Inicio estilo Mornye (v1.12.0): secciones visibles en orden
    // (ids separados por coma; vacío = orden de fábrica).
    val homeLayout: List<String> = emptyList(),
    // Historial real de reproducidas (v1.12.0, Recently Played de
    // Mornye): máx. 10, la más reciente primero. Cada entrada es
    // id, título, canal, portada, url y duración separados por \t.
    val recentlyPlayedRaw: String = "",
    // Carpeta SAF elegida por el usuario (5.4): árbol content:// con
    // permiso persistente + nombre visible. Vacío = predeterminada
    // (Music/PocoyiTUBE Music y Movies/PocoyiTUBE Music).
    val downloadFolderUri: String = "",
    val downloadFolderName: String = ""
)

class UserPreferencesRepository(private val context: Context) {
    private object Keys {
        val DEFAULT_MODE = stringPreferencesKey("default_mode")
        val DEFAULT_VIDEO_FORMAT = stringPreferencesKey("default_video_format")
        val DEFAULT_AUDIO_FORMAT = stringPreferencesKey("default_audio_format")
        val DEFAULT_VIDEO_HEIGHT = intPreferencesKey("default_video_height")
        val DEFAULT_AUDIO_BITRATE = stringPreferencesKey("default_audio_bitrate")
        val EMBED_METADATA = booleanPreferencesKey("embed_metadata")
        val INCLUDE_SUBTITLES = booleanPreferencesKey("include_subtitles")
        val GLASS_ENABLED = booleanPreferencesKey("glass_enabled")
        val HOME_LAYOUT = stringPreferencesKey("home_layout_v1")
        val RECENTLY_PLAYED = stringPreferencesKey("recently_played_v1")
        val DOWNLOAD_FOLDER_URI = stringPreferencesKey("download_folder_uri_v1")
        val DOWNLOAD_FOLDER_NAME = stringPreferencesKey("download_folder_name_v1")
        // 5.5: favoritos, lista de deseos y listas propias (JSON
        // que arma Dart; el host solo lo guarda en DataStore).
        val USER_LIBRARY = stringPreferencesKey("user_library_v1")
        // Importar las descargas de la versión Kotlin (fase 4): una
        // sola vez, al abrir la app por primera vez con la 4.0.
        val KOTLIN_IMPORT_DONE = booleanPreferencesKey("kotlin_import_done")
        // Rellenar las portadas de las descargas ya importadas (4.1):
        // la 4.0 las dejó con `thumbnailUrl` vacío. 4.2: además se
        // re-extraen las de 512 px a 1024 (ver
        // `backfillMissingThumbnails`): por eso la clave sube a v2 y
        // el relleno corre una sola vez más. Una sola vez.
        val THUMBNAILS_BACKFILLED =
            booleanPreferencesKey("thumbnails_backfilled_v2")
    }

    val preferencesFlow: Flow<UserDownloadPreferences> = context.dataStore.data.map { prefs ->
        UserDownloadPreferences(
            defaultMode = runCatching {
                DownloadMode.valueOf(prefs[Keys.DEFAULT_MODE] ?: DownloadMode.VIDEO.name)
            }.getOrDefault(DownloadMode.VIDEO),
            defaultVideoFormat = runCatching {
                VideoFormatOption.valueOf(prefs[Keys.DEFAULT_VIDEO_FORMAT] ?: VideoFormatOption.MP4.name)
            }.getOrDefault(VideoFormatOption.MP4),
            defaultAudioFormat = runCatching {
                AudioFormatOption.valueOf(prefs[Keys.DEFAULT_AUDIO_FORMAT] ?: AudioFormatOption.MP3.name)
            }.getOrDefault(AudioFormatOption.MP3),
            defaultVideoHeight = prefs[Keys.DEFAULT_VIDEO_HEIGHT] ?: 1080,
            defaultAudioBitrate = prefs[Keys.DEFAULT_AUDIO_BITRATE] ?: "320K",
            embedMetadata = prefs[Keys.EMBED_METADATA] ?: true,
            includeSubtitles = prefs[Keys.INCLUDE_SUBTITLES] ?: false,
            glassEnabled = prefs[Keys.GLASS_ENABLED] ?: true,
            homeLayout = prefs[Keys.HOME_LAYOUT]
                ?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
                ?: emptyList(),
            recentlyPlayedRaw = prefs[Keys.RECENTLY_PLAYED] ?: "",
            downloadFolderUri = prefs[Keys.DOWNLOAD_FOLDER_URI] ?: "",
            downloadFolderName = prefs[Keys.DOWNLOAD_FOLDER_NAME] ?: ""
        )
    }

    suspend fun setHomeLayout(ids: List<String>) {
        context.dataStore.edit { it[Keys.HOME_LAYOUT] = ids.joinToString(",") }
    }

    suspend fun setRecentlyPlayed(raw: String) {
        context.dataStore.edit { it[Keys.RECENTLY_PLAYED] = raw }
    }

    suspend fun setDefaultMode(mode: DownloadMode) {
        context.dataStore.edit { it[Keys.DEFAULT_MODE] = mode.name }
    }

    suspend fun setDefaultVideoFormat(format: VideoFormatOption) {
        context.dataStore.edit { it[Keys.DEFAULT_VIDEO_FORMAT] = format.name }
    }

    suspend fun setDefaultAudioFormat(format: AudioFormatOption) {
        context.dataStore.edit { it[Keys.DEFAULT_AUDIO_FORMAT] = format.name }
    }

    suspend fun setDefaultVideoHeight(height: Int) {
        context.dataStore.edit { it[Keys.DEFAULT_VIDEO_HEIGHT] = height }
    }

    suspend fun setDefaultAudioBitrate(bitrate: String) {
        context.dataStore.edit { it[Keys.DEFAULT_AUDIO_BITRATE] = bitrate }
    }

    suspend fun setEmbedMetadata(enabled: Boolean) {
        context.dataStore.edit { it[Keys.EMBED_METADATA] = enabled }
    }

    suspend fun setIncludeSubtitles(enabled: Boolean) {
        context.dataStore.edit { it[Keys.INCLUDE_SUBTITLES] = enabled }
    }

    suspend fun setGlassEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.GLASS_ENABLED] = enabled }
    }

    suspend fun isKotlinImportDone(): Boolean {
        return context.dataStore.data.first()[Keys.KOTLIN_IMPORT_DONE] ?: false
    }

    suspend fun setKotlinImportDone() {
        context.dataStore.edit { it[Keys.KOTLIN_IMPORT_DONE] = true }
    }

    suspend fun isThumbnailsBackfilled(): Boolean {
        return context.dataStore.data.first()[Keys.THUMBNAILS_BACKFILLED]
            ?: false
    }

    suspend fun setThumbnailsBackfilled() {
        context.dataStore.edit { it[Keys.THUMBNAILS_BACKFILLED] = true }
    }
    suspend fun setDownloadFolder(uri: String, name: String) {
        context.dataStore.edit {
            it[Keys.DOWNLOAD_FOLDER_URI] = uri
            it[Keys.DOWNLOAD_FOLDER_NAME] = name
        }
    }

    suspend fun getUserLibraryJson(): String? {
        return context.dataStore.data.first()[Keys.USER_LIBRARY]
    }

    suspend fun saveUserLibraryJson(json: String) {
        context.dataStore.edit { it[Keys.USER_LIBRARY] = json }
    }

    suspend fun clearDownloadFolder() {
        context.dataStore.edit {
            it.remove(Keys.DOWNLOAD_FOLDER_URI)
            it.remove(Keys.DOWNLOAD_FOLDER_NAME)
        }
    }
}
