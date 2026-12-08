package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.example.data.local.DownloadEntity
import com.example.data.ytdlp.YoutubeDlRepository.HomeSection
import com.example.model.DownloadStatus
import com.example.model.MediaItem
import com.example.ui.components.EditHomeButton
import com.example.ui.components.HomeCardItem
import com.example.ui.components.HomeLayoutRow
import com.example.ui.components.HomeSectionIds
import com.example.ui.components.MornyeMotion
import com.example.ui.components.QuickPlayGrid
import com.example.ui.components.SquareShelf
import com.example.ui.components.TopPicksShelf
import com.example.ui.components.glassCircleButton
import com.example.ui.components.menuFrost
import com.example.ui.components.mornyePress
import com.example.ui.viewmodel.DiscoverUiState
import com.example.ui.viewmodel.HomeLayoutEntry

// Inicio estilo Mornye (lib/screens/home_tab.dart, home_tab_intro.dart,
// home_tab_quick.dart): título "Inicio" con botón de perfil, secciones
// Top Picks for You / Recently Played / Quick play / Añadidos
// recientemente / Recommended for you en el orden de Edit Home, y
// después las secciones reales de YouTube Music en el orden del
// servidor. Solo datos reales (ver MornyeHome.kt); una sección sin
// contenido no deja hueco: desaparece. Sin Spotify ni Deezer.
// La búsqueda vive en su propia pestaña "Buscar".
private val PAGE_GUTTER = 16.dp

// Todo el feed levantado 28dp (HOME_TITLE_LIFT de BitChord): el
// contentPadding superior base (36dp) se reduce en 28dp → 8dp.
private val HOME_TITLE_LIFT = 28.dp

// Ancho de las tarjetas de estantería (SHELF_CARD_WIDTH de BitChord).
private val SHELF_CARD_WIDTH = 150.dp

// Rolas por columna en las estanterías de LISTA (RECENT_TRACKS_PER_
// COLUMN de BitChord).
private const val RECENT_TRACKS_PER_COLUMN = 4

