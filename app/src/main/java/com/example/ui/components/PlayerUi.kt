package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalDragOrCancellation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.R
import com.example.audio.AudioRouteInfo
import com.example.audio.LocalAudioInfo
import com.example.audio.loadLocalAudioInfo
import com.example.data.ytdlp.YoutubeDlRepository.LyricLine
import com.example.data.ytdlp.splitArtistNames
import com.example.model.formatDuration
import com.example.player.PlayerState
import com.example.player.PlayerTrack
import com.example.player.RepeatMode
import com.example.ui.screens.ArtistNamesText
import com.example.ui.viewmodel.LyricsUiState
import com.example.ui.viewmodel.PlayerPanel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun MiniPlayerBar(
    state: PlayerState,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onClick: () -> Unit,
    onControlsInteracted: () -> Unit = {},
    // Estado compacto de la barra inferior (v1.12.0, Mornye §6):
    // padding 8, gap 8, sin botón de siguiente, portada 38dp. Es el
    // mismo widget mini en ambos estados de la barra.
    compact: Boolean = false,
    // Rects para el morph de minimizar (v1.12.0, Mornye §9.4): la
    // portada de la pastilla y la pastilla entera, en ventana.
    onCoverBounds: (Rect) -> Unit = {},
    onPillBounds: (Rect) -> Unit = {},
    // Nombres de artista clicables (v1.11.0, punto 6): el mapa lo
    // puebla el ViewModel (MainActivity pasa discoverState
    // .resolvedArtists + viewModel::resolveArtistNames +
    // viewModel::openArtistById); sin él, los nombres quedan como
    // texto plano, sin romper nada.
    resolvedArtists: Map<String, String> = emptyMap(),
    onResolveArtists: (List<String>) -> Unit = {},
    onArtistClick: (browseId: String, name: String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val current = state.current ?: return
    // Al cambiar la rola se piden los browseId de sus artistas.
    LaunchedEffect(current) {
        onResolveArtists(listOf(current.channel))
    }
    val density = LocalDensity.current
    val swipeThresholdPx = with(density) { 72.dp.toPx() }
    var totalDrag by remember { mutableFloatStateOf(0f) }
    var swipeDecided by remember { mutableStateOf(false) }
    // Mini reproductor estilo BitChord (MiniPlayer.kt): píldora de vidrio
    // de 56dp, portada 40dp (71x40 si es vídeo), título titleMedium y
    // artista bodyMedium, play de 32dp en hueco de 40dp y botón de
    // siguiente de 25dp. Deslizar a la izquierda = siguiente, a la
    // derecha = anterior (umbral 72dp, se decide una sola vez por
    // gesto); sin barra de progreso abajo.
    // (v1.11.0, punto 9): el clic exterior SIN ripple — el
    // clickable por defecto dibuja el ripple encima del vidrio y
    // mientras el dedo está apoyado la pastilla se ve plana y sin
    // reflejo; al soltar, el vidrio "vuelve". Es la convención de
    // este archivo (todos los clicables sobre vidrio llevan
    // indication = null); la pastilla era la única que no lo tenía.
    // El vidrio también se reconstruye (RenderEffect) cada vez que
    // la pastilla se recompone — eso vive en Glass.kt, no aquí
    // (ver el reporte) — pero el ripple era la pérdida visible
    // durante el arrastre.
    Box(
        modifier = modifier
            .fillMaxWidth()
            .onGloballyPositioned { onPillBounds(it.boundsInWindow()) }
            .liquidGlass(shape = RoundedCornerShape(percent = 50))
            .pointerInput(onNext, onPrevious) {
                detectHorizontalDragGestures(
                    onDragEnd = { totalDrag = 0f; swipeDecided = false },
                    onDragCancel = { totalDrag = 0f; swipeDecided = false },
                    onHorizontalDrag = { _, dragAmount ->
                        totalDrag += dragAmount
                        if (!swipeDecided && abs(totalDrag) >= swipeThresholdPx) {
                            swipeDecided = true
                            if (totalDrag < 0f) onNext() else onPrevious()
                        }
                    }
                )
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (compact) 8.dp else 12.dp,
                    vertical = if (compact) 4.dp else 8.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp)
        ) {
            AsyncImage(
                model = current.thumbnailUrl,
                contentDescription = current.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .then(
                        if (current.isVideo) Modifier.size(width = 71.dp, height = 40.dp)
                        else Modifier.size(if (compact) 38.dp else 40.dp)
                    )
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .onGloballyPositioned { onCoverBounds(it.boundsInWindow()) }
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = current.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                // (v1.11.0, punto 6): cada artista su propio enlace;
                // el no resuelto queda como texto plano. Sin marquee:
                // (v1.12.0) UNA sola línea con "..." — la pastilla
                // NO crece por muchos artistas (altura fija).
                ArtistNamesText(
                    channel = current.channel,
                    resolvedArtists = resolvedArtists,
                    onArtistClick = onArtistClick,
                    singleLine = true
                )
            }
            if (state.isBuffering || state.isLoadingStream) {
                Box(
                    modifier = Modifier.size(40.dp),
                    contentAlignment = Alignment.Center
                ) {
                    androidx.compose.material3.CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp
                    )
                }
            } else {
                val playSource = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .mornyePress(playSource)
                        .clickable(
                            interactionSource = playSource,
                            indication = null,
                            onClick = onTogglePlay
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.label_play),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
            // En compacto no hay botón de siguiente (Mornye §6).
            if (!compact) {
                val nextSource = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .mornyePress(nextSource)
                        .clickable(
                            interactionSource = nextSource,
                            indication = null,
                            onClick = { onControlsInteracted(); onNext() }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .size(25.dp)
                            .graphicsLayer { scaleY = 0.85f }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullPlayerScreen(
    state: PlayerState,
    positionMs: StateFlow<Long>,
    // Posición a ritmo de frame SOLO para la letra (v1.10.3, punto 2):
    // el barrido y la línea activa la leen sin recomponer la lista.
    lyricsPositionMs: StateFlow<Long>,
    player: ExoPlayer,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onClose: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleShuffle: () -> Unit,
    onSpeedChange: (Float) -> Unit,
    onPlayTrack: (Int) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onToggleLike: () -> Unit,
    onDownloadCurrent: () -> Unit = {},
    canDownload: Boolean = false,
    lyricsState: LyricsUiState = LyricsUiState.Idle,
    // (v1.12.0) Página del reproductor en el ViewModel (PlayerPanel):
    // sobrevive a la rotación; A continuación es una HOJA, no la
    // página 2 de Mornye (así lo muestra el video del usuario).
    panel: PlayerPanel = PlayerPanel.COVER,
    onPanelChange: (PlayerPanel) -> Unit = {},
    // (v1.12.0) Salida de audio (Mornye §10): ruta actual + botón.
    outputRoute: AudioRouteInfo = AudioRouteInfo.default(),
    onAudioOutputClick: () -> Unit = {},
    // (v1.12.0) Acciones del menú ⋯ ampliado (Mornye §9.6).
    onShareTrack: () -> Unit = {},
    onShareLyrics: () -> Unit = {},
    onOpenExternal: () -> Unit = {},
    // (v1.12.0, Mornye §9.5): glow de la letra solo en vidrio FULL.
    lyricsGlowEnabled: Boolean = true,
    // (v1.12.0) Minimizar con morph: el offset de arrastre al soltar
    // (0 si se minimiza sin arrastrar, p. ej. al picar un artista).
    // onClose sigue siendo "minimizar sin offset" para esos casos.
    onMinimize: (Float) -> Unit = {},
    // (v1.12.0) Rect de la portada grande en ventana, para el morph.
    onCoverBounds: (Rect) -> Unit = {},
    // Nombres de artista clicables (v1.11.0, punto 6): mismo cableado
    // que en MiniPlayerBar (MainActivity pasa discoverState
    // .resolvedArtists + viewModel::resolveArtistNames +
    // viewModel::openArtistById).
    resolvedArtists: Map<String, String> = emptyMap(),
    onResolveArtists: (List<String>) -> Unit = {},
    onArtistClick: (browseId: String, name: String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val current = state.current ?: return
    // Al cambiar la rola se piden los browseId de sus artistas, y
    // también los de la cola (para que los nombres de "A
    // continuación" sean enlaces). resolveArtistNames solo busca los
    // que faltan, así que repetir la llamada no cuesta nada.
    LaunchedEffect(current) {
        onResolveArtists(listOf(current.channel))
    }
    LaunchedEffect(state.queue) {
        if (state.queue.isNotEmpty()) {
            onResolveArtists(state.queue.map { it.channel })
        }
    }
    // El clic en un artista abre su pantalla, que vive DEBAJO del
    // reproductor expandido (MainActivity la compone antes): al
    // picarle se baja el reproductor para que se vea la pantalla
    // del artista. En la pastilla no hace falta (la pastilla queda
    // encima de todo por el punto 10).
    val onArtistClickInPlayer: (String, String) -> Unit = { browseId, name ->
        onArtistClick(browseId, name)
        onClose()
    }
    var isScrubbing by remember(current) { mutableStateOf(false) }
    // Letra y cola (v1.10, como BitChord/Apple Music): la letra es un
    // panel a pantalla completa; "A continuación" es una HOJA que sube
    // (v1.12.0, video del usuario). La página vive en el ViewModel
    // (PlayerPanel) y sobrevive al cambio de rola y a la rotación:
    // al voltear en la letra se mantiene en la letra, y en horizontal
    // no se regresa a la portada. Atrás cierra el panel antes que el
    // reproductor.
    val showLyrics = panel == PlayerPanel.LYRICS
    val showUpNext = panel == PlayerPanel.UP_NEXT
    var showTrackMenu by remember { mutableStateOf(false) }
    var showAudioInfo by remember { mutableStateOf(false) }
    // Audio info local (v1.12.0, Mornye): solo si la rola es un
    // archivo local (videoId vacío). Se carga en IO al cambiar la
    // rola; en streaming queda null y no se muestra la pastilla.
    val context = LocalContext.current
    var localAudioInfo by remember(current) { mutableStateOf<LocalAudioInfo?>(null) }
    LaunchedEffect(current) {
        localAudioInfo = if (current.videoId.isEmpty() && current.uri.isNotBlank()) {
            withContext(Dispatchers.IO) { loadLocalAudioInfo(context, current.uri) }
        } else {
            null
        }
    }
    // Posición del botón ⋯ en ventana (v1.10.2, punto 9): el menú de
    // vidrio se dibuja en la misma ventana, anclado a este punto.
    var menuAnchor by remember { mutableStateOf(Offset.Zero) }
    // Controles que se ocultan (v1.10.2, punto 6): en letra y en
    // "A continuación", a los 7 s sin tocar nada el medio
    // reproductor se esconde con animación; al tocar vuelve y el
    // temporizador arranca de nuevo. No se oculta mientras se
    // arrastra el scrubber (isScrubbing).
    var controlsVisible by remember(showLyrics, showUpNext) { mutableStateOf(true) }
    LaunchedEffect(showLyrics, showUpNext, controlsVisible, isScrubbing) {
        if ((showLyrics || showUpNext) && controlsVisible && !isScrubbing) {
            delay(7000L)
            controlsVisible = false
        }
    }
    BackHandler(enabled = showLyrics || showUpNext) {
        onPanelChange(PlayerPanel.COVER)
    }

    // Adelantando (v1.10): mientras se busca la posición el icono se
    // queda en pausa (sonando) y solo se ve el cargando; no cambia a
    // play y de vuelta como antes.
    val playingShown = state.isPlaying || state.isSeeking

    // La portada se encoge al pausar (0.73, Mornye §9.2) y al
    // arrastrar el scrubber (0.94): muelle suave, sin rebote duro.
    val artScale by animateFloatAsState(
        targetValue = when {
            !playingShown -> 0.73f
            isScrubbing -> 0.94f
            else -> 1f
        },
        animationSpec = spring(
            dampingRatio = 0.6f,
            stiffness = 250f
        ),
        label = "artScale"
    )

    // Fondo mesh con la paleta de la portada (v1.8): imagen estática
    // por rola, sin esmerilado en vivo — el ticker ya no lo toca. La
    // costura es el borde inferior de la portada, medida en ventana.
    val mesh = rememberArtworkMesh(current.thumbnailUrl)
    var meshTopY by remember { mutableFloatStateOf(0f) }
    var artBottomY by remember { mutableFloatStateOf(0f) }
    val seamY = (artBottomY - meshTopY).coerceAtLeast(0f)

    // Cerrar deslizando para abajo (como Apple Music / YouTube Music):
    // el arrastre hacia abajo estando arriba del todo baja el reproductor
    // con el dedo; al soltar, si pasó el umbral (o va con velocidad) se
    // cierra, y si no, vuelve a su lugar con animación. El botón de
    // cerrar sigue existiendo.
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissOffsetY = remember { Animatable(0f) }
    val dismissThresholdPx = with(density) { 200.dp.toPx() }
    val scrollState = rememberScrollState()
    // Apaisado (v1.11.0, punto 4): los controles van en su propia
    // columna con scroll; su estado es aparte del vertical.
    val landscapeScrollState = rememberScrollState()
    val nestedScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // Hacia abajo (available.y > 0) estando arriba del todo
                // (o ya deslizando): el gesto baja el reproductor en vez
                // de desplazar el contenido. Hacia arriba con offset, lo recoge.
                // En apaisado manda el scroll de la columna de controles.
                if (available.y > 0f && (dismissOffsetY.value > 0f ||
                        (scrollState.value == 0 && landscapeScrollState.value == 0))
                ) {
                    scope.launch {
                        dismissOffsetY.snapTo(
                            (dismissOffsetY.value + available.y).coerceAtLeast(0f)
                        )
                    }
                    return available
                }
                if (available.y < 0f && dismissOffsetY.value > 0f) {
                    val consumed = minOf(-available.y, dismissOffsetY.value)
                    scope.launch { dismissOffsetY.snapTo(dismissOffsetY.value - consumed) }
                    return Offset(0f, -consumed)
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (dismissOffsetY.value > 0f) {
                    if (dismissOffsetY.value > dismissThresholdPx || available.y > 1000f) {
                        // (v1.12.0) Minimizar con morph: la portada
                        // viaja desde donde quedó el arrastre.
                        onMinimize(dismissOffsetY.value)
                    } else {
                        dismissOffsetY.animateTo(0f)
                    }
                }
                return super.onPostFling(consumed, available)
            }
        }
    }

    // Swipe-down para BAJAR EL REPRODUCTOR desde la letra o "A
    // continuación" (v1.11.0, punto 3): el mismo gesto que en la
    // carátula, con el mismo resultado — minimiza el reproductor
    // (onClose), no solo el panel. Antes (v1.10.4) este gesto
    // cerraba el panel, pero en la práctica no se llegaba a usar:
    // el auto-scroll deja la lista a mitad y el arrastre hacia
    // abajo lo consume la lista, así que el panel nunca se movía.
    // Por eso el dismiss tiene DOS entradas: (a) esta conexión de
    // nested scroll, que roba el arrastre que la lista no consume
    // (está arriba del todo, onPostScroll) o el que continúa un
    // deslizamiento ya empezado (onPreScroll); (b) el arrastre
    // directo sobre el tirador + encabezado (panelHeaderDismissDrag
    // en la columna del panel), que no depende de la lista. Volver
    // a la portada sin minimizar sigue siendo Atrás, picar el
    // encabezado o los botones de letra/cola.
    val panelDismissOffsetY = remember { Animatable(0f) }
    val panelNestedScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y > 0f && panelDismissOffsetY.value > 0f) {
                    scope.launch {
                        panelDismissOffsetY.snapTo(
                            (panelDismissOffsetY.value + available.y).coerceAtLeast(0f)
                        )
                    }
                    return available
                }
                if (available.y < 0f && panelDismissOffsetY.value > 0f) {
                    val consumed = minOf(-available.y, panelDismissOffsetY.value)
                    scope.launch { panelDismissOffsetY.snapTo(panelDismissOffsetY.value - consumed) }
                    return Offset(0f, -consumed)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (available.y > 0f) {
                    scope.launch {
                        panelDismissOffsetY.snapTo(
                            (panelDismissOffsetY.value + available.y).coerceAtLeast(0f)
                        )
                    }
                    return available
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (panelDismissOffsetY.value > 0f) {
                    if (panelDismissOffsetY.value > dismissThresholdPx || available.y > 1000f) {
                        // (v1.11.0, punto 3): el gesto baja el
                        // REPRODUCTOR, no el panel. (v1.12.0) con
                        // morph: la portada viaja desde el offset.
                        onMinimize(panelDismissOffsetY.value)
                    } else {
                        panelDismissOffsetY.animateTo(0f)
                    }
                }
                return super.onPostFling(consumed, available)
            }
        }
    }
    // Al cerrarse el panel el offset vuelve a 0 (por si el cierre fue
    // por Atrás o por el encabezado, no por el swipe). Con 300 ms de
    // espera: la salida animada del panel (v1.11.0, punto 5) dura
    // 250 ms y el offset forma parte de ella; resetearlo al instante
    // pegaría un salto a mitad de la animación.
    LaunchedEffect(showLyrics, showUpNext) {
        if (!showLyrics && !showUpNext) {
            delay(300L)
            panelDismissOffsetY.snapTo(0f)
        }
    }

    // Hoja "A continuación" (v1.12.0, MornyePageSheet): su propio
    // offset de arrastre. Al soltar con umbral o velocidad, el gesto
    // MINIMIZA el reproductor (onMinimize), no solo la hoja: es el
    // mismo swipe-down que desde la portada y la letra. Tocar el
    // scrim, el botón de cola o Atrás solo cierra la hoja.
    val sheetDismissOffsetY = remember { Animatable(0f) }
    val sheetNestedScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y > 0f && sheetDismissOffsetY.value > 0f) {
                    scope.launch {
                        sheetDismissOffsetY.snapTo(
                            (sheetDismissOffsetY.value + available.y).coerceAtLeast(0f)
                        )
                    }
                    return available
                }
                if (available.y < 0f && sheetDismissOffsetY.value > 0f) {
                    val consumed = minOf(-available.y, sheetDismissOffsetY.value)
                    scope.launch { sheetDismissOffsetY.snapTo(sheetDismissOffsetY.value - consumed) }
                    return Offset(0f, -consumed)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (available.y > 0f) {
                    scope.launch {
                        sheetDismissOffsetY.snapTo(
                            (sheetDismissOffsetY.value + available.y).coerceAtLeast(0f)
                        )
                    }
                    return available
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (sheetDismissOffsetY.value > 0f) {
                    if (sheetDismissOffsetY.value > dismissThresholdPx || available.y > 1000f) {
                        onMinimize(sheetDismissOffsetY.value)
                    } else {
                        sheetDismissOffsetY.animateTo(0f)
                    }
                }
                return super.onPostFling(consumed, available)
            }
        }
    }
    LaunchedEffect(showUpNext) {
        if (!showUpNext) {
            delay(300L)
            sheetDismissOffsetY.snapTo(0f)
        }
    }

    // Reproductor completo como BitChord (v1.8): fondo mesh con la
    // paleta de la portada a sangre completa y texto blanco encima, en
    // vez del esmerilado sobre el inicio. El mesh es estático por rola.
    //
    // Backdrop propio de la pantalla (v1.11.0, punto 8b): el menú ⋯
    // muestrea ESTE contenido (mesh + portada + controles) y no la
    // página de atrás. Regla de Glass.kt: lo que el menú debe
    // reflejar va en el Box con localBackdrop; el scrim y el menú
    // van como hermanos DESPUÉS de ese Box y DENTRO del provider —
    // nunca dentro de la grabación (se muestrearían a sí mismos)
    // ni fuera del provider (caerían al backdrop de app). La hoja
    // de descarga NO sigue esta regla a propósito: refleja la página
    // de atrás y sigue en el backdrop de app.
    //
    // Modo horizontal (v1.11.0, punto 4): BoxWithConstraints mide
    // la pantalla; apaisado = ancho mayor que alto. La portada y la
    // letra pasan a dos columnas (ver las ramas de abajo).
    val screenBackdrop = rememberLocalBackdrop()
    CompositionLocalProvider(LocalMenuBackdrop provides screenBackdrop) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            // (v1.10.4, punto 1 del agregado): el reproductor consume
            // los toques en toda su área — sin esto, un toque en un
            // espacio vacío (fuera de los botones y del área clicable
            // del panel) atravesaba hasta la pantalla de abajo y picaba
            // otra cosa del menú. Sin indicación y sin acción: solo
            // traga el toque; lo que ya tiene su propio clic (botones,
            // líneas, controles) lo consume antes.
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .graphicsLayer {
                translationY = dismissOffsetY.value
                alpha = (1f - (dismissOffsetY.value / 1200f)).coerceIn(0.6f, 1f)
            }
            .onGloballyPositioned { meshTopY = it.positionInWindow().y }
    ) {
        val isLandscape = maxWidth > maxHeight
        // (v1.12.0) Solo la LETRA intercambia la portada: "A
        // continuación" es una hoja encima de la portada, no un panel.
        val panelOpen = showLyrics
        Box(
            modifier = Modifier
                .fillMaxSize()
                .localBackdrop(screenBackdrop)
        ) {
        ArtworkMeshBackdrop(
            mesh = mesh,
            seamY = seamY,
            modifier = Modifier.fillMaxSize()
        )
            // Panel de letra o de cola (v1.10.1, como BitChord): la
            // portada colapsa a una miniatura de 54dp arriba y el panel
            // ocupa el espacio; el medio reproductor sigue visible
            // abajo. Sin scroll exterior: la lista se desplaza sola.
            // Atrás cierra el panel (BackHandler de arriba); picarle al
            // encabezado también vuelve a la portada.
            // Entrada animada (v1.10.2, punto 11): slide + fade 420ms
            // como el colapso de BitChord, en vez de aparecer de golpe.
            // (v1.10.3, agregado): entrada VIVA — el slide ahora es un
            // muelle con rebote suave (dampingRatio 0.75, stiffness
            // 400) y se suma una escala 0.96 -> 1 desde arriba; los
            // grupos internos entran escalonados (StaggeredEntrance).
            // (v1.11.0, punto 5): el panel ya no se intercambia con
            // la portada con un `if` (corte seco al cerrar) — es un
            // AnimatedVisibility siempre compuesto, con SALIDA
            // animada: baja deslizando + fade 250 ms, espejo de la
            // entrada. La portada tiene su propio AnimatedVisibility
            // con su salida (rama de abajo); se declara después, así
            // que en la transición dibuja ENCIMA del panel que entra
            // (fundido cruzado: la portada se desvanece mientras el
            // panel sube debajo de ella).
            AnimatedVisibility(
                visible = panelOpen,
                enter = slideInVertically(
                    animationSpec = spring(dampingRatio = 0.75f, stiffness = 400f)
                ) { it / 4 } + fadeIn(animationSpec = tween(300)) +
                    scaleIn(
                        animationSpec = spring(dampingRatio = 0.75f, stiffness = 400f),
                        initialScale = 0.96f,
                        transformOrigin = TransformOrigin(0.5f, 0f)
                    ),
                exit = slideOutVertically(
                    animationSpec = tween(250, easing = FastOutSlowInEasing)
                ) { it } + fadeOut(animationSpec = tween(250)),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
        if (isLandscape) {
            // (v1.11.0, punto 4b/4c): apaisado — a la izquierda la
            // portada con su nombre y artista, a la derecha la letra
            // o la cola. El medio reproductor sigue abajo, igual que
            // en vertical. El tirador baja el reproductor (punto 3).
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { controlsVisible = true }
                    )
                    .nestedScroll(panelNestedScrollConnection)
                    .graphicsLayer {
                        translationY = panelDismissOffsetY.value
                        alpha = (1f - (panelDismissOffsetY.value / 1200f)).coerceIn(0f, 1f)
                    }
                    .statusBarsPadding()
                    .padding(horizontal = 30.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .dismissDrag(
                            dismissOffsetY = panelDismissOffsetY,
                            thresholdPx = dismissThresholdPx,
                            scope = scope,
                            onDismiss = { onMinimize(panelDismissOffsetY.value) }
                        )
                ) {
                    DragHandle()
                }
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(0.42f),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        BoxWithConstraints(
                            modifier = Modifier.weight(1f).fillMaxWidth()
                        ) {
                            val artSize = minOf(maxWidth, maxHeight)
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                ArtworkArea(
                                    current = current,
                                    player = player,
                                    artScale = artScale,
                                    onArtBottomY = { artBottomY = it },
                onCoverBounds = onCoverBounds,
                                    modifier = Modifier.size(artSize)
                                )
                            }
                        }
                        TitleArtistBlock(
                            current = current,
                            resolvedArtists = resolvedArtists,
                            onArtistClick = onArtistClickInPlayer
                        )
                    }
                    // (v1.12.0) Solo letra: "A continuación" ya no es
                    // página 2, es una hoja (ver el overlay al final).
                    LyricsFullPanel(
                        lyricsState = lyricsState,
                        lyricsPositionMs = lyricsPositionMs,
                        onSeek = {
                            controlsVisible = true
                            onSeek(it)
                        },
                        onClose = { onPanelChange(PlayerPanel.COVER) },
                        onShareLyrics = onShareLyrics,
                        glowEnabled = lyricsGlowEnabled,
                        modifier = Modifier.weight(0.58f).fillMaxSize()
                    )
                }
                AnimatedVisibility(
                    visible = controlsVisible,
                    enter = slideInVertically(
                        animationSpec = tween(420, easing = FastOutSlowInEasing)
                    ) { it } + fadeIn(animationSpec = tween(420)),
                    exit = slideOutVertically(
                        animationSpec = tween(420, easing = FastOutSlowInEasing)
                    ) { it } + fadeOut(animationSpec = tween(420))
                ) {
                PlayerBottomCluster(
                    state = state,
                    positionMs = positionMs,
                    playingShown = playingShown,
                    lyricsState = lyricsState,
                    onScrubbingChange = { isScrubbing = it },
                    onTogglePlay = onTogglePlay,
                    onNext = onNext,
                    onPrevious = onPrevious,
                    onSeek = {
                        controlsVisible = true
                        onSeek(it)
                    },
                    onCycleRepeat = onCycleRepeat,
                    onToggleShuffle = onToggleShuffle,
                    onVolumeChange = onVolumeChange,
                    showLyrics = showLyrics,
                    onToggleLyrics = {
                        onPanelChange(
                            if (showLyrics) PlayerPanel.COVER else PlayerPanel.LYRICS
                        )
                    },
                    showUpNext = showUpNext,
                    onToggleUpNext = {
                        onPanelChange(
                            if (showUpNext) PlayerPanel.COVER else PlayerPanel.UP_NEXT
                        )
                    },
                    localAudioInfo = localAudioInfo,
                    onFormatPillClick = { showAudioInfo = true },
                    outputRoute = outputRoute,
                    onAudioOutputClick = onAudioOutputClick,
                    onControlsInteracted = { controlsVisible = true }
                )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 560.dp)
                    // (v1.10.4, punto 1 del agregado): el clic que
                    // vuelve a mostrar los controles va ANTES del
                    // padding — antes iba después y los 30dp laterales
                    // y 12dp verticales de orilla quedaban sin cubrir,
                    // así que el toque atravesaba hasta la pantalla de
                    // abajo. Ahora el panel entero traga el toque.
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { controlsVisible = true }
                    )
                    // (v1.10.4, punto 2 del agregado): el swipe-down
                    // del panel vive aquí; el desplazamiento sigue al
                    // dedo con graphicsLayer y se desvanece al bajar.
                    .nestedScroll(panelNestedScrollConnection)
                    .graphicsLayer {
                        translationY = panelDismissOffsetY.value
                        alpha = (1f - (panelDismissOffsetY.value / 1200f)).coerceIn(0f, 1f)
                    }
                    .statusBarsPadding()
                    .padding(horizontal = 30.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // (v1.11.0, punto 3): la zona fija del panel (tirador
                // + encabezado) baja el REPRODUCTOR con el dedo, sin
                // depender de la lista: el auto-scroll deja la lista a
                // mitad y ahí el arrastre lo consume ella, así que
                // solo esta zona garantiza el gesto siempre. El toque
                // (sin arrastre) sigue siendo clic: el encabezado
                // vuelve a la portada y el tirador no hace nada.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .dismissDrag(
                            dismissOffsetY = panelDismissOffsetY,
                            thresholdPx = dismissThresholdPx,
                            scope = scope,
                            onDismiss = { onMinimize(panelDismissOffsetY.value) }
                        )
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        StaggeredEntrance(delayMs = 0, modifier = Modifier.fillMaxWidth()) {
                            DragHandle()
                        }
                        StaggeredEntrance(delayMs = 50, modifier = Modifier.fillMaxWidth()) {
                            CollapsedPlayerHeader(
                                state = state,
                                resolvedArtists = resolvedArtists,
                                onArtistClick = onArtistClickInPlayer,
                                onClosePanel = { onPanelChange(PlayerPanel.COVER) },
                                onCoverBounds = onCoverBounds
                            )
                        }
                    }
                }
                // Cambio letra <-> cola también con entrada viva.
                StaggeredEntrance(
                    delayMs = 100,
                    modifier = Modifier.weight(1f),
                    initialScale = 0.97f,
                    offsetY = 20.dp
                ) {
                // (v1.12.0) Solo letra: "A continuación" ya no es
                // página 2, es una hoja (ver el overlay al final).
                LyricsFullPanel(
                    lyricsState = lyricsState,
                    lyricsPositionMs = lyricsPositionMs,
                    onSeek = {
                        controlsVisible = true
                        onSeek(it)
                    },
                    onClose = { onPanelChange(PlayerPanel.COVER) },
                    onShareLyrics = onShareLyrics,
                    glowEnabled = lyricsGlowEnabled,
                    modifier = Modifier.fillMaxSize()
                )
                }
                // Controles que se ocultan a los 7 s (punto 6): al
                // esconderse, el panel de letra/cola crece y ocupa su
                // lugar; al volver, baja con slide + fade 420ms.
                // (v1.10.3, agregado): NO se toca — ni su temporizador
                // de 7 s ni su entrada; solo la entrada del panel es
                // viva, no la reaparición de los controles.
                AnimatedVisibility(
                    visible = controlsVisible,
                    enter = slideInVertically(
                        animationSpec = tween(420, easing = FastOutSlowInEasing)
                    ) { it } + fadeIn(animationSpec = tween(420)),
                    exit = slideOutVertically(
                        animationSpec = tween(420, easing = FastOutSlowInEasing)
                    ) { it } + fadeOut(animationSpec = tween(420))
                ) {
                PlayerBottomCluster(
                    state = state,
                    positionMs = positionMs,
                    playingShown = playingShown,
                    lyricsState = lyricsState,
                    onScrubbingChange = { isScrubbing = it },
                    onTogglePlay = onTogglePlay,
                    onNext = onNext,
                    onPrevious = onPrevious,
                    onSeek = {
                        controlsVisible = true
                        onSeek(it)
                    },
                    onCycleRepeat = onCycleRepeat,
                    onToggleShuffle = onToggleShuffle,
                    onVolumeChange = onVolumeChange,
                    showLyrics = showLyrics,
                    onToggleLyrics = {
                        onPanelChange(
                            if (showLyrics) PlayerPanel.COVER else PlayerPanel.LYRICS
                        )
                    },
                    showUpNext = showUpNext,
                    onToggleUpNext = {
                        onPanelChange(
                            if (showUpNext) PlayerPanel.COVER else PlayerPanel.UP_NEXT
                        )
                    },
                    localAudioInfo = localAudioInfo,
                    onFormatPillClick = { showAudioInfo = true },
                    outputRoute = outputRoute,
                    onAudioOutputClick = onAudioOutputClick,
                    onControlsInteracted = { controlsVisible = true }
                )
                }
            }
            }
            }
        // Entrada animada (v1.10.2, punto 11): al volver de la letra
        // o la cola a la portada, también con slide + fade 420ms.
        // (v1.10.3, agregado): mismo muelle con rebote suave que la
        // entrada del panel (dampingRatio 0.75, stiffness 400) +
        // escala 0.96 desde arriba, para que el ir y venir se sienta
        // igual de vivo.
        // (v1.11.0, punto 5): salida animada — la portada sube un
        // cuarto de alto + fade 250 ms cuando se abre el panel
        // (espejo de su entrada, que baja desde it / 4).
        AnimatedVisibility(
            visible = !panelOpen,
            enter = slideInVertically(
                animationSpec = spring(dampingRatio = 0.75f, stiffness = 400f)
            ) { it / 4 } + fadeIn(animationSpec = tween(300)) +
                scaleIn(
                    animationSpec = spring(dampingRatio = 0.75f, stiffness = 400f),
                    initialScale = 0.96f,
                    transformOrigin = TransformOrigin(0.5f, 0f)
                ),
            exit = slideOutVertically(
                animationSpec = tween(250, easing = FastOutSlowInEasing)
            ) { -it / 4 } + fadeOut(animationSpec = tween(250)),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
        if (isLandscape) {
            // (v1.11.0, punto 4a): apaisado — a la izquierda la
            // portada con su nombre y artista, a la derecha los
            // controles. Los controles van en su propia columna con
            // scroll (en apaisado no caben en el alto) y con el mismo
            // nested scroll de dismiss que la portada vertical. El
            // tirador baja el reproductor con arrastre directo: en
            // apaisado no está dentro de ninguna lista.
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(horizontal = 30.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .dismissDrag(
                            dismissOffsetY = dismissOffsetY,
                            thresholdPx = dismissThresholdPx,
                            scope = scope,
                            onDismiss = { onMinimize(dismissOffsetY.value) }
                        )
                ) {
                    DragHandle()
                }
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(0.45f),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        BoxWithConstraints(
                            modifier = Modifier.weight(1f).fillMaxWidth()
                        ) {
                            val artSize = minOf(maxWidth, maxHeight)
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                ArtworkArea(
                                    current = current,
                                    player = player,
                                    artScale = artScale,
                                    onArtBottomY = { artBottomY = it },
                onCoverBounds = onCoverBounds,
                                    modifier = Modifier.size(artSize)
                                )
                            }
                        }
                        CreditsRow(
                            state = state,
                            resolvedArtists = resolvedArtists,
                            onArtistClick = onArtistClickInPlayer,
                            onToggleLike = onToggleLike,
                            onShowTrackMenu = { showTrackMenu = true },
                            onMenuAnchor = { menuAnchor = it }
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(0.55f)
                            .nestedScroll(nestedScrollConnection)
                            .verticalScroll(landscapeScrollState),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        PlayerBottomCluster(
                            state = state,
                            positionMs = positionMs,
                            playingShown = playingShown,
                            lyricsState = lyricsState,
                            onScrubbingChange = { isScrubbing = it },
                            onTogglePlay = onTogglePlay,
                            onNext = onNext,
                            onPrevious = onPrevious,
                            onSeek = onSeek,
                            onCycleRepeat = onCycleRepeat,
                            onToggleShuffle = onToggleShuffle,
                            onVolumeChange = onVolumeChange,
                            showLyrics = showLyrics,
                            onToggleLyrics = {
                                onPanelChange(
                                    if (showLyrics) PlayerPanel.COVER else PlayerPanel.LYRICS
                                )
                            },
                            showUpNext = showUpNext,
                            onToggleUpNext = {
                                onPanelChange(
                                    if (showUpNext) PlayerPanel.COVER else PlayerPanel.UP_NEXT
                                )
                            },
                            localAudioInfo = localAudioInfo,
                            onFormatPillClick = { showAudioInfo = true },
                            outputRoute = outputRoute,
                            onAudioOutputClick = onAudioOutputClick
                        )
                    }
                }
            }
        } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 560.dp)
                .nestedScroll(nestedScrollConnection)
                .verticalScroll(scrollState)
                .statusBarsPadding()
                .padding(horizontal = 30.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Tirador de arrastre (la barrita de arriba, como BitChord:
            // 38x5dp, blanco 0.70). Sin botón X: se cierra deslizando
            // para abajo o con Atrás.
            DragHandle()

            // La letra ya no va aquí (v1.10.1): es un panel a pantalla
            // completa (rama de arriba), no un recuadro en la portada.
            ArtworkArea(
                current = current,
                player = player,
                artScale = artScale,
                onArtBottomY = { artBottomY = it },
                onCoverBounds = onCoverBounds,
                modifier = Modifier.fillMaxWidth()
            )

            // Créditos (v1.10.1): título + artista a la izquierda y
            // la ESTRELLA de like y el ⋯ a la derecha. El artista va
            // con ArtistNamesText (v1.11.0, punto 6): cada nombre su
            // propio enlace.
            CreditsRow(
                state = state,
                resolvedArtists = resolvedArtists,
                onArtistClick = onArtistClickInPlayer,
                onToggleLike = onToggleLike,
                onShowTrackMenu = { showTrackMenu = true },
                onMenuAnchor = { menuAnchor = it }
            )

            PlayerBottomCluster(
                state = state,
                positionMs = positionMs,
                playingShown = playingShown,
                lyricsState = lyricsState,
                onScrubbingChange = { isScrubbing = it },
                onTogglePlay = onTogglePlay,
                onNext = onNext,
                onPrevious = onPrevious,
                onSeek = onSeek,
                onCycleRepeat = onCycleRepeat,
                onToggleShuffle = onToggleShuffle,
                onVolumeChange = onVolumeChange,
                showLyrics = showLyrics,
                onToggleLyrics = {
                    onPanelChange(
                        if (showLyrics) PlayerPanel.COVER else PlayerPanel.LYRICS
                    )
                },
                showUpNext = showUpNext,
                onToggleUpNext = {
                    onPanelChange(
                        if (showUpNext) PlayerPanel.COVER else PlayerPanel.UP_NEXT
                    )
                },
                localAudioInfo = localAudioInfo,
                onFormatPillClick = { showAudioInfo = true },
                outputRoute = outputRoute,
                onAudioOutputClick = onAudioOutputClick
            )
        }
        }
        }
        } // Fin del Box con localBackdrop: solo el contenido grabado.
        // El scrim y el menú ⋯ van AQUÍ, hermanos del contenido
        // grabado y dentro del provider (v1.11.0, punto 8b).

        // Menú ⋯ con frost de menú (v1.10.3, punto 6, como el
        // IosMenuPopover de BitChord): panel de 256dp anclado a la
        // esquina del botón, esquinas de 30dp, filas de 44dp, icono
        // de 21dp. (v1.12.0, Mornye §9.6): orden de Mornye con SOLO
        // acciones reales — Favorito, Compartir, Ir al artista (si
        // está resuelto), Audio info (solo local), Share lyrics (si
        // hay letra), Descargar (si se puede), Velocidad, Abrir en
        // reproductor externo. Fuera: Añadir a lista, Ir al álbum,
        // Ecualizador, Temporizador, Volumen, Enviar al escritorio
        // (no existen en la app). Apertura glassMorphSpring
        // (480 ms, 0.22), cierre 240 ms; scrim negro 0.12 (Mornye).
        // Altura dinámica por filas visibles. Las filas entran
        // escalonadas (35 ms/fila, máx. 6, Mornye §9.6).
        val menuRows = buildList {
            add(
                Triple(
                    if (state.isLiked) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    if (state.isLiked) "Quitar de favoritos" else "Favorito"
                ) {
                    showTrackMenu = false
                    onToggleLike()
                }
            )
            add(Triple(Icons.Rounded.Share, "Compartir") {
                showTrackMenu = false
                onShareTrack()
            })
            resolvedArtists[current.channel]?.let { browseId ->
                add(Triple(Icons.Rounded.Person, "Ir al artista") {
                    showTrackMenu = false
                    onArtistClickInPlayer(browseId, current.channel)
                })
            }
            if (localAudioInfo != null) {
                add(Triple(Icons.Rounded.Info, "Audio info") {
                    showTrackMenu = false
                    showAudioInfo = true
                })
            }
            if (lyricsState is LyricsUiState.Ready) {
                add(Triple(Icons.Rounded.FormatQuote, "Share lyrics") {
                    showTrackMenu = false
                    onShareLyrics()
                })
            }
            if (canDownload) {
                add(Triple(Icons.Rounded.Download, "Descargar") {
                    showTrackMenu = false
                    onDownloadCurrent()
                })
            }
            add(
                Triple(
                    Icons.Rounded.Speed,
                    "Velocidad: ${speedLabel(state.playbackSpeed)}"
                ) {
                    showTrackMenu = false
                    onSpeedChange(nextSpeed(state.playbackSpeed))
                }
            )
            add(Triple(Icons.Rounded.OpenInNew, "Abrir en reproductor externo") {
                showTrackMenu = false
                onOpenExternal()
            })
        }
        val trackMenuVisible = showTrackMenu && panel == PlayerPanel.COVER
        AnimatedVisibility(
            visible = trackMenuVisible,
            enter = fadeIn(animationSpec = tween(170)),
            exit = fadeOut(animationSpec = tween(170))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.12f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { showTrackMenu = false }
                    )
            )
        }
        val menuWidth = 256.dp
        // Filas visibles × 44dp + 16dp de padding vertical del panel.
        val menuHeight = (menuRows.size * 44 + 16).dp
        val menuOffset = with(density) {
            IntOffset(
                x = (menuAnchor.x + 34.dp.toPx() - menuWidth.toPx())
                    .roundToInt()
                    .coerceAtLeast(8.dp.toPx().roundToInt()),
                y = (menuAnchor.y - 8.dp.toPx() - menuHeight.toPx())
                    .roundToInt()
                    .coerceAtLeast(8.dp.toPx().roundToInt())
            )
        }
        AnimatedVisibility(
            visible = trackMenuVisible,
            enter = scaleIn(
                animationSpec = MornyeMotion.glassMorphSpring,
                initialScale = 0.3f,
                transformOrigin = TransformOrigin(1f, 1f)
            ) + fadeIn(animationSpec = tween(170)),
            exit = scaleOut(
                animationSpec = tween(MornyeMotion.MENU_CLOSE_MS, easing = FastOutSlowInEasing),
                targetScale = 0.3f,
                transformOrigin = TransformOrigin(1f, 1f)
            ) + fadeOut(animationSpec = tween(MornyeMotion.MENU_CLOSE_MS)),
            modifier = Modifier.offset { menuOffset }
        ) {
            Column(
                modifier = Modifier
                    .width(menuWidth)
                    .menuFrost(shape = RoundedCornerShape(30.dp))
                    .padding(vertical = 8.dp)
            ) {
                menuRows.forEachIndexed { index, (icon, label, action) ->
                    StaggeredEntrance(
                        delayMs = (index * 35).coerceAtMost(6 * 35),
                        modifier = Modifier.fillMaxWidth(),
                        initialScale = 0.96f,
                        offsetY = 8.dp
                    ) {
                        GlassMenuRow(
                            icon = icon,
                            label = label,
                            onClick = action
                        )
                    }
                }
            }
        }

        // Hoja "A continuación" (v1.12.0, MornyePageSheet): sube desde
        // abajo sobre la portada. El arrastre hacia abajo en la hoja
        // MINIMIZA el reproductor (sheetNestedScrollConnection +
        // dismissDrag del tirador); el scrim, el botón de cola y
        // Atrás solo cierran la hoja.
        AnimatedVisibility(
            visible = showUpNext,
            enter = fadeIn(animationSpec = tween(150)),
            exit = fadeOut(animationSpec = tween(150))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.30f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onPanelChange(PlayerPanel.COVER) }
                    )
            )
        }
        AnimatedVisibility(
            visible = showUpNext,
            enter = slideInVertically(
                animationSpec = MornyeMotion.slowSpringOffset
            ) { it } + fadeIn(animationSpec = tween(200)),
            exit = slideOutVertically(
                animationSpec = tween(MornyeMotion.SHEET_EXIT_MS, easing = FastOutSlowInEasing)
            ) { it } + fadeOut(animationSpec = tween(MornyeMotion.SHEET_EXIT_MS)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.72f)
                    .menuFrost(shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                    .nestedScroll(sheetNestedScrollConnection)
                    .graphicsLayer {
                        translationY = sheetDismissOffsetY.value
                        alpha = (1f - (sheetDismissOffsetY.value / 1200f)).coerceIn(0f, 1f)
                    }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .dismissDrag(
                                dismissOffsetY = sheetDismissOffsetY,
                                thresholdPx = dismissThresholdPx,
                                scope = scope,
                                onDismiss = { onMinimize(sheetDismissOffsetY.value) }
                            )
                    ) {
                        DragHandle()
                    }
                    UpNextPanel(
                        state = state,
                        playingShown = playingShown,
                        onPlayTrack = {
                            onPlayTrack(it)
                            onPanelChange(PlayerPanel.COVER)
                        },
                        resolvedArtists = resolvedArtists,
                        onArtistClick = onArtistClickInPlayer,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                }
            }
        }

        // Hoja "Audio info" (v1.12.0, Mornye): solo audio local.
        AnimatedVisibility(
            visible = showAudioInfo && localAudioInfo != null,
            enter = fadeIn(animationSpec = tween(220)) +
                slideInVertically(
                    animationSpec = MornyeMotion.slowSpringOffset
                ) { it },
            exit = fadeOut(animationSpec = tween(180)) +
                slideOutVertically(
                    animationSpec = tween(180, easing = FastOutSlowInEasing)
                ) { it }
        ) {
            localAudioInfo?.let { info ->
                AudioInfoSheet(
                    info = info,
                    onDismiss = { showAudioInfo = false }
                )
            }
        }
    }
    }
}

