package djfaraon.pocoyitube.music.data

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import djfaraon.pocoyitube.music.LiquidDropApp
import djfaraon.pocoyitube.music.data.ytdlp.DownloadedFileResult
import djfaraon.pocoyitube.music.data.ytdlp.YoutubeDlRepository
import djfaraon.pocoyitube.music.model.DownloadConfig
import djfaraon.pocoyitube.music.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Incrustación en el archivo descargado (5.5): letra + título /
 * artista / álbum / año + portada, en las DOS rutas de descarga
 * (rápida nativa y respaldo yt-dlp), porque ambas convergen en
 * `DownloadManager` con el `DownloadedFileResult` ya producido.
 *
 * La letra sale de los proveedores que ya usa la app
 * (`YoutubeDlRepository.fetchLyrics`: lrc.red, LRCLIB, Unison,
 * YouTube Music, InnerTubeX), que ya rankea barrido (palabra/sílaba)
 * > sincronizada por línea > plana y no inventa tiempos. Aquí solo
 * se formatea ese resultado tal cual:
 * - barrido: LRC mejorado `[mm:ss.mmm]<mm:ss.mmm>palabra`, con
 *   stamps por sílaba concatenados sin espacios dentro de la
 *   palabra cuando el proveedor trae sílabas;
 * - por línea: LRC `[mm:ss.mmm]texto`;
 * - plana: texto plano.
 * La vocal de fondo va entre paréntesis al final de su línea, sin
 * timing inventado. Si ningún proveedor tiene letra, no se incrusta
 * ninguna y la descarga baja normal: la letra NUNCA tumba una
 * descarga (cualquier fallo aquí publica el archivo original y se
 * loguea el motivo).
 *
 * El fetch de letra y la bajada de portada arrancan en paralelo con
 * resolver/descargar ([start], desde `DownloadManager` antes de
 * `executeDownload`) para no frenar la ruta rápida; al incrustar se
 * espera acotado (~8 s portada, ~15 s letra en total).
 *
 * Como `executeDownload` ya publicó el archivo (MediaStore / carpeta
 * SAF / ruta), la incrustación trabaja sobre una copia staging con
 * la misma extensión y, solo si ffmpeg produce un archivo válido,
 * reescribe el mismo URI publicado antes de que `DownloadManager`
 * marque COMPLETED. Si se cancela durante la incrustación, no se
 * reescribe nada y `DownloadManager` borra lo publicado.
 */
