package com.example.ui.components

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.example.ui.backdrop.Backdrop
import com.example.ui.backdrop.BackdropEffectScope
import com.example.ui.backdrop.backdrops.LayerBackdrop
import com.example.ui.backdrop.backdrops.layerBackdrop
import com.example.ui.backdrop.backdrops.rememberLayerBackdrop
import com.example.ui.backdrop.drawBackdrop
import com.example.ui.backdrop.effects.blur
import com.example.ui.backdrop.effects.colorControls
import com.example.ui.backdrop.effects.lens
import com.example.ui.backdrop.highlight.Highlight
import com.example.ui.backdrop.highlight.HighlightElement
import com.example.ui.backdrop.highlight.HighlightStyle
import com.example.ui.backdrop.internal.ShapeProvider
import com.example.ui.backdrop.shadow.InnerShadow
import com.example.ui.backdrop.shadow.Shadow

// Vidrio líquido estilo BitChord / Apple Music, implementación propia
// sobre la librería de backdrop de Kyant0 (Apache-2.0, vendoreada en
// ui/backdrop). El contenido de la pantalla se graba una vez en una
// capa (rememberAppBackdrop + layerBackdrop) y cada superficie de
// vidrio vuelve a dibujar su rebanada de ahí con blur + lente + tinte.
// El vidrio NUNCA va dentro de lo que difumina (sería un bucle) — las
// superficies son hermanas del contenido, dibujadas después de él.
//
// (v1.12.0) Los PRESETS son los de Mornye (LGPL-3.0-only, Copyright
// 2026 zarzet, mornyeapp/Mornye): tintes, saturación, frost,
// thickness y brillo de borde (ver MORNYE_* abajo). La refracción
// paraxial de Mornye (displacement = -(n-1)*normalLen*baseHeight,
// baseHeight = thickness×8) se aproxima con la lente de Kyant:
// altura y desplazamiento = thickness × 0.5. El blur 0.6 de Mornye
// es un factor de su shader; aquí equivale al blur de 8 dp del
// backdrop (misma lectura visual). Atribución completa en NOTICE.
//
// MODO SEGURO (el A07 es gama baja): sin RenderEffect (API < 31) o
// sin backdrop, la superficie cae a un fondo sólido — nunca crashear.
// Pocas superficies de vidrio (barra, pastilla, mini reproductor,
// hoja de descarga, reproductor completo) para no cargar el GPU.

/** El contenido de la app que las superficies de vidrio muestrean.
 * Nulo donde no hay contenido que grabar (ShareOverlayActivity): el
 * vidrio cae ahí a fondo sólido. */
val LocalAppBackdrop = compositionLocalOf<Backdrop?> { null }

/**
 * El backdrop que un MENÚ muestrea (v1.11.0, punto 8).
 *
 * Diagnóstico: `menuFrost`/`liquidGlass` muestreaban siempre
 * [LocalAppBackdrop], que solo graba el subárbol del `Scaffold` de
 * MainActivity (páginas del NavHost + barra + mini reproductor). Las
 * pantallas compuestas como hermanas del Scaffold — el reproductor
 * completo, el detalle de lista y la futura pantalla de artista —
 * NO están en esa grabación, así que un menú abierto dentro de
 * ellas reflejaba la página de atrás (Explorar/Búsqueda) en vez de
 * la pantalla que lo abrió. No es un problema de componer el menú
 * "a nivel raíz": la hoja de descarga, compuesta también a nivel
 * raíz, refleja bien porque lo que debe reflejar (la página) sí
 * está en el backdrop de app. Un menú refleja exactamente los
 * píxeles que hay dentro del layer que muestrea — nada más.
 *
 * Mecanismo (sin tocar el backdrop vendoreado): la pantalla que
 * tiene el menú graba SU propio contenido en un [LayerBackdrop]
 * propio ([rememberLocalBackdrop] + [Modifier.localBackdrop]) y lo
 * provee aquí; [menuFrost] lo prefiere sobre [LocalAppBackdrop].
 * Nulo por defecto: sin proveedor, el menú sigue muestreando el
 * backdrop de app como antes. Ver la REGLA DE COLOCACIÓN en
 * [Modifier.localBackdrop].
 */
val LocalMenuBackdrop = compositionLocalOf<Backdrop?> { null }

/** Si el vidrio líquido está prendido (siempre, en esta app). */
val LocalLiquidGlassEnabled = staticCompositionLocalOf { true }

