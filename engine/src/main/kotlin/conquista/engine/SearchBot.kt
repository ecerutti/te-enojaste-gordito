package conquista.engine

import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import kotlin.random.Random

/**
 * Nivel máximo. Para cada decisión arma varias alternativas (de la red y del bot táctico), y prueba cada una jugando
 * muchas veces lo que sigue: el resto de su turno y la respuesta de todos los rivales, hasta que le vuelve a tocar.
 * Ahí la red dice cuánta chance de ganar quedó. Se queda con la alternativa de mejor promedio.
 * No hace trampa: antes de simular mezcla las cartas que no puede ver, olvida los objetivos ajenos y usa otros dados.
 */
class SearchBot(private val net: Net, private val tactics: Tactics, rng: Random = Random.Default, private val millis: Long = 380, private val maxSims: Int = 48,
                private val pool: ExecutorService? = null, private val threads: Int = 1, private val horizon: Int = 0, private val doubt: Double = .7, private val clock: () -> Long = System::nanoTime) : NeuralBot(net, rng) {
    /** Un simulador por hilo. */
    private inner class Sim {
        val leaf = Evaluator(net); var lb = Board(6)
        fun run(g: Game, first: List<Action>, seed: Long, w: FloatArray): Float {
            val r = Random(seed); val s = blind(g, r); val p = g.current; val mind = TacticBot(w, r, .12f)
            for (a in first) { if (s.current != p || !s.legal(a)) break; s.apply(a); if (a is Action.Attack) while (s.phase == Phase.ATTACK && s.owner[a.to] != p && Battle.keepGoing(s.armies[a.from], s.armies[a.to])) s.apply(a) }
            var gone = s.current != p; var guard = 0; var more = if (horizon > 0) horizon else 1
            while (s.phase != Phase.OVER && s.alive(p) && guard++ < 3000) {
                if (s.current != p) gone = true else if (gone) { if (--more == 0) break; gone = false }
                s.apply(mind.act(s))
            }
            if (s.phase == Phase.OVER) return if (s.winner == p) 1f else 0f
            if (!s.alive(p)) return 0f
            if (lb.n != g.n) lb = Board(g.n)
            return leaf.value(lb.loadStart(s, p), p)
        }
    }
    private val sims = Array(threads) { Sim() }
    private var tactic = TacticBot(tactics.dom, rng); private var twist = TacticBot(tactics.dom, rng, .8f); private var weights: FloatArray? = null
    /** Decisión de ataque ya tomada: se sostiene hasta resolver el combate. */
    private var hold: Action.Attack? = null

    private fun blind(g: Game, r: Random): Game {
        val s = g.copy(r); val p = g.current
        for (q in 0 until g.n) if (q != p) s.objective[q] = Objectives.COMMON
        val unseen = ArrayList(s.deck); for (q in 0 until g.n) if (q != p) unseen += s.hand[q]
        unseen.sort(); unseen.shuffle(r); var k = 0
        for (q in 0 until g.n) if (q != p) for (i in s.hand[q].indices) s.hand[q][i] = unseen[k++]
        for (i in s.deck.indices) s.deck[i] = unseen[k++]
        return s
    }

    /**
     * Reparte simulaciones entre alternativas y va descartando la mitad peor. Todas enfrentan los mismos azares.
     * La opción 0 es la del bot táctico: solo se la cambia por otra si la ventaja supera el ruido de la medición.
     */
    private fun pick(g: Game, options: List<List<Action>>, budget: Long = millis): Int {
        if (options.size == 1) return 0
        val n = options.size; val sum = DoubleArray(n); val dif = DoubleArray(n); val dif2 = DoubleArray(n); val cnt = IntArray(n); var live = (0 until n).toList(); val end = clock() + budget * 1_000_000; var round = 6; val w = weights!!
        while (true) {
            val seeds = LongArray(round) { rng.nextLong() }; val jobs = live.flatMap { i -> seeds.map { i to it } }; val res = FloatArray(jobs.size)
            fun part(t: Int) { var k = t; while (k < jobs.size) { res[k] = sims[t].run(g, options[jobs[k].first], jobs[k].second, w); k += threads } }
            if (pool == null || threads == 1) for (t in 0 until threads) part(t) else pool.invokeAll((0 until threads).map { t -> Callable { part(t) } }).forEach { it.get() }
            val m = seeds.size; val z = live.indexOf(0)
            for (x in live.indices) for (h in 0 until m) { val i = live[x]; val v = res[x * m + h].toDouble(); val d = v - res[z * m + h]; sum[i] += v; cnt[i]++; dif[i] += d; dif2[i] += d * d }
            live = live.sortedByDescending { sum[it] / cnt[it] }
            if (cnt[live[0]] >= maxSims || clock() > end) {
                fun gain(i: Int): Double { if (i == 0) return 0.0; val c = cnt[i]; val a = dif[i] / c; return a - doubt * Math.sqrt(maxOf(0.0, dif2[i] / c - a * a) / c) }
                return live.maxBy { gain(it) }
            }
            val keep = live.take(maxOf(2, (live.size + 1) / 2)); live = if (0 in keep) keep else keep + 0; round = minOf(round * 2, 24)
        }
    }

    override fun act(g: Game): Action {
        val w = tactics.of(g.cfg)
        if (w !== weights) { weights = w; tactic = TacticBot(w, rng); twist = TacticBot(w, rng, .8f) }
        if (g.phase != Phase.ATTACK && g.phase != Phase.OCCUPY) hold = null
        return super.act(g)
    }

    /** Reparto completo de refuerzos según [bot], jugado sobre una copia. */
    private fun plan(g: Game, bot: TacticBot): List<Action> {
        val s = g.copy(Random(0)); val p = g.current; val out = LinkedHashMap<Int, Int>(); val st = s.step; bot.reset()
        while (s.phase == Phase.PLACE && s.current == p && s.step == st) { val a = bot.act(s) as? Action.Place ?: break; out[a.t] = (out[a.t] ?: 0) + a.n; s.apply(a) }
        return order(g, out)
    }
    /** Primero lo que está atado a un continente. */
    private fun order(g: Game, m: Map<Int, Int>) = m.entries.sortedByDescending { g.contPool[WorldMap.continentOf[it.key]] }.map { Action.Place(it.key, it.value) as Action }

    override fun placements(g: Game): List<Action> {
        val opts = arrayListOf(plan(g, tactic), super.placements(g)); repeat(3) { opts += plan(g, twist) }
        // Todo el refuerzo libre junto en cada frontera prometedora; lo atado a continentes sigue el plan táctico.
        val fixed = LinkedHashMap<Int, Int>(); val left = g.contPool.copyOf()
        for (a in opts[0]) if (a is Action.Place) { val c = WorldMap.continentOf[a.t]; val k = minOf(left[c], a.n); if (k > 0) { fixed[a.t] = k; left[c] -= k } }
        if (g.freePool > 1) for (t in tactic.posts(g, 5)) opts += order(g, LinkedHashMap(fixed).also { it[t] = (it[t] ?: 0) + g.freePool })
        val d = opts.filter { o -> o.sumOf { (it as Action.Place).n } == g.poolTotal }.distinctBy { it.toSet() }
        return if (d.isEmpty()) opts[1] else d[pick(g, d, millis * 2)]
    }

    override fun attack(g: Game): Action {
        val p = g.current
        hold?.let { if (g.owner[it.to] != p && g.armies[it.from] > 1 && Battle.keepGoing(g.armies[it.from], g.armies[it.to])) return it }
        hold = null; b.load(g, 0)
        val c = ArrayList<Pair<Action.Attack, Float>>()
        for (a in g.owner.indices) if (g.owner[a] == p && g.armies[a] > 1) for (d in WorldMap.adj[a]) if (g.owner[d] != p && Battle.keepGoing(g.armies[a], g.armies[d])) c += Action.Attack(a, d) to attackValue(a, d, p)
        if (c.isEmpty()) return Action.EndAttack
        c.sortByDescending { it.second }
        tactic.reset(); val first = tactic.act(g) // la preferida del bot táctico va primera
        val opts = (listOf(first, Action.EndAttack) + tactic.ranked(g, 5) + c.take(4).map { it.first }).distinct().map { listOf(it) }
        val a = opts[pick(g, opts)][0]; if (a is Action.Attack) hold = a
        return a
    }

    override fun occupy(g: Game): Action {
        val mx = minOf(3, g.armies[g.occFrom] + g.armies[g.occTo] - 1); if (mx == 1) return Action.Occupy(1)
        val o = (listOf(tactic.act(g)) + (1..mx).map { Action.Occupy(it) }).distinct().map { listOf(it) }; return o[pick(g, o, millis / 2)][0]
    }

    override fun fortifies(g: Game): Pair<List<Action>, Float> {
        val mine = super.fortifies(g); if (g.phase != Phase.FORTIFY) return mine
        val s = g.copy(Random(0)); val t = ArrayList<Action>(); tactic.reset(); while (s.phase == Phase.FORTIFY && t.size < 12) { val a = tactic.act(s); if (a !is Action.Fortify) break; t += a; s.apply(a) }
        val o = listOf(t.toList(), mine.first, emptyList()).distinct(); if (o.size == 1) return mine
        return o[pick(g, o.map { it + Action.EndTurn })] to mine.second
    }
}
