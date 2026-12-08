package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.model.DownloadConfig
import com.example.model.MediaItem
import com.example.ui.backdrop.backdrops.layerBackdrop
import com.example.ui.backdrop.backdrops.rememberLayerBackdrop
import com.example.ui.components.ExpressiveFormatMenuOverlay
import com.example.ui.components.FullPlayerScreen
import com.example.ui.components.GlassMode
import com.example.ui.components.LocalAppBackdrop
import com.example.ui.components.LocalGlassExport
import com.example.ui.components.LocalGlassMode
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.glassContentColor
import com.example.ui.components.glassSelectionPill
import com.example.ui.components.liquidGlass
import com.example.ui.components.rememberAppBackdrop
import com.example.ui.screens.ArtistScreen
import com.example.ui.screens.DiscoverScreen
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.ListDetailScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.LiquidDropTheme
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.QueueOrigin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToInt

@Serializable
data object DiscoverRoute

@Serializable
data object SearchRoute

@Serializable
data object DownloadsRoute

@Serializable
data object SettingsRoute

// Descargas externas (v1.12.0): downloadExternalTrack espera hasta
// que la descarga termina; si se lanzara en el scope de la pantalla,
// al salir de la app se cancelaría la descarga. Este scope vive lo
// que el proceso para que la descarga sobreviva como las de YouTube.
private val externalDownloadScope =
    CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

