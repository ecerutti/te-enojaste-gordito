package ar.conquista.app

import android.content.Context
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.*

/** Qué es cada pieza: botón común, principal o de peligro, panel, columna de jugadores (panel de borde fino), riel de opciones o placa de un país. */
enum class Part { KEY, MAIN, DANGER, PANEL, RAIL, TRACK, PLATE }
/** Cómo se trabaja el borde de las piezas. */
enum class Edge { RAISED, LEAD, TESSERA, STITCH, INLAY }
/** Material: color, textura de luz y sombra que va encima, color de la letra y color de la costura, el filete o la guarda. */
class Mat(val c: Color, val tex: ImageBitmap?, val ink: Color, val line: Color = Color.Transparent, val metal: Boolean = false)

class Skin(val edge: Edge, val key: Mat, val main: Mat, val danger: Mat, val panel: Mat, val plate: ImageBitmap?) {
    fun of(p: Part) = when (p) { Part.KEY -> key; Part.MAIN -> main; Part.DANGER -> danger; else -> panel }
}

private val cream = Color(0xFFF7F0E0); private val brown = Color(0xFF2A1A08)
private fun c(x: Long) = Color(0xFF000000 or x)

/** Botones y paneles que acompañan a cada tipo de mapa. */
fun skinOf(ctx: Context, look: Look): Skin {
    fun t(n: String) = ctx.assets.open("estilos/botones/$n.webp").use { android.graphics.BitmapFactory.decodeStream(it) }.asImageBitmap()
    return when (look) {
        Look.RELIEF -> Skin(Edge.RAISED, Mat(c(0x2C5676), null, cream), Mat(c(0xE9B949), null, brown), Mat(c(0xA8463A), null, cream), Mat(c(0x0F2536), null, cream, c(0x3A6485)), null)
        Look.GLASS -> { val g = t("vidrio"); Skin(Edge.LEAD, Mat(c(0x1D4FAE), g, Color.White, c(0x3FA3DC)), Mat(c(0xF0A822), g, c(0x2A1400), c(0xC03A2E)), Mat(c(0xA81E2A), g, Color.White, c(0xE07A3C)), Mat(c(0x0C1638), g, cream, c(0x1D4FAE)), g) }
        Look.MOSAIC -> { val p = t("marmol"); Skin(Edge.TESSERA, Mat(c(0x16505B), p, cream, c(0xE6DABD)), Mat(c(0xDDA83C), p, brown, c(0xFFF0C2)), Mat(c(0x8E3528), p, cream, c(0xE6DABD)), Mat(c(0x0D2A32), p, cream, c(0x3E8791)), t("teselas")) }
        Look.LEATHER -> { val l = t("cuero"); Skin(Edge.STITCH, Mat(c(0x74441F), l, c(0xFFF4DE), c(0xF0DDB4)), Mat(c(0xD8AC55), t("metal"), brown, c(0x6B4714), true), Mat(c(0x86281E), l, cream, c(0xF0DDB4)), Mat(c(0x1E1714), l, cream, c(0xB07A3E)), l) }
        Look.EBONY -> { val w = t("madera"); Skin(Edge.INLAY, Mat(c(0x33251F), w, c(0xFBEBCB), c(0xDDB064)), Mat(c(0xD6A84E), t("metal"), c(0x241505), c(0x5E3F12), true), Mat(c(0x74241A), w, c(0xFBEBCB), c(0xDDB064)), Mat(c(0x17100E), w, cream, c(0x9C7A42)), w) }
    }
}

val LocalSkin = staticCompositionLocalOf<Skin?> { null }
@Composable fun skin() = LocalSkin.current!!

/** Fondo de pantalla entera con el material de los paneles. */
@Composable
fun Modifier.backdrop(): Modifier { val m = skin().panel
    return drawWithCache { val tex = m.tex?.let { shade(it) }; onDrawBehind { drawRect(m.c); tex?.let { drawRect(it, alpha = .34f) } } } }
