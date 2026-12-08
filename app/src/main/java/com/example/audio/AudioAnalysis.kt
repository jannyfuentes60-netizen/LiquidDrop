package com.example.audio

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

// Tarjeta "Análisis de calidad de audio" (v1.12.0, Mornye:
// lib/widgets/audio_analysis_info_card.dart). Mornye decodifica con
// un runner en Rust y dibuja un espectrograma: eso NO se puede portar
// (render Rust). Aquí se portan las STATS con MediaCodec + FFT en
// Kotlin: peak, RMS, rango dinámico, clipping, muestras totales y
// corte espectral. LUFS / true peak y la imagen del espectrograma
// NO se portan — se dice en la hoja.
//
// Se corre en Dispatchers.Default (nunca en el hilo principal): el
// análisis de un archivo de 3-4 minutos tarda ~1-2 s.

/** Resultado del análisis de espectro y nivel. */
data class AudioAnalysisResult(
    val codec: String,
    val container: String,
    val sampleRate: Int,
    val bitDepth: Int,
    val decodedFormat: String,
    val bitrateKbps: Int,
    val channels: Int,
    val durationSeconds: Double,
    val nyquistKhz: Double,
    val fileSizeBytes: Long,
    val dynamicRangeDb: Double,
    val peakDb: Double,
    val rmsDb: Double,
    val clippingPercent: Double,
    val spectralCutoffKhz: Double,
    val totalSamples: Long,
    val samplesPerChannel: List<Long>
)

/**
 * Analiza un archivo local: lo decodifica con MediaCodec y saca
 * stats de las muestras PCM + FFT radix-2 para el corte espectral.
 * Devuelve null si no se puede decodificar.
 */
suspend fun analyzeLocalAudio(file: File): AudioAnalysisResult? {
    return withContext(Dispatchers.Default) {
        runCatching { analyzeBlocking(file) }.getOrNull()
    }
}

