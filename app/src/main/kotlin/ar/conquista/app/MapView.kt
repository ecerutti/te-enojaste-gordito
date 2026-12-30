package ar.conquista.app

import android.content.Context
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import conquista.engine.*
import org.json.JSONObject
import kotlin.math.*

val SEAT = listOf(Color(0xFFCF4A3E), Color(0xFF3E78CC), Color(0xFFDDA52D), Color(0xFF4C9A57), Color(0xFF8A5BBE), Color(0xFF3FB1C4))
/** Países que tocan por tierra a otro continente: los de los dos lados del límite entre Europa y Asia. */
private val BORDER = WorldMap.names.indices.filter { t -> WorldMap.continentOf[t] == 2 && WorldMap.adj[t].any { WorldMap.continentOf[it] == 4 } || WorldMap.continentOf[t] == 4 && WorldMap.adj[t].any { WorldMap.continentOf[it] == 2 } }
/** Color propio de cada continente, para su contorno y su cartel. Los que se tocan contrastan: Europa azul, Asia dorada. */
val CONT = listOf(Color(0xFFE2EAF4), Color(0xFFFF9A5C), Color(0xFF7DB6FF), Color(0xFF8CE69A), Color(0xFFFFD05A), Color(0xFFFF9CDA))

/** Encuadre del mapa dentro del lienzo de map.json. */
const val MAP_W = 2420f; const val MAP_H = 1190f; const val MAP_X = 0f; const val MAP_Y = 0f

/** Cómo se ve el tablero. [art]: nombre de las imágenes pintadas por tools/temas.py, o null si se dibuja en el momento. */
enum class Look(val label: String, val art: String?) { RELIEF("Relieve 3D", null), GLASS("Vitral", "vitral"), MOSAIC("Mosaico", "mosaico"), LEATHER("Cuero", "cuero_negro"), EBONY("Ébano", "madera_ebano") }

/** Mar pintado, con [SIDE] unidades de más a los lados y [TOP] arriba y abajo, y capa de luces y contornos que va encima del color de cada dueño. */
class Art(ctx: Context, val name: String) {
    private fun load(ctx: Context, f: String) = ctx.assets.open("estilos/$f.webp").use { android.graphics.BitmapFactory.decodeStream(it) }.asImageBitmap()
    val sea = load(ctx, name + "_fondo"); val top = load(ctx, name + "_capa")
    companion object { const val SIDE = 230; const val TOP = 300 }
}

