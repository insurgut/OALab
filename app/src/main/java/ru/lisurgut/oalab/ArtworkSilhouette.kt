package ru.lisurgut.oalab

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlin.math.floor

internal class ArtworkShapes(shapes: List<RoundedPolygon>) {
    private val count = shapes.size
    private val morphs = shapes.mapIndexed { index, shape ->
        lazy { Morph(shape, shapes[(index + 1) % count]) }
    }

    fun morph(step: Int): Morph = morphs[Math.floorMod(step, count)].value
}

@Composable
internal fun ArtworkSilhouette(
    shapes: ArtworkShapes,
    phase: () -> Float,
    color: Color,
    modifier: Modifier
) {
    val outline = remember { Path() }
    Canvas(modifier) {
        val position = phase()
        val step = floor(position).toInt()
        outline.reset()
        var first = true
        shapes.morph(step).forEachCubic(position - step) { cubic ->
            if (first) {
                outline.moveTo(cubic.anchor0X * size.width, cubic.anchor0Y * size.height)
                first = false
            }
            outline.cubicTo(
                cubic.control0X * size.width, cubic.control0Y * size.height,
                cubic.control1X * size.width, cubic.control1Y * size.height,
                cubic.anchor1X * size.width, cubic.anchor1Y * size.height
            )
        }
        outline.close()
        drawPath(outline, color)
    }
}

@Composable
internal fun ArtworkCover(url: String, modifier: Modifier, onColor: (Color?) -> Unit) {
    if (!url.startsWith("http")) {
        Cover(url, modifier)
        return
    }
    val context = LocalContext.current
    val request = remember(context, url) {
        ImageRequest.Builder(context).data(url).allowHardware(false).build()
    }
    Box(modifier.background(PanelAlt)) {
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
            onSuccess = { result ->
                val bitmap = (result.result.drawable as? BitmapDrawable)?.bitmap
                onColor(bitmap?.let(::posterTint))
            }
        )
    }
}

private fun posterTint(bitmap: Bitmap): Color? {
    val hsv = FloatArray(3)
    val buckets = FloatArray(24)
    val hues = FloatArray(24)
    val saturation = FloatArray(24)
    val value = FloatArray(24)
    for (row in 1..16) for (column in 1..16) {
        val x = column * (bitmap.width - 1) / 17
        val y = row * (bitmap.height - 1) / 17
        val pixel = bitmap.getPixel(x, y)
        if (android.graphics.Color.alpha(pixel) < 128) continue
        android.graphics.Color.colorToHSV(pixel, hsv)
        if (hsv[1] < .17f || hsv[2] < .17f) continue
        val index = (hsv[0] / 15f).toInt().coerceIn(buckets.indices)
        val weight = hsv[1] * hsv[2]
        buckets[index] += weight
        hues[index] += hsv[0] * weight
        saturation[index] += hsv[1] * weight
        value[index] += hsv[2] * weight
    }
    val dominant = buckets.indices.maxByOrNull { buckets[it] } ?: return null
    val weight = buckets[dominant]
    if (weight <= 0f) return null
    return Color(android.graphics.Color.HSVToColor(floatArrayOf(
        hues[dominant] / weight,
        (saturation[dominant] / weight).coerceIn(.34f, .60f),
        (value[dominant] / weight).coerceIn(.59f, .88f)
    )))
}