private fun analyzeBlocking(file: File): AudioAnalysisResult? {
    val extractor = MediaExtractor()
    extractor.setDataSource(file.absolutePath)
    var audioTrack = -1
    var format: MediaFormat? = null
    for (i in 0 until extractor.trackCount) {
        val f = extractor.getTrackFormat(i)
        val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
        if (mime.startsWith("audio/")) {
            audioTrack = i
            format = f
            break
        }
    }
    if (audioTrack < 0 || format == null) {
        extractor.release()
        return null
    }
    val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
    val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
    val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
    val bitrate = runCatching { format.getInteger(MediaFormat.KEY_BIT_RATE) }.getOrNull() ?: 0
    val durationUs = runCatching { format.getLong(MediaFormat.KEY_DURATION) }.getOrNull() ?: 0L

    extractor.selectTrack(audioTrack)
    val codec = MediaCodec.createDecoderByType(mime)
    codec.configure(format, null, null, 0)
    codec.start()

    // Acumuladores por canal (se mezclan los canales para el FFT).
    val sumSquares = DoubleArray(channels)
    val peak = DoubleArray(channels)
    var clippedSamples = 0L
    var totalFrames = 0L
    // Ventana para el FFT: los primeros 4096 frames del medio del
    // archivo (muestra representativa sin el silencio del inicio).
    val fftSize = 4096
    val fftWindow = DoubleArray(fftSize)
    var fftFilled = 0
    val targetStartFrame = (durationUs / 1_000_000.0 * sampleRate / 2).toLong()
    var framesSeen = 0L

    val bufferInfo = MediaCodec.BufferInfo()
    var sawInputEos = false
    var sawOutputEos = false
    val timeoutUs = 10_000L
    while (!sawOutputEos) {
        if (!sawInputEos) {
            val inputIndex = codec.dequeueInputBuffer(timeoutUs)
            if (inputIndex >= 0) {
                val inputBuffer = codec.getInputBuffer(inputIndex)!!
                val sampleSize = extractor.readSampleData(inputBuffer, 0)
                if (sampleSize < 0) {
                    codec.queueInputBuffer(
                        inputIndex, 0, 0, 0,
                        MediaCodec.BUFFER_FLAG_END_OF_STREAM
                    )
                    sawInputEos = true
                } else {
                    codec.queueInputBuffer(
                        inputIndex, 0, sampleSize,
                        extractor.sampleTime, 0
                    )
                    extractor.advance()
                }
            }
        }
        val outputIndex = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)
        when {
            outputIndex >= 0 -> {
                val outputBuffer = codec.getOutputBuffer(outputIndex)!!
                if (bufferInfo.size > 0) {
                    val bytes = ByteArray(bufferInfo.size)
                    outputBuffer.position(bufferInfo.offset)
                    outputBuffer.get(bytes)
                    accumulate(bytes, channels, sumSquares, peak, fftWindow, fftSize, targetStartFrame, framesSeen, fftFilled) { clipped, frames, filled ->
                        clippedSamples += clipped
                        totalFrames += frames
                        fftFilled = filled
                    }
                    val framesInBuffer = bufferInfo.size / (2 * channels)
                    framesSeen += framesInBuffer
                }
                codec.releaseOutputBuffer(outputIndex, false)
                if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                    sawOutputEos = true
                }
            }
            outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                // El formato de salida (PCM) puede cambiar: se sigue
                // con lo que venga (16-bit PCM es lo normal).
            }
            outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                if (sawInputEos) sawOutputEos = true
            }
        }
    }
    codec.stop()
    codec.release()
    extractor.release()

    if (totalFrames == 0L) return null

    val rmsPerChannel = DoubleArray(channels) { ch ->
        sqrt(sumSquares[ch] / totalFrames)
    }
    val rms = sqrt(rmsPerChannel.map { it * it }.average())
    val peakMax = peak.maxOrNull() ?: 0.0
    val peakDb = if (peakMax > 0) 20 * log10(peakMax) else -96.0
    val rmsDb = if (rms > 0) 20 * log10(rms) else -96.0
    // Rango dinámico (Mornye): 6.02 × bits efectivos, aproximado por
    // peak − RMS (crest factor) cuando no hay bit depth real.
    val dynamicRangeDb = (peakDb - rmsDb).coerceAtLeast(0.0)
    val clippingPercent = if (totalFrames > 0) {
        clippedSamples.toDouble() / totalFrames * 100
    } else 0.0
    val cutoffKhz = spectralCutoff(fftWindow, fftFilled, sampleRate)

    val bitDepth = readBitDepthForAnalysis(file, mime)
    return AudioAnalysisResult(
        codec = mime.substringAfter("audio/"),
        container = file.extension.uppercase().ifBlank { "—" },
        sampleRate = sampleRate,
        bitDepth = bitDepth,
        decodedFormat = "PCM 16-bit",
        bitrateKbps = bitrate / 1000,
        channels = channels,
        durationSeconds = durationUs / 1_000_000.0,
        nyquistKhz = sampleRate / 2000.0,
        fileSizeBytes = file.length(),
        dynamicRangeDb = dynamicRangeDb,
        peakDb = peakDb,
        rmsDb = rmsDb,
        clippingPercent = clippingPercent,
        spectralCutoffKhz = cutoffKhz,
        totalSamples = totalFrames * channels,
        samplesPerChannel = List(channels) { totalFrames }
    )
}

private fun accumulate(
    bytes: ByteArray,
    channels: Int,
    sumSquares: DoubleArray,
    peak: DoubleArray,
    fftWindow: DoubleArray,
    fftSize: Int,
    targetStartFrame: Long,
    framesSeenBefore: Long,
    fftFilledSoFar: Int,
    onStats: (clipped: Long, frames: Long, fftFilled: Int) -> Unit
) {
    val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val frames = bytes.size / (2 * channels)
    var clipped = 0L
    // La ventana del FFT se llena ACUMULANDO entre buffers: el conteo
    // vive fuera (analyzeBlocking) y se pasa en cada llamada.
    var fftFilled = fftFilledSoFar
    for (frame in 0 until frames) {
        var frameSample = 0.0
        for (ch in 0 until channels) {
            val sample = buffer.short.toDouble() / 32768.0
            sumSquares[ch] += sample * sample
            val absSample = abs(sample)
            if (absSample > peak[ch]) peak[ch] = absSample
            if (absSample >= 0.999) clipped++
            frameSample += sample
        }
        frameSample /= channels
        val globalFrame = framesSeenBefore + frame
        if (globalFrame >= targetStartFrame && fftFilled < fftSize) {
            fftWindow[fftFilled] = frameSample
            fftFilled++
        }
    }
    onStats(clipped, frames.toLong(), fftFilled)
}

