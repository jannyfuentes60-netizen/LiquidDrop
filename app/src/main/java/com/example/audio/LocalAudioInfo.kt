package com.example.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.spatializer.Spatializer
import java.io.File
import java.io.FileInputStream

// Hoja "Audio info" (v1.12.0, Mornye: lib/widgets/audio_info_sheet
// .dart, lib/widgets/audio_route_info.dart, lib/services/
// player_metadata_controller.dart). Porta la lógica de Mornye a
// Kotlin con los datos REALES de la app y del sistema. Lo que no se
// puede saber se muestra como "Unavailable" con la misma nota de
// Mornye (el códec Bluetooth: Android no lo reporta a las apps; se
// ve en los ajustes de Bluetooth del teléfono).

/** Una fila de la hoja: etiqueta + valor + detalle opcional. */
data class AudioInfoRow(val label: String, val value: String, val detail: String? = null)

/** Una sección de la hoja: título + filas. */
data class AudioInfoSection(val title: String, val rows: List<AudioInfoRow>)

/** Toda la hoja de Audio info de un archivo local. */
data class LocalAudioInfo(
    /** "MP3 · 44.1 kHz · 160 kbps" (pastilla del reproductor). */
    val qualityLabel: String,
    val sections: List<AudioInfoSection>,
    /** Texto del "Copy report" (Mornye: qualityLabel + secciones). */
    val reportText: String,
    /** true si el archivo se puede analizar (existe y no es URL). */
    val analyzable: Boolean,
    val filePath: String
)

/**
 * Carga la info real de un archivo local (ruta, file:// o
 * content://). Devuelve null si no es un archivo legible.
 * Se llama desde Dispatchers.IO (MediaExtractor + disco).
 */
