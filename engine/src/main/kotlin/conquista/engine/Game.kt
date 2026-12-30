package conquista.engine

import kotlin.random.Random

enum class Phase { PLACE, ATTACK, OCCUPY, FORTIFY, OVER }

data class Config(
    val players: Int = 6,
    /** false: dominación mundial. true: objetivos secretos más el objetivo común. */
    val objectives: Boolean = false,
    /** Con objetivos secretos: incluir los de destruir a un color. */
    val destruction: Boolean = true,
    /** Países que dan la victoria a cualquiera: 43 en dominación, 25 como objetivo común. */
    val target: Int = if (objectives) 25 else WorldMap.size,
    val rotating: Boolean = false,
    /** true: primero incorporan todos y después atacan todos. */
    val divided: Boolean = false,
)

sealed class Action {
    data class Exchange(val cards: List<Int>) : Action()
    data class Place(val t: Int, val n: Int) : Action()
    data class Attack(val from: Int, val to: Int) : Action()
    data class Occupy(val n: Int) : Action()
    object EndAttack : Action()
    data class Fortify(val from: Int, val to: Int, val n: Int) : Action()
    object EndTurn : Action()
}

class Roll(val from: Int, val to: Int, val attacker: Int, val defender: Int, val att: IntArray, val def: IntArray, val lossA: Int, val lossD: Int, val conquered: Boolean, val eliminated: Boolean)

/** Estado completo y reglas de una partida. Todas las jugadas (humanas o de bots) pasan por [apply]. */
class Game private constructor(val cfg: Config, var rng: Random) {
    val n get() = cfg.players
    val owner = IntArray(WorldMap.size)
    val armies = IntArray(WorldMap.size)
    val count = IntArray(cfg.players)
    /** Cartas en mano: cada carta es el índice de su país. */
    val hand = Array(cfg.players) { ArrayList<Int>() }
    /** Cartas cuyo premio de +3 ya se cobró. */
    val claimed = BooleanArray(WorldMap.size)
    val exchanges = IntArray(cfg.players)
    var deck = ArrayList<Int>()
    var order = IntArray(cfg.players)
    var round = 1
    /** Paso dentro de la ronda: índice en [order], o dos vueltas si los turnos son divididos. */
    var step = 0
    var phase = Phase.PLACE
    var freePool = 0
    val contPool = IntArray(6)
    var conquests = 0
    var occFrom = -1; var occTo = -1
    /** Ejércitos que ya se reagruparon en este turno y no pueden volver a moverse. */
    val frozen = IntArray(WorldMap.size)
    var winner = -1
    /** Objetivo de cada jugador; es secreto: un bot solo puede mirar el suyo. */
    val objective = IntArray(cfg.players) { Objectives.COMMON }
    var lastRoll: Roll? = null
    var lastCard = -1
    /** País que recibió +3 por tarjeta al terminar el turno anterior. */
    var lastBonus: List<Int> = emptyList()

    val current get() = order[step % n]
    val twoPass get() = cfg.divided && round >= 4
    val steps get() = if (twoPass) 2 * n else n
    fun alive(p: Int) = count[p] > 0
    val aliveCount get() = count.count { it > 0 }
    val poolTotal get() = freePool + contPool.sum()

    fun copy(r: Random = rng): Game {
        val g = Game(cfg, r)
        owner.copyInto(g.owner); armies.copyInto(g.armies); count.copyInto(g.count); claimed.copyInto(g.claimed); exchanges.copyInto(g.exchanges)
        for (i in 0 until n) { g.hand[i].addAll(hand[i]) }
        g.deck = ArrayList(deck); g.order = order.copyOf(); g.round = round; g.step = step; g.phase = phase; g.freePool = freePool
        contPool.copyInto(g.contPool); g.conquests = conquests; g.occFrom = occFrom; g.occTo = occTo; frozen.copyInto(g.frozen); g.winner = winner; objective.copyInto(g.objective)
        return g
    }

