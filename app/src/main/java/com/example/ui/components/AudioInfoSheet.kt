package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.audio.AudioAnalysisResult
import com.example.audio.AudioInfoRow
import com.example.audio.LocalAudioInfo
import com.example.audio.analyzeLocalAudio
import kotlinx.coroutines.delay
import java.io.File

// Hoja "Audio info" (v1.12.0, Mornye: lib/widgets/audio_info_sheet
// .dart + lib/widgets/audio_analysis_info_card.dart). Solo audio
// local: se abre desde la pastilla de formato del reproductor o
// desde el menú ⋯ ("Audio info"). Datos reales (ver LocalAudioInfo
// .kt). El "Copy report" copia el reporte al portapapeles y muestra
// "Copiado" 2 s. La tarjeta de análisis corre en segundo plano
// (Dispatchers.Default) y muestra "Analizando…" mientras tanto.
//
// Lo que Mornye hace con un runner Rust (espectrograma) NO se porta:
// aquí van las stats (peak, RMS, rango dinámico, clipping, corte
// espectral). LUFS / true peak no se portan.

@Composable
fun AudioInfoSheet(
    info: LocalAudioInfo,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(2000)
            copied = false
        }
    }
    var analysis by remember(info) { mutableStateOf<AudioAnalysisResult?>(null) }
    var analyzing by remember(info) { mutableStateOf(false) }
    LaunchedEffect(info) {
        analyzing = true
        analysis = analyzeLocalAudio(File(info.filePath))
        analyzing = false
    }

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.30f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .menuFrost(shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                .padding(top = 12.dp, bottom = 24.dp)
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 38.dp, height = 5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color.White.copy(alpha = 0.7f))
                )
            }
            Text(
                text = stringResource(R.string.audio_info_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = info.qualityLabel,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                info.sections.forEach { section ->
                    AudioInfoSectionView(title = section.title, rows = section.rows)
                }
                // Tarjeta de análisis (Mornye §audio_analysis_info_card).
                AudioAnalysisCard(
                    analysis = analysis,
                    analyzing = analyzing
                )
                // Copy report (Mornye): botón rojo; al copiar muestra
                // "Copiado" 2 s.
                Button(
                    onClick = {
                        clipboard.setText(AnnotatedString(info.reportText))
                        copied = true
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFE53935),
                        contentColor = Color.White
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (copied) stringResource(R.string.audio_info_copied)
                        else stringResource(R.string.audio_info_copy)
                    )
                }
            }
        }
    }
}

@Composable
private fun AudioInfoSectionView(
    title: String,
    rows: List<AudioInfoRow>
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold
            ),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        rows.forEach { row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = row.label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Column(
                    horizontalAlignment = Alignment.End,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = row.value,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (row.value == "Con pérdida") {
                            Color(0xFFE53935)
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        fontWeight = FontWeight.Medium
                    )
                    row.detail?.let { detail ->
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioAnalysisCard(
    analysis: AudioAnalysisResult?,
    analyzing: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.audio_info_analysis_title),
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold
            ),
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = stringResource(R.string.audio_info_analysis_sub),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        when {
            analyzing -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                    Text(
                        text = stringResource(R.string.audio_info_analyzing),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            analysis != null -> {
                AnalysisRow("Códec", analysis.codec)
                AnalysisRow("Container", analysis.container)
                AnalysisRow("Sample rate", "${analysis.sampleRate} Hz")
                if (analysis.bitDepth > 0) {
                    AnalysisRow("Bit depth", "${analysis.bitDepth}-bit")
                }
                AnalysisRow("Decoded format", analysis.decodedFormat)
                if (analysis.bitrateKbps > 0) {
                    AnalysisRow("Bitrate", "${analysis.bitrateKbps} kbps")
                }
                AnalysisRow("Canales", if (analysis.channels == 1) "Mono" else "Stereo")
                AnalysisRow("Duración", "%.1f s".format(analysis.durationSeconds))
                AnalysisRow("Nyquist", "%.2f kHz".format(analysis.nyquistKhz))
                AnalysisRow("Dynamic range", "%.1f dB".format(analysis.dynamicRangeDb))
                AnalysisRow("Peak", "%.1f dB".format(analysis.peakDb))
                AnalysisRow("RMS", "%.1f dB".format(analysis.rmsDb))
                AnalysisRow("Clipping", "%.2f%%".format(analysis.clippingPercent))
                if (analysis.spectralCutoffKhz > 0) {
                    AnalysisRow("Spectral cutoff", "%.1f kHz".format(analysis.spectralCutoffKhz))
                }
                AnalysisRow("Samples", analysis.totalSamples.toString())
            }
            else -> {
                Text(
                    text = "No se pudo analizar este archivo.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun AnalysisRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Medium
        )
    }
}
