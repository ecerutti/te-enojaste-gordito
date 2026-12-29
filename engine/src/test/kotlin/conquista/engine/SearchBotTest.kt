package conquista.engine

import kotlin.random.Random
import kotlin.test.*

class SearchBotTest {
    private val net = Net(16, 8).also { it.init(java.util.Random(3)) }

    @Test fun juegaLegalEnTodosLosModosSinTocarLaPartida() {
        for (n in 2..6) for (obj in listOf(false, true)) for (div in listOf(false, true)) {
            if (obj && n < 3) continue
            val g = Game.new(Config(n, objectives = obj, divided = div, rotating = n % 2 == 0), Random(n)); val bots = List(n) { SearchBot(net, Tactics.START, Random(it), 4, 4) }
            while (g.phase != Phase.OVER && g.round < 7) {
                val before = java.io.ByteArrayOutputStream().also { g.save(java.io.DataOutputStream(it)) }.toByteArray()
                val a = bots[g.current].act(g)
                assertContentEquals(before, java.io.ByteArrayOutputStream().also { g.save(java.io.DataOutputStream(it)) }.toByteArray(), "pensar no debe modificar la partida")
                assertTrue(g.legal(a), "$a"); g.apply(a)
            }
        }
    }

    @Test fun noDependeDeLosDadosReales() {
        // Mismo estado y misma semilla del bot, distinto azar de la partida: decide lo mismo.
        val base = Game.new(Config(4), Random(9)); val c = ClassicBot(Random(1)); while (base.round < 5) base.apply(c.act(base)); while (base.phase != Phase.ATTACK) base.apply(c.act(base))
        val clock = { 0L }
        val x = SearchBot(net, Tactics.START, Random(7), 1000, 8, clock = clock).act(base.copy(Random(1))); val y = SearchBot(net, Tactics.START, Random(7), 1000, 8, clock = clock).act(base.copy(Random(2)))
        assertEquals(x, y)
    }

    @Test fun noEspiaCartasNiObjetivosAjenos() {
        // Mismas cantidades de cartas pero otras cartas y otros objetivos en manos rivales: decide lo mismo.
        val base = Game.new(Config(4, objectives = true), Random(5)); val c = ClassicBot(Random(1)); while (base.round < 7) base.apply(c.act(base)); while (base.phase != Phase.ATTACK) base.apply(c.act(base))
        val p = base.current; val other = base.copy(Random(3)); val q = (0 until 4).first { it != p && other.hand[it].isNotEmpty() }
        val x = other.hand[q][0]; other.hand[q][0] = other.deck[0]; other.deck[0] = x
        for (k in 0 until 4) if (k != p) other.objective[k] = (other.objective[k] + 1).coerceAtMost(8).coerceAtLeast(0)
        assertEquals(SearchBot(net, Tactics.START, Random(7), 1000, 12, clock = { 0L }).act(base), SearchBot(net, Tactics.START, Random(7), 1000, 12, clock = { 0L }).act(other))
    }

    @Test fun ganaCuandoTieneLaVictoriaServida() {
        val g = Game.new(Config(2), Random(1)); val last = WorldMap.index("CHILE"); val arg = WorldMap.index("ARGENTINA")
        g.owner.fill(0); g.owner[last] = 1; g.count[0] = 42; g.count[1] = 1; g.armies.fill(1); g.armies[arg] = 30; g.order = intArrayOf(0, 1); g.round = 6; g.step = 0; g.phase = Phase.ATTACK
        for (b in listOf(NeuralBot(net, Random(1)), SearchBot(net, Tactics.START, Random(1), 50, 8), TacticBot(TacticBot.START, Random(1)))) { val h = g.copy(Random(4)); var k = 0; while (h.phase != Phase.OVER && k++ < 60 && h.current == 0) h.apply(b.act(h)); assertEquals(0, h.winner) }
    }
}