    fun baseIncome(p: Int) = maxOf(3, count[p] / 2)
    fun ownsContinent(p: Int, c: Int): Boolean { for (t in WorldMap.members[c]) if (owner[t] != p) return false; return true }
    fun income(p: Int): Int { var s = baseIncome(p); for (c in 0 until 6) if (ownsContinent(p, c)) s += WorldMap.bonus[c]; return s }

    // --- estructura de rondas ---------------------------------------------
    private fun beginStep() {
        lastRoll = null; conquests = 0; frozen.fill(0); freePool = 0; contPool.fill(0); occFrom = -1; occTo = -1
        val p = current
        when {
            round == 1 -> { phase = Phase.PLACE; freePool = 5 }
            round == 2 -> { phase = Phase.PLACE; freePool = 3 }
            round == 3 -> phase = Phase.ATTACK
            twoPass && step >= n -> phase = Phase.ATTACK
            else -> {
                phase = Phase.PLACE; freePool = baseIncome(p)
                for (c in 0 until 6) if (ownsContinent(p, c)) contPool[c] = WorldMap.bonus[c]
            }
        }
    }

    private fun advance() {
        do {
            step++
            if (step >= steps) {
                if (cfg.rotating && round >= 3) order = IntArray(n) { order[(it + 1) % n] }
                step = 0; round++
            }
        } while (!alive(current))
        beginStep()
    }

    // --- cartas -------------------------------------------------------------
    fun exchangeValue(p: Int) = exchangeValueFor(exchanges[p])
    fun canExchange(p: Int) = phase == Phase.PLACE && round >= 4 && bestSet(hand[p]) != null
    /** Con [HAND] tarjetas el canje no es obligatorio, pero hasta hacerlo no se recibe otra. */
    fun handFull(p: Int) = hand[p].size >= HAND

    fun legal(a: Action): Boolean {
        val p = current
        return when (a) {
            is Action.Exchange -> phase == Phase.PLACE && round >= 4 && a.cards.size == 3 && a.cards.distinct().size == 3 && hand[p].containsAll(a.cards) && isSet(a.cards[0], a.cards[1], a.cards[2])
            is Action.Place -> phase == Phase.PLACE && a.n > 0 && a.t in owner.indices && owner[a.t] == p && a.n <= freePool + contPool[WorldMap.continentOf[a.t]]
            is Action.Attack -> phase == Phase.ATTACK && a.from in owner.indices && a.to in owner.indices && owner[a.from] == p && owner[a.to] != p && armies[a.from] > 1 && WorldMap.adjacent(a.from, a.to)
            is Action.Occupy -> phase == Phase.OCCUPY && a.n in 1..minOf(3, armies[occFrom] + armies[occTo] - 1)
            Action.EndAttack -> phase == Phase.ATTACK
            is Action.Fortify -> phase == Phase.FORTIFY && a.n > 0 && a.from in owner.indices && a.to in owner.indices && owner[a.from] == p && owner[a.to] == p && WorldMap.adjacent(a.from, a.to) && a.n <= movable(a.from)
            Action.EndTurn -> phase == Phase.FORTIFY
        }
    }
    fun movable(t: Int) = minOf(armies[t] - 1, armies[t] - frozen[t]).coerceAtLeast(0)

