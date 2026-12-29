package conquista.engine

import kotlin.math.ln

/**
 * Posición tal como la ve la red. `stage` 0: [mover] está por atacar; 1: [mover] terminó su etapa.
 * dist[p]: turnos que faltan para que p vuelva a jugar.
 */
class Board(val n: Int) {
    val owner = IntArray(WorldMap.size)
    val armies = IntArray(WorldMap.size)
    val count = IntArray(n)
    val cards = IntArray(n)
    val exch = IntArray(n)
    val dist = IntArray(n)
    var mover = 0
    var stage = 0
    var conquests = 0
    var round = 0
    /** Jugador desde cuya información se mira la mesa: solo se conoce su objetivo. */
    var me = 0
    var myObjective = Objectives.COMMON
    var objectives = false
    var target = WorldMap.size

    fun load(g: Game, stage: Int): Board {
        g.owner.copyInto(owner); g.armies.copyInto(armies); g.count.copyInto(count); g.exchanges.copyInto(exch)
        for (p in 0 until n) cards[p] = g.hand[p].size
        mover = g.current; this.stage = stage; conquests = g.conquests; round = g.round
        me = g.current; myObjective = g.objective[me]; objectives = g.cfg.objectives; target = g.cfg.target
        distances(g, dist)
        return this
    }
    /** Mesa vista por [viewer] cuando el jugador de turno todavía no hizo nada: equivale a que el anterior recién terminó. */
    fun loadStart(g: Game, viewer: Int): Board { load(g, 1); conquests = 0; see(g, viewer); distances(g, dist, 0); return this }
    fun see(g: Game, viewer: Int) { me = viewer; myObjective = g.objective[viewer] }
    fun set(b: Board) {
        b.owner.copyInto(owner); b.armies.copyInto(armies); b.count.copyInto(count); b.cards.copyInto(cards); b.exch.copyInto(exch); b.dist.copyInto(dist)
        mover = b.mover; stage = b.stage; conquests = b.conquests; round = b.round
        me = b.me; myObjective = b.myObjective; objectives = b.objectives; target = b.target
    }

    companion object {
        private fun distances(g: Game, d: IntArray, from: Int = 1) {
            d.fill(0); var k = 1; val n = g.n; val seen = BooleanArray(n)
            var step = g.step + from; var order = g.order; var round = g.round; var guard = 0
            while (guard++ < 3 * n + 2) {
                val steps = if (g.cfg.divided && round >= 4) 2 * n else n
                if (step >= steps) { if (g.cfg.rotating && round >= 3) { val o = order; order = IntArray(n) { o[(it + 1) % n] } }; step = 0; round++ }
                val p = order[step % n]; step++
                if (g.alive(p) && !seen[p]) { seen[p] = true; d[p] = k++ }
            }
        }
    }
}

/** Convierte un [Board] en la entrada de la red, desde el punto de vista de cada jugador. */
class Features {
    val sparseIdx = IntArray(3 * WorldMap.size)
    val sparseVal = FloatArray(3 * WorldMap.size)
    var sparseN = 0
    val dense = FloatArray(DENSE)

    // resumen por jugador, calculado una vez por posición
    private val arm = IntArray(6); private val inc = IntArray(6); private val stack = IntArray(6)
    private val cOwn = Array(6) { IntArray(6) }; private val cArm = Array(6) { IntArray(6) }; private val cTot = IntArray(6)
    private val brd = IntArray(6); private val brdArm = IntArray(6); private val threat = FloatArray(6); private val opp = FloatArray(6)
    private val safe = FloatArray(6); private val attackable = IntArray(6); private val linked = IntArray(6)
    private val contThreat = Array(6) { FloatArray(6) }
    private var total = 0; private var totInc = 0

    /** Países que le faltan a [p] por continente ya contados en [prepare]. */
    fun ownByContinent(p: Int) = cOwn[p]

