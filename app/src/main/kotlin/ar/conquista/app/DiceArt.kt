package ar.conquista.app

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*

/** Tira con las seis caras del dado del mapa en uso, ya leída. */
private object DiceArt {
    private var file = ""; private var strip: ImageBitmap? = null
    fun get(ctx: Context, f: String): ImageBitmap { if (f != file) { strip = null; file = f }
        return strip ?: ctx.assets.open("estilos/dados/$f.webp").use { BitmapFactory.decodeStream(it) }.asImageBitmap().also { strip = it } }
}
private fun diceOf(l: Look) = when (l) { Look.RELIEF -> "relieve"; Look.GLASS -> "vitral"; Look.MOSAIC -> "mosaico"; Look.LEATHER -> "cuero"; Look.EBONY -> "ebano" }

/** El dado que pierde: casi sin color y más oscuro. El de ébano ya es oscuro y se baja menos, para que los puntos se sigan leyendo. */
private fun lost(k: Float) = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(.25f); for (r in 0..2) for (c in 0..2) this[r, c] *= k })
private val LOST = lost(.5f); private val LOST_GLASS = lost(.66f); private val LOST_DARK = lost(.72f)

/** Dado del mapa elegido. [state]: 1 ganó y brilla, -1 perdió y queda apagado, 0 todavía rueda o no se compara. */
@Composable
fun Die(v: Int, state: Int, look: Look, side: Dp = 60.dp) { val strip = DiceArt.get(LocalContext.current, diceOf(look)); Canvas(Modifier.size(side)) {
    val r = size.width * .2f
    fun ring(e: Float, c: Color) = drawRoundRect(c, Offset(-e, -e), Size(size.width + 2 * e, size.height + 2 * e), CornerRadius(r + e))
    if (state == 1) { for (k in 3 downTo 1) ring((k * 2.6f + 1.4f).dp.toPx(), Color(0xFFFFC04D).copy(.24f)); ring(2.dp.toPx(), Color(0xFFFFE08A)) }
    else drawRoundRect(Color.Black.copy(.4f), Offset(0f, 2.dp.toPx()), cornerRadius = CornerRadius(r))
    val f = strip.height; drawImage(strip, IntOffset((v - 1) * f, 0), IntSize(f, f), dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.High,
        colorFilter = if (state != -1) null else when (look) { Look.EBONY -> LOST_DARK; Look.GLASS -> LOST_GLASS; else -> LOST })
} }
