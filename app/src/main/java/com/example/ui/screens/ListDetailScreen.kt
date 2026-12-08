package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.model.MediaItem
import com.example.model.formatDuration
import com.example.ui.components.glassCard
import com.example.ui.components.glassCircleButton
import com.example.ui.components.mornyePress

// Pantalla de una playlist/álbum de YouTube Music: portada grande,
// nombre, botón Reproducir y la lista de rolas para elegir. Picarle
// a una rola la suena con las siguientes en cola.
//
// Rediseño v1.11.0 (punto 11) inspirado en el ReleaseHeader del
// DetailScreen de BitChord
// (app/src/main/java/com/music/bitchord/ui/screens/DetailScreen.kt):
// la portada centrada como en Apple Music, el título, el crédito y
// el meta debajo, y la fila de acciones con el botón Reproducir.
// El crédito (artista del álbum/lista) y el artista de cada rola
// son enlaces clicables por separado (ArtistNamesText, punto 6).
// La flecha de regresar y el botón Reproducir llevan vidrio
// (punto 7): glassCircleButton / glassCard de Glass.kt.
@Composable
fun ListDetailScreen(
    list: MediaItem,
    tracks: List<MediaItem>,
    isLoading: Boolean,
    onClose: () -> Unit,
    onPlayAll: () -> Unit,
    onTrackClick: (Int) -> Unit,
    onDownloadClick: (MediaItem) -> Unit,
    onScrollingChanged: (Boolean) -> Unit = {},
    // v1.10.2 (punto 1): antes el fondo era 32dp fijo y la
    // mini-pastilla tapaba las últimas rolas; ahora viene del mismo
    // padding central que las otras 4 pantallas (MainActivity).
    bottomContentPadding: PaddingValues = PaddingValues(bottom = 176.dp),
    // Artistas resueltos a su browseId (clave = nombre plegado) y
    // resolución por nombre (v1.11.0, punto 6).
    resolvedArtists: Map<String, String> = emptyMap(),
    onResolveArtists: (List<String>) -> Unit = {},
    onArtistClick: (browseId: String, name: String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    // Los artistas de la lista y de sus rolas se resuelven a su
    // browseId para volverlos clicables; el que no resuelve queda
    // como texto plano.
    LaunchedEffect(tracks, list) {
        onResolveArtists(tracks.map { it.channel } + listOf(list.channel))
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = modifier.fillMaxSize()
    ) {
        // Mientras la lista se desplaza, el vidrio pasa a esmerilado
        // (sin lente) para no re-renderizar en cada frame del scroll.
        val listState = rememberLazyListState()
        LaunchedEffect(listState.isScrollInProgress) {
            onScrollingChanged(listState.isScrollInProgress)
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 8.dp,
                bottom = bottomContentPadding.calculateBottomPadding() + 16.dp
            )
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val backSource = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .glassCircleButton()
                            .mornyePress(backSource)
                            .clickable(
                                interactionSource = backSource,
                                indication = null,
                                onClick = onClose
                            )
                            .testTag("list_back_button"),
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

            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = list.thumbnailUrl,
                        contentDescription = list.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(220.dp)
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    )
                }
            }

            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = list.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    if (list.channel.isNotBlank()) {
                        ArtistNamesText(
                            channel = list.channel,
                            resolvedArtists = resolvedArtists,
                            onArtistClick = onArtistClick
                        )
                    }
                    if (!isLoading) {
                        Text(
                            text = if (tracks.size == 1) "1 canción" else "${tracks.size} canciones",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            item {
                val playAllSource = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp, bottom = 8.dp)
                        .height(52.dp)
                        .glassCard(
                            shape = RoundedCornerShape(24.dp),
                            fallbackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                        .mornyePress(playAllSource)
                        .clickable(
                            interactionSource = playAllSource,
                            indication = null,
                            enabled = !isLoading && tracks.isNotEmpty()
                        ) { onPlayAll() }
                        .testTag("list_play_all_button"),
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

            if (isLoading) {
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
                                text = "Cargando lista…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(tracks, key = { _, track -> "list_${track.id}" }) { index, track ->
                    Surface(
                        onClick = { onTrackClick(index) },
                        shape = RoundedCornerShape(10.dp),
                        color = androidx.compose.ui.graphics.Color.Transparent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("list_track_${track.id}")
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
                            IconButton(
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
            }
        }
    }
}
