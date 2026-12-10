package djfaraon.pocoyitube.music

import android.app.Dialog
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import androidx.mediarouter.app.MediaRouteChooserDialog
import androidx.mediarouter.app.MediaRouteChooserDialogFragment
import djfaraon.pocoyitube.music.data.local.SearchHistoryEntity
import djfaraon.pocoyitube.music.host.composeHomeSections
import djfaraon.pocoyitube.music.host.composedSectionToMap
import djfaraon.pocoyitube.music.host.downloadEntityToMap
import djfaraon.pocoyitube.music.host.lyricsResultToMap
import djfaraon.pocoyitube.music.host.mediaFromJson
import djfaraon.pocoyitube.music.host.mediaToMap
import djfaraon.pocoyitube.music.host.parseHomeLayout
import djfaraon.pocoyitube.music.host.parseRecentlyPlayed
import djfaraon.pocoyitube.music.host.playerStateToMap
import djfaraon.pocoyitube.music.host.PlayerHost
import djfaraon.pocoyitube.music.host.ytmSearchResultToMap
import djfaraon.pocoyitube.music.util.AppLog
import io.flutter.embedding.android.FlutterFragmentActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

import java.io.File
import java.io.RandomAccessFile

/**
 * Actividad principal de PocoyiTUBE Music (Flutter).
 *
 * La UI es Flutter; el motor vive en el host nativo Kotlin y se expone a
 * Dart por platform channels (mismo patrón que Mornye: su `CastOutput`
 * usa `MethodChannel 'com.zarz.mornye/cast'` + `EventChannel`).
 *
 * Fase 2: el canal host despacha al motor real, copiado del proyecto
 * Kotlin (`~/workspace/liquiddrop/`, SIN tocarlo): `AppContainer`
 * (Room, `YoutubeDlRepository`) + `HomeComposer` (home Mornye).
 * El EventChannel de descargas ya emite la lista real de Room; los
 * de estado del reproductor y ruta de audio siguen vacíos hasta las
 * fases 3 y 5.
 */
class MainActivity : FlutterFragmentActivity() {

    companion object {
        const val HOST_CHANNEL = "djfaraon.pocoyitube.music/host"
        const val PLAYER_STATE_CHANNEL = "djfaraon.pocoyitube.music/playerState"
        const val DOWNLOADS_CHANNEL = "djfaraon.pocoyitube.music/downloads"
        const val AUDIO_ROUTE_CHANNEL = "djfaraon.pocoyitube.music/audioRoute"

        /** Tag del diálogo del selector de salida (anti doble-toque). */
        const val OUTPUT_SWITCHER_TAG = "media_route_chooser"

        // Fase 3.10: tope de lo que devuelve getLogText ("Copiar
        // registro"): últimos ~200 KB del registro. El archivo
        // completo puede pasar de 1 MB y el portapapeles no es para
        // tanto; lo útil es el final (las sesiones recientes).
        const val LOG_TEXT_MAX_BYTES = 200 * 1024L
    }

    /**
     * Fragmento del selector de salida con tema AppCompat COMPLETO y
     * fondo de ventana OPACO (ver `showSystemOutputSwitcher`).
     *
     * CAUSA DEL CRASH 3.5 (log del teléfono, 2 veces idéntico:
     * 17:10:55 y 17:17:05, justo al tocar el botón de salida de audio,
     * confirmado por `CRASH en hilo main` en action_plain.log):
     * `IllegalArgumentException: background can not be translucent: #0`.
     * El diálogo se crea desde la actividad Flutter, cuya ventana es
     * translúcida, y el fondo de la ventana del diálogo resuelve a
     * transparente (#0): el diálogo NO acepta fondo translúcido y
     * tira EN SU CONSTRUCTOR (el stack ofuscado lo muestra en
     * `xk1.<init>`, llamado desde el `onCreateDialog` del fragmento),
     * antes de pintar nada. Por eso la app se cerraba al tocar el
     * botón aunque el `show()` no tirara nada: el tiro ocurre al
     * ejecutar la transacción del fragmento, fuera del try/catch de
     * quien muestra.
     *
     * ARREGLO (dos capas + red de seguridad):
     * 1) El diálogo se crea con `Theme_AppCompat_Dialog` (tema
     *    AppCompat COMPLETO con fondo de ventana OPACO) vía
     *    `onCreateChooserDialog`, el punto de personalización
     *    documentado del fragmento.
     * 2) `onCreateDialog` pone el fondo de la ventana EXPLÍCITO a
     *    un color opaco: aunque la cadena de temas resolviera a
     *    transparente en algún equipo, la ventana ya no es
     *    translúcida.
     * 3) `NormalTheme` desciende de `Theme.AppCompat.Light.NoActionBar`
     *    (styles.xml): defensa para diálogos AppCompat futuros.
     * Si TODO falla, `showSystemOutputSwitcher` devuelve error visible
     * al Dart (mensaje honesto) en vez de cerrar la app.
     */
    class ThemedChooserFragment : MediaRouteChooserDialogFragment() {
        override fun onCreateChooserDialog(
            context: Context,
            savedInstanceState: Bundle?,
        ): MediaRouteChooserDialog {
            return MediaRouteChooserDialog(
                context,
                androidx.appcompat.R.style.Theme_AppCompat_Dialog,
            )
        }

