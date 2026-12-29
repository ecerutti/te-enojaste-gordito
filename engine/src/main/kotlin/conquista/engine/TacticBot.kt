package conquista.engine

import kotlin.math.ln
import kotlin.random.Random

/**
 * Bot rápido por puntaje: cada decisión suma rasgos de la mesa (continentes, fronteras, rivales por eliminar, cartas,
 * objetivo) multiplicados por pesos. Los pesos no se eligen a mano: salen de una evolución por torneos (ver trainer).
 * Juega una partida entera en milisegundos, así que también sirve para simular a los rivales.
 */
class TacticBot(private val w: FloatArray, private val rng: Random = Random.Default, private val noise: Float = 0f) : Bot {
    private val S = WorldMap.size
    private val own = IntArray(6); private val mineC = IntArray(6); private val foeC = IntArray(6); private val holder = IntArray(6)
    private val goal = FloatArray(6); private val arm = IntArray(6); private val foe = IntArray(S); private val deg = IntArray(S); private val prize = FloatArray(S); private val dist = IntArray(S)
    private var hunt = -1; private var total = 0; private var alive = 0; private var lead = 0
    private var hold: Action.Attack? = null
    private fun jit() = if (noise == 0f) 0f else noise * (rng.nextFloat() - .5f)

    /** Resume la mesa para el jugador que mueve. */
    private fun scan(g: Game) {
        val p = g.current; val o = g.owner; val a = g.armies
        own.fill(0); mineC.fill(0); foeC.fill(0); arm.fill(0); holder.fill(-2); total = 0; alive = 0; lead = -1
        for (t in 0 until S) {
            val c = WorldMap.continentOf[t]; val q = o[t]; arm[q] += a[t]; total += a[t]
            if (q == p) { own[c]++; mineC[c] += a[t] } else foeC[c] += a[t]
            holder[c] = if (holder[c] == -2 || holder[c] == q) q else -1
        }
        for (q in 0 until g.n) if (g.count[q] > 0) { alive++; if (q != p && (lead < 0 || arm[q] + 2 * g.count[q] > arm[lead] + 2 * g.count[lead])) lead = q }
        val obj = g.objective[p]; val occ = g.cfg.objectives && obj in 0 until Objectives.size
        hunt = if (g.cfg.objectives && Objectives.isDestroy(obj) && g.count[Objectives.targetOf(obj)] > 0) Objectives.targetOf(obj) else -1
        for (c in 0 until 6) {
            val m = WorldMap.members[c].size; val sh = own[c].toFloat() / m; val b = WorldMap.bonus[c]
            goal[c] = w[0] * sh + w[1] * sh * sh + w[2] * b / 6f + w[3] * mineC[c] / (mineC[c] + foeC[c] + 1f) + w[4] * ENTRY[c] / 5f + w[5] * m / 10f
            if (occ) { val r = Objectives.need[obj][c]; if (r > 0) goal[c] += w[6] * r / m + w[7] * maxOf(0, r - own[c]) / m }
        }
        val share = arm[p] / (total + 1f) - 1f / alive
        for (t in 0 until S) {
            val c = WorldMap.continentOf[t]; val q = o[t]
            var mx = 0; var k = 0; for (u in WorldMap.adj[t]) if (o[u] != q) { k++; if (o[u] != p || q != p) if (a[u] > mx) mx = a[u] }
            foe[t] = mx; deg[t] = k
            prize[t] = if (q == p) 0f else {
                var v = goal[c] + w[9] * share
                if (holder[c] == q) v += w[8] * WorldMap.bonus[c] / 6f
                if (own[c] == WorldMap.members[c].size - 1) v += w[10] * WorldMap.bonus[c] / 6f
                val left = g.count[q]; if (left <= 5) v += (w[11] + w[12] * g.hand[q].size) / left * minOf(1f, 6f * left / (arm[q] + 1f))
                if (q == lead) v += w[13]; if (q == hunt) v += w[14]
                if (alive == 2) v += w[15]
                v
            }
        }
    }

    fun reset() { hold = null }
    /** Los [k] ataques mejor puntuados, convengan o no. */
    fun ranked(g: Game, k: Int): List<Action.Attack> { scan(g); val l = ArrayList<Pair<Action.Attack, Float>>(); rate(g) { a, v -> l += a to v }; l.sortByDescending { it.second }; return l.take(k).map { it.first } }
    /** Los [k] países propios de frontera donde más conviene poner refuerzos. */
    fun posts(g: Game, k: Int): List<Int> { scan(g); return (0 until S).filter { g.owner[it] == g.current && deg[it] > 0 }.sortedByDescending { post(g, it, g.armies[it]) }.take(k) }

    /** Conveniencia de tener más ejércitos en [t], país propio con [x] ejércitos. */
    private fun post(g: Game, t: Int, x: Int): Float {
        val c = WorldMap.continentOf[t]; val e = foe[t]
        var best = -9f; var weak = 99
        for (u in WorldMap.adj[t]) if (g.owner[u] != g.owner[t]) { if (prize[u] > best) best = prize[u]; if (g.armies[u] < weak) weak = g.armies[u] }
        if (best < -8f) return -9f
        var v = w[16] * goal[c] + w[17] * (e - x).toFloat() / (e + x) + w[18] * ln(1f + x) + w[19] * best + w[20] * deg[t] / 4f + w[21] * (x - weak).toFloat() / (x + weak)
        if (own[c] == WorldMap.members[c].size) v += w[22] * WorldMap.bonus[c] / 6f + w[23] * (if (x <= e) 1f else 0f)
        return v
    }

