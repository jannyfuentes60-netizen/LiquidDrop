package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Flat Material 3 Expressive connected mode selector with spring corner morphing.
 */
@Composable
fun <T> ExpressiveModeToggleGroup(
    items: List<T>,
    selectedItem: T,
    onItemSelected: (T) -> Unit,
    labelProvider: (T) -> String,
    iconProvider: (T) -> ImageVector,
    modifier: Modifier = Modifier,
    testTagPrefix: String = "mode_toggle"
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        items.forEachIndexed { index, item ->
            val checked = item == selectedItem
            val innerCorner by animateDpAsState(
                targetValue = if (checked) 24.dp else 10.dp,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessMedium
                ),
                label = "mode_inner_corner"
            )
            val shape = when {
                checked -> RoundedCornerShape(24.dp)
                index == 0 -> RoundedCornerShape(
                    topStart = 24.dp,
                    bottomStart = 24.dp,
                    topEnd = innerCorner,
                    bottomEnd = innerCorner
                )
                index == items.lastIndex -> RoundedCornerShape(
                    topStart = innerCorner,
                    bottomStart = innerCorner,
                    topEnd = 24.dp,
                    bottomEnd = 24.dp
                )
                else -> RoundedCornerShape(innerCorner)
            }
            val containerColor by animateColorAsState(
                targetValue = if (checked) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                label = "mode_bg"
            )
            val contentColor by animateColorAsState(
                targetValue = if (checked) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                label = "mode_fg"
            )

            // (v1.11.0, punto 7) Vidrio en los segmentos: el no
            // seleccionado es vidrio LIGERO (tinte translúcido +
            // highlight + filete, sin muestrear backdrop) y el
            // seleccionado conserva su relleno primaryContainer y
            // solo suma el filete de vidrio, para que la selección
            // siga distinguiéndose. Vidrio real (liquidGlass) NO:
            // los segmentos viven SOBRE superficies de vidrio (la
            // hoja de descarga) y muestrear el backdrop de app les
            // haría mostrar la página de atrás como agujeros en la
            // hoja. Con el vidrio en OFF, lightweightLiquidGlass
            // usa containerColor: se ve exactamente como antes.
            Surface(
                onClick = { onItemSelected(item) },
                shape = shape,
                color = if (checked) containerColor else Color.Transparent,
                contentColor = contentColor,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("${testTagPrefix}_$index")
                    .then(
                        if (checked) Modifier.liquidGlassRim(shape)
                        else Modifier.lightweightLiquidGlass(shape, containerColor)
                    )
            ) {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    Icon(
                        imageVector = iconProvider(item),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = labelProvider(item),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Flat Material 3 Expressive selectable pill that morphs corner radius when active.
 */
@Composable
fun ExpressiveSelectableChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subLabel: String? = null,
    leadingIcon: ImageVector? = null
) {
    val cornerRadius by animateDpAsState(
        targetValue = if (selected) 24.dp else 12.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "chip_corner"
    )
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        label = "chip_container"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        label = "chip_content"
    )

    // (v1.11.0, punto 7) Vidrio ligero como en los segmentos del
    // toggle (ver ExpressiveModeToggleGroup): el no seleccionado es
    // tinte translúcido + highlight + filete sin muestrear backdrop
    // — los chips viven sobre la hoja de vidrio y el vidrio real les
    // mostraría la página de atrás — y el seleccionado conserva su
    // relleno primaryContainer con solo el filete de vidrio. Con el
    // vidrio en OFF, el fallback es el color plano de antes.
    val chipShape = RoundedCornerShape(cornerRadius)
    Surface(
        onClick = onClick,
        shape = chipShape,
        color = if (selected) containerColor else Color.Transparent,
        contentColor = contentColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .height(44.dp)
            .then(
                if (selected) Modifier.liquidGlassRim(chipShape)
                else Modifier.lightweightLiquidGlass(chipShape, containerColor)
            )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
            if (!subLabel.isNullOrBlank()) {
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = subLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor.copy(alpha = 0.78f),
                    maxLines = 1
                )
            }
        }
    }
}

// Fila de ajuste (v1.10.3, punto 6, como las filas de Ajustes de
// BitChord): mín 52dp de alto, icono de 22dp, gap de 14dp, título de
// 16sp Regular. El padding horizontal de 16dp lo pone el grupo que
// la contiene (no se duplica aquí).
// (v1.10.4, punto 3): la sub-fila de toggle de BitChord NO lleva
// icono ni divisor y es TODA clicable — el icono es opcional y la
// fila entera alterna el switch (el switch sigue con su propio clic;
// el clic interno consume antes que el de la fila, así que no hay
// doble alternancia). En el menú de descarga se sigue pasando icono.
@Composable
fun ExpressiveSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector? = null,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onCheckedChange(!checked) }
            )
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        IosSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

// Switch estilo iOS 27 (v1.10.2, punto 10b, como el IosSwitch de
// BitChord): componente PROPIO, no el Switch de Material 3. Pista
// de 64x28dp, thumb de 40x24dp (píldora ancha), verde ON 0xFF34C759
// (claro) / 0xFF30D158 (oscuro), OFF gris 0xFF8E8E93 con alpha,
// thumb siempre blanco con sombra, SIN check. Muelle del thumb
// (dampingRatio 0.78, stiffness 700) y estiramiento al presionar
// (scaleX 1.18) desde el borde de salida. Área táctil de 48dp
// (minimumInteractiveComponentSize, como BitChord: va ANTES del
// size de la pista, así el layout crece a 48dp de alto con la pista
// centrada dentro). Deshabilitado: alpha 0.45.
@Composable
fun IosSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val thumbOffset by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 700f),
        label = "iosSwitchThumb"
    )
    val trackColor by animateColorAsState(
        targetValue = when {
            checked && isDark -> Color(0xFF30D158)
            checked -> Color(0xFF34C759)
            isDark -> Color(0xFF8E8E93).copy(alpha = 0.36f)
            else -> Color(0xFF8E8E93).copy(alpha = 0.22f)
        },
        label = "iosSwitchTrack"
    )
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 1.18f else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 900f),
        label = "iosSwitchPress"
    )
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(width = 64.dp, height = 28.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .clip(RoundedCornerShape(percent = 50))
            .background(trackColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Switch,
                onClick = {
                    haptics.performHapticFeedback(
                        if (!checked) HapticFeedbackType.ToggleOn
                        else HapticFeedbackType.ToggleOff
                    )
                    onCheckedChange(!checked)
                }
            ),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .padding(start = 2.dp)
                .size(width = 40.dp, height = 24.dp)
                .graphicsLayer {
                    translationX = thumbOffset * with(density) { 20.dp.toPx() }
                    scaleX = pressScale
                    transformOrigin = TransformOrigin(if (checked) 1f else 0f, 0.5f)
                }
                .shadow(2.dp, RoundedCornerShape(percent = 50))
                .clip(RoundedCornerShape(percent = 50))
                .background(Color.White)
        )
    }
}