// Arrastre vertical para bajar el reproductor (v1.11.0, punto 3):
// sobre una zona fija (tirador, encabezado) el dedo baja el panel
// con él (mismo Animatable y umbral que el nested scroll de
// dismiss); al soltar, si pasó el umbral se minimiza el reproductor
// (onDismiss), si no vuelve con animación. No roba el scroll de las
// listas: solo se pone sobre zonas que no desplazan.
private fun Modifier.dismissDrag(
    dismissOffsetY: Animatable<Float, AnimationVector1D>,
    thresholdPx: Float,
    scope: CoroutineScope,
    onDismiss: () -> Unit
): Modifier = pointerInput(dismissOffsetY, thresholdPx, onDismiss) {
    detectVerticalDragGestures(
        onVerticalDrag = { _, dragAmount ->
            scope.launch {
                dismissOffsetY.snapTo(
                    (dismissOffsetY.value + dragAmount).coerceAtLeast(0f)
                )
            }
        },
        onDragEnd = {
            if (dismissOffsetY.value > thresholdPx) onDismiss()
            else scope.launch { dismissOffsetY.animateTo(0f) }
        },
        onDragCancel = {
            scope.launch { dismissOffsetY.animateTo(0f) }
        }
    )
}

// Portada o vídeo de la rola (v1.11.0, punto 4): la misma área en
// la portada vertical y en la columna izquierda apaisada (portada y
// letra). El llamador da el tamaño (fillMaxWidth en vertical,
// cuadrada en apaisado); la proporción la pone cada rama (1:1 la
// imagen, 16:9 el vídeo). La costura del mesh se mide aquí
// (onArtBottomY).
//
// (v1.11.0, punto 2): placeholder inmediato — la imagen de Coil
// tarda en llegar y mientras tanto el hueco NO se queda vacío: el
// fondo oscuro ya estaba, y el placeholder/error de Coil lo cubre
// con el mismo tono. La carga sigue siendo asíncrona (Coil
// decodifica fuera del hilo principal) y ningún botón espera a la
// imagen: en este archivo no hay ninguna condición que bloquee la
// entrada mientras carga (verificado por lectura: ni el mesh ni los
// AsyncImage suspenden la composición).
@Composable
private fun ArtworkArea(
    current: PlayerTrack,
    player: ExoPlayer,
    artScale: Float,
    onArtBottomY: (Float) -> Unit,
    // (v1.12.0) Rect de la portada en ventana, para el morph de
    // minimizar (la portada viaja hasta la pastilla).
    onCoverBounds: (Rect) -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (current.isVideo) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            },
            onRelease = { it.player = null },
            modifier = modifier
                .aspectRatio(16f / 9f)
                .graphicsLayer {
                    scaleX = artScale
                    scaleY = artScale
                }
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black)
                .onGloballyPositioned {
                    onArtBottomY(it.positionInWindow().y + it.size.height)
                    onCoverBounds(it.boundsInWindow())
                }
        )
    } else {
        Box(
            modifier = modifier
                .aspectRatio(1f)
                .graphicsLayer {
                    scaleX = artScale
                    scaleY = artScale
                }
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.2f))
                .onGloballyPositioned {
                    onArtBottomY(it.positionInWindow().y + it.size.height)
                    onCoverBounds(it.boundsInWindow())
                },
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = current.thumbnailUrl,
                contentDescription = current.title,
                contentScale = ContentScale.Crop,
                placeholder = ColorPainter(Color.Black.copy(alpha = 0.2f)),
                error = ColorPainter(Color.Black.copy(alpha = 0.2f)),
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