fun loadLocalAudioInfo(context: Context, uri: String): LocalAudioInfo? {
    val file = resolveFile(context, uri) ?: return null
    if (!file.exists()) return null
    val path = file.absolutePath

    // -- Metadatos del stream (MediaExtractor, como Mornye) ---------
    var mime: String? = null
    var sampleRate = 0
    var channels = 0
    var bitrate = 0
    var durationMs = 0L
    var bitDepth = 0
    runCatching {
        val extractor = MediaExtractor()
        extractor.setDataSource(path)
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val m = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (!m.startsWith("audio/")) continue
            mime = m
            sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            bitrate = runCatching { format.getInteger(MediaFormat.KEY_BIT_RATE) }.getOrNull() ?: 0
            durationMs = runCatching { format.getLong(MediaFormat.KEY_DURATION) }.getOrNull()?.div(1000) ?: 0L
            break
        }
        extractor.release()
    }
    if (mime == null) return null

    // Bit depth real: FLAC (STREAMINFO) y WAV (chunk fmt); en el resto
    // MediaExtractor no lo da y queda 0 (Mornye igual: solo lo muestra
    // si lo sabe).
    bitDepth = readBitDepth(file, mime)

    // ReplayGain: tags ID3v2 TXXX (MP3) y comentarios Vorbis (FLAC/OGG).
    val replayGain = readReplayGain(file, mime)

    // -- Formato / calidad (Mornye: qualityLabel) --------------------
    val formatName = formatLabel(mime, file.name)
    val isLossless = mime in setOf("audio/flac", "audio/x-wav", "audio/wav", "audio/alac")
    val quality = when {
        isLossless && bitDepth >= 24 -> "Sin pérdida (Hi-Res)"
        isLossless -> "Sin pérdida"
        else -> "Con pérdida"
    }
    val sampleRateLabel = if (sampleRate > 0) formatSampleRate(sampleRate) else "—"
    val bitrateKbps = if (bitrate > 0) bitrate / 1000 else 0
    val qualityLabel = buildString {
        append(formatName)
        if (bitDepth > 0) append(" · $bitDepth-bit")
        if (sampleRate > 0) append(" · $sampleRateLabel")
        if (bitDepth == 0 && bitrateKbps > 0) append(" · $bitrateKbps kbps")
    }

    // -- Source file ---------------------------------------------------
    val fileSize = file.length()
    val pcmBitrateKbps = if (sampleRate > 0 && channels > 0) {
        sampleRate * (if (bitDepth > 0) bitDepth else 16) * channels / 1000
    } else 0
    val compressionPct = if (pcmBitrateKbps > 0 && bitrateKbps > 0) {
        (bitrateKbps.toDouble() / pcmBitrateKbps * 100).toInt()
    } else null
    val location = locationLabel(context, uri, file)
    val sourceRows = listOfNotNull(
        AudioInfoRow("Calidad", quality),
        AudioInfoRow("Formato", formatName),
        AudioInfoRow("Códec", "$formatName · $mime"),
        AudioInfoRow("Sample rate", sampleRateLabel),
        if (bitDepth > 0) AudioInfoRow("Bit depth", "$bitDepth-bit") else null,
        AudioInfoRow("Canales", if (channels == 1) "Mono" else if (channels == 2) "Stereo" else "$channels canales"),
        if (bitrateKbps > 0) AudioInfoRow("Tasa de bits", "$bitrateKbps kbps") else null,
        AudioInfoRow("Duración", formatDuration(durationMs)),
        AudioInfoRow("File size", formatFileSize(fileSize)),
        if (compressionPct != null) AudioInfoRow("Compression", "$compressionPct% del tamaño sin comprimir") else null,
        AudioInfoRow("Location", location.first, location.second)
    )

    // -- Signal --------------------------------------------------------
    val nyquist = if (sampleRate > 0) sampleRate / 2.0 else 0.0
    val signalRows = listOfNotNull(
        if (isLossless) AudioInfoRow("PCM rate", "$sampleRateLabel · $bitDepth-bit") else null,
        if (nyquist > 0) AudioInfoRow(
            "Frequency range",
            "Up to ${formatKhz(nyquist)} kHz (Nyquist)"
        ) else null,
        if (bitDepth > 0) AudioInfoRow(
            "Dynamic range",
            "%.1f dB".format(bitDepth * 6.02)
        ) else null
    )

    // -- Loudness ------------------------------------------------------
    val loudnessRows = listOf(
        AudioInfoRow("Track gain", replayGain?.first ?: "No ReplayGain tags"),
        AudioInfoRow("Track peak", replayGain?.second ?: "No ReplayGain tags"),
        AudioInfoRow("Normalización de volumen", "Desactivado")
    )

    // -- Processing ----------------------------------------------------
    val decoder = realDecoderName(mime)
    val processingRows = listOf(
        AudioInfoRow("Reproductor", "PocoyiTUBE Music"),
        AudioInfoRow("Signal path", "System mixer"),
        AudioInfoRow("Decoder", decoder),
        AudioInfoRow("Equalizer", "Desactivado"),
        AudioInfoRow("AutoMix", "Desactivado"),
        AudioInfoRow("Tempo", "1.00x (normal)")
    )

    // -- Output (hechos reales del sistema) ---------------------------
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val mixerRate = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)
        ?.toIntOrNull() ?: 48000
    val framesPerBuffer = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)
        ?.toIntOrNull() ?: 256
    val bufferMs = framesPerBuffer.toDouble() / mixerRate * 1000
    val outputDevice = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        .firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
        ?.let { "Bluetooth · ${it.productName}" }
        ?: audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            ?.let { "Altavoz del teléfono" }
        ?: "Teléfono"
    val deviceRates = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        .firstOrNull()?.sampleRates?.takeIf { it.isNotEmpty() }
        ?.joinToString(", ") { formatKhz(it / 1000.0) + " kHz" }
        ?: "44.1, 48, 88.2, 96 kHz"
    val deviceFormats = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        .firstOrNull()?.encodings?.takeIf { it.isNotEmpty() }
        ?.joinToString(", ") { encodingLabel(it) }
        ?: "16-bit"
    val pm = context.packageManager
    val lowLatency = pm.hasSystemFeature("android.hardware.audio.low_latency")
    val proAudio = pm.hasSystemFeature("android.hardware.audio.pro")
    val spatialOn = if (Build.VERSION.SDK_INT >= 32) {
        runCatching {
            val spatializer = context.getSystemService(Context.SPATIALIZER_SERVICE) as? Spatializer
            spatializer?.isSpatializerEnabled == true
        }.getOrNull() ?: false
    } else false
    val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    val volume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
    val outputRows = listOf(
        AudioInfoRow("Device", outputDevice),
        AudioInfoRow("Bluetooth codec format", "Unavailable", "Android no reporta el códec Bluetooth negociado a las apps; se ve en los ajustes de Bluetooth del teléfono."),
        AudioInfoRow("System default sample rate", formatSampleRate(mixerRate)),
        AudioInfoRow("System default buffer", "%.1f ms · $framesPerBuffer frames".format(bufferMs)),
        AudioInfoRow("Android PCM sample rates", deviceRates),
        AudioInfoRow("Android PCM formats", deviceFormats),
        AudioInfoRow("Resampling", "Not reported by Android"),
        AudioInfoRow("Bit-perfect", "No, mixed by the system"),
        AudioInfoRow("Low-latency audio", if (lowLatency) "Supported" else "Not supported"),
        AudioInfoRow("Pro audio", if (proAudio) "Supported" else "Not supported"),
        AudioInfoRow("Spatial audio", if (spatialOn) "On" else "Off"),
        AudioInfoRow("Volumen", "$volume/$maxVolume")
    )

    val sections = listOf(
        AudioInfoSection("Source file", sourceRows),
        AudioInfoSection("Signal", signalRows),
        AudioInfoSection("Loudness", loudnessRows),
        AudioInfoSection("Processing", processingRows),
        AudioInfoSection("Output", outputRows)
    ).filter { it.rows.isNotEmpty() }

    val reportText = buildString {
        appendLine(qualityLabel)
        appendLine()
        for (section in sections) {
            appendLine(section.title)
            for (row in section.rows) {
                appendLine("${row.label}: ${row.value}")
                row.detail?.let { appendLine("  $it") }
            }
            appendLine()
        }
    }.trimEnd()

    return LocalAudioInfo(
        qualityLabel = qualityLabel,
        sections = sections,
        reportText = reportText,
        analyzable = true,
        filePath = path
    )
}

