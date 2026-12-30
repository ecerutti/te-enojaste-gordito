package conquista.engine

import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.*

class RulesTest {
    private val M = WorldMap
    private fun t(id: String) = M.index(id)
    private fun configs() = sequence {
        for (n in 2..6) for (obj in listOf(false, true)) for (rot in listOf(false, true)) for (div in listOf(false, true)) for (des in listOf(false, true))
            if (!obj || n >= 3) yield(Config(n, objectives = obj, destruction = des, rotating = rot, divided = div))
    }
    private fun blank(cfg: Config, seed: Int = 1) = Game.new(cfg, Random(seed)).also { g ->
        g.order = IntArray(cfg.players) { it }; g.objective.fill(Objectives.COMMON)
    }
    private fun give(g: Game, own: (Int) -> Int) { g.count.fill(0); for (x in g.owner.indices) { g.owner[x] = own(x); g.count[own(x)]++; g.armies[x] = 1 } }

    @Test fun mapa() {
        assertEquals(43, M.size); assertEquals(listOf(9, 6, 8, 6, 10, 4), M.members.map { it.size })
        for (a in 0 until 43) { assertTrue(M.adj[a].isNotEmpty()); for (b in M.adj[a]) { assertTrue(a != b); assertTrue(M.adjacent(b, a)) } }
        val seen = hashSetOf(0); val q = ArrayDeque(listOf(0)); while (q.isNotEmpty()) for (b in M.adj[q.removeFirst()]) if (seen.add(b)) q += b
        assertEquals(43, seen.size); assertTrue(M.adjacent(t("CHILE"), t("AUSTRALIA"))); assertTrue(M.adjacent(t("ALASKA"), t("KAMCHATKA"))); assertTrue(M.adjacent(t("GOBI"), t("INDIA")))
    }

    @Test fun dados() {
        // 1 contra 1: gana el atacante solo si saca más: 15/36
        assertEquals(15.0 / 36, Battle.pWin(2, 1), 1e-9)
        for (a in 1..3) for (d in 1..3) assertEquals(1.0, Battle.loss[a][d].sum(), 1e-9)
        // contraste con simulación
        val r = Random(3); var w = 0; val k = 40000
        repeat(k) { var a = 8; var d = 5; while (Battle.keepGoing(a, d)) { val x = List(minOf(3, a - 1)) { r.nextInt(6) }.sortedDescending(); val y = List(minOf(3, d)) { r.nextInt(6) }.sortedDescending(); for (i in 0 until minOf(x.size, y.size)) if (x[i] > y[i]) d-- else a-- }; if (d == 0) w++ }
        assertTrue(abs(w.toDouble() / k - Battle.pWin(8, 5)) < .012)
    }

    @Test fun canjes() {
        assertEquals(listOf(3, 6, 9, 13, 17, 21), (0..5).map { Game.exchangeValueFor(it) })
        assertEquals(2, (0 until 43).count { Game.symbol(it) == 3 })
        val r = Random(1); repeat(3000) { assertNotNull(Game.bestSet((0 until 43).shuffled(r).take(5))) }
    }

    @Test fun repartoEInicio() {
        for (n in 2..6) {
            val g = Game.new(Config(n), Random(n)); assertTrue(g.count.max() - g.count.min() <= 1); assertTrue(g.armies.all { it == 1 }); assertEquals(5, g.freePool)
            repeat(n) { val p = g.current; g.apply(Action.Place(g.owner.indexOf(p), 5)) }
            assertEquals(2, g.round); assertEquals(3, g.freePool)
            repeat(n) { val p = g.current; g.apply(Action.Place(g.owner.indexOf(p), 3)) }
            assertEquals(3, g.round); assertEquals(Phase.ATTACK, g.phase)
            repeat(n) { g.apply(Action.EndAttack); g.apply(Action.EndTurn) }
            assertEquals(Phase.PLACE, g.phase); assertEquals(g.income(g.current), g.poolTotal)
        }
    }

