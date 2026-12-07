package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Fondo mesh con la paleta de la portada (v1.8): técnica del
 * ArtworkMeshBackdrop de BitChord, reimplementada aquí (no es copia de
 * su archivo). La portada se promedia en una rejilla 6x6 — la fila 0 es
 * el borde inferior de la portada, para que el mesh empalme con ella —,
 * las filas de abajo se rotan con un desplazamiento cíclico, se
 * remuestrea a 32x32 con smoothstep y se le pasan 3 blur de caja
 * radio 1. El resultado se estira a pantalla completa con un velo
 * vertical negro encima. Sin portada (o mientras carga): #121212.
 *
 * El mesh es una imagen estática por rola: no se re-graba ni se
 * re-difumina en cada frame, así que el ticker de posición no lo toca.
 */
private const val MESH_GRID = 6
private const val MESH_TEX = 32
private const val MESH_BLUR_PASSES = 3
private val MESH_FALLBACK_COLOR = Color(0xFF121212)

/** Mesh de la portada (caché de 8 rolas), o null si no hay portada. */
@Composable
fun rememberArtworkMesh(thumbnailUrl: String?): ImageBitmap? {
    val context = LocalContext.current
    var mesh by remember { mutableStateOf<ImageBitmap?>(null) }
    val cache = remember {
        object : LinkedHashMap<String, ImageBitmap>(8, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, ImageBitmap>
            ): Boolean = size > 8
        }
    }
    LaunchedEffect(thumbnailUrl) {
        if (thumbnailUrl.isNullOrBlank()) {
            mesh = null
            return@LaunchedEffect
        }
        cache[thumbnailUrl]?.let {
            mesh = it
            return@LaunchedEffect
        }
        val bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(thumbnailUrl)
                    .size(120)
                    .allowHardware(false)
                    .build()
                val result = context.imageLoader.execute(request)
                val drawable = (result as? SuccessResult)?.drawable
                (drawable as? BitmapDrawable)?.bitmap
                    ?: drawable?.toBitmap(120, 120)
            }.getOrNull()
        }
        if (bitmap != null) {
            val built = withContext(Dispatchers.Default) { buildMeshBitmap(bitmap) }
            cache[thumbnailUrl] = built
            mesh = built
        } else {
            mesh = null
        }
    }
    return mesh
}

/**
 * Fondo mesh a sangre completa. Encima de [seamY] (el borde inferior de
 * la portada, en píxeles del Canvas) se sostiene la primera fila del
 * mesh; debajo, el mesh completo. Luego el velo negro vertical.
 */
@Composable
fun ArtworkMeshBackdrop(
    mesh: ImageBitmap?,
    seamY: Float,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.background(MESH_FALLBACK_COLOR)) {
        if (mesh != null) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width.roundToInt().coerceAtLeast(1)
                val h = size.height.roundToInt().coerceAtLeast(1)
                val seam = seamY.roundToInt().coerceIn(0, h)
                if (seam > 0) {
                    drawImage(
                        image = mesh,
                        srcOffset = IntOffset(0, 0),
                        srcSize = IntSize(mesh.width, 1),
                        dstOffset = IntOffset(0, 0),
                        dstSize = IntSize(w, seam),
                        filterQuality = FilterQuality.Low
                    )
                }
                drawImage(
                    image = mesh,
                    dstOffset = IntOffset(0, seam),
                    dstSize = IntSize(w, (h - seam).coerceAtLeast(1)),
                    filterQuality = FilterQuality.Low
                )
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.06f),
                        1f to Color.Black.copy(alpha = 0.30f)
                    ),
                    size = size
                )
            }
        }
    }
}