/**
 * Modo de vidrio de la app (v1.8, como el glassPerformance /
 * reduceDynamicBlur de BitChord):
 * - FULL: vidrio completo (blur + lente) en barra, pastilla y mini
 *   reproductor. Es el modo normal.
 * - FROST: mientras se desplaza una lista — sin lente, solo esmerilado
 *   16dp @ 0.25 (el camino barato de `frost`), para no re-grabar el
 *   backdrop ni re-renderizar la lente en cada frame del scroll.
 * - OFF: interruptor de Ajustes — superficies en sólido, sin vidrio.
 * - SAFE (v1.12.0 fix6): vidrio SEGURO — blur por RenderEffect +
 *   tinte, SIN RuntimeShader AGSL de lente/dispersión ni de
 *   highlight. El vidrio completo mataba al RenderThread del A07 al
 *   prenderse (muerte nativa sin stacktrace, crash_plain.log ni
 *   existe); este modo discrimina si el asesino es el shader AGSL.
 *   Se prende tras el primer frame y tapa FULL/FROST mientras dure
 *   el diagnóstico; OFF del usuario se respeta.
 * MainActivity lo calcula (OFF del usuario, FROST al desplazar) y lo
 * provee a toda la app.
 */
enum class GlassMode { FULL, FROST, OFF, SAFE }

val LocalGlassMode = compositionLocalOf { GlassMode.FULL }

/**
 * Donde una superficie de vidrio también exporta el vidrio que dibuja
 * (su rebanada ya difuminada y teñida, sin borde ni sombra) para que
 * una lente encima refracte ESA superficie en vez de la página de
 * atrás. La pastilla de selección de la barra es la única lectora.
 */
internal val LocalGlassExport = compositionLocalOf<LayerBackdrop?> { null }

/**
 * El blur necesita RenderEffect sobre RenderNode, disponible desde
 * Android 12 (API 31). El A07 es Android 13, así que sí lo tiene.
 */
fun isGlassSupported(sdkInt: Int = Build.VERSION.SDK_INT): Boolean = sdkInt >= Build.VERSION_CODES.S

/**
 * Presets de vidrio de Mornye (LGPL-3.0-only, mornyeapp/Mornye):
 * tinte claro 0x87F8F8F8, oscuro 0x1FFFFFFF (el alfa YA es la
 * opacidad: 0x87 ≈ 0.53 en claro, 0x1F ≈ 0.12 en oscuro, con
 * bodyShade 0.55 en oscuro); saturación 2.1 en claro / 1.4 en
 * oscuro; frost 8; thickness 32 (la lente es thickness × 0.5);
 * n = 1.24. Los valores viejos de BitChord (blur 8, lente 24 dp,
 * tinte 0.4) se reemplazan por estos.
 */
private const val MORNYE_TINT_LIGHT = 0x87F8F8F8
private const val MORNYE_TINT_DARK = 0x1FFFFFFF
private const val MORNYE_SATURATION_LIGHT = 2.1f
private const val MORNYE_SATURATION_DARK = 1.4f
private const val MORNYE_FROST_DP = 8f
private const val MORNYE_THICKNESS_DP = 32f
private const val MORNYE_LENS_FACTOR = 0.5f
private const val BLUR_RADIUS_DP = 8f

/**
 * Fracción de resolución a la que el vidrio graba y procesa su
 * backdrop: un tercio. Nueve veces menos píxeles por la matriz de
 * color, el blur y el shader de lente; el blur esconde el reescalado.
 */
private const val GLASS_RESOLUTION_SCALE = 0.33f

/**
 * Sin lente que doble lo de atrás, el esmerilado solo tiene que romper
 * el texto de la página: el radio es el frost de Mornye (8 dp) y una
 * grabación aún menor.
 */
private const val FROST_BLUR_RADIUS_DP = MORNYE_FROST_DP
private const val FROST_RESOLUTION_SCALE = 0.25f

/** El filete de 0.5dp del borde de cada superficie. */
val GLASS_EDGE_WIDTH = 0.5.dp
/** Color de borde viejo (uniforme blanco 10%): lo reemplaza el
 * degradado vertical de Mornye (mornyeRimBrush). Se conserva por
 * compatibilidad, sin uso. */
@Deprecated("Usar mornyeRimBrush()")
val GLASS_EDGE_COLOR = Color.White.copy(alpha = 0.10f)