    @Test fun bonusDeContinenteVaAlContinente() {
        val g = blank(Config(2)); val oce = M.members[5].toSet(); give(g, { if (it in oce) 0 else 1 }); g.round = 3; g.step = 1; g.phase = Phase.FORTIFY
        g.apply(Action.EndTurn)
        assertEquals(0, g.current); assertEquals(3, g.freePool); assertEquals(2, g.contPool[5])
        g.apply(Action.Place(t("JAVA"), 2)); assertEquals(0, g.contPool[5]); assertEquals(3, g.freePool)
    }

    @Test fun ocupacionYReagrupe() {
        val g = blank(Config(2)); give(g, { if (it == t("CHILE")) 1 else 0 }); g.round = 5; g.phase = Phase.ATTACK; g.step = 0
        val a = t("ARGENTINA"); val c = t("CHILE"); val u = t("URUGUAY"); val b = t("BRASIL"); val e = t("ESPANA")
        g.owner[e] = 1; g.count[0]--; g.count[1]++; g.armies[a] = 30
        while (g.phase == Phase.ATTACK) g.apply(Action.Attack(a, c))
        assertEquals(Phase.OCCUPY, g.phase); assertFalse(g.legal(Action.Occupy(4))); val tot = g.armies[a] + g.armies[c]
        g.apply(Action.Occupy(3)); assertEquals(3, g.armies[c]); assertEquals(tot, g.armies[a] + g.armies[c])
        g.apply(Action.EndAttack); assertFalse(g.legal(Action.Attack(a, b)))
        g.apply(Action.Fortify(a, u, 5)); assertEquals(6, g.armies[u])
        assertTrue(g.legal(Action.Fortify(u, b, 1)).not() || g.movable(u) == 1); assertEquals(1, g.movable(u))
        // Arrepentirse: vuelve lo movido, sin pasarse, y recién con todo en su lugar se puede volver a atacar.
        assertFalse(g.canReopenAttack); assertEquals(2, g.undoFortify(a, u, 2)); assertEquals(4, g.armies[u]); assertEquals(3, g.undoFortify(a, u, 99)); assertEquals(1, g.armies[u]); assertEquals(0, g.undoFortify(a, u, 1))
        g.reopenAttack(); assertTrue(g.legal(Action.Attack(a, b)) || g.owner[b] == 0); assertEquals(Phase.ATTACK, g.phase); g.apply(Action.EndAttack); assertEquals(0, g.undoFortify(a, u, 5))
        g.apply(Action.EndTurn); assertEquals(1, g.hand[0].size)
    }

    @Test fun cartaPropiaSuma3() {
        val g = blank(Config(2)); give(g, { it % 2 }); g.round = 5; g.phase = Phase.FORTIFY; g.conquests = 1; val c = g.owner.indexOf(0); g.deck.remove(c); g.deck.add(c)
        g.apply(Action.EndTurn); assertEquals(4, g.armies[c]); assertEquals(listOf(c), g.lastBonus)
    }

    /** Con 5 tarjetas se puede jugar sin canjear, pero no se recibe la sexta. */
    @Test fun conCincoTarjetasElCanjeEsOpcional() {
        fun full(): Game { val g = blank(Config(2)); give(g, { it % 2 }); g.round = 5; g.phase = Phase.PLACE; g.freePool = 3; for (c in listOf(0, 1, 2, 3, 4)) { g.deck.remove(c); g.hand[0].add(c) }; return g }
        fun end(g: Game) { g.apply(Action.Place(g.owner.indexOf(0), g.poolTotal)); g.conquests = 1; g.apply(Action.EndAttack); g.apply(Action.EndTurn) }
        val g = full(); assertTrue(g.canExchange(0)); assertTrue(g.legal(Action.Place(g.owner.indexOf(0), 1))); val deck = g.deck.size; end(g); assertEquals(5, g.hand[0].size); assertEquals(-1, g.lastCard); assertEquals(deck, g.deck.size)
        val h = full(); h.apply(Action.Exchange(Game.bestSet(h.hand[0], h.claimed)!!)); assertEquals(6, h.poolTotal); end(h); assertEquals(3, h.hand[0].size); assertTrue(h.lastCard >= 0)
    }