/** Geometría del mapa, en el orden de países del motor. */
class Geo(ctx: Context) {
    val w: Float; val h: Float
    val path = Array(WorldMap.size) { Path() }; val center = Array(WorldMap.size) { Offset.Zero }
    /** Canto de cada país: lo que se ve del relieve por debajo de la cara de arriba. */
    val side = Array(WorldMap.size) { Path() }
    private val polys = Array(WorldMap.size) { emptyList<FloatArray>() }
    val land = Array(6) { Path() }
    /** Contorno de cada continente y centro de su cartel. */
    val outline = Array(6) { Path() }; val sign = Array(6) { Offset.Zero }
    /** Agua libre a la altura de cada cartel: desde y hasta qué x no hay países. */
    val gap = Array(6) { 0f to 0f }
    /** Rutas marítimas, ya trazadas de costa a costa por el agua; las que dan la vuelta al mundo terminan en el borde. */
    class Route(val pts: List<Offset>, val edge: Boolean, val to: Int)
    val routes = ArrayList<Route>()
    /** Límite por tierra entre dos continentes: Europa y Asia. */
    val frontier = Path()
    init {
        val j = JSONObject(ctx.assets.open("map.json").use { it.readBytes().decodeToString() })
        w = j.getInt("w").toFloat(); h = j.getInt("h").toFloat(); val depth = j.getInt("depth").toFloat(); val t = j.getJSONObject("territories")
        fun poly(a: org.json.JSONArray, into: Path): FloatArray { val f = FloatArray(a.length()) { a.getDouble(it).toFloat() }; into.moveTo(f[0], f[1]); for (i in 2 until f.size step 2) into.lineTo(f[i], f[i + 1]); into.close(); return f }
        for (i in WorldMap.ids.indices) {
            val o = t.getJSONObject(WorldMap.ids[i]); val c = o.getJSONArray("c"); center[i] = Offset(c.getDouble(0).toFloat(), c.getDouble(1).toFloat())
            val p = o.getJSONArray("p"); polys[i] = List(p.length()) { poly(p.getJSONArray(it), path[i]) }; land[WorldMap.continentOf[i]].addPath(path[i]); polys[i].forEach { edge(it, depth, side[i]) }
        }
        val k = j.getJSONArray("continents"); for (i in 0 until 6) { val o = k.getJSONObject(i); val c = o.getJSONArray("c"); sign[i] = Offset(c.getDouble(0).toFloat(), c.getDouble(1).toFloat()); val p = o.getJSONArray("p"); for (q in 0 until p.length()) poly(p.getJSONArray(q), outline[i]) }
        for (i in 0 until 6) { val c = sign[i]; var lo = MAP_X; var hi = MAP_X + MAP_W
            for (f in polys.flatMap { it }) { val n = f.size / 2; for (a in 0 until n) { val b = (a + 1) % n
                for (q in 0..8) { val x = f[2 * a] + (f[2 * b] - f[2 * a]) * q / 8; val y = f[2 * a + 1] + (f[2 * b + 1] - f[2 * a + 1]) * q / 8; if (abs(y - c.y) < 32) { if (x < c.x) lo = max(lo, x) else hi = min(hi, x) } } } }
            gap[i] = lo + 5 to hi - 5 }
        val fr = j.getJSONArray("frontier"); for (i in 0 until fr.length()) { val a = fr.getJSONArray(i); for (k in 0 until a.length() step 2) { val x = a.getDouble(k).toFloat(); val y = a.getDouble(k + 1).toFloat(); if (k == 0) frontier.moveTo(x, y) else frontier.lineTo(x, y) } }
        val s = j.getJSONArray("routes"); for (i in 0 until s.length()) { val o = s.getJSONObject(i); val p = o.getJSONArray("p"); routes += Route(List(p.length() / 2) { Offset(p.getDouble(2 * it).toFloat(), p.getDouble(2 * it + 1).toFloat()) }, o.getInt("edge") == 1, WorldMap.index(o.getString("b"))) }
    }
    /** Agrega a [into] las franjas que bajan [depth] desde cada tramo del contorno que mira hacia abajo. */
    private fun edge(f: FloatArray, depth: Float, into: Path) {
        val n = f.size / 2; var area = 0f; for (i in 0 until n) { val k = (i + 1) % n; area += f[2 * i] * f[2 * k + 1] - f[2 * k] * f[2 * i + 1] }
        fun down(i: Int) = (f[2 * ((i + 1) % n)] - f[2 * (i % n)]) * area < 0
        val start = (0 until n).firstOrNull { down(it) && !down(it + n - 1) } ?: return
        var i = start
        while (i < start + n) {
            if (!down(i)) { i++; continue }
            val from = i; while (i < start + n && down(i)) i++
            for (k in from..i) { val x = f[2 * (k % n)]; val y = f[2 * (k % n) + 1]; if (k == from) into.moveTo(x, y) else into.lineTo(x, y) }
            for (k in i downTo from) into.lineTo(f[2 * (k % n)], f[2 * (k % n) + 1] + depth)
            into.close()
        }
    }
    /** País tocado: el que contiene el punto; si no, la ficha más cercana dentro de [slop]. */
    fun hit(p: Offset, slop: Float): Int {
        val near = center.indices.minBy { (center[it] - p).getDistance() }
        if ((center[near] - p).getDistance() < slop * .8f) return near
        for (i in polys.indices) if (polys[i].any { inside(it, p) }) return i
        return if ((center[near] - p).getDistance() < slop * 1.6f) near else -1
    }
    private fun inside(f: FloatArray, p: Offset): Boolean {
        var r = false; var j = f.size - 2
        for (i in f.indices step 2) { if ((f[i + 1] > p.y) != (f[j + 1] > p.y) && p.x < (f[j] - f[i]) * (p.y - f[i + 1]) / (f[j + 1] - f[i + 1]) + f[i]) r = !r; j = i }
        return r
    }
}

