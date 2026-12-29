package conquista.trainer

import conquista.engine.*
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.math.sqrt
import kotlin.random.Random

/** Posición compacta + objetivo P(ganar) de cada jugador. */
class Sample(b: Board, val y: FloatArray) {
    val n = b.n; val o = ByteArray(43) { b.owner[it].toByte() }; val a = ShortArray(43) { b.armies[it].toShort() }
    val s = ByteArray(3 * n) { (when (it / n) { 0 -> b.cards[it % n]; 1 -> b.exch[it % n]; else -> b.dist[it % n] }).toByte() }
    val mover = b.mover.toByte(); val stage = b.stage.toByte(); val conq = b.conquests.toByte(); val round = b.round.toShort()
    val me = b.me.toByte(); val obj = b.myObjective.toByte(); val objs = b.objectives; val target = b.target.toByte()
    fun into(b: Board) {
        b.count.fill(0)
        for (t in 0 until 43) { b.owner[t] = o[t].toInt(); b.armies[t] = a[t].toInt(); b.count[b.owner[t]]++ }
        for (p in 0 until n) { b.cards[p] = s[p].toInt(); b.exch[p] = s[n + p].toInt(); b.dist[p] = s[2 * n + p].toInt() }
        b.mover = mover.toInt(); b.stage = stage.toInt(); b.conquests = conq.toInt(); b.round = round.toInt()
        b.me = me.toInt(); b.myObjective = obj.toInt(); b.objectives = objs; b.target = target.toInt()
    }
}

class GameResult(val winner: Int, val rounds: Int, val samples: List<Sample>, val seats: Array<Bot>)

const val MAX_ROUNDS = 90

/** Juega una partida; si [rec] no es nulo, guarda posiciones con retornos TD(lambda) calculados con esa red. */
fun play(cfg: Config, seats: Array<Bot>, rng: Random, rec: Evaluator? = null, lambda: Float = .8f, maxRounds: Int = MAX_ROUNDS, keep: Float = 1f): GameResult {
    val g = Game.new(cfg, rng); val boards = ArrayList<Board>()
    while (g.phase != Phase.OVER && g.round <= maxRounds) {
        val p = g.current; val a = seats[p].act(g)
        if (rec == null) { g.apply(a); continue }
        val ends = a is Action.EndTurn || (a is Action.Place && a.n == g.poolTotal && (g.round <= 2 || g.twoPass))
        val e = if (ends) Board(g.n).load(g, 1) else null
        val before = g.phase
        g.apply(a)
        if (e != null) {
            g.armies.copyInto(e.armies); for (q in 0 until g.n) e.cards[q] = g.hand[q].size
            e.conquests = 0; if (g.aliveCount > 1 && rng.nextBoolean()) { var v = rng.nextInt(g.n); while (!g.alive(v)) v = (v + 1) % g.n; e.see(g, v) } // la red también aprende a mirar la mesa desde quien no movió
            boards += e
        } else if (g.phase == Phase.ATTACK && (before == Phase.PLACE || before == Phase.OCCUPY || g.lastRoll?.conquered == true)) boards += Board(g.n).load(g, 0)
    }
    val out = ArrayList<Sample>()
    if (rec != null && boards.isNotEmpty()) {
        val n = g.n; var ret = FloatArray(n)
        if (g.winner >= 0) ret[g.winner] = 1f else { rec.values(boards.last(), ret); for (p in 0 until n) ret[p] = .5f * ret[p] + .5f * g.count[p] / 43f }
        val v = FloatArray(n)
        for (i in boards.indices.reversed()) {
            if (keep >= 1f || rng.nextFloat() < keep) out += Sample(boards[i], ret)
            if (lambda < 1f) { rec.values(boards[i], v); ret = FloatArray(n) { lambda * ret[it] + (1 - lambda) * v[it] } }
        }
    }
    return GameResult(g.winner, g.round, out, seats)
}

/** Reparte el entrenamiento entre todos los modos de la app. mode: "dom", "obj" o "all". */
fun randomConfig(r: Random, mode: String): Config {
    val obj = when (mode) { "dom" -> false; "obj" -> true; else -> r.nextBoolean() }
    val n = when (r.nextInt(12)) { 0, 1 -> 2; 2, 3 -> 3; 4, 5 -> 4; in 6..8 -> 5; else -> 6 }
    return Config(if (obj) maxOf(3, n) else n, objectives = obj, destruction = r.nextInt(3) > 0, rotating = r.nextBoolean(), divided = r.nextInt(4) == 0)
}

