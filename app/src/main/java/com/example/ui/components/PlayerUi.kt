package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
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
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.MoreHoriz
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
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
import com.example.data.ytdlp.YoutubeDlRepository.LyricLine
import com.example.model.formatDuration
import com.example.player.PlayerState
import com.example.player.RepeatMode
import com.example.ui.viewmodel.LyricsUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun MiniPlayerBar(
    state: PlayerState,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onClick: () -> Unit,
    // v1.10.2 (punto 6): cada toque en los controles reinicia el
    // temporizador de 7 s de los paneles; en la pastilla no hace nada
    // (valor por defecto) porque el timer vive en FullPlayerScreen.
    onControlsInteracted: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val current = state.current ?: return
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
    Box(
        modifier = modifier
            .fillMaxWidth()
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
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AsyncImage(
                model = current.thumbnailUrl,
                contentDescription = current.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .then(
                        if (current.isVideo) Modifier.size(width = 71.dp, height = 40.dp)
                        else Modifier.size(40.dp)
                    )
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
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
                Text(
                    text = current.channel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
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
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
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
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullPlayerScreen(
    state: PlayerState,
    positionMs: StateFlow<Long>,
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
    modifier: Modifier = Modifier
) {
    val current = state.current ?: return
    var isScrubbing by remember(current) { mutableStateOf(false) }
    // Letra y cola (v1.10, como BitChord/Apple Music): la letra es un
    // panel a pantalla completa y la cola ("A continuación") vive dentro
    // del reproductor, no en una hoja aparte. Los dos paneles sobreviven
    // al cambio de rola (como BitChord) y Atrás cierra el panel antes
    // que el reproductor.
    var showLyrics by remember { mutableStateOf(false) }
    var showUpNext by remember { mutableStateOf(false) }
    var showTrackMenu by remember { mutableStateOf(false) }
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
        showLyrics = false
        showUpNext = false
    }

    // Adelantando (v1.10): mientras se busca la posición el icono se
    // queda en pausa (sonando) y solo se ve el cargando; no cambia a
    // play y de vuelta como antes.
    val playingShown = state.isPlaying || state.isSeeking

    // La portada se encoge al pausar (0.86) y al arrastrar el scrubber
    // (0.94), como BitChord: muelle suave, sin rebote duro.
    val artScale by animateFloatAsState(
        targetValue = when {
            !playingShown -> 0.86f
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
    val nestedScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // Hacia abajo (available.y > 0) estando arriba del todo
                // (o ya deslizando): el gesto baja el reproductor en vez
                // de desplazar el contenido. Hacia arriba con offset, lo recoge.
                if (available.y > 0f && (dismissOffsetY.value > 0f || scrollState.value == 0)) {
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
                        onClose()
                    } else {
                        dismissOffsetY.animateTo(0f)
                    }
                }
                return super.onPostFling(consumed, available)
            }
        }
    }

    // Reproductor completo como BitChord (v1.8): fondo mesh con la
    // paleta de la portada a sangre completa y texto blanco encima, en
    // vez del esmerilado sobre el inicio. El mesh es estático por rola.
    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                translationY = dismissOffsetY.value
                alpha = (1f - (dismissOffsetY.value / 1200f)).coerceIn(0.6f, 1f)
            }
            .onGloballyPositioned { meshTopY = it.positionInWindow().y }
    ) {
        ArtworkMeshBackdrop(
            mesh = mesh,
            seamY = seamY,
            modifier = Modifier.fillMaxSize()
        )
        if (showLyrics || showUpNext) {
            // Panel de letra o de cola (v1.10.1, como BitChord): la
            // portada colapsa a una miniatura de 54dp arriba y el panel
            // ocupa el espacio; el medio reproductor sigue visible
            // abajo. Sin scroll exterior: la lista se desplaza sola.
            // Atrás cierra el panel (BackHandler de arriba); picarle al
            // encabezado también vuelve a la portada.
            // Entrada animada (v1.10.2, punto 11): slide + fade 420ms
            // como el colapso de BitChord, en vez de aparecer de golpe.
            AnimatedVisibility(
                visible = true,
                enter = slideInVertically(
                    animationSpec = tween(420, easing = FastOutSlowInEasing)
                ) { it / 4 } + fadeIn(animationSpec = tween(420)),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 560.dp)
                    .statusBarsPadding()
                    .padding(horizontal = 30.dp, vertical = 12.dp)
                    // Tocar el fondo del panel vuelve a mostrar los
                    // controles (punto 6); lo que ya tiene su propio
                    // clic (líneas, filas de la cola) lo consume antes.
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { controlsVisible = true }
                    ),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                DragHandle()
                CollapsedPlayerHeader(
                    state = state,
                    onClosePanel = {
                        showLyrics = false
                        showUpNext = false
                    }
                )
                // Cambio letra <-> cola también con entrada suave.
                Box(modifier = Modifier.weight(1f)) {
                    AnimatedContent(
                        targetState = showLyrics,
                        transitionSpec = {
                            (slideInVertically(
                                animationSpec = tween(420, easing = FastOutSlowInEasing)
                            ) { it / 4 } + fadeIn(animationSpec = tween(420))) togetherWith
                                (slideOutVertically(
                                    animationSpec = tween(420, easing = FastOutSlowInEasing)
                                ) { -it / 4 } + fadeOut(animationSpec = tween(420)))
                        },
                        label = "panelLyricsUpNext"
                    ) { lyricsOpen ->
                        if (lyricsOpen) {
                            LyricsFullPanel(
                                lyricsState = lyricsState,
                                positionMs = positionMs,
                                onSeek = {
                                    controlsVisible = true
                                    onSeek(it)
                                },
                                onClose = { showLyrics = false },
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            UpNextPanel(
                                state = state,
                                playingShown = playingShown,
                                onPlayTrack = {
                                    onPlayTrack(it)
                                    showUpNext = false
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
                // Controles que se ocultan a los 7 s (punto 6): al
                // esconderse, el panel de letra/cola crece y ocupa su
                // lugar; al volver, baja con slide + fade 420ms.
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
                        showLyrics = !showLyrics
                        if (showLyrics) showUpNext = false
                    },
                    showUpNext = showUpNext,
                    onToggleUpNext = {
                        showUpNext = !showUpNext
                        if (showUpNext) showLyrics = false
                    },
                    onControlsInteracted = { controlsVisible = true }
                )
                }
            }
            }
        } else {
        // Entrada animada (v1.10.2, punto 11): al volver de la letra
        // o la cola a la portada, también con slide + fade 420ms.
        AnimatedVisibility(
            visible = true,
            enter = slideInVertically(
                animationSpec = tween(420, easing = FastOutSlowInEasing)
            ) { it / 4 } + fadeIn(animationSpec = tween(420)),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .graphicsLayer {
                            scaleX = artScale
                            scaleY = artScale
                        }
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black)
                        .onGloballyPositioned {
                            artBottomY = it.positionInWindow().y + it.size.height
                        }
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .graphicsLayer {
                            scaleX = artScale
                            scaleY = artScale
                        }
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.2f))
                        .onGloballyPositioned {
                            artBottomY = it.positionInWindow().y + it.size.height
                        },
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = current.thumbnailUrl,
                        contentDescription = current.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // Créditos como BitChord (v1.10.1): título con marquee a
            // 20sp, artista en W500 20sp al 55% de blanco (también con
            // marquee), y a la derecha la ESTRELLA de like y el ⋯ en dos
            // discos de vidrio de 34dp (icono 19dp, relleno 0.18 / 0.34
            // activo, borde 1dp degradado) con 8dp entre ellos. El ⋯
            // abre el menú de la rola (descargar, velocidad). El botón
            // de letra ya no va aquí: está en la fila inferior.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .padding(top = 4.dp)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = current.title,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.basicMarquee()
                    )
                    Text(
                        text = current.channel,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.W500,
                            fontSize = 20.sp
                        ),
                        color = Color.White.copy(alpha = 0.55f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.basicMarquee()
                    )
                }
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
                // El menú de vidrio se ancla a este botón (punto 9):
                // su posición en ventana se guarda para dibujar el
                // panel encima de él, en la misma ventana (así el
                // liquidGlass muestrea el fondo de verdad).
                Box(
                    modifier = Modifier.onGloballyPositioned {
                        menuAnchor = it.positionInWindow()
                    }
                ) {
                    GlassDiscButton(
                        active = false,
                        onClick = { showTrackMenu = true }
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
                    showLyrics = !showLyrics
                    if (showLyrics) showUpNext = false
                },
                showUpNext = showUpNext,
                onToggleUpNext = {
                    showUpNext = !showUpNext
                    if (showUpNext) showLyrics = false
                }
            )
        }
        }
        }

        // Menú ⋯ con liquid glass (v1.10.2, punto 9, como el
        // IosMenuPopover de BitChord): panel de 256dp anclado a la
        // esquina del botón, esquinas de 30dp, filas de 44dp, icono
        // de 21dp, apertura con escala desde el ancla + fade. El
        // scrim se cierra al tocar fuera; si se abre un panel
        // (letra/cola) el menú se esconde solo. Sin DropdownMenu.
        if (showTrackMenu && !showLyrics && !showUpNext) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.30f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { showTrackMenu = false }
                    )
            )
            val menuWidth = 256.dp
            val menuHeight = if (canDownload) 100.dp else 56.dp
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
                visible = true,
                enter = scaleIn(
                    animationSpec = tween(220),
                    initialScale = 0.3f,
                    transformOrigin = TransformOrigin(1f, 1f)
                ) + fadeIn(animationSpec = tween(170)),
                modifier = Modifier.offset { menuOffset }
            ) {
                Column(
                    modifier = Modifier
                        .width(menuWidth)
                        .liquidGlass(shape = RoundedCornerShape(30.dp))
                        .padding(vertical = 6.dp)
                ) {
                    if (canDownload) {
                        GlassMenuRow(
                            icon = Icons.Rounded.Download,
                            label = "Descargar",
                            onClick = {
                                showTrackMenu = false
                                onDownloadCurrent()
                            }
                        )
                    }
                    GlassMenuRow(
                        icon = Icons.Rounded.Speed,
                        label = "Velocidad: ${speedLabel(state.playbackSpeed)}",
                        onClick = {
                            showTrackMenu = false
                            onSpeedChange(nextSpeed(state.playbackSpeed))
                        }
                    )
                }
            }
        }
    }
}