// Título + artista (v1.11.0, punto 6): el título con marquee a 20sp;
// el artista con ArtistNamesText (cada nombre su propio enlace, el
// no resuelto texto plano en blanco 55%). (v1.12.0) El layout NO
// crece por los artistas: colapsado es UNA línea con "..."; si hay
// más de un artista, "Ver más" expande la lista completa (y "Ver
// menos" la vuelve a colapsar).
@Composable
private fun TitleArtistBlock(
    current: PlayerTrack,
    resolvedArtists: Map<String, String>,
    onArtistClick: (browseId: String, name: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val names = remember(current.channel) { splitArtistNames(current.channel) }
    var artistsExpanded by remember(current.channel) { mutableStateOf(false) }
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
    ) {
        Text(
            text = current.title,
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.basicMarquee()
        )
        ArtistNamesText(
            channel = current.channel,
            resolvedArtists = resolvedArtists,
            onArtistClick = onArtistClick,
            singleLine = !artistsExpanded,
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.W500,
                fontSize = 20.sp
            ),
            color = Color.White.copy(alpha = 0.55f)
        )
        if (names.size > 1) {
            val moreSource = remember { MutableInteractionSource() }
            Text(
                text = if (artistsExpanded) "Ver menos" else "Ver más",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.W500,
                    fontSize = 14.sp
                ),
                color = Color.White.copy(alpha = 0.55f),
                modifier = Modifier
                    .mornyePress(moreSource)
                    .clickable(
                        interactionSource = moreSource,
                        indication = null,
                        onClick = { artistsExpanded = !artistsExpanded }
                    )
            )
        }
    }
}

