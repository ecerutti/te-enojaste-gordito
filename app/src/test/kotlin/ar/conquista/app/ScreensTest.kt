package ar.conquista.app

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import conquista.engine.*
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.Test

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@org.robolectric.annotation.Config(sdk = [34], qualifiers = "w860dp-h384dp-land-xhdpi")
abstract class Screens {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    protected val app get() = ApplicationProvider.getApplicationContext<Application>()
    protected lateinit var vm: GameModel; protected lateinit var geo: Geo

    protected fun show() { vm = GameModel(app); vm.chooseSpeed(Speed.INSTANT); rule.mainClock.autoAdvance = false; geo = Geo(app); rule.setContent { AppRoot(vm, geo) }; step() }
    protected fun step(ms: Long = 700) { repeat(2) { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); rule.mainClock.advanceTimeBy(ms / 2) } }
    protected fun shot(n: String) { step(); screen(n) }
    /** Captura con las capas ya dibujadas, igual que un teléfono. Redibujar la ventana entera escondería una capa que quedó vieja. */
    protected fun screen(n: String): Bitmap { val w = rule.activity.window; val b = Bitmap.createBitmap(w.decorView.width, w.decorView.height, Bitmap.Config.ARGB_8888); var ok = -1; System.setProperty("robolectric.pixelCopyRenderMode", "hardware")
        rule.runOnUiThread { android.view.PixelCopy.request(w, b, { ok = it }, android.os.Handler(android.os.Looper.getMainLooper())) }; val end = System.currentTimeMillis() + 5000; while (ok < 0 && System.currentTimeMillis() < end) org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(android.view.PixelCopy.SUCCESS, ok); File("build/capturas").mkdirs(); File("build/capturas/$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }; return b }
    /** Deja jugar a los bots hasta que le toque al humano. */
    protected fun untilHuman(secs: Int = 40) { val end = System.currentTimeMillis() + secs * 1000; while (!vm.humanTurn && vm.g!!.phase != Phase.OVER && System.currentTimeMillis() < end) { vm.keepCard(); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20)); Thread.sleep(1) }; step(50) }
    protected fun tapText(t: String) { rule.onAllNodesWithText(t, substring = t.endsWith(" ")).onFirst().performClick(); step(100) }
    protected fun setup(n: Int, k: Kind, obj: Boolean = false) = Setup(listOf(Seat("Vos", Kind.HUMAN)) + (1 until n).map { Seat(BOT_NAMES[it - 1], k, it) }, obj, true, true, false)
    protected fun placeAll() { val g = vm.g!!; val t = g.owner.indices.filter { g.owner[it] == g.current }.maxBy { x -> WorldMap.adj[x].count { g.owner[it] != g.current } }
        while (true) { val c = vm.batchContinent; vm.place(if (c >= 0) WorldMap.members[c][0] else t, 99); assertEquals(0, vm.poolLeft()); if (vm.lastBatch) break; vm.nextBatch() } }
    /** Mover, arrepentirse, volver a atacar y reagrupar de nuevo: nada queda firme hasta terminar el turno. */
    protected fun regroup() {
        val g = vm.g!!; assertEquals(Phase.FORTIFY, g.phase)
        val a = g.owner.indices.filter { t -> g.owner[t] == 0 && WorldMap.adj[t].any { g.owner[it] == 0 } }.maxBy { g.movable(it) }
        if (g.movable(a) == 0) g.armies[a] += 4   // con mala suerte en los dados no quedó nada para mover
        val before = g.armies.toList(); val b = WorldMap.adj[a].first { g.owner[it] == 0 }; val n = g.movable(a); assertTrue(n > 0)
        fun press(d: String) { rule.onNodeWithContentDescription(d).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); step(100) }
        // Al elegir el par ya figura uno; pasar de largo con las flechas lo devuelve.
        vm.tap(a); vm.tap(b); step(100); assertEquals(1, vm.moved(a, b)); assertEquals(before[b] + 1, g.armies[b]); shot("10a_arranca_en_uno"); vm.unshift(1); assertEquals(before, g.armies.toList())
        // Cada toque más sobre el que recibe pasa otro, como el +, hasta que el que manda queda con uno; de ahí no pasa ni se suelta.
        vm.release(); vm.tap(a); repeat(n + 2) { k -> vm.tap(b); val m = minOf(k + 1, n); assertEquals(m, vm.moved(a, b)); assertEquals(before[b] + m, g.armies[b]); assertEquals(before[a] - m, g.armies[a]); assertEquals(a to b, vm.from to vm.to) }
        vm.unshift(99); assertEquals(before, g.armies.toList())
        vm.release(); vm.cycleFrom(1); assertEquals(1, vm.moves.values.sum()); repeat(5) { vm.cycleTo(1) }; assertEquals(1, vm.moves.values.sum()); vm.unshift(1); assertEquals(before, g.armies.toList()); vm.release()
        vm.tap(a); vm.tap(b); step(100); tapText("Todos"); assertEquals(1, g.armies[a]); shot("10b_reagrupado")
        press("Quitar uno"); assertEquals(2, g.armies[a]); assertEquals(n - 1, vm.moved(a, b)); tapText("Listo"); assertEquals(-1, vm.from); assertEquals(n - 1, vm.moved(a, b)); shot("10c_sin_elegir"); tapText("Deshacer todo"); assertEquals(before, g.armies.toList()); assertTrue(vm.moves.isEmpty())
        tapText("Volver a atacar"); assertEquals(Phase.ATTACK, g.phase); vm.endAttack(); step(100); vm.tap(a); vm.tap(b); vm.shift(99); vm.tap(b); assertEquals(b, vm.to); step(100)
    }
}

