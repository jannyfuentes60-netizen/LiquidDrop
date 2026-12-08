package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.external.ExternalSearchUiState
import com.example.data.external.ExternalTrack
import com.example.data.external.SearchSource
import com.example.data.local.SearchHistoryEntity
import com.example.data.local.UserDownloadPreferences
import com.example.extractExternalLinkUrl
import com.example.model.AudioFormatOption
import com.example.model.DownloadMode
import com.example.model.MediaItem
import com.example.model.QualityOption
import com.example.model.VideoFormatOption
import com.example.model.formatDuration
import com.example.ui.components.ExpressiveFormatMenuOverlay
import com.example.ui.components.ExpressiveSelectableChip
import com.example.ui.viewmodel.DiscoverUiState

// Pestaña "Buscar" del menú de abajo: la búsqueda que antes estaba
// arriba de Inicio. Link o nombre → resultados → reproducir por stream
// o descargar (menú de formato), como siempre.
@Composable
fun SearchScreen(
    state: DiscoverUiState,
    recentQueries: List<SearchHistoryEntity>,
    onQueryChange: (String) -> Unit,
    onSubmitQuery: (String?) -> Unit,
    onClearSearch: () -> Unit,
    onCardClick: (MediaItem, List<MediaItem>) -> Unit,
    onVideoClick: (MediaItem, List<MediaItem>) -> Unit,
    onDownloadClick: (MediaItem) -> Unit,
    onArtistClick: (String, String) -> Unit = { _, _ -> },
    onResolveArtists: (List<String>) -> Unit = {},
    onScrollingChanged: (Boolean) -> Unit = {},
    // Fuentes externas (v1.12.0): Spotify y Deezer como catálogo.
    // La fuente activa la lleva el ViewModel; los resultados
    // externos llegan por externalSearchState.
    searchSource: SearchSource = SearchSource.YOUTUBE,
    externalSearchState: ExternalSearchUiState = ExternalSearchUiState.Idle,
    userPreferences: UserDownloadPreferences = UserDownloadPreferences(),
    onSearchSourceChange: (SearchSource) -> Unit = {},
    onSubmitExternalQuery: (String) -> Unit = {},
    onResolveExternalLink: (String) -> Unit = {},
    onPlayExternalTrack: (ExternalTrack) -> Unit = {},
    onDownloadExternalTrack: (ExternalTrack, DownloadMode, VideoFormatOption, AudioFormatOption, QualityOption) -> Unit = { _, _, _, _, _ -> },
    onOpenSpotifySettings: () -> Unit = {},
    bottomContentPadding: PaddingValues = PaddingValues(bottom = 104.dp),
    modifier: Modifier = Modifier
) {
    val clipboardManager = LocalClipboardManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    // Filtro pill (v1.10.4, BitChord): estado solo de UI, filtra qué
    // secciones se muestran sin volver a pedir la búsqueda. Álbumes y
    // Playlists muestran la misma fuente (searchLists no distingue
    // álbum de playlist); Biblioteca no tiene resultados porque la
    // búsqueda no consulta la biblioteca local.
    var searchFilter by remember { mutableStateOf(SearchFilter.ALL) }

    // Filtro de FUENTE (v1.12.0): Todo/YouTube/Spotify/Deezer. Todo
    // y YouTube usan la búsqueda de siempre; Spotify/Deezer usan el
    // catálogo externo (externalSearchState). La fuente activa la
    // lleva el ViewModel (searchSource); este estado solo pinta el
    // chip seleccionado.
    var sourceFilter by remember { mutableStateOf(SourceFilter.ALL) }
    val isExternalSource = searchSource != SearchSource.YOUTUBE

    // Rola externa con el menú de descarga abierto (v1.12.0): el
    // menú es el mismo ExpressiveFormatMenuOverlay de YouTube; al
    // confirmar solo se usa el modo (Audio/Video) — el formato y la
    // calidad los pone el backend desde las prefs.
    var externalTrackForMenu by remember { mutableStateOf<ExternalTrack?>(null) }

    // Envío con ruteo por fuente (v1.12.0): un enlace de
    // Spotify/Deezer se resuelve como tal (aunque la fuente activa
    // sea YouTube); con fuente externa, la búsqueda va al catálogo
    // externo; con YouTube, todo sigue igual que hoy.
    fun submitWithSource(rawQuery: String, source: SearchSource) {
        val raw = rawQuery.trim()
        if (raw.isEmpty()) return
        val link = extractExternalLinkUrl(raw)
        if (link != null) {
            onResolveExternalLink(link)
            return
        }
        if (source != SearchSource.YOUTUBE) {
            onSubmitExternalQuery(raw)
        } else {
            onSubmitQuery(raw)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        // Resultados en CUADRÍCULA (v1.10): las canciones como tarjetas
        // cuadradas estilo app de música (portada arriba, título y
        // artista abajo), no en filas como YouTube. Se conserva por
        // petición del usuario en v1.10.0; BitChord usa lista vertical.
        val columns = 2

        // Mientras la lista se desplaza, el vidrio pasa a esmerilado
        // (sin lente) para no re-renderizar en cada frame del scroll.
        val gridState = rememberLazyGridState()
        LaunchedEffect(gridState.isScrollInProgress) {
            onScrollingChanged(gridState.isScrollInProgress)
        }

        // Nombres de artista clicables (v1.11.0, punto 6).
        LaunchedEffect(
            state.searchSongs, state.searchVideos, state.searchLists,
            state.searchResults, state.searchRecommendations
        ) {
            onResolveArtists(
                (state.searchSongs + state.searchVideos + state.searchLists +
                    state.searchResults + state.searchRecommendations).map { it.channel }
            )
        }

        Column(modifier = Modifier.fillMaxSize()) {
            // Campo FIJO arriba (v1.10.4, como BitChord): 46dp, fondo
            // surfaceVariant, radio 11dp. Sin pull-to-refresh en
            // búsqueda, como BitChord.
            ExpressiveSearchBar(
                query = state.query,
                isLoading = state.isAnalyzingLink || state.isSearching ||
                    externalSearchState is ExternalSearchUiState.Loading,
                onQueryChange = onQueryChange,
                onPasteClick = {
                    val clip = clipboardManager.getText()?.text?.trim().orEmpty()
                    if (clip.isNotEmpty()) {
                        onQueryChange(clip)
                        submitWithSource(clip, searchSource)
                        keyboardController?.hide()
                    }
                },
                onClearClick = onClearSearch,
                onSubmit = {
                    keyboardController?.hide()
                    submitWithSource(state.query, searchSource)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp)
            )

            // Filtro de fuente (v1.12.0): Todo/YouTube/Spotify/
            // Deezer, mismo estilo pill que el filtro de tipo. Al
            // cambiar de fuente con una búsqueda escrita, se vuelve
            // a buscar en la fuente nueva.
            PillSegmentedControlGeneric(
                labels = SourceFilter.entries.map { it.label },
                selectedIndex = SourceFilter.entries.indexOf(sourceFilter),
                onSelected = { index ->
                    val filter = SourceFilter.entries[index]
                    sourceFilter = filter
                    onSearchSourceChange(filter.source)
                    val q = state.query.trim()
                    if (q.isNotEmpty()) submitWithSource(q, filter.source)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp)
            )

            // Filtros pill fijos bajo el campo (BitChord). Con fuente
            // externa no aplican (los resultados externos son solo
            // rolas), así que se ocultan.
            if (!isExternalSource) {
                PillSegmentedControl(
                    selected = searchFilter,
                    onSelected = { searchFilter = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 8.dp)
                )
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = gridState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 8.dp,
                    bottom = bottomContentPadding.calculateBottomPadding() + 16.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (state.searchError != null) {
                    item(span = { GridItemSpan(columns) }) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            tonalElevation = 0.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = state.searchError,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                }

                if (state.isResolvingStream) {
                    item(span = { GridItemSpan(columns) }) {
                        ExpressiveLoadingBlock(
                            label = "Cargando ${state.resolvingTitle ?: "rola"}…"
                        )
                    }
                }

                // Antes de buscar: recientes y pista. Con fuente
                // externa se muestra mientras el estado externo sea
                // Idle (hasSearched solo lo pone la búsqueda de
                // YouTube).
                if ((!isExternalSource && !state.hasSearched) ||
                    (isExternalSource && externalSearchState is ExternalSearchUiState.Idle)
                ) {
                    item(span = { GridItemSpan(columns) }) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (recentQueries.isNotEmpty()) {
                                // Recientes (v1.10.4): encabezado
                                // "Búsquedas recientes" headlineMedium;
                                // las filas con arte de BitChord no
                                // aplican (aquí solo hay texto de la
                                // búsqueda, sin portada), así que se
                                // conservan las chips. No hay "Clear":
                                // no existe borrado total del historial.
                                Text(
                                    text = "Búsquedas recientes",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(recentQueries, key = { it.query }) { entry ->
                                        ExpressiveSelectableChip(
                                            label = entry.query,
                                            selected = false,
                                            leadingIcon = Icons.Rounded.History,
                                            onClick = {
                                                keyboardController?.hide()
                                                submitWithSource(entry.query, searchSource)
                                            },
                                            modifier = Modifier.testTag("history_chip_${entry.query}")
                                        )
                                    }
                                }
                            }

                            if (recentQueries.isEmpty()) {
                                Text(
                                    text = if (isExternalSource) {
                                        val sourceName = if (searchSource == SearchSource.SPOTIFY) "Spotify" else "Deezer"
                                        "Busca por nombre o artista en $sourceName, o pega un enlace de $sourceName."
                                    } else {
                                        "Busca por nombre, artista o pega un enlace de YouTube."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                if (!isExternalSource && state.hasSearched) {
                    if (state.isSearching) {
                        item(span = { GridItemSpan(columns) }) {
                            ExpressiveLoadingBlock(label = stringResource(R.string.searching_youtube))
                        }
                    } else {
                        // Top result (v1.10.4, BitChord): la primera
                        // canción, con arte 72dp y botones
                        // Reproducir/Descargar (esta app no tiene
                        // playlists, así que el segundo botón es
                        // Descargar, no "Añadir a playlist"). Ya no
                        // se repite en la cuadrícula de abajo.
                        val topSong = state.searchSongs.firstOrNull()
                        val showTopResult = topSong != null &&
                            (searchFilter == SearchFilter.ALL || searchFilter == SearchFilter.SONGS)
                        val gridSongs = if (showTopResult) state.searchSongs.drop(1)
                        else state.searchSongs

                        if (showTopResult && topSong != null) {
                            item(span = { GridItemSpan(columns) }) {
                                TopResultCard(
                                    item = topSong,
                                    onPlayClick = { onCardClick(topSong, state.searchSongs) },
                                    onDownloadClick = { onDownloadClick(topSong) },
                                    resolvedArtists = state.resolvedArtists,
                                    onArtistClick = onArtistClick
                                )
                            }
                        }

                        // Canciones (BitChord: Songs primero).
                        if (gridSongs.isNotEmpty() &&
                            (searchFilter == SearchFilter.ALL || searchFilter == SearchFilter.SONGS)
                        ) {
                            item(span = { GridItemSpan(columns) }) {
                                SectionTitle(text = "Canciones")
                            }
                            items(gridSongs, key = { "search_${it.id}" }) { item ->
                                SquareSongCard(
                                    item = item,
                                    onClick = { onCardClick(item, state.searchSongs) },
                                    onVideoClick = { onVideoClick(item, state.searchSongs) },
                                    onDownloadClick = { onDownloadClick(item) },
                                    resolvedArtists = state.resolvedArtists,
                                    onArtistClick = onArtistClick
                                )
                            }
                        }

                        // Álbumes y artistas (abren su lista al picarles).
                        if (state.searchLists.isNotEmpty() &&
                            (searchFilter == SearchFilter.ALL || searchFilter == SearchFilter.ALBUMS ||
                                searchFilter == SearchFilter.PLAYLISTS)
                        ) {
                            item(span = { GridItemSpan(columns) }) {
                                SectionTitle(text = "Álbumes y artistas")
                            }
                            item(span = { GridItemSpan(columns) }) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    items(state.searchLists, key = { "list_${it.id}" }) { item ->
                                        ListSearchCard(
                                            item = item,
                                            onClick = { onCardClick(item, state.searchLists) },
                                            resolvedArtists = state.resolvedArtists,
                                            onArtistClick = onArtistClick
                                        )
                                    }
                                }
                            }
                        }

                        // Videos en su propia sección (v1.10): se reproducen
                        // como video, no como canción de streaming.
                        if (state.searchVideos.isNotEmpty() &&
                            (searchFilter == SearchFilter.ALL || searchFilter == SearchFilter.VIDEOS)
                        ) {
                            item(span = { GridItemSpan(columns) }) {
                                SectionTitle(text = "Videos")
                            }
                            items(state.searchVideos, key = { "video_${it.id}" }) { item ->
                                VideoSearchCard(
                                    item = item,
                                    onClick = { onVideoClick(item, state.searchVideos) },
                                    onDownloadClick = { onDownloadClick(item) },
                                    resolvedArtists = state.resolvedArtists,
                                    onArtistClick = onArtistClick
                                )
                            }
                        }

                        // Música recomendada/similar a la búsqueda (v1.10):
                        // el radio de la primera rola encontrada.
                        if (state.searchRecommendations.isNotEmpty() &&
                            searchFilter == SearchFilter.ALL
                        ) {
                            item(span = { GridItemSpan(columns) }) {
                                SectionTitle(text = "Similares")
                            }
                            item(span = { GridItemSpan(columns) }) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    items(
                                        state.searchRecommendations,
                                        key = { "similar_${it.id}" }
                                    ) { item ->
                                        ListSearchCard(
                                            item = item,
                                            onClick = {
                                                onCardClick(
                                                    item,
                                                    state.searchRecommendations
                                                )
                                            },
                                            resolvedArtists = state.resolvedArtists,
                                            onArtistClick = onArtistClick
                                        )
                                    }
                                }
                            }
                        }

                        // Respaldo (yt-dlp, sin tipos): todo como canciones.
                        if (state.searchSongs.isEmpty() && state.searchVideos.isEmpty() &&
                            state.searchLists.isEmpty() && state.searchResults.isNotEmpty() &&
                            (searchFilter == SearchFilter.ALL || searchFilter == SearchFilter.SONGS)
                        ) {
                            item(span = { GridItemSpan(columns) }) {
                                SectionTitle(text = stringResource(R.string.section_search_results))
                            }
                            items(state.searchResults, key = { "search_${it.id}" }) { item ->
                                SquareSongCard(
                                    item = item,
                                    onClick = { onCardClick(item, state.searchResults) },
                                    onVideoClick = { onVideoClick(item, state.searchResults) },
                                    onDownloadClick = { onDownloadClick(item) },
                                    resolvedArtists = state.resolvedArtists,
                                    onArtistClick = onArtistClick
                                )
                            }
                        }

                        // Biblioteca: la búsqueda no consulta la
                        // biblioteca local, así que no hay resultados.
                        if (searchFilter == SearchFilter.LIBRARY) {
                            item(span = { GridItemSpan(columns) }) {
                                MessageState(text = "Nada en tu biblioteca para esta búsqueda")
                            }
                        }
                    }
                }

                // Resultados externos (v1.12.0): Spotify/Deezer. Las
                // rolas se pintan con la misma tarjeta cuadrada que
                // las de YouTube (portada, título, artista, álbum,
                // duración) más la etiqueta chica de la fuente. El
                // tap reproduce (playExternalTrack) y el botón de
                // descarga abre el menú de formato de siempre.
                if (isExternalSource) {
                    when (val ext = externalSearchState) {
                        ExternalSearchUiState.Idle -> {
                            // Recientes y pista, arriba.
                        }

                        ExternalSearchUiState.Loading -> {
                            item(span = { GridItemSpan(columns) }) {
                                val sourceName = if (searchSource == SearchSource.SPOTIFY) "Spotify" else "Deezer"
                                ExpressiveLoadingBlock(label = "Buscando en $sourceName…")
                            }
                        }

                        is ExternalSearchUiState.Ready -> {
                            item(span = { GridItemSpan(columns) }) {
                                SectionTitle(text = ext.title ?: "Canciones")
                            }
                            if (ext.tracks.isEmpty()) {
                                item(span = { GridItemSpan(columns) }) {
                                    MessageState(text = "No se encontraron resultados.")
                                }
                            } else {
                                items(
                                    ext.tracks,
                                    key = { "ext_${it.source}_${it.id}" }
                                ) { track ->
                                    ExternalTrackCard(
                                        track = track,
                                        onClick = { onPlayExternalTrack(track) },
                                        onDownloadClick = { externalTrackForMenu = track }
                                    )
                                }
                            }
                        }

                        is ExternalSearchUiState.Error -> {
                            item(span = { GridItemSpan(columns) }) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    tonalElevation = 0.dp,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = ext.message,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(14.dp)
                                    )
                                }
                            }
                        }

                        ExternalSearchUiState.NeedsSpotifyCredentials -> {
                            item(span = { GridItemSpan(columns) }) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    tonalElevation = 0.dp,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Text(
                                            text = "Para buscar en Spotify necesitas tu Client ID y Client Secret.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        FilledTonalButton(
                                            onClick = onOpenSpotifySettings,
                                            modifier = Modifier.height(48.dp)
                                        ) {
                                            Text(text = "Abrir Ajustes")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Menú de descarga de la rola externa (v1.12.0): el mismo
        // ExpressiveFormatMenuOverlay de YouTube, encima de todo.
        externalTrackForMenu?.let { track ->
            ExpressiveFormatMenuOverlay(
                media = track.toMediaItem(),
                isLoadingMetadata = false,
                initialPreferences = userPreferences,
                onDismiss = { externalTrackForMenu = null },
                onDownloadConfirmed = { config ->
                    externalTrackForMenu = null
                    onDownloadExternalTrack(
                        track, config.mode, config.videoFormat,
                        config.audioFormat, config.selectedQuality
                    )
                }
            )
        }
    }
}

// Tarjeta cuadrada de canción (v1.10): portada cuadrada arriba,
// título y artista abajo, estilo app de música.
@Composable
fun SquareSongCard(
    item: MediaItem,
    onClick: () -> Unit,
    onVideoClick: () -> Unit = {},
    onDownloadClick: () -> Unit = {},
    resolvedArtists: Map<String, String> = emptyMap(),
    onArtistClick: (String, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("song_card_${item.id}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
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
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                ArtistNamesText(
                    channel = item.channel,
                    resolvedArtists = resolvedArtists,
                    onArtistClick = onArtistClick,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    IconButton(onClick = onVideoClick, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Movie,
                            contentDescription = "Ver video",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = onDownloadClick, modifier = Modifier.size(32.dp)) {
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

// Tarjeta de video en la cuadrícula (16:9, mitad de ancho).
@Composable
fun VideoSearchCard(
    item: MediaItem,
    onClick: () -> Unit,
    onDownloadClick: () -> Unit = {},
    resolvedArtists: Map<String, String> = emptyMap(),
    onArtistClick: (String, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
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
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                ArtistNamesText(
                    channel = item.channel,
                    resolvedArtists = resolvedArtists,
                    onArtistClick = onArtistClick,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    IconButton(onClick = onDownloadClick, modifier = Modifier.size(32.dp)) {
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

// Tarjeta de estantería para álbumes/artistas y similares
// (v1.10.4, como BitChord): ancho 150dp, portada cuadrada radio
// 12dp + borde 1dp blanco 15%, gap portada→texto 10dp, título
// titleMedium 1 línea, subtítulo bodyMedium 1 línea.
@Composable
fun ListSearchCard(
    item: MediaItem,
    onClick: () -> Unit,
    resolvedArtists: Map<String, String> = emptyMap(),
    onArtistClick: (String, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .width(150.dp)
            .testTag("list_card_${item.id}")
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

@Composable
fun ExpressiveSearchBar(
    query: String,
    isLoading: Boolean,
    onQueryChange: (String) -> Unit,
    onPasteClick: () -> Unit,
    onClearClick: () -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val looksLikeLink = query.contains("http", ignoreCase = true) ||
        query.contains("youtu", ignoreCase = true)

    // Campo de búsqueda de BitChord (v1.10.4): alto 46dp, fondo
    // surfaceVariant, radio 11dp, padding start 8dp / end 12dp; lupa
    // en botón circular 32dp; texto bodyLarge; limpiar en círculo
    // 28dp; enviar en círculo 32dp con primario.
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
                    imageVector = if (looksLikeLink) Icons.Rounded.Link else Icons.Rounded.Search,
                    contentDescription = null,
                    tint = if (looksLikeLink) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = stringResource(R.string.search_hint),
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
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("search_input")
                )
            }

            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.5.dp
                )
            } else if (query.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onClearClick
                        )
                        .testTag("clear_search_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Clear,
                        contentDescription = stringResource(R.string.clear_search),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            } else {
                FilledTonalButton(
                    onClick = onPasteClick,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier
                        .height(38.dp)
                        .testTag("paste_link_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentPaste,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.paste_link_action),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }

            AnimatedVisibility(visible = query.isNotBlank() && !isLoading, enter = fadeIn(), exit = fadeOut()) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onSubmit
                        )
                        .testTag("submit_search_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (looksLikeLink) Icons.Rounded.Bolt else Icons.Rounded.Search,
                        contentDescription = stringResource(R.string.analyze_link_action),
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun ExpressiveLoadingBlock(label: String) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 0.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(26.dp),
                strokeWidth = 2.8.dp
            )
            Spacer(modifier = Modifier.width(14.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

// Filtro de búsqueda (v1.10.4, BitChord): All/Songs/Videos/Albums/
// Playlists/Library. Etiquetas en español, como el resto de la app.
private enum class SearchFilter(val label: String) {
    ALL("Todo"),
    SONGS("Canciones"),
    VIDEOS("Videos"),
    ALBUMS("Álbumes"),
    PLAYLISTS("Playlists"),
    LIBRARY("Biblioteca")
}

// Filtro de fuente (v1.12.0): Todo y YouTube usan la búsqueda de
// siempre; Spotify y Deezer, el catálogo externo.
private enum class SourceFilter(val label: String, val source: SearchSource) {
    ALL("Todo", SearchSource.YOUTUBE),
    YOUTUBE("YouTube", SearchSource.YOUTUBE),
    SPOTIFY("Spotify", SearchSource.SPOTIFY),
    DEEZER("Deezer", SearchSource.DEEZER)
}

// PillSegmentedControl de BitChord (v1.10.4): track gris 24% en
// oscuro, píldora blanca en claro / 0xFF636366 en oscuro, padding
// del track 4dp, etiqueta 18dp horiz / 9dp vert, texto labelMedium,
// muelle damping 0.8 al cambiar de selección. LazyRow para que las 6
// píldoras quepan en teléfonos angostos (desliza horizontal).
@Composable
private fun PillSegmentedControl(
    selected: SearchFilter,
    onSelected: (SearchFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    PillSegmentedControlGeneric(
        labels = SearchFilter.entries.map { it.label },
        selectedIndex = SearchFilter.entries.indexOf(selected),
        onSelected = { index -> onSelected(SearchFilter.entries[index]) },
        modifier = modifier
    )
}

// Núcleo genérico del control pill (v1.12.0): la misma pista y
// píldora, con etiquetas libres. Lo usan el filtro de tipo y el
// filtro de fuente (Todo/YouTube/Spotify/Deezer).
@Composable
private fun PillSegmentedControlGeneric(
    labels: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val trackColor = if (isDark) Color.White.copy(alpha = 0.24f)
    else Color.Black.copy(alpha = 0.08f)
    val pillColor = if (isDark) Color(0xFF636366) else Color.White
    LazyRow(
        modifier = modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(trackColor)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        items(labels.size, key = { labels[it] }) { index ->
            val isSelected = index == selectedIndex
            val pillBg by animateColorAsState(
                targetValue = if (isSelected) pillColor else Color.Transparent,
                animationSpec = spring(dampingRatio = 0.8f, stiffness = 500f),
                label = "pillBg"
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(pillBg)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onSelected(index) }
                    )
                    .padding(horizontal = 18.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = labels[index],
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isSelected) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

// Top result de BitChord (v1.10.4): etiqueta labelLarge, arte 72dp
// radio 10dp, gap 14dp, título titleLarge máx 2 líneas, botones
// Reproducir/Descargar con gap 10dp, divisor 0.5dp outline con
// inset 84dp debajo.
@Composable
private fun TopResultCard(
    item: MediaItem,
    onPlayClick: () -> Unit,
    onDownloadClick: () -> Unit,
    resolvedArtists: Map<String, String> = emptyMap(),
    onArtistClick: (String, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "Resultado principal",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(10.dp))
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
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                ArtistNamesText(
                    channel = item.channel,
                    resolvedArtists = resolvedArtists,
                    onArtistClick = onArtistClick,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(top = 6.dp)
                ) {
                    FilledTonalButton(
                        onClick = onPlayClick,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier.height(36.dp)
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
                        onClick = onDownloadClick,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.label_download_now),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.padding(start = 84.dp, top = 12.dp)
        )
    }
}

// Título de sección de BitChord (v1.10.4): titleSmall, padding
// horizontal 16dp (lo pone el grid), top 16dp y bottom 6dp efectivos
// (4dp aquí + 12dp del espaciado del grid arriba; 12dp abajo por el
// mismo espaciado).
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = modifier.padding(top = 4.dp)
    )
}

// Estado vacío de BitChord (v1.10.4, MessageState): bodyLarge
// centrado, padding vertical 48dp, espaciado 16dp. Compartido por
// las pantallas del paquete (Descargas, Ajustes).
@Composable
fun MessageState(text: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

// Tarjeta cuadrada de rola externa (v1.12.0): la misma tarjeta que
// SquareSongCard (portada cuadrada, título, artista, botones de
// reproducir y descargar) más la línea de álbum • duración y la
// etiqueta chica de la fuente sobre la portada.
@Composable
fun ExternalTrackCard(
    track: ExternalTrack,
    onClick: () -> Unit,
    onDownloadClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("external_card_${track.source}_${track.id}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                AsyncImage(
                    model = track.coverUrl,
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color.Black.copy(alpha = 0.78f),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                ) {
                    Text(
                        text = if (track.source == SearchSource.SPOTIFY) "Spotify" else "Deezer",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            }
            Column(
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = track.artists.joinToString(", ").ifBlank { "Artista desconocido" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val albumLine = buildString {
                    if (track.album.isNotBlank()) append(track.album)
                    if (track.durationSeconds > 0) {
                        if (isNotEmpty()) append(" • ")
                        append(formatDuration(track.durationSeconds))
                    }
                }
                if (albumLine.isNotBlank()) {
                    Text(
                        text = albumLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    IconButton(onClick = onClick, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.label_play),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = onDownloadClick, modifier = Modifier.size(32.dp)) {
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

// Una rola externa como MediaItem, solo para pintarla en el menú de
// descarga existente (ExpressiveFormatMenuOverlay). Las calidades
// son las de por defecto (no vacías, el menú hace first() sobre
// ellas); la descarga real no usa este MediaItem: el backend
// empareja la rola con YouTube Music y arma su propio DownloadConfig.
private fun ExternalTrack.toMediaItem(): MediaItem = MediaItem(
    id = id,
    title = title,
    channel = artists.joinToString(", "),
    durationSeconds = durationSeconds,
    thumbnailUrl = coverUrl,
    webpageUrl = sourceUrl
)
