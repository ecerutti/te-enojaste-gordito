package ar.conquista.app

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextLayoutResult
import conquista.engine.*
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config as Device
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Recorre toda la app en pantallas de distintos tamaños y formas, y anota textos cortados y botones que se salen o quedan chicos. */
abstract class Devices : Screens() {
    private val found = LinkedHashSet<String>()
    private fun check(where: String) {
        step(200); val dp = app.resources.displayMetrics.density
        fun scrolls(n: SemanticsNode): Boolean = generateSequence(n.parent) { it.parent }.any { it.config.contains(SemanticsProperties.VerticalScrollAxisRange) || it.config.contains(SemanticsProperties.HorizontalScrollAxisRange) }
        for (n in rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()) {
            val r = ArrayList<TextLayoutResult>(); n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(r); val t = r.firstOrNull() ?: continue
            val s = t.layoutInput.text.text; if (s.isBlank()) continue
            if (t.didOverflowHeight || (0 until t.lineCount).any { t.isLineEllipsized(it) || t.getLineRight(it) - t.getLineLeft(it) > t.size.width + 1.5f }) found += "$where: texto cortado «$s»"
            val b = n.boundsInRoot; if (!scrolls(n) && (b.width < n.size.width - 1.5f || b.height < n.size.height - 1.5f)) found += "$where: texto tapado «$s»"
        }
        for (n in rule.onAllNodes(hasClickAction()).fetchSemanticsNodes()) { if (scrolls(n)) continue
            val b = n.boundsInRoot; val s = (n.config.getOrNull(SemanticsProperties.ContentDescription) ?: n.config.getOrNull(SemanticsProperties.Text) ?: emptyList<Any>()).joinToString()
            if (b.width < n.size.width - 1.5f || b.height < n.size.height - 1.5f) found += "$where: botón fuera de la pantalla «$s»" else if (minOf(b.width, b.height) < 26 * dp) found += "$where: botón muy chico «$s» ${(b.width / dp).toInt()}×${(b.height / dp).toInt()}" }
    }
    private fun press(d: String) { rule.onAllNodesWithContentDescription(d, substring = true).onFirst().performClick(); step(100) }