/** Adam sobre entropía cruzada; gradientes por hilo y suma. */
class Trainer(val net: Net, val threads: Int) {
    private class Grad(net: Net) {
        val g = net.params.map { FloatArray(it.size) }; val f = Features(); val b = Array(7) { if (it >= 2) Board(it) else null }
        val a1 = Array(6) { FloatArray(net.h1) }; val a2 = Array(6) { FloatArray(net.h2) }; val s = FloatArray(6); val d2 = FloatArray(net.h2); val d1 = FloatArray(net.h1)
        var loss = 0.0
    }
    private val gr = Array(threads) { Grad(net) }
    private val m = net.params.map { FloatArray(it.size) }; private val v = net.params.map { FloatArray(it.size) }; private var t = 0

    private fun accumulate(x: Sample, G: Grad) {
        val b = G.b[x.n]!!; x.into(b); val f = G.f; f.prepare(b); val h1 = net.h1; val h2 = net.h2; val D = Features.DENSE; val S = Features.SPARSE
        var mx = -1e9f
        for (p in 0 until x.n) if (b.count[p] > 0) {
            f.forPlayer(b, p); val a1 = G.a1[p]; val a2 = G.a2[p]; net.b1.copyInto(a1); net.b2.copyInto(a2)
            for (k in 0 until f.sparseN) { val o = f.sparseIdx[k] * h1; val q = f.sparseVal[k]; for (j in 0 until h1) a1[j] += q * net.w1[o + j] }
            for (k in 0 until D) { val q = f.dense[k]; if (q != 0f) { val o = (S + k) * h1; for (j in 0 until h1) a1[j] += q * net.w1[o + j] } }
            for (i in 0 until h1) if (a1[i] > 0f) { val q = a1[i]; val o = i * h2; for (j in 0 until h2) a2[j] += q * net.w2[o + j] }
            var s = net.b3[0]; for (j in 0 until h2) if (a2[j] > 0f) s += a2[j] * net.w3[j]
            G.s[p] = s; if (s > mx) mx = s
        }
        var z = 0f; for (p in 0 until x.n) if (b.count[p] > 0) z += kotlin.math.exp(G.s[p] - mx)
        val (gw1, gb1, gw2, gb2, gw3) = G.g; val gb3 = G.g[5]
        for (p in 0 until x.n) if (b.count[p] > 0) {
            val pr = kotlin.math.exp(G.s[p] - mx) / z; val e = pr - x.y[p]
            G.loss -= x.y[p] * Math.log(pr + 1e-9)
            f.forPlayer(b, p); val a1 = G.a1[p]; val a2 = G.a2[p]
            gb3[0] += e; G.d1.fill(0f)
            for (j in 0 until h2) if (a2[j] > 0f) { gw3[j] += e * a2[j]; G.d2[j] = e * net.w3[j]; gb2[j] += G.d2[j] } else G.d2[j] = 0f
            for (i in 0 until h1) if (a1[i] > 0f) { val o = i * h2; val q = a1[i]; var d = 0f; for (j in 0 until h2) { gw2[o + j] += q * G.d2[j]; d += G.d2[j] * net.w2[o + j] }; G.d1[i] = d; gb1[i] += d }
            for (k in 0 until f.sparseN) { val o = f.sparseIdx[k] * h1; val q = f.sparseVal[k]; for (j in 0 until h1) gw1[o + j] += q * G.d1[j] }
            for (k in 0 until D) { val q = f.dense[k]; if (q != 0f) { val o = (S + k) * h1; for (j in 0 until h1) gw1[o + j] += q * G.d1[j] } }
        }
    }

