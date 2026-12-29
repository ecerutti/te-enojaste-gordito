package conquista.trainer

import conquista.engine.*
import java.io.File
import kotlin.random.Random

/** Bot táctico que elige sus pesos según el modo de la partida. */
class Auto(val t: Tactics, val r: Random) : Bot { private var b: TacticBot? = null; override fun act(g: Game) = (b ?: TacticBot(t.of(g.cfg), r).also { b = it }).act(g) }
fun load(f: String) = File(f).inputStream().use { Net.load(it) }

fun main(a: Array<String>) {
    val o = a.drop(1).chunked(2).associate { it[0] to it[1] }
    val th = o["threads"]?.toInt() ?: 3; val tac by lazy { o["tac"]?.let { File(it).inputStream().use { i -> Tactics.load(i) } } ?: Tactics.START }
    when (a[0]) {
        "evolve" -> evolve(File(o["out"]!!), o["from"]?.let(::loadW) ?: TacticBot.START, o["min"]!!.toDouble(), th, o["mode"] ?: "all", o["sigma"]?.toDouble() ?: .3, o["games"]?.toInt() ?: 200, o["seed"]?.toLong() ?: 1)
        "value" -> value(File(o["out"]!!), o["from"]?.let(::File), tac, o["min"]!!.toDouble(), th, o["seed"]?.toLong() ?: 1, o["lr"]?.toFloat() ?: 1e-3f, o["h1"]?.toInt() ?: 128, o["h2"]?.toInt() ?: 32, o["mode"] ?: "all")
        // Junta los pesos de cada modo en un archivo
        "pack" -> java.io.DataOutputStream(File(o["out"]!!).outputStream()).use { d -> for (k in listOf("dom", "duel", "obj")) loadW(o[k]!!).forEach { d.writeFloat(it) } }
        // Enfrenta dos bots: un asiento de A contra n-1 de B. Tipos: classic, net:archivo, search:archivo
        "duel" -> {
            fun mk(d: String): (Random) -> Bot { val k = d.substringBefore(':'); if (k == "tactic") { val w = if (':' in d) loadW(d.substringAfter(':')) else TacticBot.START; return { r -> TacticBot(w, r) } }; if (k == "tactics") { return { r -> Auto(tac, r) } }; val n = if (':' in d) load(d.substringAfter(':')) else null
                return when (k) { "classic" -> { r -> ClassicBot(r) }; "noisy" -> { r -> NeuralBot(n!!, r, .03f) }; "search" -> { r -> SearchBot(n!!, tac, r, 100000, o["sims"]?.toInt() ?: 48, horizon = o["hz"]?.toInt() ?: 0, doubt = o["doubt"]?.toDouble() ?: .7) }; else -> { r -> NeuralBot(n!!, r) } } }
            val games = o["games"]?.toInt() ?: 100; val x = mk(o["a"]!!); val y = mk(o["b"]!!)
            for (m in (o["modes"] ?: "dom6,dom5,dom4,dom3,dom2,obj6,obj4,obj3").split(',')) { val n = m.last().digitToInt(); val c = Config(n, objectives = m.startsWith("obj"), rotating = o["rot"] == "1", divided = o["div"] == "1")
                val t = System.nanoTime(); val (w, rd, tr) = match(games, n, th, o["seed"]?.toLong() ?: 77, x, y, c); val se = Math.sqrt(w * (1 - w) / games)
                println("%s  gana %.1f%% +-%.1f (parejo %.1f%%)  rondas %.0f  truncas %.0f%%  %.0fs".format(m, w * 100, se * 196, 100.0 / n, rd, tr * 100, (System.nanoTime() - t) / 1e9)); System.out.flush() }
        }
        "report" -> report(load(o["net"]!!), th, "all", o["games"]?.toInt() ?: 80)
        // Tiempo de pensar por turno del Mariscal
        "think" -> { val n = o["n"]?.toInt() ?: 6; val net = load(o["net"]!!); val cfg = Config(n); val g = Game.new(cfg, Random(3)); val bots = List(n) { SearchBot(net, tac, Random(it), o["ms"]?.toLong() ?: 380, o["sims"]?.toInt() ?: 48) }
            val per = HashMap<Phase, Pair<Int, Long>>(); var turns = 0; var worst = 0L; var acc = 0L
            while (g.phase != Phase.OVER && g.round < 14) { val p = g.current; val ph = g.phase; val r = g.round; val t = System.nanoTime(); val a = bots[p].act(g); val d = System.nanoTime() - t; acc += d; val (c, x) = per[ph] ?: (0 to 0L); per[ph] = c + 1 to x + d; g.apply(a); if (g.current != p || g.phase == Phase.OVER) { if (r > 3) { turns++; if (acc > worst) worst = acc }; acc = 0 } }
            per.forEach { (k, v) -> println("$k decisiones ${v.first} ms/decision ${v.second / 1000000 / v.first}") }; println("turnos $turns peor turno ${worst / 1000000} ms, medio ${per.values.sumOf { it.second } / 1000000 / maxOf(1, turns)} ms") }
        "speed" -> {
            val net = o["net"]?.let(::load) ?: Net().also { it.init(java.util.Random(1)) }
            for (k in 0 until 4) {
                val seats = Array(6) { NeuralBot(net, Random(k * 10 + it)) }; val t = System.nanoTime()
                val r = play(Config(6), Array(6) { seats[it] }, Random(k), Evaluator(net), .8f, 40); val s = (System.nanoTime() - t) / 1e9; val e = seats.sumOf { it.evals }
                println("rondas ${r.rounds} evals $e por turno ${e / (r.rounds * 6)} us/eval ${"%.2f".format(s * 1e6 / e)} seg ${"%.2f".format(s)} muestras ${r.samples.size}")
            }
        }
        "bench" -> {
            val t = System.nanoTime(); val r = match(o["games"]?.toInt() ?: 60, o["n"]?.toInt() ?: 6, th, 5, { ClassicBot(it) }, { ClassicBot(it) })
            println("clásico vs clásico: victoria ${r.first} rondas ${r.second} truncas ${r.third} seg ${(System.nanoTime() - t) / 1e9}")
            val net = o["net"]?.let(::load) ?: Net().also { it.init(java.util.Random(1)) }
            val t2 = System.nanoTime(); val q = match(o["games"]?.toInt() ?: 60, o["n"]?.toInt() ?: 6, th, 5, { NeuralBot(net, it) }, { ClassicBot(it) })
            println("neuronal vs clásico: victoria ${q.first} rondas ${q.second} truncas ${q.third} seg ${(System.nanoTime() - t2) / 1e9}")
        }
    }
}
