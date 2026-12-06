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
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.model.DownloadConfig
import com.example.ui.components.ExpressiveFormatMenuOverlay
import com.example.ui.components.FullPlayerScreen
import com.example.ui.components.MiniPlayerBar
import com.example.ui.screens.DiscoverScreen
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.ListDetailScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.LiquidDropTheme
import com.example.ui.viewmodel.MainViewModel
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
data object DiscoverRoute

@Serializable
data object SearchRoute

@Serializable
data object DownloadsRoute

@Serializable
data object SettingsRoute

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

    val discoverState by viewModel.discoverState.collectAsStateWithLifecycle()
    val engineState by viewModel.engineState.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val activeCount by viewModel.activeDownloadCount.collectAsStateWithLifecycle()
    val recentQueries by viewModel.recentQueries.collectAsStateWithLifecycle()
    val userPrefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val isPlayerExpanded by viewModel.isPlayerExpanded.collectAsStateWithLifecycle()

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

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isExpandedWidth = maxWidth >= 840.dp

            Scaffold(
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
                                    onDownloadClick = viewModel::openFormatMenu,
                                    bottomContentPadding = PaddingValues(
                                        bottom = if (isExpandedWidth) 24.dp else 104.dp
                                    )
                                )
                            }

                            composable<SearchRoute> {
                                SearchScreen(
                                    state = discoverState,
                                    recentQueries = recentQueries,
                                    onQueryChange = viewModel::onQueryChange,
                                    onSubmitQuery = viewModel::submitQuery,
                                    onClearSearch = viewModel::clearSearch,
                                    onCardClick = { item, list -> viewModel.playStream(item, isVideo = false, queueContext = list) },
                                    onVideoClick = { item, list -> viewModel.playStream(item, isVideo = true, queueContext = list) },
                                    onDownloadClick = viewModel::openFormatMenu,
                                    bottomContentPadding = PaddingValues(
                                        bottom = if (isExpandedWidth) 24.dp else 104.dp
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
                                    bottomContentPadding = PaddingValues(
                                        bottom = if (isExpandedWidth) 24.dp else 104.dp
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
                                    bottomContentPadding = PaddingValues(
                                        bottom = if (isExpandedWidth) 24.dp else 104.dp
                                    )
                                )
                            }
                        }
                    }
                }
            }

            if (!isExpandedWidth) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        destinations.forEach { item ->
                            val selected = currentDestination?.hasRoute(item.route::class) == true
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
                                }
                            )
                        }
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
                        bottom = if (isExpandedWidth) 16.dp else 96.dp
                    )
            ) {
                MiniPlayerBar(
                    state = lastPlayerState.value,
                    onTogglePlay = viewModel::togglePlay,
                    onClick = viewModel::expandPlayer
                )
            }

            val selectedMedia = discoverState.selectedMediaForMenu
            AnimatedVisibility(
                visible = selectedMedia != null,
                enter = fadeIn() + slideInVertically { it / 4 },
                exit = fadeOut() + slideOutVertically { it / 4 }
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
                        onDownloadClick = viewModel::openFormatMenu
                    )
                }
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
                    player = viewModel.player,
                    onTogglePlay = viewModel::togglePlay,
                    onNext = viewModel::playNext,
                    onPrevious = viewModel::playPrevious,
                    onSeek = viewModel::seekTo,
                    onClose = viewModel::collapsePlayer,
                    onCycleRepeat = viewModel::cycleRepeatMode,
                    onToggleShuffle = viewModel::toggleShuffle,
                    onSpeedChange = viewModel::setPlaybackSpeed,
                    onSeekRelative = viewModel::seekRelative,
                    onPlayTrack = viewModel::playQueueTrack
                )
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
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            Color.Transparent
        },
        label = "tabContainerColor"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        label = "tabContentColor"
    )
    val iconScale by animateFloatAsState(
        targetValue = if (selected) 1.15f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "tabIconScale"
    )
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.9f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "tabPressScale"
    )

    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
        tonalElevation = 0.dp,
        interactionSource = interactionSource,
        modifier = Modifier
            .height(48.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = if (selected) 18.dp else 14.dp)
                .animateContentSize(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (badgeCount > 0) {
                BadgedBox(
                    badge = {
                        Badge(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ) {
                            Text(badgeCount.toString())
                        }
                    }
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        modifier = Modifier
                            .size(22.dp)
                            .graphicsLayer {
                                scaleX = iconScale
                                scaleY = iconScale
                            }
                    )
                }
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    modifier = Modifier
                        .size(22.dp)
                        .graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                        }
                )
            }
            if (selected) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}
