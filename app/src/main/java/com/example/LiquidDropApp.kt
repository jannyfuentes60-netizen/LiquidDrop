package com.example

import android.app.Application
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

class AppContainer(application: Application) {
    val database: AppDatabase = AppDatabase.getInstance(application)
    val preferencesRepository = UserPreferencesRepository(application)
    val youtubeDlRepository = YoutubeDlRepository(application)
    val playerManager = PlayerManager(application)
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
        // Descargas/LiquidDrop/crash.log antes de que el proceso muera.
        AppLog.installCrashHandler(this)
        appInstance = this
        container = AppContainer(this)
        // El motor yt-dlp ya NO arranca aquí: se inicializa perezoso en el
        // primer uso real (buscar, analizar un enlace o descargar), para
        // que la app abra y reproduzca archivos locales sin cargar Python.
        AppLog.logAction(this, "app iniciada (motor yt-dlp en espera)")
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
    }
}