// Fila de créditos (v1.10.1): título + artista a la izquierda y la
// ESTRELLA de like y el ⋯ a la derecha en dos discos de vidrio de
// 34dp (icono 19dp, relleno 0.18 / 0.34 activo, borde 1dp
// degradado) con 8dp entre ellos. El ⋯ abre el menú de la rola
// (descargar, velocidad). El botón de letra ya no va aquí: está en
// la fila inferior.
@Composable
private fun CreditsRow(
    state: PlayerState,
    resolvedArtists: Map<String, String>,
    onArtistClick: (browseId: String, name: String) -> Unit,
    onToggleLike: () -> Unit,
    onShowTrackMenu: () -> Unit,
    onMenuAnchor: (Offset) -> Unit,
    modifier: Modifier = Modifier
) {
    val current = state.current ?: return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
    ) {
        TitleArtistBlock(
            current = current,
            resolvedArtists = resolvedArtists,
            onArtistClick = onArtistClick,
            modifier = Modifier.weight(1f)
        )
        GlassDiscButton(
            active = state.isLiked,
            onClick = onToggleLike
        ) {
            Icon(
                imageVector = if (state.isLiked) {
                    Icons.Rounded.Star
                } else {
                    Icons.Rounded.StarBorder
                },
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(19.dp)
            )
        }
        // El menú de vidrio se ancla a este botón (punto 9): su
        // posición en ventana se guarda para dibujar el panel encima
        // de él, en la misma ventana (así el liquidGlass muestrea el
        // fondo de verdad).
        Box(
            modifier = Modifier.onGloballyPositioned {
                onMenuAnchor(it.positionInWindow())
            }
        ) {
            GlassDiscButton(
                active = false,
                onClick = onShowTrackMenu,
                pressScale = 0.78f
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreHoriz,
                    contentDescription = "Opciones",
                    tint = Color.White,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

// Contenido del panel de letra / "A continuación" (v1.11.0, punto
// 4): el cambio letra <-> cola con su transición viva, compartido
// por la rama vertical y la apaisada (en apaisado va en la columna
// derecha, con la portada a la izquierda).
// Fila del menú ⋯ (v1.10.3, punto 6, como el IosMenuRow de
// BitChord): mín 44dp de alto, padding exterior 8dp, interior
// start 12 / end 14 / top-bottom 11dp, icono de 21dp en columna de
// 28dp, gap icono-texto 10dp, etiqueta 17sp / 21sp letterSpacing
// −0.3sp, esquinas 14dp al presionar con fondo blanco 0.10
// (negro 0.07 en claro). Sin ripple.
@Composable
private fun GlassMenuRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val content = glassContentColor()
    val pressedColor = if (content == Color.White) {
        Color.White.copy(alpha = 0.10f)
    } else {
        Color.Black.copy(alpha = 0.07f)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (pressed) pressedColor else Color.Transparent)
            .mornyePress(interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .heightIn(min = 44.dp)
            .padding(start = 12.dp, end = 14.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.width(28.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(21.dp)
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 17.sp,
                lineHeight = 21.sp,
                letterSpacing = (-0.3).sp
            ),
            color = content.copy(alpha = 0.75f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

// Entrada viva escalonada (v1.10.3, agregado): cada grupo entra con
// su propio retardo — escala + fade + desplazamiento con muelle con
// rebote suave (dampingRatio 0.75, stiffness 400). El valor animado
// solo se lee dentro de graphicsLayer (fase de dibujo), así que NO
// recompone el contenido: la lista de letra, su ticker y el barrido
// no se tocan. Sin blur animado: en el A07 el esmerilado en vivo es
// caro. `internal` para que la hoja de descarga lo reuse.
@Composable
internal fun StaggeredEntrance(
    delayMs: Int,
    modifier: Modifier = Modifier,
    initialScale: Float = 0.94f,
    offsetY: Dp = 24.dp,
    content: @Composable () -> Unit
) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(delayMs.toLong())
        progress.animateTo(
            targetValue = 1f,
            animationSpec = spring(dampingRatio = 0.75f, stiffness = 400f)
        )
    }
    val offsetYPx = with(LocalDensity.current) { offsetY.toPx() }
    Box(
        modifier = modifier.graphicsLayer {
            val v = progress.value
            alpha = v
            val s = lerp(initialScale, 1f, v)
            scaleX = s
            scaleY = s
            translationY = (1f - v) * offsetYPx
        }
    ) {
        content()
    }
}

// Tirador superior (v1.10.1, como BitChord): 38x5dp, esquinas 3dp,
// sombra 2dp, blanco 0.70.
@Composable
private fun DragHandle(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(width = 38.dp, height = 5.dp)
                .shadow(2.dp, RoundedCornerShape(3.dp))
                .clip(RoundedCornerShape(3.dp))
                .background(Color.White.copy(alpha = 0.7f))
        )
    }
}

// Disco de vidrio de 34dp para la estrella y el ⋯ (v1.10.1, como
// BitChord): icono 19dp, relleno blanco 0.18 (0.34 activo), borde 1dp
// con degradado vertical blanco 0.42 -> 0.14.
@Composable
private fun GlassDiscButton(
    active: Boolean,
    onClick: () -> Unit,
    // (v1.12.0, Mornye §9.6): el botón ⋯ se hunde a 0.78 y rebota;
    // la estrella usa el press normal (0.96).
    pressScale: Float = 0.96f,
    content: @Composable () -> Unit
) {
    val pressSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = if (active) 0.34f else 0.18f))
            .border(
                1.dp,
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.42f),
                        Color.White.copy(alpha = 0.14f)
                    )
                ),
                CircleShape
            )
            .mornyePress(pressSource, pressedScale = pressScale)
            .clickable(
                interactionSource = pressSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

// Encabezado colapsado (v1.10.1, como BitChord): al abrir la letra o
// la cola, la portada colapsa a una miniatura de 72dp arriba a la
// izquierda (Mornye §9.2, antes 54dp) y los créditos se escalan a
// 0.8. Picarle vuelve a la portada.
@Composable
private fun CollapsedPlayerHeader(
    state: PlayerState,
    resolvedArtists: Map<String, String> = emptyMap(),
    onArtistClick: (browseId: String, name: String) -> Unit = { _, _ -> },
    onClosePanel: () -> Unit,
    // (v1.12.0) Rect de la portada colapsada, para el morph.
    onCoverBounds: (Rect) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val current = state.current ?: return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClosePanel
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AsyncImage(
            model = current.thumbnailUrl,
            contentDescription = current.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.2f))
                .onGloballyPositioned { onCoverBounds(it.boundsInWindow()) }
        )
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .weight(1f)
                .graphicsLayer {
                    scaleX = 0.8f
                    scaleY = 0.8f
                    transformOrigin = TransformOrigin(0f, 0.5f)
                }
        ) {
            Text(
                text = current.title,
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.basicMarquee()
            )
            // (v1.11.0, punto 6): cada artista su propio enlace.
            // (v1.12.0) UNA línea con "...": el header compacto no
            // crece por muchos artistas.
            ArtistNamesText(
                channel = current.channel,
                resolvedArtists = resolvedArtists,
                onArtistClick = onArtistClick,
                singleLine = true,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.W500,
                    fontSize = 20.sp
                ),
                color = Color.White.copy(alpha = 0.55f)
            )
        }
    }
}