/** Escala del mapa y margen izquierdo para una pantalla de [w] × [h], dejando libre una franja [rail] a la derecha. */
fun fitMap(w: Float, h: Float, rail: Float): Pair<Float, Float> {
    val s = min(w / MAP_W, h / MAP_H); val l = (w - MAP_W * s) / 2; val use = MAP_W - 10
    if (l + use * s + rail <= w) return s to l
    val t = min(h / MAP_H, (w - rail) / use); return t to max(0f, w - rail - use * t).coerceAtMost((w - MAP_W * t).coerceAtLeast(0f))
}

/** [corner]: hay botones flotando en la esquina de arriba a la izquierda y lugar libre debajo de la columna de jugadores. */
@Composable
fun MapView(vm: GameModel, geo: Geo, modifier: Modifier = Modifier, rail: Float = 0f, corner: Boolean = false) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val tm = rememberTextMeasurer(700)
    val app = LocalContext.current.applicationContext; val look = vm.look
    val art by produceState<Art?>(null, look) { value = null; value = look.art?.let { n -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Art(app, n) } } }
    val pulse by rememberInfiniteTransition(label = "p").animateFloat(0f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "p")
    val hit = remember { Animatable(1f) }
    LaunchedEffect(vm.fx) { if (vm.fx != null) { hit.snapTo(0f); hit.animateTo(1f, tween(900)) } }
    LaunchedEffect(vm.peek) { if (vm.peek != null) { kotlinx.coroutines.delay(2500); vm.peek = null } }
    // Foco: al elegir desde dónde se juega, se apaga todo lo que no sirve para esa jugada.
    vm.tick; val lit = vm.lit()
    // Tiene que ser estado: las capas quietas quedan dibujadas y solo así se enteran de que cambió el país elegido.
    var last by remember { mutableStateOf<Set<Int>>(emptySet()) }; if (lit != null && lit != last) last = lit
    val dim by animateFloatAsState(if (lit != null) 1f else 0f, tween(200), label = "d")
    fun off(t: Int) = if (t in last) 0f else dim
    val vw = MAP_W; val vh = MAP_H; val ox = MAP_X; val oy = MAP_Y
    val density = LocalDensityPx(); val railPx = rail * density
    fun base() = if (size.width == 0) 1f else fitMap(size.width.toFloat(), size.height.toFloat(), railPx).first
    fun clamp(p: Offset, z: Float): Offset {
        val s = base() * z; val mw = vw * s; val mh = vh * s
        val w = size.width.toFloat(); val h = size.height.toFloat()
        val x = if (mw <= w - railPx + 10 * s) (if (z == 1f) fitMap(w, h, railPx).second else min((w - mw) / 2, w - railPx - mw)) else p.x.coerceIn(w - railPx - mw, 0f)
        return Offset(x, if (mh <= h) (h - mh) / 2 else p.y.coerceIn(h - mh, 0f))
    }
    val cached = Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    fun DrawScope.world(f: DrawScope.(Float) -> Unit) { val s = base() * zoom; withTransform({ translate(pan.x, pan.y); scale(s, s, Offset.Zero); translate(-ox, -oy) }) { f(density / s) } }
    Box(modifier.fillMaxSize().clipToBounds().onSizeChanged { size = it; zoom = 1f; pan = Offset.Zero; pan = clamp(pan, 1f) }
        .semantics { contentDescription = "Mapa del mundo"; testTag = "map" }
        .pointerInput(Unit) { detectTransformGestures { c, d, z, _ -> val nz = (zoom * z).coerceIn(1f, 4f); val k = nz / zoom; pan = clamp((pan - c) * k + c + d, nz); zoom = nz } }
        .pointerInput(Unit) { detectTapGestures { c ->
            val s = base() * zoom; val p = Offset((c.x - pan.x) / s + ox, (c.y - pan.y) / s + oy); val q = density / s * textGrow(zoom)
            val sg = geo.sign.indices.firstOrNull { abs(signAt(geo, it, q).x - p.x) < SIGN_W * q / 2 && abs(geo.sign[it].y - p.y) < SIGN_H * q / 2 }
            val t = geo.hit(p, 22 * density / s)
            when { sg != null -> vm.focus = if (vm.focus == sg) -1 else sg; t >= 0 -> { vm.tap(t); vm.peek = GameModel.Peek(t) }; else -> { vm.focus = -1; vm.peek = null; if (vm.g?.phase != Phase.PLACE) { vm.from = -1; vm.to = -1 } } }
        } }
    ) {
        // Capa quieta: océano, rutas y países. Solo se redibuja cuando cambia la partida o el encuadre.
        Canvas(cached) {
            vm.tick; val g = vm.g ?: return@Canvas; val pic = art
            if (pic != null) { world { dp -> painted(geo, pic, dp, dim, ::off) { vm.color(g.owner[it]) } }; return@Canvas }
            drawRect(Brush.radialGradient(listOf(Color(0xFF3B5566), Color(0xFF263B49), Color(0xFF16232D)), Offset(this.size.width * .5f, this.size.height * .4f), this.size.maxDimension * .62f))
            world { dp ->
                routes(geo, dp, 1f - .6f * dim)
                for (c in 0 until 6) translate(0f, 6f) { drawPath(geo.outline[c], CONT[c].copy(.30f - .16f * dim), style = Stroke(24f, join = StrokeJoin.Round)) }
                for (c in 0 until 6) translate(12f, 30f) { for (k in 0..2) drawPath(geo.outline[c], Color.Black.copy(.10f), style = Stroke(4f + 12f * k, join = StrokeJoin.Round)); drawPath(geo.outline[c], Color.Black.copy(.22f)) }
                for (t in geo.path.indices) drawPath(geo.side[t], lerp(lerp(vm.color(g.owner[t]), Color(0xFF0A1016), .5f), Color(0xFF141C23), .7f * off(t)))
                for (t in geo.path.indices) {
                    val c = lerp(vm.color(g.owner[t]), Color(0xFF1A222A), .68f * off(t)); val b = geo.path[t].getBounds(); val o = off(t)
                    drawPath(geo.path[t], Brush.linearGradient(listOf(lerp(c, Color.White, .2f - .14f * o), lerp(c, Color.Black, .08f)), b.topLeft, Offset(b.left + b.width * .3f, b.bottom)))
                    drawPath(geo.path[t], lerp(c, Color.White, .5f - .35f * o), style = Stroke(.95f * dp, join = StrokeJoin.Round))
                }
                for (t in BORDER) clipPath(geo.path[t]) { val c = lerp(CONT[WorldMap.continentOf[t]], Color(0xFF16232D), .6f * dim); drawPath(geo.frontier, Color(0xFF16232D), style = Stroke(26f, join = StrokeJoin.Round)); drawPath(geo.frontier, c, style = Stroke(20f, join = StrokeJoin.Round)) }
                drawPath(geo.frontier, Color(0xFF16232D), style = Stroke(3.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        // Capa animada: opciones, selección y efectos.
        Canvas(Modifier.fillMaxSize()) {
            vm.tick; val g = vm.g ?: return@Canvas
            world { dp ->
                val sel = vm.from; val tgt = vm.to
                if (vm.humanTurn) for (t in geo.path.indices) {
                    val ok = when (g.phase) {
                        Phase.PLACE -> vm.canPlace(t) > 0
                        Phase.ATTACK -> if (sel < 0) g.owner[t] == g.current && g.armies[t] > 1 && WorldMap.adj[t].any { g.owner[it] != g.current } else t != sel && g.owner[t] != g.current && WorldMap.adjacent(sel, t) && g.armies[sel] > 1
                        Phase.FORTIFY -> if (sel < 0) g.owner[t] == g.current && g.movable(t) > 0 && WorldMap.adj[t].any { g.owner[it] == g.current } else t != tgt && g.owner[t] == g.current && WorldMap.adjacent(sel, t) && (g.movable(sel) > 0 || vm.moved(sel, t) > 0)
                        else -> false
                    }
                    if (ok) drawPath(geo.path[t], Color.White.copy(.35f + .45f * pulse), style = Stroke((1.2f + .8f * pulse) * dp, join = StrokeJoin.Round))
                }
                if (sel >= 0) { drawPath(geo.path[sel], Color.White.copy(.22f)); drawPath(geo.path[sel], Color.White, style = Stroke(2.4f * dp, join = StrokeJoin.Round)) }
                if (tgt >= 0) { drawPath(geo.path[tgt], Color.White.copy(.15f)); drawPath(geo.path[tgt], Color(0xFFFFE08A), style = Stroke(2.6f * dp, join = StrokeJoin.Round)) }
                for ((m, _) in vm.moves) if (m.first != sel || m.second != tgt) arrow(geo, m.first, m.second, Color(0xFF9FE6B0), 1f, dp)
                if (sel >= 0 && tgt >= 0) arrow(geo, sel, tgt, Color(0xFFFFE08A), 1f, dp)
                vm.fx?.let { f -> if (hit.value < 1f) { val a = 1 - hit.value
                    drawPath(geo.path[f.to], Color.White.copy(max(0f, .55f - hit.value))); if (f.from >= 0) arrow(geo, f.from, f.to, lerp(vm.color(f.color), Color.White, .55f).copy(min(1f, a * 1.6f)), min(1f, hit.value * 4f), dp) } }
            }
        }
        // Bajas de la última tirada, para seguir el combate aunque no se muestren los dados.
        Canvas(Modifier.fillMaxSize()) {
            val f = vm.fx; if (f == null || hit.value >= 1f) return@Canvas
            world { dp -> val a = min(1f, (1 - hit.value) * 2.2f); val k = textGrow(zoom)
                for ((t, n) in listOf(f.from to f.lossA, f.to to f.lossD)) if (t >= 0 && n > 0) label(tm, "−$n", geo.center[t] - Offset(0f, (13f + 12f * hit.value) * dp * k), 15f * k, dp, Color(0xFFFF9C90).copy(a), FontWeight.Black, INK.copy(a)) }
        }
        // Fichas y nombres.
        Canvas(cached) {
            vm.tick; val g = vm.g ?: return@Canvas
            world { dp ->
                val k = textGrow(zoom)
                for (t in geo.path.indices) {
                    // Sin nombre, el número baja al medio del país. El nombre aparece al tocarlo, al elegirlo o cuando lo atacan.
                    val peek = t == vm.peek?.t; val named = vm.names || peek || t == vm.from || t == vm.to; val o = geo.center[t] + Offset(0f, if (vm.names) 0f else 9f); val add = vm.pending[t] ?: 0; val n = g.armies[t] + add; val f = off(t)
                    label(tm, "$n", o, (if (n > 99) 12f else if (vm.names) 15f else 17f) * k, dp, lerp(if (add > 0) Color(0xFFFFE08A) else Color.White, Color(0xFF93A0AB), f), FontWeight.Black, INK)
                    if (named) label(tm, WorldMap.names[t], o + Offset(0f, (if (vm.names) 11.4f else 13f) * dp * k), (if (vm.names) 6.9f else 9f) * k, dp, lerp(Color.White, Color(0xFF87949F), if (peek) 0f else f), FontWeight.SemiBold, INK)
                }
                // Rutas que dan la vuelta al mundo: a dónde llevan. Nunca pasan el borde de la pantalla.
                val (u, l) = fitMap(size.width.toFloat(), size.height.toFloat(), railPx); val spare = l / u; val right = (size.width - railPx - l) / u - MAP_W
                for (q in geo.routes) if (q.edge) {
                    val e = q.pts.last(); val up = e.y < geo.h / 2; val s = "a " + WorldMap.names[q.to]; val half = 2.1f * s.length * density / u
                    val x = if (e.x >= geo.w / 2) min(MAP_X + MAP_W + if (up) -22f else 14f, MAP_X + MAP_W + right - half + if (up || !corner) 0f else 24f) else if (up) max(q.pts.first().x - 6, if (corner) MAP_X + (54 * density - l) / u + half else 0f) else q.pts.first().x - 104f
                    label(tm, s, Offset(x, e.y + if (!up) (if (e.x < geo.w / 2) -20f else -26f) else if (e.x < geo.w / 2) -18f else 24f), 7f * k, dp, Color(0xFFBFE0F0), FontWeight.Medium)
                }
                for (c in 0 until 6) sign(tm, geo, c, g, vm, k, dp, 1f - .5f * dim)
            }
        }
    }
}

/** Tablero pintado: mar, color de cada dueño y, encima, vidrio y plomo. */
private fun DrawScope.painted(geo: Geo, art: Art, dp: Float, dim: Float, off: (Int) -> Float, owner: (Int) -> Color) {
    val w = geo.w.toInt() + 2 * Art.SIDE; val h = geo.h.toInt(); val hh = h + 2 * Art.TOP; val dark = Color(0xFF07080F)
    // Si la pantalla es más alta o más ancha que la pintura, sigue en espejo.
    for (j in -1..1) for (i in -1..1) withTransform({ translate((i * w - Art.SIDE).toFloat(), (j * hh - Art.TOP).toFloat()); if (i != 0) scale(-1f, 1f, Offset(w / 2f, 0f)); if (j != 0) scale(1f, -1f, Offset(0f, hh / 2f)) }) { drawImage(art.sea, dstSize = IntSize(w, hh), filterQuality = FilterQuality.Medium) }
    if (dim > 0) drawRect(dark.copy(.42f * dim), Offset(-3f * w, -3f * h), Size(7f * w, 7f * h))
    val a = 1f - .6f * dim; when (art.name) { "vitral" -> beads(geo, a); "mosaico" -> tiles(geo, a); "cuero_negro" -> stitches(geo, a); else -> inlay(geo, a) }
    for (t in geo.path.indices) { val c = lerp(owner(t), Color.White, .06f); drawPath(geo.path[t], c); drawPath(geo.path[t], c, style = Stroke(6.5f, join = StrokeJoin.Round)) }
    drawImage(art.top, dstSize = IntSize(geo.w.toInt(), h), filterQuality = FilterQuality.Medium)
    if (dim > 0) for (t in geo.path.indices) { val o = off(t); if (o > 0) drawPath(geo.path[t], dark.copy(.64f * o)) }
}

/** Rutas del vitral: cuentas doradas engarzadas en plomo. */
private fun DrawScope.beads(g: Geo, a: Float) { for (r in g.routes) { val p = route(r, g)
    drawPath(p, Color(0xFF14100E).copy(a), style = Stroke(8.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(.1f, 13f)), cap = StrokeCap.Round))
    drawPath(p, Color(0xFFFFD66E).copy(a), style = Stroke(5.2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(.1f, 13f)), cap = StrokeCap.Round)) } }

/** Rutas del mosaico: una hilera de teselas claras. */
private fun DrawScope.tiles(g: Geo, a: Float) { for (r in g.routes) { val p = route(r, g)
    drawPath(p, Color(0xFF1B2A33).copy(a), style = Stroke(9.5f)); drawPath(p, Color(0xFFF2E3B8).copy(a), style = Stroke(6f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.5f, 3f)))) } }