private const val LOCAL_ID_PREFIX = "local:"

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
    // Datos reales del inicio Mornye (v1.12.0).
    recentlyPlayed: List<MediaItem> = emptyList(),
    downloads: List<DownloadEntity> = emptyList(),
    homeLayout: List<HomeLayoutEntry> = HomeSectionIds.DEFAULT_ORDER.map { HomeLayoutEntry(it, true) },
    onLocalClick: (DownloadEntity) -> Unit = {},
    onProfileClick: () -> Unit = {},
    onGoSearch: () -> Unit = {},
    onMoveHomeSection: (String, Boolean) -> Unit = { _, _ -> },
    onToggleHomeSection: (String, Boolean) -> Unit = { _, _ -> },
    onResetHomeLayout: () -> Unit = {},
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

        // Las locales del historial se abren como archivo local, no
        // como stream: el id "local:<entityId>" las delata.
        fun handleCardClick(item: MediaItem, list: List<MediaItem>) {
            if (item.id.startsWith(LOCAL_ID_PREFIX)) {
                val entity = downloads.firstOrNull {
                    "$LOCAL_ID_PREFIX${it.id}" == item.id
                } ?: return
                onLocalClick(entity)
            } else {
                onCardClick(item, list)
            }
        }

        fun toHomeItem(item: MediaItem): HomeCardItem? {
            return if (item.id.startsWith(LOCAL_ID_PREFIX)) {
                downloads.firstOrNull { "$LOCAL_ID_PREFIX${it.id}" == item.id }
                    ?.let { HomeCardItem.Local(it) }
            } else {
                HomeCardItem.Stream(item)
            }
        }

        // Biblioteca real: descargas completadas, las más nuevas primero.
        val completedDownloads = remember(downloads) {
            downloads.filter { DownloadStatus.fromValue(it.status) == DownloadStatus.COMPLETED }
                .sortedByDescending { it.createdAt }
        }

        // Top Picks for You (Mornye §3.3): la sección de mixes de YT
        // Music (si la hay; si no, la primera estantería de carrusel)
        // intercalada con hasta 3 de la Biblioteca.
        val mixesSection = remember(state.homeSections) {
            state.homeSections.firstOrNull {
                !it.isList && it.title.contains("mix", ignoreCase = true)
            } ?: state.homeSections.firstOrNull { !it.isList }
        }
        val topPicks = remember(mixesSection, completedDownloads) {
            val streams = mixesSection?.items
                ?.filter { it.browseId == null }
                ?.take(8)
                ?.map { HomeCardItem.Stream(it) }
                .orEmpty()
            val library = completedDownloads.take(3).map { HomeCardItem.Local(it) }
            if (streams.isEmpty() && library.isEmpty()) return@remember emptyList<HomeCardItem>()
            val out = mutableListOf<HomeCardItem>()
            var libIdx = 0
            streams.forEachIndexed { index, item ->
                out += item
                if ((index + 1) % 2 == 0 && libIdx < library.size) {
                    out += library[libIdx++]
                }
            }
            while (libIdx < library.size) out += library[libIdx++]
            out
        }

        // Recently Played (Mornye §3.3): historial real, máx. 10.
        val recentlyPlayedItems = remember(recentlyPlayed, downloads) {
            recentlyPlayed.mapNotNull { toHomeItem(it) }.take(10)
        }

        // Quick play (Mornye home_tab_quick.dart): 9 rolas, rotación
        // diaria sobre la Biblioteca + el feed.
        val quickPlayItems = remember(completedDownloads, state.homeSections) {
            val pool = mutableListOf<HomeCardItem>()
            pool += completedDownloads.map { HomeCardItem.Local(it) }
            state.homeSections.firstOrNull { !it.isList }?.items
                ?.filter { it.browseId == null }
                ?.map { HomeCardItem.Stream(it) }
                ?.let { pool += it }
            if (pool.isEmpty()) return@remember emptyList<HomeCardItem>()
            val day = System.currentTimeMillis() / 86_400_000L
            val start = ((day * 31) % pool.size).toInt()
            val picked = (0 until 9).map { pool[(start + it) % pool.size] }
            picked.distinctBy { it.key }
        }

        // Añadidos recientemente (Mornye §3.3): Biblioteca por fecha.
        val recentlyAddedItems = remember(completedDownloads) {
            completedDownloads.take(10).map { HomeCardItem.Local(it) }
        }

        // Recommended for you (Mornye §3.3): el feed de YT Music
        // reordenado por aprendizaje local — las rolas cuyo canal
        // aparece en el historial suben; máx. 3 por artista; 12.
        val recommendedItems = remember(state.homeSections, recentlyPlayed) {
            val channelScore = recentlyPlayed.groupingBy { it.channel }.eachCount()
            val pool = state.homeSections
                .filter { !isVideoSection(it.title) }
                .flatMap { it.items }
                .filter { it.browseId == null }
                .distinctBy { it.id }
            val perArtist = mutableMapOf<String, Int>()
            pool.sortedWith(
                compareByDescending<MediaItem> { channelScore[it.channel] ?: 0 }
                    .thenBy { pool.indexOf(it) }
            ).filter { item ->
                val count = perArtist.getOrDefault(item.channel, 0)
                if (count >= 3) false else {
                    perArtist[item.channel] = count + 1
                    true
                }
            }.take(12).map { HomeCardItem.Stream(it) }
        }

        // Las secciones de YT Music que ya se usaron para Top Picks no
        // se repiten como estantería aparte (en Mornye los mixes viven
        // DENTRO de Top Picks).
        val ytmSections = remember(state.homeSections, mixesSection) {
            state.homeSections.filter { it !== mixesSection }
        }

        val visibleLayout = remember(homeLayout) {
            homeLayout.filter { it.visible }.map { it.id }
        }
        val hasAnyContent = topPicks.isNotEmpty() || recentlyPlayedItems.isNotEmpty() ||
            quickPlayItems.isNotEmpty() || recentlyAddedItems.isNotEmpty() ||
            recommendedItems.isNotEmpty() || ytmSections.isNotEmpty()

        var showEditHome by rememberSaveable { mutableStateOf(false) }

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
                // Encabezado Mornye (§3.1): título grande "Inicio" +
                // botón de perfil a la derecha (abre Ajustes).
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
                        Text(
                            text = stringResource(R.string.home_title),
                            style = MaterialTheme.typography.displayLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.weight(1f)
                        )
                        val profileSource = remember { MutableInteractionSource() }
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .glassCircleButton()
                                .mornyePress(profileSource)
                                .clickable(
                                    interactionSource = profileSource,
                                    indication = null,
                                    onClick = onProfileClick
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = stringResource(R.string.nav_settings),
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(24.dp)
                            )
                        }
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

                if (state.isLoadingHomeSections && state.homeSections.isEmpty() &&
                    completedDownloads.isEmpty() && recentlyPlayed.isEmpty()
                ) {
                    item {
                        Column(modifier = Modifier.padding(horizontal = PAGE_GUTTER)) {
                            ExpressiveLoadingBlock(label = "Cargando música…")
                        }
                    }
                } else if (!hasAnyContent && !state.isLoadingHomeSections) {
                    // Estado vacío de Mornye (§3.2): sin biblioteca y
                    // sin nada reproducido, botón a Buscar.
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = PAGE_GUTTER, vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Image(
                                painter = painterResource(R.drawable.pocoyitube_logo),
                                contentDescription = stringResource(R.string.app_name),
                                modifier = Modifier.height(48.dp)
                            )
                            Text(
                                text = stringResource(R.string.home_empty_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.home_empty_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(onClick = onGoSearch) {
                                Text(text = stringResource(R.string.home_go_search))
                            }
                        }
                    }
                } else {
                    // Secciones Mornye en el orden de Edit Home.
                    visibleLayout.forEach { sectionId ->
                        when (sectionId) {
                            HomeSectionIds.TOP_PICKS -> item {
                                TopPicksShelf(
                                    items = topPicks,
                                    onStreamClick = ::handleCardClick,
                                    onLocalClick = onLocalClick,
                                    resolvedArtists = state.resolvedArtists,
                                    onArtistClick = onArtistClick
                                )
                            }
                            HomeSectionIds.RECENTLY_PLAYED -> item {
                                SquareShelf(
                                    title = stringResource(R.string.home_recently_played),
                                    items = recentlyPlayedItems,
                                    onStreamClick = ::handleCardClick,
                                    onLocalClick = onLocalClick,
                                    resolvedArtists = state.resolvedArtists,
                                    onArtistClick = onArtistClick
                                )
                            }
                            HomeSectionIds.QUICK_PLAY -> item {
                                QuickPlayGrid(
                                    items = quickPlayItems,
                                    onStreamClick = ::handleCardClick,
                                    onLocalClick = onLocalClick
                                )
                            }
                            HomeSectionIds.RECENTLY_ADDED -> item {
                                SquareShelf(
                                    title = stringResource(R.string.home_recently_added),
                                    items = recentlyAddedItems,
                                    onStreamClick = ::handleCardClick,
                                    onLocalClick = onLocalClick,
                                    resolvedArtists = state.resolvedArtists,
                                    onArtistClick = onArtistClick
                                )
                            }
                            HomeSectionIds.RECOMMENDED -> item {
                                SquareShelf(
                                    title = stringResource(R.string.home_recommended),
                                    items = recommendedItems,
                                    onStreamClick = ::handleCardClick,
                                    onLocalClick = onLocalClick,
                                    resolvedArtists = state.resolvedArtists,
                                    onArtistClick = onArtistClick
                                )
                            }
                        }
                    }

                    // Resto de secciones REALES de YouTube Music en el
                    // orden del servidor. Cada sección que falle o
                    // venga vacía simplemente no se muestra.
                    ytmSections.forEach { section ->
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
                                        onCardClick = ::handleCardClick,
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
                                        onCardClick = ::handleCardClick,
                                        resolvedArtists = state.resolvedArtists,
                                        onArtistClick = onArtistClick
                                    )
                                }
                            }
                        }
                    }

                    item {
                        EditHomeButton(onClick = { showEditHome = true })
                    }
                }
            }
        }

        // Hoja Edit Home (Mornye HomeLayoutPage, §3.4): lista con
        // Switch por sección + flechas para reordenar + Restablecer.
        // Entra con el muelle lento de Mornye (500 ms) y sale en 250 ms.
        BackHandler(enabled = showEditHome) { showEditHome = false }
        AnimatedVisibility(
            visible = showEditHome,
            enter = androidx.compose.animation.fadeIn(
                animationSpec = tween(150, easing = FastOutSlowInEasing)
            ),
            exit = androidx.compose.animation.fadeOut(
                animationSpec = tween(150, easing = FastOutSlowInEasing)
            )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.30f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { showEditHome = false }
                    )
            )
        }
        AnimatedVisibility(
            visible = showEditHome,
            enter = androidx.compose.animation.slideInVertically(
                animationSpec = MornyeMotion.slowSpringOffset
            ) { it } + androidx.compose.animation.fadeIn(animationSpec = tween(200)),
            exit = androidx.compose.animation.slideOutVertically(
                animationSpec = tween(
                    MornyeMotion.SHEET_EXIT_MS,
                    easing = FastOutSlowInEasing
                )
            ) { it } + androidx.compose.animation.fadeOut(
                animationSpec = tween(MornyeMotion.SHEET_EXIT_MS)
            ),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.home_edit_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onResetHomeLayout) {
                        Text(text = stringResource(R.string.home_edit_reset))
                    }
                }
                val sectionTitles = mapOf(
                    HomeSectionIds.TOP_PICKS to stringResource(R.string.home_top_picks),
                    HomeSectionIds.RECENTLY_PLAYED to stringResource(R.string.home_recently_played),
                    HomeSectionIds.QUICK_PLAY to stringResource(R.string.home_quick_play),
                    HomeSectionIds.RECENTLY_ADDED to stringResource(R.string.home_recently_added),
                    HomeSectionIds.RECOMMENDED to stringResource(R.string.home_recommended)
                )
                homeLayout.forEachIndexed { index, entry ->
                    HomeLayoutRow(
                        title = sectionTitles[entry.id] ?: entry.id,
                        visible = entry.visible,
                        canMoveUp = index > 0,
                        canMoveDown = index < homeLayout.size - 1,
                        onToggle = { onToggleHomeSection(entry.id, it) },
                        onMoveUp = { onMoveHomeSection(entry.id, true) },
                        onMoveDown = { onMoveHomeSection(entry.id, false) }
                    )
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
    val pressSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        interactionSource = pressSource,
        shape = RoundedCornerShape(7.dp),
        color = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .mornyePress(pressSource)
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
    val pressSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        interactionSource = pressSource,
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .width(248.dp)
            .mornyePress(pressSource)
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
    val pressSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        interactionSource = pressSource,
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .width(SHELF_CARD_WIDTH)
            .mornyePress(pressSource)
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