/**
 * Brillo de borde de Mornye: degradado vertical con paradas
 * [0, 0.14, 0.5, 0.86, 1] y alfas 0x40 / 0x0d / negro 0x0a / 0x0d /
 * 0x26 — luz arriba, sombra suave al centro, luz abajo. [amount]
 * anima el borde al cambiar el modo de vidrio (FULL 1 → FROST 0.6).
 */
fun mornyeRimBrush(amount: Float = 1f): Brush = Brush.verticalGradient(
    0.00f to Color.White.copy(alpha = 0.25f * amount),
    0.14f to Color.White.copy(alpha = 0.05f * amount),
    0.50f to Color.Black.copy(alpha = 0.04f * amount),
    0.86f to Color.White.copy(alpha = 0.05f * amount),
    1.00f to Color.White.copy(alpha = 0.15f * amount)
)

/**
 * Color del contenido sobre una superficie de vidrio. El vidrio muestra
 * lo que hay detrás y no el color de superficie del tema, así que solo
 * el negro o blanco puros se sostienen contra cualquier fondo.
 */
@Composable
fun glassContentColor(): Color =
    if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) Color.Black else Color.White

/**
 * Color del indicador de la pestaña activa sobre vidrio: blanco en
 * ambos temas (50% en claro, 14% en oscuro — un levantamiento sutil
 * sobre el vidrio oscuro, no un hueco).
 */
@Composable
fun glassIndicatorColor(): Color =
    if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) {
        Color.White.copy(alpha = 0.5f)
    } else {
        Color.White.copy(alpha = 0.14f)
    }

/**
 * El backdrop de la app: graba el contenido con el fondo de la ventana
 * como base (sin él, la grabación es transparente donde la página no
 * pinta nada y el vidrio no tendría nada que difuminar ahí).
 */
@Composable
fun rememberAppBackdrop(): LayerBackdrop {
    val windowBackground = MaterialTheme.colorScheme.background
    val paintBackdrop: ContentDrawScope.() -> Unit = remember(windowBackground) {
        {
            drawRect(windowBackground)
            drawContent()
        }
    }
    return rememberLayerBackdrop(onDraw = paintBackdrop)
}

/**
 * El backdrop propio de UNA pantalla, para que sus menús la
 * reflejen a ella y no a la página de atrás (v1.11.0, punto 8).
 * Es un [LayerBackdrop] del backdrop vendoreado, vivo solo
 * mientras la pantalla está compuesta.
 */
@Composable
fun rememberLocalBackdrop(): LayerBackdrop = rememberLayerBackdrop()

/**
 * Graba el contenido de este nodo en [backdrop] para que un menú
 * dentro de la misma pantalla lo muestree. Envoltorio con nombre
 * claro del `layerBackdrop` vendoreado (mismo mecanismo que el
 * backdrop de app del `Scaffold`).
 *
 * REGLA DE COLOCACIÓN (la deben seguir el agente del artista y el
 * del reproductor): en la raíz de la pantalla que tiene el menú:
 *
 * ```
 * val screenBackdrop = rememberLocalBackdrop()
 * CompositionLocalProvider(LocalMenuBackdrop provides screenBackdrop) {
 *     Box(Modifier.fillMaxSize()) {
 *         // SOLO el contenido de la pantalla (portada, título,
 *         // listas, controles): lo que el menú debe reflejar.
 *         Box(Modifier.fillMaxSize().localBackdrop(screenBackdrop)) {
 *             ContenidoDeLaPantalla()
 *         }
 *         // El scrim y el menú van AQUÍ, como hermanos DESPUÉS del
 *         // contenido grabado y DENTRO del provider — nunca dentro
 *         // del Box con localBackdrop ni fuera del provider:
 *         // dentro de la grabación el menú se muestrearía a sí
 *         // mismo (su propio frame anterior, re-difuminado);
 *         // fuera del provider caería al backdrop de app y
 *         // reflejaría la página de atrás.
 *         if (menuAbierto) { Scrim(); MenuConMenuFrost() }
 *     }
 * }
 * ```
 *
 * La hoja de descarga (`ExpressiveFormatMenuOverlay`) NO sigue
 * esta regla a propósito: se compone a nivel raíz en MainActivity
 * y debe reflejar la página que hay detrás de la hoja, así que
 * sigue muestreando [LocalAppBackdrop] como antes.
 *
 * Coste: una grabación extra a pantalla completa mientras la
 * pantalla está abierta (la misma clase de coste que el backdrop
 * de app, que ya re-graba cada frame). No usar en pantallas que
 * vivan siempre compuestas.
 */