/** Rutas del cuero: una costura en hilo crudo. */
private fun DrawScope.stitches(g: Geo, a: Float) { for (r in g.routes) { val p = route(r, g); val fx = PathEffect.dashPathEffect(floatArrayOf(11f, 9f))
    drawPath(p, Color.Black.copy(.7f * a), style = Stroke(7.5f, pathEffect = fx, cap = StrokeCap.Round)); drawPath(p, Color(0xFFE6D9BC).copy(a), style = Stroke(3.6f, pathEffect = fx, cap = StrokeCap.Round)) } }
/** Rutas del ébano: un filete de bronce embutido. */
private fun DrawScope.inlay(g: Geo, a: Float) { for (r in g.routes) { val p = route(r, g); val fx = PathEffect.dashPathEffect(floatArrayOf(14f, 7f))
    drawPath(p, Color.Black.copy(.6f * a), style = Stroke(6.5f, pathEffect = fx)); drawPath(p, Color(0xFFDDB064).copy(a), style = Stroke(3.8f, pathEffect = fx)) } }

@Composable private fun LocalDensityPx() = androidx.compose.ui.platform.LocalDensity.current.density

private val INK = Color(0xB30B1218)

/** Texto centrado en [at], en unidades del mapa. Con [edge] lleva un borde oscuro que lo separa del color de fondo. */
private fun DrawScope.label(tm: TextMeasurer, s: String, at: Offset, sp: Float, dp: Float, c: Color, w: FontWeight, edge: Color? = null) {
    // El lienzo está escalado al mapa: se mide a tamaño fijo y se reduce, así el texto se guarda en caché.
    val k = sp * dp / 24f; val st = TextStyle(fontSize = (24f / fontScale / density).sp, fontWeight = w); val l = tm.measure(s, st, maxLines = 1, softWrap = false)
    withTransform({ translate(at.x - l.size.width * k / 2, at.y - l.size.height * k / 2); scale(k, k, Offset.Zero) }) {
        if (edge != null) drawText(l, edge, drawStyle = Stroke(5.2f, join = StrokeJoin.Round)); drawText(l, c, drawStyle = Fill)
    }
}

