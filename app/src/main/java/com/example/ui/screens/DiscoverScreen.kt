package com.example.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.ytdlp.YoutubeDlRepository.HomeSection
import com.example.model.MediaItem
import com.example.ui.viewmodel.DiscoverUiState

// Inicio (Explorar) como el HOME de BitChord (sharedUi/.../ui/screens/
// HomeScreen.kt, constantes en ui/components/Common.kt), NO como su
// pestaña Explore: LazyColumn vertical con secciones en el ORDEN DEL
// SERVIDOR, sin inventar secciones. Gutter global PAGE_GUTTER 16dp.
// Tipografía ya copiada exacta en Type.kt (titleMedium 16sp Medium
// +0.05sp, bodyMedium 14sp +0.3sp, displayLarge 34sp Bold −0.5sp).
private val PAGE_GUTTER = 16.dp

// Todo el feed levantado 28dp (HOME_TITLE_LIFT de BitChord): el
// contentPadding superior base (36dp) se reduce en 28dp → 8dp.
private val HOME_TITLE_LIFT = 28.dp

// Ancho de las tarjetas de estantería (SHELF_CARD_WIDTH de BitChord).
private val SHELF_CARD_WIDTH = 150.dp

// Rolas por columna en las estanterías de LISTA (RECENT_TRACKS_PER_
// COLUMN de BitChord).
private const val RECENT_TRACKS_PER_COLUMN = 4