        override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
            val dialog = super.onCreateDialog(savedInstanceState)
            // Fondo opaco EXPLÍCITO (crash 3.5: `background can not be
            // translucent: #0`): la ventana de la actividad Flutter es
            // translúcida y el diálogo tira si su fondo resuelve a
            // transparente. El tema AppCompat de arriba ya trae fondo
            // opaco; esto lo garantiza aunque la cadena de temas
            // resolviera distinto en algún equipo.
            dialog.window?.setBackgroundDrawableResource(
                android.R.color.background_dark
            )
            return dialog
        }
    }

    private val hostScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // Contenedor perezoso: EL MISMO que crea LiquidDropApp.onCreate
    // (la app Flutter lo usa como Application). NUNCA se crea un
    // segundo AppContainer aquí: Room y DataStore son singletons por
    // proceso y dos contenedores romperían la caché y el estado.
    private var container: AppContainer? = null

    // Lógica de reproducción (fase 3): un solo PlayerHost por actividad.
    private var playerHost: PlayerHost? = null

    private fun playerHost(): PlayerHost {
        playerHost?.let { return it }
        return PlayerHost(applicationContext, container()).also { playerHost = it }
    }

    private fun container(): AppContainer {
        container?.let { return it }
        return try {
            val c = (application as LiquidDropApp).container
            AppLog.startupLog(applicationContext, "MainActivity: AppContainer OK")
            container = c
            c
        } catch (t: Throwable) {
            AppLog.startupLog(
                applicationContext,
                "MainActivity: AppContainer FALLO: ${t::class.java.name}: ${t.message}\n" +
                    Log.getStackTraceString(t)
            )
            throw t
        }
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)

        // Canal de métodos: Dart pide, el host responde.
        MethodChannel(
            flutterEngine.dartExecutor.binaryMessenger,
            HOST_CHANNEL,
        ).setMethodCallHandler { call, result ->
            when (call.method) {
                "ensureEngineReady" -> ensureEngineReady(result)
                "getHomeSections" -> getHomeSections(result)
                "searchYtmusic" -> searchYtmusic(call, result)
                "resolveStreamUrl" -> resolveStreamUrl(call, result)
                // Fase 3.12: pre-resolver + pre-bufferear las primeras
                // rolas visibles de Inicio/Buscar (el tap suena al
                // instante, no solo la siguiente rola de la cola).
                "prebufferVisible" -> prebufferVisible(call, result)
                "getHomeLayout" -> getHomeLayout(result)
                "setHomeLayout" -> setHomeLayout(call, result)
                // Reproductor (fase 3): PlayerManager + PlayerHost.
                "playStream" -> playStream(call, result)
                "togglePlay" -> runPlayerOp(result) {
                    container().playerManager.togglePlay()
                }
                "seekTo" -> runPlayerOp(result) {
                    val ms = (call.arguments as? Map<*, *>)?.get("ms") as? Number
                    container().playerManager.seekTo(ms?.toLong() ?: 0L)
                }
                "next" -> runPlayerOp(result) { container().playerManager.next() }
                "previous" -> runPlayerOp(result) {
                    container().playerManager.previous()
                }
                "cycleRepeatMode" -> runPlayerOp(result) {
                    container().playerManager.cycleRepeatMode()
                }
                "toggleShuffle" -> runPlayerOp(result) {
                    container().playerManager.toggleShuffle()
                }
                "setPlaybackSpeed" -> runPlayerOp(result) {
                    val speed = (call.arguments as? Map<*, *>)?.get("speed") as? Number
                    container().playerManager.setPlaybackSpeed(
                        speed?.toFloat() ?: 1f
                    )
                }
                "setVolume" -> runPlayerOp(result) {
                    val volume = (call.arguments as? Map<*, *>)?.get("volume") as? Number
                    container().playerManager.setVolume(volume?.toFloat() ?: 1f)
                }
                "playAt" -> runPlayerOp(result) {
                    val index = (call.arguments as? Map<*, *>)?.get("index") as? Number
                    container().playerManager.playAt(index?.toInt() ?: 0)
                }
                "toggleLike" -> runPlayerOp(result) {
                    container().playerManager.toggleLike()
                }
                "stopPlayback" -> runPlayerOp(result) {
                    container().playerManager.stop()
                }
                "fetchAutoplay" -> fetchAutoplay(call, result)
                "fetchLyrics" -> fetchLyrics(call, result)
                // Hoja Audio info (fase 3.4): metadata real de la rola
                // que suena (archivo local o track de ExoPlayer).
                "getAudioInfo" -> getAudioInfo(result)
                // Selector de salida de audio del sistema (fase 3.5):
                // diálogo de MediaRouter (teléfono/Bluetooth). Sin
                // Cast: eso sigue en fase 5.
                "showSystemOutputSwitcher" -> showSystemOutputSwitcher(result)
                // Ajustes > Registros (fase 3.5): compartir el registro
                // con ACTION_SEND, sin buscar carpetas.
                "shareLog" -> shareLog(result)
                // Fase 3.10: "Copiar registro" — el host devuelve el
                // texto del registro para el portapapeles (no depende
                // del chooser ni de la app receptora).
                "getLogText" -> getLogText(result)
                // Actualización dentro de la app (sideload desde GitHub):
                // Dart descarga el APK al caché y el host abre el
                // instalador del sistema.
                "installApk" -> installApk(call, result)
                "canInstallPackages" -> result.success(canInstallPackages())
                "openUnknownSourcesSettings" -> openUnknownSourcesSettings(result)
                else -> result.notImplemented()
            }
        }

        // Canales de eventos: el host empuja el estado; Dart solo escucha.
        // Descargas ya emite la lista real de Room (fix2 fase 2: el canal
        // vacío dejaba la pestaña en "cargando" para siempre). El estado
        // del reproductor emite de verdad desde la fase 3 (ticker 250 ms,
        // solo si algo cambió); la ruta de audio sigue vacía hasta la
        // fase 5.
        registerPlayerStateEventChannel(flutterEngine)
        registerDownloadsEventChannel(flutterEngine)
        registerEmptyEventChannel(flutterEngine, AUDIO_ROUTE_CHANNEL)
    }

    override fun onDestroy() {
        hostScope.cancel()
        super.onDestroy()
    }

    // ---- Métodos del canal host (fase 2) ----

    private fun ensureEngineReady(result: MethodChannel.Result) {
        hostScope.launch {
            try {
                LiquidDropApp.awaitEngineReady()
                // InnerTubeX también se precalienta al abrir: la primera
                // extracción descarga la config del player y compila el
                // descifrador; si eso pasara al primer tap, la rola
                // tardaría segundos de más. Best-effort, no bloquea nada.
                hostScope.launch {
                    runCatching { container().youtubeDlRepository.prewarmInnerTubeX() }
                }
                result.success("Ready")
            } catch (t: Throwable) {
                result.success("Error")
            }
        }
    }

    private fun getHomeSections(result: MethodChannel.Result) {
        hostScope.launch {
            try {
                val c = container()
                // Secciones del inicio: home y charts se piden EN
                // PARALELO; la que falle o venga vacía simplemente no
                // se muestra, sin errores ni placeholders. Es HTTP
                // puro, no espera al motor yt-dlp.
                val sections = coroutineScope {
                    val home = async {
                        c.youtubeDlRepository.fetchYtmusicPage("FEmusic_home")
                            .getOrNull().orEmpty()
                    }
                    val charts = async {
                        c.youtubeDlRepository.fetchYtmusicPage("FEmusic_charts")
                            .getOrNull().orEmpty()
                    }
                    home.await() + charts.await()
                }
                val prefs = c.preferencesRepository.preferencesFlow.first()
                val history = parseRecentlyPlayed(prefs.recentlyPlayedRaw)
                val downloads = c.database.downloadDao().observeAllDownloads().first()
                val layout = parseHomeLayout(prefs.homeLayout)
                val composed = composeHomeSections(sections, history, downloads, layout)
                result.success(composed.map { composedSectionToMap(it) })
            } catch (t: Throwable) {
                // Si TODO falla, lista vacía (nunca error).
                result.success(emptyList<Map<String, Any?>>())
            }
        }
    }

    private fun searchYtmusic(call: MethodCall, result: MethodChannel.Result) {
        hostScope.launch {
            try {
                val args = callArgs(call)
                val query = (args["query"] as? String).orEmpty()
                val limit = (args["limit"] as? Number)?.toInt() ?: 12
                if (query.isBlank()) {
                    result.success(emptySearchResult())
                    return@launch
                }
                val c = container()
                c.database.searchHistoryDao().upsert(SearchHistoryEntity(query = query))
                // Búsqueda con tipos (v1.10): primero YouTube Music, que
                // separa canciones, videos y listas. Si falla, yt-dlp.
                val ytm = c.youtubeDlRepository.searchYtmusic(query, limit)
                if (ytm.isSuccess) {
                    result.success(ytmSearchResultToMap(ytm.getOrThrow()))
                    return@launch
                }
                val fallback = c.youtubeDlRepository.searchYouTube(query, limit)
                if (fallback.isSuccess) {
                    val items = fallback.getOrThrow().map { mediaToMap(it) }
                    result.success(
                        mapOf(
                            "songs" to items,
                            "videos" to emptyList<Any>(),
                            "lists" to emptyList<Any>()
                        )
                    )
                } else {
                    result.success(emptySearchResult())
                }
            } catch (t: Throwable) {
                result.success(emptySearchResult())
            }
        }
    }

    private fun resolveStreamUrl(call: MethodCall, result: MethodChannel.Result) {
        hostScope.launch {
            try {
                val args = callArgs(call)
                // OJO: Dart manda los campos del media PLANOS en args
                // ({...media.toJson(), 'isVideo': ...}), NO anidados
                // bajo una clave "media". El mapa de args ES el media.
                val mediaMap = args
                val isVideo = args["isVideo"] as? Boolean ?: false
                val media = mediaFromJson(mediaMap)
                // Las locales se abren como archivo local, no como
                // stream: el id "local:<entityId>" las delata.
                val isLocal = (mediaMap["isLocal"] as? Boolean) == true ||
                    media.id.startsWith("local:")
                if (isLocal) {
                    result.error("LOCAL", "Local file, not a stream", null)
                    return@launch
                }
                val url = container().youtubeDlRepository.resolveStreamUrl(media, isVideo)
                url.fold(
                    onSuccess = { result.success(mapOf("url" to it)) },
                    onFailure = {
                        result.error(
                            "RESOLVE_FAILED",
                            it.message ?: "No se pudo resolver el stream",
                            null
                        )
                    }
                )
            } catch (t: Throwable) {
                runCatching {
                    result.error(
                        "RESOLVE_FAILED",
                        t.message ?: "Error al resolver el stream",
                        null
                    )
                }
            }
        }
    }

    // Fase 3.12: pre-resuelve + pre-bufferea las primeras rolas
    // visibles de Inicio/Buscar (Dart manda máx. 3). Fire-and-forget:
    // el trabajo corre en el job del host; la respuesta solo confirma
    // que se recibió. Lista vacía = cancelar el pre-buffer en vuelo
    // (el usuario cambió de lista o de pantalla). Cada ítem trae su
    // isVideo propio (el mapa de Dart lo incluye): un video no se
    // resuelve como audio ni al revés.
    private fun prebufferVisible(call: MethodCall, result: MethodChannel.Result) {
        hostScope.launch {
            try {
                val args = callArgs(call)
                val items = (args["items"] as? List<*>)
                    ?.mapNotNull { (it as? Map<*, *>)?.entries?.associate { (k, v) -> k.toString() to v } }
                    ?.map { mediaFromJson(it) to ((it["isVideo"] as? Boolean) ?: false) }
                    .orEmpty()
                playerHost().prebufferVisible(items)
                result.success(true)
            } catch (t: Throwable) {
                runCatching {
                    result.error(
                        "PREBUFFER_FAILED",
                        t.message ?: "No se pudo pre-bufferear",
                        null
                    )
                }
            }
        }
    }

    private fun getHomeLayout(result: MethodChannel.Result) {
        hostScope.launch {
            try {
                val prefs = container().preferencesRepository.preferencesFlow.first()
                val entries = parseHomeLayout(prefs.homeLayout)
                result.success(entries.map { mapOf("id" to it.id, "visible" to it.visible) })
            } catch (t: Throwable) {
                // Sin preferencias legibles, orden de fábrica.
                val entries = parseHomeLayout(emptyList())
                result.success(entries.map { mapOf("id" to it.id, "visible" to it.visible) })
            }
        }
    }

    private fun setHomeLayout(call: MethodCall, result: MethodChannel.Result) {
        hostScope.launch {
            try {
                val args = callArgs(call)
                // Ocultos con "-" delante, igual que en DataStore.
                val ids = (args["ids"] as? List<*>)
                    ?.mapNotNull { it as? String }.orEmpty()
                container().preferencesRepository.setHomeLayout(ids)
                result.success(true)
            } catch (t: Throwable) {
                result.error(
                    "LAYOUT_FAILED",
                    t.message ?: "No se pudo guardar el layout",
                    null
                )
            }
        }
    }

    // ---- Reproductor (fase 3) ----

    // Operación simple del reproductor (sin respuesta de datos): corre
    // en el scope del host y contesta true al terminar.
    private fun runPlayerOp(
        result: MethodChannel.Result,
        op: () -> Unit,
    ) {
        hostScope.launch {
            try {
                op()
                result.success(true)
            } catch (t: Throwable) {
                result.error(
                    "PLAYER_FAILED",
                    t.message ?: "Falló la operación del reproductor",
                    null
                )
            }
        }
    }

    private fun playStream(call: MethodCall, result: MethodChannel.Result) {
        val args = callArgs(call)
        val media = mediaFromJson(args)
        val isVideo = args["isVideo"] as? Boolean ?: false
        val fromSearch = args["fromSearch"] as? Boolean ?: false
        val queueContext = (args["queue"] as? List<*>)
            ?.mapNotNull { (it as? Map<*, *>)?.entries?.associate { (k, v) -> k.toString() to v } }
            ?.map { mediaFromJson(it) }
            .orEmpty()
        // Una playlist/álbum/artista (browseId) no es una rola: Dart ya
        // no lo manda a reproducir; si llega, error visible, no silencio.
        if (media.browseId != null) {
            result.error("BROWSE", "Es una lista, no una rola", null)
            return
        }
        // Locales: id "local:<entityId>" → archivo de Room, no stream.
        val isLocal = (args["isLocal"] as? Boolean) == true ||
            media.id.startsWith("local:")
        if (isLocal) {
            val downloadId = media.id.removePrefix("local:")
            playerHost().playLocal(downloadId) { ok, message ->
                if (ok) result.success(true)
                else result.error("PLAY_FAILED", message ?: "No se pudo reproducir", null)
            }
            return
        }
        playerHost().playStream(media, isVideo, queueContext, fromSearch) { ok, message ->
            if (ok) result.success(true)
            else result.error("PLAY_FAILED", message ?: "No se pudo cargar la rola", null)
        }
    }

    private fun fetchAutoplay(call: MethodCall, result: MethodChannel.Result) {
        hostScope.launch {
            try {
                val args = callArgs(call)
                val videoId = (args["videoId"] as? String).orEmpty()
                val limit = (args["limit"] as? Number)?.toInt() ?: 15
                if (videoId.isBlank()) {
                    result.success(emptyList<Map<String, Any?>>())
                    return@launch
                }
                val items = container().youtubeDlRepository
                    .fetchAutoplay(videoId, limit)
                result.success(items.map { mediaToMap(it) })
            } catch (t: Throwable) {
                result.success(emptyList<Map<String, Any?>>())
            }
        }
    }

    private fun fetchLyrics(call: MethodCall, result: MethodChannel.Result) {
        hostScope.launch {
            try {
                val args = callArgs(call)
                val videoId = (args["videoId"] as? String).orEmpty()
                val title = (args["title"] as? String).orEmpty()
                val artist = (args["artist"] as? String).orEmpty()
                val durationMs = (args["durationMs"] as? Number)?.toLong() ?: 0L
                if (videoId.isBlank()) {
                    result.error("NO_LYRICS", "Sin videoId, no hay letra", null)
                    return@launch
                }
                val lyrics = container().youtubeDlRepository
                    .fetchLyrics(videoId, title, artist, durationMs)
                lyrics.fold(
                    onSuccess = { result.success(lyricsResultToMap(it)) },
                    onFailure = {
                        result.error(
                            "NO_LYRICS",
                            it.message ?: "Sin letra para esta rola",
                            null
                        )
                    }
                )
            } catch (t: Throwable) {
                result.error(
                    "NO_LYRICS",
                    t.message ?: "No se pudo pedir la letra",
                    null
                )
            }
        }
    }

    // Hoja Audio info (fase 3.4): metadata real de la rola que suena.
    private fun getAudioInfo(result: MethodChannel.Result) {
        hostScope.launch {
            try {
                result.success(playerHost().getAudioInfo())
            } catch (t: Throwable) {
                result.error(
                    "AUDIO_INFO_FAILED",
                    t.message ?: "No se pudo leer la info del audio",
                    null
                )
            }
        }
    }

    // Selector de salida de audio del sistema (fase 3.5, botón del
    // reproductor y Ajustes > Reproducción; CRASH 3.5 corregido en
    // 3.6). MediaRouter muestra el diálogo del sistema con teléfono
    // y Bluetooth. Requiere androidx.mediarouter:mediarouter
    // (build.gradle.kts) y que la actividad sea FlutterFragmentActivity
    // (supportFragmentManager). Sin Cast: el Cast/DLNA/FCast real
    // sigue en fase 5.
    //
    // CAUSA DEL CRASH 3.5 (log del teléfono, NO hipótesis: 2 veces
    // idéntico, 17:10:55 y 17:17:05, `CRASH en hilo main` en
    // action_plain.log justo tras tocar el botón):
    // `IllegalArgumentException: background can not be translucent: #0`.
    // El diálogo del selector (`MediaRouteChooserDialog`, un
    // `AppCompatDialog`) se crea desde la actividad Flutter, cuya
    // ventana es translúcida, y su fondo de ventana resuelve a
    // transparente (#0): el diálogo no acepta fondo translúcido y
    // tira EN SU CONSTRUCTOR. El tiro ocurre al ejecutar la
    // transacción del fragmento, DESPUÉS del `commit()` y FUERA del
    // try/catch de aquí — por eso la app se cerraba al tocar el botón
    // aunque el `show()` no tirara nada. La línea que buscar en el
    // crash.log si vuelve a pasar:
    // `IllegalArgumentException: background can not be translucent: #0`.
    // (Nota: el primer diagnóstico — `IllegalStateException` por tema
    // AppCompat en `createSubDecor()` — era una hipótesis contra el
    // código de la librería, no lo que pasó: el log muestra otra
    // excepción. El tema AppCompat se mantiene como defensa, pero el
    // arreglo real es el fondo opaco.)
    //
    // ARREGLO (dos capas, ninguna confía en la otra):
    // 1) El diálogo se crea con tema AppCompat COMPLETO y fondo opaco
    // (`Theme_AppCompat_Dialog`) vía `ThemedChooserFragment`
    // (`onCreateChooserDialog`), y `onCreateDialog` pone el fondo de
    // la ventana EXPLÍCITO a un color opaco.
    // 2) `NormalTheme` pasa a descender de
    // `Theme.AppCompat.Light.NoActionBar` (styles.xml): cualquier
    // diálogo AppCompat futuro (p. ej. el de Cast en fase 5) hereda
    // los atributos y no vuelve a caer por lo mismo.
    // Además: si el fragmento ya está abierto no se vuelve a mostrar
    // (doble toque), si la actividad se está cerrando no se intenta, y
    // la transacción usa `commitAllowingStateLoss` (sin "after
    // onSaveInstanceState"). Si TODO falla, error visible al Dart y
    // mensaje honesto en vez de cerrar la app.
    private fun showSystemOutputSwitcher(result: MethodChannel.Result) {
        try {
            if (isFinishing || isDestroyed) {
                result.error(
                    "OUTPUT_FAILED",
                    "La actividad se está cerrando",
                    null,
                )
                return
            }
            val fm = supportFragmentManager
            if (fm.findFragmentByTag(OUTPUT_SWITCHER_TAG) != null) {
                result.success(true)
                return
            }
            fm.beginTransaction()
                .add(ThemedChooserFragment(), OUTPUT_SWITCHER_TAG)
                .commitAllowingStateLoss()
            result.success(true)
        } catch (t: Throwable) {
            result.error(
                "OUTPUT_FAILED",
                t.message ?: "No se pudo abrir el selector de salida",
                null
            )
        }
    }

    // Ajustes > Registros (fase 3.5): compartir action_plain.log, el
    // registro confiable (AppLog lo escribe a archivo plano en
    // getExternalFilesDir; el de Descargas por MediaStore falla en
    // silencio en algunos builds). FileProvider solo expone cache-path /
    // files-path / external-path (file_paths.xml): el log vive en
    // getExternalFilesDir, así que se copia al caché y se comparte la
    // copia con ACTION_SEND. Sin log, error visible, no silencio.
    // Fase 3.10 (diagnóstico real): el usuario reporta que Compartir
    // no hace nada (ni chooser ni SnackBar) y tuvo que pegar el
    // registro a mano dos veces. Antes el fallo volvía como
    // result.error y Dart mostraba un mensaje genérico ("Aún no hay
    // registro para compartir") aunque el archivo SÍ existiera, así
    // que el motivo quedaba sin diagnosticar. Ahora cada intento deja
    // su motivo en el registro ("registro: compartir intento…") y
    // vuelve como mapa {ok, reason}: la app muestra el motivo real.
    // Los motivos posibles: sin archivo (LOG_MISSING), o excepción
    // en copyTo/getUriForFile/startActivity (SHARE_FAILED con el
    // mensaje real). Si el chooser se abre, el motivo ya no es este
    // método: es el receptor (Muse) o el SnackBar invisible.
    private fun shareLog(result: MethodChannel.Result) {
        val logFile = File(
            getExternalFilesDir(null),
            AppLog.PLAIN_ACTION_LOG_NAME
        )
        AppLog.logAction(
            this,
            "registro: compartir intento (existe=${logFile.exists()}, ${logFile.length()} bytes)"
        )
        if (!logFile.exists() || logFile.length() == 0L) {
            AppLog.logAction(this, "registro: compartir FALLO sin registro")
            result.success(
                mapOf(
                    "ok" to false,
                    "reason" to "Aún no hay registro en el teléfono"
                )
            )
            return
        }
        try {
            val shareFile = File(cacheDir, AppLog.PLAIN_ACTION_LOG_NAME)
            logFile.copyTo(shareFile, overwrite = true)
            val uri = FileProvider.getUriForFile(
                this,
                "$packageName.fileprovider",
                shareFile
            )
            // Fase 3.8: ClipData con la URI. Antes el intent llevaba
            // solo EXTRA_STREAM + FLAG_GRANT_READ_URI_PERMISSION y el
            // registro NO llegaba a Muse (el usuario tuvo que pegarlo
            // a mano): algunos receptores exigen que la URI vaya
            // también en ClipData para que el permiso de lectura
            // aplique. El archivo es la copia real de action_plain.log.
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                clipData = ClipData.newUri(contentResolver, "registro", uri)
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Compartir registro"))
            AppLog.logAction(
                this,
                "registro: compartido (${shareFile.length()} bytes)"
            )
            result.success(mapOf("ok" to true))
        } catch (t: Throwable) {
            AppLog.logAction(this, "registro: compartir FALLO ${t.message}")
            result.success(
                mapOf(
                    "ok" to false,
                    "reason" to "No se pudo abrir el selector: ${t.message ?: "error"}"
                )
            )
        }
    }

    // Fase 3.10: "Copiar registro" (Ajustes > Registros). El host
    // lee action_plain.log y devuelve el texto (últimos ~200 KB);
    // Dart lo pone en el portapapeles. No depende del chooser ni de
    // la app receptora: si Compartir falla, este es el camino que
    // siempre funciona. Null si no hay registro (Dart avisa
    // "Aún no hay registro"); error solo si no se pudo leer.
    private fun getLogText(result: MethodChannel.Result) {
        try {
            val logFile = File(
                getExternalFilesDir(null),
                AppLog.PLAIN_ACTION_LOG_NAME
            )
            if (!logFile.exists() || logFile.length() == 0L) {
                AppLog.logAction(this, "registro: copiar FALLO sin registro")
                result.success(null)
                return
            }
            val size = logFile.length()
            val start = maxOf(0L, size - LOG_TEXT_MAX_BYTES)
            val bytes = RandomAccessFile(logFile, "r").use { raf ->
                raf.seek(start)
                val buf = ByteArray((size - start).toInt())
                raf.readFully(buf)
                buf
            }
            var text = String(bytes, Charsets.UTF_8)
            if (start > 0) {
                // Cortado a mitad de línea: quitar la primera línea
                // parcial para que el texto empiece limpio.
                val nl = text.indexOf('\n')
                if (nl >= 0) text = text.substring(nl + 1)
            }
            AppLog.logAction(this, "registro: copiado (${text.length} caracteres)")
            result.success(text)
        } catch (t: Throwable) {
            AppLog.logAction(this, "registro: copiar FALLO ${t.message}")
            result.error("COPY_FAILED", t.message ?: "No se pudo leer el registro", null)
        }
    }

    // Estado del reproductor: ticker de 250 ms que emite el mapa
    // completo SOLO si algo cambió (sin pista: emite una vez el estado
    // vacío y luego calla, para no recomponer Dart 4 veces por segundo
    // sin motivo). La letra interpola la posición en Dart desde estos
    // anclajes, así que 250 ms bastan.
    private fun registerPlayerStateEventChannel(flutterEngine: FlutterEngine) {
        EventChannel(
            flutterEngine.dartExecutor.binaryMessenger,
            PLAYER_STATE_CHANNEL,
        ).setStreamHandler(object : EventChannel.StreamHandler {
            private var job: Job? = null

            override fun onListen(arguments: Any?, events: EventChannel.EventSink) {
                job = hostScope.launch {
                    var last: Map<String, Any?>? = null
                    try {
                        val pm = container().playerManager
                        val host = playerHost()
                        while (true) {
                            val map = playerStateToMap(
                                pm.state.value,
                                pm.positionMs.value,
                                host.currentFormatInfo
                            )
                            if (map != last) {
                                last = map
                                runCatching { events.success(map) }
                            }
                            delay(250)
                        }
                    } catch (t: Throwable) {
                        runCatching {
                            events.success(
                                playerStateToMap(
                                    djfaraon.pocoyitube.music.player.PlayerState(),
                                    0L,
                                    null
                                )
                            )
                        }
                    }
                }
            }

            override fun onCancel(arguments: Any?) {
                job?.cancel()
                job = null
            }
        })
    }

    // ---- Actualización dentro de la app (sideload desde GitHub) ----

    // Abre el instalador del sistema para el APK en `path` (Dart ya lo
    // descargó al caché de la app). El FileProvider ya está declarado en
    // el manifest (autoridad "<applicationId>.fileprovider", cache-path
    // en file_paths.xml). Sin Play Store: in_app_update no sirve aquí.
    private fun installApk(call: MethodCall, result: MethodChannel.Result) {
        try {
            val path = (call.arguments as? Map<*, *>)?.get("path") as? String
            val file = path?.let { File(it) }
            if (file == null || !file.exists()) {
                result.error("APK_MISSING", "El APK descargado no existe", null)
                return
            }
            val uri = FileProvider.getUriForFile(
                this,
                "$packageName.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(intent)
            result.success(true)
        } catch (t: Throwable) {
            result.error(
                "INSTALL_FAILED",
                t.message ?: "No se pudo abrir el instalador",
                null
            )
        }
    }

    // ¿Puede esta app pedir instalar APKs? (Ajuste "Instalar apps
    // desconocidas", API 26+. En API 24/25 no existe el API: el ajuste
    // era global y el sistema decide al instalar.)
    private fun canInstallPackages(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    // Abre Ajustes del sistema en "Instalar apps desconocidas" para esta
    // app. Al volver, Dart reintenta la descarga (vuelve a preguntar el
    // permiso).
    private fun openUnknownSourcesSettings(result: MethodChannel.Result) {
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:$packageName")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            result.success(true)
        } catch (t: Throwable) {
            result.error(
                "SETTINGS_FAILED",
                t.message ?: "No se pudo abrir Ajustes",
                null
            )
        }
    }

    // ---- Utilidades ----

    private fun callArgs(call: MethodCall): Map<String, Any?> =
        (call.arguments as? Map<*, *>)?.entries
            ?.associate { (k, v) -> k.toString() to v }
            ?: emptyMap()

    private fun emptySearchResult(): Map<String, Any?> = mapOf(
        "songs" to emptyList<Any>(),
        "videos" to emptyList<Any>(),
        "lists" to emptyList<Any>()
    )

    // Descargas: emite la lista actual de Room al suscribirse y cada
    // cambio después. Sin esto Dart se queda en "cargando" para siempre
    // (el canal vacío no emitía nada). La fase 4 lo amplía con las
    // acciones cancelar/borrar/reintentar.
    private fun registerDownloadsEventChannel(flutterEngine: FlutterEngine) {
        EventChannel(
            flutterEngine.dartExecutor.binaryMessenger,
            DOWNLOADS_CHANNEL,
        ).setStreamHandler(object : EventChannel.StreamHandler {
            private var job: Job? = null

            override fun onListen(arguments: Any?, events: EventChannel.EventSink) {
                job = hostScope.launch {
                    try {
                        container().database.downloadDao().observeAllDownloads()
                            .collect { list ->
                                runCatching {
                                    events.success(list.map { downloadEntityToMap(it) })
                                }
                            }
                    } catch (t: Throwable) {
                        runCatching { events.success(emptyList<Map<String, Any?>>()) }
                    }
                }
            }

            override fun onCancel(arguments: Any?) {
                job?.cancel()
                job = null
            }
        })
    }

    private fun registerEmptyEventChannel(
        flutterEngine: FlutterEngine,
        name: String,
    ) {
        EventChannel(
            flutterEngine.dartExecutor.binaryMessenger,
            name,
        ).setStreamHandler(object : EventChannel.StreamHandler {
            override fun onListen(arguments: Any?, events: EventChannel.EventSink) {
                // TODO (fase 3/4/5): suscribir el Flow nativo y emitir
                // por `events.success(...)`. Por ahora no emite nada.
            }

            override fun onCancel(arguments: Any?) {
                // TODO (fase 3/4/5): cancelar la suscripción al Flow.
            }
        })
    }
}
