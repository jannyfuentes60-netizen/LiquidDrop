package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.components.mornyePress
import com.example.data.local.DownloadEntity
import com.example.model.DownloadMode
import com.example.model.DownloadStatus
import com.example.model.formatBytes
import com.example.ui.components.ExpressiveSelectableChip
import com.example.ui.components.glassCard
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusSuccessDark
import java.io.File

@Composable
fun DownloadsScreen(
    downloads: List<DownloadEntity>,
    onCancelDownload: (String) -> Unit,
    onRetryDownload: (DownloadEntity) -> Unit,
    onDeleteRecord: (String) -> Unit,
    onClearFinished: () -> Unit,
    onPlay: (DownloadEntity) -> Unit,
    onScrollingChanged: (Boolean) -> Unit = {},
    bottomContentPadding: PaddingValues = PaddingValues(bottom = 104.dp),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val active = downloads.filter {
        val status = DownloadStatus.fromValue(it.status)
        status == DownloadStatus.QUEUED || status == DownloadStatus.DOWNLOADING
    }
    val finished = downloads.filter {
        val status = DownloadStatus.fromValue(it.status)
        status != DownloadStatus.QUEUED && status != DownloadStatus.DOWNLOADING
    }

    // Mientras la lista se desplaza, el vidrio pasa a esmerilado
    // (sin lente) para no re-renderizar en cada frame del scroll.
    val listState = rememberLazyListState()
    LaunchedEffect(listState.isScrollInProgress) {
        onScrollingChanged(listState.isScrollInProgress)
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 12.dp,
            bottom = bottomContentPadding.calculateBottomPadding() + 16.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    // Título displayLarge (v1.10.4, como BitChord
                    // Library): padding 16dp horiz (lo pone la lista),
                    // 8dp vertical.
                    Text(
                        text = stringResource(R.string.nav_downloads),
                        style = MaterialTheme.typography.displayLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "${active.size} activas • ${finished.size} en historial",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (finished.isNotEmpty()) {
                    ExpressiveSelectableChip(
                        label = "Limpiar",
                        leadingIcon = Icons.Rounded.DeleteSweep,
                        selected = false,
                        onClick = onClearFinished,
                        modifier = Modifier.testTag("clear_downloads_button")
                    )
                }
            }
        }

        if (downloads.isEmpty()) {
            item {
                // Vacío con MessageState (v1.10.4, BitChord): bodyLarge
                // centrado, padding vertical 48dp, espaciado 16dp.
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(64.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.CloudDownload,
                                contentDescription = null,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.empty_downloads_title),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = stringResource(R.string.empty_downloads_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        if (active.isNotEmpty()) {
            item {
                SectionTitle(text = stringResource(R.string.section_active_downloads))
            }
            items(active, key = { it.id }) { record ->
                DownloadFlatCard(
                    record = record,
                    onCancel = { onCancelDownload(record.id) },
                    onRetry = { onRetryDownload(record) },
                    onDelete = { onDeleteRecord(record.id) },
                    onOpen = { openDownloadedFile(context, record) },
                    onShare = { shareDownloadedFile(context, record) },
                    onPlay = { onPlay(record) }
                )
            }
        }

        if (finished.isNotEmpty()) {
            item {
                SectionTitle(text = stringResource(R.string.section_completed_downloads))
            }
            items(finished, key = { it.id }) { record ->
                DownloadFlatCard(
                    record = record,
                    onCancel = { onCancelDownload(record.id) },
                    onRetry = { onRetryDownload(record) },
                    onDelete = { onDeleteRecord(record.id) },
                    onOpen = { openDownloadedFile(context, record) },
                    onShare = { shareDownloadedFile(context, record) },
                    onPlay = { onPlay(record) }
                )
            }
        }
    }
}

@Composable
private fun DownloadFlatCard(
    record: DownloadEntity,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onPlay: () -> Unit
) {
    val status = DownloadStatus.fromValue(record.status)
    val isActive = status == DownloadStatus.QUEUED || status == DownloadStatus.DOWNLOADING

    val containerColor = when (status) {
        DownloadStatus.FAILED -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }

    // Vidrio líquido en las tarjetas (v1.10.2, punto 10a): mismo
    // sistema de vidrio de la app, en su variante ligera (sin captura
    // de backdrop: la tarjeta vive dentro del contenido que el
    // backdrop graba). La fallida se queda en Surface roja para que
    // el error no se pierda entre el vidrio.
    val body: @Composable () -> Unit = {
        // Press Mornye (v1.12.0): cada botón de la tarjeta responde con
        // escala/rebote; la fuente se comparte con el botón.
        val cancelSource = remember { MutableInteractionSource() }
        val deleteSource = remember { MutableInteractionSource() }
        val playSource = remember { MutableInteractionSource() }
        val openSource = remember { MutableInteractionSource() }
        val shareSource = remember { MutableInteractionSource() }
        val retrySource = remember { MutableInteractionSource() }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Arte SongRow de BitChord (v1.10.4): 52dp, radio 8dp.
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                ) {
                    AsyncImage(
                        model = record.thumbnailUrl,
                        contentDescription = record.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = record.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (record.mode == DownloadMode.AUDIO.name) {
                                Icons.Rounded.Audiotrack
                            } else {
                                Icons.Rounded.Videocam
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "${record.formatExt} • ${record.qualityLabel}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (record.fileSizeBytes > 0L) {
                            Text(
                                text = "• ${formatBytes(record.fileSizeBytes)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (isActive) {
                    IconButton(
                        onClick = onCancel,
                        interactionSource = cancelSource,
                        modifier = Modifier
                            .mornyePress(cancelSource)
                            .testTag("cancel_download_${record.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.label_cancel),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                } else {
                    IconButton(
                        onClick = onDelete,
                        interactionSource = deleteSource,
                        modifier = Modifier
                            .mornyePress(deleteSource)
                            .testTag("delete_download_${record.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Delete,
                            contentDescription = stringResource(R.string.label_delete),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (isActive) {
                val fraction = (record.progress / 100f).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp),
                    color = MaterialTheme.colorScheme.tertiary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    strokeCap = StrokeCap.Round
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = record.statusLine.ifBlank { "Descargando..." },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    val etaText = if (record.etaSeconds > 0) " • ${record.etaSeconds}s" else ""
                    Text(
                        text = "${record.progress.toInt()}%$etaText",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            } else if (status == DownloadStatus.COMPLETED) {
                val successColor = if (MaterialTheme.colorScheme.background.red < 0.5f) {
                    StatusSuccessDark
                } else {
                    StatusSuccess
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = successColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = record.statusLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = successColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledTonalButton(
                            onClick = onPlay,
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            interactionSource = playSource,
                            modifier = Modifier
                                .height(36.dp)
                                .mornyePress(playSource)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.label_play),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        FilledTonalButton(
                            onClick = onOpen,
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            interactionSource = openSource,
                            modifier = Modifier
                                .height(36.dp)
                                .mornyePress(openSource)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.label_open_file),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        FilledTonalButton(
                            onClick = onShare,
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            interactionSource = shareSource,
                            modifier = Modifier
                                .height(36.dp)
                                .mornyePress(shareSource)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.label_share_file),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = record.errorMessage ?: record.statusLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    FilledTonalButton(
                        onClick = onRetry,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        interactionSource = retrySource,
                        modifier = Modifier
                            .height(36.dp)
                            .mornyePress(retrySource)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.label_retry),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
    }
    if (status == DownloadStatus.FAILED) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = containerColor,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            body()
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .glassCard(
                    shape = RoundedCornerShape(22.dp),
                    fallbackColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
        ) {
            body()
        }
    }
}

private fun resolveAccessibleUri(context: Context, record: DownloadEntity): Pair<Uri?, String> {
    val ext = record.formatExt.lowercase()
    val fallbackMime = if (record.mode == DownloadMode.AUDIO.name) "audio/*" else "video/*"
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: fallbackMime

    val parsed = record.fileUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
    if (parsed != null && parsed.scheme == "content") {
        return parsed to mime
    }
    val path = record.filePath
    if (!path.isNullOrBlank()) {
        val file = File(path)
        if (file.exists()) {
            val contentUri = runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }.getOrNull()
            return (contentUri ?: parsed) to mime
        }
    }
    return parsed to mime
}

private fun openDownloadedFile(context: Context, record: DownloadEntity) {
    val (uri, mime) = resolveAccessibleUri(context, record)
    if (uri == null) return
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, record.title))
    }
}

private fun shareDownloadedFile(context: Context, record: DownloadEntity) {
    val (uri, mime) = resolveAccessibleUri(context, record)
    if (uri == null) return
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, record.title))
    }
}
