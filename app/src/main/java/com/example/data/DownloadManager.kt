package com.example.data

import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.data.local.DownloadDao
import com.example.data.local.DownloadEntity
import com.example.data.ytdlp.YoutubeDlRepository
import com.example.model.DownloadConfig
import com.example.model.DownloadMode
import com.example.model.DownloadStatus
import com.example.service.DownloadForegroundService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class DownloadManager(
    private val context: Context,
    private val downloadDao: DownloadDao,
    private val youtubeDlRepository: YoutubeDlRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    val allDownloads: Flow<List<DownloadEntity>> = downloadDao.observeAllDownloads()
    val activeDownloads: Flow<List<DownloadEntity>> = downloadDao.observeActiveDownloads()

    fun enqueueDownload(config: DownloadConfig): String {
        val downloadId = "dl_${UUID.randomUUID().toString().take(8)}"
        val ext = if (config.mode == DownloadMode.VIDEO) {
            config.videoFormat.ext
        } else {
            config.audioFormat.ext
        }

        val entity = DownloadEntity(
            id = downloadId,
            videoId = config.media.id,
            title = config.media.title,
            channel = config.media.channel,
            thumbnailUrl = config.media.thumbnailUrl,
            sourceUrl = config.media.webpageUrl,
            mode = config.mode.name,
            formatExt = ext.uppercase(),
            qualityLabel = if (config.mode == DownloadMode.AUDIO &&
                config.audioFormat == com.example.model.AudioFormatOption.FLAC
            ) {
                "FLAC ${config.flacBitDepth}-bit"
            } else {
                config.selectedQuality.shortBadge
            },
            status = DownloadStatus.QUEUED.value,
            progress = 0f,
            statusLine = "En cola..."
        )

        startForegroundServiceSafe()

        val job = scope.launch {
            downloadDao.upsert(entity)
            downloadDao.updateProgress(
                id = downloadId,
                status = DownloadStatus.DOWNLOADING.value,
                progress = 0f,
                eta = -1L,
                line = "Preparando flujo yt-dlp..."
            )

            var lastDbUpdate = 0L
            val result = youtubeDlRepository.executeDownload(
                downloadId = downloadId,
                config = config
            ) { progress, etaSeconds, line ->
                val now = System.currentTimeMillis()
                if (now - lastDbUpdate > 320L || progress >= 99f) {
                    lastDbUpdate = now
                    scope.launch {
                        downloadDao.updateProgress(
                            id = downloadId,
                            status = DownloadStatus.DOWNLOADING.value,
                            progress = progress,
                            eta = etaSeconds,
                            line = line.take(120)
                        )
                    }
                }
            }

            result.fold(
                onSuccess = { saved ->
                    downloadDao.markCompleted(
                        id = downloadId,
                        status = DownloadStatus.COMPLETED.value,
                        fileUri = saved.uri?.toString(),
                        filePath = saved.absolutePath,
                        sizeBytes = saved.fileSizeBytes,
                        line = "Guardado: ${saved.fileName}"
                    )
                },
                onFailure = { error ->
                    if (error is CancellationException || error is InterruptedException) {
                        downloadDao.markFailed(
                            id = downloadId,
                            status = DownloadStatus.CANCELLED.value,
                            error = null,
                            line = "Descarga cancelada"
                        )
                    } else {
                        downloadDao.markFailed(
                            id = downloadId,
                            status = DownloadStatus.FAILED.value,
                            error = error.message ?: "Error desconocido de yt-dlp",
                            line = "Falló la descarga"
                        )
                    }
                }
            )
            activeJobs.remove(downloadId)
        }

        activeJobs[downloadId] = job
        return downloadId
    }

    fun cancelDownload(downloadId: String) {
        youtubeDlRepository.cancelDownload(downloadId)
        activeJobs.remove(downloadId)?.cancel()
        scope.launch {
            downloadDao.markFailed(
                id = downloadId,
                status = DownloadStatus.CANCELLED.value,
                error = null,
                line = "Cancelado por el usuario"
            )
        }
    }

    fun deleteRecord(downloadId: String) {
        scope.launch {
            downloadDao.deleteById(downloadId)
        }
    }

    fun clearFinished() {
        scope.launch {
            downloadDao.clearFinished()
        }
    }

    private fun startForegroundServiceSafe() {
        val intent = Intent(context, DownloadForegroundService::class.java)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