    fun prepare(b: Board) {
        val n = b.n; val S = WorldMap.size
        for (p in 0 until n) {
            arm[p] = 0; stack[p] = 0; cOwn[p].fill(0); cArm[p].fill(0); contThreat[p].fill(0f); brd[p] = 0; brdArm[p] = 0
            threat[p] = 0f; opp[p] = 0f; safe[p] = 0f; attackable[p] = 0; linked[p] = 0
        }
        cTot.fill(0); total = 0
        for (t in 0 until S) {
            val p = b.owner[t]; val a = b.armies[t]; val c = WorldMap.continentOf[t]
            arm[p] += a; if (a > stack[p]) stack[p] = a; cOwn[p][c]++; cArm[p][c] += a; cTot[c] += a; total += a
            var mx = 0; var best = 0f; var own = 0
            for (u in WorldMap.adj[t]) {
                if (b.owner[u] == p) { own++; continue }
                val e = b.armies[u]; if (e > mx) mx = e
                val w = PWIN[minOf(a, CAP) * (CAP + 1) + minOf(e, CAP)]; if (w > best) best = w
                if (w > .6f) attackable[p]++
            }
            linked[p] += own
            if (mx > 0) {
                brd[p]++; brdArm[p] += a; opp[p] += best
                val th = PWIN[minOf(mx, CAP) * (CAP + 1) + minOf(a, CAP)]; threat[p] += th; contThreat[p][c] += th
            } else safe[p] += (a - 1)
        }
        totInc = 0
        for (p in 0 until n) if (b.count[p] > 0) {
            var i = maxOf(3, b.count[p] / 2)
            for (c in 0 until 6) if (cOwn[p][c] == WorldMap.members[c].size) i += WorldMap.bonus[c]
            inc[p] = i; totInc += i
        } else inc[p] = 0
    }

