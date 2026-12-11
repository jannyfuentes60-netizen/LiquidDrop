package djfaraon.pocoyitube.music.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import djfaraon.pocoyitube.music.data.local.DownloadDao
import djfaraon.pocoyitube.music.data.local.DownloadEntity
import djfaraon.pocoyitube.music.data.ytdlp.DownloadedFileResult
import djfaraon.pocoyitube.music.data.ytdlp.YoutubeDlRepository
import djfaraon.pocoyitube.music.model.AudioFormatOption
import djfaraon.pocoyitube.music.model.DownloadConfig
import djfaraon.pocoyitube.music.model.DownloadMode
import djfaraon.pocoyitube.music.model.DownloadStatus
import djfaraon.pocoyitube.music.model.QualityOption
import djfaraon.pocoyitube.music.model.VideoFormatOption
import djfaraon.pocoyitube.music.model.defaultAudioQualities
import djfaraon.pocoyitube.music.model.defaultVideoQualities
import djfaraon.pocoyitube.music.service.DownloadForegroundService
import djfaraon.pocoyitube.music.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Gestor de descargas (fase 4.0): port del `DownloadManager` de la
 * versión Kotlin (`~/workspace/liquiddrop/`, SIN tocarlo).
 *
 * Encola la descarga en Room (QUEUED → DOWNLOADING → COMPLETED /
 * FAILED / CANCELLED), arranca el servicio en primer plano para que
 * sobreviva al segundo plano y delega la bajada real en
 * `YoutubeDlRepository.executeDownload` (yt-dlp dentro del teléfono).
 * El progreso se escribe en Room (limitado a ~320 ms) y Dart lo lee
 * por el EventChannel de descargas. La descarga aparece en la
 * biblioteca y se reproduce local con `PlayerHost.playLocal`.
 */