/** Recorre las pantallas reales y guarda capturas en app/build/capturas. */
class ScreensTest : Screens() {
    @Test fun menuYConfiguracion() {
        show(); shot("01_menu"); tapText("Nueva partida"); shot("02_nueva"); tapText("Saladino"); assertEquals(1, rule.onAllNodesWithText("Vacío").fetchSemanticsNodes().size); tapText("Objetivos secretos"); shot("03_nueva_objetivos"); tapText("Comenzar"); assertEquals(Screen.GAME, vm.screen); assertTrue(vm.g!!.cfg.objectives); assertEquals(listOf(0, 1, 2, 3, 4), vm.seats.map { it.color }); assertEquals(5, vm.g!!.n)
    }

    @Test fun turnoCompletoDelHumano() {
        show(); vm.start(setup(6, Kind.GENERAL), Random(4)); untilHuman(); assertEquals(Phase.PLACE, vm.g!!.phase); shot("04_incorporar")
        // Tocar un país solo lo elige; se suma y se resta con + y −, y las flechas cambian de país.
        val mine = vm.g!!.owner.indices.first { vm.g!!.owner[it] == 0 }; vm.tap(mine); step(100); assertEquals(5, vm.poolLeft())
        fun press(d: String) { rule.onNodeWithContentDescription(d).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); step(100) }
        press("Sumar uno"); press("Sumar uno"); assertEquals(3, vm.poolLeft()); shot("04b_elegido"); press("Quitar uno"); assertEquals(1, vm.pending[mine]); vm.tap(vm.g!!.owner.indices.first { it != mine && vm.g!!.owner[it] == vm.g!!.current }); assertTrue(vm.from != mine); vm.unplace(mine, 9); assertEquals(5, vm.poolLeft())
        placeAll(); shot("05_incorporar_listo"); step(100); tapText("Listo"); untilHuman(); placeAll(); step(100); tapText("Listo"); untilHuman()
        val g = vm.g!!; assertEquals(3, g.round); assertEquals(Phase.ATTACK, g.phase); shot("06_atacar")
        val a = g.owner.indices.filter { g.owner[it] == 0 }.maxBy { g.armies[it] }; val d = WorldMap.adj[a].first { g.owner[it] != 0 }
        vm.tap(a); assertEquals(WorldMap.adj[a].filter { g.owner[it] != 0 }.toSet() + a, vm.lit()); vm.tap(d); shot("07_ataque_elegido"); tapText("Atacar"); step(100)
        fun dice() = rule.onAllNodesWithContentDescription("Tirada de dados").fetchSemanticsNodes().size
        // Los dados aparecen grandes sobre el tablero, se van solos y se pueden apagar.
        assertEquals(1, dice()); shot("08_dados"); step(2200); assertEquals(0, dice()); assertEquals(0, rule.onAllNodesWithText("A fondo").fetchSemanticsNodes().size)
        vm.chooseDice(Dice.NEVER); while (g.phase == Phase.ATTACK && vm.from >= 0 && vm.to >= 0) { vm.attackOnce(); step(100); assertEquals(0, dice()) }; vm.chooseDice(Dice.MINE)
        if (g.phase == Phase.OCCUPY) { shot("09_ocupar"); tapText("1") }
        // Después de conquistar (o de quedarse sin ejércitos) vuelve el mapa entero, sin nada elegido.
        assertEquals(-1 to -1, vm.from to vm.to); assertEquals(null, vm.lit()); shot("09b_despues")
        tapText("Terminar ataques"); if (g.phase == Phase.ATTACK) tapText("Pasar a reagrupar"); shot("10_reagrupar"); regroup(); tapText("Terminar turno"); untilHuman(); assertEquals(4, g.round); shot("11_ronda4")
        g.hand[0].clear(); for (c in listOf(0, 3, 20, 7)) { g.hand.forEach { it.remove(c) }; g.deck.remove(c); g.hand[0].add(c) }; vm.leave(); vm.resume(); step(); cards(vm.g!!)
    }


    private fun cards(g: Game) {
        fun press(d: String) { rule.onNodeWithContentDescription(d).performClick(); step(100) }
        shot("11b_flotante"); press("Orden de juego"); shot("11c_orden"); tapText("Cerrar"); press("Canjear tarjetas"); shot("12_tarjetas")
        // El mejor trío ya viene marcado; tocar una elegida la saca y apaga el canje.
        val sel = SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Selected, true); assertEquals(3, rule.onAllNodes(sel).fetchSemanticsNodes().size)
        rule.onAllNodes(sel).onFirst().performClick(); step(300); assertEquals(2, rule.onAllNodes(sel).fetchSemanticsNodes().size); shot("12b_dos_elegidas"); tapText("Cerrar"); press("Canjear tarjetas"); rule.onAllNodesWithText("Canjear por ${g.exchangeValue(0)}").onLast().performClick(); step(100); assertEquals(1, g.hand[0].size); assertEquals(1, g.exchanges[0])
        press("Menú"); shot("13_menu_partida"); tapText("Vitral"); assertEquals(Look.GLASS, vm.look); tapText("Continentes y canjes"); shot("14_continentes"); tapText("Cerrar")
        vm.save(); val r = g.round; vm.leave(); assertTrue(vm.hasSave); vm.resume(); assertEquals(r, vm.g!!.round); assertEquals(1, vm.g!!.hand[0].size)
        // El vitral se carga aparte: esperar a que esté.
        Thread.sleep(1500); step(); shot("19_vitral"); val a = vm.g!!.owner.indices.filter { vm.g!!.owner[it] == 0 }.maxBy { vm.g!!.armies[it] }
        placeAll(); vm.confirmPlace(); step(100); vm.tap(a); shot("19b_vitral_foco"); vm.release(); vm.chooseLook(Look.MOSAIC); step(); Thread.sleep(1500); step(); shot("19c_mosaico"); vm.chooseLook(Look.RELIEF)
    }

    @Test fun finalYVariosHumanos() {
        show(); vm.start(Setup(listOf(Seat("Ana", Kind.HUMAN), Seat("Luis", Kind.HUMAN, 3), Seat("Aníbal", Kind.RECRUIT, 5)), true, true, false, false), Random(2)); untilHuman(3); assertTrue(vm.handover); assertEquals(-1, vm.viewer); shot("15_pasar_telefono")
        vm.start(Setup((0 until 5).map { Seat(BOT_NAMES[it], Kind.RECRUIT, it) }, false, true, false, false), Random(3)); untilHuman(60); assertEquals(Phase.OVER, vm.g!!.phase); shot("16_final")
        vm.abandon(); vm.screen = Screen.RULES; shot("17_reglas"); vm.screen = Screen.STATS; shot("18_resultados")
    }

    /** Las demás pantallas también se visten: inicio, nueva partida, dados, tarjeta y resultados. */
    @Test fun pantallasConEstilo() {
        show(); vm.chooseLook(Look.LEATHER); shot("31_cuero_inicio"); vm.chooseLook(Look.EBONY); vm.screen = Screen.SETUP; shot("31_ebano_nueva"); vm.chooseLook(Look.GLASS); shot("31_vitral_nueva"); vm.chooseLook(Look.MOSAIC); vm.screen = Screen.STATS; shot("31_mosaico_resultados")
        vm.chooseLook(Look.EBONY); vm.start(setup(6, Kind.RECRUIT), Random(4)); untilHuman(); placeAll(); vm.confirmPlace(); untilHuman(); placeAll(); vm.confirmPlace(); untilHuman(); val g = vm.g!!
        val a = WorldMap.index("GOBI"); val d = WorldMap.index("INDIA"); g.owner[a] = 0; g.armies[a] = 30; if (g.owner[d] == 0) g.owner[d] = 1; g.armies[d] = 1; Thread.sleep(1200); step(); vm.tap(a); vm.tap(d); step(); while (g.phase == Phase.ATTACK && vm.to >= 0) { vm.attackOnce(); shot("31_ebano_dados") }
        assertEquals(Phase.OCCUPY, g.phase); vm.occupy(1); vm.endAttack(); vm.endTurn(); step(); rule.mainClock.advanceTimeBy(600); shot("31_ebano_tarjeta"); assertEquals(g.hand[0][0], vm.newCard!!.card); vm.keepCard(); vm.chooseLook(Look.RELIEF)
    }

    /** Cámara al medio del borde izquierdo: las esquinas quedan libres. Cámara o muesca en la esquina: hay que correrse. */
    @Test fun camaraYEsquina() {
        fun top(vararg r: android.graphics.Rect) = cutFree(r.toList(), 200f, 0f, 200f)
        fun card(vararg r: android.graphics.Rect) = cutFree(r.toList(), 200f, 560f, 923f)
        fun r(l: Int, t: Int, x: Int, b: Int) = android.graphics.Rect(l, t, x, b)
        assertTrue(top() && card()); r(0, 420, 110, 510).let { assertTrue(top(it) && card(it)) }; r(1890, 0, 2000, 923).let { assertTrue(top(it) && card(it)) }
        r(0, 30, 110, 120).let { assertTrue(!top(it) && card(it)) }; r(0, 800, 110, 890).let { assertTrue(top(it) && !card(it)) }; r(0, 150, 90, 770).let { assertTrue(!top(it) && !card(it)) }
    }

    /** Un país que no puede atacar ni mandar ejércitos no se elige, y se dice por qué. */
    @Test fun paisQueNoSirve() {
        show(); vm.start(setup(6, Kind.RECRUIT), Random(4)); untilHuman(); placeAll(); vm.confirmPlace(); untilHuman(); placeAll(); vm.confirmPlace(); untilHuman(); val g = vm.g!!; assertEquals(Phase.ATTACK, g.phase)
        val t = g.owner.indices.first { g.owner[it] == 0 && g.armies[it] == 1 }; val big = g.owner.indices.filter { g.owner[it] == 0 && WorldMap.adj[it].any { n -> g.owner[n] != 0 } }.maxBy { g.armies[it] }
        vm.tap(big); assertEquals(big, vm.from); vm.tap(t); assertEquals(-1, vm.from); assertTrue("un solo ejército: no puede atacar" in vm.note!!); shot("26_no_puede_atacar"); vm.tap(big); assertEquals(null, vm.note); assertEquals(big, vm.from)
        vm.endAttack(); assertEquals(Phase.FORTIFY, g.phase); vm.tap(t); assertEquals(-1, vm.from); assertTrue("no puede mandar" in vm.note!!); vm.endTurn(); assertEquals(null, vm.note)
    }

    /** Gobi e India son limítrofes: al elegir Gobi, India se ilumina y se la puede atacar. */
    @Test fun gobiAtacaIndia() {
        show(); vm.start(setup(6, Kind.RECRUIT), Random(4)); untilHuman(); placeAll(); vm.confirmPlace(); untilHuman(); placeAll(); vm.confirmPlace(); untilHuman(); val g = vm.g!!; assertEquals(Phase.ATTACK, g.phase)
        val gobi = WorldMap.index("GOBI"); val india = WorldMap.index("INDIA"); g.owner[gobi] = 0; g.armies[gobi] = 8; if (g.owner[india] == 0) g.owner[india] = 1; g.armies[india] = 1
        vm.chooseLook(Look.LEATHER); step(); Thread.sleep(1500); step(); vm.tap(gobi); assertTrue(india in vm.lit()!!); vm.tap(india); assertEquals(gobi to india, vm.from to vm.to); shot("25_gobi_india")
        while (g.phase == Phase.ATTACK && vm.to >= 0) vm.attackOnce(); assertTrue(g.phase == Phase.OCCUPY || g.armies[gobi] == 1)
    }

    /** Con un continente completo: primero lo de los países, después lo del continente, que es lo único encendido. */
    @Test fun incorporaPorTandas() {
        show(); vm.start(setup(3, Kind.RECRUIT), Random(4)); val g = vm.g!!; untilHuman()
        for (t in g.owner.indices) { val o = if (WorldMap.continentOf[t] == 1) 0 else if (t % 3 == 0) 0 else 1 + t % 2; g.count[g.owner[t]]--; g.owner[t] = o; g.count[o]++ }
        g.round = 5; g.freePool = g.baseIncome(0); g.contPool.fill(0); g.contPool[1] = WorldMap.bonus[1]; vm.clearSel(); step()
        val inside = WorldMap.members[1][0]; val outside = g.owner.indices.first { g.owner[it] == 0 && WorldMap.continentOf[it] != 1 }; val free = g.freePool
        assertEquals(free, vm.poolLeft()); assertEquals(null, vm.lit()); vm.tap(outside); vm.place(outside, 99); assertEquals(0, vm.poolLeft()); step(100); shot("22_por_paises"); tapText("Seguir: ")
        assertEquals(4, vm.poolLeft()); assertEquals(WorldMap.members[1].toSet(), vm.lit()); vm.tap(outside); assertEquals(-1, vm.from); vm.tap(inside); vm.place(inside, 1); shot("22b_por_continente"); assertEquals(0, vm.canPlace(outside))
        tapText("Atrás"); vm.tap(outside); vm.unplace(outside, 1); assertEquals(1, vm.poolLeft()); vm.place(outside, 1); vm.nextBatch(); assertEquals(3, vm.poolLeft()); vm.place(inside, 99); val a = g.armies[inside]; val b = g.armies[outside]; step(100); tapText("Listo")
        assertEquals(a + 4, g.armies[inside]); assertEquals(b + free, g.armies[outside]); assertEquals(Phase.ATTACK, g.phase)
    }

    @Test fun retomaPartidasDeLaVersionAnterior() {
        // La primera versión no guardaba el color: se asignan en orden.
        val g = Game.new(Config(3), Random(8))
        java.io.DataOutputStream(File(app.filesDir, "partida.bin").outputStream()).use { o ->
            o.writeInt(3); listOf("HUMAN" to "Vos", "GENERAL" to "Aníbal", "MARSHAL" to "Azurduy").forEach { (k, n) -> o.writeUTF(k); o.writeUTF(n) }; g.save(o); o.writeInt(0) }
        val m = GameModel(app); m.resume(); assertEquals(listOf(0, 1, 2), m.seats.map { it.color }); assertEquals("Azurduy", m.seats[2].name); m.pause(true); m.abandon()
    }
}