fun Modifier.localBackdrop(backdrop: LayerBackdrop): Modifier =
    layerBackdrop(backdrop)

/**
 * Una superficie de vidrio líquido que muestrea [LocalAppBackdrop]:
 * vibrancia, blur y refracción de lente, y encima un tinte de
 * superficie según el tema. Con [frost] = true no hay lente (solo
 * esmerilado, más barato: para superficies grandes como el
 * reproductor completo). Sin soporte de blur cae a un fondo sólido.
 *
 * [shape] tiene que ser [CornerBasedShape]: el efecto de lente no
 * acepta otra forma (por eso la barra y las píldoras usan
 * RoundedCornerShape(percent = 50) y nunca CircleShape).
 *
 * [backdrop]: layer que se muestrea. Nulo = [LocalAppBackdrop] (lo
 * de siempre: barra, pastilla, mini reproductor y hoja de descarga).
 * Pasar el backdrop propio de la pantalla SOLO para controles que
 * viven dentro de esa pantalla y deben reflejarla a ella (p. ej.
 * [glassCircleButton]); las superficies de la app NO lo pasan, y
 * [menuFrost] resuelve el suyo solo vía [LocalMenuBackdrop].
 */
@Composable
fun Modifier.liquidGlass(
    shape: CornerBasedShape,
    /** Se dibuja sobre el vidrio en lugar del tinte por defecto. */
    surfaceTint: Color? = null,
    /** Esmerilado sin lente (superficies grandes / gama baja). */
    frost: Boolean = false,
    /** Layer que se muestrea; nulo = el backdrop de app. */
    backdrop: Backdrop? = null,
): Modifier {
    // OFF (interruptor de Ajustes): sólido, sin vidrio. FROST
    // (desplazando una lista): sin lente, solo esmerilado 8dp @ 0.25.
    // SAFE (v1.12.0 fix6): como FROST (sin lente) y además SIN el
    // highlight AGSL de drawBackdrop (ver rememberedHighlight).
    val glassMode = LocalGlassMode.current
    val effectiveFrost = frost || glassMode == GlassMode.FROST ||
        glassMode == GlassMode.SAFE
    // (v1.12.0) Animación del vidrio: al cambiar el modo, el tinte
    // y el borde se funden en 250 ms (FULL 1 → FROST 0.6). Solo se
    // anima la superficie (un drawRect barato): el blur y la lente
    // cambian de golpe como antes, para no reconstruir el
    // RenderEffect en cada frame del scroll.
    val modeAmount by animateFloatAsState(
        targetValue = when (glassMode) {
            GlassMode.FULL -> 1f
            GlassMode.FROST -> 0.6f
            GlassMode.SAFE -> 0.6f
            GlassMode.OFF -> 0f
        },
        animationSpec = tween(250),
        label = "glassModeAmount"
    )
    val density = LocalDensity.current
    val resolutionScale = if (effectiveFrost) FROST_RESOLUTION_SCALE else GLASS_RESOLUTION_SCALE
    val blurRadiusDp = if (effectiveFrost) FROST_BLUR_RADIUS_DP else BLUR_RADIUS_DP
    val blurPx = with(density) { blurRadiusDp.dp.toPx() } * resolutionScale
    val lensHeightPx = with(density) {
        (MORNYE_LENS_FACTOR * MORNYE_THICKNESS_DP).dp.toPx()
    } * resolutionScale
    val lensAmountPx = with(density) {
        (MORNYE_LENS_FACTOR * MORNYE_THICKNESS_DP).dp.toPx()
    } * resolutionScale
    val isLight = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val themeTint = if (isLight) Color(MORNYE_TINT_LIGHT) else Color(MORNYE_TINT_DARK)
    val saturation = if (isLight) MORNYE_SATURATION_LIGHT else MORNYE_SATURATION_DARK
    val surfaceTintColor = (surfaceTint ?: themeTint).copy(
        alpha = (surfaceTint?.alpha ?: themeTint.alpha) * (0.4f + 0.6f * modeAmount)
    )
    // (v1.11.0, punto 9): las lambdas que se pasan a drawBackdrop se
    // recuerdan por sus entradas reales y se calculan ANTES de los
    // retornos tempranos (si no, el remember quedaría condicional).
    // Antes eran lambdas nuevas en cada recomposición y el
    // DrawBackdropElement las veía distintas, así que update()
    // invalidaba la caché de dibujo y reconstruía el RenderEffect
    // en cada frame — la pastilla se veía plana mientras se
    // arrastraba hasta soltarla.
    val rememberedShape = remember(shape) { { shape } }
    val rememberedEffects: BackdropEffectScope.() -> Unit =
        remember(blurPx, lensHeightPx, lensAmountPx, effectiveFrost, saturation) {
            {
                colorControls(saturation = saturation)
                blur(blurPx)
                if (!effectiveFrost && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    lens(
                        refractionHeight = lensHeightPx,
                        refractionAmount = lensAmountPx,
                        depthEffect = true,
                        // Sin aberración cromática aquí: es el shader más
                        // caro y la barra/mini reproductor se mueven en cada
                        // frame del scroll. Queda solo en la pastilla.
                        chromaticAberration = false,
                    )
                }
            }
        }
    val rememberedSurface: DrawScope.() -> Unit = remember(surfaceTintColor) {
        { drawRect(color = surfaceTintColor, size = size) }
    }
    // (v1.12.0 fix6) SAFE: sin highlight AGSL. drawBackdrop añade
    // por defecto un HighlightElement (su shader de brillo
    // DefaultHighlightShaderString se crea en HighlightNode al
    // dibujar); en SAFE la lambda devuelve null y el nodo solo
    // dibuja el contenido, sin crear ningún RuntimeShader. La
    // sombra por defecto se conserva: ShadowElement es solo blur
    // de framework, sin AGSL. Se recuerda por el modo (v1.11.0,
    // punto 9: lambdas nuevas en cada recomposición invalidan la
    // caché de dibujo).
    val rememberedHighlight: () -> Highlight? = remember(glassMode) {
        { if (glassMode == GlassMode.SAFE) null else Highlight.Default }
    }
    if (!LocalLiquidGlassEnabled.current || !isGlassSupported() || glassMode == GlassMode.OFF) {
        return background(MaterialTheme.colorScheme.surface, shape)
            .border(GLASS_EDGE_WIDTH, mornyeRimBrush(), shape)
    }
    val sampledBackdrop = backdrop ?: LocalAppBackdrop.current
        ?: return background(MaterialTheme.colorScheme.surface, shape)
            .border(GLASS_EDGE_WIDTH, mornyeRimBrush(), shape)
    val exportedBackdrop = LocalGlassExport.current

    return drawBackdrop(
        backdrop = sampledBackdrop,
        shape = rememberedShape,
        effects = rememberedEffects,
        highlight = rememberedHighlight,
        onDrawSurface = rememberedSurface,
        exportedBackdrop = exportedBackdrop,
        backdropScale = resolutionScale,
    )
}