/** Textura repetida en espejo, siempre del mismo tamaño físico. */
private fun Density.shade(t: ImageBitmap) = ShaderBrush(ImageShader(t, TileMode.Mirror, TileMode.Mirror).apply { setLocalMatrix(android.graphics.Matrix().apply { val k = density / 2.5f; setScale(k, k) }) })

/** Dibuja la pieza con el material del mapa elegido y recorta lo que va adentro. [tint] es el color del jugador en las placas. */
@Composable
fun Modifier.skin(part: Part, r: Dp, tint: Color? = null, on: Boolean = true): Modifier {
    val s = skin(); val m = s.of(part)
    return (if (on) this else alpha(.42f)).drawWithCache {
        val tex = (if (part == Part.PLATE) s.plate else m.tex)?.let { shade(it) }
        onDrawBehind { piece(s.edge, part, m, tint, tex, r.toPx()) }
    }.clip(RoundedCornerShape(r)).then(if (s.edge == Edge.RAISED && part in setOf(Part.KEY, Part.MAIN, Part.DANGER)) Modifier.padding(bottom = SIDE_H) else Modifier) // lo de adentro se centra en la cara de arriba, no en el canto
}
/** Canto visible de los botones en relieve. */
private val SIDE_H = 3.5.dp

private fun DrawScope.rr(b: Brush, i: Float, r: Float, alpha: Float = 1f, style: DrawStyle = Fill, dy: Float = 0f, cut: Float = 0f) = drawRoundRect(b, Offset(i, i + dy), Size(size.width - 2 * i, size.height - 2 * i - cut), CornerRadius((r - i).coerceAtLeast(1f)), alpha, style)
private fun DrawScope.rr(c: Color, i: Float, r: Float, style: DrawStyle = Fill, dy: Float = 0f, cut: Float = 0f) = rr(SolidColor(c), i, r, 1f, style, dy, cut)
private val lead = Color(0xFF15161B)
private val light = Color.White; private val dark = Color.Black

