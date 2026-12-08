package com.example.ui.screens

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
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

    // Búsqueda de ajustes (v1.10.4, BitChord): filtra los grupos por
    // palabra clave. Sin reestructurar las opciones: solo se ocultan
    // los grupos que no coinciden.
    var settingsQuery by remember { mutableStateOf("") }
    val q = settingsQuery.trim().lowercase()
    fun matches(vararg keywords: String): Boolean =
        q.isBlank() || keywords.any { it.contains(q) }
    val showDownloads = matches(
        "modo", "video", "formato", "resolución", "descarga", "descargas"
    )
    val showAudio = matches(
        "audio", "formato", "bitrate", "calidad", "metadatos",
        "subtítulos", "subtitulos", "vidrio", "post", "procesado"
    )
    val showEngine = matches(
        "archivo", "archivos", "destino", "motor", "yt-dlp",
        "ffmpeg", "carpeta", "movies", "music"
    )
    val showAbout = matches(
        "acerca", "about", "mornye", "licencia", "licencias", "créditos",
        "creditos", "versión", "version"
    )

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
        // (v1.10.4): sin espaciado global — cada elemento lleva su
        // propio padding BitChord (título, encabezados de grupo).
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        item {
            // Título displayLarge (v1.10.4, BitChord): padding 20dp
            // horiz (16dp de la lista + 4dp aquí), top 8dp bottom 14dp.
            Column(modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 14.dp)) {
                Text(
                    text = stringResource(R.string.nav_settings),
                    style = MaterialTheme.typography.displayLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Valores predeterminados para el menú flotante",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            SettingsSearchField(
                query = settingsQuery,
                onQueryChange = { settingsQuery = it },
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 4.dp)
            )
        }

        if (showDownloads) {
            item {
                SettingsGroupHeader(text = "DESCARGAS")
            }

            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .glassCard(
                            shape = RoundedCornerShape(14.dp),
                            fallbackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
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
        }

        if (showAudio) {
            item {
                SettingsGroupHeader(text = "AUDIO")
            }

            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .glassCard(
                            shape = RoundedCornerShape(14.dp),
                            fallbackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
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

                        // Sub-filas de toggle (v1.10.4, BitChord): sin
                        // icono ni divisor, toda la fila clicable.
                        ExpressiveSwitchRow(
                            title = stringResource(R.string.label_embed_metadata),
                            checked = preferences.embedMetadata,
                            onCheckedChange = onEmbedMetadataChange,
                            testTag = "settings_toggle_metadata"
                        )

                        ExpressiveSwitchRow(
                            title = stringResource(R.string.label_subtitles),
                            checked = preferences.includeSubtitles,
                            onCheckedChange = onIncludeSubtitlesChange,
                            testTag = "settings_toggle_subtitles"
                        )

                        // Vidrio líquido (v1.8): apagado deja la barra, la
                        // pastilla y el mini reproductor en sólido — más
                        // rápido en teléfonos lentos.
                        ExpressiveSwitchRow(
                            title = stringResource(R.string.label_glass),
                            checked = preferences.glassEnabled,
                            onCheckedChange = onGlassEnabledChange,
                            testTag = "settings_toggle_glass"
                        )
                    }
                }
            }
        }

        if (showEngine) {
            item {
                SettingsGroupHeader(text = "ARCHIVOS Y MOTOR")
            }

            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .glassCard(
                            shape = RoundedCornerShape(14.dp),
                            fallbackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Destino de archivos y Motor",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Videos en Movies/PocoyiTUBE Music • Audios en Music/PocoyiTUBE Music",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 5,
                                overflow = TextOverflow.Ellipsis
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

        // Acerca de (v1.12.0): atribución que exige la licencia
        // LGPL-3.0 de Mornye (pantalla de inicio, liquid glass y
        // barra inferior adaptados de su código abierto).
        if (showAbout) {
                item {
                    SettingsGroupHeader(text = "ACERCA DE")
                }
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .glassCard(
                                shape = RoundedCornerShape(14.dp),
                                fallbackColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "PocoyiTUBE Music 1.12.0",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Partes de la pantalla de inicio, del efecto " +
                                    "liquid glass y del comportamiento de la barra " +
                                    "inferior están adaptadas de Mornye " +
                                    "(https://github.com/mornyeapp/Mornye), " +
                                    "Copyright 2026 zarzet, bajo la GNU Lesser " +
                                    "General Public License v3.0 (LGPL-3.0-only). " +
                                    "Ver NOTICE en el repositorio para los términos completos.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "El efecto liquid glass usa la librería de " +
                                    "backdrop de Kyant (Apache-2.0) y el liquid " +
                                    "glass de liquid_glass_widgets (MIT).",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

        if (!showDownloads && !showAudio && !showEngine && !showAbout) {
            item {
                MessageState(text = "Sin resultados para \"$settingsQuery\"")
            }
        }
    }
}

// Encabezado de grupo de BitChord (v1.10.4): labelSmall
// onSurfaceVariant en MAYÚSCULAS, padding start 20dp, end 16dp,
// top 26dp, bottom 8dp (20dp = 16dp de la lista + 4dp aquí).
@Composable
private fun SettingsGroupHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 4.dp, top = 26.dp, bottom = 8.dp)
    )
}

// Campo de búsqueda de ajustes (v1.10.4, mismo SearchField de
// BitChord): 46dp, surfaceVariant, radio 11dp, lupa 22dp en círculo
// 32dp, limpiar en círculo 28dp, texto bodyLarge.
@Composable
private fun SettingsSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(11.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .height(46.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 8.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = "Buscar ajustes",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (query.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onQueryChange("") }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Clear,
                        contentDescription = "Limpiar búsqueda",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}
