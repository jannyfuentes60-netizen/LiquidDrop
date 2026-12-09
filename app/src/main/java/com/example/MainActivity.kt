package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.audio.AudioOutputManager
import com.example.audio.AudioRouteInfo
import com.example.audio.RemoteSink
import com.example.model.DownloadConfig
import com.example.model.MediaItem
import com.example.ui.backdrop.backdrops.layerBackdrop
import com.example.ui.backdrop.backdrops.rememberLayerBackdrop
import com.example.ui.components.AudioOutputSheet
import com.example.ui.components.ExpressiveFormatMenuOverlay
import com.example.ui.components.FullPlayerScreen
import com.example.ui.components.GlassMode
import com.example.ui.components.MornyeMotion
import com.example.ui.components.glassCircleButton
import com.example.ui.components.mornyePress
import com.example.ui.components.LocalAppBackdrop
import com.example.ui.components.LocalGlassExport
import com.example.ui.components.LocalGlassMode
import com.example.ui.components.LocalLiquidGlassEnabled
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
import com.example.ui.viewmodel.LyricsUiState
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.QueueOrigin
import com.example.util.AppLog
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.io.File
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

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
        // Breadcrumbs de arranque (v1.12.0 fix4): al mismo startup.log
        // plano que AppLog.startupLog (Android/data/<package>/files/).
        // Si la muerte es una excepción Java en la primera composición,
        // crash_plain.log trae el stacktrace; si el log termina después
        // de setContent sin stacktrace, la muerte es nativa/del sistema
        // durante el primer frame.
        AppLog.startupLog(this, "MainActivity: antes de setContent")
        setContent {
            LiquidDropTheme {
                LiquidDropMainApp(
                    viewModel = viewModel,
                    audioOutputManager = { (application as LiquidDropApp).container.audioOutputManager }
                )
            }
        }
        AppLog.startupLog(this, "MainActivity: despues de setContent")
    }
}