// "A continuación" (v1.10.1, como BitChord; v1.12.0: HOJA que sube,
// MornyePageSheet): lista con portada de 44dp por fila. Los colores
// son los del vidrio (glassContentColor), no blanco fijo: la hoja es
// menuFrost y en tema claro es casi blanca.
@Composable
private fun UpNextPanel(
    state: PlayerState,
    playingShown: Boolean,
    onPlayTrack: (Int) -> Unit,
    resolvedArtists: Map<String, String> = emptyMap(),
    onArtistClick: (browseId: String, name: String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        // (v1.10.3, agregado): título y lista entran escalonados
        // (0 / 60 ms) con el mismo muelle; la lista entera se mueve
        // como un bloque en graphicsLayer, sin recomponer sus filas.
        StaggeredEntrance(
            delayMs = 0,
            initialScale = 0.96f,
            offsetY = 12.dp
        ) {
            Text(
                text = stringResource(R.string.label_up_next),
                style = MaterialTheme.typography.titleMedium,
                color = glassContentColor().copy(alpha = 0.75f)
            )
        }
        StaggeredEntrance(
            delayMs = 60,
            modifier = Modifier.weight(1f),
            initialScale = 0.97f,
            offsetY = 16.dp
        ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxSize(),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            itemsIndexed(state.queue, key = { index, track -> "$index-${track.title}" }) { index, track ->
                val isCurrent = index == state.currentIndex
                val rowSource = remember { MutableInteractionSource() }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isCurrent) glassContentColor().copy(alpha = 0.12f)
                            else Color.Transparent
                        )
                        .mornyePress(rowSource)
                        .clickable(
                            interactionSource = rowSource,
                            indication = null,
                            onClick = { onPlayTrack(index) }
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AsyncImage(
                        model = track.thumbnailUrl,
                        contentDescription = track.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.Black.copy(alpha = 0.2f))
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                            color = glassContentColor().copy(alpha = 0.92f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        // (v1.11.0, punto 6): cada artista su propio
                        // enlace; picar el nombre abre el artista,
                        // picar el resto de la fila suena la rola.
                        ArtistNamesText(
                            channel = track.channel,
                            resolvedArtists = resolvedArtists,
                            onArtistClick = onArtistClick,
                            style = MaterialTheme.typography.bodyMedium,
                            color = glassContentColor().copy(alpha = 0.55f)
                        )
                    }
                    if (isCurrent) {
                        Icon(
                            imageVector = if (playingShown) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = glassContentColor(),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
        }
    }
}

// Tira de la línea que suena (v1.10.2, punto 8, como BitChord):
// una línea encima del scrubber, en un hueco de 40dp con el texto
// ABAJO (más cerca del scrubber que antes, que quedaba muy arriba).
// Al cambiar de línea, AnimatedContent 340ms con slide + fade.
// La flechita (14dp, blanco 50%) dice que tocando ahí se abre la
// letra, sin texto que lo explique. Picarla abre el panel de letra.
// Lee la posición de su propio flujo: solo esta tira se recompone
// con el ticker.
@Composable
private fun LyricsStrip(
    lyricsState: LyricsUiState,
    positionMs: StateFlow<Long>,
    onOpenLyrics: () -> Unit,
    modifier: Modifier = Modifier
) {
    val position by positionMs.collectAsStateWithLifecycle()
    val currentLine = (lyricsState as? LyricsUiState.Ready)?.lines?.let { lines ->
        var line: String? = null
        for (l in lines) {
            if (l.startMs <= position) line = l.text else break
        }
        line
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onOpenLyrics
            ),
        contentAlignment = Alignment.BottomStart
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedContent(
                targetState = currentLine,
                transitionSpec = {
                    (slideInVertically(
                        animationSpec = tween(340, easing = FastOutSlowInEasing)
                    ) { it / 3 } + fadeIn(animationSpec = tween(340))) togetherWith
                        (fadeOut(animationSpec = tween(340)) + slideOutVertically(
                            animationSpec = tween(340, easing = FastOutSlowInEasing)
                        ) { -it / 3 })
                },
                label = "lyricStripLine",
                modifier = Modifier.weight(1f)
            ) { line ->
                Text(
                    text = line.orEmpty(),
                    // Tira (v1.10.3, punto 3, como BitChord): titleMedium
                    // 16sp W600, letterSpacing +0.05sp (ya viene en el
                    // estilo), lineHeight fijo 20sp.
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 20.sp
                    ),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.5f),
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

// Barra fina sin perilla (v1.10.1, como BitChord): cápsula de 7dp en
// reposo y 12dp al presionarla (volumen 6dp/10dp), activa blanco 0.92,
// inactiva blanco 0.26, esquinas totalmente redondeadas. La zona
// táctil es la altura de la barra + 22dp. Arrastre y tap: al soltar se
// confirma el valor.
@Composable
private fun ThinSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (() -> Unit)? = null,
    restHeight: Dp = 7.dp,
    pressedHeight: Dp = 12.dp,
    modifier: Modifier = Modifier
) {
    var pressed by remember { mutableStateOf(false) }
    val height by animateDpAsState(
        targetValue = if (pressed) pressedHeight else restHeight,
        animationSpec = tween(150),
        label = "thinSliderHeight"
    )
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-6f)
    Box(
        modifier = modifier
            .height(height + 22.dp)
            .pointerInput(valueRange) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    pressed = true
                    val fraction = (down.position.x / size.width).coerceIn(0f, 1f)
                    onValueChange(valueRange.start + fraction * span)
                    var drag = awaitHorizontalDragOrCancellation(down.id)
                    while (drag != null) {
                        val f = (drag.position.x / size.width).coerceIn(0f, 1f)
                        onValueChange(valueRange.start + f * span)
                        drag = awaitHorizontalDragOrCancellation(drag.id)
                    }
                    pressed = false
                    onValueChangeFinished?.invoke()
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
        ) {
            val w = size.width
            val h = size.height
            val radius = CornerRadius(h / 2f, h / 2f)
            drawRoundRect(
                color = Color.White.copy(alpha = 0.26f),
                cornerRadius = radius
            )
            val frac = ((value - valueRange.start) / span).coerceIn(0f, 1f)
            if (frac > 0f) {
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.92f),
                    size = Size(w * frac, h),
                    cornerRadius = radius
                )
            }
        }
    }
}