/** Cuánto crecen los números y carteles al acercar el mapa: acompañan, pero menos que los países, para no taparlos. */
private fun textGrow(zoom: Float) = zoom.pow(.6f)

/** Medidas del cartel de un continente, en dp a zoom 1. */
private const val SIGN_W = 58f; private const val SIGN_THIN = 43f; private const val SIGN_H = 40f

/** Cartel de continente: nombre, fichas extra por ronda y cuánto tiene el jugador. Si es de uno solo, toma su color. */
private fun thin(geo: Geo, c: Int, u: Float) = geo.gap[c].let { (a, b) -> b - a < SIGN_W * u }
/** Centro del cartel: se corre lo necesario para no pisar los países vecinos. [u] es un dp en medidas del mapa. */
private fun signAt(geo: Geo, c: Int, u: Float): Offset { val (a, b) = geo.gap[c]; val h = (if (thin(geo, c, u)) SIGN_THIN else SIGN_W) * u / 2; val p = geo.sign[c]
    return Offset(if (b - a <= 2 * h) (a + b) / 2 else p.x.coerceIn(a + h, b - h), p.y) }
private fun DrawScope.sign(tm: TextMeasurer, geo: Geo, c: Int, g: Game, vm: GameModel, k: Float, dp: Float, alpha: Float) {
    val m = WorldMap.members[c]; val o = g.owner[m[0]]; val all = m.all { g.owner[it] == o }; val v = vm.viewer; val u = dp * k
    val at = signAt(geo, c, u); val col = if (all) lerp(vm.color(o), Color.White, .35f) else CONT[c]
    val n = WorldMap.continents[c].uppercase(); val cut = n.indexOf(' '); val rows = if (cut > 0) listOf(n.substring(0, cut), n.substring(cut + 1)) else listOf(n)
    var y = at.y - (rows.size - 1) * 4.4f * u - 4.6f * u
    if (vm.focus == c) drawRoundRect(col.copy(.18f), at - Offset(SIGN_W * u / 2, SIGN_H * u / 2), Size(SIGN_W * u, SIGN_H * u), CornerRadius(7f * u))
    for (t in rows) { label(tm, t, Offset(at.x, y), 9f * k, dp, col.copy(alpha), FontWeight.Black, INK.copy(INK.alpha * alpha)); y += 9.2f * u }
    // Si no hay lugar al costado, el detalle va en dos renglones.
    val mine = if (all) "✓" else if (v >= 0) "${m.count { g.owner[it] == v }}/${m.size}" else ""; val gain = "+${WorldMap.bonus[c]} fichas"
    for (t in if (mine.isEmpty()) listOf(gain) else if (thin(geo, c, u)) listOf(gain, mine) else listOf("$gain  ·  $mine")) {
        label(tm, t, Offset(at.x, y + .4f * u), 7.6f * k, dp, lerp(col, Color.White, .35f).copy(alpha), FontWeight.SemiBold, INK.copy(INK.alpha * alpha)); y += 8.4f * u }
}