class DownloadManager(
    private val context: Context,
    private val downloadDao: DownloadDao,
    private val youtubeDlRepository: YoutubeDlRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    // 5.5: incrustación de letra/metadata/portada en el archivo
    // descargado (solo audio). Ver DownloadEmbedder.
    private val embedder = DownloadEmbedder(context, youtubeDlRepository)

    val allDownloads: Flow<List<DownloadEntity>> = downloadDao.observeAllDownloads()
    val activeDownloads: Flow<List<DownloadEntity>> = downloadDao.observeActiveDownloads()

    // 5.1: suspend y la fila se inserta en Room ANTES de devolver el
    // id. Antes el upsert iba dentro del job lanzado y Dart hacía
    // bump() de refresco al instante: la re-lectura podía llegar
    // antes que la inserción y la fila nueva no aparecía en vivo.
    suspend fun enqueueDownload(config: DownloadConfig): String {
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
                config.audioFormat == AudioFormatOption.FLAC
            ) {
                "FLAC ${config.flacBitDepth}-bit"
            } else {
                config.selectedQuality.shortBadge
            },
            status = DownloadStatus.QUEUED.value,
            progress = 0f,
            statusLine = "En cola...",
            explicit = config.media.explicit,
            artistBrowseId = config.media.artistBrowseId,
            albumBrowseId = config.media.albumBrowseId,
            albumTitle = config.media.albumTitle,
            year = config.media.year
        )

        downloadDao.upsert(entity)
        startForegroundServiceSafe()

        val job = scope.launch {
            downloadDao.updateProgress(
                id = downloadId,
                status = DownloadStatus.DOWNLOADING.value,
                progress = 0f,
                eta = -1L,
                line = "Preparando flujo yt-dlp..."
            )

            // 5.5: solo audio: el fetch de letra (proveedores de la
            // app, barrido > línea > plana) y la bajada de portada
            // arrancan EN PARALELO con resolver/descargar, para no
            // frenar la ruta rápida. La incrustación espera acotado
            // al final y nunca tumba la descarga.
            val pendingEmbed = if (config.mode == DownloadMode.AUDIO &&
                config.embedMetadata
            ) {
                embedder.start(this, downloadId, config)
            } else {
                null
            }
            try {
                var lastDbUpdate = 0L
                val result = youtubeDlRepository.executeDownload(
                    downloadId = downloadId,
                    config = config
                ) { progress, etaSeconds, line ->
                    val now = System.currentTimeMillis()
                    if (now - lastDbUpdate > 320L || progress >= 99f) {
                        lastDbUpdate = now
                        // Con incrustación pendiente el 100 % no se
                        // enseña hasta marcar COMPLETED: el techo es
                        // 99 % y la incrustación se anuncia ahí.
                        val shown = if (pendingEmbed != null) {
                            minOf(progress, 99f)
                        } else {
                            progress
                        }
                        scope.launch {
                            downloadDao.updateProgress(
                                id = downloadId,
                                status = DownloadStatus.DOWNLOADING.value,
                                progress = shown,
                                eta = etaSeconds,
                                line = line.take(120)
                            )
                        }
                    }
                }

                val saved = result.getOrNull()
                if (saved != null) {
                    var finalSaved = saved
                    try {
                        if (pendingEmbed != null) {
                            downloadDao.updateProgress(
                                id = downloadId,
                                status = DownloadStatus.DOWNLOADING.value,
                                progress = 99f,
                                eta = -1L,
                                line = "Incrustando letra y portada…"
                            )
                            finalSaved = embedder.embed(
                                downloadId, config, saved, pendingEmbed
                            )
                        }
                        ensureActive()
                    } catch (e: CancellationException) {
                        // Cancelado durante la incrustación (o justo
                        // tras producir el archivo): no se publica.
                        // executeDownload ya dejó el archivo en la
                        // biblioteca, así que se borra y el registro
                        // queda CANCELLED.
                        withContext(NonCancellable) {
                            deletePublishedFile(saved)
                            downloadDao.markFailed(
                                id = downloadId,
                                status = DownloadStatus.CANCELLED.value,
                                error = null,
                                line = "Descarga cancelada"
                            )
                        }
                        return@launch
                    }
                    // 4.4: el término SÍ se loguea (antes solo se
                    // logueaban los fallos de yt-dlp: la descarga
                    // completada no dejaba ninguna línea y el registro
                    // no mostraba si terminó o no). El markCompleted
                    // dispara el Flow de Room y el canal lo publica.
                    AppLog.logAction(
                        context,
                        "descarga: completada $downloadId (${config.media.title}) -> ${finalSaved.fileName}"
                    )
                    downloadDao.markCompleted(
                        id = downloadId,
                        status = DownloadStatus.COMPLETED.value,
                        fileUri = finalSaved.uri?.toString(),
                        filePath = finalSaved.absolutePath,
                        sizeBytes = finalSaved.fileSizeBytes,
                        line = finalSaved.warning ?: "Guardado: ${finalSaved.fileName}"
                    )
                } else {
                    val error = result.exceptionOrNull()
                        ?: IllegalStateException("Error desconocido de yt-dlp")
                    // 4.4: el fallo también se loguea con su id y su
                    // motivo real (además del "yt-dlp descargar FALLO"
                    // del repositorio): el término queda en el registro
                    // y el markFailed lo publica por el canal.
                    AppLog.logAction(
                        context,
                        "descarga: FALLO $downloadId (${config.media.title}): ${error.message ?: "Error desconocido de yt-dlp"}"
                    )
                    if (error is CancellationException ||
                        error is InterruptedException
                    ) {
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
                            error = error.message
                                ?: "Error desconocido de yt-dlp",
                            line = "Falló la descarga"
                        )
                    }
                }
            } finally {
                pendingEmbed?.dispose()
                activeJobs.remove(downloadId)
            }
        }

        activeJobs[downloadId] = job
        return downloadId
    }

    /**
     * Borra el archivo ya publicado de una descarga cancelada
     * durante la incrustación (5.5): cancelada = no se publica, y
     * como `executeDownload` ya lo dejó en la biblioteca, hay que
     * retirarlo. Best-effort por URI y por ruta, como deleteRecord.
     */
    private fun deletePublishedFile(saved: DownloadedFileResult) {
        runCatching {
            saved.uri?.let { uri ->
                context.contentResolver.delete(uri, null, null)
            }
        }
        runCatching {
            saved.absolutePath?.let { path ->
                val file = File(path)
                if (file.exists()) file.delete()
            }
        }
    }

    // 5.1: suspend; el estado CANCELLED queda escrito en Room antes
    // de responder a Dart (antes era fire-and-forget y el bump() de
    // refresco leía la fila todavía como DOWNLOADING).
    suspend fun cancelDownload(downloadId: String) {
        youtubeDlRepository.cancelDownload(downloadId)
        activeJobs.remove(downloadId)?.cancel()
        downloadDao.markFailed(
            id = downloadId,
            status = DownloadStatus.CANCELLED.value,
            error = null,
            line = "Cancelado por el usuario"
        )
    }

    /**
     * Borra el registro y el archivo (si sigue ahí). El archivo vive
     * en la carpeta pública (MediaStore): se borra por su content URI
     * y, si eso no alcanza, por ruta. Best-effort: si el archivo ya
     * no existe, el registro se borra igual.
     */
    // 5.1: suspend; el registro se borra de Room ANTES de responder
    // a Dart. Antes era fire-and-forget: Dart hacía bump() al
    // instante, re-leía la fila todavía presente y la fila borrada
    // se quedaba visible hasta reiniciar.
    suspend fun deleteRecord(downloadId: String) {
        val entity = downloadDao.getById(downloadId)
        if (entity != null) {
            runCatching {
                entity.fileUri?.let { uri ->
                    context.contentResolver.delete(Uri.parse(uri), null, null)
                }
            }
            runCatching {
                entity.filePath?.let { path ->
                    val file = File(path)
                    if (file.exists()) file.delete()
                }
            }
        }
        downloadDao.deleteById(downloadId)
    }

    /**
     * Reintenta una descarga fallida o cancelada con su misma
     * configuración (modo, formato y calidad guardados en el
     * registro). Devuelve el id nuevo o null si no se puede
     * reintentar (sin registro, completada o sin origen de YouTube:
     * las importadas de la Kotlin no traen videoId).
     */
    suspend fun retryDownload(downloadId: String): String? {
        val entity = downloadDao.getById(downloadId) ?: return null
        if (entity.status != DownloadStatus.FAILED.value &&
            entity.status != DownloadStatus.CANCELLED.value
        ) return null
        if (entity.videoId.isBlank()) return null
        val config = configFromEntity(entity) ?: return null
        return enqueueDownload(config)
    }

    /** Reconstruye el DownloadConfig de un registro (para reintentar). */
    private fun configFromEntity(entity: DownloadEntity): DownloadConfig? {
        val media = djfaraon.pocoyitube.music.model.MediaItem(
            id = entity.videoId,
            title = entity.title,
            channel = entity.channel,
            durationSeconds = 0L,
            thumbnailUrl = entity.thumbnailUrl,
            webpageUrl = entity.sourceUrl,
            explicit = entity.explicit,
            artistBrowseId = entity.artistBrowseId,
            albumBrowseId = entity.albumBrowseId,
            albumTitle = entity.albumTitle,
            year = entity.year
        )
        return if (entity.mode == DownloadMode.VIDEO.name) {
            val format = runCatching {
                VideoFormatOption.valueOf(entity.formatExt)
            }.getOrDefault(VideoFormatOption.MP4)
            val quality = videoQualityFromLabel(entity.qualityLabel)
            DownloadConfig(
                media = media,
                mode = DownloadMode.VIDEO,
                videoFormat = format,
                audioFormat = AudioFormatOption.MP3,
                selectedQuality = quality,
                embedMetadata = true,
                includeSubtitles = false
            )
        } else {
            val format = runCatching {
                AudioFormatOption.valueOf(entity.formatExt)
            }.getOrDefault(AudioFormatOption.MP3)
            val quality = audioQualityFromLabel(entity.qualityLabel)
            val flacBits = Regex("""FLAC (\d+)-bit""")
                .find(entity.qualityLabel)?.groupValues?.getOrNull(1)
                ?.toIntOrNull() ?: 16
            DownloadConfig(
                media = media,
                mode = DownloadMode.AUDIO,
                videoFormat = VideoFormatOption.MP4,
                audioFormat = format,
                selectedQuality = quality,
                embedMetadata = true,
                includeSubtitles = false,
                flacBitDepth = flacBits
            )
        }
    }

    private fun audioQualityFromLabel(label: String): QualityOption {
        val bitrate = when {
            label.contains("320") -> "320K"
            label.contains("256") -> "256K"
            label.contains("192") -> "192K"
            label.contains("128") -> "128K"
            else -> "320K"
        }
        return defaultAudioQualities()
            .firstOrNull { it.audioBitrate == bitrate }
            ?: defaultAudioQualities().first()
    }

    private fun videoQualityFromLabel(label: String): QualityOption {
        val height = when {
            label.contains("2160") || label == "4K" -> 2160
            label.contains("1440") || label == "2K" -> 1440
            label.contains("1080") -> 1080
            label.contains("720") -> 720
            label.contains("480") -> 480
            label.contains("360") -> 360
            else -> null
        }
        return defaultVideoQualities()
            .firstOrNull { it.heightLimit == height }
            ?: defaultVideoQualities().first()
    }

    /**
     * Red de seguridad al abrir la app: las descargas que quedaron
     * QUEUED/DOWNLOADING cuando el proceso murió (cierre, RAM) ya no
     * tienen trabajo vivo; se marcan FAILED para que no se queden
     * "descargando" para siempre. La app que se abre no tiene
     * descargas en vuelo todavía (el servicio muere con el proceso y
     * no se reinicia solo: START_NOT_STICKY).
     */
    suspend fun markStaleActiveAsFailed() {
        val stale = downloadDao.observeActiveDownloads().first()
        for (entity in stale) {
            downloadDao.markFailed(
                id = entity.id,
                status = DownloadStatus.FAILED.value,
                error = "Se interrumpió al cerrar la app",
                line = "Descarga interrumpida"
            )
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
