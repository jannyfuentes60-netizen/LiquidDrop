package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.UserDownloadPreferences
import com.example.model.AudioFormatOption
import com.example.model.DownloadConfig
import com.example.model.DownloadMode
import com.example.model.MediaItem
import com.example.model.VideoFormatOption
import com.example.model.formatDuration

/**
 * Flat Material 3 Expressive floating format & quality selector menu.
 * Shared across MainActivity and ShareOverlayActivity (YouTube Share intent).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExpressiveFormatMenuOverlay(
    media: MediaItem,
    isLoadingMetadata: Boolean,
    initialPreferences: UserDownloadPreferences,
    onDismiss: () -> Unit,
    onDownloadConfirmed: (DownloadConfig) -> Unit,
    modifier: Modifier = Modifier,
    scrimDismissable: Boolean = true
) {
    var selectedMode by remember(media.id) { mutableStateOf(initialPreferences.defaultMode) }
    var selectedVideoFormat by remember(media.id) { mutableStateOf(initialPreferences.defaultVideoFormat) }
    var selectedAudioFormat by remember(media.id) { mutableStateOf(initialPreferences.defaultAudioFormat) }

    val qualities = if (selectedMode == DownloadMode.VIDEO) {
        media.availableVideoQualities
    } else {
        media.availableAudioQualities
    }

    var selectedQuality by remember(media.id, selectedMode, qualities) {
        val preferred = if (selectedMode == DownloadMode.VIDEO) {
            qualities.firstOrNull { it.heightLimit == initialPreferences.defaultVideoHeight }
                ?: qualities.firstOrNull { it.heightLimit == 1080 }
                ?: qualities.first()
        } else {
            qualities.firstOrNull { it.audioBitrate == initialPreferences.defaultAudioBitrate }
                ?: qualities.first()
        }
        mutableStateOf(preferred)
    }

    LaunchedEffect(media.availableVideoQualities, media.availableAudioQualities) {
        val matching = qualities.firstOrNull { it.id == selectedQuality.id }
        if (matching != null) {
            selectedQuality = matching
        } else if (qualities.isNotEmpty()) {
            selectedQuality = qualities.first()
        }
    }

    var embedMetadata by remember(media.id) { mutableStateOf(initialPreferences.embedMetadata) }
    var includeSubtitles by remember(media.id) { mutableStateOf(initialPreferences.includeSubtitles) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.5f))
            .clickable(
                enabled = scrimDismissable,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        // Hoja inferior de vidrio real sobre el inicio difuminado
        // (en ShareOverlayActivity no hay backdrop y cae a sólido).
        // (v1.10.3, punto 6, como los drawers de BitChord): solo
        // esquinas SUPERIORES de 26dp, pegada abajo (sin margen
        // flotante), ancho máx 640dp y alto máx 560dp — el contenido
        // hace scroll dentro si no cabe.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp)
                .heightIn(max = 560.dp)
                .navigationBarsPadding()
                .imePadding()
                .liquidGlass(
                    shape = RoundedCornerShape(
                        topStart = 26.dp,
                        topEnd = 26.dp
                    )
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .testTag("expressive_format_menu")
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // (v1.10.3, agregado): los grupos de la hoja entran
                // escalonados (0 / 40 / 80 / 120 / 160 / 200 / 240 ms)
                // con el mismo muelle con rebote suave que el panel de
                // letra (StaggeredEntrance, escala 0.97 + fade + 16dp).
                // Solo graphicsLayer: no se recompone nada al animar.
                StaggeredEntrance(
                    delayMs = 0,
                    modifier = Modifier.fillMaxWidth(),
                    initialScale = 0.97f,
                    offsetY = 16.dp
                ) {
                    // Drag handle (v1.10.3, punto 6): 36x4dp, blanco 0.25.
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 36.dp, height = 4.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.25f))
                        )
                    }
                }

                // Video preview header
                StaggeredEntrance(
                    delayMs = 40,
                    modifier = Modifier.fillMaxWidth(),
                    initialScale = 0.97f,
                    offsetY = 16.dp
                ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 112.dp, height = 66.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    ) {
                        AsyncImage(
                            model = media.thumbnailUrl,
                            contentDescription = media.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (media.durationSeconds > 0) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color.Black.copy(alpha = 0.78f),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(4.dp)
                            ) {
                                Text(
                                    text = formatDuration(media.durationSeconds),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        // Título de la hoja (v1.10.3, punto 6): 19sp
                        // Bold; el gap de 14dp con la portada es el
                        // spacedBy del Row que contiene este Column.
                        Text(
                            text = media.title,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = media.channel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isLoadingMetadata) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp
                                )
                                Text(
                                    text = stringResource(R.string.fetching_video_info),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    FilledTonalIconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_format_menu_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.label_cancel)
                        )
                    }
                }
                }

                // Connected M3 Expressive ToggleButton group
                StaggeredEntrance(
                    delayMs = 80,
                    modifier = Modifier.fillMaxWidth(),
                    initialScale = 0.97f,
                    offsetY = 16.dp
                ) {
                ExpressiveModeToggleGroup(
                    items = DownloadMode.entries,
                    selectedItem = selectedMode,
                    onItemSelected = { selectedMode = it },
                    labelProvider = { it.label },
                    iconProvider = { mode ->
                        when (mode) {
                            DownloadMode.VIDEO -> Icons.Rounded.Movie
                            DownloadMode.AUDIO -> Icons.Rounded.Audiotrack
                        }
                    },
                    testTagPrefix = "mode_segment"
                )
                }

                // Format selector
                StaggeredEntrance(
                    delayMs = 120,
                    modifier = Modifier.fillMaxWidth(),
                    initialScale = 0.97f,
                    offsetY = 16.dp
                ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.label_format),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(end = 4.dp)
                    ) {
                        if (selectedMode == DownloadMode.VIDEO) {
                            items(VideoFormatOption.entries) { format ->
                                ExpressiveSelectableChip(
                                    label = format.label,
                                    subLabel = format.badge,
                                    selected = selectedVideoFormat == format,
                                    onClick = { selectedVideoFormat = format },
                                    modifier = Modifier.testTag("format_chip_${format.ext}")
                                )
                            }
                        } else {
                            items(AudioFormatOption.entries) { format ->
                                ExpressiveSelectableChip(
                                    label = format.label,
                                    subLabel = format.badge,
                                    selected = selectedAudioFormat == format,
                                    onClick = { selectedAudioFormat = format },
                                    modifier = Modifier.testTag("format_chip_${format.ext}")
                                )
                            }
                        }
                    }
                }
                }

                // Quality selector
                StaggeredEntrance(
                    delayMs = 160,
                    modifier = Modifier.fillMaxWidth(),
                    initialScale = 0.97f,
                    offsetY = 16.dp
                ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.HighQuality,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.label_quality),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        qualities.forEach { quality ->
                            ExpressiveSelectableChip(
                                label = quality.shortBadge,
                                subLabel = quality.estimatedSizeLabel,
                                selected = selectedQuality.id == quality.id,
                                onClick = { selectedQuality = quality },
                                modifier = Modifier.testTag("quality_chip_${quality.id}")
                            )
                        }
                    }
                }
                }

                // Grupo de interruptores (v1.10.3, punto 6): radio
                // 14dp y fondo surfaceVariant (oscuro #1C1C1E), como
                // los grupos de Ajustes.
                StaggeredEntrance(
                    delayMs = 200,
                    modifier = Modifier.fillMaxWidth(),
                    initialScale = 0.97f,
                    offsetY = 16.dp
                ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    tonalElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ExpressiveSwitchRow(
                            title = stringResource(R.string.label_embed_metadata),
                            checked = embedMetadata,
                            onCheckedChange = { embedMetadata = it },
                            icon = Icons.Rounded.Tag,
                            testTag = "toggle_embed_metadata"
                        )

                        AnimatedVisibility(
                            visible = selectedMode == DownloadMode.VIDEO,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically()
                        ) {
                            ExpressiveSwitchRow(
                                title = stringResource(R.string.label_subtitles),
                                checked = includeSubtitles,
                                onCheckedChange = { includeSubtitles = it },
                                icon = Icons.Rounded.Subtitles,
                                testTag = "toggle_subtitles"
                            )
                        }
                    }
                }
                }

                // Summary & primary flat M3 Expressive button
                val selectedExt = if (selectedMode == DownloadMode.VIDEO) {
                    selectedVideoFormat.label
                } else {
                    selectedAudioFormat.label
                }
                val sizeText = selectedQuality.estimatedSizeLabel?.let { " • ~$it" } ?: ""

                StaggeredEntrance(
                    delayMs = 240,
                    modifier = Modifier.fillMaxWidth(),
                    initialScale = 0.97f,
                    offsetY = 16.dp
                ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "${selectedMode.label} • $selectedExt • ${selectedQuality.label}$sizeText",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )

                    Button(
                        onClick = {
                            onDownloadConfirmed(
                                DownloadConfig(
                                    media = media,
                                    mode = selectedMode,
                                    videoFormat = selectedVideoFormat,
                                    audioFormat = selectedAudioFormat,
                                    selectedQuality = selectedQuality,
                                    embedMetadata = embedMetadata,
                                    includeSubtitles = includeSubtitles
                                )
                            )
                        },
                        shape = RoundedCornerShape(20.dp),
                        elevation = ButtonDefaults.buttonElevation(
                            defaultElevation = 0.dp,
                            pressedElevation = 0.dp
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .testTag("confirm_download_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.label_download_now),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                }
            }
        }
    }
}