// Segmento de la cápsula central de la fila inferior (v1.10.1, como
// BitChord): 64dp de ancho, icono de 24dp.
@Composable
private fun CapsuleSegment(
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(width = 64.dp, height = 44.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

// Medio reproductor (v1.10.1): tira de letra + scrubber sin perilla +
// transporte + volumen + fila inferior [letra][cápsula][cola]. Se usa
// igual en el modo normal y en los paneles de letra/cola, así que vive
// en un solo sitio.
@Composable
private fun PlayerBottomCluster(
    state: PlayerState,
    positionMs: StateFlow<Long>,
    playingShown: Boolean,
    lyricsState: LyricsUiState,
    onScrubbingChange: (Boolean) -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleShuffle: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    showLyrics: Boolean,
    onToggleLyrics: () -> Unit,
    showUpNext: Boolean,
    onToggleUpNext: () -> Unit,
    // (v1.12.0) Pastilla de formato (solo audio local) + salida.
    localAudioInfo: LocalAudioInfo? = null,
    onFormatPillClick: () -> Unit = {},
    outputRoute: AudioRouteInfo = AudioRouteInfo.default(),
    onAudioOutputClick: () -> Unit = {},
    // v1.10.2 (punto 6): cada toque en los controles reinicia el
    // temporizador de 7 s de los paneles; en el reproductor normal
    // no hace nada (valor por defecto).
    onControlsInteracted: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val current = state.current ?: return
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // Tira de la línea que suena (solo fuera del panel de letra).
        if (!showLyrics) {
            LyricsStrip(
                lyricsState = lyricsState,
                positionMs = positionMs,
                onOpenLyrics = onToggleLyrics
            )
        }
        // Crédito de la letra (v1.10.4, como BitChord
        // NowPlayingScreen.kt:4604-4611): caption de estado FUERA de
        // la lista, justo ENCIMA del scrubber, solo con la letra
        // abierta. titleMedium, blanco 55%, subrayado, una línea con
        // elipsis, offset y 6dp, padding vertical 4dp. Sin clic: esta
        // app no tiene selector de proveedor (posible mejora).
        if (showLyrics && lyricsState is LyricsUiState.Ready) {
            Text(
                text = "Lyrics by ${lyricsState.source}",
                style = MaterialTheme.typography.titleMedium.copy(
                    textDecoration = TextDecoration.Underline
                ),
                color = Color.White.copy(alpha = 0.55f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .offset(y = 6.dp)
                    .padding(vertical = 4.dp)
            )
        }
        // La posición va en su propio flujo: solo esta fila se
        // recompone cada 500 ms, no el reproductor completo.
        key(current) {
            SeekRow(
                positionMs = positionMs,
                durationMs = state.durationMs,
                isSeeking = state.isSeeking,
                onSeek = onSeek,
                onScrubbingChange = onScrubbingChange,
                onControlsInteracted = onControlsInteracted
            )
        }
        // Pastilla de formato (v1.12.0, Mornye): SOLO audio local
        // (descargado, en Biblioteca). Al picarle abre "Audio info".
        // En streaming no se muestra.
        if (localAudioInfo != null) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                val pillSource = remember { MutableInteractionSource() }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.12f))
                        .mornyePress(pillSource)
                        .clickable(
                            interactionSource = pillSource,
                            indication = null,
                            onClick = { onControlsInteracted(); onFormatPillClick() }
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = localAudioInfo.qualityLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.75f)
                    )
                }
            }
        }
        // Transporte como BitChord: SpaceAround, play sin círculo de
        // color (glifo blanco de 74dp en hueco de 92dp) y saltos de
        // 53dp aplastados 0.85 en vertical. El glifo es un morph
        // animado play/pausa con háptico al tocar (v1.8).
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val prevEnabled = state.currentIndex > 0
            val prevSource = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(53.dp)
                    .mornyePress(prevSource, enabled = prevEnabled)
                    .clickable(
                        enabled = prevEnabled,
                        interactionSource = prevSource,
                        indication = null,
                        onClick = { onControlsInteracted(); onPrevious() }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = null,
                    tint = Color.White.copy(
                        alpha = if (prevEnabled) 1f else 0.4f
                    ),
                    modifier = Modifier
                        .size(53.dp)
                        .graphicsLayer { scaleY = 0.85f }
                )
            }
            if (state.isLoadingStream) {
                // Mismo hueco que el play para que nada se mueva al cargar.
                Box(
                    modifier = Modifier.size(92.dp),
                    contentAlignment = Alignment.Center
                ) {
                    androidx.compose.material3.CircularProgressIndicator(
                        modifier = Modifier.size(38.dp),
                        strokeWidth = 3.dp,
                        color = Color.White
                    )
                }
            } else {
                val haptics = LocalHapticFeedback.current
                val playSource = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .size(92.dp)
                        .mornyePress(playSource)
                        .clickable(
                            interactionSource = playSource,
                            indication = null,
                            onClick = {
                                onControlsInteracted()
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onTogglePlay()
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    // Adelantando no cambia el icono (v1.10): sigue
                    // en pausa mientras busca la posición.
                    MorphPlayPauseIcon(
                        isPlaying = playingShown,
                        tint = Color.White,
                        modifier = Modifier.size(74.dp)
                    )
                }
            }
            val nextEnabled = state.currentIndex >= 0 && state.currentIndex < state.queue.size - 1
            val nextSource = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(53.dp)
                    .mornyePress(nextSource, enabled = nextEnabled)
                    .clickable(
                        enabled = nextEnabled,
                        interactionSource = nextSource,
                        indication = null,
                        onClick = { onControlsInteracted(); onNext() }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = null,
                    tint = Color.White.copy(
                        alpha = if (nextEnabled) 1f else 0.4f
                    ),
                    modifier = Modifier
                        .size(53.dp)
                        .graphicsLayer { scaleY = 0.85f }
                )
            }
        }
        // Fila de volumen (v1.10.1, como BitChord): altavoces de 20dp
        // en blanco 0.50, separadores de 10dp, barra fina sin perilla.
        // El volumen es propiedad del player, persiste entre rolas.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Rounded.VolumeDown,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.5f),
                modifier = Modifier.size(20.dp)
            )
            ThinSlider(
                value = state.volume,
                valueRange = 0f..1f,
                onValueChange = { onControlsInteracted(); onVolumeChange(it) },
                restHeight = 6.dp,
                pressedHeight = 10.dp,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.Rounded.VolumeUp,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.5f),
                modifier = Modifier.size(20.dp)
            )
        }
        // Fila inferior (v1.10.1, como BitChord): [letra] [salida]
        // [cápsula] [cola], 44dp de alto (la salida es 48dp, Mornye
        // §10). La cápsula lleva shuffle y repetir (segmentos de
        // 64dp con divisor de 1dp). Los botones de ±10 s y la
        // velocidad ya no van aquí: la velocidad está en el menú ⋯
        // de los créditos y BitChord no tiene ±10 s.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val lyricsSource = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .mornyePress(lyricsSource)
                    .clickable(
                        interactionSource = lyricsSource,
                        indication = null,
                        onClick = { onControlsInteracted(); onToggleLyrics() }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.FormatQuote,
                    contentDescription = "Letra",
                    tint = if (showLyrics) Color.White else Color.White.copy(alpha = 0.75f),
                    modifier = Modifier.size(26.dp)
                )
            }
            // Salida de audio (v1.12.0, Mornye §10): glifo de ondas
            // propio; icono de Cast cuando se está casteando. Abre la
            // hoja "Salida de audio".
            val outputSource = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .mornyePress(outputSource)
                    .clickable(
                        interactionSource = outputSource,
                        indication = null,
                        onClick = { onControlsInteracted(); onAudioOutputClick() }
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (outputRoute.isCasting) {
                    Icon(
                        imageVector = Icons.Rounded.Cast,
                        contentDescription = "Salida de audio",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                } else {
                    AudioOutputGlyph(tint = Color.White.copy(alpha = 0.75f))
                }
            }
            Row(
                modifier = Modifier
                    .height(44.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.12f)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CapsuleSegment(onClick = { onControlsInteracted(); onToggleShuffle() }) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = stringResource(R.string.label_shuffle),
                        tint = if (state.shuffle) Color.White else Color.White.copy(alpha = 0.55f),
                        modifier = Modifier.size(24.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(width = 1.dp, height = 24.dp)
                        .background(Color.White.copy(alpha = 0.20f))
                )
                CapsuleSegment(onClick = { onControlsInteracted(); onCycleRepeat() }) {
                    if (state.repeatMode == RepeatMode.ONE) {
                        Text(
                            text = "1",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = Color.White
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Repeat,
                            contentDescription = stringResource(R.string.label_repeat),
                            tint = if (state.repeatMode == RepeatMode.OFF) {
                                Color.White.copy(alpha = 0.55f)
                            } else {
                                Color.White
                            },
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
            val queueSource = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .mornyePress(queueSource)
                    .clickable(
                        interactionSource = queueSource,
                        indication = null,
                        onClick = { onControlsInteracted(); onToggleUpNext() }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                    contentDescription = stringResource(R.string.label_up_next),
                    tint = if (showUpNext) Color.White else Color.White.copy(alpha = 0.75f),
                    modifier = Modifier.size(26.dp)
                )
            }
        }
        // "Playing on …" debajo de la fila de acciones (Mornye §10.1):
        // en el teléfono muestra "Playing on Phone" por decisión del
        // usuario (Mornye nunca lo muestra).
        PlayingOnLabel(route = outputRoute)
    }
}

// Siguiente velocidad en el ciclo (v1.10.1): la velocidad salió de la
// fila inferior (BitChord no la tiene) y vive en el menú ⋯.
private fun nextSpeed(current: Float): Float {
    val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
    val index = speeds.indexOf(current).takeIf { it >= 0 } ?: 2
    return speeds[(index + 1) % speeds.size]
}

/**
 * Slider + tiempos. Lee la posición de su propio flujo: solo esta
 * fila se recompone con el ticker (cada 500 ms), no el reproductor
 * completo ni su fondo.
 */
@Composable
private fun SeekRow(
    positionMs: StateFlow<Long>,
    durationMs: Long,
    isSeeking: Boolean,
    onSeek: (Long) -> Unit,
    onScrubbingChange: (Boolean) -> Unit,
    onControlsInteracted: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val position by positionMs.collectAsStateWithLifecycle()
    var sliderValue by remember { mutableStateOf<Float?>(null) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val shownPosition = sliderValue ?: position.toFloat()
        ThinSlider(
            value = shownPosition,
            onValueChange = {
                onControlsInteracted()
                sliderValue = it
                onScrubbingChange(true)
            },
            onValueChangeFinished = {
                onControlsInteracted()
                sliderValue?.let { onSeek(it.toLong()) }
                sliderValue = null
                onScrubbingChange(false)
            },
            valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
            restHeight = 7.dp,
            pressedHeight = 12.dp,
            modifier = Modifier.fillMaxWidth()
        )
        // Tiempos subidos -9dp bajo la barra, como BitChord.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .offset(y = (-9).dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = formatDuration((sliderValue ?: position.toFloat()).toLong() / 1000),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.55f)
            )
            // Adelantando (v1.10): solo se ve el cargando, sin que el
            // reproductor se pause y se reproduzca.
            if (isSeeking) {
                androidx.compose.material3.CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = Color.White.copy(alpha = 0.7f)
                )
            }
            // A la derecha va lo que FALTA ("-mm:ss"), como BitChord.
            val playedMs = (sliderValue ?: position.toFloat()).toLong()
            Text(
                text = "-" + formatDuration(
                    ((durationMs - playedMs).coerceAtLeast(0L)) / 1000
                ),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.55f)
            )
        }
    }
}

// Panel de letra a pantalla completa (v1.10.1, como BitChord): la
// línea que suena va en blanco y grande (34sp ExtraBold), las demás se
// atenúan por distancia. Al picarle a una línea, el reproductor salta
// a su tiempo. El auto-scroll sigue a la línea actual salvo que el
// usuario esté desplazando a mano (en ese caso se pausa 5 s). Sin
// letra: "Sin letra disponible".
@Composable
private fun LyricsFullPanel(
    lyricsState: LyricsUiState,
    // Posición a ritmo de frame (v1.10.3, punto 2): la lista la lee en
    // fase de dibujo, sin recomponer.
    lyricsPositionMs: StateFlow<Long>,
    onSeek: (Long) -> Unit,
    onClose: () -> Unit,
    // (v1.12.0, Mornye §9.5): compartir la letra (el menú de
    // opciones de letra de Mornye trae traducción/timing/edición,
    // que no se portan: no hay backend. Solo acciones reales).
    onShareLyrics: () -> Unit = {},
    // (v1.12.0, Mornye §9.5): glow solo en vidrio FULL.
    glowEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier, contentAlignment = Alignment.TopCenter) {
        when (lyricsState) {
            is LyricsUiState.Idle, is LyricsUiState.Loading -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    androidx.compose.material3.CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        strokeWidth = 2.5.dp,
                        color = Color.White
                    )
                    androidx.compose.foundation.layout.Spacer(
                        modifier = Modifier.height(12.dp)
                    )
                    Text(
                        text = "Cargando letra…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.55f)
                    )
                }
            }
            is LyricsUiState.Unavailable -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "Sin letra disponible",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White.copy(alpha = 0.8f)
                    )
                    androidx.compose.foundation.layout.Spacer(
                        modifier = Modifier.height(12.dp)
                    )
                    // (v1.10.3, punto 5): en qué fuentes se buscó.
                    Text(
                        text = "Buscado en: " +
                            lyricsState.attemptedProviders.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.5f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 32.dp)
                    )
                    androidx.compose.foundation.layout.Spacer(
                        modifier = Modifier.height(12.dp)
                    )
                    FilledTonalButton(onClick = onClose) {
                        Text(text = "Ver portada")
                    }
                }
            }
            is LyricsUiState.Ready -> {
                // (v1.10.4): el caption "Lyrics by ..." YA NO flota
                // sobre la lista — vive debajo de ella, encima del
                // scrubber, en PlayerBottomCluster (como BitChord).
                Box(modifier = Modifier.fillMaxSize()) {
                    LyricsLines(
                        lines = lyricsState.lines,
                        smoothPositionMs = lyricsPositionMs,
                        onSeek = onSeek,
                        glowEnabled = glowEnabled,
                        modifier = Modifier.fillMaxSize()
                    )
                    // Botón flotante de opciones de letra (Mornye
                    // §9.5): se auto-oculta a los 5 s; al ocultarse
                    // queda un punto mínimo para volverlo a mostrar.
                    // Acciones reales: Copiar letra y Compartir letra.
                    LyricsOptionsButton(
                        lines = lyricsState.lines,
                        onShareLyrics = onShareLyrics,
                        modifier = Modifier.align(Alignment.BottomEnd)
                    )
                }
            }
        }
    }
}