// Inicio (Explorar): solo el encabezado y las secciones reales de
// YouTube Music. La búsqueda vive en su propia pestaña "Buscar" del
// menú de abajo.
@Composable
fun DiscoverScreen(
    state: DiscoverUiState,
    onCardClick: (MediaItem, List<MediaItem>) -> Unit,
    onVideoClick: (MediaItem, List<MediaItem>) -> Unit,
    onArtistClick: (String, String) -> Unit = { _, _ -> },
    onResolveArtists: (List<String>) -> Unit = {},
    onRefreshHome: () -> Unit = {},
    onScrollingChanged: (Boolean) -> Unit = {},
    bottomContentPadding: PaddingValues = PaddingValues(bottom = 104.dp),
    // Id de YouTube de la rola que suena ahora (null si no suena
    // nada): la fila compacta muestra las barras de ecualizador sobre
    // el arte. Lo pasa MainActivity desde playerState.
    playingId: String? = null,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        // Ancho de columna de las estanterías de LISTA: min(88% del
        // ancho, 400dp).
        val listColumnWidth = minOf(maxWidth * 0.88f, 400.dp)

        // Mientras la lista se desplaza, el vidrio pasa a esmerilado
        // (sin lente) para no re-renderizar en cada frame del scroll.
        val listState = rememberLazyListState()
        LaunchedEffect(listState.isScrollInProgress) {
            onScrollingChanged(listState.isScrollInProgress)
        }

        // Nombres de artista clicables (v1.11.0, punto 6): resuelve los
        // canales visibles a su browseId de artista.
        LaunchedEffect(state.homeSections) {
            onResolveArtists(state.homeSections.flatMap { it.items }.map { it.channel })
        }

        // Pull-to-refresh (v1.10): jalar para abajo vuelve a pedir las
        // secciones a music.youtube.com; las viejas se quedan visibles
        // mientras llegan las nuevas.
        PullToRefreshBox(
            isRefreshing = state.isLoadingHomeSections && state.homeSections.isNotEmpty(),
            onRefresh = onRefreshHome,
            modifier = Modifier.fillMaxSize()
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = 36.dp - HOME_TITLE_LIFT,
                    bottom = bottomContentPadding.calculateBottomPadding() + 16.dp
                )
            ) {
                // Encabezado (Home de BitChord): SOLO el wordmark/logo,
                // sin texto ("Listen now" está comentado en BitChord).
                // Altura del logo = displayLarge × 0.9 ≈ 30.6dp. El
                // wordmark de BitChord es 730/484; el nuestro es
                // cuadrado (512×512), así que la altura manda y el
                // ancho queda igual. Fila con padding inferior 14dp.
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = PAGE_GUTTER,
                                end = PAGE_GUTTER,
                                bottom = 14.dp
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(
                            painter = painterResource(R.drawable.pocoyitube_logo),
                            contentDescription = stringResource(R.string.app_name),
                            modifier = Modifier.height(30.6.dp)
                        )
                    }
                }

                if (state.isResolvingStream) {
                    item {
                        Column(modifier = Modifier.padding(horizontal = PAGE_GUTTER)) {
                            ExpressiveLoadingBlock(
                                label = "Cargando ${state.resolvingTitle ?: "rola"}…"
                            )
                        }
                    }
                }

                // Inicio solo-música: secciones REALES de YouTube Music
                // en el orden del servidor. Cada sección que falle o
                // venga vacía simplemente no se muestra.
                if (state.isLoadingHomeSections && state.homeSections.isEmpty()) {
                    item {
                        Column(modifier = Modifier.padding(horizontal = PAGE_GUTTER)) {
                            ExpressiveLoadingBlock(label = "Cargando música…")
                        }
                    }
                } else {
                    // Videos INTERCALADOS en el orden del servidor, no
                    // agrupados al final ni renombrados a "Videos"
                    // (v1.10.5, Home de BitChord).
                    state.homeSections.forEach { section ->
                        when {
                            isVideoSection(section.title) -> {
                                item {
                                    VideoHomeSection(
                                        section = section,
                                        onVideoClick = onVideoClick,
                                        resolvedArtists = state.resolvedArtists,
                                        onArtistClick = onArtistClick
                                    )
                                }
                            }
                            section.isList -> {
                                item {
                                    ListHomeSection(
                                        section = section,
                                        columnWidth = listColumnWidth,
                                        onCardClick = onCardClick,
                                        playingId = playingId,
                                        resolvedArtists = state.resolvedArtists,
                                        onArtistClick = onArtistClick
                                    )
                                }
                            }
                            else -> {
                                item {
                                    MusicHomeSection(
                                        section = section,
                                        onCardClick = onCardClick,
                                        resolvedArtists = state.resolvedArtists,
                                        onArtistClick = onArtistClick
                                    )
                                }
                            }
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

// Encabezado de sección (SectionHeader de BitChord): Row con padding
// horizontal 16dp y vertical 10dp; título titleMedium (máx 2 líneas)
// + subtítulo opcional bodyMedium en onSurfaceVariant. Sin "Show all":
// el parser no trae navegación de sección, y no se inventa.
// Sin divisor entre secciones.
@Composable
private fun SectionHeader(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

// Estantería de LISTA (Home de BitChord): la primera si se llama
// "Recents" y todas las de layout LIST ("Listen again", "Quick
// picks") van como lista de filas compactas en pager horizontal, NO
// como tarjetas: 4 rolas por columna, ancho de columna min(88% del
// ancho, 400dp), separación entre columnas 12dp, sección con padding
// inferior 26dp.
@Composable
private fun ListHomeSection(
    section: HomeSection,
    columnWidth: Dp,
    onCardClick: (MediaItem, List<MediaItem>) -> Unit,
    playingId: String?,
    resolvedArtists: Map<String, String> = emptyMap(),
    onArtistClick: (String, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val rowState = rememberLazyListState()
    val columns = section.items.chunked(RECENT_TRACKS_PER_COLUMN)
    Column(modifier = modifier.padding(bottom = 26.dp)) {
        SectionHeader(title = section.title)
        LazyRow(
            state = rowState,
            flingBehavior = rememberSnapFlingBehavior(rowState),
            contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(
                columns,
                key = { column -> "list_${section.title}_${column.firstOrNull()?.id}" }
            ) { column ->
                Column(modifier = Modifier.width(columnWidth)) {
                    column.forEach { item ->
                        CompactTrackRow(
                            item = item,
                            isPlaying = item.id == playingId,
                            onClick = { onCardClick(item, section.items) },
                            resolvedArtists = resolvedArtists,
                            onArtistClick = onArtistClick
                        )
                    }
                }
            }
        }
    }
}

// Fila compacta (CompactTrackRow de BitChord): arte 48dp, radio 7dp,
// gap arte→texto 12dp, padding vertical 4dp por fila; título
// titleMedium 1 línea, subtítulo bodyMedium 1 línea; si suena,
// barras de ecualizador sobre el arte. Sin botón ⋯: la app no tiene
// long-press en tarjetas, así que no hay menú que abrir desde aquí
// (la descarga sigue en el reproductor).
@Composable
private fun CompactTrackRow(
    item: MediaItem,
    resolvedArtists: Map<String, String> = emptyMap(),
    onArtistClick: (String, String) -> Unit = { _, _ -> },
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(7.dp),
        color = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("compact_track_${item.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                AsyncImage(
                    model = item.thumbnailUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                if (isPlaying) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.35f)),
                        contentAlignment = Alignment.Center
                    ) {
                        EqualizerBars()
                    }
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                ArtistNamesText(
                    channel = item.channel,
                    resolvedArtists = resolvedArtists,
                    onArtistClick = onArtistClick,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// Barras de ecualizador animadas (3 barras blancas sobre el arte de
// la rola que suena).
@Composable
private fun EqualizerBars(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "eqBars")
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        listOf(0, 1, 2).forEach { bar ->
            val height by transition.animateFloat(
                initialValue = 4f,
                targetValue = 12f,
                animationSpec = infiniteRepeatable(
                    animation = tween(
                        durationMillis = 350 + bar * 120,
                        easing = FastOutSlowInEasing
                    ),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "eqBar$bar"
            )
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(height.dp)
                    .background(Color.White, RoundedCornerShape(1.5.dp))
            )
        }
    }
}

// Estantería de videos (Home de BitChord): ancho 248dp, aspecto 16:9,
// radio 12dp, gap portada→texto 10dp. Título real de la sección, sin
// renombrar. Sin botones bajo el texto (acción = tap).
@Composable
private fun VideoHomeSection(
    section: HomeSection,
    onVideoClick: (MediaItem, List<MediaItem>) -> Unit,
    resolvedArtists: Map<String, String> = emptyMap(),
    onArtistClick: (String, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val rowState = rememberLazyListState()
    Column(modifier = modifier.padding(bottom = 26.dp)) {
        SectionHeader(title = section.title)
        LazyRow(
            state = rowState,
            flingBehavior = rememberSnapFlingBehavior(rowState),
            contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(section.items, key = { "video_${section.title}_${it.id}" }) { item ->
                VideoCard(
                    item = item,
                    onClick = { onVideoClick(item, section.items) },
                    resolvedArtists = resolvedArtists,
                    onArtistClick = onArtistClick
                )
            }
        }
    }
}

@Composable
private fun VideoCard(
    item: MediaItem,
    resolvedArtists: Map<String, String> = emptyMap(),
    onArtistClick: (String, String) -> Unit = { _, _ -> },
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Tarjeta de video 16:9: se reproduce como video en el
    // reproductor, no como canción de streaming.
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
                    .clip(RoundedCornerShape(12.dp))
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
                modifier = Modifier.padding(start = 2.dp, end = 2.dp, top = 10.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                ArtistNamesText(
                    channel = item.channel,
                    resolvedArtists = resolvedArtists,
                    onArtistClick = onArtistClick,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// Estantería de carrusel (Home de BitChord): tarjetas cuadradas
// 150dp, radio 12dp, separación 14dp, gap portada→texto 10dp, título
// titleMedium 1 línea, subtítulo bodyMedium 1 línea, sección con
// padding inferior 26dp. Sin botones bajo el texto (acción = tap);
// la descarga y el video siguen en el reproductor.
@Composable
private fun MusicHomeSection(
    section: HomeSection,
    onCardClick: (MediaItem, List<MediaItem>) -> Unit,
    resolvedArtists: Map<String, String> = emptyMap(),
    onArtistClick: (String, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val rowState = rememberLazyListState()
    Column(modifier = modifier.padding(bottom = 26.dp)) {
        SectionHeader(title = section.title)
        LazyRow(
            state = rowState,
            flingBehavior = rememberSnapFlingBehavior(rowState),
            contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(section.items, key = { "home_${section.title}_${it.id}" }) { item ->
                MusicCard(
                    item = item,
                    onClick = { onCardClick(item, section.items) },
                    resolvedArtists = resolvedArtists,
                    onArtistClick = onArtistClick
                )
            }
        }
    }
}

@Composable
private fun MusicCard(
    item: MediaItem,
    resolvedArtists: Map<String, String> = emptyMap(),
    onArtistClick: (String, String) -> Unit = { _, _ -> },
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .width(SHELF_CARD_WIDTH)
            .testTag("music_card_${item.id}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .border(
                        1.dp,
                        Color.White.copy(alpha = 0.15f),
                        RoundedCornerShape(12.dp)
                    )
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
                modifier = Modifier.padding(start = 2.dp, end = 2.dp, top = 10.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                ArtistNamesText(
                    channel = item.channel,
                    resolvedArtists = resolvedArtists,
                    onArtistClick = onArtistClick,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// OMITIDO EXPLÍCITAMENTE (v1.10.5, verificado 2026-12-07 con el home
// real de music.youtube.com, FEmusic_home, cliente WEB_REMIX):
// - "Top Picks for You": tarjetas altas 3:4 (TOP_PICK_RATIO 0.75,
//   ancho min(60%, 280dp), radio 12dp, caption con eyebrow 13sp y
//   título 17sp SemiBold). FEmusic_home NO trae ninguna estantería
//   con ese título ni datos de "top picks": las secciones reales que
//   llegan son carruseles ("Entra en el espíritu navideño", "Mixes
//   de canciones", ...) y listas. Inventarla sería inventar datos.
// - "Find Your Mood": mosaicos cuadrados 150dp después de la 1ª
//   estantería, con enlace "Show all". FEmusic_home NO trae sección
//   de moods (el parser solo extrae musicCarouselShelfRenderer /
//   musicShelfRenderer) y no hay datos reales de moods que mostrar.
// Si el servidor llega a traerlas, se agregan con los valores de
// BitChord ya documentados arriba.