class DownloadEmbedder(
    private val context: Context,
    private val repository: YoutubeDlRepository
) {

    /** Trabajo en paralelo (letra + portada) de una descarga. */
    class Pending internal constructor(
        val stagingDir: File,
        val lyrics: Deferred<YoutubeDlRepository.LyricsResult?>,
        val cover: Deferred<File?>
    ) {
        private val disposed = AtomicBoolean(false)

        /** Cancela lo pendiente y borra el staging. Idempotente. */
        fun dispose() {
            if (!disposed.compareAndSet(false, true)) return
            lyrics.cancel()
            cover.cancel()
            runCatching { stagingDir.deleteRecursively() }
        }
    }

    // Binario ffmpeg ya localizado (misma búsqueda que el
    // repositorio: libffmpeg.so nativo o árbol extraído).
    @Volatile
    private var cachedFfmpegBinary: File? = null

    /**
     * Arranca letra y portada en paralelo. No bloquea: devuelve al
     * instante y el llamador sigue con la descarga.
     */
    fun start(
        scope: CoroutineScope,
        downloadId: String,
        config: DownloadConfig
    ): Pending {
        val base = context.getExternalFilesDir("staging") ?: context.cacheDir
        val stagingDir = File(base, "embed-$downloadId")
        runCatching {
            if (stagingDir.exists()) stagingDir.deleteRecursively()
            stagingDir.mkdirs()
        }
        // videoId solo si parece ID de YouTube de 11 caracteres; si
        // no, vacío: los proveedores por título/artista (lrc.red,
        // LRCLIB, Unison) igual trabajan y los de videoId fallan
        // solos sin ensuciar la búsqueda.
        val videoId = config.media.id.takeIf { YOUTUBE_ID.matches(it) }.orEmpty()
        val artist = cleanArtist(config.media.channel)
        val durationMs = config.media.durationSeconds.coerceAtLeast(0L) * 1000L
        val lyrics = scope.async(Dispatchers.IO) {
            try {
                repository.fetchLyrics(
                    videoId, config.media.title, artist, durationMs
                ).getOrNull()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                AppLog.logAction(
                    context,
                    "incrustar: letra FALLO $downloadId: ${t.message}"
                )
                null
            }
        }
        val parentJob = scope.coroutineContext.job
        val cover = scope.async(Dispatchers.IO) {
            downloadCover(
                config.media.thumbnailUrl,
                File(stagingDir, "portada.raw"),
                parentJob
            )
        }
        AppLog.logAction(
            context,
            "incrustar: letra y portada en paralelo $downloadId " +
                "(videoId=${videoId.ifBlank { "sin-id" }})"
        )
        return Pending(stagingDir, lyrics, cover)
    }

    /**
     * Incrusta sobre el archivo ya producido y devuelve el resultado
     * (con el tamaño nuevo si se reescribió). Ante cualquier fallo
     * devuelve [saved] tal cual: la descarga no falla por esto. Solo
     * propaga [CancellationException] (cancelación del usuario).
     */
    suspend fun embed(
        downloadId: String,
        config: DownloadConfig,
        saved: DownloadedFileResult,
        pending: Pending
    ): DownloadedFileResult {
        try {
            return embedOrThrow(downloadId, config, saved, pending)
        } catch (e: CancellationException) {
            AppLog.logAction(
                context,
                "incrustar: cancelado $downloadId; no se publica nada nuevo"
            )
            throw e
        } catch (t: Throwable) {
            AppLog.logAction(
                context,
                "incrustar: FALLO $downloadId (${t.message}); " +
                    "se publica el archivo original"
            )
            return saved
        } finally {
            pending.dispose()
        }
    }

    private suspend fun embedOrThrow(
        downloadId: String,
        config: DownloadConfig,
        saved: DownloadedFileResult,
        pending: Pending
    ): DownloadedFileResult {
        val ext = saved.fileName.substringAfterLast('.', "")
            .lowercase(Locale.ROOT)
        if (ext !in AUDIO_EXTS) {
            error("formato .$ext sin incrustación")
        }
        currentCoroutineContext().ensureActive()

        // Espera acotada: portada ~8 s y letra hasta ~15 s en total
        // desde aquí (ambas llevan corriendo desde el arranque de la
        // descarga, así que normalmente ya llegaron).
        val waitStarted = System.currentTimeMillis()
        val coverRaw = withTimeoutOrNull(COVER_WAIT_MS) { pending.cover.await() }
        val lyricsRemaining = LYRICS_WAIT_MS -
            (System.currentTimeMillis() - waitStarted)
        val lyricsResult = if (lyricsRemaining > 0) {
            withTimeoutOrNull(lyricsRemaining) { pending.lyrics.await() }
        } else {
            null
        }
        currentCoroutineContext().ensureActive()

        val formatted = lyricsResult?.let { formatLyrics(it.lines) }
        // Un argumento de execve no puede pasar de ~128 KB: una letra
        // gigante se salta (se incrusta el resto) antes que tumbar
        // toda la incrustación con E2BIG.
        val lyricsText = formatted?.text?.takeIf {
            it.toByteArray(Charsets.UTF_8).size <= MAX_LYRICS_BYTES
        }
        if (formatted != null && lyricsText == null) {
            AppLog.logAction(
                context,
                "incrustar: letra demasiado grande $downloadId; " +
                    "se incrusta sin letra"
            )
        }
        AppLog.logAction(
            context,
            if (lyricsResult != null && lyricsText != null) {
                "incrustar: letra de ${lyricsResult.source} " +
                    "(${formatted?.kind}, ${lyricsResult.lines.size} líneas) $downloadId"
            } else {
                "incrustar: sin letra de ningún proveedor $downloadId; " +
                    "baja sin letra"
            }
        )

        // Copia staging del archivo producido, misma extensión.
        val original = File(pending.stagingDir, "original.$ext")
        copyPublishedTo(saved, original)
        if (original.length() == 0L) error("copia del original vacía")
        if (saved.fileSizeBytes > 0 && original.length() != saved.fileSizeBytes) {
            error(
                "copia incompleta: ${original.length()} de " +
                    "${saved.fileSizeBytes} bytes"
            )
        }
        currentCoroutineContext().ensureActive()

        // Portada normalizada a JPEG máx. 1024. Si no baja o no
        // normaliza, se sigue sin portada nueva (y en no-Opus se
        // preserva la que ya traiga el archivo, p. ej. de yt-dlp).
        var coverJpeg = coverRaw
            ?.takeIf { it.isFile && it.length() > 0 }
            ?.let { normalizeCover(it, pending.stagingDir, 1024, 3) }
        if (coverRaw != null && coverJpeg == null) {
            AppLog.logAction(
                context,
                "incrustar: portada no normalizó $downloadId; sigue sin ella"
            )
        }
        if (ext == "opus" && coverJpeg != null &&
            coverJpeg.length() > MAX_OPUS_COVER_BYTES
        ) {
            // En Opus la portada viaja como argumento
            // METADATA_BLOCK_PICTURE en base64: tiene que caber en
            // un argumento de execve (~128 KB). Se re-normaliza más
            // chica (sigue ≤1024) hasta que quepa.
            coverJpeg = shrinkCoverForOpus(coverRaw!!, pending.stagingDir)
            if (coverJpeg == null) {
                AppLog.logAction(
                    context,
                    "incrustar: portada Opus demasiado grande $downloadId; " +
                        "sigue sin ella"
                )
            }
        }
        currentCoroutineContext().ensureActive()

        val embedded = File(pending.stagingDir, "incrustado.$ext")
        val args = buildEmbedArgs(
            ext = ext,
            config = config,
            original = original,
            embedded = embedded,
            coverJpeg = coverJpeg,
            lyricsText = lyricsText
        )
        if (!runFfmpeg(args, "incrustar $downloadId")) {
            error("ffmpeg no incrustó (ver registro)")
        }
        if (!embedded.isFile || embedded.length() == 0L) {
            error("ffmpeg no produjo el archivo incrustado")
        }
        // El audio va en copia: el resultado no puede encogerse a la
        // mitad. Si pasa, algo salió mal y se publica el original.
        if (embedded.length() < original.length() / 2) {
            error(
                "incrustado sospechosamente chico: ${embedded.length()} " +
                    "de ${original.length()} bytes"
            )
        }

        // Reescribir el URI publicado solo con el incrustado ya
        // validado, y nunca si se canceló por el camino.
        currentCoroutineContext().ensureActive()
        try {
            writeBack(saved, embedded)
            val writtenSize = publishedSize(saved)
            if (writtenSize != null && writtenSize != embedded.length()) {
                error(
                    "reescritura incompleta: $writtenSize de " +
                        "${embedded.length()} bytes"
                )
            }
        } catch (e: CancellationException) {
            // Cancelado a mitad de reescritura: DownloadManager
            // borra lo publicado, no se intenta restaurar.
            throw e
        } catch (t: Throwable) {
            // La reescritura pudo dejar el publicado a medias: se
            // intenta restaurar el original antes de rendirse.
            AppLog.logAction(
                context,
                "incrustar: reescritura FALLO $downloadId (${t.message}); " +
                    "restaurando el original"
            )
            runCatching { writeBack(saved, original) }
                .onFailure {
                    AppLog.logAction(
                        context,
                        "incrustar: restauración FALLO $downloadId " +
                            "(${it.message}); el publicado puede quedar a medias"
                    )
                }
            return saved
        }
        AppLog.logAction(
            context,
            "incrustar: OK $downloadId .$ext " +
                "letra=${if (lyricsText != null) formatted?.kind else "sin letra"} " +
                "portada=${if (coverJpeg != null) "sí" else "no"} " +
                "${original.length()} -> ${embedded.length()} bytes"
        )
        return saved.copy(fileSizeBytes = embedded.length())
    }

    /**
     * Argumentos ffmpeg de la incrustación. Audio siempre en copia
     * (sin recodificar). Portada: stream attached_pic en
     * MP3/M4A/FLAC; en Opus, que no admite stream de imagen,
     * METADATA_BLOCK_PICTURE. Sin portada nueva y no-Opus:
     * `-map 0:v?` preserva la imagen que ya traiga el archivo.
     */
    private fun buildEmbedArgs(
        ext: String,
        config: DownloadConfig,
        original: File,
        embedded: File,
        coverJpeg: File?,
        lyricsText: String?
    ): List<String> {
        val args = mutableListOf("-y", "-i", original.absolutePath)
        val useCoverStream = coverJpeg != null && ext != "opus"
        if (useCoverStream) {
            args += listOf("-i", coverJpeg!!.absolutePath)
        }
        args += listOf("-map", "0:a")
        when {
            useCoverStream -> args += listOf("-map", "1:v")
            ext != "opus" -> args += listOf("-map", "0:v?")
        }
        args += listOf("-c:a", "copy")
        if (ext != "opus") {
            args += listOf(
                "-c:v", "mjpeg",
                "-disposition:v", "attached_pic"
            )
        }
        // Fuera la metadata que traiga la fuente; solo la nuestra.
        args += listOf("-map_metadata", "-1")
        val metadata = mutableListOf<Pair<String, String>>()
        config.media.title.trim().takeIf { it.isNotEmpty() }
            ?.let { metadata += "title" to it }
        cleanArtist(config.media.channel).takeIf { it.isNotEmpty() }
            ?.let { metadata += "artist" to it }
        config.media.albumTitle?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { metadata += "album" to it }
        config.media.year?.takeIf { it in 1000..9999 }
            ?.let { metadata += "date" to it.toString() }
        if (lyricsText != null) {
            val key = if (ext == "flac" || ext == "opus") "LYRICS" else "lyrics"
            metadata += key to lyricsText
        }
        if (ext == "opus" && coverJpeg != null) {
            opusPictureBlock(coverJpeg)?.let {
                metadata += "METADATA_BLOCK_PICTURE" to it
            }
        }
        for ((key, value) in metadata) {
            args += listOf("-metadata", "$key=$value")
        }
        if (ext == "mp3") {
            args += listOf("-id3v2_version", "3", "-write_id3v1", "0")
        }
        args += embedded.absolutePath
        return args
    }

    /**
     * Bloque FLAC picture (tipo 3 = portada frontal, MIME
     * image/jpeg, dimensiones reales del JPEG normalizado) en
     * base64 sin saltos, para METADATA_BLOCK_PICTURE de Opus.
     */
    private fun opusPictureBlock(jpeg: File): String? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(jpeg.absolutePath, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) return null
        val image = jpeg.readBytes()
        val mime = "image/jpeg".toByteArray(Charsets.US_ASCII)
        val out = ByteArrayOutputStream()
        fun u32(value: Int) {
            out.write(value ushr 24)
            out.write(value ushr 16)
            out.write(value ushr 8)
            out.write(value)
        }
        u32(3) // picture type: cover (front)
        u32(mime.size)
        out.write(mime)
        u32(0) // descripción vacía
        u32(width)
        u32(height)
        u32(24) // profundidad de color
        u32(0) // colores indexados (JPEG: 0)
        u32(image.size)
        out.write(image)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private data class FormattedLyrics(val text: String, val kind: String)

    /**
     * Formatea la letra del proveedor tal cual, sin inventar
     * tiempos: barrido si alguna línea trae palabras, LRC por línea
     * si hay timing de línea, texto plano si no hay timing.
     */
    private fun formatLyrics(
        lines: List<YoutubeDlRepository.LyricLine>
    ): FormattedLyrics? {
        val usable = lines.filter {
            it.text.isNotBlank() || !it.background.isNullOrBlank()
        }
        if (usable.isEmpty()) return null
        val hasWords = usable.any { line ->
            line.words.any { it.text.isNotBlank() }
        }
        val hasLineTiming = usable.any { it.startMs > 0 }
        val text = when {
            hasWords -> usable.joinToString("\n") { line ->
                val words = line.words.filter { it.text.isNotBlank() }
                val body = if (words.isEmpty()) {
                    // Línea sin palabras dentro de una letra con
                    // barrido (p. ej. el prefijo fusionado): solo
                    // stamp de línea + texto, sin inventar palabras.
                    line.text.trim()
                } else {
                    words.joinToString(" ") { word ->
                        val syllables = word.syllables
                            .filter { it.text.isNotBlank() }
                        if (syllables.isEmpty()) {
                            "<${stamp(word.startMs)}>${word.text.trim()}"
                        } else {
                            // Sílabas pegadas sin espacios dentro de
                            // la palabra, cada una con su stamp.
                            syllables.joinToString("") { syllable ->
                                "<${stamp(syllable.startMs)}>" +
                                    syllable.text.trim()
                            }
                        }
                    }
                }
                "[${stamp(line.startMs)}]" + withBackground(body, line.background)
            }
            hasLineTiming -> usable.joinToString("\n") { line ->
                "[${stamp(line.startMs)}]" +
                    withBackground(line.text.trim(), line.background)
            }
            else -> usable.joinToString("\n") { line ->
                withBackground(line.text.trim(), line.background)
            }
        }
        val kind = when {
            hasWords -> "barrido"
            hasLineTiming -> "sincronizada por línea"
            else -> "plana"
        }
        return FormattedLyrics(text, kind)
    }

    /** Vocal de fondo entre paréntesis al final, sin timing propio. */
    private fun withBackground(body: String, background: String?): String {
        val bg = background?.trim().orEmpty()
        if (bg.isEmpty()) return body
        val wrapped = if (bg.startsWith("(") && bg.endsWith(")")) bg else "($bg)"
        if (body.isEmpty()) return wrapped
        if (body.endsWith(wrapped)) return body
        return "$body $wrapped"
    }

    /** mm:ss.mmm con los ms exactos del proveedor. */
    private fun stamp(ms: Long): String {
        val total = ms.coerceAtLeast(0L)
        return String.format(
            Locale.US,
            "%02d:%02d.%03d",
            total / 60_000,
            (total / 1_000) % 60,
            total % 1_000
        )
    }

    /** "Artista - Topic" es el canal; el artista es "Artista". */
    private fun cleanArtist(channel: String): String =
        channel.trim()
            .removeSuffix(" - Topic")
            .removeSuffix(" – Topic")
            .trim()

    /** Baja la portada (tope de tamaño y timeouts cortos). */
    private fun downloadCover(url: String, target: File, job: Job): File? {
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return null
        }
        return try {
            val connection = (URL(url).openConnection() as HttpURLConnection)
                .apply {
                    connectTimeout = 5_000
                    readTimeout = 8_000
                    instanceFollowRedirects = true
                    setRequestProperty(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 " +
                            "(KHTML, like Gecko) Chrome/141.0.0.0 Mobile Safari/537.36"
                    )
                }
            try {
                if (connection.responseCode !in 200..299) {
                    AppLog.logAction(
                        context,
                        "incrustar: portada HTTP ${connection.responseCode}"
                    )
                    return null
                }
                var total = 0L
                connection.inputStream.use { input ->
                    target.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            if (!job.isActive) return null
                            val read = input.read(buffer)
                            if (read <= 0) break
                            total += read
                            if (total > MAX_COVER_DOWNLOAD_BYTES) {
                                AppLog.logAction(
                                    context,
                                    "incrustar: portada demasiado grande; se salta"
                                )
                                return null
                            }
                            out.write(buffer, 0, read)
                        }
                    }
                }
            } finally {
                connection.disconnect()
            }
            target.takeIf { it.isFile && it.length() > 0 }
        } catch (t: Throwable) {
            AppLog.logAction(context, "incrustar: portada FALLO: ${t.message}")
            null
        }
    }

    /** Normaliza la portada a JPEG de máx. [maxDim] px por lado. */
    private suspend fun normalizeCover(
        raw: File,
        stagingDir: File,
        maxDim: Int,
        quality: Int
    ): File? {
        val out = File(stagingDir, "portada-$maxDim.jpg")
        val ok = runFfmpeg(
            listOf(
                "-y", "-i", raw.absolutePath,
                "-frames:v", "1",
                "-vf",
                "scale=min($maxDim\\,iw):min($maxDim\\,ih)" +
                    ":force_original_aspect_ratio=decrease",
                "-c:v", "mjpeg", "-q:v", quality.toString(),
                out.absolutePath
            ),
            "portada"
        )
        return out.takeIf { ok && it.isFile && it.length() > 0 }
    }

    /** Re-normaliza la portada Opus hasta que quepa en un argumento. */
    private suspend fun shrinkCoverForOpus(
        raw: File,
        stagingDir: File
    ): File? {
        for ((maxDim, quality) in listOf(768 to 6, 512 to 7, 384 to 8)) {
            val candidate = normalizeCover(raw, stagingDir, maxDim, quality)
            if (candidate != null &&
                candidate.length() <= MAX_OPUS_COVER_BYTES
            ) {
                return candidate
            }
        }
        return null
    }

    /** Copia el archivo publicado a [target] (staging). */
    private suspend fun copyPublishedTo(saved: DownloadedFileResult, target: File) {
        withContext(Dispatchers.IO) {
            val uri = saved.uri
            val input = when {
                uri != null && uri.scheme == "file" ->
                    File(uri.path ?: error("URI de archivo sin ruta"))
                        .inputStream()
                uri != null ->
                    context.contentResolver.openInputStream(uri)
                        ?: error("no se pudo leer el archivo publicado")
                saved.absolutePath != null ->
                    File(saved.absolutePath).takeIf { it.isFile }
                        ?.inputStream()
                        ?: error("archivo publicado no encontrado")
                else -> error("descarga sin URI ni ruta")
            }
            input.use { source ->
                target.outputStream().use { out -> source.copyTo(out) }
            }
        }
    }

    /**
     * Reescribe el URI publicado con [source]. "wt" trunca; si el
     * proveedor no lo acepta se cae a "w" y el tamaño final se
     * verifica fuera (un resto del archivo viejo se detecta ahí).
     */
    private suspend fun writeBack(saved: DownloadedFileResult, source: File) {
        val uri = saved.uri
        withContext(Dispatchers.IO) {
            val out = when {
                uri != null && uri.scheme == "file" ->
                    File(uri.path ?: error("URI de archivo sin ruta"))
                        .outputStream()
                uri != null ->
                    runCatching {
                        context.contentResolver.openOutputStream(uri, "wt")
                    }.getOrNull()
                        ?: context.contentResolver.openOutputStream(uri, "w")
                        ?: error("no se pudo reescribir el archivo publicado")
                saved.absolutePath != null ->
                    File(saved.absolutePath).outputStream()
                else -> error("descarga sin URI ni ruta")
            }
            out.use { target ->
                source.inputStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        // Cancelación entre bloques: si el usuario
                        // canceló, se corta y DownloadManager borra
                        // lo publicado en vez de dejarlo a medias.
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read <= 0) break
                        target.write(buffer, 0, read)
                    }
                    target.flush()
                }
            }
        }
    }

    /** Tamaño real del publicado, o null si no se puede saber. */
    private fun publishedSize(saved: DownloadedFileResult): Long? {
        val uri = saved.uri ?: return saved.absolutePath
            ?.let { File(it).takeIf { f -> f.isFile }?.length() }
        if (uri.scheme == "file") {
            return uri.path?.let { File(it).takeIf { f -> f.isFile }?.length() }
        }
        return runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
                fd.statSize.takeIf { it >= 0 }
            }
        }.getOrNull()
    }

    /**
     * Corre el ffmpeg que ya trae la app como proceso directo.
     * Devuelve false ante cualquier fallo (logueado); solo propaga
     * la cancelación del usuario. Timeout amplio: es remux en copia,
     * pero un ffmpeg colgado no debe colgar la descarga.
     */
    @OptIn(InternalCoroutinesApi::class)
    private suspend fun runFfmpeg(args: List<String>, label: String): Boolean {
        var binary = findFfmpegBinary()
        if (binary == null) {
            // Primera vez: el binario se extrae al inicializar el
            // motor. Espera acotada y reintento, como el repositorio.
            runCatching {
                withTimeoutOrNull(20_000) { LiquidDropApp.awaitEngineReady() }
            }.onFailure {
                if (it is CancellationException) throw it
            }
            binary = findFfmpegBinary()
        }
        if (binary == null) {
            AppLog.logAction(context, "incrustar: ffmpeg no localizado ($label)")
            return false
        }
        val parentJob = currentCoroutineContext().job
        return try {
            withTimeout(FFMPEG_TIMEOUT_MS) {
                val innerJob = currentCoroutineContext().job
                withContext(Dispatchers.IO) {
                    val builder = ProcessBuilder(
                        listOf(binary.absolutePath) + args
                    ).redirectErrorStream(true)
                    builder.environment()["LD_LIBRARY_PATH"] =
                        libraryPath(binary)
                    val process = builder.start()
                    // Cancelación (usuario o timeout) mata el proceso:
                    // sin esto la lectura bloqueante no se entera.
                    // invokeOnCancellation es de CancellableContinuation,
                    // no de Job; en Job el equivalente es
                    // invokeOnCompletion(onCancelling = true), que se
                    // dispara al empezar a cancelar (no al completar,
                    // cuando la lectura bloqueante ya habría colgado
                    // el timeout) y devuelve el DisposableHandle.
                    val killer = innerJob.invokeOnCompletion(
                        onCancelling = true
                    ) { cause ->
                        if (cause is CancellationException) {
                            runCatching { process.destroy() }
                        }
                    }
                    try {
                        val tail = StringBuilder()
                        process.inputStream.bufferedReader().useLines { lines ->
                            for (line in lines) {
                                if (tail.length > 4000) {
                                    tail.delete(0, tail.length - 2000)
                                }
                                tail.append(line).append('\n')
                            }
                        }
                        val exit = process.waitFor()
                        if (exit != 0) {
                            AppLog.logAction(
                                context,
                                "incrustar: ffmpeg salió con código $exit " +
                                    "($label): ${tail.takeLast(400)}"
                            )
                            false
                        } else {
                            true
                        }
                    } finally {
                        killer.dispose()
                        runCatching { process.destroy() }
                    }
                }
            }
        } catch (e: TimeoutCancellationException) {
            if (parentJob.isCancelled) throw CancellationException(e.message)
            AppLog.logAction(context, "incrustar: ffmpeg timeout ($label)")
            false
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            // P. ej. el proceso no arranca (binario no ejecutable,
            // argumento demasiado grande): false y el llamador
            // decide (sin portada o publicar el original).
            AppLog.logAction(
                context,
                "incrustar: ffmpeg no corrió ($label): ${t.message}"
            )
            false
        }
    }

    /** Misma localización del binario que usa el repositorio. */
    private fun findFfmpegBinary(): File? {
        cachedFfmpegBinary?.takeIf { it.exists() }?.let { return it }
        val candidates = mutableListOf<File>()
        context.applicationInfo.nativeLibraryDir
            ?.takeIf { it.isNotBlank() }
            ?.let { candidates += File(it, "libffmpeg.so") }
        val extracted = File(context.noBackupFilesDir, "youtubedl-android")
        if (extracted.isDirectory) {
            extracted.walkTopDown().maxDepth(6)
                .filter {
                    it.isFile && (it.name == "ffmpeg" || it.name == "libffmpeg.so")
                }
                .sortedByDescending { it.absolutePath.contains("ffmpeg") }
                .forEach { candidates += it }
        }
        val found = candidates.firstOrNull { it.isFile && it.length() > 0 }
        if (found != null) {
            runCatching { found.setExecutable(true) }
            cachedFfmpegBinary = found
        }
        return found
    }

    /** LD_LIBRARY_PATH del paquete extraído + nativas (como el repo). */
    private fun libraryPath(binary: File): String {
        val libDirs = mutableListOf<String>()
        context.applicationInfo.nativeLibraryDir?.let { libDirs += it }
        val packages = File(context.noBackupFilesDir, "youtubedl-android/packages")
        packages.listFiles()?.forEach { pkg ->
            File(pkg, "usr/lib").takeIf { it.isDirectory }
                ?.let { libDirs += it.absolutePath }
            File(pkg, "lib").takeIf { it.isDirectory }
                ?.let { libDirs += it.absolutePath }
        }
        binary.parentFile?.let { libDirs += it.absolutePath }
        return libDirs.distinct().joinToString(":")
    }

    private companion object {
        val YOUTUBE_ID = Regex("[A-Za-z0-9_-]{11}")
        val AUDIO_EXTS = setOf("mp3", "m4a", "flac", "opus")
        const val COVER_WAIT_MS = 8_000L
        const val LYRICS_WAIT_MS = 15_000L
        const val FFMPEG_TIMEOUT_MS = 180_000L
        const val MAX_COVER_DOWNLOAD_BYTES = 10L * 1024 * 1024
        const val MAX_LYRICS_BYTES = 100_000

        // Base64 de 95 KB ≈ 127 KB, bajo el límite de ~128 KB por
        // argumento de execve.
        const val MAX_OPUS_COVER_BYTES = 95_000L
    }
}