// Botón flotante de opciones de letra (v1.12.0, Mornye §9.5):
// círculo de vidrio con ⋯ abajo a la derecha; se auto-oculta a los
// 5 s (LYRICS_OPTIONS_HIDE_MS) y queda un punto mínimo para
// volverlo a mostrar. Al picarle abre el mini-menú con las únicas
// acciones reales: Copiar letra y Compartir letra.
@Composable
private fun LyricsOptionsButton(
    lines: List<LyricLine>,
    onShareLyrics: () -> Unit,
    modifier: Modifier = Modifier
) {
    var fabVisible by remember { mutableStateOf(true) }
    var showMenu by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(fabVisible, showMenu) {
        if (fabVisible && !showMenu) {
            delay(MornyeMotion.LYRICS_OPTIONS_HIDE_MS)
            fabVisible = false
        }
    }
    LaunchedEffect(copied) {
        if (copied) {
            delay(2000)
            copied = false
        }
    }
    Box(
        modifier = modifier.padding(end = 8.dp, bottom = 8.dp),
        contentAlignment = Alignment.BottomEnd
    ) {
        Column(horizontalAlignment = Alignment.End) {
            AnimatedVisibility(
                visible = showMenu,
                enter = scaleIn(
                    animationSpec = MornyeMotion.glassMorphSpring,
                    initialScale = 0.3f,
                    transformOrigin = TransformOrigin(1f, 1f)
                ) + fadeIn(animationSpec = tween(170)),
                exit = scaleOut(
                    animationSpec = tween(MornyeMotion.MENU_CLOSE_MS, easing = FastOutSlowInEasing),
                    targetScale = 0.3f,
                    transformOrigin = TransformOrigin(1f, 1f)
                ) + fadeOut(animationSpec = tween(MornyeMotion.MENU_CLOSE_MS))
            ) {
                Column(
                    modifier = Modifier
                        .width(220.dp)
                        .menuFrost(shape = RoundedCornerShape(30.dp))
                        .padding(vertical = 8.dp)
                ) {
                    GlassMenuRow(
                        icon = Icons.Rounded.ContentCopy,
                        label = if (copied) "Copiado" else "Copiar letra",
                        onClick = {
                            clipboard.setText(
                                AnnotatedString(lines.joinToString("\n") { it.text })
                            )
                            copied = true
                            showMenu = false
                        }
                    )
                    GlassMenuRow(
                        icon = Icons.Rounded.Share,
                        label = "Compartir letra",
                        onClick = {
                            showMenu = false
                            onShareLyrics()
                        }
                    )
                }
            }
            if (fabVisible) {
                val fabSource = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.18f))
                        .border(
                            1.dp,
                            Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = 0.42f),
                                    Color.White.copy(alpha = 0.14f)
                                )
                            ),
                            CircleShape
                        )
                        .mornyePress(fabSource)
                        .clickable(
                            interactionSource = fabSource,
                            indication = null,
                            onClick = { showMenu = !showMenu }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreHoriz,
                        contentDescription = "Opciones de letra",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            } else {
                // Punto mínimo para volver a mostrar el botón.
                val dotSource = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.10f))
                        .mornyePress(dotSource)
                        .clickable(
                            interactionSource = dotSource,
                            indication = null,
                            onClick = { fabVisible = true }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreHoriz,
                        contentDescription = "Mostrar opciones de letra",
                        tint = Color.White.copy(alpha = 0.6f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

// Fin de una línea de letra (v1.10.3, punto 1): el endMs que trae el
// proveedor; si no trae, el inicio de la siguiente línea; en la última,
// el fin de su última palabra según el proveedor. Con esto cada línea
// tiene un intervalo [startMs, endMs) y solo UNA puede contener la
// posición.
// (v1.11.0, punto 1): antes la última línea sumaba +2 s inventados
// al fin de su última palabra; ahora el fin ES el fin de la última
// palabra del proveedor, sin cola. OJO: normalizeLyricLines (en
// YoutubeDlRepository, fuera de este archivo) todavía mete ese +2000L
// antes de entregar las líneas, así que este cambio solo se nota
// cuando ese archivo se alinee con lo mismo.
private fun lyricLineEndMs(lines: List<LyricLine>, index: Int): Long {
    val line = lines[index]
    line.endMs?.let { if (it > line.startMs) return it }
    lines.getOrNull(index + 1)?.startMs?.let { if (it > line.startMs) return it }
    val lastWordEnd = line.words.maxOfOrNull { it.endMs }
    if (lastWordEnd != null && lastWordEnd > line.startMs) return lastWordEnd
    return Long.MAX_VALUE
}

// Easing de BitChord para el cambio de línea (v1.10.3): 400 ms en
// alfa, blur, escala y scroll.
private val LYRIC_CHANGE_EASING = CubicBezierEasing(0.41f, 0f, 0.12f, 0.99f)

// Alfa de lo no cantado (v1.10.5, como BitChord): en líneas SIN
// tiempos por palabra, lo cantado/activo va a 1f y lo no cantado a
// 0.45f. Solo aplica con tiempos por línea; la letra plana (sin
// tiempos) no distingue cantado/no cantado.
private const val UNSUNG_ALPHA = 0.45f

@Composable
private fun LyricsLines(
    lines: List<LyricLine>,
    // Posición a ritmo de frame (v1.10.3, punto 2).
    smoothPositionMs: StateFlow<Long>,
    onSeek: (Long) -> Unit,
    // (v1.12.0, Mornye §9.5): glow solo en vidrio FULL.
    glowEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    // Posición suave: se escribe en un estado que SOLO se lee en fase
    // de dibujo (el barrido) y en derivedStateOf (línea actual y
    // scroll). El tick a ~60 Hz no recompone la lista: solo re-dibuja
    // la línea activa, y solo recompone cuando cambia la línea.
    val smoothPosition = remember { mutableLongStateOf(0L) }
    LaunchedEffect(smoothPositionMs) {
        smoothPositionMs.collect { smoothPosition.longValue = it }
    }
    // ¿La letra trae tiempos? Sin tiempos (letra plana) ninguna línea
    // es activa: todas quedan en tenue, sin barrido.
    val hasTiming = remember(lines) { lines.any { it.startMs > 0L } }
    // Línea actual para el auto-scroll: la última que ya empezó.
    val currentIndex by remember(lines) {
        derivedStateOf {
            val pos = smoothPosition.longValue
            var idx = 0
            for (i in lines.indices) {
                if (lines[i].startMs <= pos) idx = i else break
            }
            idx
        }
    }
    // Línea ACTIVA (v1.10.3, punto 1): la única cuyo intervalo
    // [startMs, endMs) contiene la posición. En los huecos entre líneas
    // (o en la intro) ninguna está activa. -1 = ninguna.
    val activeIndex by remember(lines) {
        derivedStateOf {
            if (!hasTiming) return@derivedStateOf -1
            val pos = smoothPosition.longValue
            var found = -1
            for (i in lines.indices) {
                val line = lines[i]
                if (pos < line.startMs) break
                if (pos < lyricLineEndMs(lines, i)) found = i
            }
            found
        }
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var lastManualScrollMs by remember { mutableStateOf(0L) }
    // Auto-scroll a la línea actual (2 líneas arriba para que se vea
    // el contexto), salvo que el usuario esté desplazando a mano.
    // Antelación de BitChord (v1.10.3): si la línea siguiente empieza
    // en menos de 400 ms, el scroll ya apunta a ella. Salto directo
    // (sin animar) cuando el destino está lejos — es el caso de la
    // letra que llega tarde (punto 4): la rola ya lleva sonando y hay
    // que caer en la línea que toca, no animar desde arriba.
    val scrollIndex by remember(lines) {
        derivedStateOf {
            val pos = smoothPosition.longValue
            val nextStart = lines.getOrNull(currentIndex + 1)?.startMs
            if (nextStart != null && nextStart - pos in 0..400L) currentIndex + 1
            else currentIndex
        }
    }
    androidx.compose.runtime.LaunchedEffect(scrollIndex) {
        if (System.currentTimeMillis() - lastManualScrollMs < 5000L) return@LaunchedEffect
        if (listState.isScrollInProgress) return@LaunchedEffect
        val target = maxOf(0, scrollIndex - 2)
        if (kotlin.math.abs(target - listState.firstVisibleItemIndex) > 3) {
            listState.scrollToItem(target)
        } else {
            scope.launch {
                // (v1.12.0, Mornye §9.5): muelle suave stiffness 121,
                // dampingRatio 0.85 (~550 ms), en vez del default.
                // Nota: animateScrollToItem no acepta animationSpec
                // en esta versión de Compose; usa su muelle interno.
                listState.animateScrollToItem(target)
            }
        }
    }
    androidx.compose.runtime.LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            lastManualScrollMs = System.currentTimeMillis()
        }
    }
    // (v1.10.5, diagnóstico con datos reales de Unison/BbY WOW): el
    // falloff de la v1.10.4 PRENDÍA 3 líneas a la vez — el 92.6% del
    // tiempo había 3 líneas con alfa ≥ 0.70, y la jerarquía estaba
    // INVERTIDA: lo no cantado de la activa iba a 0.45 mientras las
    // vecinas iban a 0.74. Falloff nuevo (decisión propia, NO de
    // BitChord: BitChord permite varias activas en solapes/duetos):
    // activa 1f; distancia 1 → 0.32f; 2 → 0.25f; 3 → 0.20f; 4 → 0.17f;
    // resto → 0.14f. Blur por distancia [0, 2, 3, 4, 5]dp. Si el
    // usuario desplazó a mano hace menos de 5 s, todo se aplana a
    // 0.55f (antes 0.8f, que también prendía las vecinas).
    val manualRecently = System.currentTimeMillis() - lastManualScrollMs < 5000L
    // Padding de lista (v1.10.4, como BitChord): arriba 40dp −
    // GLOW_ROOM = 30dp (el caption ya no flota encima, así que el
    // 44dp de la v1.10.3 sobra); abajo 0.8× viewport, para que
    // cualquier línea pueda subir del todo por encima del medio
    // reproductor. El aire entre líneas NO es spacedBy (BitChord usa
    // 0): es el lineHeight (7sp) + 10dp de padding vertical POR FILA
    // (GLOW_ROOM, PlayerLyrics.kt:250).
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 0.dp,
            end = 0.dp,
            top = 30.dp,
            bottom = maxHeight * 0.8f
        ),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        itemsIndexed(lines, key = { index, line -> "$index-${line.startMs}" }) { index, line ->
            val distance = abs(index - currentIndex)
            val isActive = index == activeIndex
            val targetAlpha = when {
                !hasTiming -> 0.75f
                isActive -> 1f
                manualRecently -> 0.55f
                distance == 1 -> 0.32f
                distance == 2 -> 0.25f
                distance == 3 -> 0.20f
                distance == 4 -> 0.17f
                else -> 0.14f
            }
            // v1.10.2 (punto 3): transiciones suaves al cambiar de
            // línea — alfa, escala y elevación animadas, no un cambio
            // brusco de tamaño/alfa. Falloff de BitChord como base.
            // v1.10.3: easing de BitChord CubicBezier(0.41, 0, 0.12,
            // 0.99) a 400 ms en alfa, blur y escala; la inactiva va a
            // escala 0.98 anclada al borde del texto, nunca al centro;
            // la activa NO crece (escala 1.0).
            // v1.10.4: activa e inactiva con el MISMO tamaño (como
            // BitChord): sincronizada 34sp / 41sp, plana 30sp / 38sp;
            // la activa se distingue por escala, alfa y blur, no por
            // tamaño. El levantamiento de 2dp ya NO va en toda la
            // línea (eso era la v1.10.3): va solo en la palabra que se
            // canta, dentro de SweptLyricLine (WORD_RISE).
            // v1.10.5: crossfade de 200 ms (antes 400 ms): el tween
            // largo dejaba la línea saliente prendida mientras la
            // entrante ya se iluminaba, y se veían dos barridas a la
            // vez en cada cambio de línea.
            val alpha by animateFloatAsState(
                targetValue = targetAlpha,
                animationSpec = tween(200, easing = LYRIC_CHANGE_EASING),
                label = "lyricAlpha"
            )
            val scale by animateFloatAsState(
                targetValue = if (isActive) 1f else 0.96f,
                animationSpec = tween(200, easing = LYRIC_CHANGE_EASING),
                label = "lyricScale"
            )
            // (v1.12.0, Mornye §9.5): blur por distancia 2.4 / 3.6 /
            // 4.8 dp (antes 2 / 3 / 4 / 5). El falloff de alfa se
            // MANTIENE en los valores de la v1.10.5 (activa 1f, d1
            // 0.32, d2 0.25, d3 0.20, d4 0.17, resto 0.14): es el fix
            // deliberado del bug de 3 líneas prendidas a la vez, y el
            // 0.48 de Mornye lo rompería. Igual el barrido: clip duro
            // por palabra, sin feather.
            val blurDp by animateDpAsState(
                targetValue = when {
                    !hasTiming -> 0.dp
                    distance == 0 -> 0.dp
                    distance == 1 -> 2.4.dp
                    distance == 2 -> 3.6.dp
                    else -> 4.8.dp
                },
                animationSpec = tween(200, easing = LYRIC_CHANGE_EASING),
                label = "lyricBlur"
            )
            val lineModifier = Modifier
                .fillMaxWidth()
                // GLOW_ROOM de BitChord: 10dp de aire vertical por
                // fila, además del lineHeight. Aquí va el aire real
                // entre líneas que faltaba en la v1.10.3.
                .padding(vertical = 10.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    this.alpha = alpha
                    transformOrigin = TransformOrigin(0f, 0.5f)
                }
                .then(if (blurDp > 0.dp) Modifier.blur(blurDp) else Modifier)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { onSeek(line.startMs) }
                )
            if (line.words.isNotEmpty()) {
                // Karaoke palabra por palabra (punto 5): barrido con
                // máscara por palabra sobre los tiempos por palabra
                // (v1.10.5: Path de rects con el layout real). La capa
                // brillante solo se dibuja en la línea activa.
                SweptLyricLine(
                    line = line,
                    position = smoothPosition,
                    isActive = isActive,
                    glowEnabled = glowEnabled,
                    modifier = lineModifier
                )
            } else {
                Text(
                    text = line.text,
                    // (v1.10.4, como BitChord): sincronizada 34sp /
                    // 41sp ExtraBold para TODAS las líneas (activa e
                    // inactiva iguales); plana 30sp / 38sp.
                    // letterSpacing −0.4sp sincronizada, −0.25sp
                    // plana. Alineación Start (End solo RTL/dueto,
                    // que esta app no trae).
                    // (v1.10.5): sin tiempos por palabra no hay
                    // barrido, pero sí cantado/no cantado a nivel de
                    // línea: la activa va a 1f y las demás a
                    // UNSUNG_ALPHA (antes todas iban en blanco pleno
                    // y solo las atenuaba el falloff del item).
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = if (hasTiming) 34.sp else 30.sp,
                        lineHeight = if (hasTiming) 41.sp else 38.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = if (hasTiming) (-0.4).sp else (-0.25).sp,
                        textAlign = TextAlign.Start
                    ),
                    color = Color.White.copy(
                        alpha = if (!hasTiming || isActive) 1f else UNSUNG_ALPHA
                    ),
                    modifier = lineModifier
                )
            }
        }
    }
    }
}