    @Test fun tercerCanjeExigeDosConquistas() {
        val g = blank(Config(2)); assertTrue(g.earnsCard(0, 1)); g.exchanges[0] = 3; assertFalse(g.earnsCard(0, 1)); assertTrue(g.earnsCard(0, 2))
    }

    @Test fun ordenRotativo() {
        val g = blank(Config(4, rotating = true)); g.round = 3; g.phase = Phase.FORTIFY; g.step = 3
        g.apply(Action.EndTurn); assertEquals(listOf(1, 2, 3, 0), g.order.toList()); assertEquals(4, g.round)
        val f = blank(Config(4)); f.round = 3; f.phase = Phase.FORTIFY; f.step = 3; f.apply(Action.EndTurn); assertEquals(listOf(0, 1, 2, 3), f.order.toList())
    }

    @Test fun turnosDivididos() {
        val g = blank(Config(3, divided = true)); g.round = 3; g.phase = Phase.FORTIFY; g.step = 2; g.apply(Action.EndTurn)
        val seq = ArrayList<Pair<Int, Phase>>()
        repeat(6) { seq += g.current to g.phase; if (g.phase == Phase.PLACE) { while (g.phase == Phase.PLACE && g.current == seq.last().first) { val c = g.contPool.indexOfFirst { it > 0 }; val x = g.owner.indices.first { g.owner[it] == g.current && (c < 0 || M.continentOf[it] == c) }; g.apply(Action.Place(x, if (c >= 0) g.contPool[c] else g.freePool)) } } else { g.apply(Action.EndAttack); g.apply(Action.EndTurn) } }
        assertEquals(listOf(0 to Phase.PLACE, 1 to Phase.PLACE, 2 to Phase.PLACE, 0 to Phase.ATTACK, 1 to Phase.ATTACK, 2 to Phase.ATTACK), seq); assertEquals(5, g.round)
    }

    @Test fun objetivos() {
        val names = { i: Int -> "c$i" }
        assertEquals("Ocupar África, 5 países de América del Norte y 4 países de Europa.", Objectives.text(0, names))
        assertEquals("Ocupar Asia y 2 países de América del Sur.", Objectives.text(2, names))
        for (n in 3..6) repeat(300) { val g = Game.new(Config(n, objectives = true), Random(it)); assertEquals(n, g.objective.toSet().size); for (p in 0 until n) { val o = g.objective[p]; assertNotEquals(Objectives.DESTROY + p, o); assertTrue(o in 0..8 || Objectives.targetOf(o) in 0 until n) } }
        repeat(100) { assertTrue(Game.new(Config(5, objectives = true, destruction = false), Random(it)).objective.all { o -> o in 0..8 }) }
        // trío: América del Sur + 7 de Europa + cadena Egipto-Sahara-Zaire
        val own = (M.members[1].toList() + M.members[2].toList().filter { it != t("ISLANDIA") } + listOf(t("SAHARA"), t("EGIPTO"))).toMutableSet()
        val o = IntArray(43) { if (it in own) 0 else 1 }; fun cnt() = IntArray(6) { c -> M.members[c].count { o[it] == 0 } }
        assertEquals(1, Objectives.missing(o, 0, cnt(), 1)); o[t("ZAIRE")] = 0; assertEquals(0, Objectives.missing(o, 0, cnt(), 1))
    }

    @Test fun destruirSoloValeSiLoHaceUno() {
        fun setup(attacker: Int): Game { val g = blank(Config(3, objectives = true)); give(g, { if (it == t("CHILE")) 2 else it % 2 }); g.count.fill(0); g.owner.forEach { g.count[it]++ }
            g.objective[0] = Objectives.DESTROY + 2; g.round = 5; g.step = attacker; g.phase = Phase.ATTACK; val a = t("ARGENTINA"); g.count[g.owner[a]]--; g.owner[a] = attacker; g.count[attacker]++; g.armies[a] = 60
            while (g.phase == Phase.ATTACK && g.owner[t("CHILE")] == 2) g.apply(Action.Attack(a, t("CHILE"))); return g }
        val x = setup(0); assertEquals(0, x.winner); val y = setup(1); assertEquals(-1, y.winner); assertEquals(Objectives.COMMON, y.objective[0])
    }