/** Los mismos tableros y botones en cada estilo y tamaño de pantalla. Va aparte para correr en paralelo. */
class SizesTest : Screens() {
    /** Un turno en una pantalla más cuadrada o más baja, donde los controles se acomodan distinto. */
    private fun turnoEn(n: String) {
        show(); vm.start(setup(6, Kind.OFFICER), Random(4)); untilHuman(); shot("${n}_incorporar"); placeAll(); vm.confirmPlace(); untilHuman(); placeAll(); step(100); tapText("Listo"); untilHuman()
        fun advice() = rule.onAllNodesWithContentDescription("Pedir consejo").fetchSemanticsNodes().size
        val g = vm.g!!; assertEquals(Phase.ATTACK, g.phase); step(100); assertEquals(1, advice()); val a = g.owner.indices.filter { g.owner[it] == 0 }.maxBy { g.armies[it] }; vm.tap(a); vm.tap(WorldMap.adj[a].first { g.owner[it] != 0 }); shot("${n}_atacar")
        // Los controles siguen a la partida: la probabilidad cambia con las bajas y el consejo desaparece al ocupar.
        fun odds() { val x = Math.round(Battle.pWin(g.armies[vm.from], g.armies[vm.to]) * 100).toInt(); assertEquals(1, rule.onAllNodesWithText(if (x >= 100) "+99 %" else "$x %").fetchSemanticsNodes().size) }
        odds(); while (g.phase == Phase.ATTACK && vm.from >= 0 && vm.to >= 0) { odds(); tapText("Atacar"); step(100) }
        if (g.phase == Phase.OCCUPY) assertEquals(0, advice()); shot("${n}_dados")
        if (g.phase == Phase.OCCUPY) vm.occupy(1); vm.endAttack(); regroup(); shot("${n}_reagrupar"); vm.release(); step(100); tapText("Terminar turno")
        // Conquistó, así que se le muestra la tarjeta nueva y los bots esperan a que la guarde.
        if (g.conquests > 0 || vm.newCard != null) { val p = g.current; assertEquals(1, g.hand[0].size); assertEquals(g.hand[0][0], vm.newCard!!.card); rule.mainClock.advanceTimeBy(600); shot("${n}_tarjeta"); assertEquals(p, g.current); tapText("Continuar"); assertEquals(null, vm.newCard) }; untilHuman(); assertEquals(4, g.round)
    }
    /** El porcentaje de la próxima tirada, elegido en el menú, con todas las combinaciones de dados; el panel no cambia de alto. */
    @Test fun porcentajeDeLaTirada() {
        show(); vm.start(setup(6, Kind.RECRUIT), Random(8)); untilHuman(); placeAll(); vm.confirmPlace(); untilHuman(); placeAll(); vm.confirmPlace(); untilHuman(); step(3000); val g = vm.g!!; assertEquals(Phase.ATTACK, g.phase)
        val a = WorldMap.index("NEWYORK"); val d = WorldMap.index("LABRADOR"); g.owner[a] = 0; g.owner[d] = 1; g.armies[a] = 9; g.armies[d] = 5; vm.release(); vm.tap(a); vm.tap(d); step()
        fun top() = rule.onNodeWithContentDescription("los nombres", substring = true).fetchSemanticsNode().boundsInRoot.top
        val y = top(); shot("38_conquistar")
        rule.onNodeWithContentDescription("Menú").performClick(); step(); tapText("De ganar la tirada"); shot("38_menu"); tapText("Cerrar"); assertEquals(Chance.ROLL, vm.chance)
        for (x in 1..3) for (z in 1..3) { vm.release(); g.armies[a] = x + 1; g.armies[d] = z; vm.tap(a); vm.tap(d); step(); val r = Battle.roll(x + 1, z)
            rule.onNodeWithText("${Math.round(r.win * 100)} %").assertIsDisplayed(); rule.onNodeWithText("$x contra $z").assertIsDisplayed(); assertEquals(if (minOf(x, z) == 2) 1 else 0, rule.onAllNodesWithText("empate", substring = true).fetchSemanticsNodes().size); shot("38_tirada_${x}_$z"); assertEquals(y, top(), 1f, "El panel cambió de alto con $x contra $z") }
        g.armies[a] = 50; g.armies[d] = 40; step(); assertEquals(Chance.ROLL, GameModel(app).chance, "No quedó guardado")
        // Tocar el porcentaje pasa de un modo al otro, sin soltar el ataque.
        fun odds() = rule.onNodeWithContentDescription("Porcentaje de", substring = true)
        odds().assertHeightIsAtLeast(44.dp)
        odds().performClick(); step(); assertEquals(Chance.COUNTRY, vm.chance); rule.onNodeWithText("conquistar").assertIsDisplayed(); assertEquals(a to d, vm.from to vm.to); shot("38_tocado"); assertEquals(y, top(), 1f)
        odds().performClick(); step(); assertEquals(Chance.ROLL, vm.chance); rule.onNodeWithText("3 contra 3").assertIsDisplayed(); assertEquals(Chance.ROLL, GameModel(app).chance)
        vm.chooseChance(Chance.COUNTRY)
    }
    /** El "?" muestra el consejo y lo saca; uno pedido y sacado antes de llegar no aparece después. */
    @Test fun consejoSeOculta() {
        show(); vm.start(setup(6, Kind.RECRUIT), Random(8)); untilHuman(); step(3000); vm.release()
        fun wait(ok: () -> Boolean) { val end = System.currentTimeMillis() + 30000; while (!ok() && System.currentTimeMillis() < end) { Thread.sleep(20); step(20) }; assertTrue(ok()) }
        fun key(d: String) = rule.onNodeWithContentDescription(d).performClick().also { step(100) }
        fun place(d: String) = rule.onNodeWithContentDescription(d).fetchSemanticsNode().boundsInRoot
        val before = place("Pedir consejo")
        key("Pedir consejo"); wait { (vm.hint?.length ?: 0) > 3 }; val text = vm.hint!!; rule.onNodeWithText(text).assertIsDisplayed(); shot("37_consejo")
        assertEquals(before, place("Ocultar el consejo"), "El botón se movió")
        key("Ocultar el consejo"); assertEquals(null, vm.hint); assertEquals(0, rule.onAllNodesWithText(text).fetchSemanticsNodes().size); shot("37_consejo_oculto")
        key("Pedir consejo"); wait { vm.hint == text }; rule.onNodeWithText(text).performClick(); step(100); assertEquals(null, vm.hint, "Tocar el cartel también lo saca")
        vm.toggleHint(); assertEquals("…", vm.hint); vm.toggleHint(); assertEquals(null, vm.hint); repeat(60) { Thread.sleep(50); step(20); assertEquals(null, vm.hint, "Volvió solo") }
    }
    /** El botón de los nombres, tocado y apretado, y el nombre del país que se toca aunque sea ajeno. */
    @Test fun nombresDeLosPaises() {
        show(); vm.start(setup(6, Kind.RECRUIT), Random(8)); untilHuman(); step(3000); vm.release(); if (vm.names) vm.toggleNames(); val g = vm.g!!
        fun key() = rule.onNodeWithContentDescription("los nombres", substring = true)
        val off = screen("36_sin_nombres").also { step(); }; key().performTouchInput { down(center) }; step(200); assertEquals(true, vm.names); key().performTouchInput { up() }; step(100); assertEquals(true, vm.names, "Un toque los deja puestos")
        step(); val on = screen("36_con_nombres"); key().performClick(); step(200); assertEquals(false, vm.names, "Otro toque los saca")
        key().performTouchInput { down(center) }; step(1200); assertEquals(true, vm.names); key().performTouchInput { up() }; step(200); assertEquals(false, vm.names, "Apretado, se van al soltar")
        val m = rule.onNodeWithTag("map").fetchSemanticsNode().boundsInRoot; val rail = m.width - rule.onNodeWithContentDescription("Orden de juego").fetchSemanticsNode().boundsInRoot.left
        fun spot(t: Int) = fitMap(m.width, m.height, rail).let { (k, l) -> Offset(l + geo.center[t].x * k, (m.height - MAP_H * k) / 2 + geo.center[t].y * k) }
        // El nombre va debajo del número: ahí tienen que cambiar los colores.
        fun changed(a: Bitmap, b: Bitmap, t: Int): Int { val o = spot(t); var n = 0; for (y in 8..44) for (x in -50..50) if (a.getPixel((o.x + x).toInt(), (o.y + y).toInt()) != b.getPixel((o.x + x).toInt(), (o.y + y).toInt())) n++; return n }
        val foe = g.owner.indices.first { g.owner[it] != 0 && WorldMap.names[it].length > 5 && geo.center[it].x > 300 }; assertEquals(true, changed(off, on, foe) > 60, "El botón no dibujó ${WorldMap.names[foe]}")
        rule.onNodeWithTag("map").performTouchInput { click(spot(foe)) }; step(200); assertEquals(foe, vm.peek?.t); val seen = screen("36_pais_ajeno"); assertEquals(true, changed(off, seen, foe) > 60, "Al tocarlo no se ve ${WorldMap.names[foe]}")
        step(4000); assertEquals(null, vm.peek, "El nombre no se fue")
    }
    /** Al pasar de un país a otro sin soltar, el mapa tiene que quedar igual que si se eligiera el segundo desde cero. */
    @Test fun cambiarDePais() {
        fun pic(n: String): IntArray { step(1200); val b = screen(n); val m = rule.onNodeWithTag("map").fetchSemanticsNode().boundsInRoot
            return IntArray(WorldMap.size) { t -> val (k, l) = fitMap(m.width, m.height, m.width - rule.onNodeWithContentDescription("Orden de juego").fetchSemanticsNode().boundsInRoot.left); val p = geo.center[t]
                b.getPixel((l + p.x * k).toInt(), ((m.height - MAP_H * k) / 2 + (p.y - 34) * k).toInt()) } }
        show(); vm.start(setup(5, Kind.RECRUIT), Random(8)); untilHuman(); placeAll(); vm.confirmPlace(); untilHuman(); placeAll(); vm.confirmPlace(); untilHuman(); step(3000); val g = vm.g!!
        val a = WorldMap.index("NEWYORK"); val b = WorldMap.index("CANADA"); val foe = WorldMap.index("LABRADOR"); for (t in 0 until WorldMap.size) { g.owner[t] = 1 + t % 4; g.armies[t] = 2 }; for (t in listOf(a, b)) { g.owner[t] = 0; g.armies[t] = 5 }
        for (l in listOf(Look.RELIEF, Look.EBONY)) for (fase in listOf(Phase.ATTACK, Phase.FORTIFY)) { vm.chooseLook(l); g.phase = fase; if (fase == Phase.FORTIFY) g.owner[foe] = 0 else g.owner[foe] = 1; repeat(6) { Thread.sleep(500); step() }
            vm.release(); pic("35_nada"); vm.tap(b); val fresh = pic("35_${l.name.lowercase()}_${fase.name.lowercase()}_directo"); vm.release(); pic("35_nada"); vm.tap(a); pic("35_primero"); vm.from = b; vm.to = -1
            val moved = pic("35_${l.name.lowercase()}_${fase.name.lowercase()}_cambiando")
            fun far(x: Int, y: Int) = listOf(16, 8, 0).maxOf { kotlin.math.abs((x shr it and 255) - (y shr it and 255)) }
            assertEquals("", fresh.indices.filter { far(fresh[it], moved[it]) > 24 }.joinToString { WorldMap.names[it] }, "Quedaron con la luz del país anterior en $l, $fase") }
        vm.chooseLook(Look.RELIEF)
    }
    /** Los dados de cada mapa, con ganadores y perdedores. */
    @Test fun dadosDeCadaMapa() {
        show(); vm.start(setup(5, Kind.RECRUIT), Random(8)); untilHuman(); placeAll(); vm.confirmPlace(); untilHuman(); placeAll(); vm.confirmPlace(); untilHuman(); val g = vm.g!!
        val a = WorldMap.index("GOBI"); val d = WorldMap.index("INDIA")
        for (l in Look.entries) { vm.chooseLook(l); step(3000); Thread.sleep(700); step(); g.owner[a] = 0; g.armies[a] = 30; g.owner[d] = 1; g.armies[d] = 30; vm.release(); vm.tap(a); vm.tap(d); vm.attackOnce(); step(800)
            assertEquals(1, rule.onAllNodesWithContentDescription("Tirada de dados").fetchSemanticsNodes().size); shot("34_${l.name.lowercase()}") }
        vm.chooseLook(Look.RELIEF)
    }
    /** Con 5 tarjetas avisa, deja jugar sin canjear y no da la sexta. */
    private fun cincoTarjetasEn(n: String) {
        show(); vm.start(setup(5, Kind.RECRUIT), Random(8)); untilHuman(); var g = vm.g!!; g.round = 5; g.contPool.fill(0); vm.clearSel(); step()
        fun sign() = rule.onAllNodesWithText("no recibís otra.", substring = true).fetchSemanticsNodes().size
        assertEquals(0, sign()); for (c in listOf(0, 1, 2, 20, 9)) { g.hand.forEach { it.remove(c) }; g.deck.remove(c); g.hand[0].add(c) }; vm.leave(); vm.resume(); step(); g = vm.g!!
        assertEquals(1, sign()); shot("${n}_aviso"); rule.onNodeWithText("no recibís otra.", substring = true).performClick(); step(); rule.onAllNodesWithText("Canjear por ", substring = true).onLast().assertIsDisplayed(); tapText("Cerrar")
        placeAll(); step(); assertEquals(0, sign()); tapText("Listo"); assertEquals(Phase.ATTACK, g.phase); assertEquals(5, g.hand[0].size)
        g.conquests = 1; vm.endAttack(); vm.endTurn(); assertEquals(5, g.hand[0].size); assertEquals(null, vm.newCard); assertTrue(vm.log.any { "no recibís otra" in it.text })
    }
    @Test fun cincoTarjetas() = cincoTarjetasEn("39")
    @Test @org.robolectric.annotation.Config(sdk = [34], qualifiers = "w640dp-h360dp-land-xhdpi") fun cincoTarjetasEn16x9() = cincoTarjetasEn("39_16x9")
    @Test @org.robolectric.annotation.Config(sdk = [34], qualifiers = "w533dp-h320dp-land-xhdpi", fontScale = 1.3f) fun cincoTarjetasEnChico() = cincoTarjetasEn("39_chico")