private data class NavDestinationItem<T : Any>(
    val route: T,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels {
        MainViewModel.Factory((application as LiquidDropApp).container)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LiquidDropTheme {
                LiquidDropMainApp(viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun LiquidDropMainApp(viewModel: MainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val navController = rememberNavController()

    // Backdrop compartido del vidrio real (Kyant/backdrop vendoreado):
    // el contenido se graba una vez por pantalla en esta capa y las
    // superficies de vidrio (barra, mini reproductor, hoja de descarga,
    // reproductor completo) dibujan su rebanada difuminada de aquí. Las
    // superficies son hermanas del contenido, nunca hijas (si no, se
    // difuminarían a sí mismas).
    val appBackdrop = rememberAppBackdrop()

    val discoverState by viewModel.discoverState.collectAsStateWithLifecycle()
    val engineState by viewModel.engineState.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val activeCount by viewModel.activeDownloadCount.collectAsStateWithLifecycle()
    val recentQueries by viewModel.recentQueries.collectAsStateWithLifecycle()
    val userPrefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val isPlayerExpanded by viewModel.isPlayerExpanded.collectAsStateWithLifecycle()
    val lyricsState by viewModel.lyricsState.collectAsStateWithLifecycle()

    // Fuentes externas (v1.12.0): fuente activa, resultados del
    // catálogo de Spotify/Deezer y si Spotify ya tiene credenciales.
    val searchSource by viewModel.searchSource.collectAsStateWithLifecycle()
    val externalSearchState by viewModel.externalSearchState.collectAsStateWithLifecycle()
    val spotifyConfigured by viewModel.spotifyConfigured.collectAsStateWithLifecycle()

    // Ir a Ajustes en la sección Spotify (v1.12.0): cada aviso de
    // "faltan credenciales" sube el nonce y Ajustes se filtra.
    var spotifySettingsNonce by remember { mutableStateOf(0) }

    // Letra de la rola que suena (v1.10): se pide cuando cambia el
    // videoId de la rola actual; en locales (sin videoId) se limpia.
    // v1.10.2: también se re-pide cuando llega la duración real (al
    // resolver el stream), porque LRCLIB/lrc.red la usan para
    // emparejar la grabación exacta.
    val currentVideoId = playerState.current?.videoId
    LaunchedEffect(currentVideoId, playerState.durationMs) {
        if (currentVideoId.isNullOrBlank()) viewModel.clearLyrics()
        else viewModel.loadLyrics(
            currentVideoId,
            playerState.current?.title.orEmpty(),
            playerState.current?.channel.orEmpty(),
            playerState.durationMs
        )
    }

    // Modo de vidrio (v1.8): OFF si el usuario lo apagó en Ajustes,
    // FROST mientras una lista se desplaza (sin lente, solo esmerilado
    // 16dp @ 0.25, para no re-renderizar el vidrio en cada frame del
    // scroll), FULL en reposo. Las pantallas reportan el desplazamiento
    // con onScrollingChanged.
    var isScrolling by remember { mutableStateOf(false) }
    val glassMode = when {
        !userPrefs.glassEnabled -> GlassMode.OFF
        isScrolling -> GlassMode.FROST
        else -> GlassMode.FULL
    }

    val pendingDownloadConfig = remember { mutableStateOf<DownloadConfig?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        pendingDownloadConfig.value?.let { cfg ->
            viewModel.startDownload(cfg)
            pendingDownloadConfig.value = null
            scope.launch {
                snackbarHostState.showSnackbar("Descarga iniciada: ${cfg.media.title}")
            }
        }
    }

    fun triggerDownloadWithPermissionCheck(config: DownloadConfig) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingDownloadConfig.value = config
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.startDownload(config)
            scope.launch {
                snackbarHostState.showSnackbar("Descarga iniciada: ${config.media.title}")
            }
        }
    }

    // Pedir POST_NOTIFICATIONS al sonar la primera rola (v1.10.1):
    // el permiso solo se pedía al descargar, así que casi seguro está
    // denegado; con la rola sonando la notificación de medios es
    // exenta, pero AL PAUSAR Media3 la publica con notify() y con el
    // permiso denegado se descarta en silencio (la notificación
    // desaparece al pausar). Se pide una sola vez por sesión.
    var notificationAskedOnce by remember { mutableStateOf(false) }
    LaunchedEffect(playerState.isPlaying) {
        if (playerState.isPlaying && !notificationAskedOnce &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationAskedOnce = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Descargar la rola que suena (menú ⋯ del reproductor, v1.10.1):
    // se arma el MediaItem con el videoId de la rola; openFormatMenu
    // pide los detalles si faltan. En locales (sin videoId) no hay
    // nada que descargar y el ítem del menú no se muestra.
    fun downloadCurrentTrack() {
        val track = playerState.current ?: return
        val videoId = track.videoId.takeIf { it.isNotBlank() } ?: return
        viewModel.openFormatMenu(
            MediaItem(
                id = videoId,
                title = track.title,
                channel = track.channel,
                durationSeconds = (playerState.durationMs / 1000L).coerceAtLeast(0L),
                thumbnailUrl = track.thumbnailUrl,
                webpageUrl = "https://music.youtube.com/watch?v=$videoId"
            )
        )
    }

    val destinations = remember {
        listOf(
            NavDestinationItem(
                route = DiscoverRoute,
                labelRes = R.string.nav_discover,
                selectedIcon = Icons.Rounded.Explore,
                unselectedIcon = Icons.Outlined.Explore,
                testTag = "nav_discover"
            ),
            NavDestinationItem(
                route = SearchRoute,
                labelRes = R.string.nav_search,
                selectedIcon = Icons.Rounded.Search,
                unselectedIcon = Icons.Outlined.Search,
                testTag = "nav_search"
            ),
            NavDestinationItem(
                route = DownloadsRoute,
                labelRes = R.string.nav_downloads,
                selectedIcon = Icons.Rounded.Download,
                unselectedIcon = Icons.Outlined.Download,
                testTag = "nav_downloads"
            ),
            NavDestinationItem(
                route = SettingsRoute,
                labelRes = R.string.nav_settings,
                selectedIcon = Icons.Rounded.Settings,
                unselectedIcon = Icons.Outlined.Settings,
                testTag = "nav_settings"
            )
        )
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    // Al cambiar de pestaña, ninguna lista está desplazándose.
    LaunchedEffect(currentDestination) { isScrolling = false }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        CompositionLocalProvider(
            LocalAppBackdrop provides appBackdrop,
            LocalGlassMode provides glassMode
        ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isExpandedWidth = maxWidth >= 840.dp

            // Pastilla (v1.10.2, punto 1): la mini ocupa 92dp de margen
            // + 56dp de alto (+ barras de navegación) desde abajo, así
            // que el contenido tiene que terminar ARRIBA de ella:
            // 176dp cubre pastilla + barra flotante + respiro. Sin
            // rola sonando (o con el reproductor abierto) basta 104dp
            // para la barra flotante. En ancho expandido no hay
            // pastilla ni barra: 24dp como antes.
            val bottomContentPad = if (isExpandedWidth) 24.dp
                else if (playerState.current != null && !isPlayerExpanded) 176.dp
                else 104.dp

            Scaffold(
                modifier = Modifier.layerBackdrop(appBackdrop),
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = {
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier.padding(bottom = if (isExpandedWidth) 16.dp else 96.dp)
                    )
                }
            ) { _ ->
                Row(modifier = Modifier.fillMaxSize()) {
                    if (isExpandedWidth) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxHeight()
                                .statusBarsPadding()
                        ) {
                            Spacer(modifier = Modifier.height(16.dp))
                            destinations.forEach { item ->
                                val selected = currentDestination?.hasRoute(item.route::class) == true
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = {
                                        navController.navigate(item.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = {
                                        val iconVector = if (selected) item.selectedIcon else item.unselectedIcon
                                        if (item.route == DownloadsRoute && activeCount > 0) {
                                            BadgedBox(badge = { Badge { Text(activeCount.toString()) } }) {
                                                Icon(iconVector, contentDescription = stringResource(item.labelRes))
                                            }
                                        } else {
                                            Icon(iconVector, contentDescription = stringResource(item.labelRes))
                                        }
                                    },
                                    label = { Text(stringResource(item.labelRes)) },
                                    modifier = Modifier.testTag(item.testTag)
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        NavHost(
                            navController = navController,
                            startDestination = DiscoverRoute,
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 920.dp)
                        ) {
                            composable<DiscoverRoute> {
                                DiscoverScreen(
                                    state = discoverState,
                                    onCardClick = { item, list -> viewModel.playStream(item, isVideo = false, queueContext = list) },
                                    onVideoClick = { item, list -> viewModel.playStream(item, isVideo = true, queueContext = list) },
                                    onArtistClick = viewModel::openArtistById,
                                    onResolveArtists = viewModel::resolveArtistNames,
                                    onRefreshHome = viewModel::refreshHomeSections,
                                    onScrollingChanged = { isScrolling = it },
                                    bottomContentPadding = PaddingValues(
                                        bottom = bottomContentPad
                                    ),
                                    // (v1.10.5): la fila compacta de
                                    // Explorar muestra el ecualizador
                                    // sobre el arte de la rola que suena.
                                    playingId = if (playerState.isPlaying) playerState.current?.videoId else null
                                )
                            }

                            composable<SearchRoute> {
                                SearchScreen(
                                    state = discoverState,
                                    recentQueries = recentQueries,
                                    onQueryChange = viewModel::onQueryChange,
                                    onSubmitQuery = viewModel::submitQuery,
                                    onClearSearch = viewModel::clearSearch,
                                    onCardClick = { item, list -> viewModel.playStream(item, isVideo = false, queueContext = list, queueOrigin = QueueOrigin.SEARCH) },
                                    onVideoClick = { item, list -> viewModel.playStream(item, isVideo = true, queueContext = list, queueOrigin = QueueOrigin.SEARCH) },
                                    onDownloadClick = viewModel::openFormatMenu,
                                    onArtistClick = viewModel::openArtistById,
                                    onResolveArtists = viewModel::resolveArtistNames,
                                    onScrollingChanged = { isScrolling = it },
                                    // Fuentes externas (v1.12.0).
                                    searchSource = searchSource,
                                    externalSearchState = externalSearchState,
                                    userPreferences = userPrefs,
                                    onSearchSourceChange = viewModel::setSearchSource,
                                    onSubmitExternalQuery = viewModel::submitExternalQuery,
                                    onResolveExternalLink = viewModel::resolveExternalLink,
                                    onPlayExternalTrack = viewModel::playExternalTrack,
                                    onDownloadExternalTrack = { track, mode, videoFormat, audioFormat, selectedQuality ->
                                        externalDownloadScope.launch {
                                            var announced = false
                                            val result = viewModel.downloadExternalTrack(
                                                track, mode, videoFormat, audioFormat,
                                                selectedQuality
                                            ) { _, _, _ ->
                                                if (!announced) {
                                                    announced = true
                                                    externalDownloadScope.launch {
                                                        snackbarHostState.showSnackbar(
                                                            "Descarga iniciada: ${track.title}"
                                                        )
                                                    }
                                                }
                                            }
                                            // Sin fold: sus lambdas no son suspend y
                                            // showSnackbar sí lo es.
                                            if (result.isSuccess) {
                                                snackbarHostState.showSnackbar(
                                                    "Descarga terminada: ${track.title}"
                                                )
                                            } else {
                                                snackbarHostState.showSnackbar(
                                                    result.exceptionOrNull()?.message
                                                        ?: "Falló la descarga"
                                                )
                                            }
                                        }
                                    },
                                    onOpenSpotifySettings = {
                                        spotifySettingsNonce++
                                        navController.navigate(SettingsRoute) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    bottomContentPadding = PaddingValues(
                                        bottom = bottomContentPad
                                    )
                                )
                            }

                            composable<DownloadsRoute> {
                                DownloadsScreen(
                                    downloads = downloads,
                                    onCancelDownload = viewModel::cancelDownload,
                                    onRetryDownload = viewModel::retryDownload,
                                    onDeleteRecord = viewModel::deleteDownload,
                                    onClearFinished = viewModel::clearFinishedDownloads,
                                    onPlay = viewModel::playDownload,
                                    onScrollingChanged = { isScrolling = it },
                                    bottomContentPadding = PaddingValues(
                                        bottom = bottomContentPad
                                    )
                                )
                            }

                            composable<SettingsRoute> {
                                SettingsScreen(
                                    preferences = userPrefs,
                                    engineState = engineState,
                                    onModeChange = viewModel::updateDefaultMode,
                                    onVideoFormatChange = viewModel::updateDefaultVideoFormat,
                                    onAudioFormatChange = viewModel::updateDefaultAudioFormat,
                                    onVideoHeightChange = viewModel::updateDefaultVideoHeight,
                                    onAudioBitrateChange = viewModel::updateDefaultAudioBitrate,
                                    onEmbedMetadataChange = viewModel::updateEmbedMetadata,
                                    onIncludeSubtitlesChange = viewModel::updateIncludeSubtitles,
                                    onGlassEnabledChange = viewModel::updateGlassEnabled,
                                    // Credenciales de Spotify (v1.12.0).
                                    spotifyClientId = userPrefs.spotifyClientId,
                                    spotifyClientSecret = userPrefs.spotifyClientSecret,
                                    spotifyConfigured = spotifyConfigured,
                                    onSpotifyClientIdChange = viewModel::setSpotifyClientId,
                                    onSpotifyClientSecretChange = viewModel::setSpotifyClientSecret,
                                    onTestSpotifyCredentials = viewModel::testSpotifyCredentials,
                                    spotifySectionNonce = spotifySettingsNonce,
                                    onScrollingChanged = { isScrolling = it },
                                    bottomContentPadding = PaddingValues(
                                        bottom = bottomContentPad
                                    )
                                )
                            }
                        }
                    }
                }
            }

            val selectedList = discoverState.selectedList
            AnimatedVisibility(
                visible = selectedList != null,
                enter = fadeIn() + slideInVertically { it / 4 },
                exit = fadeOut() + slideOutVertically { it / 4 }
            ) {
                selectedList?.let { list ->
                    BackHandler {
                        viewModel.closeList()
                    }
                    ListDetailScreen(
                        list = list,
                        tracks = discoverState.listTracks,
                        isLoading = discoverState.isLoadingList,
                        onClose = viewModel::closeList,
                        onPlayAll = viewModel::playListFromDetail,
                        onTrackClick = viewModel::playListTrack,
                        onDownloadClick = viewModel::openFormatMenu,
                        onScrollingChanged = { isScrolling = it },
                        bottomContentPadding = PaddingValues(
                            bottom = bottomContentPad
                        ),
                        resolvedArtists = discoverState.resolvedArtists,
                        onResolveArtists = viewModel::resolveArtistNames,
                        onArtistClick = viewModel::openArtistById
                    )
                }
            }

            // Pantalla de artista (v1.11.0, punto 6): overlay propio
            // encima del NavHost, como la lista. Se compone DESPUÉS
            // de la lista (queda encima si ambas estuvieran abiertas)
            // y ANTES de las pastillas, que van al final para quedar
            // encima de todo (punto 10).
            val artistItem = discoverState.artistItem
            AnimatedVisibility(
                visible = artistItem != null,
                enter = fadeIn() + slideInVertically { it / 4 },
                exit = fadeOut() + slideOutVertically { it / 4 }
            ) {
                artistItem?.let { item ->
                    BackHandler {
                        viewModel.closeArtist()
                    }
                    ArtistScreen(
                        artist = discoverState.selectedArtist,
                        item = item,
                        isLoading = discoverState.isLoadingArtist,
                        resolvedArtists = discoverState.resolvedArtists,
                        onResolveArtists = viewModel::resolveArtistNames,
                        onClose = viewModel::closeArtist,
                        onPlayShuffle = viewModel::playArtistShuffle,
                        onTrackClick = viewModel::playArtistTrack,
                        onDownloadClick = viewModel::openFormatMenu,
                        onSectionClick = viewModel::openSection,
                        onArtistClick = viewModel::openArtistById,
                        onScrollingChanged = { isScrolling = it },
                        bottomContentPadding = PaddingValues(
                            bottom = bottomContentPad
                        )
                    )
                }
            }

            // Pastillas ENCIMA de todo (v1.11.0, punto 10): la barra
            // inferior flotante y la mini del reproductor se componen
            // DESPUÉS de los overlays de lista y artista, así que en
            // el Box se dibujan por encima de esas pantallas (antes
            // iban antes y la lista las tapaba). El reproductor
            // completo sigue después y las cubre cuando está abierto.
            if (!isExpandedWidth) {
                // Barra inferior FLOTANTE de vidrio, modelo exacto de
                // BitChord (FloatingBottomBar.kt): píldora
                // RoundedCornerShape(50) sobre el contenido, con una
                // pastilla de selección que VIAJA animada a la pestaña
                // activa y se ESTIRA (16%) y se APLASTA (8%) en el camino.
                val density = LocalDensity.current
                val haptics = LocalHapticFeedback.current
                val glassSpec = remember { spring<Float>(dampingRatio = 0.72f, stiffness = 320f) }
                val pillShape = remember { RoundedCornerShape(percent = 50) }
                val navBarInsets = WindowInsets.navigationBars
                val floatingBarInsets = remember(navBarInsets) {
                    navBarInsets.union(WindowInsets(bottom = 15.dp))
                }
                // La barra exporta su vidrio para que la pastilla lo
                // refracte; la fila de pestañas se graba aparte para lo
                // mismo. (Glass.kt)
                val barGlass = rememberLayerBackdrop()
                val tabRow = rememberLayerBackdrop()
                var rowSize by remember { mutableStateOf(IntSize.Zero) }
                var dragOffset by remember { mutableFloatStateOf(0f) }
                var dragStartIndex by remember { mutableIntStateOf(0) }
                var lastHapticTab by remember { mutableIntStateOf(0) }
                val n = destinations.size
                val gapPx = with(density) { 6.dp.toPx() }
                val tabWidthPx = if (rowSize.width > 0 && n > 0) {
                    (rowSize.width - gapPx * (n - 1)) / n
                } else 0f
                val tabStepPx = if (rowSize.width > 0 && n > 0) {
                    (rowSize.width + gapPx) / n
                } else 0f
                val selectedIndex = destinations.indexOfFirst {
                    currentDestination?.hasRoute(it.route::class) == true
                }.takeIf { it >= 0 } ?: 0
                val pillTargetPx = if (tabStepPx > 0f) {
                    selectedIndex * tabStepPx + dragOffset
                } else 0f
                val animatedPillOffset by animateFloatAsState(
                    targetValue = pillTargetPx,
                    animationSpec = glassSpec,
                    label = "pillOffset"
                )
                // Vidrio sostenido (v1.8): la pastilla es vidrio durante
                // TODO el viaje y se suelta al aterrizar (92% del
                // recorrido), en vez de manejarlo con el error del spring
                // que la apagaba a los ~0.5 s y la dejaba plana en reposo.
                // derivedStateOf solo avisa cuando el resultado cambia
                // (0 ↔ 1), así que el spring no recompone la barra en
                // cada frame del viaje.
                val pillGlassTarget by remember(selectedIndex) {
                    derivedStateOf {
                        val step = if (rowSize.width > 0 && n > 0) {
                            (rowSize.width + gapPx) / n
                        } else 0f
                        val target = if (step > 0f) selectedIndex * step + dragOffset else 0f
                        val frac = if (step > 0f) {
                            (abs(target - animatedPillOffset) / step).coerceIn(0f, 1f)
                        } else 0f
                        if (frac > 0.08f) 1f else 0f
                    }
                }
                val pillGlass by animateFloatAsState(
                    targetValue = pillGlassTarget,
                    animationSpec = tween(durationMillis = 150),
                    label = "pillGlass"
                )
                LaunchedEffect(selectedIndex) {
                    dragOffset = 0f
                    lastHapticTab = selectedIndex
                }
                val pillFill = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                val rowHeightDp = with(density) { rowSize.height.toDp() }

                CompositionLocalProvider(LocalGlassExport provides barGlass) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .windowInsetsPadding(floatingBarInsets)
                            .padding(start = 19.dp, end = 19.dp, bottom = 6.dp)
                            .fillMaxWidth()
                            .liquidGlass(shape = pillShape)
                            .padding(horizontal = 4.dp, vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onSizeChanged { rowSize = it }
                                .layerBackdrop(tabRow)
                                .pointerInput(destinations, tabStepPx) {
                                    detectHorizontalDragGestures(
                                        onDragStart = { dragStartIndex = selectedIndex },
                                        onDragCancel = { dragOffset = 0f },
                                        onDragEnd = {
                                            if (tabStepPx <= 0f) {
                                                dragOffset = 0f
                                                return@detectHorizontalDragGestures
                                            }
                                            dragOffset = 0f
                                            if (lastHapticTab != selectedIndex) {
                                                navController.navigate(destinations[lastHapticTab].route) {
                                                    popUpTo(navController.graph.findStartDestination().id) {
                                                        saveState = true
                                                    }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                            }
                                        },
                                        onHorizontalDrag = { _, dragAmount ->
                                            if (tabStepPx <= 0f) return@detectHorizontalDragGestures
                                            dragOffset = (dragOffset + dragAmount).coerceIn(
                                                -dragStartIndex * tabStepPx,
                                                (n - 1 - dragStartIndex) * tabStepPx
                                            )
                                            val hovered = (dragStartIndex + (dragOffset / tabStepPx).roundToInt())
                                                .coerceIn(0, n - 1)
                                            if (hovered != lastHapticTab) {
                                                lastHapticTab = hovered
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        }
                                    )
                                },
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            destinations.forEachIndexed { index, item ->
                                val selected = index == selectedIndex
                                FloatingNavToolbarTab(
                                    selected = selected,
                                    label = stringResource(item.labelRes),
                                    icon = if (selected) item.selectedIcon else item.unselectedIcon,
                                    badgeCount = if (item.route == DownloadsRoute) activeCount else 0,
                                    testTag = item.testTag,
                                    onClick = {
                                        navController.navigate(item.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        // Pastilla de selección ENCIMA de las pestañas
                        // (v1.8, como BitChord): el lente tiene que doblar
                        // los iconos, y detrás quedaban tapados. La
                        // pastilla no intercepta toques (no tiene
                        // clickable): pasan a la fila de pestañas.
                        Box(
                            modifier = Modifier
                                .size(
                                    width = with(density) { tabWidthPx.toDp() },
                                    height = rowHeightDp
                                )
                                .graphicsLayer {
                                    // Solo dibujo, sin recomposición: el
                                    // offset/escala se animan en la capa.
                                    // El vidrio se congela durante el viaje
                                    // (pillGlass es 0 o 1 con un fundido de
                                    // 150 ms al arrancar/aterrizar), así que
                                    // el lente no se re-renderiza por frame.
                                    val step = if (rowSize.width > 0 && n > 0) {
                                        (rowSize.width + gapPx) / n
                                    } else 0f
                                    val target = if (step > 0f) {
                                        selectedIndex * step + dragOffset
                                    } else 0f
                                    val travel = if (step > 0f) {
                                        (abs(target - animatedPillOffset) / step)
                                            .coerceIn(0f, 1f)
                                    } else 0f
                                    val grow = if (rowHeightDp > 0.dp) {
                                        (9.dp / rowHeightDp) * travel
                                    } else 0f
                                    translationX = animatedPillOffset
                                    translationY = -travel * 4.5.dp.toPx()
                                    scaleX = 1f + travel * 0.16f
                                    scaleY = (1f + grow) * (1f - travel * 0.08f)
                                }
                                .glassSelectionPill(
                                    fillColor = pillFill,
                                    barGlass = barGlass,
                                    tabRow = tabRow,
                                    material = pillGlass,
                                    glassPresence = pillGlass
                                )
                        )
                    }
                }
            }

            val lastPlayerState = remember { mutableStateOf(playerState) }
            if (playerState.current != null) lastPlayerState.value = playerState
            AnimatedVisibility(
                visible = playerState.current != null && !isPlayerExpanded,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        bottom = if (isExpandedWidth) 16.dp else 92.dp
                    )
            ) {
                MiniPlayerBar(
                    state = lastPlayerState.value,
                    onTogglePlay = viewModel::togglePlay,
                    onNext = viewModel::playNext,
                    onPrevious = viewModel::playPrevious,
                    onClick = viewModel::expandPlayer,
                    resolvedArtists = discoverState.resolvedArtists,
                    onResolveArtists = viewModel::resolveArtistNames,
                    onArtistClick = viewModel::openArtistById
                )
            }

            AnimatedVisibility(
                visible = isPlayerExpanded,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut()
            ) {
                BackHandler {
                    viewModel.collapsePlayer()
                }
                FullPlayerScreen(
                    state = playerState,
                    positionMs = viewModel.playerPositionMs,
                    lyricsPositionMs = viewModel.playerLyricsPositionMs,
                    player = viewModel.player,
                    onTogglePlay = viewModel::togglePlay,
                    onNext = viewModel::playNext,
                    onPrevious = viewModel::playPrevious,
                    onSeek = viewModel::seekTo,
                    onClose = viewModel::collapsePlayer,
                    onCycleRepeat = viewModel::cycleRepeatMode,
                    onToggleShuffle = viewModel::toggleShuffle,
                    onSpeedChange = viewModel::setPlaybackSpeed,
                    onPlayTrack = viewModel::playQueueTrack,
                    onVolumeChange = viewModel::setVolume,
                    onToggleLike = viewModel::toggleLike,
                    onDownloadCurrent = ::downloadCurrentTrack,
                    canDownload = playerState.current?.videoId?.isNotBlank() == true,
                    lyricsState = lyricsState,
                    resolvedArtists = discoverState.resolvedArtists,
                    onResolveArtists = viewModel::resolveArtistNames,
                    onArtistClick = viewModel::openArtistById
                )
            }

            // El menú de descarga va AL FINAL (v1.10): en Compose los
            // hijos de un Box se dibujan en orden, así que lo que va
            // después queda ENCIMA. Antes el menú se declaraba ANTES de
            // la pantalla de la playlist y la lista lo tapaba: al darle
            // a Descargar dentro de una playlist el menú no salía y
            // había que salirse de la lista. Ahora queda por encima de
            // todo (playlist, inicio, búsqueda y reproductor).
            val selectedMedia = discoverState.selectedMediaForMenu
            // Hoja de descarga (v1.10.3, punto 6): entrada slide-up
            // 260 ms y salida 180 ms, FastOutSlowIn.
            // (v1.10.3, agregado): la entrada ahora es un muelle con
            // rebote suave (dampingRatio 0.78, stiffness 380) + fade
            // 220 ms; los grupos del contenido entran además
            // escalonados dentro de la hoja (LiquidFormatMenu.kt).
            // La salida sigue igual (tween 180 ms).
            AnimatedVisibility(
                visible = selectedMedia != null,
                enter = fadeIn(animationSpec = tween(220)) +
                    slideInVertically(
                        animationSpec = spring(dampingRatio = 0.78f, stiffness = 380f)
                    ) { it },
                exit = fadeOut(animationSpec = tween(180)) +
                    slideOutVertically(
                        animationSpec = tween(180, easing = FastOutSlowInEasing)
                    ) { it }
            ) {
                selectedMedia?.let { media ->
                    BackHandler {
                        viewModel.dismissFormatMenu()
                    }
                    ExpressiveFormatMenuOverlay(
                        media = media,
                        isLoadingMetadata = discoverState.isLoadingMenuMetadata,
                        initialPreferences = userPrefs,
                        onDismiss = viewModel::dismissFormatMenu,
                        onDownloadConfirmed = { cfg -> triggerDownloadWithPermissionCheck(cfg) }
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun FloatingNavToolbarTab(
    selected: Boolean,
    label: String,
    icon: ImageVector,
    badgeCount: Int,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Modelo exacto de BitChord (FloatingBottomBar.kt): columna con
    // glifo de 28dp y etiqueta de 10sp SIEMPRE visible (no solo en la
    // activa), padding vertical 6.5dp, separación glifo-etiqueta 1dp.
    // El icono seleccionado crece 1.08x con el spring de vidrio y el
    // tinte anima en 200ms: seleccionado = color de contenido sobre
    // vidrio, no seleccionado = ese mismo color al 65%.
    val glassSpec = remember { spring<Float>(dampingRatio = 0.72f, stiffness = 320f) }
    val contentColor by animateColorAsState(
        targetValue = if (selected) glassContentColor() else glassContentColor().copy(alpha = 0.65f),
        animationSpec = tween(200),
        label = "tabTint"
    )
    val iconScale by animateFloatAsState(
        targetValue = if (selected) 1.08f else 1f,
        animationSpec = glassSpec,
        label = "tabIconScale"
    )
    Column(
        modifier = modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(vertical = 6.5.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        BadgedBox(
            badge = {
                if (badgeCount > 0) {
                    Badge(
                        containerColor = MaterialTheme.colorScheme.tertiary,
                        contentColor = MaterialTheme.colorScheme.onTertiary
                    ) {
                        Text(badgeCount.toString(), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                modifier = Modifier
                    .size(28.dp)
                    .scale(iconScale),
                tint = contentColor
            )
        }
        Spacer(modifier = Modifier.height(1.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                letterSpacing = 0.5.sp
            ),
            color = contentColor,
            maxLines = 1
        )
    }
}
