package ar.conquista.app

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import conquista.engine.Game
import conquista.engine.WorldMap

/** Las tarjetas de un mapa: cómo se llama cada símbolo, colores de las letras y dónde van ([top] y [bottom], alturas de 0 a 1). */
private class Deck(val file: String, val ship: String, val gun: String, val air: String, val ink: Color, val sub: Color, val top: Float, val bottom: Float, val serif: Boolean = true, val italic: Boolean = false) {
    fun name(s: Int) = when (s) { 0 -> ship; 1 -> gun; 2 -> air; else -> "Comodín" }
}
private fun deckOf(l: Look) = when (l) {
    Look.RELIEF -> Deck("relieve", "Galeón", "Cañón", "Globo", Color(0xFF2B2418), Color(0xFF5B4527), .103f, .905f, serif = false)
    Look.GLASS -> Deck("vitral", "Carabela", "Cañón", "Globo", Color(0xFFFFF4D0), Color(0xFFFFD766), .079f, .926f)
    Look.MOSAIC -> Deck("mosaico", "Trirreme", "Catapulta", "Águila", Color(0xFFFBECCB), Color(0xFFF2C763), .089f, .910f)
    Look.LEATHER -> Deck("cuero", "Galeón", "Cañón", "Globo", Color(0xFF3A1E0C), Color(0xFF6B3A18), .092f, .911f, italic = true)
    Look.EBONY -> Deck("ebano", "Transatlántico", "Obús", "Zepelín", Color(0xFFF8E7B8), Color(0xFFE9B24A), .088f, .913f)
}

/** Dibujos ya leídos del mapa en uso. */
private object CardArt {
    private var file = ""; private val art = arrayOfNulls<ImageBitmap>(4)
    fun get(ctx: Context, f: String, s: Int): ImageBitmap {
        if (f != file) { art.fill(null); file = f }
        return art[s] ?: ctx.assets.open("estilos/tarjetas/${f}_$s.webp").use { BitmapFactory.decodeStream(it) }.asImageBitmap().also { art[s] = it }
    }
}

/** La tarjeta de un país, con el dibujo del mapa elegido. Las letras crecen con la tarjeta y no con el tamaño de letra del teléfono. */
@Composable
fun CardFace(card: Int, look: Look, modifier: Modifier = Modifier) = BoxWithConstraints(modifier.aspectRatio(5f / 6).clip(CardShape)) {
    val d = deckOf(look); val s = Game.symbol(card); val img = CardArt.get(LocalContext.current, d.file, s); val w = maxWidth; val h = maxHeight
    Canvas(Modifier.fillMaxSize()) { drawImage(img, dstSize = IntSize(size.width.toInt() + 1, size.height.toInt() + 1), filterQuality = FilterQuality.High) }
    @Composable fun line(t: String, y: Float, k: Float, c: Color, italic: Boolean) = Box(Modifier.fillMaxWidth().height(h * .12f).offset(y = h * (y - .06f)), Alignment.Center) {
        val size = with(LocalDensity.current) { (w * (k * minOf(1f, 14f / t.length))).toSp() }
        Text(t, color = c, fontSize = size, lineHeight = size * 1.15f, fontWeight = FontWeight.Bold, fontFamily = if (d.serif) FontFamily.Serif else null, fontStyle = if (italic) FontStyle.Italic else null, maxLines = 1, softWrap = false)
    }
    line(WorldMap.names[card], d.top, if (d.serif) .094f else .1f, d.ink, false); line(d.name(s), d.bottom, .084f, d.sub, d.italic)
}
val CardShape = RoundedCornerShape(9)