    /** Al acercar el mapa los números crecen con él: antes se achicaban. */
    @Test fun numerosAlAcercar() {
        show(); vm.start(setup(5, Kind.RECRUIT), Random(8)); untilHuman(); val g = vm.g!!; val t = WorldMap.names.indexOf("Alemania"); vm.chooseLook(Look.GLASS); vm.release(); g.armies.fill(8); vm.toggleNames(); vm.toggleNames(); step(); Thread.sleep(1200); step()
        val den = app.resources.displayMetrics.density; val m = rule.onNodeWithTag("map").fetchSemanticsNode().boundsInRoot; val rail = m.width - rule.onNodeWithContentDescription("Orden de juego").fetchSemanticsNode().boundsInRoot.left
        val (z, l) = fitMap(m.width, m.height, rail); val o = Offset(l + geo.center[t].x * z, (m.height - MAP_H * z) / 2 + (geo.center[t].y + 9) * z)
        fun tall(b: Bitmap, r: Int): Int { val ys = (-r..r).filter { y -> (-r / 2..r / 2).any { x -> b.getPixel((o.x + x).toInt(), (o.y + y).toInt()) == android.graphics.Color.WHITE } }; return if (ys.isEmpty()) 0 else ys.last() - ys.first() + 1 }
        val before = tall(screen("41_lejos"), (12 * den).toInt())
        rule.onNodeWithTag("map").performTouchInput { val d = Offset(1f, 0f); pinch(o - d * 40f, o - d * 330f, o + d * 40f, o + d * 330f, 400) }; step(); val after = tall(screen("41_cerca"), (30 * den).toInt())
        assertTrue(before > 5 * den, "No se encontró el número: $before"); assertTrue(after > before * 1.7f, "El número mide $after de cerca y $before de lejos")
        vm.toggleNames(); shot("41_cerca_nombres"); vm.toggleNames(); vm.chooseLook(Look.RELIEF)
    }