    fun epoch(data: List<Sample>, steps: Int, batch: Int, lr: Float, rng: Random, pool: java.util.concurrent.ExecutorService): Double {
        gr.forEach { it.loss = 0.0 }
        repeat(steps) {
            val idx = IntArray(batch) { rng.nextInt(data.size) }
            pool.invokeAll((0 until threads).map { w -> Callable { val G = gr[w]; G.g.forEach { it.fill(0f) }; var i = w; while (i < batch) { accumulate(data[idx[i]], G); i += threads } } }).forEach { it.get() }
            t++; val c1 = 1 - Math.pow(.9, t.toDouble()).toFloat(); val c2 = 1 - Math.pow(.999, t.toDouble()).toFloat()
            net.params.forEachIndexed { k, w ->
                val mm = m[k]; val vv = v[k]
                for (i in w.indices) {
                    var g = 0f; for (G in gr) g += G.g[k][i]; g /= batch
                    mm[i] = .9f * mm[i] + .1f * g; vv[i] = .999f * vv[i] + .001f * g * g
                    w[i] -= lr * (mm[i] / c1) / (sqrt(vv[i] / c2) + 1e-7f) + lr * 1e-4f * w[i]
                }
            }
        }
        return gr.sumOf { it.loss } / (steps.toDouble() * batch)
    }
}

/** Red de valor aprendida solo de partidas ya terminadas entre bots tácticos: no se retroalimenta con sus propios errores. */
fun value(out: File, start: File?, tac: Tactics, minutes: Double, threads: Int, seed: Long, lr0: Float, h1: Int, h2: Int, mode: String) {
    val net = start?.inputStream()?.use { Net.load(it) } ?: Net(h1, h2).also { it.init(java.util.Random(seed)) }
    val tr = Trainer(net, threads); val pool = Executors.newFixedThreadPool(threads); val rng = Random(seed); val t0 = System.nanoTime(); val buf = ArrayList<Sample>(); var gs = 0; var it = 0
    fun el() = (System.nanoTime() - t0) / 6e10
    while (el() < minutes) {
        it++; val fr = (el() / minutes).toFloat()
        val res = pool.invokeAll((0 until 480).map { val s = rng.nextLong(); Callable { val r = Random(s); val jr = java.util.Random(s); val cfg = randomConfig(r, mode); val w = tac.of(cfg)
            play(cfg, Array(cfg.players) { when (r.nextInt(12)) { 0 -> ClassicBot(r, r.nextInt(-1, 2)); in 1..4 -> { val k = r.nextFloat() * .35f; TacticBot(FloatArray(w.size) { i -> w[i] + k * jr.nextGaussian().toFloat() }, r, .1f) }; else -> TacticBot(w, r, r.nextFloat() * .3f) } }, r, Evaluator(net), 1f, 70, .2f) } }).map { it.get() }
        gs += res.size; val fresh = res.flatMap { it.samples }; buf += fresh; if (buf.size > 1_200_000) buf.subList(0, buf.size - 1_200_000).clear()
        val loss = tr.epoch(buf, fresh.size * 3 / 256, 256, lr0 * (1f - .9f * fr), rng, pool)
        if (it % 10 == 0) { println("it $it min %.1f partidas $gs muestras ${buf.size} loss %.4f".format(el(), loss)); System.out.flush(); out.outputStream().use { net.save(it) } }
    }
    pool.shutdown(); out.outputStream().use { net.save(it) }; report(net, threads, mode, 200)
}

/** Mide a [make] jugando 1 asiento contra n-1 rivales [foe]. Devuelve tasa de victoria y rondas medias. */
fun match(games: Int, n: Int, threads: Int, seed: Long, make: (Random) -> Bot, foe: (Random) -> Bot, cfg: Config = Config(n)): Triple<Double, Double, Double> {
    val ex = Executors.newFixedThreadPool(threads)
    val r = ex.invokeAll((0 until games).map { i -> Callable { val rng = Random(seed + i); val s = i % n; val seats = Array(n) { if (it == s) make(rng) else foe(rng) }; val g = play(cfg, seats, rng); Triple(g.winner == s, g.winner < 0, g.rounds) } }).map { it.get() }
    ex.shutdown()
    return Triple(r.count { it.first }.toDouble() / games, r.map { it.third }.average(), r.count { it.second }.toDouble() / games)
}

fun report(net: Net, threads: Int, mode: String, games: Int = 160): Double {
    val e = net.copy(); var sum = 0.0
    val rs = listOf(Config(6), Config(4), Config(2), Config(6, objectives = true), Config(4, objectives = true)).filter { mode == "all" || it.objectives == (mode == "obj") }
        .map { c -> val (w, rd, _) = match(games, c.players, threads, 999, { NeuralBot(e, it) }, { ClassicBot(it) }, c); sum += w; "%s%d %.0f%% (%.0f r)".format(if (c.objectives) "obj" else "dom", c.players, w * 100, rd) }
    println("   == vs clasicos: " + rs.joinToString("  ")); System.out.flush(); return sum
}