/** Corte espectral: la frecuencia donde cae el 99% de la energía
 * (FFT radix-2 de 4096 puntos con ventana Hann). */
private fun spectralCutoff(window: DoubleArray, filled: Int, sampleRate: Int): Double {
    if (filled < 1024) return 0.0
    val n = 4096
    val re = DoubleArray(n)
    val im = DoubleArray(n)
    for (i in 0 until n) {
        val sample = if (i < filled) window[i] else 0.0
        // Ventana Hann.
        val w = 0.5 * (1 - kotlin.math.cos(2 * PI * i / (n - 1)))
        re[i] = sample * w
    }
    fft(re, im)
    val magnitudes = DoubleArray(n / 2) { i -> re[i] * re[i] + im[i] * im[i] }
    val total = magnitudes.sum()
    if (total <= 0) return 0.0
    var cumulative = 0.0
    for (i in magnitudes.indices) {
        cumulative += magnitudes[i]
        if (cumulative >= total * 0.99) {
            return i.toDouble() / n * sampleRate / 1000.0
        }
    }
    return sampleRate / 2000.0
}

/** FFT radix-2 iterativa (Cooley-Tukey), in-place. */
private fun fft(re: DoubleArray, im: DoubleArray) {
    val n = re.size
    var j = 0
    for (i in 1 until n) {
        var bit = n shr 1
        while (j and bit != 0) {
            j = j xor bit
            bit = bit shr 1
        }
        j = j xor bit
        if (i < j) {
            val tr = re[i]; re[i] = re[j]; re[j] = tr
            val ti = im[i]; im[i] = im[j]; im[j] = ti
        }
    }
    var len = 2
    while (len <= n) {
        val angle = -2 * PI / len
        val wr = kotlin.math.cos(angle)
        val wi = kotlin.math.sin(angle)
        var i = 0
        while (i < n) {
            var wRe = 1.0
            var wIm = 0.0
            for (k in 0 until len / 2) {
                val uRe = re[i + k]
                val uIm = im[i + k]
                val vRe = re[i + k + len / 2] * wRe - im[i + k + len / 2] * wIm
                val vIm = re[i + k + len / 2] * wIm + im[i + k + len / 2] * wRe
                re[i + k] = uRe + vRe
                im[i + k] = uIm + vIm
                re[i + k + len / 2] = uRe - vRe
                im[i + k + len / 2] = uIm - vIm
                val nextWRe = wRe * wr - wIm * wi
                val nextWIm = wRe * wi + wIm * wr
                wRe = nextWRe
                wIm = nextWIm
            }
            i += len
        }
        len = len shl 1
    }
}

private fun readBitDepthForAnalysis(file: File, mime: String): Int {
    return runCatching {
        java.io.FileInputStream(file).use { input ->
            when (mime) {
                "audio/flac" -> {
                    val header = ByteArray(42)
                    if (input.read(header) < 42) return 0
                    if (String(header, 0, 4) != "fLaC") return 0
                    val bitsMinus1 = ((header[21].toInt() and 0x01) shl 4) or
                        ((header[22].toInt() and 0xFF) shr 4)
                    bitsMinus1 + 1
                }
                "audio/x-wav", "audio/wav" -> {
                    val header = ByteArray(44)
                    if (input.read(header) < 44) return 0
                    if (String(header, 0, 4) != "RIFF") return 0
                    (header[34].toInt() and 0xFF) or ((header[35].toInt() and 0xFF) shl 8)
                }
                else -> 0
            }
        }
    }.getOrNull() ?: 0
}