// Línea con barrido karaoke (v1.10.2, punto 5, como el
// SweptLyricLine de BitChord): DOS capas del mismo texto — (1) la
// tenue de base (lo que falta por cantar), (2) la iluminada
// recortada por el barrido. La copia iluminada se dibuja en capa
// offscreen. (v1.10.5) La máscara ya NO es un gradiente horizontal
// sobre el ancho de la fila con feather de 30dp (WIPE_FEATHER): es
// un Path de rects por palabra, calculado con el TextLayoutResult
// real (onTextLayout en ambas capas), así el barrido sigue los
// renglones del texto y cada palabra se revela según su propio
// intervalo. Solo se usa cuando la letra trae tiempos por palabra;
// si solo hay tiempos por línea, el resaltado por línea sigue como
// antes (UNSUNG_ALPHA).
// Voz de fondo y sub-letra (v1.10.3, punto 3, valores de BitChord):
// backing 23sp / 29sp alpha 0.72; sub-letra (traducción/romanización)
// 20sp / 25sp Bold alpha 0.85, offset y −6dp. NO SE DIBUJAN: el modelo
// LyricLine no trae esos campos y el parser TTML descarta los roles
// x-bg, x-translation y x-roman (YoutubeDlRepository.collectTtml),
// así que ningún proveedor entrega ese dato a la UI. Cablearlos
// exige tocar el fetch de letras (fuera del alcance de este punto,
// que es solo tipografía/layout del panel); cuando existan, van aquí
// bajo la línea principal, con estos valores exactos.
// Máscara del barrido por palabra (v1.10.5, extraída en v1.12.0 para
// reusarla en la capa brillante y en la de glow): un Path de rects
// por palabra con la geometría real del texto. Cada palabra se
// revela según su propio intervalo [startMs, endMs).
private fun sweptMaskPath(
    layout: TextLayoutResult,
    line: LyricLine,
    wordRanges: List<IntRange?>,
    positionMs: Long
): Path {
    val path = Path()
    for ((wordIndex, word) in line.words.withIndex()) {
        val range = wordRanges.getOrNull(wordIndex) ?: continue
        if (range.isEmpty()) continue
        val frac = when {
            positionMs >= word.endMs -> 1f
            positionMs <= word.startMs -> 0f
            else -> (positionMs - word.startMs).toFloat() /
                (word.endMs - word.startMs).coerceAtLeast(1L)
        }
        if (frac <= 0f) continue
        // Rects por renglón dentro de la palabra: los caracteres se
        // agrupan por su renglón (top de su caja) y el avance se
        // reparte entre renglones en orden, así un salto de línea a
        // mitad de palabra no prende el segundo renglón antes de
        // tiempo.
        val revealedChars = frac * word.text.length
        var charsBefore = 0f
        var groupStart = range.first
        var firstBox = layout.getBoundingBox(range.first)
        var groupTop = firstBox.top
        var groupLeft = firstBox.left
        var groupRight = firstBox.right
        fun flushGroup(groupEndExclusive: Int) {
            val count = (groupEndExclusive - groupStart).coerceAtLeast(1)
            val inGroup = (revealedChars - charsBefore).coerceIn(0f, count.toFloat())
            if (inGroup > 0f) {
                val box = layout.getBoundingBox(groupStart)
                path.addRect(
                    Rect(
                        left = groupLeft,
                        top = box.top,
                        right = groupLeft + (groupRight - groupLeft) * (inGroup / count),
                        bottom = box.bottom
                    )
                )
            }
            charsBefore += count
        }
        for (charIndex in range.first + 1..range.last) {
            val box = layout.getBoundingBox(charIndex)
            if (box.top != groupTop) {
                flushGroup(charIndex)
                groupStart = charIndex
                groupTop = box.top
                groupLeft = box.left
                groupRight = box.right
            } else {
                groupRight = box.right
            }
        }
        flushGroup(range.last + 1)
    }
    return path
}

@Composable
private fun SweptLyricLine(
    line: LyricLine,
    // Posición suave: se lee SOLO dentro de drawWithContent (fase de
    // dibujo), así el barrido avanza a ritmo de frame sin recomponer.
    position: State<Long>,
    isActive: Boolean,
    // (v1.12.0, Mornye §9.5): glow solo en vidrio FULL.
    glowEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    // Layout real del texto (v1.10.5): se captura con onTextLayout en
    // AMBOS Text (tenue y brillante, mismo texto y estilo) para que la
    // máscara del barrido siga el flujo real del texto — renglones y
    // saltos de línea incluidos. La causa 2 del fallo de la v1.10.4
    // era que el gradiente horizontal sobre el ancho de la fila no
    // sabía dónde terminaba cada renglón.
    var dimLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var brightLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    // (v1.10.4, como BitChord): la línea sincronizada es 34sp / 41sp
    // ExtraBold SIEMPRE, activa e inactiva con el mismo tamaño.
    val textStyle = MaterialTheme.typography.titleLarge.copy(
        fontSize = 34.sp,
        lineHeight = 41.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-0.4).sp,
        textAlign = TextAlign.Start
    )
    // Palabra que se canta (v1.10.4, WORD_RISE de BitChord, 2dp): la
    // palabra cuyo intervalo [startMs, endMs) contiene la posición;
    // -1 en los huecos entre palabras. derivedStateOf solo avisa
    // cuando cambia la palabra, así que no recompone a 60 Hz.
    val currentWordIndex by remember(line, position) {
        derivedStateOf {
            if (!isActive) -1
            else line.words.indexOfFirst { word ->
                position.value in word.startMs until word.endMs
            }
        }
    }
    // Rangos de caracteres de cada palabra dentro de line.text: las
    // palabras van unidas con un solo espacio (parseLrcWords y
    // mergeTtmlWords lo garantizan), así que se buscan en orden. Si
    // una palabra no se encuentra, no se levanta (nunca se inventa).
    val wordRanges = remember(line) {
        var cursor = 0
        line.words.map { word ->
            val start = line.text.indexOf(word.text, cursor).takeIf { it >= 0 }
            val range = start?.let { it until it + word.text.length }
            if (start != null) cursor = start + word.text.length
            range
        }
    }
    // El levantamiento se anima 0 -> 2dp en 250 ms cada vez que cambia
    // la palabra (key reinicia la animación); RISE_MS de BitChord es
    // 700 ms con mínimo 250 ms. 0.06 em a 34sp ≈ 2dp.
    val riseEm by key(currentWordIndex) {
        animateFloatAsState(
            targetValue = if (currentWordIndex >= 0) 0.06f else 0f,
            animationSpec = tween(250),
            label = "wordRise"
        )
    }
    // Texto con la palabra actual levantada (mismo AnnotatedString en
    // la capa tenue y en la brillante, para que el barrido y el
    // levantamiento no se desfasen).
    val sweptText = remember(line.text, currentWordIndex, wordRanges, riseEm) {
        buildAnnotatedString {
            append(line.text)
            if (currentWordIndex >= 0) {
                wordRanges.getOrNull(currentWordIndex)?.let { range ->
                    addStyle(
                        SpanStyle(baselineShift = BaselineShift(riseEm)),
                        range.first,
                        range.last + 1
                    )
                }
            }
        }
    }
    Box(modifier = modifier) {
        if (!isActive) {
            // Línea inactiva: texto tenue y nada más, sin capa brillante.
            // El barrido solo existe en la línea activa (v1.10.3, punto
            // 1): antes cada vecina con las palabras ya cantadas se
            // dibujaba entera en blanco brillante a 0.74 y se veían
            // tres líneas prendidas a la vez. El alfa del item (falloff)
            // hace el tenue.
            Text(
                text = line.text,
                style = textStyle,
                color = Color.White,
                modifier = Modifier.fillMaxWidth()
            )
            return@Box
        }
        Text(
            text = sweptText,
            style = textStyle,
            // (v1.10.5): base tenue de la activa 0.40 (antes 0.45) para
            // más contraste contra la capa brillante, que ahora es la
            // única que se ilumina de verdad.
            color = Color.White.copy(alpha = 0.40f),
            modifier = Modifier.fillMaxWidth(),
            onTextLayout = { dimLayout = it }
        )
        // Glow de Mornye (§9.5): palabras largas (>900 ms) con brillo
        // (sigma fontSize×0.2 ≈ 6.8dp a 34sp, alfa 0.55), solo en
        // vidrio FULL. Misma máscara del barrido, capa desenfocada
        // detrás de la brillante.
        val currentWordLong = isActive && currentWordIndex >= 0 &&
            (line.words.getOrNull(currentWordIndex)?.let { it.endMs - it.startMs } ?: 0L) > 900L
        if (currentWordLong && glowEnabled) {
            Text(
                text = sweptText,
                style = textStyle,
                color = Color.White.copy(alpha = 0.55f),
                modifier = Modifier
                    .fillMaxWidth()
                    .blur(6.8.dp)
                    .drawWithContent {
                        val layout = dimLayout ?: return@drawWithContent
                        clipPath(sweptMaskPath(layout, line, wordRanges, position.value)) {
                            this@drawWithContent.drawContent()
                        }
                    }
            )
        }
        Text(
            text = sweptText,
            style = textStyle,
            color = Color.White,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .drawWithContent {
                    val layout = brightLayout ?: dimLayout
                    // Sin layout todavía (primer frame): no se dibuja
                    // la capa brillante; la tenue de debajo sigue
                    // visible, así que no hay flash.
                    if (layout == null) return@drawWithContent
                    // Barrido por PALABRA con la geometría real del
                    // texto (v1.10.5): un Path de rects por palabra,
                    // recortado con clipPath. Cada palabra se revela
                    // según su propio intervalo [startMs, endMs): 0
                    // antes, 1 después, interpolada dentro. Así la
                    // fracción llega a 1.0 exacto al terminar la
                    // palabra (F2: el denominador viejo contaba los
                    // espacios entre palabras y el máximo era 0.94),
                    // una línea corta ("Baby") ya no se ve 100%
                    // iluminada con fracción 0.2, y los dos renglones
                    // de una línea envuelta ya no se prenden a la vez.
                    // Sin gradiente horizontal sobre el ancho de la
                    // fila y sin feather: el borde del barrido cae
                    // entre caracteres, no a mitad de palabra.
                    val positionMs = position.value
                    val path = sweptMaskPath(layout, line, wordRanges, positionMs)
                    // clipPath cambia el receptor a DrawScope (sin
                    // drawContent): el receptor explícito es el del
                    // drawWithContent de fuera (ContentDrawScope).
                    clipPath(path) { this@drawWithContent.drawContent() }
                },
            onTextLayout = { brightLayout = it }
        )
    }
}

/**
 * Glifo de play/pausa con morph animado (v1.8): dos cuadriláteros
 * que interpolan entre el triángulo de play y las dos barras de pausa
 * en 300 ms. Dibujado con Canvas, sin iconos de Material. El
 * triángulo se parte en dos mitades por x=13: la izquierda va a la
 * barra izquierda y la derecha a la derecha.
 */
@Composable
private fun MorphPlayPauseIcon(
    isPlaying: Boolean,
    tint: Color,
    modifier: Modifier = Modifier
) {
    val progress by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = tween(durationMillis = 300),
        label = "playPauseMorph"
    )
    Canvas(modifier = modifier) {
        val s = size.minDimension / 24f
        val left = Path().apply {
            moveTo(lerp(6f, 5f, progress) * s, lerp(4f, 4f, progress) * s)
            lineTo(lerp(6f, 5f, progress) * s, lerp(20f, 20f, progress) * s)
            lineTo(lerp(13f, 10f, progress) * s, lerp(16f, 20f, progress) * s)
            lineTo(lerp(13f, 10f, progress) * s, lerp(8f, 4f, progress) * s)
            close()
        }
        val right = Path().apply {
            moveTo(lerp(13f, 14f, progress) * s, lerp(8f, 4f, progress) * s)
            lineTo(lerp(13f, 14f, progress) * s, lerp(16f, 20f, progress) * s)
            lineTo(lerp(20f, 19f, progress) * s, lerp(12f, 20f, progress) * s)
            lineTo(lerp(20f, 19f, progress) * s, lerp(12f, 4f, progress) * s)
            close()
        }
        drawPath(left, tint)
        drawPath(right, tint)
    }
}

private fun speedLabel(speed: Float): String = when (speed) {
    0.5f -> "0.5x"
    0.75f -> "0.75x"
    1f -> "1x"
    1.25f -> "1.25x"
    1.5f -> "1.5x"
    2f -> "2x"
    else -> "${speed}x"
}
