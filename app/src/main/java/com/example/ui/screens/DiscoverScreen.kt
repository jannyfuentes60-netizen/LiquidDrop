package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.ytdlp.YoutubeDlRepository.HomeSection
import com.example.model.MediaItem
import com.example.ui.viewmodel.DiscoverUiState

// Inicio (Explorar): solo el encabezado y las secciones de música de
// YouTube Music. La búsqueda vive en su propia pestaña "Buscar" del
// menú de abajo.
@Composable
fun DiscoverScreen(
    state: DiscoverUiState,
    onCardClick: (MediaItem, List<MediaItem>) -> Unit,
    onVideoClick: (MediaItem, List<MediaItem>) -> Unit,
    onDownloadClick: (MediaItem) -> Unit,
    onRefreshHome: () -> Unit = {},
    onScrollingChanged: (Boolean) -> Unit = {},
    bottomContentPadding: PaddingValues = PaddingValues(bottom = 104.dp),
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        val columns = if (maxWidth >= 680.dp) 2 else 1

        // Mientras la lista se desplaza, el vidrio pasa a esmerilado
        // (sin lente) para no re-renderizar en cada frame del scroll.
        val gridState = rememberLazyGridState()
        LaunchedEffect(gridState.isScrollInProgress) {
            onScrollingChanged(gridState.isScrollInProgress)
        }

        // Las secciones de video de YouTube Music ("Videos musicales",
        // etc.) van APARTE, en su propia sección al final (v1.10): las
        // canciones se reproducen como streaming normal y los videos
        // como video 16:9.
        val videoSections = state.homeSections.filter { isVideoSection(it.title) }
        val songSections = state.homeSections.filter { !isVideoSection(it.title) }

        // Pull-to-refresh (v1.10): jalar para abajo vuelve a pedir las
        // secciones a music.youtube.com; las viejas se quedan visibles
        // mientras llegan las nuevas.
        PullToRefreshBox(
            isRefreshing = state.isLoadingHomeSections && state.homeSections.isNotEmpty(),
            onRefresh = onRefreshHome,
            modifier = Modifier.fillMaxSize()
        ) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 12.dp,
                    bottom = bottomContentPadding.calculateBottomPadding() + 16.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Encabezado: solo el icono y el nombre, sin nada más.
                item(span = { GridItemSpan(columns) }) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(
                            painter = painterResource(R.drawable.pocoyitube_logo),
                            contentDescription = stringResource(R.string.app_name),
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }

                if (state.isResolvingStream) {
                    item(span = { GridItemSpan(columns) }) {
                        ExpressiveLoadingBlock(
                            label = "Cargando ${state.resolvingTitle ?: "rola"}…"
                        )
                    }
                }

                // Inicio solo-música: secciones horizontales con rolas
                // reales de YouTube. Cada sección que falle o venga vacía
                // simplemente no se muestra.
                if (state.isLoadingHomeSections && state.homeSections.isEmpty()) {
                    item(span = { GridItemSpan(columns) }) {
                        ExpressiveLoadingBlock(label = "Cargando música…")
                    }
                } else {
                    songSections.forEach { section ->
                        item(span = { GridItemSpan(columns) }) {
                            MusicHomeSection(
                                section = section,
                                onCardClick = onCardClick,
                                onVideoClick = onVideoClick,
                                onDownloadClick = onDownloadClick
                            )
                        }
                    }
                    // Videos aparte, al final (v1.10).
                    videoSections.forEach { section ->
                        item(span = { GridItemSpan(columns) }) {
                            VideoHomeSection(
                                section = section,
                                onVideoClick = onVideoClick,
                                onDownloadClick = onDownloadClick
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun isVideoSection(title: String): Boolean {
    val lower = title.lowercase()
    return lower.contains("video") || lower.contains("vídeo")
}

@Composable
private fun VideoHomeSection(
    section: HomeSection,
    onVideoClick: (MediaItem, List<MediaItem>) -> Unit,
    onDownloadClick: (MediaItem) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            text = "Videos",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(section.items, key = { "video_${section.title}_${it.id}" }) { item ->
                VideoCard(
                    item = item,
                    onClick = { onVideoClick(item, section.items) },
                    onDownloadClick = { onDownloadClick(item) }
                )
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(top = 4.dp),
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
    }
}

@Composable
private fun VideoCard(
    item: MediaItem,
    onClick: () -> Unit,
    onDownloadClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Tarjeta de video 16:9, como en la búsqueda: se reproduce como
    // video en el reproductor, no como canción de streaming.
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .width(248.dp)
            .testTag("video_card_${item.id}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                AsyncImage(
                    model = item.thumbnailUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Column(
                modifier = Modifier.padding(start = 2.dp, end = 2.dp, top = 8.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.channel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    IconButton(
                        onClick = onDownloadClick,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = stringResource(R.string.label_download_now),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MusicHomeSection(
    section: HomeSection,
    onCardClick: (MediaItem, List<MediaItem>) -> Unit,
    onVideoClick: (MediaItem, List<MediaItem>) -> Unit,
    onDownloadClick: (MediaItem) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            text = section.title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(section.items, key = { "home_${section.title}_${it.id}" }) { item ->
                MusicCard(
                    item = item,
                    onClick = { onCardClick(item, section.items) },
                    onVideoClick = { onVideoClick(item, section.items) },
                    onDownloadClick = { onDownloadClick(item) }
                )
            }
        }
        // Divisor sutil entre secciones: jerarquía clara sin cargar.
        HorizontalDivider(
            modifier = Modifier.padding(top = 4.dp),
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
    }
}

@Composable
private fun MusicCard(
    item: MediaItem,
    onClick: () -> Unit,
    onVideoClick: () -> Unit,
    onDownloadClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Tarjeta limpia tipo Apple Music: sin fondo, la imagen manda.
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .width(152.dp)
            .testTag("music_card_${item.id}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                AsyncImage(
                    model = item.thumbnailUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Column(
                modifier = Modifier.padding(start = 2.dp, end = 2.dp, top = 8.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.channel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    IconButton(
                        onClick = onVideoClick,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Movie,
                            contentDescription = "Ver video",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onDownloadClick,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = stringResource(R.string.label_download_now),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}