@Composable
private fun LiquidDropMainApp(
    viewModel: MainViewModel,
    audioOutputManager: () -> AudioOutputManager
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Vidrio SEGURO tras el primer frame (v1.12.0 fix6): fix5 probó
    // que la app abre con el vidrio apagado en el primer frame,
    // PERO se cierra al prenderse el vidrio completo — el vidrio
    // Mornye en sí no corre en el A07 (muerte NATIVA del
    // RenderThread sin stacktrace; crash_plain.log ni existe). La
    // primera composición se pinta en sólido (GlassMode.OFF + vidrio
    // deshabilitado) y tras el primer frame dibujado se prende solo
    // el VIDRIO SEGURO (GlassMode.SAFE: blur por RenderEffect +
    // tinte, sin RuntimeShader AGSL de lente/dispersión ni de
    // highlight). Si el vidrio seguro aguanta, el asesino es el
    // shader AGSL; si también muere, es el blur o la maquinaria del
    // vidrio. El modo de Ajustes (FULL/FROST/OFF) se conserva: solo
    // se tapa con SAFE mientras dure el diagnóstico.
    var glassArmed by remember { mutableStateOf(false) }
    // Breadcrumb (v1.12.0 fix4): corre una sola vez cuando la primera
    // composición entra; si el startup.log trae esta línea, la primera
    // composición completó y la muerte fue al renderizar o después.
    LaunchedEffect(Unit) {
        AppLog.startupLog(context, "MainActivity: primera composicion")
        // Esperar a que el primer frame (en sólido) se dibuje antes
        // de prender el vidrio: sin esto, el cambio de estado se
        // recompondría en el mismo frame y el primer frame dibujado
        // ya llevaría vidrio.
        withFrameNanos { }
        AppLog.startupLog(context, "vidrio seguro: prendido tras primer frame")
        glassArmed = true
    }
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
    val playerPanel by viewModel.playerPanel.collectAsStateWithLifecycle()
    val recentlyPlayed by viewModel.recentlyPlayed.collectAsStateWithLifecycle()
    val homeLayout by viewModel.homeLayoutEntries.collectAsStateWithLifecycle()
    // Salida de audio perezosa (v1.12.0 fix3): el manager no existe
    // hasta el primer uso real (abrir la hoja "Salida de audio", que
    // lo construye en su onClick). Antes de eso no hay sink remoto y
    // la ruta es la del teléfono; los flujos cambian al del manager
    // en cuanto se construye.
    val outputManagerRef = remember { mutableStateOf<AudioOutputManager?>(null) }
    fun ensureOutputManager(): AudioOutputManager =
        outputManagerRef.value ?: audioOutputManager().also { outputManagerRef.value = it }
    val noRemoteSinkFlow = remember { MutableStateFlow<RemoteSink?>(null) }
    val remoteSink by (outputManagerRef.value?.remoteSinkFlow ?: noRemoteSinkFlow)
        .collectAsStateWithLifecycle()
    val noRouteFlow = remember { MutableStateFlow(AudioRouteInfo.default()) }
    val outputRoute by (outputManagerRef.value?.route ?: noRouteFlow)
        .collectAsStateWithLifecycle()
    val density = LocalDensity.current
    var showAudioOutputSheet by remember { mutableStateOf(false) }

    // Último estado con rola (para que la pastilla no parpadee al
    // cambiar de rola): se actualiza solo cuando hay rola.
    val lastPlayerState = remember { mutableStateOf(playerState) }
    if (playerState.current != null) lastPlayerState.value = playerState

    // Barra inferior con dos estados (v1.12.0, Mornye §6): fold 0 =
    // abierta (pastilla completa + barra), 1 = compacta (casa + mini
    // + lupa). Se colapsa al bajar 28 dp y se reabre al subir 28 dp
    // (umbrales simétricos; Mornye solo reabre arriba del todo, el
    // usuario describe reabrir al subir).
    val foldAnim = remember { Animatable(0f) }
    val fold by foldAnim.asState()
    var foldAccum by remember { mutableFloatStateOf(0f) }

    // Morph de minimizar (v1.12.0, Mornye §9.4): la portada vuela
    // sola hasta la pastilla y rebota al encajar; el resto del
    // contenido se desvanece con la salida del reproductor.
    var lastCoverRect by remember { mutableStateOf<Rect?>(null) }
    var miniCoverRect by remember { mutableStateOf<Rect?>(null) }
    var miniPillRect by remember { mutableStateOf<Rect?>(null) }
    var flyingCover by remember { mutableStateOf<FlyingCover?>(null) }
    val flyingProgress = remember { Animatable(0f) }
    val pillDip = remember { Animatable(0f) }

    // Morph de apertura: el reproductor crece desde la pastilla.
    val openProgress = remember { Animatable(1f) }
    LaunchedEffect(isPlayerExpanded) {
        if (isPlayerExpanded) {
            openProgress.snapTo(0f)
            openProgress.animateTo(1f, MornyeMotion.slowSpring)
        }
    }

    // Salida remota (v1.12.0, Mornye §10): espejar el sink al
    // PlayerManager; al desconectar, reanudar en local con la
    // posición que tenía el receptor. La primera composición con
    // sink null NO reanuda nada (fix3: antes llamaba a
    // resumeLocalAfterCast() al arrancar y eso tocaba el manager).
    var hadRemoteSink by remember { mutableStateOf(false) }
    LaunchedEffect(remoteSink) {
        viewModel.setRemoteSink(remoteSink)
        if (remoteSink == null) {
            if (hadRemoteSink) {
                hadRemoteSink = false
                viewModel.resumeLocalAfterCast()
            }
        } else {
            hadRemoteSink = true
        }
    }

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

    // Compartir la rola que suena (menú ⋯ del reproductor, v1.12.0):
    // streaming = enlace a YouTube Music; local = el archivo por
    // FileProvider (el provider ya existe en el manifiesto).
    fun shareTrack() {
        val track = playerState.current ?: return
        if (track.videoId.isBlank()) {
            val uri = when {
                track.uri.startsWith("content://") -> Uri.parse(track.uri)
                track.uri.isNotBlank() -> runCatching {
                    FileProvider.getUriForFile(
                        context, "${context.packageName}.fileprovider", File(track.uri)
                    )
                }.getOrNull()
                else -> null
            } ?: return
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "audio/*"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Compartir ${track.title}"))
        } else {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(
                    Intent.EXTRA_TEXT,
                    "Escucha ${track.title} de ${track.channel}: " +
                        "https://music.youtube.com/watch?v=${track.videoId}"
                )
            }
            context.startActivity(Intent.createChooser(intent, "Compartir"))
        }
    }

    // Compartir la letra que suena (menú ⋯ / menú de la letra).
    fun shareLyrics() {
        val track = playerState.current ?: return
        val ready = lyricsState as? LyricsUiState.Ready ?: return
        val text = buildString {
            appendLine("${track.title} — ${track.channel}")
            appendLine()
            ready.lines.forEach { appendLine(it.text) }
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, "Compartir letra"))
    }

    // Abrir la rola en otra app (menú ⋯): YouTube Music si es
    // streaming; el archivo local con un reproductor externo.
    fun openExternal() {
        val track = playerState.current ?: return
        val uri = if (track.videoId.isNotBlank()) {
            Uri.parse("https://music.youtube.com/watch?v=${track.videoId}")
        } else if (track.uri.startsWith("content://")) {
            Uri.parse(track.uri)
        } else if (track.uri.isNotBlank()) {
            runCatching {
                FileProvider.getUriForFile(
                    context, "${context.packageName}.fileprovider", File(track.uri)
                )
            }.getOrNull()
        } else null
        if (uri == null) return
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            if (track.videoId.isBlank()) {
                setDataAndType(uri, "audio/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        runCatching { context.startActivity(intent) }
    }

    // Minimizar con morph (v1.12.0, Mornye §9.4): baja el
    // reproductor y la portada vuela sola desde su rect hasta la
    // portada de la pastilla, con rebote al aterrizar (landingSpring
    // 500 ms, 0.22) y un dip de la pastilla al encajar (~95% del
    // vuelo). Sin rects (primera vez sin pastilla medida) solo baja.
    fun minimizePlayer(dragOffsetY: Float) {
        val track = playerState.current
        val start = lastCoverRect?.translate(0f, dragOffsetY)
        val end = miniCoverRect
        viewModel.collapsePlayer()
        if (track != null && start != null && end != null &&
            track.thumbnailUrl.isNotBlank()
        ) {
            val flight = FlyingCover(track.thumbnailUrl, start, end)
            flyingCover = flight
            scope.launch {
                flyingProgress.snapTo(0f)
                flyingProgress.animateTo(1f, MornyeMotion.landingSpring)
                if (flyingCover == flight) flyingCover = null
            }
            scope.launch {
                snapshotFlow { flyingProgress.value }.first { it >= 0.95f }
                pillDip.animateTo(9f, spring(stiffness = 500f, dampingRatio = 0.6f))
                pillDip.animateTo(0f, spring(stiffness = 500f, dampingRatio = 0.6f))
            }
        }
    }

    val destinations = remember {
        listOf(
            NavDestinationItem(
                route = DiscoverRoute,
                labelRes = R.string.nav_discover,
                selectedIcon = Icons.Rounded.Home,
                unselectedIcon = Icons.Outlined.Home,
                testTag = "nav_discover"
            ),
            NavDestinationItem(
                route = DownloadsRoute,
                labelRes = R.string.nav_downloads,
                selectedIcon = Icons.Rounded.Download,
                unselectedIcon = Icons.Outlined.Download,
                testTag = "nav_downloads"
            ),
            NavDestinationItem(
                route = SearchRoute,
                labelRes = R.string.nav_search,
                selectedIcon = Icons.Rounded.Search,
                unselectedIcon = Icons.Outlined.Search,
                testTag = "nav_search"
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

    // Al cambiar de pestaña, ninguna lista está desplazándose y la
    // barra inferior se reabre.
    LaunchedEffect(currentDestination) {
        isScrolling = false
        scope.launch { foldAnim.animateTo(0f, MornyeMotion.glassMorphSpring) }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        CompositionLocalProvider(
            LocalAppBackdrop provides appBackdrop,
            // (v1.12.0 fix6) Vidrio seguro tras el primer frame: el
            // modo real (FULL/FROST) se tapa con SAFE mientras dure
            // el diagnóstico; OFF (primer frame, o interruptor de
            // Ajustes) se respeta. LocalLiquidGlassEnabled en false
            // cubre además liquidGlassRim, que no mira el modo.
            LocalGlassMode provides when {
                !glassArmed -> GlassMode.OFF
                glassMode == GlassMode.OFF -> GlassMode.OFF
                else -> GlassMode.SAFE
            },
            LocalLiquidGlassEnabled provides glassArmed
        ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isExpandedWidth = maxWidth >= 840.dp

            // Conexión de colapso de la barra (v1.12.0, Mornye §6):
            // acumular 28 dp bajando → colapsar; 28 dp subiendo →
            // reabrir. Ignora el scroll con el reproductor abierto
            // (ahí el dismiss lo maneja el reproductor) y en ancho
            // expandido (no hay barra).
            val foldThresholdPx = with(density) { 28.dp.toPx() }
            val foldConnection = remember(isPlayerExpanded, isExpandedWidth) {
                object : NestedScrollConnection {
                    override fun onPostScroll(
                        consumed: Offset,
                        available: Offset,
                        source: NestedScrollSource
                    ): Offset {
                        if (isPlayerExpanded || isExpandedWidth) return Offset.Zero
                        val dy = consumed.y
                        if (dy == 0f) return Offset.Zero
                        if ((dy > 0f && foldAccum < 0f) ||
                            (dy < 0f && foldAccum > 0f)
                        ) foldAccum = 0f
                        foldAccum += dy
                        if (foldAccum >= foldThresholdPx) {
                            foldAccum = 0f
                            scope.launch {
                                foldAnim.animateTo(1f, MornyeMotion.glassMorphSpring)
                            }
                        } else if (foldAccum <= -foldThresholdPx) {
                            foldAccum = 0f
                            scope.launch {
                                foldAnim.animateTo(0f, MornyeMotion.glassMorphSpring)
                            }
                        }
                        return Offset.Zero
                    }
                }
            }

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
                modifier = Modifier
                    .layerBackdrop(appBackdrop)
                    .nestedScroll(foldConnection),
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
                            enterTransition = { fadeIn(animationSpec = tween(150)) },
                            exitTransition = { fadeOut(animationSpec = tween(150)) },
                            popEnterTransition = { fadeIn(animationSpec = tween(150)) },
                            popExitTransition = { fadeOut(animationSpec = tween(150)) },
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
                                    playingId = if (playerState.isPlaying) playerState.current?.videoId else null,
                                    // Datos reales del inicio Mornye
                                    // (v1.12.0): historial, descargas y
                                    // layout editable (Edit Home).
                                    recentlyPlayed = recentlyPlayed,
                                    downloads = downloads,
                                    homeLayout = homeLayout,
                                    onLocalClick = viewModel::playDownload,
                                    onProfileClick = {
                                        navController.navigate(SettingsRoute) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    onGoSearch = {
                                        navController.navigate(SearchRoute) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    onMoveHomeSection = viewModel::moveHomeSection,
                                    onToggleHomeSection = viewModel::toggleHomeSection,
                                    onResetHomeLayout = viewModel::resetHomeLayout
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
            // Croma inferior con dos estados (v1.12.0, Mornye §6):
            // UNA sola columna — fila mini + barra de navegación —
            // que colapsa a compacta al bajar (fold 0 → 1) y se reabre
            // al subir. Los círculos (casa/lupa) entran por los lados
            // con fold^0.6 y la barra se encoge en altura y alfa.
            if (!isExpandedWidth) {
                var navBarHeight by remember { mutableStateOf(66.dp) }
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, bottom = 6.dp)
                        .fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Fila mini: pastilla completa arriba cuando está
                    // abierta; compacta (casa + mini + lupa) al bajar.
                    AnimatedVisibility(
                        visible = playerState.current != null && !isPlayerExpanded,
                        enter = slideInVertically { it } + fadeIn(),
                        exit = slideOutVertically { it } + fadeOut()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer { translationY = pillDip.value },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp * fold)
                        ) {
                            // Círculo casa (Mornye §6): en abierto no
                            // ocupa nada; al colapsar entra desde la
                            // izquierda (fold^0.6). Picarlo reabre la
                            // barra y va a Inicio.
                            val homeSource = remember { MutableInteractionSource() }
                            Box(
                                modifier = Modifier
                                    .size(width = 52.dp * fold, height = 52.dp)
                                    .clip(RoundedCornerShape(percent = 50))
                                    .graphicsLayer {
                                        alpha = fold
                                        val s = fold.toDouble().pow(0.6).toFloat()
                                        scaleX = s
                                        scaleY = s
                                        translationX = (1f - fold) * -24.dp.toPx()
                                    }
                                    .glassCircleButton()
                                    .mornyePress(homeSource)
                                    .clickable(
                                        interactionSource = homeSource,
                                        indication = null,
                                        onClick = {
                                            scope.launch { foldAnim.animateTo(0f, MornyeMotion.glassMorphSpring) }
                                            navController.navigate(DiscoverRoute) {
                                                popUpTo(navController.graph.findStartDestination().id) {
                                                    saveState = true
                                                }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Home,
                                    contentDescription = stringResource(R.string.nav_discover),
                                    tint = glassContentColor(),
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            MiniPlayerBar(
                                state = lastPlayerState.value,
                                onTogglePlay = viewModel::togglePlay,
                                onNext = viewModel::playNext,
                                onPrevious = viewModel::playPrevious,
                                onClick = viewModel::expandPlayer,
                                compact = fold > 0.5f,
                                onCoverBounds = { miniCoverRect = it },
                                onPillBounds = { miniPillRect = it },
                                resolvedArtists = discoverState.resolvedArtists,
                                onResolveArtists = viewModel::resolveArtistNames,
                                onArtistClick = viewModel::openArtistById,
                                modifier = Modifier.weight(1f)
                            )
                            // Círculo lupa: espejo del de casa, va a Buscar.
                            val searchSource = remember { MutableInteractionSource() }
                            Box(
                                modifier = Modifier
                                    .size(width = 52.dp * fold, height = 52.dp)
                                    .clip(RoundedCornerShape(percent = 50))
                                    .graphicsLayer {
                                        alpha = fold
                                        val s = fold.toDouble().pow(0.6).toFloat()
                                        scaleX = s
                                        scaleY = s
                                        translationX = (1f - fold) * 24.dp.toPx()
                                    }
                                    .glassCircleButton()
                                    .mornyePress(searchSource)
                                    .clickable(
                                        interactionSource = searchSource,
                                        indication = null,
                                        onClick = {
                                            scope.launch { foldAnim.animateTo(0f, MornyeMotion.glassMorphSpring) }
                                            navController.navigate(SearchRoute) {
                                                popUpTo(navController.graph.findStartDestination().id) {
                                                    saveState = true
                                                }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = stringResource(R.string.nav_search),
                                    tint = glassContentColor(),
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    }
                    // Barra de navegación: se encoge en altura y se
                    // apaga (alfa) con fold; a fold 1 no ocupa nada.
                    // La altura se mide en abierto (fold < 0.05).
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height((navBarHeight * (1f - fold)).coerceAtLeast(0.dp))
                            .clip(RoundedCornerShape(percent = 50))
                            .graphicsLayer {
                                alpha = (1f - fold / 0.45f).coerceIn(0f, 1f)
                            }
                            .onSizeChanged {
                                if (fold < 0.05f && it.height > 0) {
                                    navBarHeight = with(density) { it.height.toDp() }
                                }
                            }
                    ) {
                val haptics = LocalHapticFeedback.current
                val glassSpec = remember { spring<Float>(dampingRatio = 0.72f, stiffness = 320f) }
                val pillShape = remember { RoundedCornerShape(percent = 50) }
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
                }                    }
                }
            }

            AnimatedVisibility(
                visible = isPlayerExpanded,
                enter = fadeIn(animationSpec = tween(150)),
                exit = fadeOut(animationSpec = tween(150)) +
                    slideOutVertically(animationSpec = tween(300)) { it }
            ) {
                BackHandler {
                    minimizePlayer(0f)
                }
                // Morph de apertura (v1.12.0, Mornye §9.4): el
                // reproductor crece desde la pastilla (radio 32 → 0);
                // sólido al 20%, contenido visible al 25%.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val p = openProgress.value
                            val pill = miniPillRect
                            if (pill != null && p < 1f) {
                                val w = size.width
                                val h = size.height
                                scaleX = ((pill.width / w) + (1f - pill.width / w) * p)
                                    .coerceIn(0f, 1f)
                                scaleY = ((pill.height / h) + (1f - pill.height / h) * p)
                                    .coerceIn(0f, 1f)
                                translationX = (pill.center.x - w / 2f) * (1f - p)
                                translationY = (pill.center.y - h / 2f) * (1f - p)
                                alpha = if (p < 0.25f) 0f
                                else ((p - 0.25f) / 0.75f).coerceIn(0f, 1f)
                            }
                        }
                ) {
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
                    panel = playerPanel,
                    onPanelChange = viewModel::setPlayerPanel,
                    outputRoute = outputRoute,
                    onAudioOutputClick = { ensureOutputManager(); showAudioOutputSheet = true },
                    onShareTrack = ::shareTrack,
                    onShareLyrics = ::shareLyrics,
                    onOpenExternal = ::openExternal,
                    onMinimize = ::minimizePlayer,
                    onCoverBounds = { lastCoverRect = it },
                    resolvedArtists = discoverState.resolvedArtists,
                    onResolveArtists = viewModel::resolveArtistNames,
                    onArtistClick = viewModel::openArtistById
                )
                }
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

            // Hoja "Salida de audio" (v1.12.0, Mornye §10): la
            // animación la pone el llamador (la hoja no tiene
            // AnimatedVisibility interno).
            AnimatedVisibility(
                visible = showAudioOutputSheet,
                enter = fadeIn(animationSpec = tween(220)) +
                    slideInVertically(animationSpec = MornyeMotion.slowSpringOffset) { it },
                exit = fadeOut(animationSpec = tween(180)) +
                    slideOutVertically(animationSpec = tween(180)) { it }
            ) {
                BackHandler { showAudioOutputSheet = false }
                outputManagerRef.value?.let { manager ->
                    AudioOutputSheet(
                        manager = manager,
                        onDismiss = { showAudioOutputSheet = false }
                    )
                }
            }

            // Portada voladora del morph de minimizar (v1.12.0,
            // Mornye §9.4): va al final para quedar encima de todo.
            // El progreso viene del landingSpring, así que el
            // sobrepaso > 1 es el rebote al encajar en la pastilla.
            flyingCover?.let { flight ->
                val p = flyingProgress.value
                val left = flight.start.left + (flight.end.left - flight.start.left) * p
                val top = flight.start.top + (flight.end.top - flight.start.top) * p
                val w = flight.start.width + (flight.end.width - flight.start.width) * p
                val h = flight.start.height + (flight.end.height - flight.start.height) * p
                Box(
                    modifier = Modifier
                        .offset { IntOffset(left.roundToInt(), top.roundToInt()) }
                        .size(
                            width = with(density) { w.toDp() },
                            height = with(density) { h.toDp() }
                        )
                        .clip(RoundedCornerShape((12f + (8f - 12f) * p).dp))
                ) {
                    AsyncImage(
                        model = flight.thumbnailUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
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

/** Portada voladora del morph de minimizar (v1.12.0, Mornye §9.4):
 * rect de inicio (portada grande) y rect de destino (portada de la
 * pastilla), ambos en ventana. */
private data class FlyingCover(
    val thumbnailUrl: String,
    val start: Rect,
    val end: Rect
)