    /** Al incorporar, el primer toque en el mapa elige el país y los siguientes suman de a uno, sin confirmar aunque se toque de más. */
    private fun incorporaTocandoEn(n: String) {
        show(); vm.start(setup(5, Kind.RECRUIT), Random(8)); untilHuman(); val g = vm.g!!; assertEquals(Phase.PLACE, g.phase); val a = WorldMap.names.indexOf("Australia"); val b = WorldMap.names.indexOf("Alemania")
        for (t in listOf(a, b)) if (g.owner[t] != 0) { g.count[g.owner[t]]--; g.owner[t] = 0; g.count[0]++ }; vm.clearSel(); vm.leave(); vm.resume(); step(3000)
        val m = rule.onNodeWithTag("map").fetchSemanticsNode().boundsInRoot; val rail = m.width - rule.onNodeWithContentDescription("Orden de juego").fetchSemanticsNode().boundsInRoot.left; val (z, l) = fitMap(m.width, m.height, rail)
        // Toque de verdad en la pantalla: si algo tapara el país, le llegaría a eso.
        fun touch(t: Int) { rule.onRoot().performTouchInput { click(Offset(m.left + l + geo.center[t].x * z, m.top + (m.height - MAP_H * z) / 2 + geo.center[t].y * z)) }; step(100) }
        val all = vm.poolLeft(); assertTrue(all >= 3); touch(a); assertEquals(a, vm.from); assertEquals(all, vm.poolLeft(), "El primer toque solo elige")
        touch(a); assertEquals(1, vm.pending[a]); touch(a); assertEquals(2, vm.pending[a]); shot("42_${n}")
        touch(b); assertEquals(b, vm.from); assertEquals(null, vm.pending[b], "Cambiar de país no suma"); assertEquals(2, vm.pending[a]); touch(b); assertEquals(1, vm.pending[b])
        touch(a); assertEquals(2, vm.pending[a]); repeat(all + 3) { touch(a) }; assertEquals(all - 1, vm.pending[a]); assertEquals(0, vm.poolLeft()); assertEquals(Phase.PLACE, vm.g!!.phase, "Un toque de más confirmó"); assertEquals(0, vm.g!!.current); shot("42_${n}_listo")
        vm.unplace(a, 1); touch(a); assertEquals(all - 1, vm.pending[a])
    }
    @Test fun incorporaTocando() = incorporaTocandoEn("19x9")
    @Test @org.robolectric.annotation.Config(sdk = [34], qualifiers = "w640dp-h360dp-land-xhdpi") fun incorporaTocandoEn16x9() = incorporaTocandoEn("16x9")

