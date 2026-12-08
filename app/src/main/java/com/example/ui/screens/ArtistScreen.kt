package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowOverflow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.ytdlp.YoutubeDlRepository.ArtistPage
import com.example.data.ytdlp.normalizedArtistName
import com.example.data.ytdlp.splitArtistNames
import com.example.ui.components.mornyePress
import com.example.model.MediaItem
import com.example.model.formatDuration
import com.example.ui.components.LocalMenuBackdrop
import com.example.ui.components.glassCard
import com.example.ui.components.glassCircleButton
import com.example.ui.components.localBackdrop
import com.example.ui.components.rememberLocalBackdrop

// Pantalla de un artista de YouTube Music (v1.11.0, punto 6),
// estructura copiada del DetailScreen de BitChord
// (app/src/main/java/com/music/bitchord/ui/screens/DetailScreen.kt):
// foto del artista a sangre completa con el nombre encima
// (ArtistHeader), fila de acciones con el botón Reproducir
// (ActionRow: shuffle + play), las más escuchadas en un LazyRow
// que pagina de 4 en 4 y se detiene en 20 (MAX_ARTIST_SONGS /
// SONGS_PER_COLUMN), y las estanterías del artista (Singles y EPs,
// Álbumes...) como carruseles con su título real del servidor.
// Todo con datos REALES del browse del artista: ninguna sección se
// inventa. El botón dice solo "Reproducir" pero suena ALEATORIA
// (las más escuchadas barajadas), como el shuffle de BitChord.
//
// Vidrio (punto 8, mecanismo del agente de vidrio en Glass.kt): la
// raíz graba su propio backdrop (rememberLocalBackdrop +
// localBackdrop) y lo provee como LocalMenuBackdrop, así que los
// menús menuFrost y los botones de vidrio de ESTA pantalla
// muestrean el artista y no la página de atrás. La hoja de descarga
// (ExpressiveFormatMenuOverlay) NO va aquí a propósito: se queda
// global en MainActivity sobre el backdrop de app. La flecha de
// regresar es hermana del contenido grabado (nunca dentro de él),
// para no muestrearse a sí misma.
@Composable
fun ArtistScreen(
    artist: ArtistPage?,
    item: MediaItem,
    isLoading: Boolean,
    resolvedArtists: Map<String, String>,
    onResolveArtists: (List<String>) -> Unit,
    onClose: () -> Unit,
    onPlayShuffle: () -> Unit,
    onTrackClick: (Int) -> Unit,
    onDownloadClick: (MediaItem) -> Unit,
    onSectionClick: (MediaItem) -> Unit,
    onArtistClick: (browseId: String, name: String) -> Unit,
    onScrollingChanged: (Boolean) -> Unit = {},
    bottomContentPadding: PaddingValues = PaddingValues(bottom = 176.dp),
    modifier: Modifier = Modifier
) {
    // Los nombres de artista de las rolas y secciones se resuelven
    // a su browseId para volverlos clicables; el que no resuelve
    // queda como texto plano.
    LaunchedEffect(artist) {
        artist?.let { page ->
            onResolveArtists(
                page.topSongs.map { it.channel } +
                    page.sections.flatMap { section -> section.items.map { it.channel } }
            )
        }
    }

    val screenBackdrop = rememberLocalBackdrop()
    CompositionLocalProvider(LocalMenuBackdrop provides screenBackdrop) {
        Box(modifier = modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .localBackdrop(screenBackdrop)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxSize()
                ) {
                    val listState = rememberLazyListState()
                    LaunchedEffect(listState.isScrollInProgress) {
                        onScrollingChanged(listState.isScrollInProgress)
                    }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            bottom = bottomContentPadding.calculateBottomPadding() + 16.dp
                        )
                    ) {
                        // Foto a sangre completa con el nombre encima
                        // (BitChord ArtistHeader: la foto corre hasta
                        // arriba bajo la barra y el nombre va abajo).
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(300.dp)
                            ) {
                                AsyncImage(
                                    model = artist?.thumbnailUrl?.takeIf { it.isNotBlank() }
                                        ?: item.thumbnailUrl,
                                    contentDescription = item.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            Brush.verticalGradient(
                                                colors = listOf(
                                                    Color.Transparent,
                                                    Color.Black.copy(alpha = 0.45f),
                                                    MaterialTheme.colorScheme.background
                                                )
                                            )
                                        )
                                )
                                Column(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = artist?.name?.takeIf { it.isNotBlank() }
                                            ?: item.title,
                                        style = MaterialTheme.typography.headlineLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center
                                    )
                                    val monthly = artist?.monthlyListeners.orEmpty()
                                    if (monthly.isNotBlank()) {
                                        Text(
                                            text = monthly,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = Color.White.copy(alpha = 0.8f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }
                        }

                        if (artist == null) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 48.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(28.dp),
                                            strokeWidth = 2.5.dp
                                        )
                                        Text(
                                            text = "Cargando artista…",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        } else {
                            // Fila de acciones (BitChord ActionRow):
                            // un solo botón "Reproducir" que suena
                            // aleatoria (ver playArtistShuffle).
                            item {
                                val playSource = remember { MutableInteractionSource() }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp)
                                        .height(52.dp)
                                        .glassCard(
                                            shape = RoundedCornerShape(24.dp),
                                            fallbackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                        )
                                        .mornyePress(playSource)
                                        .clickable(
                                            interactionSource = playSource,
                                            indication = null,
                                            enabled = !isLoading && artist.topSongs.isNotEmpty()
                                        ) { onPlayShuffle() }
                                        .testTag("artist_play_button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = null,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Text(
                                            text = "Reproducir",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }

                            // Las más escuchadas (BitChord: "Top
                            // songs", 4 por columna, máx. 20, con
                            // snap al paginar de lado).
                            if (artist.topSongs.isNotEmpty()) {
                                item {
                                    Text(
                                        text = "Más escuchadas",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        modifier = Modifier.padding(
                                            start = 20.dp,
                                            end = 20.dp,
                                            top = 16.dp,
                                            bottom = 12.dp
                                        )
                                    )
                                }
                                item {
                                    val top = artist.topSongs.take(20)
                                    val columns = top.chunked(4)
                                    BoxWithConstraints(
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        val columnWidth = maxWidth * 0.86f
                                        val rowState = rememberLazyListState()
                                        LazyRow(
                                            state = rowState,
                                            contentPadding = PaddingValues(horizontal = 20.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            flingBehavior = rememberSnapFlingBehavior(rowState)
                                        ) {
                                            itemsIndexed(
                                                columns,
                                                key = { index, _ -> "top_col_$index" }
                                            ) { columnIndex, column ->
                                                Column(modifier = Modifier.width(columnWidth)) {
                                                    column.forEachIndexed { colIndex, track ->
                                                        val absoluteIndex = columnIndex * 4 + colIndex
                                                        ArtistTrackRow(
                                                            index = absoluteIndex,
                                                            track = track,
                                                            resolvedArtists = resolvedArtists,
                                                            onArtistClick = onArtistClick,
                                                            onTrackClick = { onTrackClick(absoluteIndex) },
                                                            onDownloadClick = onDownloadClick
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Estanterías del artista (BitChord:
                            // "Albums / Singles & EPs carousels"):
                            // título real del servidor + carrusel de
                            // tarjetas. Tocar una abre su detalle (o
                            // suena, si es rola/video).
                            itemsIndexed(
                                artist.sections,
                                key = { index, section -> "artist_section_${index}_${section.title}" }
                            ) { _, section ->
                                Column(
                                    modifier = Modifier.padding(top = 22.dp)
                                ) {
                                    Text(
                                        text = section.title,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        modifier = Modifier.padding(
                                            start = 20.dp,
                                            end = 20.dp,
                                            bottom = 12.dp
                                        )
                                    )
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 20.dp),
                                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        itemsIndexed(
                                            section.items,
                                            key = { _, sectionItem -> "artist_card_${sectionItem.id}" }
                                        ) { _, sectionItem ->
                                            Column(
                                                modifier = Modifier
                                                    .width(150.dp)
                                                    .clickable { onSectionClick(sectionItem) }
                                            ) {
                                                AsyncImage(
                                                    model = sectionItem.thumbnailUrl,
                                                    contentDescription = sectionItem.title,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier
                                                        .width(150.dp)
                                                        .aspectRatio(1f)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                                )
                                                Spacer(modifier = Modifier.height(8.dp))
                                                Text(
                                                    text = sectionItem.title,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onBackground,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (sectionItem.channel.isNotBlank()) {
                                                    Text(
                                                        text = sectionItem.channel,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Acerca del artista (BitChord AboutSection
                            // al pie): la descripción de Wikipedia que
                            // trae el browse + oyentes mensuales.
                            val description = artist.description
                            if (description.isNotBlank() || artist.monthlyListeners.isNotBlank()) {
                                item {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 20.dp, end = 20.dp, top = 28.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "Acerca del artista",
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onBackground
                                        )
                                        if (artist.monthlyListeners.isNotBlank()) {
                                            Text(
                                                text = artist.monthlyListeners,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (description.isNotBlank()) {
                                            Text(
                                                text = description,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Flecha de regresar con vidrio real (punto 7): hermana
            // del contenido grabado — su vidrio muestrea el artista
            // sin grabarse a sí misma — y dentro del provider.
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(start = 12.dp, top = 8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .glassCircleButton()
                        .clickable { onClose() }
                        .testTag("artist_back_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Atrás",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

// Una rola de las más escuchadas: número, título, artistas
// clicables por separado, duración y descarga.
@Composable
private fun ArtistTrackRow(
    index: Int,
    track: MediaItem,
    resolvedArtists: Map<String, String>,
    onArtistClick: (browseId: String, name: String) -> Unit,
    onTrackClick: () -> Unit,
    onDownloadClick: (MediaItem) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onTrackClick,
        shape = RoundedCornerShape(10.dp),
        color = Color.Transparent,
        modifier = modifier
            .fillMaxWidth()
            .testTag("artist_track_${track.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "${index + 1}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(24.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (track.channel.isNotBlank()) {
                    ArtistNamesText(
                        channel = track.channel,
                        resolvedArtists = resolvedArtists,
                        onArtistClick = onArtistClick
                    )
                }
            }
            if (track.durationSeconds > 0L) {
                Text(
                    text = formatDuration(track.durationSeconds),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            androidx.compose.material3.IconButton(
                onClick = { onDownloadClick(track) },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = "Descargar",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

// Los nombres de artista de una canción, cada uno su propio enlace
// (v1.11.0, punto 6): "Artista", "Artista And Artista",
// "Artista, Artista", "Artista, Artista, Artista, Artista and
// Artista". Cada nombre resuelto a su browseId es clicable (color
// primario); el que no resolvió queda como texto plano, sin romper
// la UI. Reutilizable en tarjetas, reproductor y detalle — hoy se
// usa en ListDetailScreen y ArtistScreen; DiscoverScreen,
// SearchScreen y PlayerUi (archivos de otros agentes) lo pueden
// importar de aquí.
//
// (v1.12.0) singleLine = true: UNA sola línea con "..." si no
// caben — la pastilla del mini reproductor y el header compacto
// del reproductor NO crecen por muchos artistas (altura fija).
@Composable
fun ArtistNamesText(
    channel: String,
    resolvedArtists: Map<String, String>,
    onArtistClick: (browseId: String, name: String) -> Unit,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    singleLine: Boolean = false,
    modifier: Modifier = Modifier
) {
    val names = remember(channel) { splitArtistNames(channel) }
    if (names.isEmpty()) return
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(0.dp),
        maxLines = if (singleLine) 1 else Int.MAX_VALUE,
        overflow = if (singleLine) FlowRowOverflow.Ellipsis else FlowRowOverflow.Visible
    ) {
        names.forEachIndexed { index, name ->
            if (index > 0) {
                Text(text = ", ", style = style, color = color)
            }
            val browseId = resolvedArtists[normalizedArtistName(name)]
            if (browseId != null) {
                Text(
                    text = name,
                    style = style,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { onArtistClick(browseId, name) }
                )
            } else {
                Text(
                    text = name,
                    style = style,
                    color = color,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
