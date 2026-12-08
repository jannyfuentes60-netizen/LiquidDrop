package com.example.ui.components

import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.local.DownloadEntity
import com.example.model.MediaItem
import com.example.ui.screens.ArtistNamesText

// Pantalla de inicio estilo Mornye (lib/screens/home_tab.dart,
// home_tab_intro.dart, home_tab_quick.dart, home_layout_page.dart).
// Valores exactos del reporte de investigación (§3): Top Picks
// tarjetas 61% del ancho (máx. 280 dp), alto 4:3, radio 12, gap 16;
// estanterías cover 120, gap 16, radio 10, alto cover + 52;
// Quick play 3×3, gap 4, radio 10; encabezado titleMedium peso 600,
// 12 abajo; botón Edit Home 28 arriba.
//
// Solo datos reales: Top Picks = sección de mixes de YT Music +
// hasta 3 de la Biblioteca; Recently Played = historial real de
// reproducidas (DataStore, máx. 10); Quick play = 9 rolas de la
// Biblioteca + feed, rotación diaria; Añadidos recientemente =
// descargas completadas por fecha; Recommended = feed de YT Music
// reordenado por historial local (máx. 3 por artista). Una sección
// sin contenido no deja hueco: desaparece por completo (regla de
// Mornye). Sin "Show all": no hay páginas de destino en esta app.
//
// Atribución: estructura y valores adaptados de Mornye
// (https://github.com/mornyeapp/Mornye), Copyright 2026 zarzet,
// LGPL-3.0-only. Ver NOTICE.

/** Ids de sección del inicio (orden de fábrica de Mornye, §3.2). */
object HomeSectionIds {
    const val TOP_PICKS = "topPicks"
    const val RECENTLY_PLAYED = "recentlyPlayed"
    const val QUICK_PLAY = "quickPlay"
    const val RECENTLY_ADDED = "recentlyAdded"
    const val RECOMMENDED = "recommended"

    val DEFAULT_ORDER = listOf(
        TOP_PICKS, RECENTLY_PLAYED, QUICK_PLAY, RECENTLY_ADDED, RECOMMENDED
    )
}

/** Una tarjeta del inicio: stream de YT Music o archivo local. */
sealed interface HomeCardItem {
    val title: String
    val channel: String
    val thumbnailUrl: String
    val key: String

    data class Stream(val media: MediaItem) : HomeCardItem {
        override val title get() = media.title
        override val channel get() = media.channel
        override val thumbnailUrl get() = media.thumbnailUrl
        override val key get() = "stream_${media.id}"
    }

    data class Local(val entity: DownloadEntity) : HomeCardItem {
        override val title get() = entity.title
        override val channel get() = entity.channel
        override val thumbnailUrl get() = entity.thumbnailUrl
        override val key get() = "local_${entity.id}"
    }
}

private val PAGE_INSET = 16.dp