// Fila del menú ⋯ de vidrio (v1.10.2, punto 9): 44dp de alto, icono
// de 21dp, etiqueta de 17sp, sin ripple (fondo redondeado al
// presionar, como el IosMenuRow de BitChord).
@Composable
private fun GlassMenuRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = glassContentColor(),
            modifier = Modifier.size(21.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
            color = glassContentColor().copy(alpha = 0.75f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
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
    content: @Composable () -> Unit
) {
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

// Encabezado colapsado (v1.10.1, como BitChord): al abrir la letra o
// la cola, la portada colapsa a una miniatura de 54dp arriba a la
// izquierda y los créditos se escalan a 0.8. Picarle vuelve a la portada.
@Composable
private fun CollapsedPlayerHeader(
    state: PlayerState,
    onClosePanel: () -> Unit,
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
                .size(54.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.2f))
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
            Text(
                text = current.channel,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.W500,
                    fontSize = 20.sp
                ),
                color = Color.White.copy(alpha = 0.55f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.basicMarquee()
            )
        }
    }
}

// "A continuación" dentro del reproductor (v1.10.1, como BitChord):
// lista sobre el mismo fondo mesh, con portada de 44dp por fila —
// ya no es una hoja modal oscura aparte.
@Composable
private fun UpNextPanel(
    state: PlayerState,
    playingShown: Boolean,
    onPlayTrack: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = stringResource(R.string.label_up_next),
            style = MaterialTheme.typography.titleMedium,
            color = Color.White.copy(alpha = 0.75f)
        )
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            itemsIndexed(state.queue, key = { index, track -> "$index-${track.title}" }) { index, track ->
                val isCurrent = index == state.currentIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isCurrent) Color.White.copy(alpha = 0.12f)
                            else Color.Transparent
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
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
                            color = Color.White.copy(alpha = 0.92f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = track.channel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.55f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (isCurrent) {
                        Icon(
                            imageVector = if (playingShown) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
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
                    style = MaterialTheme.typography.titleMedium.copy(lineHeight = 20.sp),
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
            Box(
                modifier = Modifier
                    .size(53.dp)
                    .clickable(
                        enabled = prevEnabled,
                        interactionSource = remember { MutableInteractionSource() },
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
                Box(
                    modifier = Modifier
                        .size(92.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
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
            Box(
                modifier = Modifier
                    .size(53.dp)
                    .clickable(
                        enabled = nextEnabled,
                        interactionSource = remember { MutableInteractionSource() },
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
        // Fila inferior (v1.10.1, como BitChord): [letra] [cápsula]
        // [cola], 44dp de alto. La cápsula lleva shuffle y repetir
        // (segmentos de 64dp con divisor de 1dp). Los botones de ±10 s
        // y la velocidad ya no van aquí: la velocidad está en el menú
        // ⋯ de los créditos y BitChord no tiene ±10 s.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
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
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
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
    positionMs: StateFlow<Long>,
    onSeek: (Long) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val position by positionMs.collectAsStateWithLifecycle()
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
                    FilledTonalButton(onClick = onClose) {
                        Text(text = "Ver portada")
                    }
                }
            }
            is LyricsUiState.Ready -> {
                LyricsLines(
                    lines = lyricsState.lines,
                    positionMs = position,
                    onSeek = onSeek
                )
            }
        }
    }
}

@Composable
private fun LyricsLines(
    lines: List<LyricLine>,
    positionMs: Long,
    onSeek: (Long) -> Unit
) {
    // Línea actual: la última que ya empezó.
    val currentIndex = remember(lines, positionMs) {
        var idx = 0
        for (i in lines.indices) {
            if (lines[i].startMs <= positionMs) idx = i else break
        }
        idx
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var lastManualScrollMs by remember { mutableStateOf(0L) }
    // Auto-scroll a la línea actual (2 líneas arriba para que se vea
    // el contexto), salvo que el usuario esté desplazando a mano.
    androidx.compose.runtime.LaunchedEffect(currentIndex) {
        if (System.currentTimeMillis() - lastManualScrollMs < 5000L) return@LaunchedEffect
        if (listState.isScrollInProgress) return@LaunchedEffect
        scope.launch {
            listState.animateScrollToItem(maxOf(0, currentIndex - 2))
        }
    }
    androidx.compose.runtime.LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            lastManualScrollMs = System.currentTimeMillis()
        }
    }
    // Si el usuario desplazó a mano hace menos de 5 s, todo se aplana
    // a 0.8 (como BitChord); si no, la línea se atenúa por distancia a
    // la actual: 1 / 0.74 / 0.6 / 0.48 / 0.4 / 0.34, con desenfoque
    // hasta 2.4dp en las lejanas.
    val manualRecently = System.currentTimeMillis() - lastManualScrollMs < 5000L
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        // v1.10.2 (punto 2): el área de scroll terminaba justo donde
        // empiezan los controles y la última línea quedaba cortada a
        // media altura. 160dp de fondo dejan que cualquier línea se
        // pueda subir del todo por encima del medio reproductor.
        contentPadding = PaddingValues(
            start = 8.dp,
            end = 8.dp,
            top = 16.dp,
            bottom = 160.dp
        ),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        itemsIndexed(lines, key = { index, line -> "$index-${line.startMs}" }) { index, line ->
            val distance = abs(index - currentIndex)
            val targetAlpha = when {
                distance == 0 -> 1f
                manualRecently -> 0.8f
                distance == 1 -> 0.74f
                distance == 2 -> 0.6f
                distance == 3 -> 0.48f
                distance == 4 -> 0.4f
                else -> 0.34f
            }
            // v1.10.2 (punto 3): transiciones suaves al cambiar de
            // línea — alfa, escala y elevación animadas, no un cambio
            // brusco de tamaño/alfa. Falloff de BitChord como base.
            val alpha by animateFloatAsState(
                targetValue = targetAlpha,
                animationSpec = tween(340),
                label = "lyricAlpha"
            )
            val scale by animateFloatAsState(
                targetValue = if (distance == 0) 1f else 0.96f,
                animationSpec = spring(dampingRatio = 0.8f, stiffness = 400f),
                label = "lyricScale"
            )
            val liftPx by animateFloatAsState(
                targetValue = if (distance == 0 && line.words.isNotEmpty()) {
                    with(density) { (-2).dp.toPx() }
                } else 0f,
                animationSpec = spring(dampingRatio = 0.8f, stiffness = 400f),
                label = "lyricLift"
            )
            val blurDp = when {
                distance <= 1 -> 0.dp
                distance == 2 -> 1.dp
                distance == 3 -> 1.7.dp
                else -> 2.4.dp
            }
            val lineModifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    this.alpha = alpha
                    translationY = liftPx
                }
                .then(if (blurDp > 0.dp) Modifier.blur(blurDp) else Modifier)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { onSeek(line.startMs) }
                )
            if (line.words.isNotEmpty()) {
                // Karaoke palabra por palabra (punto 5): barrido con
                // feather sobre los tiempos por palabra.
                SweptLyricLine(
                    line = line,
                    positionMs = positionMs,
                    distance = distance,
                    modifier = lineModifier
                )
            } else {
                Text(
                    text = line.text,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = if (distance == 0) 34.sp else 30.sp,
                        lineHeight = if (distance == 0) 41.sp else 38.sp,
                        fontWeight = FontWeight.ExtraBold
                    ),
                    color = Color.White,
                    modifier = lineModifier
                )
            }
        }
    }
}