private fun buildMeshBitmap(source: Bitmap): ImageBitmap {
    val w = source.width.coerceAtLeast(1)
    val h = source.height.coerceAtLeast(1)
    // 1) Rejilla 6x6 de colores medios. gy 0 = borde inferior de la
    // portada (para empalmar con ella en la costura).
    val grid = Array(MESH_GRID) { FloatArray(MESH_GRID * 3) }
    for (gy in 0 until MESH_GRID) {
        for (gx in 0 until MESH_GRID) {
            val x0 = gx * w / MESH_GRID
            val x1 = ((gx + 1) * w / MESH_GRID).coerceAtLeast(x0 + 1)
            val y0 = (MESH_GRID - 1 - gy) * h / MESH_GRID
            val y1 = ((MESH_GRID - gy) * h / MESH_GRID).coerceAtLeast(y0 + 1)
            var r = 0L
            var g = 0L
            var b = 0L
            var n = 0L
            var y = y0
            while (y < y1) {
                var x = x0
                while (x < x1) {
                    val px = source.getPixel(x.coerceIn(0, w - 1), y.coerceIn(0, h - 1))
                    r += android.graphics.Color.red(px)
                    g += android.graphics.Color.green(px)
                    b += android.graphics.Color.blue(px)
                    n++
                    x += 2
                }
                y += 2
            }
            if (n == 0L) n = 1
            grid[gy][gx * 3] = r / n.toFloat()
            grid[gy][gx * 3 + 1] = g / n.toFloat()
            grid[gy][gx * 3 + 2] = b / n.toFloat()
        }
    }
    // 2) Rotación cíclica de las filas: cada fila se desplaza tantas
    // celdas como su índice, para que los colores fluyan en diagonal
    // en vez de repetirse en vertical.
    val rotated = Array(MESH_GRID) { FloatArray(MESH_GRID * 3) }
    for (gy in 0 until MESH_GRID) {
        for (gx in 0 until MESH_GRID) {
            val srcGx = (gx + gy) % MESH_GRID
            rotated[gy][gx * 3] = grid[gy][srcGx * 3]
            rotated[gy][gx * 3 + 1] = grid[gy][srcGx * 3 + 1]
            rotated[gy][gx * 3 + 2] = grid[gy][srcGx * 3 + 2]
        }
    }
    // 3) Remuestreo a 32x32 con interpolación bilineal y smoothstep.
    val tex = Array(MESH_TEX * MESH_TEX) { FloatArray(3) }
    for (oy in 0 until MESH_TEX) {
        for (ox in 0 until MESH_TEX) {
            val u = ox / (MESH_TEX - 1f) * (MESH_GRID - 1)
            val v = oy / (MESH_TEX - 1f) * (MESH_GRID - 1)
            val x0 = u.toInt().coerceIn(0, MESH_GRID - 2)
            val y0 = v.toInt().coerceIn(0, MESH_GRID - 2)
            val fx = smoothstep(u - x0)
            val fy = smoothstep(v - y0)
            for (c in 0 until 3) {
                val top = lerp(
                    rotated[y0][x0 * 3 + c],
                    rotated[y0][(x0 + 1) * 3 + c],
                    fx
                )
                val bottom = lerp(
                    rotated[y0 + 1][x0 * 3 + c],
                    rotated[y0 + 1][(x0 + 1) * 3 + c],
                    fx
                )
                tex[oy * MESH_TEX + ox][c] = lerp(top, bottom, fy)
            }
        }
    }
    // 4) 3 blur de caja radio 1 (separables, horizontal + vertical).
    repeat(MESH_BLUR_PASSES) {
        boxBlur(tex, horizontal = true)
        boxBlur(tex, horizontal = false)
    }
    // 5) A Bitmap.
    val out = Bitmap.createBitmap(MESH_TEX, MESH_TEX, Bitmap.Config.ARGB_8888)
    for (oy in 0 until MESH_TEX) {
        for (ox in 0 until MESH_TEX) {
            val px = tex[oy * MESH_TEX + ox]
            out.setPixel(
                ox,
                oy,
                android.graphics.Color.argb(
                    255,
                    px[0].roundToInt().coerceIn(0, 255),
                    px[1].roundToInt().coerceIn(0, 255),
                    px[2].roundToInt().coerceIn(0, 255)
                )
            )
        }
    }
    return out.asImageBitmap()
}

private fun smoothstep(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private fun boxBlur(tex: Array<FloatArray>, horizontal: Boolean) {
    val n = MESH_TEX
    val tmp = Array(n * n) { FloatArray(3) }
    for (y in 0 until n) {
        for (x in 0 until n) {
            for (c in 0 until 3) {
                var sum = 0f
                var count = 0
                for (d in -1..1) {
                    val nx = if (horizontal) (x + d).coerceIn(0, n - 1) else x
                    val ny = if (horizontal) y else (y + d).coerceIn(0, n - 1)
                    sum += tex[ny * n + nx][c]
                    count++
                }
                tmp[y * n + x][c] = sum / count
            }
        }
    }
    for (i in tex.indices) tex[i] = tmp[i]
}