    /** Las cuatro clases de tarjeta en cada mapa, con el trío elegido, y la tarjeta recién ganada. */
    private fun tarjetasEn(n: String, looks: List<Look>) {
        show(); vm.start(setup(5, Kind.RECRUIT), Random(8)); untilHuman(); val g = vm.g!!; g.round = 5
        for (c in listOf(0, 1, 2, 20, 9)) { g.hand.forEach { it.remove(c) }; g.deck.remove(c); g.hand[0].add(c) }
        for (l in looks) { vm.chooseLook(l); step(); Thread.sleep(900); step(); rule.onNodeWithContentDescription("arjetas", substring = true).performClick(); step(); shot("${n}_${l.name.lowercase()}")
            assertEquals(5, rule.onAllNodes(isSelectable()).fetchSemanticsNodes().size); rule.onNodeWithText("Comodín").assertIsDisplayed(); rule.onAllNodesWithText("Canjear por ", substring = true).onLast().assertIsDisplayed(); tapText("Cerrar") }
        vm.chooseLook(Look.RELIEF)
    }
    @Test fun tarjetasDeCadaMapa() = tarjetasEn("32", Look.entries)
    @Test @org.robolectric.annotation.Config(sdk = [34], qualifiers = "w640dp-h360dp-land-xhdpi") fun tarjetasEn16x9() = tarjetasEn("33_16x9", listOf(Look.RELIEF, Look.EBONY))