private fun DrawScope.routes(g: Geo, dp: Float, a: Float) {
    val e = PathEffect.dashPathEffect(floatArrayOf(.1f * dp, 3.9f * dp)); val col = Color(0xFFBFDCEA).copy(.85f * a)
    for (r in g.routes) drawPath(route(r, g), col, style = Stroke(1.7f * dp, pathEffect = e, cap = StrokeCap.Round))
}
/** Recorrido de una ruta, con las esquinas redondeadas. */
private fun route(r: Geo.Route, g: Geo): Path {
        val p = if (r.edge) r.pts + r.pts.last().let { Offset(if (it.x < g.w / 2) -900f else g.w + 900f, it.y) } else r.pts
        return Path().apply {
            moveTo(p[0].x, p[0].y)
            for (i in 1 until p.size - 1) { // esquinas redondeadas
                val a = p[i] - p[i - 1]; val b = p[i + 1] - p[i]; val c = min(26f, min(a.getDistance(), b.getDistance()) / 2)
                val s = p[i] - a * (c / a.getDistance()); val t = p[i] + b * (c / b.getDistance()); lineTo(s.x, s.y); quadraticTo(p[i].x, p[i].y, t.x, t.y)
            }
            lineTo(p.last().x, p.last().y)
        }
}

private fun DrawScope.arrow(g: Geo, a: Int, b: Int, c: Color, f: Float, dp: Float) {
    var x = g.center[a]; var y = g.center[b]
    if (abs(x.x - y.x) > 1100) { val s = if (x.x < y.x) -1 else 1; y = Offset(x.x + s * 160, x.y - 40) }
    val d = y - x; val len = d.getDistance(); val u = d / len; val st = x + u * (12 * dp); val en = x + u * max(16 * dp, (len - 12 * dp) * f); val n = Offset(-u.y, u.x)
    drawLine(Color.Black.copy(.45f * c.alpha), st, en, 5f * dp, StrokeCap.Round); drawLine(c, st, en - u * (4 * dp), 3f * dp, StrokeCap.Round)
    drawPath(Path().apply { val t = en + u * (3 * dp); val q = en - u * (6 * dp); moveTo(t.x, t.y); (q + n * (5 * dp)).let { lineTo(it.x, it.y) }; (q - n * (5 * dp)).let { lineTo(it.x, it.y) }; close() }, c)
}