private fun DrawScope.piece(e: Edge, part: Part, m: Mat, tint: Color?, tex: Brush?, r: Float) {
    val d = 1.dp.toPx()
    fun sheen(a: Float, z: Float) = Brush.verticalGradient(0f to light.copy(a), .5f to Color.Transparent, 1f to dark.copy(z))
    fun rim(a: Float, z: Float) = Brush.linearGradient(listOf(light.copy(a), Color.Transparent, dark.copy(z)))
    when (part) {
        Part.TRACK -> { rr(dark.copy(.38f), 0f, r); rr(light.copy(.10f), .5f * d, r, Stroke(d)); return }
        Part.PLATE -> { val k = tint ?: m.c; rr(k, 0f, r); tex?.let { rr(it, 0f, r, .55f) }
            when (e) { Edge.LEAD -> rr(lead, 1.2f * d, r, Stroke(2.4f * d)); Edge.TESSERA -> rr(dark.copy(.55f), .8f * d, r, Stroke(1.6f * d)); Edge.INLAY -> rr(c(0xDDB064), .8f * d, r, Stroke(1.3f * d)); else -> rr(rim(.4f, .5f), .7f * d, r, 1f, Stroke(1.4f * d)) }; return }
        Part.RAIL -> { rr(m.c.copy(.90f), 0f, r); tex?.let { rr(it, 0f, r, .3f) }; rr(m.line, .8f * d, r, Stroke(1.6f * d)); return }
        Part.PANEL -> { rr(m.c, 0f, r); tex?.let { rr(it, 0f, r, if (e == Edge.TESSERA) .5f else .34f) }
            when (e) {
                Edge.LEAD -> { rr(lead, 1.6f * d, r, Stroke(3.2f * d)); rr(m.line.copy(.9f), 4.2f * d, r, Stroke(2f * d)); rr(lead, 5.6f * d, r, Stroke(d)) }
                Edge.TESSERA -> guard(m.line, 2.2f * d, 3.6f * d, r)
                Edge.STITCH -> { rr(dark.copy(.7f), .5f * d, r, Stroke(d)); seam(m.line, 3.6f * d, r) }
                Edge.INLAY -> { rr(dark.copy(.7f), .5f * d, r, Stroke(d)); rr(m.line, 2.8f * d, r, Stroke(1.2f * d)) }
                Edge.RAISED -> rr(m.line.copy(.7f), .6f * d, r, Stroke(1.2f * d))
            }; return }
        else -> {}
    }
    if (e == Edge.RAISED) { val k = SIDE_H.toPx() // la misma maqueta que los países: una cara de arriba y el canto por debajo
        rr(lerp(m.c, dark, .48f), 0f, r); rr(Brush.verticalGradient(listOf(lerp(m.c, light, .16f), m.c)), 0f, r, cut = k); rr(light.copy(.30f), .5f * d, r, Stroke(d), cut = k); return }
    rr(m.c, 0f, r); tex?.let { rr(it, 0f, r, if (e == Edge.TESSERA) .62f else if (m.metal) 1f else if (e == Edge.INLAY) .5f else .75f) }
    when (e) {
        Edge.LEAD -> { rr(Brush.radialGradient(listOf(light.copy(.36f), Color.Transparent), Offset(size.width * .4f, size.height * .30f), maxOf(size.width * .5f, size.height)), 0f, r)
            if (size.width > 100 * d) clipPath(Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, CornerRadius(r))) }) { for (x in listOf(0f, size.width - 11 * d)) { drawRect(m.line.copy(.85f), Offset(x, 0f), Size(11 * d, size.height)); val q = if (x == 0f) 11 * d else x; drawLine(lead, Offset(q, 0f), Offset(q, size.height), 2.2f * d) } }
            rr(lead, 1.7f * d, r, Stroke(3.4f * d)); rr(light.copy(.30f), 1.4f * d, r, Stroke(.8f * d)) }
        Edge.TESSERA -> { rr(sheen(.12f, .14f), 0f, r); guard(m.line, 2.6f * d, 4.2f * d, r) }
        Edge.STITCH -> if (m.metal) { rr(sheen(.45f, .30f), 0f, r); rr(rim(.8f, .7f), .8f * d, r, 1f, Stroke(1.6f * d)); for (x in listOf(8 * d, size.width - 8 * d)) if (size.width > 64 * d) { val o = Offset(x, size.height / 2); drawCircle(m.line, 3.2f * d, o); drawCircle(c(0xF6DC9A), 2.2f * d, o - Offset(.5f * d, .6f * d)) } }
            else { rr(sheen(.16f, .34f), 0f, r); rr(dark.copy(.75f), .6f * d, r, Stroke(1.2f * d)); seam(m.line, 4.4f * d, r) }
        Edge.INLAY -> if (m.metal) { rr(sheen(.45f, .28f), 0f, r); rr(rim(.8f, .7f), .8f * d, r, 1f, Stroke(1.6f * d)); rr(m.line, 3.8f * d, r, Stroke(d)) }
            else { rr(sheen(.14f, .22f), 0f, r); rr(dark.copy(.8f), .6f * d, r, Stroke(1.2f * d)); rr(Brush.linearGradient(listOf(c(0xF6DC9A), m.line, c(0x9A7434), m.line)), 3f * d, r, 1f, Stroke(1.6f * d)) }
        Edge.RAISED -> {}
    }
}
/** Guarda de teselas: una fila de piedritas sobre la junta oscura. */
private fun DrawScope.guard(c: Color, i: Float, w: Float, r: Float) { val d = 1.dp.toPx(); rr(Color(0xFF14201F), i, r, Stroke(w + 1.6f * d)); rr(c, i, r, Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.6f * d, 1.1f * d)))) }
/** Costura: el hilo y la sombra que hunde el cuero. */
private fun DrawScope.seam(c: Color, i: Float, r: Float) { val d = 1.dp.toPx(); val fx = PathEffect.dashPathEffect(floatArrayOf(4.6f * d, 3.4f * d)); rr(Color.Black.copy(.6f), i, r, Stroke(2.6f * d, cap = StrokeCap.Round, pathEffect = fx), dy = .6f * d); rr(c, i, r, Stroke(1.4f * d, cap = StrokeCap.Round, pathEffect = fx)) }