/** Encabezado de sección (Mornye _HomeSection): titleMedium peso 600. */
@Composable
fun MornyeSectionHeader(
    title: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_INSET + 8.dp)
            .padding(bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Top Picks for You (Mornye §3.3): estantería horizontal de tarjetas
 * grandes, ancho min(61% pantalla, 280 dp), alto = ancho × 4/3,
 * radio 12, gap 16. La portada llena la tarjeta; título y artista
 * van sobre el borde inferior oscurecido.
 */
@Composable
fun TopPicksShelf(
    items: List<HomeCardItem>,
    onStreamClick: (MediaItem, List<MediaItem>) -> Unit,
    onLocalClick: (DownloadEntity) -> Unit,
    resolvedArtists: Map<String, String> = emptyMap(),
    onArtistClick: (String, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return
    BoxWithConstraints(modifier = modifier.padding(bottom = 26.dp)) {
        val cardWidth = minOf(maxWidth * 0.61f, 280.dp)
        Column {
            MornyeSectionHeader(title = "Top Picks for You")
            LazyRow(
                contentPadding = PaddingValues(horizontal = PAGE_INSET),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(items, key = { it.key }) { item ->
                    val pressSource = remember { MutableInteractionSource() }
                    Surface(
                        onClick = {
                            when (item) {
                                is HomeCardItem.Stream -> onStreamClick(
                                    item.media,
                                    items.filterIsInstance<HomeCardItem.Stream>().map { it.media }
                                )
                                is HomeCardItem.Local -> onLocalClick(item.entity)
                            }
                        },
                        interactionSource = pressSource,
                        shape = RoundedCornerShape(12.dp),
                        color = Color.Transparent,
                        modifier = Modifier
                            .width(cardWidth)
                            .aspectRatio(3f / 4f)
                            .mornyePress(pressSource)
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            AsyncImage(
                                model = item.thumbnailUrl,
                                contentDescription = item.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                Color.Transparent,
                                                Color.Black.copy(alpha = 0.25f),
                                                Color.Black.copy(alpha = 0.78f)
                                            ),
                                            startY = 0f,
                                            endY = Float.POSITIVE_INFINITY
                                        )
                                    )
                            )
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = Color.White,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                ArtistNamesText(
                                    channel = item.channel,
                                    resolvedArtists = resolvedArtists,
                                    onArtistClick = onArtistClick,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White.copy(alpha = 0.75f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Estantería de portadas cuadradas (Mornye §3.3: Recently Played,
 * Añadidos recientemente, Recommended): cover 120, gap 16, radio 10,
 * alto total cover + 52.
 */
@Composable
fun SquareShelf(
    title: String,
    items: List<HomeCardItem>,
    onStreamClick: (MediaItem, List<MediaItem>) -> Unit,
    onLocalClick: (DownloadEntity) -> Unit,
    resolvedArtists: Map<String, String> = emptyMap(),
    onArtistClick: (String, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return
    Column(modifier = modifier.padding(bottom = 26.dp)) {
        MornyeSectionHeader(title = title)
        LazyRow(
            contentPadding = PaddingValues(horizontal = PAGE_INSET),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(items, key = { it.key }) { item ->
                val pressSource = remember { MutableInteractionSource() }
                Surface(
                    onClick = {
                        when (item) {
                            is HomeCardItem.Stream -> onStreamClick(
                                item.media,
                                items.filterIsInstance<HomeCardItem.Stream>().map { it.media }
                            )
                            is HomeCardItem.Local -> onLocalClick(item.entity)
                        }
                    },
                    interactionSource = pressSource,
                    shape = RoundedCornerShape(10.dp),
                    color = Color.Transparent,
                    modifier = Modifier
                        .width(120.dp)
                        .mornyePress(pressSource)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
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
                            modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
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
        }
    }
}

/**
 * Quick play (Mornye home_tab_quick.dart): 9 canciones, 3 filas × 3
 * columnas, gap 4, radio 10. Cada cuadro lleva la portada con el
 * título dentro, sobre el borde inferior oscurecido. Tocar =
 * reproducir desde ahí.
 */
@Composable
fun QuickPlayGrid(
    items: List<HomeCardItem>,
    onStreamClick: (MediaItem, List<MediaItem>) -> Unit,
    onLocalClick: (DownloadEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return
    BoxWithConstraints(modifier = modifier.padding(bottom = 26.dp)) {
        val cell = (maxWidth - PAGE_INSET * 2 - 4.dp * 2) / 3
        Column {
            MornyeSectionHeader(title = "Quick play")
            Column(
                modifier = Modifier.padding(horizontal = PAGE_INSET),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items.chunked(3).forEach { rowItems ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        rowItems.forEach { item ->
                            val pressSource = remember { MutableInteractionSource() }
                            Surface(
                                onClick = {
                                    when (item) {
                                        is HomeCardItem.Stream -> onStreamClick(
                                            item.media,
                                            items.filterIsInstance<HomeCardItem.Stream>().map { it.media }
                                        )
                                        is HomeCardItem.Local -> onLocalClick(item.entity)
                                    }
                                },
                                interactionSource = pressSource,
                                shape = RoundedCornerShape(10.dp),
                                color = Color.Transparent,
                                modifier = Modifier
                                    .size(cell)
                                    .mornyePress(pressSource)
                            ) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    AsyncImage(
                                        model = item.thumbnailUrl,
                                        contentDescription = item.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(
                                                        Color.Transparent,
                                                        Color.Black.copy(alpha = 0.75f)
                                                    )
                                                )
                                            )
                                    )
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = Color.White,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(8.dp)
                                    )
                                }
                            }
                        }
                        // La última fila puede venir incompleta: se
                        // rellena para que la cuadrícula no se descuadre.
                        repeat(3 - rowItems.size) {
                            Spacer(modifier = Modifier.size(cell))
                        }
                    }
                }
            }
        }
    }
}

/** Botón "Edit Home" al pie del inicio (Mornye _HomeEditButton). */
@Composable
fun EditHomeButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 28.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.Center
    ) {
        val pressSource = remember { MutableInteractionSource() }
        TextButton(
            onClick = onClick,
            interactionSource = pressSource,
            modifier = Modifier.mornyePress(pressSource)
        ) {
            Icon(
                imageVector = Icons.Rounded.Tune,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = "Edit Home")
        }
    }
}

/** Una fila de la hoja Edit Home: título, Switch y flechas de orden. */
@Composable
fun HomeLayoutRow(
    title: String,
    visible: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onToggle: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        IconButton(onClick = onMoveUp, enabled = canMoveUp) {
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowUp,
                contentDescription = "Subir",
                tint = if (canMoveUp) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
            )
        }
        IconButton(onClick = onMoveDown, enabled = canMoveDown) {
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = "Bajar",
                tint = if (canMoveDown) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
            )
        }
        Switch(checked = visible, onCheckedChange = onToggle)
    }
}

/** Muelle de entrada de la hoja Edit Home (MornyePageSheet: 500 ms). */
val editHomeSheetEnterSpec = spring<Float>(
    dampingRatio = 1f,
    stiffness = ((2 * Math.PI) / 0.5).toFloat().let { it * it }
)