    protected fun tour(n: String, font: Float = 1f) {
        RuntimeEnvironment.setFontScale(font); show(); val looks = listOf(Look.RELIEF, Look.MOSAIC, Look.LEATHER, Look.EBONY, Look.GLASS)
        fun see(w: String) { check(w); shot("40_${n}_$w") }
        vm.start(setup(6, Kind.RECRUIT), Random(4)); untilHuman(); vm.leave(); see("inicio")
        // La versión, abajo a la derecha, sin pisar ningún botón.
        val v = rule.onNodeWithText("v" + app.packageManager.getPackageInfo(app.packageName, 0).versionName).assertIsDisplayed().fetchSemanticsNode().boundsInRoot; val all = rule.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue(v.center.x > all.width * .8f && v.center.y > all.height * .8f, "La versión quedó en $v"); for (b in rule.onAllNodes(hasClickAction()).fetchSemanticsNodes()) assertFalse(b.boundsInRoot.overlaps(v), "La versión pisa un botón")
        tapText("Nueva partida"); see("reemplazar"); tapText("Elegir la nueva partida"); tapText("Objetivos secretos"); see("nueva"); vm.screen = Screen.STATS; see("resultados"); vm.screen = Screen.RULES; see("reglas"); vm.screen = Screen.MENU; step()
        vm.resume(); vm.chooseLook(looks[n.length % 5]); step(); Thread.sleep(700); step(); val g = vm.g!!; see("incorporar")
        fun plus() = rule.onNodeWithContentDescription("Sumar uno").fetchSemanticsNode().boundsInRoot
        fun full(w: String, plus: androidx.compose.ui.geometry.Rect) { see(w); val x = rule.onAllNodesWithText(if (vm.lastBatch) "Listo" else "Seguir: ", substring = true).onFirst().fetchSemanticsNode().boundsInRoot; assertEquals(plus, plus(), "El + se movió en $w"); assertFalse(x.overlaps(plus), "$x tapa el + en $w") }
        assertEquals(0, rule.onAllNodesWithContentDescription("País siguiente").fetchSemanticsNodes().size)
        // Segunda tanda, con el "Atrás" a la vista.
        val own = g.owner.indices.first { g.owner[it] == g.current }; val cont = WorldMap.continentOf[own]; g.contPool[cont] = 3; vm.clearSel(); val free = g.owner.indices.first { g.owner[it] == g.current }; vm.tap(free); vm.place(free, 1); step(); val p1 = plus(); vm.place(free, 99); step(); full("incorporar_seguir", p1); vm.nextBatch(); step(); assertEquals(1, vm.batch); vm.tap(own)
        see("incorporar_atras"); rule.onNodeWithText("Atrás").assertIsDisplayed(); vm.place(own, 1); step(); val p2 = plus(); vm.place(own, 99); step(); full("incorporar_listo", p2); vm.unplace(own, 99); step(); tapText("Atrás"); assertEquals(0, vm.batch); g.contPool[cont] = 0; vm.clearSel(); step(); placeAll(); vm.confirmPlace(); untilHuman(); placeAll(); vm.confirmPlace(); untilHuman(); assertEquals(Phase.ATTACK, g.phase)
        // Los nombres más largos, con muchos ejércitos.
        val a = WorldMap.index("GRANBRETANA"); val d = WorldMap.index("GROENLANDIA"); val near = WorldMap.adj[a].first { it != d }; val foe = if (WorldMap.adjacent(a, d)) d else near
        g.owner[a] = 0; g.armies[a] = 124; g.owner[foe] = 1; g.armies[foe] = 1; vm.release(); see("atacar_sin_elegir")
        // Un toque de verdad sobre el país, no una orden al modelo.
        rule.onNodeWithTag("map").performTouchInput { click(center) }; step(100); vm.release(); vm.tap(a); vm.tap(foe); see("atacar"); val was = g.armies[foe]; g.armies[foe] = 2; vm.chooseChance(Chance.ROLL); vm.release(); vm.tap(a); vm.tap(foe); see("tirada"); rule.onNodeWithText("empate", substring = true).assertIsDisplayed(); g.armies[foe] = was; vm.chooseChance(Chance.COUNTRY); step(); press("Menú"); see("menu"); rule.onNodeWithText("Guardar y salir").assertIsDisplayed(); rule.onNodeWithText("Abandonar").assertIsDisplayed(); for (x in listOf("Porcentaje al atacar", "Velocidad de los bots", "Sonido: ", "Nombres: ", "Reglas", "Tu meta")) rule.onNodeWithText(x, substring = true).assertIsDisplayed(); tapText("Continentes y canjes"); see("continentes"); tapText("Cerrar"); step()
        press("Orden de juego"); see("orden"); tapText("Cerrar"); g.armies[a] = 124; while (g.phase == Phase.ATTACK) { if (vm.from < 0) { vm.tap(a); vm.tap(foe) }; vm.attackOnce() }; see("dados_y_ocupar"); vm.occupy(1); step(3000); vm.endAttack(); step(); see("reagrupar_sin_elegir")
        vm.tap(a); vm.tap(foe); see("reagrupar"); vm.release(); g.round = 5
        for (c in listOf(0, 1, 2, 20)) { g.hand.forEach { it.remove(c) }; g.deck.remove(c); g.hand[0].add(c) }; press("arjetas"); see("tarjetas"); tapText("Cerrar"); vm.endTurn(); step(); rule.mainClock.advanceTimeBy(600); if (vm.newCard != null) see("nueva_tarjeta"); vm.keepCard()
        vm.pause(true); val end = System.currentTimeMillis() + 8000; while (vm.thinking && System.currentTimeMillis() < end) { Thread.sleep(5); step(20) }; assertEquals(false, vm.thinking); g.winner = 0; g.phase = Phase.OVER; vm.acceptHandover(); step(); rule.onNodeWithText("Revancha").assertIsDisplayed(); rule.onNodeWithText("¡Ganaste!").assertIsDisplayed(); see("final"); vm.start(setup(6, Kind.RECRUIT, true), Random(4)); untilHuman(); vm.pause(true); vm.g!!.let { it.winner = 1; it.phase = Phase.OVER }; vm.acceptHandover(); step(); rule.onNodeWithText("Revancha").assertIsDisplayed(); see("final_objetivos"); vm.chooseLook(Look.RELIEF); RuntimeEnvironment.setFontScale(1f)
        java.io.File("build/capturas/40_$n.txt").writeText(found.joinToString("\n")); assertEquals("", found.joinToString("\n"), "En $n")
    }
}
@Device(sdk = [34]) class DevicesPhonesTest : Devices() {
    @Test @Device(qualifiers = "w533dp-h320dp-land-hdpi") fun chico5x3() = tour("533x320")
    @Test @Device(qualifiers = "w592dp-h360dp-land-xhdpi") fun conBarraFija() = tour("592x360")
    @Test @Device(qualifiers = "w533dp-h320dp-land-hdpi") fun chicoLetraGrande() = tour("533x320_letra", 1.3f)
    @Test @Device(qualifiers = "w640dp-h360dp-land-xhdpi") fun comun16x9() = tour("640x360")
    @Test @Device(qualifiers = "w720dp-h336dp-land-xhdpi") fun letraDePantallaGrande() = tour("720x336")
    @Test @Device(qualifiers = "w780dp-h360dp-land-xhdpi") fun comun19x9() = tour("780x360")
    @Test @Device(qualifiers = "w960dp-h384dp-land-xhdpi") fun alargado21x9() = tour("960x384")
}
@Device(sdk = [34]) class DevicesOthersTest : Devices() {
    @Test @Device(qualifiers = "w960dp-h600dp-land-hdpi") fun tableta16x10() = tour("960x600")
    @Test @Device(qualifiers = "w1280dp-h800dp-land-mdpi") fun tabletaGrande() = tour("1280x800")
    @Test @Device(qualifiers = "w1024dp-h768dp-land-mdpi") fun tableta4x3() = tour("1024x768")
    @Test @Device(qualifiers = "w841dp-h701dp-land-hdpi") fun plegableAbierto() = tour("841x701")
    @Test @Device(qualifiers = "w780dp-h360dp-land-xhdpi") fun letraGrande() = tour("780x360_letra", 1.3f)
    @Test @Device(qualifiers = "w640dp-h360dp-land-xhdpi") fun letraEnorme() = tour("640x360_letra", 2f)
    /** Ventana parada: pantalla dividida o tableta que no deja girar. */
    @Test @Device(qualifiers = "w600dp-h960dp-port-hdpi") fun ventanaVertical() = tour("600x960")
}
/** La cámara en distintos lugares: nada que se toque ni se lea puede quedar debajo. */
@Device(sdk = [34], qualifiers = "w800dp-h360dp-land-xhdpi") class CameraTest : Screens() {
    private fun camera(n: String, r: android.graphics.Rect, land: android.graphics.Insets) {
        show(); val none = android.graphics.Rect(); val cut = android.view.DisplayCutout(land, if (land.left > 0) r else none, none, if (land.right > 0) r else none, none)
        val ins = android.view.WindowInsets.Builder().setDisplayCutout(cut).setInsets(android.view.WindowInsets.Type.displayCutout(), land).build()
        fun put() { rule.runOnUiThread { val v = rule.activity.window.decorView; fun all(x: android.view.View) { x.dispatchApplyWindowInsets(ins); if (x is android.view.ViewGroup) for (i in 0 until x.childCount) all(x.getChildAt(i)) }; all(v) }; step() }
        vm.testCuts = listOf(r); vm.start(setup(6, Kind.RECRUIT), Random(4)); untilHuman(); put()
        fun free(w: String) { step(200); shot("50_${n}_$w")
            for (x in rule.onAllNodes(hasClickAction().or(hasText("", substring = true)), useUnmergedTree = true).fetchSemanticsNodes()) { if (x.config.getOrNull(SemanticsProperties.TestTag) == "map") continue
                val b = x.boundsInRoot; val s = (x.config.getOrNull(SemanticsProperties.ContentDescription) ?: x.config.getOrNull(SemanticsProperties.Text))
                kotlin.test.assertFalse(b.left < r.right && b.right > r.left && b.top < r.bottom && b.bottom > r.top, "$n, $w: la cámara tapa $s $b") }
            // Ningún número de país ni cartel de continente puede quedar debajo de un botón, de un panel o de la cámara.
            val m = rule.onNodeWithTag("map").fetchSemanticsNode().boundsInRoot; val rail = rule.onNodeWithContentDescription("Orden de juego").fetchSemanticsNode().boundsInRoot; val (k, l) = fitMap(m.width, m.height, m.width - rail.left)
            val over = rule.onAllNodes(hasClickAction().or(hasText("", substring = true))).fetchSemanticsNodes().filter { it.config.getOrNull(SemanticsProperties.TestTag) != "map" }.map { it.boundsInRoot } + androidx.compose.ui.geometry.Rect(r.left + 0f, r.top + 0f, r.right + 0f, r.bottom + 0f)
            val pts = geo.center.mapIndexed { i, p -> WorldMap.names[i] to p } + geo.sign.mapIndexed { i, p -> "cartel de " + WorldMap.continents[i] to p }
            for ((name, p) in pts) { val q = androidx.compose.ui.geometry.Offset(l + (p.x - MAP_X) * k, (m.height - MAP_H * k) / 2 + (p.y - MAP_Y) * k); for (o in over) kotlin.test.assertFalse(o.inflate(6f).contains(q), "$n, $w: queda tapado $name $q $o") } }
        free("incorporar"); val g = vm.g!!; vm.tap(g.owner.indices.first { g.owner[it] == 0 }); free("elegido"); placeAll(); vm.confirmPlace(); untilHuman(); placeAll(); vm.confirmPlace(); untilHuman(); step(3000); free("atacar") // los dados del último ataque sí tapan el mapa: se espera a que se vayan
    }
    private val side = 72
    private fun left(y: Int) = android.graphics.Rect(16, y - 28, side, y + 28) to android.graphics.Insets.of(side + 8, 0, 0, 0)
    private fun right(y: Int) = android.graphics.Rect(1600 - side, y - 28, 1584, y + 28) to android.graphics.Insets.of(0, 0, side + 8, 0)
    @Test fun izquierdaArriba() = left(48).let { camera("izq_arriba", it.first, it.second) }
    @Test fun izquierdaMedio() = left(360).let { camera("izq_medio", it.first, it.second) }
    @Test fun izquierdaSobreElConsejo() = left(560).let { camera("izq_consejo", it.first, it.second) }
    @Test fun izquierdaAbajo() = left(672).let { camera("izq_abajo", it.first, it.second) }
    @Test fun derechaMedio() = right(360).let { camera("der_medio", it.first, it.second) }
    @Test fun derechaAbajo() = right(672).let { camera("der_abajo", it.first, it.second) }
    @Test fun muescaGrande() = camera("muesca", android.graphics.Rect(0, 180, 64, 540), android.graphics.Insets.of(64, 0, 0, 0))
}