// ---------------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------------

private fun resolveFile(context: Context, uri: String): File? {
    return when {
        uri.startsWith("content://") -> {
            // MediaStore: buscar la ruta real (DATA) del content://.
            runCatching {
                val cursor = context.contentResolver.query(
                    Uri.parse(uri),
                    arrayOf(MediaStore.Audio.Media.DATA),
                    null, null, null
                )
                cursor?.use {
                    if (it.moveToFirst()) {
                        val path = it.getString(0)
                        if (!path.isNullOrBlank()) File(path) else null
                    } else null
                }
            }.getOrNull()
        }
        uri.startsWith("file://") -> File(uri.removePrefix("file://"))
        uri.startsWith("/") -> File(uri)
        else -> null
    }
}

private fun formatLabel(mime: String?, fileName: String): String {
    val ext = fileName.substringAfterLast('.', "").uppercase()
    return when (mime) {
        "audio/mpeg" -> "MP3"
        "audio/flac" -> "FLAC"
        "audio/x-wav", "audio/wav" -> "WAV"
        "audio/ogg" -> if (ext == "OPUS") "Opus" else "OGG"
        "audio/opus" -> "Opus"
        "audio/mp4" -> "M4A"
        "audio/aac" -> "AAC"
        "audio/3gpp" -> "3GP"
        else -> ext.ifBlank { "Audio" }
    }
}

private fun formatSampleRate(sampleRate: Int): String {
    return if (sampleRate % 1000 == 0) "${sampleRate / 1000} kHz"
    else "%.1f kHz".format(sampleRate / 1000.0)
}

private fun formatKhz(khz: Double): String {
    return if (khz == khz.toLong().toDouble()) khz.toLong().toString()
    else "%.2f".format(khz)
}

private fun formatDuration(durationMs: Long): String {
    val totalSeconds = durationMs / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%d:%02d".format(minutes, seconds)
}

private fun formatFileSize(bytes: Long): String {
    return when {
        bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
        bytes >= 1_000 -> "%.0f KB".format(bytes / 1_000.0)
        else -> "$bytes B"
    }
}

private fun locationLabel(context: Context, uri: String, file: File): Pair<String, String?> {
    return when {
        uri.startsWith("content://") -> "Shared folder" to file.name
        else -> "Local" to file.absolutePath
    }
}

/** Decoder real que reporta Android (MediaCodecList) para ese mime. */
private fun realDecoderName(mime: String?): String {
    if (mime == null) return "—"
    return runCatching {
        val codecs = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
            .filter { !it.isEncoder }
            .filter { codec -> codec.supportedTypes.any { it.equals(mime, ignoreCase = true) } }
        val codec = codecs.firstOrNull() ?: return "—"
        val hardware = if (Build.VERSION.SDK_INT >= 29) {
            if (codec.isHardwareAccelerated) "Hardware" else "Software"
        } else {
            if (codec.name.startsWith("c2.") || codec.name.startsWith("OMX.")) "Hardware" else "Software"
        }
        val shortMime = mime.substringAfter("audio/")
        "${codec.name} · $shortMime · $hardware"
    }.getOrNull() ?: "—"
}

/** Bit depth real: STREAMINFO de FLAC (bytes 10-17 del bloque) y
 * chunk fmt de WAV (bits per sample, offset 34). 0 si no se sabe. */
