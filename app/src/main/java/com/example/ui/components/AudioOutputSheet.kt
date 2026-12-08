package com.example.ui.components

import android.view.ViewGroup
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.mediarouter.app.MediaRouteButton
import com.example.R
import com.example.audio.AudioOutputManager
import com.example.audio.AudioRouteInfo
import com.example.audio.DiscoveredDevice
import com.google.android.gms.cast.framework.CastButtonFactory

// Hoja "Salida de audio" (v1.12.0, Mornye §10: lib/widgets/
// audio_output_selector.dart). 3 filas traducidas al español
// (Mornye las tiene en inglés): "This device and Bluetooth",
// "Cast to TV", "Other TVs and speakers". Prioridad: teléfono/
// Bluetooth + etiqueta, Cast, DLNA, FCast. Roku fuera.
//
// El botón del reproductor lleva el glifo de ondas propio de Mornye
// (puntero + 3 anillos con apertura inferior de 40°); cuando se está
// casteando se muestra el icono de Cast conectado.

// Glifo de ondas de Mornye (§10.1): puntero + 3 anillos (radios
// 2.6/5.6/8.6, trazo 1.5, apertura inferior 40°, centro (12,11))
// en un lienzo de 24x24.
@Composable
fun AudioOutputGlyph(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(24.dp)) {
        val s = size.minDimension / 24f
        val center = Offset(12f * s, 11f * s)
        // Puntero (el punto central).
        drawCircle(color = tint, radius = 2.6f * s, center = center)
        // 3 anillos con apertura inferior de 40°: el arco va de
        // -90°-70° a -90°+70°... en Canvas el ángulo 0 es a la
        // derecha y crece en sentido horario: el hueco inferior de
        // 40° deja el arco de 50° a 310° (320° de arco).
        val stroke = Stroke(width = 1.5f * s, cap = StrokeCap.Round)
        listOf(5.6f, 8.6f).forEach { radius ->
            drawArc(
                color = tint,
                startAngle = 50f,
                sweepAngle = 260f,
                useCenter = false,
                topLeft = Offset(center.x - radius * s, center.y - radius * s),
                size = androidx.compose.ui.geometry.Size(radius * 2 * s, radius * 2 * s),
                style = stroke
            )
        }
        // Anillo interior completo (radio 2.6 es el punto; el segundo
        // anillo de Mornye es 5.6 y el tercero 8.6; el de 2.6 es el
        // puntero ya dibujado).
    }
}

// Etiqueta "Playing on …" bajo la fila de acciones del reproductor
// (Mornye §10.1). En el teléfono muestra "Playing on Phone" por
// decisión del usuario (Mornye nunca lo muestra).
@Composable
fun PlayingOnLabel(
    route: AudioRouteInfo,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = when (route.kind) {
                AudioRouteInfo.Kind.CAST -> Icons.Rounded.Cast
                AudioRouteInfo.Kind.BLUETOOTH -> Icons.Rounded.Bluetooth
                else -> Icons.Rounded.PhoneAndroid
            },
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.55f),
            modifier = Modifier.size(13.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = route.playingOnLabel,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.55f),
            maxLines = 1
        )
    }
}