/**
 * Frost de MENÚ estilo iOS (v1.10.3, punto 6, como el menuBackdropFrost
 * de BitChord): el material de los popovers ⋯/contextuales, distinto del
 * liquidGlass general. Blur 24dp (muestreado a 0.25), saturación 1.8×,
 * slab #1C1C1E alpha 0.60 en oscuro (#F6F6F7 alpha 0.72 en claro),
 * filete 0.5dp y sombra 24dp negra 0.30. Sin lente ni highlight: el
 * menú es una losa esmerilada, no una lente. Sin vidrio (OFF, sin
 * soporte o sin backdrop) cae a la losa sólida con el mismo filete y
 * sombra — nunca crashear.
 *
 * (v1.11.0, punto 8) Qué refleja: [backdrop] explícito si se pasa;
 * si no, [LocalMenuBackdrop] si la pantalla que contiene el menú lo
 * provee (su propio contenido, grabado con [Modifier.localBackdrop]);
 * si no, [LocalAppBackdrop] (las páginas del NavHost). Un menú
 * dentro del reproductor o del artista refleja su pantalla SOLO si
 * esa pantalla se graba y se provee — ver la REGLA DE COLOCACIÓN
 * en [Modifier.localBackdrop]. Sin proveedor, el comportamiento es
 * el de siempre (refleja la página de atrás).
 */
