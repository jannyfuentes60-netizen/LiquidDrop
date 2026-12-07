package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.UserDownloadPreferences
import com.example.model.AudioFormatOption
import com.example.model.DownloadMode
import com.example.model.EngineInitState
import com.example.model.VideoFormatOption
import com.example.ui.components.ExpressiveModeToggleGroup
import com.example.ui.components.ExpressiveSelectableChip
import com.example.ui.components.ExpressiveSwitchRow
import com.example.ui.components.glassCard

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    preferences: UserDownloadPreferences,
    engineState: EngineInitState,
    onModeChange: (DownloadMode) -> Unit,
    onVideoFormatChange: (VideoFormatOption) -> Unit,
    onAudioFormatChange: (AudioFormatOption) -> Unit,
    onVideoHeightChange: (Int) -> Unit,
    onAudioBitrateChange: (String) -> Unit,
    onEmbedMetadataChange: (Boolean) -> Unit,
    onIncludeSubtitlesChange: (Boolean) -> Unit,
    onGlassEnabledChange: (Boolean) -> Unit,
    onScrollingChanged: (Boolean) -> Unit = {},
    bottomContentPadding: PaddingValues = PaddingValues(bottom = 104.dp),
    modifier: Modifier = Modifier
) {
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
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                Text(
                    text = stringResource(R.string.nav_settings),
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Valores predeterminados para el menú flotante",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassCard(
                        shape = RoundedCornerShape(22.dp),
                        fallbackColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Modo predeterminado",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    ExpressiveModeToggleGroup(
                        items = DownloadMode.entries,
                        selectedItem = preferences.defaultMode,
                        onItemSelected = onModeChange,
                        labelProvider = { it.label },
                        iconProvider = {
                            if (it == DownloadMode.VIDEO) Icons.Rounded.Movie else Icons.Rounded.Audiotrack
                        },
                        testTagPrefix = "settings_mode"
                    )

                    Text(
                        text = "Formato de Video preferido",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VideoFormatOption.entries.forEach { format ->
                            ExpressiveSelectableChip(
                                label = format.label,
                                subLabel = format.badge,
                                selected = preferences.defaultVideoFormat == format,
                                onClick = { onVideoFormatChange(format) },
                                modifier = Modifier.testTag("settings_vformat_${format.ext}")
                            )
                        }
                    }

                    Text(
                        text = "Resolución de Video preferida",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(2160 to "4K", 1440 to "2K", 1080 to "1080p", 720 to "720p", 480 to "480p")
                            .forEach { (height, label) ->
                                ExpressiveSelectableChip(
                                    label = label,
                                    selected = preferences.defaultVideoHeight == height,
                                    onClick = { onVideoHeightChange(height) },
                                    modifier = Modifier.testTag("settings_vheight_$height")
                                )
                            }
                    }
                }
            }
        }

        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassCard(
                        shape = RoundedCornerShape(22.dp),
                        fallbackColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.HighQuality,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Audio y Post-procesado FFmpeg",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AudioFormatOption.entries.forEach { format ->
                            ExpressiveSelectableChip(
                                label = format.label,
                                selected = preferences.defaultAudioFormat == format,
                                onClick = { onAudioFormatChange(format) },
                                modifier = Modifier.testTag("settings_aformat_${format.ext}")
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("320K", "256K", "192K", "128K").forEach { bitrate ->
                            ExpressiveSelectableChip(
                                label = bitrate,
                                selected = preferences.defaultAudioBitrate == bitrate,
                                onClick = { onAudioBitrateChange(bitrate) },
                                modifier = Modifier.testTag("settings_abitrate_$bitrate")
                            )
                        }
                    }

                    ExpressiveSwitchRow(
                        title = stringResource(R.string.label_embed_metadata),
                        checked = preferences.embedMetadata,
                        onCheckedChange = onEmbedMetadataChange,
                        icon = Icons.Rounded.Tag,
                        testTag = "settings_toggle_metadata"
                    )

                    ExpressiveSwitchRow(
                        title = stringResource(R.string.label_subtitles),
                        checked = preferences.includeSubtitles,
                        onCheckedChange = onIncludeSubtitlesChange,
                        icon = Icons.Rounded.Subtitles,
                        testTag = "settings_toggle_subtitles"
                    )

                    // Vidrio líquido (v1.8): apagado deja la barra, la
                    // pastilla y el mini reproductor en sólido — más
                    // rápido en teléfonos lentos.
                    ExpressiveSwitchRow(
                        title = stringResource(R.string.label_glass),
                        checked = preferences.glassEnabled,
                        onCheckedChange = onGlassEnabledChange,
                        icon = Icons.Rounded.BlurOn,
                        testTag = "settings_toggle_glass"
                    )
                }
            }
        }

        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassCard(
                        shape = RoundedCornerShape(22.dp),
                        fallbackColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Folder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Destino de archivos y Motor",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Videos en Movies/PocoyiTUBE Music • Audios en Music/PocoyiTUBE Music",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val engineText = when (engineState) {
                            is EngineInitState.Idle -> "Motor en espera (arranca al abrir la app)"
                            is EngineInitState.Ready -> "yt-dlp + FFmpeg integrados y listos"
                            is EngineInitState.Initializing -> "Inicializando binarios integrados..."
                            is EngineInitState.UpdatingYtDlp -> "Actualizando yt-dlp…"
                            is EngineInitState.Error -> "Error: ${engineState.message}"
                        }
                        Text(
                            text = engineText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}