    /** Los botones de cada mapa, en plena partida y con el menú abierto. */
    @Test fun botonesDeCadaMapa() {
        show(); vm.start(setup(6, Kind.RECRUIT), Random(4)); untilHuman(); placeAll(); vm.confirmPlace(); untilHuman(); placeAll(); vm.confirmPlace(); untilHuman(); val g = vm.g!!; assertEquals(Phase.ATTACK, g.phase)
        val a = WorldMap.index("GOBI"); val d = WorldMap.index("INDIA"); g.owner[a] = 0; g.armies[a] = 5; if (g.owner[d] == 0) g.owner[d] = 1; g.armies[d] = 3
        for (l in Look.entries) { vm.chooseLook(l); step(); Thread.sleep(1200); step(); val n = "30_${l.name.lowercase()}"
            vm.release(); vm.tap(a); vm.tap(d); shot("${n}_ataque"); rule.onNodeWithContentDescription("Menú").performClick(); shot("${n}_menu"); for (t in listOf("Guardar y salir", "Abandonar")) rule.onNodeWithText(t).assertIsDisplayed().assertHeightIsAtLeast(44.dp); tapText("Cerrar") }
        vm.chooseLook(Look.RELIEF)
    }

    /** En pantallas más cuadradas que el tablero sobra mar arriba y abajo: ahí no tiene que asomar nada más. */
    private fun mapasEn(n: String) { show(); vm.start(setup(5, Kind.RECRUIT), Random(8)); untilHuman(); for (l in Look.entries) { vm.chooseLook(l); step(); Thread.sleep(1200); step(); shot("${n}_${l.name.lowercase()}") }; vm.chooseLook(Look.RELIEF) }
    @Test @org.robolectric.annotation.Config(sdk = [34], qualifiers = "w853dp-h480dp-land-hdpi") fun mapasEn16x9() = mapasEn("23_16x9")
    @Test @org.robolectric.annotation.Config(sdk = [34], qualifiers = "w1024dp-h768dp-land-mdpi") fun mapasEnTableta() = mapasEn("24_tableta")
    @Test @org.robolectric.annotation.Config(sdk = [34], qualifiers = "w640dp-h360dp-land-xhdpi") fun pantalla16x9() = turnoEn("20_16x9")
    @Test @org.robolectric.annotation.Config(sdk = [34], qualifiers = "w800dp-h360dp-land-xhdpi") fun pantalla20x9() = turnoEn("21_20x9")
}
