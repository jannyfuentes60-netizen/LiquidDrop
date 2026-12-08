package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import kotlin.math.PI
import kotlin.math.pow

// Muelles y valores de Mornye (lib/theme/app_motion.dart,
// MornyeMotion; lib/widgets/mornye_chrome.dart; lib/theme/
// mornye_theme.dart), portados a Compose. Fuente de verdad:
// ~/workspace/goals/liquiddrop-apk/hidden_files/
// v1.12.0-mornye-investigacion.md (§2, §5, §6).
//
// Mornye define sus muelles como SpringDescription
// .withDurationAndBounce(duración, rebote) (estilo SwiftUI).
// Conversión a Compose (masa 1): rigidez = (2π / T)²,
// dampingRatio ≈ 1 − rebote (rebote 0 → críticamente
// amortiguado). Los valores de duración y rebote de la tabla son
// la fuente de verdad; el ajuste fino es visual.
//
// Atribución: técnica y valores adaptados de Mornye
// (https://github.com/mornyeapp/Mornye), Copyright 2026 zarzet,
// LGPL-3.0-only. Ver NOTICE y licenses/Mornye-LGPL-3.0.txt.
object MornyeMotion {

    /** Rigidez de un muelle de [durationMs] (masa 1): (2π / T)². */
    private fun stiffnessFor(durationMs: Int) =
        ((2 * PI) / (durationMs / 1000f)).toFloat().pow(2)

    private fun springFor(durationMs: Int, bounce: Float) =
        spring<Float>(
            dampingRatio = (1f - bounce).coerceIn(0f, 1f),
            stiffness = stiffnessFor(durationMs)
        )

    /** Controles pequeños: pulsación, check, chip. 250 ms, rebote 0. */
    val fastSpring = springFor(250, 0f)

    /** Contenido que se mueve/redimensiona: filas, paneles, selección. 350 ms, rebote 0. */
    val standardSpring = springFor(350, 0f)

    /** Superficies de pantalla completa (jugador). 500 ms, rebote 0. */
    val slowSpring = springFor(500, 0f)

    /** Control con sensación física (interruptor). 350 ms, rebote 0.15. */
    val snappySpring = springFor(350, 0.15f)

    /** Selección que viaja (píldora de pestañas, segmentado). 480 ms, rebote 0.15. */
    val carrySpring = springFor(480, 0.15f)

    /** Superficie arrastrada que se cierra (aterrizaje del reproductor). 500 ms, rebote 0.22. */
    val landingSpring = springFor(500, 0.22f)

    /** Variante IntOffset del muelle lento, para slideInVertically. */
    val slowSpringOffset: SpringSpec<IntOffset> =
        spring(dampingRatio = 1f, stiffness = stiffnessFor(500))

    /** Pulsación de vidrio (hinchazón + rebote elástico). 300 ms, rebote 0.25. */
    val glassPressSpring = springFor(300, 0.25f)

    /** Pliegue de la barra inferior y menús que se vierten; sobrepaso ~2%. 480 ms, rebote 0.22. */
    val glassMorphSpring = springFor(480, 0.22f)

    /** Opacidad/color de controles pequeños. 150 ms, rebote 0. */
    val effectsFastSpring = springFor(150, 0f)

    /** Opacidad/color de contenido. 250 ms, rebote 0. */
    val effectsSpring = springFor(250, 0f)

    /** Duraciones sueltas que Mornye usa en tween (no en muelle). */
    const val MENU_CLOSE_MS = 240
    const val SHEET_EXIT_MS = 250
    const val PAGE_TRANSITION_MS = 350
    const val PAGE_TRANSITION_REVERSE_MS = 200
    const val LYRICS_OPTIONS_HIDE_MS = 5000L
}

/** Tokens del vidrio de Mornye (mornye_chrome.dart, §2.2/§6.4). */
object MornyeGlassTokens {
    /** Radio de paneles, barra de navegación y mini reproductor. */
    val panelRadiusDp = 32
    /** Radio del círculo compacto de la barra colapsada. */
    val compactCircleRadiusDp = 26
    /** Radio de las tarjetas de Top Picks. */
    val topPickRadiusDp = 12
    /** Radio de las portadas de estantería y Quick play. */
    val shelfRadiusDp = 10
    /** Radio superior de las hojas. */
    val sheetRadiusDp = 32
    /** Radio de los chips. */
    val chipRadiusDp = 24

    /** Opacidad del tinte de navegación: oscuro 0.36 / claro 0.49. */
    fun navigationTintOpacity(isDark: Boolean): Float = if (isDark) 0.36f else 0.49f

    /** Opacidad del tinte de chrome/mini reproductor: oscuro 0.60 / claro 0.70. */
    fun chromeTintOpacity(isDark: Boolean): Float = if (isDark) 0.60f else 0.70f

    /** Con color de portada: navegación 0.24, chrome 0.36. */
    fun navigationTintOpacityWithCover(isDark: Boolean): Float = 0.24f
    fun chromeTintOpacityWithCover(isDark: Boolean): Float = 0.36f

    /** Opacidad del tinte de panel: 0.60 (fuerte 0.80). */
    const val PANEL_TINT = 0.60f
    const val PANEL_TINT_STRONG = 0.80f

    /** Claridad del vidrio por defecto (0–1). */
    const val DEFAULT_CLARITY = 0.75f

    /** Umbral de scroll para plegar/desplegar la barra inferior. */
    val collapseThresholdDp = 28

    /** Tamaño del círculo compacto de la barra colapsada. */
    val compactCircleDp = 52

    /** Márgenes de la barra flotante: 20 lateral / 8 inferior. */
    val barSideMarginDp = 20
    val barBottomMarginDp = 8

    /** Icono de pestaña 25 dp, etiqueta 11 dp peso 600, altura mín. 54. */
    val tabIconDp = 25
    val tabLabelSp = 11
    val tabMinHeightDp = 54

    /** Mini reproductor: alto 48, portada 38, radio 12, padding 12/8 (compacto 8/8, gap 8). */
    val miniHeightDp = 48
    val miniCoverDp = 38
    val miniCoverRadiusDp = 12
}

/**
 * Respuesta al presionar, estilo MornyeGlassPress
 * (mornye_glass_press.dart): el control se encoge un poco mientras
 * el dedo está apoyado y vuelve con el muelle de vidrio (300 ms,
 * rebote 0.25). Solo escala en la capa de dibujo: no recompone el
 * contenido ni re-graba el vidrio, así que no traba el scroll ni la
 * carga. Para controles sobre vidrio va DESPUÉS del clickable (el
 * clickable necesita su propio interactionSource para que el
 * pressed se vea).
 *
 * Uso: `Modifier.mornyePress()` en botones, tarjetas y filas. El
 * [interactionSource] debe ser EL MISMO que usa el clickable del
 * control, si no el pressed no se entera.
 */
@Composable
fun Modifier.mornyePress(
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    pressedScale: Float = 0.96f,
    enabled: Boolean = true,
): Modifier {
    if (!enabled) return this
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = MornyeMotion.glassPressSpring,
        label = "mornyePress"
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