// Línea con barrido karaoke (v1.10.2, punto 5, como el
// SweptLyricLine de BitChord): TRES capas del mismo texto — (1) la
// tenue de base (lo que falta por cantar), (2) la iluminada
// recortada por el barrido según los caracteres cantados, con
// feather de 30dp por delante (WIPE_FEATHER). La copia iluminada se
// dibuja en capa offscreen para que la máscara DstIn no borre la
// tenue de debajo. Solo se usa cuando la letra trae tiempos por
// palabra; si solo hay tiempos por línea, el resaltado por línea
// sigue como antes.
@Composable
private fun SweptLyricLine(
    line: LyricLine,
    positionMs: Long,
    distance: Int,
    modifier: Modifier = Modifier
) {
    val totalChars = line.text.length.coerceAtLeast(1)
    var revealed = 0f
    for (word in line.words) {
        when {
            positionMs >= word.endMs -> revealed += word.text.length
            positionMs > word.startMs -> {
                val span = (word.endMs - word.startMs).coerceAtLeast(1L)
                revealed += word.text.length *
                    (positionMs - word.startMs).toFloat() / span
            }
        }
    }
    val fraction = (revealed / totalChars).coerceIn(0f, 1f)
    val density = LocalDensity.current
    val textStyle = MaterialTheme.typography.titleLarge.copy(
        fontSize = if (distance == 0) 34.sp else 30.sp,
        lineHeight = if (distance == 0) 41.sp else 38.sp,
        fontWeight = FontWeight.ExtraBold
    )
    Box(modifier = modifier) {
        Text(
            text = line.text,
            style = textStyle,
            color = Color.White.copy(alpha = 0.45f),
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = line.text,
            style = textStyle,
            color = Color.White,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .drawWithContent {
                    drawContent()
                    val width = size.width
                    if (width > 0f && fraction < 1f) {
                        val revealX = width * fraction
                        val featherPx = with(density) { 30.dp.toPx() }
                        val featherStart = ((revealX - featherPx) / width)
                            .coerceIn(0f, 1f)
                        val featherEnd = (revealX / width).coerceIn(0f, 1f)
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colorStops = *arrayOf(
                                    0f to Color.Black,
                                    featherStart to Color.Black,
                                    featherEnd to Color.Transparent,
                                    1f to Color.Transparent
                                )
                            ),
                            blendMode = BlendMode.DstIn
                        )
                    }
                }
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
