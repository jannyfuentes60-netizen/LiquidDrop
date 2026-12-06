package com.example

import android.app.Application
import com.example.data.DownloadManager
import com.example.data.local.AppDatabase
import com.example.data.local.UserPreferencesRepository
import com.example.data.ytdlp.YoutubeDlRepository
import com.example.model.EngineInitState
import com.example.player.PlayerManager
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
        container = AppContainer(this)
        initializeEngine()
    }

    private fun initializeEngine() {
        appScope.launch {
            runCatching {
                YoutubeDL.getInstance().init(this@LiquidDropApp)
                FFmpeg.getInstance().init(this@LiquidDropApp)
            }.onSuccess {
                _engineState.value = EngineInitState.Ready
                initDeferred.complete(Unit)
            }.onFailure { error ->
                _engineState.value = EngineInitState.Error(
                    error.message ?: "No se pudo inicializar yt-dlp"
                )
                initDeferred.completeExceptionally(error)
            }
        }
    }

    companion object {
        private val initDeferred = CompletableDeferred<Unit>()
        private val _engineState = MutableStateFlow<EngineInitState>(EngineInitState.Initializing)
        val engineState: StateFlow<EngineInitState> = _engineState.asStateFlow()

        suspend fun awaitEngineReady() {
            initDeferred.await()
        }
    }
}