@Composable
fun Modifier.menuFrost(
    shape: CornerBasedShape,
    /** Layer que se muestrea; nulo = LocalMenuBackdrop, si no app. */
    backdrop: Backdrop? = null,
): Modifier {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    // (v1.12.0) Losa de menú con el tinte de panel de Mornye (0.60
    // en ambos temas) y su saturación (2.1 claro / 1.4 oscuro).
    val fill = if (dark) Color(0xFF1C1C1E).copy(alpha = 0.60f)
        else Color(0xFFF6F6F7).copy(alpha = 0.60f)
    val solid = if (dark) Color(0xFF1C1C1E) else Color(0xFFF6F6F7)
    val rim = mornyeRimBrush()
    val shadowed: Modifier = shadow(
        elevation = 24.dp,
        shape = shape,
        ambientColor = Color.Black.copy(alpha = 0.30f),
        spotColor = Color.Black.copy(alpha = 0.30f)
    )
    // (v1.11.0, punto 9): mismas lambdas recordadas que en
    // liquidGlass, por el mismo motivo (ver arriba).
    val density = LocalDensity.current
    val blurPx = with(density) { 24.dp.toPx() } * 0.25f
    val rememberedShape = remember(shape) { { shape } }
    val menuSaturation = if (dark) MORNYE_SATURATION_DARK else MORNYE_SATURATION_LIGHT
    val rememberedEffects: BackdropEffectScope.() -> Unit =
        remember(blurPx, menuSaturation) {
            {
                colorControls(saturation = menuSaturation)
                blur(blurPx)
            }
        }
    val rememberedSurface: DrawScope.() -> Unit = remember(fill) {
        { drawRect(fill) }
    }
    if (!LocalLiquidGlassEnabled.current || !isGlassSupported() ||
        LocalGlassMode.current == GlassMode.OFF
    ) {
        return shadowed.background(solid, shape).border(0.5.dp, rim, shape)
    }
    val sampledBackdrop = backdrop ?: LocalMenuBackdrop.current ?: LocalAppBackdrop.current
        ?: return shadowed.background(solid, shape).border(0.5.dp, rim, shape)
    return shadowed.drawBackdrop(
        backdrop = sampledBackdrop,
        shape = rememberedShape,
        effects = rememberedEffects,
        highlight = null,
        shadow = null,
        onDrawSurface = rememberedSurface,
        backdropScale = 0.25f,
    ).border(0.5.dp, rim, shape)
}

/**
 * Vidrio ligero: mismo tinte translúcido, highlight direccional y
 * filete que [liquidGlass], pero sin captura de backdrop, blur ni
 * lente. Para controles sobre un fondo estable.
 *
 * (v1.11.0) Con el vidrio en OFF (interruptor de Ajustes) cae al
 * sólido [fallbackColor], como el resto de superficies: antes solo
 * miraba enabled/soporte y en OFF quedaba translúcido.
 */
@Composable
fun Modifier.lightweightLiquidGlass(
    shape: CornerBasedShape,
    fallbackColor: Color,
): Modifier {
    val mode = LocalGlassMode.current
    if (mode == GlassMode.OFF) {
        return background(fallbackColor, shape)
    }
    val useGlass = LocalLiquidGlassEnabled.current && isGlassSupported()
    val glassTint = if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) {
        Color(MORNYE_TINT_LIGHT)
    } else {
        Color(MORNYE_TINT_DARK)
    }
    val shapeProvider = ShapeProvider { shape }

    return clip(shape)
        .background(
            color = if (useGlass) glassTint else fallbackColor,
            shape = shape,
        )
        .then(
            // (v1.12.0 fix6) SAFE: sin HighlightElement — su shader
            // AGSL de brillo; solo tinte + filete.
            if (useGlass && mode != GlassMode.SAFE) {
                HighlightElement(
                    shapeProvider = shapeProvider,
                    highlight = { Highlight.Default },
                )
            } else {
                Modifier
            },
        )
        .border(GLASS_EDGE_WIDTH, mornyeRimBrush(), shape)
}

/**
 * Tarjeta con vidrio ligero (v1.10.2, punto 10a): el mismo sistema
 * de vidrio de la app (tinte translúcido + highlight + filete) pero
 * SIN captura de backdrop. Las tarjetas de Ajustes y Descargas viven
 * DENTRO del contenido que el backdrop graba, así que el liquidGlass
 * real se difuminaría a sí mismo (el vidrio nunca va dentro de lo
 * que difumina). Con el vidrio apagado en Ajustes (OFF) cae a la
 * Surface plana de antes.
 */
