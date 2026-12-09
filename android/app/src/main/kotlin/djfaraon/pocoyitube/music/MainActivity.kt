package djfaraon.pocoyitube.music

import android.util.Log
import djfaraon.pocoyitube.music.data.local.SearchHistoryEntity
import djfaraon.pocoyitube.music.host.composeHomeSections
import djfaraon.pocoyitube.music.host.composedSectionToMap
import djfaraon.pocoyitube.music.host.downloadEntityToMap
import djfaraon.pocoyitube.music.host.mediaFromJson
import djfaraon.pocoyitube.music.host.mediaToMap
import djfaraon.pocoyitube.music.host.parseHomeLayout
import djfaraon.pocoyitube.music.host.parseRecentlyPlayed
import djfaraon.pocoyitube.music.host.ytmSearchResultToMap
import djfaraon.pocoyitube.music.util.AppLog
import io.flutter.embedding.android.FlutterActivity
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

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
class MainActivity : FlutterActivity() {

    companion object {
        const val HOST_CHANNEL = "djfaraon.pocoyitube.music/host"
        const val PLAYER_STATE_CHANNEL = "djfaraon.pocoyitube.music/playerState"
        const val DOWNLOADS_CHANNEL = "djfaraon.pocoyitube.music/downloads"
        const val AUDIO_ROUTE_CHANNEL = "djfaraon.pocoyitube.music/audioRoute"
    }

    private val hostScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // Contenedor perezoso: EL MISMO que crea LiquidDropApp.onCreate
    // (la app Flutter lo usa como Application). NUNCA se crea un
    // segundo AppContainer aquí: Room y DataStore son singletons por
    // proceso y dos contenedores romperían la caché y el estado.
    private var container: AppContainer? = null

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
                "getHomeLayout" -> getHomeLayout(result)
                "setHomeLayout" -> setHomeLayout(call, result)
                else -> result.notImplemented()
            }
        }

        // Canales de eventos: el host empuja el estado; Dart solo escucha.
        // Descargas ya emite la lista real de Room (fix2 fase 2: el canal
        // vacío dejaba la pestaña en "cargando" para siempre). Los otros
        // dos siguen vacíos hasta las fases 3 (playerState) y 5 (audioRoute).
        registerEmptyEventChannel(flutterEngine, PLAYER_STATE_CHANNEL)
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
