package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
fun MiniPlayerBar(
    state: PlayerState,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onClick: () -> Unit,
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
                        onClick = onNext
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
    onSeekRelative: (Long) -> Unit,
    onPlayTrack: (Int) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onToggleLike: () -> Unit,
    lyricsState: LyricsUiState = LyricsUiState.Idle,
    modifier: Modifier = Modifier
) {
    val current = state.current ?: return
    var isScrubbing by remember(current) { mutableStateOf(false) }
    // Letra y cola (v1.10, como BitChord/Apple Music): la letra
    // reemplaza la portada y la cola ("A continuación") vive en su
    // propia hoja, abierta por su botón — no en una lista fija abajo.
    var showLyrics by remember(current) { mutableStateOf(false) }
    var showUpNext by remember { mutableStateOf(false) }

    // Adelantando (v1.10): mientras se busca la posición el icono se
    // queda en pausa (sonando) y solo se ve el cargando; no cambia a
    // play y de vuelta como antes.
    val playingShown = state.isPlaying || state.isSeeking

    // La portada se encoge al pausar (0.88) y al arrastrar el scrubber
    // (0.94), como BitChord: ease-out cúbico en 500ms, sin rebote.
    val artScale by animateFloatAsState(
        targetValue = when {
            !playingShown -> 0.88f
            isScrubbing -> 0.94f
            else -> 1f
        },
        animationSpec = tween(
            durationMillis = 500,
            easing = CubicBezierEasing(0.215f, 0.61f, 0.355f, 1f)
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 560.dp)
                .align(Alignment.TopCenter)
                .nestedScroll(nestedScrollConnection)
                .verticalScroll(scrollState)
                .statusBarsPadding()
                .padding(horizontal = 30.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Tirador de arrastre (la barrita de arriba, como Apple Music).
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 36.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.3f))
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.label_close),
                        tint = Color.White
                    )
                }
            }

            // Letra (v1.10): reemplaza la portada por el panel de letra
            // sincronizada; el botón de letra está junto al like.
            if (showLyrics) {
                LyricsPanel(
                    lyricsState = lyricsState,
                    positionMs = positionMs,
                    onSeek = onSeek,
                    onClose = { showLyrics = false },
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.2f))
                        .onGloballyPositioned {
                            artBottomY = it.positionInWindow().y + it.size.height
                        }
                )
            } else if (current.isVideo) {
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

            // Créditos como BitChord (v1.8): título con marquee a 20sp,
            // artista en W500 20sp al 55% de blanco, y el like al lado.
            // Portada + créditos viajan como un bloque centrado; el fondo
            // es el mesh de la portada, así que todo el texto es blanco.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(top = 4.dp)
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
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { showLyrics = !showLyrics }) {
                    Icon(
                        imageVector = Icons.Rounded.FormatQuote,
                        contentDescription = "Letra",
                        tint = if (showLyrics) {
                            Color.White
                        } else {
                            Color.White.copy(alpha = 0.55f)
                        },
                        modifier = Modifier.size(26.dp)
                    )
                }
                IconButton(onClick = onToggleLike) {
                    Icon(
                        imageVector = if (state.isLiked) {
                            Icons.Rounded.Favorite
                        } else {
                            Icons.Rounded.FavoriteBorder
                        },
                        contentDescription = null,
                        tint = if (state.isLiked) {
                            Color.White
                        } else {
                            Color.White.copy(alpha = 0.55f)
                        },
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            // La posición va en su propio flujo: solo esta fila se
            // recompone cada 500 ms, no el reproductor completo.
            key(current) {
                SeekRow(
                    positionMs = positionMs,
                    durationMs = state.durationMs,
                    isSeeking = state.isSeeking,
                    onSeek = onSeek,
                    onScrubbingChange = { isScrubbing = it }
                )
            }

            // Transporte como BitChord: SpaceAround, play sin círculo de
            // color (glifo blanco de 74dp en hueco de 92dp) y saltos de
            // 53dp aplastados 0.85 en vertical. El acento aqua queda solo
            // en el progreso y las descargas, no en el play. El glifo es
            // un morph animado play/pausa con háptico al tocar (v1.8).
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
                            onClick = onPrevious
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
                            onClick = onNext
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

            // Fila de volumen (v1.8, como BitChord): altavoces + slider
            // fino. El volumen es propiedad del player, persiste entre rolas.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Rounded.VolumeDown,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.55f),
                    modifier = Modifier.size(20.dp)
                )
                Slider(
                    value = state.volume,
                    onValueChange = onVolumeChange,
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color.White,
                        inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                    ),
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Rounded.VolumeUp,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.55f),
                    modifier = Modifier.size(20.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onCycleRepeat) {
                    Icon(
                        imageVector = if (state.repeatMode == RepeatMode.ONE) {
                            Icons.Rounded.RepeatOne
                        } else {
                            Icons.Rounded.Repeat
                        },
                        contentDescription = stringResource(R.string.label_repeat),
                        tint = if (state.repeatMode == RepeatMode.OFF) {
                            Color.White.copy(alpha = 0.4f)
                        } else {
                            Color.White
                        },
                        modifier = Modifier.size(26.dp)
                    )
                }
                IconButton(onClick = { onSeekRelative(-10) }) {
                    Icon(
                        imageVector = Icons.Rounded.Replay10,
                        contentDescription = "-10 s",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }
                IconButton(onClick = onToggleShuffle) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = stringResource(R.string.label_shuffle),
                        tint = if (state.shuffle) {
                            Color.White
                        } else {
                            Color.White.copy(alpha = 0.4f)
                        },
                        modifier = Modifier.size(26.dp)
                    )
                }
                IconButton(onClick = { onSeekRelative(10) }) {
                    Icon(
                        imageVector = Icons.Rounded.Forward10,
                        contentDescription = "+10 s",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }
                FilledTonalButton(
                    onClick = {
                        val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
                        val currentIndex = speeds.indexOf(state.playbackSpeed).takeIf { it >= 0 } ?: 2
                        onSpeedChange(speeds[(currentIndex + 1) % speeds.size])
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    Text(
                        text = speedLabel(state.playbackSpeed),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
                // "A continuación" en su propio botón (v1.10): abre la
                // cola en su hoja, no en una lista fija abajo.
                IconButton(onClick = { showUpNext = true }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = stringResource(R.string.label_up_next),
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }

        // Hoja de "A continuación" (v1.10, como BitChord): la cola en
        // su propia pantalla, con la rola actual marcada. Picarle a una
        // rola la pone a sonar y cierra la hoja.
        if (showUpNext) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { showUpNext = false },
                sheetState = sheetState,
                containerColor = Color(0xFF17181A),
                contentColor = Color.White
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.label_up_next),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                    state.queue.forEachIndexed { index, track ->
                        val isCurrent = index == state.currentIndex
                        Surface(
                            onClick = {
                                onPlayTrack(index)
                                showUpNext = false
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isCurrent) {
                                Color.White.copy(alpha = 0.12f)
                            } else {
                                Color.Transparent
                            },
                            contentColor = Color.White,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "${index + 1}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White.copy(alpha = 0.55f),
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.width(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = track.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = track.channel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.55f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (isCurrent) {
                                    Icon(
                                        imageVector = if (playingShown) {
                                            Icons.Rounded.Pause
                                        } else {
                                            Icons.Rounded.PlayArrow
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }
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
    modifier: Modifier = Modifier
) {
    val position by positionMs.collectAsStateWithLifecycle()
    var sliderValue by remember { mutableStateOf<Float?>(null) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val shownPosition = sliderValue ?: position.toFloat()
        Slider(
            value = shownPosition,
            onValueChange = {
                sliderValue = it
                onScrubbingChange(true)
            },
            onValueChangeFinished = {
                sliderValue?.let { onSeek(it.toLong()) }
                sliderValue = null
                onScrubbingChange(false)
            },
            valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color.White,
                inactiveTrackColor = Color.White.copy(alpha = 0.3f)
            ),
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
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

// Panel de letra sincronizada (v1.10, como BitChord/Apple Music): la
// línea que suena va en blanco y grande, las demás al 55%. Al picarle
// a una línea, el reproductor salta a su tiempo. El auto-scroll sigue
// a la línea actual salvo que el usuario esté desplazando a mano (en
// ese caso se pausa 5 s). Sin letra: "Sin letra disponible".
@Composable
private fun LyricsPanel(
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
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        itemsIndexed(lines, key = { index, line -> "$index-${line.startMs}" }) { index, line ->
            val isCurrent = index == currentIndex
            Text(
                text = line.text,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = if (isCurrent) 22.sp else 19.sp,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                ),
                color = if (isCurrent) {
                    Color.White
                } else {
                    Color.White.copy(alpha = 0.55f)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onSeek(line.startMs) }
                    )
            )
        }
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