@Composable
fun Modifier.glassCard(
    shape: CornerBasedShape,
    fallbackColor: Color,
): Modifier {
    return if (LocalGlassMode.current == GlassMode.OFF) {
        background(fallbackColor, shape)
    } else {
        lightweightLiquidGlass(shape, fallbackColor)
    }
}

/**
 * Solo el borde del vidrio — el highlight direccional — para un
 * control que conserva su propio relleno.
 */
@Composable
fun Modifier.liquidGlassRim(shape: CornerBasedShape): Modifier {
    // (v1.12.0 fix6) SAFE: sin HighlightElement (shader AGSL de
    // brillo); el control conserva su propio relleno y borde.
    if (!LocalLiquidGlassEnabled.current || !isGlassSupported() ||
        LocalGlassMode.current == GlassMode.SAFE
    ) return this
    val shapeProvider = remember(shape) { ShapeProvider { shape } }
    return then(
        HighlightElement(
            shapeProvider = shapeProvider,
            highlight = { Highlight.Default },
        ),
    )
}

/**
 * Botón circular de vidrio real (v1.11.0, punto 7): para la flecha
 * de regresar y los botones redondos de las pantallas de detalle /
 * artista. Muestrea lo que tiene directamente debajo — el backdrop
 * de la pantalla que lo contiene, no la página de atrás — con la
 * misma resolución que [menuFrost]: [backdrop] explícito, si no
 * [LocalMenuBackdrop], si no [LocalAppBackdrop]. Sin backdrop
 * (ShareOverlayActivity) cae a [lightweightLiquidGlass]; con el
 * vidrio en OFF cae al sólido de [liquidGlass]. Solo es el fondo:
 * el tamaño y el clic los pone quien lo usa:
 *
 * ```
 * Box(
 *     modifier = Modifier
 *         .size(40.dp)
 *         .glassCircleButton()
 *         .clickable { onBack() },
 *     contentAlignment = Alignment.Center
 * ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") }
 * ```
 *
 * La forma es [RoundedCornerShape](percent = 50), nunca CircleShape:
 * la lente no acepta otra forma (ver [liquidGlass]).
 */
@Composable
fun Modifier.glassCircleButton(
    /** Layer que se muestrea; nulo = LocalMenuBackdrop, si no app. */
    backdrop: Backdrop? = null,
    /** Relleno si no hay backdrop que muestrear. */
    fallbackColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
): Modifier {
    val shape = remember { RoundedCornerShape(percent = 50) }
    val sampledBackdrop = backdrop ?: LocalMenuBackdrop.current ?: LocalAppBackdrop.current
    return if (sampledBackdrop != null) {
        liquidGlass(shape = shape, backdrop = sampledBackdrop)
    } else {
        lightweightLiquidGlass(shape, fallbackColor)
    }
}

/**
 * La pastilla de selección de la barra inferior, como lente de vidrio
 * que viaja: mientras [material] sube de 0 a 1 la pastilla se vuelve
 * vidrio (lente + highlight + sombra) y su relleno plano se apaga; al
 * aterrizar vuelve a ser el relleno plano. [glassPresence] es cuánto
 * del vidrio queda visible. v1.7: lente al nivel del vidrio general de
 * BitChord (24dp de alto / 28dp de desplazamiento — el LENS_MAX_DP es
 * 48dp, el doble de los 12dp/14dp de la v1.6), highlight superior más
 * ancho y brillante + sombra interior para el efecto 3D, y sombra de
 * contacto más profunda. v1.8: SIN blur previo al lente (el blur antes
 * de refractar ablanda justo los bordes; la pastilla de BitChord no
 * tiene blur, solo lente). La pastilla es pequeña, así que todo esto
 * cuesta poco GPU.
 *
 * La pastilla refracta, de abajo a arriba: la página, el vidrio de la
 * barra ([barGlass]), el relleno y la fila de pestañas ([tabRow]).
 */
