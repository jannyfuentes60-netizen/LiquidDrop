package com.example.ui.components

import android.os.Build
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Vidrio líquido estilo BitChord / Apple Music, implementado con
// nuestro propio código (sin copiar el suyo: su pegamento de vidrio
// deriva de Echo, GPL-3.0; su librería de backdrop es Apache-2.0
// vendoreada). La librería de backdrop de Kyant NO está publicada en
// Maven Central, así que el blur se hace con RenderEffect (BlurEffect,
// API 31+) directamente sobre una capa GraphicsLayer.
//
// Cómo funciona (patrón verificado, el mismo que usan los launchers
// con vidrio real): el contenido de la pantalla se graba UNA vez por
// pantalla en un GraphicsLayer compartido (recordBackdrop); cada
// superficie de vidrio vuelve a dibujar esa capa, desplazada a su
// propia posición, con blur, y encima le pone tinte + sheen + borde.
// El vidrio NUNCA va dentro de lo que difumina (sería un bucle: se
// difuminaría a sí mismo) — las superficies de vidrio son hermanas del
// contenido, dibujadas después de él.
//
// MODO SEGURO (obligatorio, el A07 es gama baja): si el blur no está
// disponible (API < 31, el A07 es Android 13 así que sí lo tiene) o no
// hay backdrop, la superficie cae a un fondo sólido translúcido — nunca
// crashear ni trabar la app. Pocas superficies de vidrio (barra, mini
// reproductor, hoja de descarga, reproductor completo) para no cargar
// el GPU.

// Graba el contenido en el backdrop compartido y lo dibuja en pantalla
// (la pantalla se ve a través de la capa grabada, igual que sin ella).
// Se aplica SOLO al contenido (el Scaffold/NavHost); las superficies
// de vidrio son hermanas, nunca hijas de este contenido.
fun Modifier.recordBackdrop(backdrop: GraphicsLayer): Modifier = this.drawWithContent {
    backdrop.record { this@drawWithContent.drawContent() }
    drawLayer(backdrop)
}

// Superficie de vidrio: blur real de lo que hay detrás + tinte al 40%
// + borde fino 0.5dp blanco 10% + un gradiente sutil tipo lente.
// Parámetros de referencia: blur 8dp, opacidad 0.4.
// Sin blur disponible, cae a fallbackColor (sólido, como antes).
@Composable
fun Modifier.glassSurface(
    backdrop: GraphicsLayer?,
    shape: Shape,
    tint: Color = MaterialTheme.colorScheme.surface.copy(alpha = 0.4f),
    fallbackColor: Color = MaterialTheme.colorScheme.surface,
    blurRadius: Dp = 8.dp,
    borderColor: Color = Color.White.copy(alpha = 0.1f)
): Modifier = composed {
    val layer = rememberGraphicsLayer()
    var offset by remember { mutableStateOf(Offset.Zero) }
    val supportsBlur = backdrop != null &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val blurPx = with(LocalDensity.current) { blurRadius.toPx() }
    val backdropLayer = backdrop
    this
        .onGloballyPositioned { offset = it.positionInRoot() }
        .clip(shape)
        .drawBehind {
            if (supportsBlur && backdropLayer != null) {
                layer.renderEffect = BlurEffect(blurPx, blurPx, TileMode.Clamp)
                layer.record {
                    translate(-offset.x, -offset.y) { drawLayer(backdropLayer) }
                }
                drawLayer(layer)
                // Tinte al 40% sobre el blur: legibilidad sin taparlo.
                drawRect(tint)
            } else {
                // Modo seguro: sin blur, superficie sólida.
                drawRect(fallbackColor)
            }
            // Sheen sutil tipo lente: luz desde arriba a la izquierda.
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.10f),
                        Color.White.copy(alpha = 0.02f),
                        Color.Transparent
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(size.width * 0.5f, size.height)
                )
            )
        }
        .border(0.5.dp, borderColor, shape)
}