    fun forPlayer(b: Board, p: Int) {
        var k = 0
        for (t in 0 until WorldMap.size) {
            val l = LOG[minOf(b.armies[t], LOG.size - 1)]
            if (b.owner[t] == p) { sparseIdx[k] = t; sparseVal[k++] = 1f; sparseIdx[k] = 43 + t; sparseVal[k++] = l }
            else { sparseIdx[k] = 86 + t; sparseVal[k++] = l }
        }
        val mine = p == b.me && b.objectives; val obj = if (mine) b.myObjective else Objectives.COMMON
        val hunt = if (Objectives.isDestroy(obj) && b.count[Objectives.targetOf(obj)] > 0) Objectives.targetOf(obj) else -1
        if (hunt >= 0) for (t in 0 until WorldMap.size) if (b.owner[t] == hunt) { sparseIdx[k] = 129 + t; sparseVal[k++] = LOG[minOf(b.armies[t], LOG.size - 1)] }
        sparseN = k
        val d = dense; val n = b.n; var i = 0
        var bestArm = 0; var bestInc = 0; var alive = 0; var bestCards = 0
        for (q in 0 until n) if (b.count[q] > 0) { alive++; if (q != p) { if (arm[q] > bestArm) bestArm = arm[q]; if (inc[q] > bestInc) bestInc = inc[q]; if (b.cards[q] > bestCards) bestCards = b.cards[q] } }
        for (c in 0 until 6) {
            val m = WorldMap.members[c].size
            var en = 0; for (q in 0 until n) if (q != p && cOwn[q][c] > en) en = cOwn[q][c]
            d[i++] = cOwn[p][c].toFloat() / m; d[i++] = cArm[p][c].toFloat() / cTot[c]
            d[i++] = if (cOwn[p][c] == m) 1f else 0f; d[i++] = if (en == m) 1f else 0f
            d[i++] = if (cOwn[p][c] == m) contThreat[p][c] / 2f else 0f
        }
        d[i++] = b.count[p] / 43f; d[i++] = arm[p].toFloat() / total; d[i++] = inc[p].toFloat() / totInc; d[i++] = inc[p] / 20f
        d[i++] = bestArm.toFloat() / total; d[i++] = bestInc.toFloat() / totInc; d[i++] = arm[p].toFloat() / (arm[p] + bestArm + 1)
        d[i++] = alive / 6f; d[i++] = if (alive == 2) 1f else 0f; d[i++] = ln(1f + total) / 6f
        val ex = Game.exchangeValueFor(b.exch[p])
        d[i++] = b.cards[p] / 5f; d[i++] = SET_P[minOf(5, b.cards[p])]; d[i++] = SET_P[minOf(5, b.cards[p])] * ex / (inc[p] + 5f); d[i++] = ex / 30f; d[i++] = bestCards / 5f
        val me = b.mover == p
        d[i++] = if (me && b.stage == 0) 1f else 0f; d[i++] = if (b.stage == 0) 1f else 0f
        d[i++] = if (me && b.stage == 0 && b.conquests > 0) 1f else 0f; d[i++] = if (me && b.stage == 0 && b.conquests > 1) 1f else 0f
        d[i++] = b.dist[p] / 6f; d[i++] = if (b.dist[p] == 1) 1f else 0f
        d[i++] = brd[p] / 20f; d[i++] = brdArm[p] / (arm[p] + 1f); d[i++] = safe[p] / (arm[p] + 1f)
        d[i++] = threat[p] / 8f; d[i++] = threat[p] / (b.count[p] + 1f); d[i++] = opp[p] / 8f; d[i++] = attackable[p] / 10f
        d[i++] = stack[p] / (arm[p] + 1f); d[i++] = linked[p] / 60f; d[i++] = minOf(b.round, 30) / 30f
        d[i++] = ln(1f + arm[p]) / 5f
        // --- condición de victoria
        val left = b.target - b.count[p]
        d[i++] = if (b.objectives) 1f else 0f; d[i++] = if (mine) 1f else 0f
        d[i++] = left / 43f; d[i++] = if (left <= 1) 1f else 0f; d[i++] = if (left <= 3) 1f else 0f; d[i++] = if (left <= 6) 1f else 0f
        var miss = 12; var avg = 0f
        if (b.objectives) {
            if (mine) { if (obj in 0 until Objectives.size) miss = Objectives.missing(b.owner, p, cOwn[p], obj); avg = miss.toFloat() }
            else { // se ignora su carta: se mira el objetivo público que tiene más cerca
                var s = 0
                for (o in 0 until Objectives.size) if (o != b.myObjective) { val m = Objectives.missing(b.owner, p, cOwn[p], o); if (m < miss) miss = m; s += m }
                avg = s / 9f
            }
        }
        d[i++] = if (b.objectives) miss / 12f else 0f; d[i++] = if (miss <= 1) 1f else 0f; d[i++] = if (miss <= 2) 1f else 0f; d[i++] = if (miss <= 4) 1f else 0f; d[i++] = avg / 12f
        for (c in 0 until 6) {
            val r = if (obj in 0 until Objectives.size) Objectives.need[obj][c] else 0; val m = WorldMap.members[c].size
            d[i++] = r.toFloat() / m; d[i++] = maxOf(0, r - cOwn[p][c]).toFloat() / m
        }
        if (hunt >= 0) { d[i++] = 1f; d[i++] = b.count[hunt] / 43f; d[i++] = arm[hunt].toFloat() / total; d[i++] = if (b.count[hunt] <= 3) 1f else 0f }
        else { d[i++] = 0f; d[i++] = 0f; d[i++] = 0f; d[i++] = 0f }
        check(i == DENSE)
    }

    companion object {
        const val SPARSE = 172
        const val DENSE = 89
        private const val CAP = 40
        private val LOG = FloatArray(400) { ln(1f + it) / 3f }
        private val PWIN = FloatArray((CAP + 1) * (CAP + 1)) { val a = it / (CAP + 1); val d = it % (CAP + 1); if (a < 1 || d < 1) 0f else Battle.pWin(a, d).toFloat() }
        /** Probabilidad aproximada de tener un trío con k cartas. */
        private val SET_P = floatArrayOf(0f, 0f, 0f, .42f, .82f, 1f)
    }
}