private fun readBitDepth(file: File, mime: String?): Int {
    return runCatching {
        FileInputStream(file).use { input ->
            when (mime) {
                "audio/flac" -> {
                    val header = ByteArray(42)
                    if (input.read(header) < 42) return 0
                    if (String(header, 0, 4) != "fLaC") return 0
                    // STREAMINFO (34 bytes desde el byte 8): el campo
                    // de 64 bits empieza en el byte 18 (sample rate 20
                    // bits, canales 3 bits, bit depth 5 bits, muestras
                    // 36 bits). Bit depth - 1 = bit 0 del byte 21 +
                    // bits 4-7 del byte 22.
                    val bitsMinus1 = ((header[21].toInt() and 0x01) shl 4) or
                        ((header[22].toInt() and 0xFF) shr 4)
                    bitsMinus1 + 1
                }
                "audio/x-wav", "audio/wav" -> {
                    val header = ByteArray(44)
                    if (input.read(header) < 44) return 0
                    if (String(header, 0, 4) != "RIFF") return 0
                    // fmt chunk: bits per sample en los bytes 34-35 (LE).
                    (header[34].toInt() and 0xFF) or ((header[35].toInt() and 0xFF) shl 8)
                }
                else -> 0
            }
        }
    }.getOrNull() ?: 0
}

/** ReplayGain: ID3v2 TXXX (MP3) y comentarios Vorbis (FLAC/OGG).
 * Devuelve (track gain, track peak) o null si no hay tags. */
private fun readReplayGain(file: File, mime: String?): Pair<String, String>? {
    return runCatching {
        when (mime) {
            "audio/mpeg" -> readId3ReplayGain(file)
            "audio/flac", "audio/ogg", "audio/opus" -> readVorbisReplayGain(file)
            else -> null
        }
    }.getOrNull()
}

private fun readId3ReplayGain(file: File): Pair<String, String>? {
    FileInputStream(file).use { input ->
        val header = ByteArray(10)
        if (input.read(header) < 10) return null
        if (String(header, 0, 3) != "ID3") return null
        val tagSize = ((header[6].toInt() and 0x7F) shl 21) or
            ((header[7].toInt() and 0x7F) shl 14) or
            ((header[8].toInt() and 0x7F) shl 7) or
            (header[9].toInt() and 0x7F)
        val tag = ByteArray(tagSize)
        if (input.read(tag) < tagSize) return null
        var gain: String? = null
        var peak: String? = null
        var offset = 0
        while (offset + 10 <= tag.size) {
            val id = String(tag, offset, 4)
            val size = ((tag[offset + 4].toInt() and 0xFF) shl 24) or
                ((tag[offset + 5].toInt() and 0xFF) shl 16) or
                ((tag[offset + 6].toInt() and 0xFF) shl 8) or
                (tag[offset + 7].toInt() and 0xFF)
            if (size <= 0 || offset + 10 + size > tag.size) break
            if (id == "TXXX") {
                val text = String(tag, offset + 10, size, Charsets.UTF_8)
                val parts = text.split("\u0000")
                if (parts.size >= 2) {
                    when (parts[1].trim().uppercase()) {
                        "REPLAYGAIN_TRACK_GAIN" -> gain = parts[2].trim()
                        "REPLAYGAIN_TRACK_PEAK" -> peak = parts[2].trim()
                    }
                }
            }
            offset += 10 + size
        }
        return if (gain != null || peak != null) {
            (gain ?: "—") to (peak ?: "—")
        } else null
    }
}

private fun readVorbisReplayGain(file: File): Pair<String, String>? {
    FileInputStream(file).use { input ->
        val bytes = ByteArray(8192)
        val read = input.read(bytes)
        if (read <= 0) return null
        val text = String(bytes, 0, read, Charsets.UTF_8)
        val gain = Regex("REPLAYGAIN_TRACK_GAIN=([^\\x00\\n]+)", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.getOrNull(1)?.trim()
        val peak = Regex("REPLAYGAIN_TRACK_PEAK=([^\\x00\\n]+)", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.getOrNull(1)?.trim()
        return if (gain != null || peak != null) {
            (gain ?: "—") to (peak ?: "—")
        } else null
    }
}

private fun encodingLabel(encoding: Int): String {
    return when (encoding) {
        AudioFormat.ENCODING_PCM_16BIT -> "16-bit"
        AudioFormat.ENCODING_PCM_8BIT -> "8-bit"
        AudioFormat.ENCODING_PCM_FLOAT -> "Float"
        AudioFormat.ENCODING_PCM_24BIT_PACKED -> "24-bit"
        AudioFormat.ENCODING_PCM_32BIT -> "32-bit"
        else -> "PCM"
    }
}

