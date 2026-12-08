package com.example

import android.app.Application
import android.content.Context
import android.util.Log
import com.example.audio.AudioOutputManager
import com.example.data.DownloadManager
import com.example.data.local.AppDatabase
import com.example.data.local.UserPreferencesRepository
import com.example.data.ytdlp.YoutubeDlRepository
import com.example.model.EngineInitState
import com.example.player.PlayerManager
import com.example.util.AppLog
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AppContainer(val application: Application) {
    val database: AppDatabase = AppDatabase.getInstance(application)
    val preferencesRepository = UserPreferencesRepository(application)
    val youtubeDlRepository = YoutubeDlRepository(application)
    val playerManager = PlayerManager(application)
    // Salida de audio (v1.12.0, Mornye §10): Cast/DLNA/FCast.
    // (v1.12.0 fix3) PEREZOSA: no se construye al arrancar la app
    // (CastContext/CastPlayer en el constructor tumbaban el arranque
    // sin dejar rastro en crash.log). Solo existe tras el primer uso
    // real: abrir la hoja "Salida de audio". Antes de eso no hay sink
    // remoto y la ruta es la del teléfono.
    val audioOutputManager: AudioOutputManager by lazy { AudioOutputManager(application) }
    val downloadManager = DownloadManager(
        context = application,
        downloadDao = database.downloadDao(),
        youtubeDlRepository = youtubeDlRepository
    )
}

class LiquidDropApp : Application() {

    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Registro de fallos global: escribe el stacktrace en
        // Descargas/"PocoyiTUBE Music"/crash.log antes de que el proceso muera.
        AppLog.installCrashHandler(this)
        appInstance = this
        // Breadcrumb de arranque (v1.12.0 fix3): no depende de
        // MediaStore (los writes de AppLog pueden fallar en silencio).
        // Si la app muere al abrirla, este archivo dice hasta dónde
        // llegó: Android/data/<package>/files/startup.log
        startupLog("onCreate: antes de AppContainer")
        try {
            container = AppContainer(this)
            startupLog("onCreate: AppContainer OK")
        } catch (t: Throwable) {
            startupLog(
                "onCreate: AppContainer FALLO: ${t::class.java.name}: ${t.message}\n" +
                    Log.getStackTraceString(t)
            )
            throw t
        }
        // El motor yt-dlp ya NO arranca aquí: se inicializa perezoso en el
        // primer uso real (buscar, analizar un enlace o descargar), para
        // que la app abra y reproduzca archivos locales sin cargar Python.
        AppLog.logAction(this, "app iniciada (motor yt-dlp en espera)")
    }

    /**
     * Escribe una línea en Android/data/<package>/files/startup.log con
     * FileOutputStream (siempre escribible, sin permisos, sin MediaStore).
     * Nunca tumba la app: todo va en runCatching.
     */
    private fun startupLog(line: String) {
        runCatching {
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            val file = File(getExternalFilesDir(null), "startup.log")
            FileOutputStream(file, true).use { out ->
                out.write("$stamp $line\n".toByteArray(Charsets.UTF_8))
                out.flush()
            }
        }
    }

    companion object {
        @Volatile
        private var appInstance: LiquidDropApp? = null

        private val initLock = Any()

        @Volatile
        private var initStarted = false

        private val initDeferred = CompletableDeferred<Unit>()

        private val _engineState = MutableStateFlow<EngineInitState>(EngineInitState.Idle)
        val engineState: StateFlow<EngineInitState> = _engineState.asStateFlow()

        /**
         * Arranca el motor yt-dlp una sola vez, solo cuando se necesita.
         * Seguro ante llamadas concurrentes: la guarda con doble chequeo
         * garantiza un único arranque aunque lleguen varias a la vez.
         */
        private fun ensureEngineStarted() {
            val app = appInstance ?: return
            if (initStarted) return
            synchronized(initLock) {
                if (initStarted) return
                initStarted = true
                _engineState.value = EngineInitState.Initializing
                AppLog.logAction(app, "motor yt-dlp: iniciando (primer uso)")
                app.appScope.launch {
                    runCatching {
                        YoutubeDL.getInstance().init(app)
                        FFmpeg.getInstance().init(app)
                    }.onSuccess {
                        // yt-dlp nuevo ANTES de marcar Ready: el incluido
                        // (2025.11.12) ya no saca URLs de stream con ningún
                        // cliente (YouTube sirve los formatos SABR sin URL).
                        // Si la actualización falla, se sigue con el incluido
                        // sin romper nada.
                        updateYtDlpIfDue(app)
                        _engineState.value = EngineInitState.Ready
                        AppLog.logAction(app, "motor yt-dlp: listo")
                        initDeferred.complete(Unit)
                    }.onFailure { error ->
                        _engineState.value = EngineInitState.Error(
                            error.message ?: "No se pudo inicializar yt-dlp"
                        )
                        AppLog.logAction(app, "motor yt-dlp: ERROR ${error.message}")
                        initDeferred.completeExceptionally(error)
                    }
                }
            }
        }

        suspend fun awaitEngineReady() {
            ensureEngineStarted()
            initDeferred.await()
        }

        // Actualización de yt-dlp, máx. 1 vez cada 24 h.
        private const val YTDLP_UPDATE_INTERVAL_MS = 24 * 60 * 60 * 1000L
        private const val YTDLP_UPDATE_TIMEOUT_MS = 60_000L
        private const val YTDLP_LAST_UPDATE_KEY = "ytdlp_last_update_ms"

        /**
         * Actualiza el binario de yt-dlp al canal STABLE (releases de
         * GitHub) si hace más de 24 h de la última vez. Best-effort:
         * con timeout de 60 s y dentro de runCatching; si falla (sin red,
         * GitHub bloqueado), se sigue con el yt-dlp incluido sin romper nada.
         */
        private suspend fun updateYtDlpIfDue(app: Application) {
            val prefs = app.getSharedPreferences("liquiddrop", Context.MODE_PRIVATE)
            val last = prefs.getLong(YTDLP_LAST_UPDATE_KEY, 0L)
            val now = System.currentTimeMillis()
            if (now - last < YTDLP_UPDATE_INTERVAL_MS) return
            _engineState.value = EngineInitState.UpdatingYtDlp
            AppLog.logAction(app, "yt-dlp actualizando…")
            val outcome = runCatching {
                withTimeoutOrNull(YTDLP_UPDATE_TIMEOUT_MS) {
                    YoutubeDL.getInstance().updateYoutubeDL(app, YoutubeDL.UpdateChannel.STABLE)
                } ?: error("timeout de 60 s")
            }
            outcome.onSuccess { status ->
                AppLog.logAction(app, "yt-dlp actualizado ($status)")
                prefs.edit().putLong(YTDLP_LAST_UPDATE_KEY, now).apply()
            }.onFailure { error ->
                AppLog.logAction(
                    app,
                    "yt-dlp update FALLO (${error.message}), sigo con el incluido"
                )
            }
        }
    }
}
