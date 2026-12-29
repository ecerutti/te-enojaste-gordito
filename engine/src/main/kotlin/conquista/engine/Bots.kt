package conquista.engine

import kotlin.random.Random

/** Un bot devuelve de a una jugada legal; la interfaz la anima y vuelve a preguntar. */
interface Bot { fun act(g: Game): Action }

/** Bot por reglas fijas, al estilo de los juegos de hace años. Sirve de nivel fácil y de vara para medir a los otros. */
class ClassicBot(private val rng: Random = Random.Default, private val margin: Int = 0) : Bot {
    private fun enemy(g: Game, t: Int): Int { var s = 0; for (u in WorldMap.adj[t]) if (g.owner[u] != g.owner[t]) s = maxOf(s, g.armies[u]); return s }
    private fun share(g: Game, p: Int, c: Int) = WorldMap.members[c].count { g.owner[it] == p }.toDouble() / WorldMap.members[c].size

    override fun act(g: Game): Action {
        val p = g.current; val mine = g.owner.indices.filter { g.owner[it] == p }
        return when (g.phase) {
            Phase.PLACE -> {
                if (g.canExchange(p)) return Action.Exchange(Game.bestSet(g.hand[p], g.claimed)!!)
                val c = g.contPool.indexOfFirst { it > 0 }
                val pool = (if (c >= 0) WorldMap.members[c].toList() else mine)
                val front = pool.filter { enemy(g, it) > 0 }.ifEmpty { pool }
                val t = front.maxBy { share(g, p, WorldMap.continentOf[it]) * 4 + (enemy(g, it) - g.armies[it]) * .5 + rng.nextDouble() }
                Action.Place(t, minOf(2, if (c >= 0) g.contPool[c] else g.freePool))
            }
            Phase.ATTACK -> {
                var best: Action.Attack? = null; var bs = 0.0
                for (a in mine) if (g.armies[a] > 1) for (d in WorldMap.adj[a]) if (g.owner[d] != p) {
                    val x = g.armies[a]; val y = g.armies[d]
                    if (x - 1 > y + margin && x >= 3) { val s = (x - y) + share(g, p, WorldMap.continentOf[d]) * 4 + rng.nextDouble(); if (s > bs) { bs = s; best = Action.Attack(a, d) } }
                }
                best ?: Action.EndAttack
            }
            Phase.OCCUPY -> Action.Occupy(if (enemy(g, g.occTo) > 0) minOf(3, g.armies[g.occFrom] + g.armies[g.occTo] - 1) else 1)
            Phase.FORTIFY -> {
                for (a in mine) if (g.movable(a) > 0 && enemy(g, a) == 0) WorldMap.adj[a].filter { g.owner[it] == p && enemy(g, it) > 0 }.maxByOrNull { enemy(g, it) }?.let { return Action.Fortify(a, it, g.movable(a)) }
                Action.EndTurn
            }
            Phase.OVER -> error("partida terminada")
        }
    }
}

/**
 * Bot que elige cada jugada maximizando P(ganar) según la red, con esperanza exacta sobre los dados.
 * [noise] agrega errores: sirve para niveles intermedios y para explorar al entrenar.
 */
open class NeuralBot(net: Net, protected val rng: Random = Random.Default, var noise: Float = 0f) : Bot {
    protected val ev = Evaluator(net)
    protected var b = Board(6)
    protected val queue = ArrayDeque<Action>()
    private var target: Action.Attack? = null
    val evals get() = ev.evals

    protected fun jitter() = if (noise == 0f) 0f else noise * (rng.nextFloat() - .5f) * 2f
    protected fun isBorder(o: IntArray, t: Int): Boolean { for (u in WorldMap.adj[t]) if (o[u] != o[t]) return true; return false }

    override fun act(g: Game): Action {
        if (b.n != g.n) b = Board(g.n)
        if (queue.isNotEmpty()) { val a = queue.removeFirst(); if (g.legal(a)) return a; queue.clear() }
        val p = g.current
        return when (g.phase) {
            Phase.PLACE -> {
                target = null
                if (g.canExchange(p)) Action.Exchange(Game.bestSet(g.hand[p], g.claimed)!!)
                else { queue.addAll(placements(g)); queue.removeFirst() }
            }
            Phase.ATTACK -> attack(g)
            Phase.OCCUPY -> occupy(g)
            Phase.FORTIFY -> { target = null; queue.addAll(fortifies(g).first); queue.addLast(Action.EndTurn); queue.removeFirst() }
            Phase.OVER -> error("partida terminada")
        }
    }

    fun reset() { queue.clear(); target = null }
    /** Valor de cerrar el turno en esta posición, con el mejor reagrupe. */
    fun endValue(g: Game): Float { if (b.n != g.n) b = Board(g.n); return fortifies(g).second }

    protected fun placeStage(g: Game) = if (g.round <= 2 || g.twoPass) 1 else 0

    protected open fun placements(g: Game): List<Action> {
        val p = g.current; b.load(g, placeStage(g))
        val add = IntArray(WorldMap.size); val pool = g.contPool.copyOf(); var free = g.freePool
        fun spread(amount: Int, cand: List<Int>) {
            var left = amount
            while (left > 0) {
                val k = if (left <= 3) 1 else (left + 2) / 3
                var bt = cand[0]; var bv = -9f
                if (cand.size > 1) for (t in cand) { b.armies[t] += k; val v = ev.value(b, p) + jitter(); b.armies[t] -= k; if (v > bv) { bv = v; bt = t } }
                b.armies[bt] += k; add[bt] += k; left -= k
            }
        }
        for (c in 0 until 6) if (pool[c] > 0) { val m = WorldMap.members[c].toList(); spread(pool[c], m.filter { isBorder(b.owner, it) }.ifEmpty { m }) }
        if (free > 0) { val m = b.owner.indices.filter { b.owner[it] == p }; spread(free, m.filter { isBorder(b.owner, it) }.ifEmpty { m }); free = 0 }
        return add.indices.filter { add[it] > 0 }.map { Action.Place(it, add[it]) }
    }