    private inline fun rate(g: Game, f: (Action.Attack, Float) -> Unit) {
        val p = g.current
        val need = if (g.exchanges[p] >= 3) 2 else 1
        val base = w[24] + (if (g.conquests < need) w[25] else 0f) + w[26] * minOf(g.conquests, 6) / 3f + w[27] * minOf(g.round, 20) / 10f
        for (a in 0 until S) if (g.owner[a] == p && g.armies[a] > 1) { val x = g.armies[a]
            for (d in WorldMap.adj[a]) if (g.owner[d] != p) { val y = g.armies[d]; if (!Battle.keepGoing(x, y)) continue
                val pw = Battle.pWin(x, y).toFloat(); if (pw < .25f) continue
                val left = Battle.leftIfWin(x, y).toFloat()
                var next = 0; for (u in WorldMap.adj[d]) if (g.owner[u] != p && g.armies[u] > next) next = g.armies[u]
                var side = 0; for (u in WorldMap.adj[a]) if (u != d && g.owner[u] != p && g.armies[u] > side) side = g.armies[u]
                val v = base + prize[d] + w[28] * (pw - .7f) + w[29] * (x - 1 - y).toFloat() / (x + y) + w[30] * next / (next + left) + w[31] * side / (side + left) + w[32] * (left / x) + w[33] * ln(left)
                f(Action.Attack(a, d), v) } }
    }

    override fun act(g: Game): Action {
        val p = g.current
        when (g.phase) {
            Phase.PLACE -> {
                hold = null
                if (g.canExchange(p)) return Action.Exchange(Game.bestSet(g.hand[p], g.claimed)!!)
                scan(g)
                val c = g.contPool.indexOfFirst { it > 0 }; val pool = if (c >= 0) g.contPool[c] else g.freePool
                var bt = -1; var bv = -1e9f
                if (c >= 0) { for (t in WorldMap.members[c]) if (g.owner[t] == p) { val v = post(g, t, g.armies[t]) + jit(); if (v > bv) { bv = v; bt = t } } }
                else for (t in 0 until S) if (g.owner[t] == p) { val v = post(g, t, g.armies[t]) + jit(); if (v > bv) { bv = v; bt = t } }
                return Action.Place(bt, if (pool <= 2) pool else (pool + 1) / 2)
            }
            Phase.ATTACK -> {
                hold?.let { if (g.owner[it.to] != p && g.armies[it.from] > 1 && Battle.keepGoing(g.armies[it.from], g.armies[it.to])) return it }
                hold = null; scan(g)
                var bv = 0f; var best: Action.Attack? = null
                rate(g) { a, v -> val u = v + jit(); if (u > bv) { bv = u; best = a } }
                hold = best
                return best ?: Action.EndAttack
            }
            Phase.OCCUPY -> {
                scan(g); val f = g.occFrom; val t = g.occTo; val mx = minOf(3, g.armies[f] + g.armies[t] - 1)
                val x = g.armies[f] + g.armies[t] - 1
                val v = post(g, t, minOf(3, x)) - post(g, f, maxOf(1, x - 2)) + w[34]
                return Action.Occupy(if (v > 0) mx else 1)
            }
            Phase.FORTIFY -> {
                scan(g); dist.fill(99); for (t in 0 until S) if (g.owner[t] == p && deg[t] > 0) dist[t] = 0
                for (k in 1..8) for (t in 0 until S) if (g.owner[t] == p && dist[t] == 99) for (u in WorldMap.adj[t]) if (g.owner[u] == p && dist[u] == k - 1) { dist[t] = k; break }
                var bv = 0f; var bf = -1; var bt = -1
                for (a in 0 until S) if (g.owner[a] == p && g.movable(a) > 0) { val m = g.movable(a)
                    for (t in WorldMap.adj[a]) if (g.owner[t] == p) {
                        val v = if (dist[a] > 0) (if (dist[t] < dist[a]) 5f + (if (dist[t] == 0) post(g, t, g.armies[t]) * .1f else 0f) else -1f)
                        else if (dist[t] > 0) -1f else post(g, t, g.armies[t]) - post(g, a, maxOf(1, g.armies[a] - m)) - w[35]
                        if (v > bv) { bv = v; bf = a; bt = t } } }
                return if (bf < 0) Action.EndTurn else Action.Fortify(bf, bt, g.movable(bf))
            }
            Phase.OVER -> error("partida terminada")
        }
    }

    companion object {
        const val PARAMS = 36
        /** Países de cada continente con vecinos afuera: cuántas entradas hay que defender. */
        private val ENTRY = IntArray(6) { c -> WorldMap.members[c].count { t -> WorldMap.adj[t].any { WorldMap.continentOf[it] != c } } }
        /** Punto de partida razonable, antes de evolucionar. */
        val START = floatArrayOf(1f, 1f, .3f, .5f, -.2f, -.2f, 1.5f, 1f, .8f, 0f, 1.2f, .5f, .3f, .1f, 1f, .3f,
            1f, .8f, .2f, .6f, 0f, .2f, 1f, .5f, -1.6f, .8f, -.1f, 0f, 2f, .5f, -.4f, -.4f, .3f, .1f, 0f, .4f)
        fun load(i: java.io.InputStream) = java.io.DataInputStream(i).let { d -> FloatArray(PARAMS) { d.readFloat() } }
    }
}

/** Pesos evolucionados para cada tipo de partida. */
class Tactics(val dom: FloatArray, val duel: FloatArray, val obj: FloatArray) {
    fun of(c: Config) = if (c.objectives) obj else if (c.players == 2) duel else dom
    companion object { fun load(i: java.io.InputStream) = java.io.DataInputStream(i.buffered()).let { d -> val a = List(3) { FloatArray(TacticBot.PARAMS) { d.readFloat() } }; Tactics(a[0], a[1], a[2]) }; val START = Tactics(TacticBot.START, TacticBot.START, TacticBot.START) }
}