// Hoja "Salida de audio" (MornyePageSheet: entrada slowSpring
// 500/0, salida 250 ms, dismiss velocidad >700 px/s o >1/3 altura
// — aquí: scrim + botón de cerrar, sin arrastre).
@Composable
fun AudioOutputSheet(
    manager: AudioOutputManager,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val route by manager.route.collectAsState()
    val devices by manager.devices.collectAsState()
    val isDiscovering by manager.isDiscovering.collectAsState()
    var connectError by remember { mutableStateOf<String?>(null) }
    var selectedKind by remember { mutableStateOf<AudioRouteInfo.Kind?>(null) }

    LaunchedEffect(Unit) {
        manager.startDiscovery()
    }

    // Botón Cast invisible (0x0): el diálogo del sistema se abre con
    // showDialog(). Sin él no se puede elegir un receptor Cast.
    var mediaRouteButton by remember { mutableStateOf<MediaRouteButton?>(null) }

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.30f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        )
        Column(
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
                Text(
                    text = stringResource(R.string.audio_output_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                )

                // Fila 1: este dispositivo y Bluetooth.
                AudioOutputRow(
                    icon = Icons.Rounded.Bluetooth,
                    title = stringResource(R.string.audio_output_system),
                    isSelected = !route.isCasting,
                    onClick = {
                        manager.showSystemOutputSwitcher()
                    }
                )

                // Fila 2: Cast a TV (con picker de dispositivos).
                AudioOutputRow(
                    icon = Icons.Rounded.Cast,
                    title = stringResource(R.string.audio_output_cast),
                    subtitle = stringResource(R.string.audio_output_cast_desc),
                    isSelected = route.kind == AudioRouteInfo.Kind.CAST,
                    onClick = {
                        selectedKind = if (selectedKind == AudioRouteInfo.Kind.CAST) null
                        else AudioRouteInfo.Kind.CAST
                    }
                )
                if (selectedKind == AudioRouteInfo.Kind.CAST) {
                    CastDeviceList(
                        devices = devices.filter { it.kind == AudioRouteInfo.Kind.CAST },
                        isDiscovering = isDiscovering,
                        onPick = {
                            // El diálogo del sistema elige el receptor;
                            // la lista solo muestra lo que hay en la red.
                            mediaRouteButton?.showDialog()
                        },
                        onOpenPicker = { mediaRouteButton?.showDialog() }
                    )
                }

                // Fila 3: otras TVs y altavoces (DLNA y FCast).
                AudioOutputRow(
                    icon = Icons.Rounded.Tv,
                    title = stringResource(R.string.audio_output_other),
                    subtitle = stringResource(R.string.audio_output_other_desc),
                    isSelected = route.kind == AudioRouteInfo.Kind.DLNA ||
                        route.kind == AudioRouteInfo.Kind.FCAST,
                    onClick = {
                        selectedKind = if (selectedKind == AudioRouteInfo.Kind.DLNA) null
                        else AudioRouteInfo.Kind.DLNA
                    }
                )
                if (selectedKind == AudioRouteInfo.Kind.DLNA) {
                    OtherDeviceList(
                        devices = devices.filter {
                            it.kind == AudioRouteInfo.Kind.DLNA ||
                                it.kind == AudioRouteInfo.Kind.FCAST
                        },
                        isDiscovering = isDiscovering,
                        onPick = { device ->
                            manager.connect(device) { ok, error ->
                                if (ok) {
                                    onDismiss()
                                } else {
                                    connectError = error
                                        ?: "Could not connect to ${device.name}"
                                }
                            }
                        }
                    )
                }

                if (route.isCasting) {
                    AudioOutputRow(
                        icon = Icons.Rounded.PhoneAndroid,
                        title = stringResource(R.string.audio_output_stop),
                        isSelected = false,
                        onClick = {
                            manager.disconnect()
                            onDismiss()
                        }
                    )
                }

                connectError?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.Red,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }

                // Botón Cast invisible para el diálogo del sistema.
                AndroidView(
                    factory = { ctx ->
                        MediaRouteButton(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(0, 0)
                            CastButtonFactory.setUpMediaRouteButton(ctx, this)
                            mediaRouteButton = this
                        }
                    },
                    modifier = Modifier.size(0.dp)
                )
            }
        }
    }
}

@Composable
private fun AudioOutputRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String? = null,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pressSource = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .mornyePress(pressSource)
            .clickable(
                interactionSource = pressSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            subtitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (isSelected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun CastDeviceList(
    devices: List<DiscoveredDevice>,
    isDiscovering: Boolean,
    onPick: (DiscoveredDevice) -> Unit,
    onOpenPicker: () -> Unit
) {
    Column(modifier = Modifier.padding(start = 56.dp, end = 16.dp)) {
        if (devices.isEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(vertical = 8.dp)
            ) {
                if (isDiscovering) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(
                    text = if (isDiscovering) stringResource(R.string.audio_output_searching)
                    else stringResource(R.string.audio_output_nothing_found),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            devices.forEach { device ->
                DeviceRow(device = device, onClick = { onPick(device) })
            }
        }
        Text(
            text = "Elegir en el selector de Cast",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onOpenPicker
                )
                .padding(vertical = 8.dp)
        )
    }
}

@Composable
private fun OtherDeviceList(
    devices: List<DiscoveredDevice>,
    isDiscovering: Boolean,
    onPick: (DiscoveredDevice) -> Unit
) {
    Column(modifier = Modifier.padding(start = 56.dp, end = 16.dp)) {
        if (devices.isEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(vertical = 8.dp)
            ) {
                if (isDiscovering) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(
                    text = if (isDiscovering) stringResource(R.string.audio_output_searching)
                    else stringResource(R.string.audio_output_nothing_found),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            devices.forEach { device ->
                DeviceRow(device = device, onClick = { onPick(device) })
            }
        }
    }
}

@Composable
private fun DeviceRow(
    device: DiscoveredDevice,
    onClick: () -> Unit
) {
    val pressSource = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .mornyePress(pressSource)
            .clickable(
                interactionSource = pressSource,
                indication = null,
                onClick = onClick
            )
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = when (device.kind) {
                AudioRouteInfo.Kind.CAST -> Icons.Rounded.Cast
                AudioRouteInfo.Kind.FCAST -> Icons.Rounded.Tv
                else -> Icons.Rounded.Tv
            },
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column {
            Text(
                text = device.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = when (device.kind) {
                    AudioRouteInfo.Kind.CAST -> "Google Cast"
                    AudioRouteInfo.Kind.DLNA -> "DLNA"
                    AudioRouteInfo.Kind.FCAST -> "FCast"
                    else -> ""
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