    @Test fun partidasCompletasEnTodosLosModos() {
        for ((i, cfg) in configs().withIndex()) for (seed in 0 until 4) {
            val rng = Random(seed * 1000 + i); val g = Game.new(cfg, rng); val bots = List(cfg.players) { ClassicBot(rng) }; var guard = 0
            while (g.phase != Phase.OVER && g.round < 200 && guard++ < 200000) {
                val a = bots[g.current].act(g); assertTrue(g.legal(a), "$cfg $a"); g.apply(a)
                assertTrue(g.armies.all { it >= 1 }); for (p in 0 until g.n) assertEquals(g.count[p], g.owner.count { it == p })
                assertEquals(43, g.deck.size + g.hand.sumOf { it.size }); assertEquals(43, (g.deck + g.hand.flatMap { it }).toSet().size); assertTrue(g.hand.all { it.size <= 5 })
                if (g.phase != Phase.OVER) assertTrue(g.alive(g.current))
            }
            if (g.phase == Phase.OVER) assertTrue(g.winner >= 0)
        }
    }

    @Test fun guardarYCargar() {
        for ((i, cfg) in configs().withIndex()) {
            val g = Game.new(cfg, Random(i)); val b = ClassicBot(Random(i)); repeat(150) { if (g.phase != Phase.OVER) g.apply(b.act(g)) }
            fun bytes(x: Game) = java.io.ByteArrayOutputStream().also { x.save(java.io.DataOutputStream(it)) }.toByteArray()
            val a = bytes(g); val h = Game.load(java.io.DataInputStream(a.inputStream()), Random(1)); assertContentEquals(a, bytes(h)); assertEquals(g.cfg, h.cfg)
        }
    }

    @Test fun botNeuronalJuegaLegalYNoMiraLoSecreto() {
        val net = Net(16, 8).also { it.init(java.util.Random(1)) }
        for ((i, cfg) in configs().withIndex()) {
            val g = Game.new(cfg, Random(i)); val bots = List(cfg.players) { NeuralBot(net, Random(it)) }
            while (g.phase != Phase.OVER && g.round < 9) { val a = bots[g.current].act(g); assertTrue(g.legal(a)); g.apply(a) }
        }
        // cambiar objetivos y cartas ajenas no altera lo que ve el bot
        val g = Game.new(Config(4, objectives = true), Random(5)); val h = g.copy(Random(5)); for (p in 0 until 4) if (p != g.current) h.objective[p] = 8 - p
        val e = Evaluator(net); val x = FloatArray(4); val y = FloatArray(4); e.values(Board(4).load(g, 0), x); e.values(Board(4).load(h, 0), y); assertContentEquals(x, y)
        assertEquals(1f, x.sum(), 1e-4f)
    }

    /** Casos contados uno por uno, fuera del juego: dados de cada uno y tiradas en que gana, empata o pierde el atacante. */
    @Test fun porcentajeDeUnaTirada() {
        for ((a, d, w, t, l) in listOf(listOf(1, 1, 15, 0, 21), listOf(1, 2, 55, 0, 161), listOf(1, 3, 225, 0, 1071), listOf(2, 1, 125, 0, 91), listOf(2, 2, 295, 420, 581), listOf(2, 3, 979, 1981, 4816), listOf(3, 1, 855, 0, 441), listOf(3, 2, 2890, 2611, 2275), listOf(3, 3, 16437, 0, 30219))) { val n = (w + t + l).toDouble()
            for (extra in if (d == 3) listOf(0, 9) else listOf(0)) { val r = Battle.roll(a + 1, d + extra); assertEquals(a to d, r.attDice to r.defDice)
                assertEquals(w / n, r.win, 1e-9); assertEquals(t / n, r.tie, 1e-9); assertEquals(l / n, r.lose, 1e-9) } }
        assertEquals(3, Battle.roll(50, 1).attDice)
    }
}