@Composable
fun Modifier.glassSelectionPill(
    fillColor: Color,
    barGlass: LayerBackdrop,
    tabRow: LayerBackdrop,
    /** 0 = relleno plano en reposo, 1 = vidrio levantado. */
    material: Float,
    /** 0 = sin vidrio visible, 1 = vidrio completo. */
    glassPresence: Float,
    frost: Boolean = false,
): Modifier {
    val shape = remember { androidx.compose.foundation.shape.RoundedCornerShape(percent = 50) }
    val page = LocalAppBackdrop.current
        ?: return background(fillColor, shape)
    // Modo FROST (desplazando una lista) u OFF (Ajustes): la pastilla
    // es un simple relleno, sin lente ni backdrop.
    if (LocalGlassMode.current != GlassMode.FULL) {
        return background(fillColor, shape)
    }
    val density = LocalDensity.current
    val backdrop = remember(page, barGlass, tabRow, fillColor, frost) {
        GlassPillBackdrop(page, barGlass, tabRow) {
            if (frost) fillColor
            else fillColor.copy(alpha = fillColor.alpha * (1f - material))
        }
    }
    val lensHeightPx = with(density) { PILL_LENS_HEIGHT_DP.dp.toPx() * glassPresence }
    val lensAmountPx = with(density) { PILL_LENS_AMOUNT_DP.dp.toPx() * material }
    return drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            // v1.8: SIN blur previo al lente — el blur antes de refractar
            // ablanda justo los bordes que la lente debería doblar (la
            // pastilla de BitChord no tiene blur, solo lente).
            if (!frost && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                lens(
                    refractionHeight = lensHeightPx,
                    refractionAmount = lensAmountPx,
                    depthEffect = true,
                    chromaticAberration = true,
                )
            }
        },
        highlight = {
            val alpha = material * rimOf(glassPresence)
            if (alpha > 0f) PillHighlight.copy(alpha = alpha) else null
        },
        shadow = {
            val alpha = material * rimOf(glassPresence)
            if (alpha > 0f) PillShadow.copy(alpha = alpha) else null
        },
        innerShadow = {
            val alpha = material * rimOf(glassPresence)
            if (alpha > 0f) PillInnerShadow.copy(alpha = alpha) else null
        },
    )
}

/** El borde y la sombra se van cuando el traspaso lleva 55%. */
private fun rimOf(presence: Float): Float = ((presence - 0.45f) / 0.55f).coerceIn(0f, 1f)

/**
 * Valores de la lente de la pastilla (v1.7, antes 12dp/14dp): la altura
 * es el nivel del vidrio general de BitChord (0.5 × LENS_MAX_DP 48dp) y
 * el desplazamiento un poco mayor, para que el lente doble el contenido
 * justo en el borde de la pastilla. Sin blur previo (v1.8).
 */
private const val PILL_LENS_HEIGHT_DP = 24f
private const val PILL_LENS_AMOUNT_DP = 28f

/** Highlight superior más marcado: trazo de 1dp (el doble del Default)
 * y luz blanca al 65% (Default: 50%) en el mismo ángulo de 45°. */
private val PillHighlight = Highlight(
    width = 1.dp,
    blurRadius = 0.5.dp,
    style = HighlightStyle.Default(color = Color.White.copy(alpha = 0.65f)),
)

/** Sombra interior: oscurece el borde de dentro y da el relieve 3D. */
private val PillInnerShadow = InnerShadow(
    radius = 8.dp,
    offset = DpOffset(0.dp, 2.dp),
    color = Color.Black.copy(alpha = 0.25f),
)

private val PillShadow = Shadow(
    radius = 16.dp,
    offset = DpOffset(0.dp, 3.dp),
    color = Color.Black.copy(alpha = 0.35f),
)

/** Lo que refracta la pastilla, de abajo a arriba: página, barra, relleno, pestañas. */
private class GlassPillBackdrop(
    private val page: Backdrop,
    private val bar: Backdrop,
    private val tabs: Backdrop,
    private val fill: () -> Color,
) : Backdrop {

    override val isCoordinatesDependent: Boolean = true

    override fun DrawScope.drawBackdrop(
        density: androidx.compose.ui.unit.Density,
        coordinates: androidx.compose.ui.layout.LayoutCoordinates?,
        layerBlock: (androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit)?,
    ) {
        with(page) { drawBackdrop(density, coordinates, layerBlock) }
        with(bar) { drawBackdrop(density, coordinates, layerBlock) }
        val color = fill()
        if (color.alpha > 0f) {
            // Más allá de cada borde: el área grabada incluye el
            // relleno de la lente.
            drawRect(
                color = color,
                topLeft = androidx.compose.ui.geometry.Offset(-size.width, -size.height),
                size = androidx.compose.ui.geometry.Size(size.width * 3, size.height * 3),
            )
        }
        with(tabs) { drawBackdrop(density, coordinates, layerBlock) }
    }
}