    fun apply(a: Action) {
        require(legal(a)) { "Jugada ilegal $a en $phase, ronda $round" }
        val p = current
        when (a) {
            is Action.Exchange -> {
                freePool += exchangeValue(p); exchanges[p]++
                for (c in a.cards) { hand[p].remove(c); claimed[c] = false; deck.add(rng.nextInt(deck.size + 1), c) }
            }
            is Action.Place -> {
                val c = WorldMap.continentOf[a.t]; val k = minOf(a.n, contPool[c])
                contPool[c] -= k; freePool -= a.n - k; armies[a.t] += a.n
                if (poolTotal == 0) if (round <= 2 || twoPass) advance() else phase = Phase.ATTACK
            }
            is Action.Attack -> {
                val na = minOf(3, armies[a.from] - 1); val nd = minOf(3, armies[a.to])
                val x = IntArray(na) { rng.nextInt(1, 7) }.also { it.sortDescending() }; val y = IntArray(nd) { rng.nextInt(1, 7) }.also { it.sortDescending() }
                var la = 0; var ld = 0
                for (i in 0 until minOf(na, nd)) if (x[i] > y[i]) ld++ else la++
                armies[a.from] -= la; armies[a.to] -= ld
                val q = owner[a.to]; val conq = armies[a.to] == 0; var elim = false
                if (conq) {
                    owner[a.to] = p; count[p]++; count[q]--; conquests++
                    armies[a.from]--; armies[a.to] = 1; occFrom = a.from; occTo = a.to
                    if (count[q] == 0) { elim = true; for (c in hand[q]) { claimed[c] = false; deck.add(rng.nextInt(deck.size + 1), c) }; hand[q].clear() }
                    phase = if (armies[a.from] > 1) Phase.OCCUPY else Phase.ATTACK
                    if (won(p, if (elim) q else -1)) { winner = p; phase = Phase.OVER }
                    else if (elim) for (z in 0 until n) if (objective[z] == Objectives.DESTROY + q) objective[z] = Objectives.COMMON
                }
                lastRoll = Roll(a.from, a.to, p, q, x, y, la, ld, conq, elim)
            }
            is Action.Occupy -> { val t = armies[occFrom] + armies[occTo]; armies[occTo] = a.n; armies[occFrom] = t - a.n; phase = Phase.ATTACK }
            Action.EndAttack -> phase = Phase.FORTIFY
            is Action.Fortify -> { armies[a.from] -= a.n; armies[a.to] += a.n; frozen[a.to] += a.n }
            Action.EndTurn -> { settleCards(p); advance() }
        }
    }

    /** Deshace hasta [n] ejércitos de un reagrupe [from] → [to] hecho en este mismo turno. Devuelve cuántos volvieron. */
    fun undoFortify(from: Int, to: Int, n: Int): Int {
        val k = if (phase == Phase.FORTIFY) minOf(n, frozen[to], armies[to] - 1).coerceAtLeast(0) else 0
        armies[to] -= k; frozen[to] -= k; armies[from] += k; return k
    }
    /** Vuelve de reagrupar a atacar, si en el turno todavía no se movió nada (o se deshizo todo). */
    val canReopenAttack get() = phase == Phase.FORTIFY && frozen.all { it == 0 }
    fun reopenAttack() { if (canReopenAttack) phase = Phase.ATTACK }

    private fun won(p: Int, eliminated: Int): Boolean {
        if (count[p] >= cfg.target || aliveCount == 1) return true
        val o = objective[p]
        if (!cfg.objectives || o == Objectives.COMMON) return false
        if (Objectives.isDestroy(o)) return eliminated == Objectives.targetOf(o)
        val own = IntArray(6); for (t in owner.indices) if (owner[t] == p) own[WorldMap.continentOf[t]]++
        return Objectives.missing(owner, p, own, o) == 0
    }

    private fun settleCards(p: Int) {
        lastCard = -1
        val got = ArrayList<Int>()
        if (earnsCard(p, conquests) && deck.isNotEmpty() && !handFull(p)) { lastCard = deck.removeAt(deck.size - 1); hand[p].add(lastCard) }
        for (c in hand[p]) if (!claimed[c] && owner[c] == p) { claimed[c] = true; armies[c] += 3; got += c }
        lastBonus = got
    }
    fun earnsCard(p: Int, conq: Int) = conq >= if (exchanges[p] >= 3) 2 else 1

    /** Guarda la partida completa (sin el generador de azar, que se renueva al cargar). */
    fun save(o: java.io.DataOutputStream) = with(o) {
        fun ints(a: IntArray) = a.forEach { writeInt(it) }
        fun list(a: List<Int>) { writeInt(a.size); a.forEach { writeInt(it) } }
        writeInt(SAVE); writeInt(cfg.players); writeInt(cfg.target); writeBoolean(cfg.objectives); writeBoolean(cfg.destruction); writeBoolean(cfg.rotating); writeBoolean(cfg.divided)
        ints(owner); ints(armies); ints(count); ints(exchanges); ints(objective); ints(order); ints(contPool); ints(frozen); claimed.forEach { writeBoolean(it) }
        hand.forEach { list(it) }; list(deck)
        intArrayOf(round, step, phase.ordinal, freePool, conquests, occFrom, occTo, winner).forEach { writeInt(it) }
    }

