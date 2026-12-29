package conquista.trainer

import conquista.engine.*
import java.io.*
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.math.*
import kotlin.random.Random

fun saveW(f: File, w: FloatArray) = DataOutputStream(f.outputStream()).use { o -> w.forEach { o.writeFloat(it) } }
fun loadW(f: String) = File(f).inputStream().use { TacticBot.load(it) }

/** Modos para evolucionar: "dom" (3 a 6), "dom2", "obj" o "all". */
fun evoConfig(r: Random, mode: String): Config = when (mode) {
    "dom" -> Config(intArrayOf(3, 4, 5, 5, 6, 6)[r.nextInt(6)], rotating = r.nextBoolean(), divided = r.nextInt(5) == 0)
    "dom2" -> Config(2, rotating = r.nextBoolean(), divided = r.nextInt(5) == 0)
    "obj" -> Config(r.nextInt(3, 7), objectives = true, destruction = r.nextInt(3) > 0, rotating = r.nextBoolean(), divided = r.nextInt(5) == 0)
    else -> evoConfig(r, arrayOf("dom", "dom", "dom2", "obj", "obj")[r.nextInt(5)])
}

/**
 * Evolución de los pesos de [TacticBot] (sep-CMA-ES). Todos los candidatos de una generación juegan las mismas mesas
 * contra una población de campeones anteriores y bots clásicos; el ajuste es la tasa de victorias relativa a la pareja.
 */
fun evolve(out: File, start: FloatArray, minutes: Double, threads: Int, mode: String, sigma0: Double, games: Int, seed: Long) {
    val N = TacticBot.PARAMS; val pop = 20; val mu = pop / 2; val rng = Random(seed); val gs = java.util.Random(seed)
    val ws = DoubleArray(mu) { ln(mu + .5) - ln(it + 1.0) }.let { a -> val s = a.sum(); DoubleArray(mu) { a[it] / s } }; val mueff = 1 / ws.sumOf { it * it }
    val cs = (mueff + 2) / (N + mueff + 5); val ds = 1 + cs + 2 * max(0.0, sqrt((mueff - 1) / (N + 1)) - 1); val cc = 4.0 / (N + 4)
    val c1 = 2 / ((N + 1.3).pow(2) + mueff) * (N + 2) / 3; val cmu = min(1 - c1, 2 * (mueff - 2 + 1 / mueff) / ((N + 2.0).pow(2) + mueff) * (N + 2) / 3); val chi = sqrt(N.toDouble())
    val m = DoubleArray(N) { start[it].toDouble() }; val C = DoubleArray(N) { 1.0 }; val ps = DoubleArray(N); val pc = DoubleArray(N); var sigma = sigma0
    val champs = ArrayList<FloatArray>().apply { add(start) }; val ex = Executors.newFixedThreadPool(threads); val t0 = System.nanoTime(); var gen = 0
    fun el() = (System.nanoTime() - t0) / 6e10
    fun foe(r: Random): (Random) -> Bot = when (r.nextInt(10)) { 0, 1 -> { q -> ClassicBot(q, 0) }; 2 -> { q -> ClassicBot(q, 1) }; in 3..6 -> { q -> TacticBot(champs.last(), q, .05f) }; else -> { val c = champs[r.nextInt(champs.size)]; { q -> TacticBot(c, q, .1f) } } }
    while (el() < minutes) {
        gen++; val z = Array(pop) { DoubleArray(N) { gs.nextGaussian() } }; val x = Array(pop) { k -> FloatArray(N) { (m[it] + sigma * sqrt(C[it]) * z[k][it]).toFloat() } }
        val s0 = rng.nextLong()
        val chunk = 20; val score = DoubleArray(pop)
        val res = ex.invokeAll((0 until pop).flatMap { k -> (0 until games / chunk).map { h -> Callable { var s = 0.0
            for (i in 0 until chunk) { val r = Random(s0 + h * 1000 + i); val cfg = evoConfig(r, mode); val seat = r.nextInt(cfg.players); val foes = Array(cfg.players) { foe(r) }; val gr = Random(r.nextLong())
                val g = play(cfg, Array(cfg.players) { if (it == seat) TacticBot(x[k], gr) else foes[it](gr) }, gr, maxRounds = 60)
                s += if (g.winner == seat) cfg.players.toDouble().pow(.7) else if (g.winner < 0) .25 else 0.0 }
            k to s } } }).map { it.get() }
        for ((k, s) in res) score[k] += s / games
        val ord = (0 until pop).sortedByDescending { score[it] }
        val zm = DoubleArray(N) { d -> (0 until mu).sumOf { ws[it] * z[ord[it]][d] } }
        for (d in 0 until N) { m[d] += sigma * sqrt(C[d]) * zm[d]; ps[d] = (1 - cs) * ps[d] + sqrt(cs * (2 - cs) * mueff) * zm[d] }
        val np = sqrt(ps.sumOf { it * it }); val hs = if (np / sqrt(1 - (1 - cs).pow(2.0 * gen)) < (1.4 + 2.0 / (N + 1)) * chi) 1.0 else 0.0
        for (d in 0 until N) { pc[d] = (1 - cc) * pc[d] + hs * sqrt(cc * (2 - cc) * mueff) * sqrt(C[d]) * zm[d]
            C[d] = (1 - c1 - cmu) * C[d] + c1 * pc[d] * pc[d] + cmu * (0 until mu).sumOf { ws[it] * C[d] * z[ord[it]][d].pow(2) } }
        sigma *= exp((cs / ds) * (np / chi - 1)); sigma = sigma.coerceIn(.02, .8)
        if (gen % 8 == 0) { champs += FloatArray(N) { m[it].toFloat() }; if (champs.size > 14) champs.removeAt(1 + rng.nextInt(champs.size - 4)); saveW(out, champs.last()) }
        if (gen % 8 == 0) {
            val c = champs.last(); val f = if (mode == "all") listOf(Config(6), Config(4), Config(2), Config(5, objectives = true)) else if (mode == "dom") listOf(Config(6), Config(4)) else if (mode == "dom2") listOf(Config(2)) else listOf(Config(6, objectives = true), Config(4, objectives = true))
            println("gen $gen min %.1f sigma %.3f media %.2f mejor %.2f  | vs clasicos: ".format(el(), sigma, score.average(), score.max()) + f.joinToString("  ") { cf -> val (w, rd, _) = match(300, cf.players, threads, 4242, { TacticBot(c, it) }, { ClassicBot(it) }, cf); "%s%d %.0f%% (%.0f r)".format(if (cf.objectives) "obj" else "dom", cf.players, w * 100, rd) }); System.out.flush()
        }
    }
    ex.shutdown(); saveW(out, FloatArray(N) { m[it].toFloat() }); println("listo")
}