    /** Valor de plantarse ahora: reagrupar lo mejor posible, cobrar cartas y pasar el turno. Deja [b] en esa posición. */
    protected fun stopValue(g: Game): Pair<List<Action>, Float> = fortifies(g)

    protected fun loadEnd(g: Game) {
        val p = g.current; b.load(g, 1)
        if (g.earnsCard(p, g.conquests) && b.cards[p] < 5) b.cards[p]++
        for (c in g.hand[p]) if (!g.claimed[c] && g.owner[c] == p) b.armies[c] += 3
    }

    protected open fun fortifies(g: Game): Pair<List<Action>, Float> {
        val p = g.current; loadEnd(g)
        val mov = IntArray(WorldMap.size) { if (g.owner[it] == p) g.movable(it) else 0 }
        val res = ArrayList<Action>(); var cur = ev.value(b, p)
        repeat(8) {
            var bf = -1; var bt = -1; var bk = 0; var bv = cur + 1e-5f
            for (a in mov.indices) if (mov[a] > 0) {
                val border = isBorder(b.owner, a)
                for (t in WorldMap.adj[a]) if (b.owner[t] == p) {
                    val m = mov[a]
                    for (k in if (border && m > 1) intArrayOf(m, (m + 1) / 2) else intArrayOf(m)) {
                        b.armies[a] -= k; b.armies[t] += k; val v = ev.value(b, p) + jitter() * .3f; b.armies[a] += k; b.armies[t] -= k
                        if (v > bv) { bv = v; bf = a; bt = t; bk = k }
                    }
                }
            }
            if (bf < 0) return res to cur
            b.armies[bf] -= bk; b.armies[bt] += bk; mov[bf] -= bk; res += Action.Fortify(bf, bt, bk); cur = bv
        }
        return res to cur
    }

    private val own = IntArray(6)
    /** ¿La posición [b] ya es victoria de [p], que acaba de conquistarle un país a [q]? */
    protected fun wins(p: Int, q: Int): Boolean {
        if (b.count[p] >= b.target) return true
        var alive = 0; for (c in b.count) if (c > 0) alive++
        if (alive == 1) return true
        val o = b.myObjective
        if (!b.objectives || o == Objectives.COMMON) return false
        if (Objectives.isDestroy(o)) return q == Objectives.targetOf(o) && b.count[q] == 0
        own.fill(0); for (t in b.owner.indices) if (b.owner[t] == p) own[WorldMap.continentOf[t]]++
        return Objectives.missing(b.owner, p, own, o) == 0
    }

    /** Valor esperado de atacar a->d siguiendo la política de [Battle.keepGoing]. [b] debe estar cargado en etapa 0. */
    protected fun attackValue(a: Int, d: Int, p: Int): Float {
        val x = b.armies[a]; val y = b.armies[d]; val q = b.owner[d]; val w = Battle.pWin(x, y).toFloat()
        var v = 0f
        if (w > 1e-3f) {
            val left = Battle.leftIfWin(x, y).toInt().coerceAtLeast(2); val mv = minOf(3, left - 1)
            b.owner[d] = p; b.count[p]++; b.count[q]--; b.conquests++; b.armies[a] = left - mv; b.armies[d] = mv
            val qc = b.cards[q]; if (b.count[q] == 0) b.cards[q] = 0
            v += w * if (wins(p, q)) 1f else ev.value(b, p)
            b.cards[q] = qc; b.owner[d] = q; b.count[p]--; b.count[q]++; b.conquests--
        }
        if (w < .999f) { b.armies[a] = Math.round(Battle.attIfLose(x, y)).toInt(); b.armies[d] = Math.round(Battle.defIfLose(x, y)).toInt(); v += (1 - w) * ev.value(b, p) }
        b.armies[a] = x; b.armies[d] = y
        return v
    }

    protected open fun attack(g: Game): Action {
        val p = g.current
        target?.let { if (g.owner[it.to] != p && g.armies[it.from] > 1 && Battle.keepGoing(g.armies[it.from], g.armies[it.to])) return it }
        target = null
        val best = chooseAttack(g) ?: return Action.EndAttack
        target = best
        return best
    }

    protected open fun chooseAttack(g: Game): Action.Attack? {
        val p = g.current
        b.load(g, 0)
        var best: Action.Attack? = null; var bv = -9f
        for (a in g.owner.indices) if (g.owner[a] == p && g.armies[a] > 1) for (d in WorldMap.adj[a]) if (g.owner[d] != p && Battle.keepGoing(g.armies[a], g.armies[d])) {
            val v = attackValue(a, d, p) + jitter()
            if (v > bv) { bv = v; best = Action.Attack(a, d) }
        }
        if (best == null) return null
        // Plantarse vale al menos lo que vale sin reagrupar; el reagrupe exacto solo se calcula si la decisión es ajustada.
        loadEnd(g); val stop = ev.value(b, p) + jitter()
        if (bv <= stop) return null
        if (bv < stop + .015f && bv <= stopValue(g).second) return null
        return best
    }

    protected open fun occupy(g: Game): Action {
        val p = g.current; b.load(g, 0)
        val tot = b.armies[g.occFrom] + b.armies[g.occTo]; var bk = 1; var bv = -9f
        for (k in 1..minOf(3, tot - 1)) { b.armies[g.occTo] = k; b.armies[g.occFrom] = tot - k; val v = ev.value(b, p); if (v > bv) { bv = v; bk = k } }
        return Action.Occupy(bk)
    }
}