    companion object {
        private const val SAVE = 0x43500001
        const val HAND = 5
        fun load(i: java.io.DataInputStream, rng: Random = Random.Default): Game = with(i) {
            fun ints(a: IntArray) { for (k in a.indices) a[k] = readInt() }
            fun list(a: ArrayList<Int>) { a.clear(); repeat(readInt()) { a.add(readInt()) } }
            require(readInt() == SAVE) { "partida guardada de otra versión" }
            val n = readInt(); val t = readInt()
            val g = Game(Config(n, objectives = readBoolean(), destruction = readBoolean(), rotating = readBoolean(), divided = readBoolean(), target = t), rng)
            ints(g.owner); ints(g.armies); ints(g.count); ints(g.exchanges); ints(g.objective); ints(g.order); ints(g.contPool); ints(g.frozen); for (k in g.claimed.indices) g.claimed[k] = readBoolean()
            g.hand.forEach { list(it) }; list(g.deck)
            g.round = readInt(); g.step = readInt(); g.phase = Phase.entries[readInt()]; g.freePool = readInt(); g.conquests = readInt(); g.occFrom = readInt(); g.occTo = readInt(); g.winner = readInt()
            g
        }

        /** Símbolo de la carta: 0 galeón, 1 cañón, 2 globo, 3 comodín. */
        fun symbol(card: Int) = if (card % 21 == 20) 3 else card % 3
        fun exchangeValueFor(k: Int) = if (k < 3) 3 * (k + 1) else 9 + 4 * (k - 2)
        fun isSet(a: Int, b: Int, c: Int): Boolean {
            val x = symbol(a); val y = symbol(b); val z = symbol(c)
            if (x == 3 || y == 3 || z == 3) return true
            return (x == y && y == z) || (x != y && y != z && x != z)
        }
        /** Mejor trío para canjear: gasta primero cartas ya cobradas y evita usar comodines. */
        fun bestSet(h: List<Int>, claimed: BooleanArray? = null): List<Int>? {
            var best: List<Int>? = null; var bs = Int.MAX_VALUE
            for (i in h.indices) for (j in i + 1 until h.size) for (k in j + 1 until h.size) if (isSet(h[i], h[j], h[k])) {
                val s = listOf(h[i], h[j], h[k]).sumOf { (if (symbol(it) == 3) 10 else 0) + (if (claimed != null && !claimed[it]) 3 else 0) }
                if (s < bs) { bs = s; best = listOf(h[i], h[j], h[k]) }
            }
            return best
        }

        fun new(cfg: Config, rng: Random): Game {
            require(cfg.players in 2..6)
            require(!cfg.objectives || cfg.players >= 3) { "los objetivos secretos necesitan al menos 3 jugadores" }
            val g = Game(cfg, rng)
            val t = (0 until WorldMap.size).shuffled(rng); val seats = (0 until cfg.players).shuffled(rng)
            t.forEachIndexed { i, x -> g.owner[x] = seats[i % cfg.players]; g.armies[x] = 1; g.count[seats[i % cfg.players]]++ }
            g.order = (0 until cfg.players).shuffled(rng).toIntArray()
            g.deck = ArrayList((0 until WorldMap.size).shuffled(rng))
            if (cfg.objectives) {
                val free = ((0 until Objectives.size) + (if (cfg.destruction) (0 until cfg.players).map { Objectives.DESTROY + it } else emptyList())).shuffled(rng).toMutableList()
                for (p in 0 until cfg.players) { val o = free.first { it != Objectives.DESTROY + p }; free.remove(o); g.objective[p] = o }
            }
            g.beginStep()
            return g
        }
    }
}
