package djfaraon.pocoyitube.music

import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodChannel

/**
 * Actividad principal de PocoyiTUBE Music (Flutter).
 *
 * La UI es Flutter; el motor vive en el host nativo Kotlin y se expone a
 * Dart por platform channels (mismo patrón que Mornye: su `CastOutput`
 * usa `MethodChannel 'com.zarz.mornye/cast'` + `EventChannel`).
 *
 * Fase 1 (scaffold): los canales existen pero responden `notImplemented`.
 * Dart lo trata como "motor no conectado" y la UI arranca con estado
 * vacío, sin crashear.
 *
 * Fase 2: aquí se conecta el motor real, copiado del proyecto Kotlin
 * (`~/workspace/liquiddrop/`, SIN tocarlo): `AppContainer` (Room,
 * `YoutubeDlRepository`, `PlayerManager`, `DownloadManager`),
 * `PlaybackService` (MediaSession), `DownloadForegroundService`,
 * `AudioOutputManager` (Cast/DLNA/FCast) y `LocalAudioInfo`. Cada método
 * del canal delega en esas clases; los EventChannels emiten sus Flows.
 */
class MainActivity : FlutterActivity() {

    companion object {
        const val HOST_CHANNEL = "djfaraon.pocoyitube.music/host"
        const val PLAYER_STATE_CHANNEL = "djfaraon.pocoyitube.music/playerState"
        const val DOWNLOADS_CHANNEL = "djfaraon.pocoyitube.music/downloads"
        const val AUDIO_ROUTE_CHANNEL = "djfaraon.pocoyitube.music/audioRoute"
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)

        // Canal de métodos: Dart pide, el host responde.
        // Fase 2: el when despacha a AppContainer (motor real).
        MethodChannel(
            flutterEngine.dartExecutor.binaryMessenger,
            HOST_CHANNEL,
        ).setMethodCallHandler { call, result ->
            // TODO (fase 2): despachar a YoutubeDlRepository / PlayerManager /
            // DownloadManager / AudioOutputManager / LocalAudioInfo.
            // Métodos (ver flutter-migracion-plan.md §4): ensureEngineReady,
            // resolveStreamUrl, getHomeSections, searchYtmusic, fetchAutoplay,
            // fetchLyrics, playStream, togglePlay, seekTo, next, previous,
            // cycleRepeatMode, toggleShuffle, setPlaybackSpeed, stopPlayback,
            // startDownload, cancelDownload, deleteDownload, retryDownload,
            // getLocalAudioInfo, showSystemOutputSwitcher, ...
            result.notImplemented()
        }

        // Canales de eventos: el host empuja el estado; Dart solo escucha.
        // Fase 2: cada uno emite el Flow nativo (PlayerState ~250 ms,
        // lista de descargas de Room, ruta de audio actual).
        registerEmptyEventChannel(flutterEngine, PLAYER_STATE_CHANNEL)
        registerEmptyEventChannel(flutterEngine, DOWNLOADS_CHANNEL)
        registerEmptyEventChannel(flutterEngine, AUDIO_ROUTE_CHANNEL)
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
                // TODO (fase 2/3/4/5): suscribir el Flow nativo y emitir
                // por `events.success(...)`. Por ahora no emite nada.
            }

            override fun onCancel(arguments: Any?) {
                // TODO (fase 2/3/4/5): cancelar la suscripción al Flow.
            }
        })
    }
}
