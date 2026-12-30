package ar.conquista.app

import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import conquista.engine.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private enum class Dlg { NONE, CARDS, OBJECTIVE, MENU, RULES, LOG, CONTINENTS, EXIT, END_ATTACK, PLAYERS }

@Composable
fun GameScreen(vm: GameModel, geo: Geo) {
    vm.tick; val g = vm.g ?: return
    var dlg by remember { mutableStateOf(Dlg.NONE) }
    fun open(d: Dlg) { dlg = d; vm.pause(d == Dlg.MENU || d == Dlg.RULES || d == Dlg.EXIT) }
    fun close() { dlg = Dlg.NONE; vm.pause(false) }
    BackHandler { if (dlg != Dlg.NONE) close() else open(Dlg.MENU) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Mapa a pantalla completa. La tarjeta de la jugada flota sobre el Pacífico si entra sin tapar Sudamérica (522: borde izquierdo
        // de su cartel); en pantallas más cuadradas va en una barra debajo del mapa.
        val sw = maxWidth; val sh = maxHeight; val cam = cuts(vm.testCuts); val density = LocalDensity.current
        // Con la cámara a la derecha se corren juntos el panel de turnos y el mapa; si no, el panel taparía Japón y Australia.
        val cutL: Float; val cutR: Float; WindowInsets.displayCutout.let { i -> cutL = i.getLeft(density, LayoutDirection.Ltr) / density.density; cutR = i.getRight(density, LayoutDirection.Ltr) / density.density }
        val rail = 46f + cutR; val low = with(density) { !cutFree(cam, 104.dp.toPx(), sh.toPx() * .55f, sh.toPx()) }
        val room = fitMap(sw.value, sh.value, rail).let { (s, l) -> l + 522 * s - 14 } - if (low) cutL else 0f; val bar = room < 160; val bh = if (bar) 52.dp else 0.dp
        val start = Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Start)); val end = Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.End))
        val acting = vm.humanTurn && (g.phase == Phase.PLACE || g.phase == Phase.OCCUPY || vm.from >= 0)
        Box(Modifier.fillMaxSize().padding(bottom = bh)) {
            MapView(vm, geo, rail = rail, corner = !bar)
            DiceTable(vm, if (bar || !acting) 0.dp else (room * .8f).dp)
            TurnRail(vm, g, Modifier.align(Alignment.CenterEnd).padding(bottom = if (bar) 0.dp else 46.dp).then(end).width(46.dp)) { open(Dlg.PLAYERS) }
            if (!bar) Column(topLeft(cam, start).align(Alignment.TopStart).padding(6.dp), Arrangement.spacedBy(5.dp)) { Tools(vm, g, false, ::open) }
            // La tarjeta va contra el borde si la cámara no le cae encima: corrida tapaba el cartel de América del Sur.
            var cardH by remember { mutableIntStateOf(0) }; var allH by remember { mutableIntStateOf(0) }
            val flush = !bar && with(density) { cutFree(cam, 104.dp.toPx(), sh.toPx() - cardH - 14.dp.toPx(), sh.toPx()) }
            // Lo que va encima de la tarjeta también queda a la izquierda y solo se corre si justo ahí está la cámara.
            val above = if (flush && !with(density) { cutFree(cam, 104.dp.toPx(), sh.toPx() - allH - 14.dp.toPx(), sh.toPx() - cardH - 6.dp.toPx()) }) start else Modifier
            Column((if (flush) Modifier.padding(start = 2.dp) else start).align(Alignment.BottomStart).padding(6.dp).widthIn(max = if (bar) 230.dp else room.coerceIn(160f, 200f).dp).onSizeChanged { allH = it.height }, Arrangement.spacedBy(4.dp)) {
                // El cartel va arriba de los botones: así no los mueve, y el "?" se vuelve a tocar en el mismo lugar para sacarlo.
                @Composable fun sign(t: String, label: String, f: () -> Unit) = T(t, 12, Gold, true, above.skin(Part.PANEL, 10.dp).clickable(onClickLabel = label, onClick = f).padding(horizontal = 9.dp, vertical = 5.dp))
                val said = vm.note ?: vm.hint
                if (vm.humanTurn && said != null) sign(said, "Ocultar") { vm.hideHint() }
                else if (!bar && fullHand(vm, g)) sign("Tenés 5 tarjetas: si no canjeás, no recibís otra.", "Ver las tarjetas") { open(Dlg.CARDS) }
                // Meta y consejo van abajo, sobre la tarjeta: arriba tapaban Alaska.
                // El de los nombres va primero y está siempre: así no se corre cuando los otros aparecen o se van.
                Row(above, horizontalArrangement = Arrangement.spacedBy(5.dp)) { NamesKey(vm); if (!bar) MoreTools(vm, g, ::open) }
                if (!bar) Column(Modifier.onSizeChanged { cardH = it.height }, Arrangement.spacedBy(4.dp)) {
                if (!acting) Banner(vm, g) { open(Dlg.LOG) }
                if (vm.humanTurn && g.phase == Phase.FORTIFY && !acting) Undo(vm, g, Modifier)
                if (acting) Column(Modifier.fillMaxWidth().heightIn(max = sh * .62f).skin(Part.PANEL, 14.dp).verticalScroll(rememberScrollState()).padding(8.dp), Arrangement.spacedBy(5.dp)) { Controls(vm, g) }
                }
            }
            if (!bar) EndButton(vm, g, false, end.align(Alignment.BottomEnd).padding(6.dp).width(118.dp).heightIn(min = 50.dp)) { open(Dlg.END_ATTACK) }
        }
        if (bar) Row(start.then(end).align(Alignment.BottomStart).fillMaxWidth().height(bh).backdrop().padding(horizontal = 6.dp, vertical = 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Tools(vm, g, vm.from < 0, ::open); Bar(vm, g, { open(Dlg.CARDS) }) { open(Dlg.LOG) }; EndButton(vm, g, true, Modifier.fillMaxHeight().width(100.dp)) { open(Dlg.END_ATTACK) } }
        when (dlg) {
            Dlg.CARDS -> Cards(vm, g) { close() }
            Dlg.OBJECTIVE -> Sheet("Tu meta", { close() }, 460.dp) { T(vm.objectiveText(vm.viewer), 16); if (g.cfg.objectives) { Spacer(Modifier.height(8.dp)); T("Objetivo común: conquistar ${g.cfg.target} países. Tenés ${g.count[vm.viewer]}.", 14, Dim) } }
            Dlg.MENU -> Sheet("Partida en pausa", { close() }, 640.dp, {
                Btn("Continentes y canjes", compact = true) { open(Dlg.CONTINENTS) }; Btn("Reglas", compact = true) { open(Dlg.RULES) }; Btn("Tu meta", compact = true, enabled = vm.viewer >= 0) { open(Dlg.OBJECTIVE) }
            }) { Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                @Composable fun option(t: String, l: List<String>, k: Int, f: (Int) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) { T(t, 13, Ink, true, Modifier.width(92.dp), lines = 2); Choice(l, k, Modifier.weight(1f), onPick = f) }
                option("Mapa", Look.entries.map { it.label }, vm.look.ordinal) { vm.chooseLook(Look.entries[it]) }
                option("Mostrar los dados", Dice.entries.map { it.label }, vm.dice.ordinal) { vm.chooseDice(Dice.entries[it]) }
                option("Porcentaje al atacar", Chance.entries.map { it.label }, vm.chance.ordinal) { vm.chooseChance(Chance.entries[it]) }
                option("Velocidad de los bots", Speed.entries.map { it.label }, vm.speed.ordinal) { vm.chooseSpeed(Speed.entries[it]) }
                }
                // Fija, fuera de lo que se desliza: en pantallas bajas no tiene que quedar escondida.
                Row(Modifier.padding(top = 6.dp).height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) { val m = Modifier.fillMaxHeight().heightIn(min = 48.dp)   // incluye el borde del tema, que no se toca
                    Btn(if (vm.soundOn) "Sonido: sí" else "Sonido: no", m.weight(.8f), compact = true) { vm.toggleSound() }; Btn(if (vm.names) "Nombres: sí" else "Nombres: no", m.weight(.8f), compact = true) { vm.toggleNames() }
                    Btn("Guardar y salir", m.weight(1f), compact = true) { vm.leave() }; Btn("Abandonar", m.weight(1f), compact = true, danger = true) { open(Dlg.EXIT) } }
            }
            Dlg.EXIT -> Sheet("¿Abandonar la partida?", { close() }, 400.dp) { T("Se borra y no vas a poder retomarla.", 14, Dim); Spacer(Modifier.height(12.dp)); Btn("Abandonar y borrar", Modifier.fillMaxWidth(), danger = true) { vm.abandon() } }
            Dlg.RULES -> Sheet("Reglas", { close() }, 680.dp) { RulesText(Modifier.heightIn(max = 270.dp)) }
            Dlg.PLAYERS -> Sheet("Orden de juego", { close() }, 420.dp) { Players(vm, g); Spacer(Modifier.height(6.dp)); T(if (g.cfg.rotating) "El orden rota: en cada ronda empieza el siguiente." else "El orden es fijo durante toda la partida.", 12, Dim) }
            Dlg.LOG -> Sheet("Historial", { close() }) { LazyColumn(Modifier.height(230.dp), reverseLayout = true) { items(vm.log.reversed()) { l -> Row(Modifier.padding(vertical = 2.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { if (l.color >= 0) Dot(vm.color(l.color), 9.dp) else Spacer(Modifier.width(9.dp)); T(l.text, 13, if (l.color < 0) Dim else Ink) } } } }
            Dlg.CONTINENTS -> Sheet("Continentes y canjes", { close() }, 560.dp) { Continents(vm, g) }
            Dlg.END_ATTACK -> Sheet("¿Terminar sin atacar?", { close() }, 400.dp) { T("Todavía no conquistaste ningún país en este turno" + (if (g.handFull(g.current)) "." else ", así que no vas a recibir tarjeta."), 14, Dim); Spacer(Modifier.height(12.dp)); Btn("Pasar a reagrupar", Modifier.fillMaxWidth(), primary = true) { close(); vm.endAttack() } }
            Dlg.NONE -> {}
        }
        if (vm.handover && g.phase != Phase.OVER) Box(Modifier.fillMaxSize().backdrop(), Alignment.Center) { Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) { Dot(vm.color(g.current), 40.dp); T("Turno de ${vm.seats[g.current].name}", 26, Ink, true, family = Title); T("Pasale el teléfono antes de seguir.", 15, Dim); Btn("Empezar mi turno", Modifier.width(220.dp), primary = true) { vm.acceptHandover() } } }
        vm.newCard?.let { GotCard(it, vm.look) { vm.keepCard() } }
        if (g.phase == Phase.OVER && !vm.dismissedOver) GameOver(vm, g)
    }
}

/** Turno y última jugada en una línea, para la barra. */
@Composable
private fun LogPill(vm: GameModel, onClick: () -> Unit) { vm.tick; val g = vm.g ?: return
    Row(Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Ver el historial", onClick = onClick).heightIn(min = 40.dp).padding(horizontal = 6.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Dot(vm.color(g.current), 14.dp); T("${vm.seats[g.current].name} ${phaseName(g.phase, false).lowercase()}", 14, Ink, true, lines = 1); T(vm.log.lastOrNull()?.text ?: "", 12, Dim, lines = 2) }
}

private fun canSwap(vm: GameModel, g: Game) = vm.humanTurn && g.canExchange(g.current) && vm.pending.isEmpty()
/** Tiene las 5 tarjetas y todavía está a tiempo de canjear: conviene avisarle, porque así no recibe otra. */
private fun fullHand(vm: GameModel, g: Game) = canSwap(vm, g) && g.handFull(g.current)

/** Lo que se está jugando: incorporar, atacar, ocupar o reagrupar. */
@Composable
private fun Controls(vm: GameModel, g: Game) {
    vm.tick; val M = WorldMap; val c = vm.color(g.current); val a = vm.from; val d = vm.to
    when (g.phase) {
        Phase.PLACE -> {
            val ok = a >= 0 && g.owner[a] == g.current
            T(batchName(vm, g), 13, Gold, true, lines = 2)
            Counter("${vm.poolLeft()}", c, ok && vm.canUnplace(a) > 0, ok && vm.canPlace(a) > 0, { vm.unplace(a, 1) }) { vm.place(a, 1) }
            if (vm.batch > 0) Btn("Atrás", Modifier.fillMaxWidth()) { vm.previousBatch() }
        }
        Phase.ATTACK -> {
            val pair = a >= 0 && d >= 0 && g.owner[d] != g.current
            PairBar(if (a >= 0) M.names[a] else "Desde…", if (a >= 0) g.armies[a] else null, c, { vm.cycleFrom(1) }, if (pair) M.names[d] else "¿Cuál?", if (pair) g.armies[d] else null, if (pair) vm.color(g.owner[d]) else Panel2, a >= 0) { vm.cycleTo(1) }
            if (pair) Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) { Odds(vm, g.armies[a], g.armies[d], Modifier.weight(1f)); Btn("Atacar", Modifier.weight(1.25f), primary = true) { vm.attackOnce() } }
            else T("Tocá el país que querés atacar.", 12, Dim, modifier = Modifier.heightIn(min = 44.dp)) // mismo alto que con el botón: si no, el consejo salta
        }
        Phase.OCCUPY -> {
            T("¡${M.names[g.occTo]} es tuyo!", 15, Good, true); T("¿Con cuántos lo ocupás?", 13, Dim)
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { val mx = occupyMax(g); for (k in 1..mx) Btn("$k", Modifier.weight(1f), primary = k == mx) { vm.occupy(k) } }
        }
        Phase.FORTIFY -> {
            // Los ejércitos pasan en el acto, uno por toque, y vuelven con el −.
            val pair = a >= 0 && d >= 0; val n = vm.moved(a, d); val more = vm.canShift()
            PairBar(if (a >= 0) M.names[a] else "Desde…", if (a >= 0) g.armies[a] else null, c, { vm.cycleFrom(1) }, if (pair) M.names[d] else "¿Cuál?", if (pair) g.armies[d] else null, c, a >= 0) { vm.cycleTo(1) }
            if (pair) { Counter("$n", c, n > 0, more > 0, { vm.unshift(1) }) { vm.shift(1) }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { Btn("Todos", Modifier.weight(1f), compact = true, enabled = more > 0) { vm.shift(99) }; Btn("Listo", Modifier.weight(1f), primary = true, compact = true) { vm.release() } }
            } else T("Tocá el vecino que recibe ejércitos.", 12, Dim)
        }
        Phase.OVER -> {}
    }
}
/** De dónde salen los ejércitos de esta tanda. */
private fun batchName(vm: GameModel, g: Game): String { val c = vm.batchContinent; return if (c >= 0) "Por dominar ${WorldMap.continents[c]}" else if (g.round <= 2) "Primeros ejércitos" else "Por tus ${g.count[g.current]} países" }
private fun occupyMax(g: Game) = minOf(3, g.armies[g.occFrom] + g.armies[g.occTo] - 1)

/** Cierra la etapa del turno. Al incorporar aparece recién cuando no queda nada por poner. */
@Composable
private fun EndButton(vm: GameModel, g: Game, bar: Boolean, m: Modifier, confirmEnd: () -> Unit) { vm.tick; if (vm.humanTurn) when (g.phase) {
    Phase.PLACE -> if (vm.poolLeft() == 0) { if (vm.lastBatch) Btn("Listo", m, primary = true, compact = true) { vm.confirmPlace() } else Btn("Seguir: " + WorldMap.continents[vm.batches[vm.batch + 1].first], m, primary = true, compact = true) { vm.nextBatch() } }
    Phase.ATTACK -> Btn("Terminar ataques", m, compact = true) { if (g.conquests == 0) confirmEnd() else vm.endAttack() }
    // En la barra angosta el mismo botón primero cierra el movimiento y vuelve al mapa.
    Phase.FORTIFY -> if (bar && vm.to >= 0) Btn("Listo", m, primary = true, compact = true) { vm.release() } else Btn("Terminar turno", m, primary = !(vm.to >= 0), compact = true) { vm.endTurn() }
    else -> {}
} }

/** Lugar de los botones de arriba a la izquierda: contra el borde, debajo de la cámara si está justo en la esquina, o corridos si no queda otra. */
@Composable
private fun topLeft(cam: List<android.graphics.Rect>, start: Modifier) = with(LocalDensity.current) {
    val low = cam.filter { it.left < 104.dp.toPx() && it.top < 104.dp.toPx() }.maxOfOrNull { it.bottom } ?: 0
    if (low == 0) Modifier.padding(2.dp) else if (low < 52.dp.toPx()) Modifier.padding(start = 2.dp, top = low.toDp()) else start
}
@Composable
private fun cuts(test: List<android.graphics.Rect>?): List<android.graphics.Rect> { if (test != null) return test; val view = androidx.compose.ui.platform.LocalView.current; return if (android.os.Build.VERSION.SDK_INT < 28) emptyList() else view.rootWindowInsets?.displayCutout?.boundingRects.orEmpty() }
/** Ningún recorte de la pantalla cae sobre la franja izquierda de [width] píxeles, entre las alturas [top] y [bottom]. */
internal fun cutFree(cuts: List<android.graphics.Rect>, width: Float, top: Float, bottom: Float) = cuts.none { it.left < width && it.top < bottom && it.bottom > top }

/** Botones chicos de la esquina: menú y tarjetas; con [all], también meta y consejo. */
@Composable
private fun Tools(vm: GameModel, g: Game, all: Boolean, open: (Dlg) -> Unit) {
    vm.tick; val v = vm.viewer; val swap = canSwap(vm, g)
    tool("Menú", onClick = { open(Dlg.MENU) }) { T("☰", 20, skin().key.ink, true) }
    if (v >= 0) tool(if (swap) "Canjear tarjetas" else "Tarjetas", swap, { open(Dlg.CARDS) }) { CardIcon(g.hand[v].size, skin().of(if (swap) Part.MAIN else Part.KEY).ink) }
    if (all) MoreTools(vm, g, open)
}
@Composable
private fun tool(label: String, hot: Boolean = false, onClick: () -> Unit, icon: @Composable () -> Unit) = Box(Modifier.size(40.dp).skin(if (hot) Part.MAIN else Part.KEY, 12.dp).clickable(onClick = onClick).semantics { contentDescription = label }, Alignment.Center) { icon() }
/** Nombres de los países: un toque los deja puestos o los saca; apretado, se ven hasta soltar. */
@Composable
private fun NamesKey(vm: GameModel) = Box(Modifier.size(40.dp).skin(if (vm.names) Part.MAIN else Part.KEY, 12.dp)
    .semantics { contentDescription = if (vm.names) "Ocultar los nombres" else "Mostrar los nombres"; role = Role.Button; onClick { vm.toggleNames(); true } }
    .pointerInput(Unit) { detectTapGestures(onPress = { val was = vm.names; vm.showNames(true)
        val quick = withTimeoutOrNull(400) { tryAwaitRelease() }
        if (quick == null) { tryAwaitRelease(); vm.showNames(false) } else vm.showNames(if (quick) !was else was) }) }, Alignment.Center) { T("Aa", 16, skin().of(if (vm.names) Part.MAIN else Part.KEY).ink, true) }
@Composable
private fun MoreTools(vm: GameModel, g: Game, open: (Dlg) -> Unit) {
    vm.tick
    if (vm.viewer >= 0 && g.cfg.objectives) tool("Tu meta", onClick = { open(Dlg.OBJECTIVE) }) { val ink = skin().key.ink; Canvas(Modifier.size(22.dp)) { val st = Stroke(2.dp.toPx()); drawCircle(ink, size.width * .46f, style = st); drawCircle(ink, size.width * .26f, style = st); drawCircle(Gold, size.width * .1f) } }
    if (vm.humanTurn && vm.pending.isEmpty() && g.phase != Phase.OCCUPY) { val on = vm.hint != null; tool(if (on) "Ocultar el consejo" else "Pedir consejo", on, { vm.toggleHint() }) { T("?", 18, skin().of(if (on) Part.MAIN else Part.KEY).ink, true) } }
}
@Composable
private fun CardIcon(n: Int, c: Color) = Box(contentAlignment = Alignment.Center) {
    Canvas(Modifier.size(26.dp, 24.dp)) { val z = Size(size.width * .56f, size.height * .86f); val r = CornerRadius(3.dp.toPx()); val st = Stroke(1.6.dp.toPx())
        rotate(-12f) { drawRoundRect(c.copy(.55f), Offset(size.width * .06f, size.height * .08f), z, r, st) }; drawRoundRect(c, Offset(size.width * .36f, size.height * .07f), z, r, st) }
    T("$n", 12, c, true, Modifier.padding(start = 7.dp), lines = 1)
}

/** Desanda los reagrupes del turno; si no hay ninguno, permite volver a atacar. */
@Composable
private fun Undo(vm: GameModel, g: Game, m: Modifier) { vm.tick; if (vm.moves.isEmpty()) Btn("Volver a atacar", m, compact = true, enabled = g.canReopenAttack) { vm.reopenAttack() } else Btn("Deshacer todo", m, compact = true) { vm.undoMoves() } }

/** De quién es el turno y qué está haciendo; a la persona le dice qué tocar. */
@Composable
private fun Banner(vm: GameModel, g: Game, onClick: () -> Unit) { vm.tick; val s = vm.seats[g.current]; val over = g.phase == Phase.OVER; val you = vm.humanTurn && vm.seats.count { it.human } == 1
    if (over) { Again(vm, Modifier); return }
    Row(Modifier.skin(Part.PANEL, 14.dp).clickable(onClickLabel = "Ver el historial", onClick = onClick).height(IntrinsicSize.Min)) {
        Box(Modifier.width(7.dp).fillMaxHeight().background(vm.color(g.current)))
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            T(if (you) "Tu turno" else "Turno de ${s.name}", 15, Ink, true, lines = 1)
            T(phaseName(g.phase, you), 12, Gold, true, lines = 1)
            T(if (!vm.humanTurn) vm.log.lastOrNull()?.text ?: "" else if (g.phase == Phase.ATTACK) "Tocá un país tuyo y después el que querés atacar." else "Tocá el país que manda y después el vecino que recibe.", 11, Dim, lines = 3)
        }
    }
}
private fun phaseName(p: Phase, you: Boolean) = when (p) { Phase.PLACE -> if (you) "Incorporás" else "Incorpora"; Phase.ATTACK, Phase.OCCUPY -> if (you) "Atacás" else "Ataca"; else -> if (you) "Reagrupás" else "Reagrupa" }

/** Orden de juego, de arriba hacia abajo: quién juega ahora, cuántos países tiene cada uno y quién sigue. */
@Composable
private fun TurnRail(vm: GameModel, g: Game, m: Modifier, onClick: () -> Unit) = Column(m.padding(end = 3.dp).skin(Part.RAIL, 14.dp).clickable(onClickLabel = "Ver el orden de juego", onClick = onClick).semantics { contentDescription = "Orden de juego" }.padding(vertical = 5.dp), Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) {
    vm.tick; T("Ronda", 8, Dim, lines = 1); T("${g.round}", 14, Gold, true, lines = 1)
    for (i in 0 until g.n) { val p = g.order[i]; val on = p == g.current && g.phase != Phase.OVER; val alive = g.alive(p); val c = vm.color(p)
        Column(Modifier.fillMaxWidth().alpha(if (alive) 1f else .4f), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(if (on) 34.dp else 25.dp).clip(CircleShape).background(if (on) c else lerp(c, Color.Black, .22f)).border(if (on) 2.5.dp else 1.dp, if (on) Color.White else Color.White.copy(.4f), CircleShape), Alignment.Center) { T(if (alive) "${g.count[p]}" else "✕", if (on) 15 else 12, Color.White, true, lines = 1) }
            T(vm.seats[p].name, if (vm.seats[p].name.length > 8) 7 else 8, if (on) Color.White else Dim, on, align = TextAlign.Center, lines = 1)
        } }
}

/** Dados grandes sobre el tablero oscurecido: quién ataca, quién defiende, qué salió y qué perdió cada uno. Se van solos o al tocarlos. */
@Composable
private fun BoxScope.DiceTable(vm: GameModel, start: Dp) {
    val now = vm.shownRoll; var r by remember { mutableStateOf<Roll?>(null) }; val spin = remember { Animatable(1f) }
    // Al entrar en la pantalla no se repite una tirada vieja.
    val seen = remember { arrayOf(now) }
    LaunchedEffect(now) { if (now === seen[0]) return@LaunchedEffect; seen[0] = now; r = now; if (now != null) { spin.snapTo(0f); spin.animateTo(1f, tween(330)); delay(if (now.conquered) 1500 else 1150); r = null } }
    val veil by animateFloatAsState(if (r != null) .55f else 0f, tween(220), label = "velo"); if (veil > 0f) Box(Modifier.fillMaxSize().background(Color(0xFF050B10).copy(veil)))
    val x = r ?: return; val done = spin.value >= 1f; val pairs = minOf(x.att.size, x.def.size)
    @Composable fun side(who: String, c: Color, d: IntArray, t: Int, loss: Int, attacker: Boolean) = Column(Modifier.width(IntrinsicSize.Max).widthIn(min = 200.dp).skin(Part.PANEL, 16.dp).border(2.dp, c, RoundedCornerShape(16.dp)), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().background(lerp(c, Color.Black, .25f)).padding(horizontal = 12.dp, vertical = 5.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { T(who, 15, Color.White, true, lines = 1); T(if (attacker) "ataca" else "defiende", 11, Color.White.copy(.8f), lines = 1) }
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), Arrangement.spacedBy(9.dp)) { d.forEachIndexed { i, v -> val win = i < pairs && (x.att[i] > x.def[i]) == attacker; Die(if (done) v else 1 + (v * 7 + i * 5 + (spin.value * 9).toInt() * 3) % 6, if (!done) 0 else if (win) 1 else if (i < pairs) -1 else 0, vm.look) } }
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { T(WorldMap.names[t], 14, Ink, true, lines = 1); T(if (!done) "" else if (loss > 0) "pierde $loss" else "no pierde", 14, if (loss > 0) Danger else Good, true, lines = 1) }
    }
    Column(Modifier.align(Alignment.Center).padding(start = start, end = 40.dp).semantics { contentDescription = "Tirada de dados" }.clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { r = null }, Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { side(vm.seats[x.attacker].name, vm.color(x.attacker), x.att, x.from, x.lossA, true); side(vm.seats[x.defender].name, vm.color(x.defender), x.def, x.to, x.lossD, false) }
        if (done && x.conquered) T("¡${vm.seats[x.attacker].name} conquista ${WorldMap.names[x.to]}!".replace("¡Vos conquista ", "¡Conquistaste "), 18, Gold, true, Modifier.skin(Part.PANEL, 12.dp).padding(horizontal = 16.dp, vertical = 6.dp), lines = 1)
    }
}
/** Porcentaje del ataque elegido; al tocarlo cambia entre conquistar el país y ganar la tirada. En la barra ([bar]) no hay alto para tres renglones: el empate va al costado. */
@Composable
private fun Odds(vm: GameModel, att: Int, def: Int, m: Modifier, bar: Boolean = false) {
    fun pc(x: Double) = Math.round(x * 100).toInt()
    val roll = if (vm.chance == Chance.ROLL) Battle.roll(att, def) else null; val tie = roll != null && roll.tie > 0; val side = bar && tie
    val win = pc(roll?.win ?: Battle.pWin(att, def)); val good = if (roll == null) win else pc(roll.win + roll.tie / 2)   // con dos dados puede perder uno cada uno: para el color, eso es media victoria
    Row((if (bar) m.width(if (side) 112.dp else 72.dp) else m).heightIn(min = if (bar) 44.dp else 50.dp).skin(Part.TRACK, 10.dp).clickable(onClickLabel = "Cambiar qué porcentaje se muestra") { vm.chooseChance(Chance.entries[1 - vm.chance.ordinal]) }
        .semantics { contentDescription = "Porcentaje ${vm.chance.label.lowercase()}" }, Arrangement.SpaceEvenly, Alignment.CenterVertically) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            T(if (win >= 100) "+99 %" else "$win %", 16, if (good >= 65) Good else if (good >= 40) Gold else Danger, true, lines = 1)
            T(if (roll == null) "conquistar" else "${roll.attDice} contra ${roll.defDice}", 10, Dim, lines = 1)
            if (tie && !side) T("${pc(roll!!.tie)} % empate", 10, Dim, lines = 1)
        }
        if (side) Column(horizontalAlignment = Alignment.CenterHorizontally) { T("${pc(roll!!.tie)} %", 13, Dim, true, lines = 1); T("empate", 10, Dim, lines = 1) }
    }
}

/** Los mismos controles en una sola fila, para pantallas donde la tarjeta taparía Sudamérica. */
@Composable
private fun RowScope.Bar(vm: GameModel, g: Game, cards: () -> Unit, log: () -> Unit) {
    vm.tick; val M = WorldMap; val c = vm.color(g.current); val a = vm.from; val d = vm.to; val fit = Modifier.fillMaxHeight(); val grow = Modifier.weight(1f); val count = Modifier.width(154.dp)
    if (!vm.humanTurn) { if (g.phase == Phase.OVER) Again(vm, grow) else Box(grow) { LogPill(vm, log) }; return }
    when (g.phase) {
        Phase.PLACE -> { val ok = a >= 0 && g.owner[a] == g.current
            // El aviso ocupa el lugar del texto: suelto sobre el mapa tapaba Sudamérica.
            if (fullHand(vm, g)) T("Tenés 5 tarjetas: canjeá o no recibís otra.", 12, Gold, true, grow.clickable(onClickLabel = "Ver las tarjetas", onClick = cards), lines = 3)
            else T(batchName(vm, g), 13, Gold, true, grow, lines = 2)
            Counter("${vm.poolLeft()}", c, ok && vm.canUnplace(a) > 0, ok && vm.canPlace(a) > 0, { vm.unplace(a, 1) }, count) { vm.place(a, 1) }
            if (vm.batch > 0) Btn("Atrás", fit.width(100.dp)) { vm.previousBatch() }
            // El lugar de "Listo" queda reservado: si apareciera donde está el "+", un toque de más confirmaría sin querer.
            if (vm.poolLeft() != 0) Spacer(Modifier.width(100.dp))
        }
        Phase.ATTACK -> { val pair = a >= 0 && d >= 0 && g.owner[d] != g.current
            PairBar(if (a >= 0) M.names[a] else "Desde…", if (a >= 0) g.armies[a] else null, c, { vm.cycleFrom(1) }, if (pair) M.names[d] else "¿Cuál?", if (pair) g.armies[d] else null, if (pair) vm.color(g.owner[d]) else Panel2, a >= 0, grow) { vm.cycleTo(1) }
            if (pair) { Odds(vm, g.armies[a], g.armies[d], Modifier, bar = true); Btn("Atacar", fit.width(100.dp), primary = true, compact = true) { vm.attackOnce() } }
        }
        Phase.OCCUPY -> { val mx = occupyMax(g)
            Column(grow) { T("¡${M.names[g.occTo]} es tuyo!", 14, Good, true, lines = 1); T("¿Con cuántos lo ocupás?", 12, Dim, lines = 1) }
            for (k in 1..mx) Btn("$k", fit.width(72.dp), primary = k == mx, compact = true) { vm.occupy(k) }
        }
        Phase.FORTIFY -> { val pair = a >= 0 && d >= 0; val n = vm.moved(a, d); val more = vm.canShift()
            PairBar(if (a >= 0) M.names[a] else "Desde…", if (a >= 0) g.armies[a] else null, c, { vm.cycleFrom(1) }, if (pair) M.names[d] else "¿Cuál?", if (pair) g.armies[d] else null, c, a >= 0, grow) { vm.cycleTo(1) }
            if (pair) { Counter("$n", c, n > 0, more > 0, { vm.unshift(1) }, count) { vm.shift(1) }; Btn("Todos", fit.width(66.dp), compact = true, enabled = more > 0) { vm.shift(99) } } else Undo(vm, g, fit.width(150.dp))
        }
        Phase.OVER -> {}
    }
}
@Composable
private fun Again(vm: GameModel, m: Modifier) = Row(m, Arrangement.spacedBy(5.dp)) { Btn("Ver el resultado", Modifier.weight(1f), primary = true, compact = true) { vm.dismissedOver = false }; Btn("Volver al menú", Modifier.weight(1f), compact = true) { vm.abandon() } }

/** Cantidad grande con − y + a los costados; mantener apretado repite. */
@Composable
private fun Counter(n: String, c: Color, minus: Boolean, plus: Boolean, onMinus: () -> Unit, m: Modifier = Modifier.fillMaxWidth(), onPlus: () -> Unit) = Row(m, Arrangement.SpaceBetween, Alignment.CenterVertically) {
    Repeat("−", "Quitar uno", minus, onMinus)
    Box(Modifier.size(42.dp).clip(CircleShape).background(lerp(c, Color.Black, .55f)).border(2.5.dp, c, CircleShape), Alignment.Center) { T(n, 20, Color.White, true, lines = 1) }
    Repeat("+", "Sumar uno", plus, onPlus)
}
@Composable
private fun Repeat(s: String, label: String, enabled: Boolean, onClick: () -> Unit) {
    val act by rememberUpdatedState(onClick); val on by rememberUpdatedState(enabled); val scope = rememberCoroutineScope()
    Box(Modifier.size(52.dp, 44.dp).skin(Part.KEY, 12.dp, on = enabled)
        .semantics { contentDescription = label; role = Role.Button; if (!enabled) disabled(); onClick { if (on) act(); on } }
        .pointerInput(Unit) { detectTapGestures(onPress = { if (on) { act(); val j = scope.launch { delay(420); while (on) { act(); delay(90) } }; tryAwaitRelease(); j.cancel() } }) }, Alignment.Center) { T(s, 28, skin().key.ink, true) }
}

/** Origen y destino, uno al lado del otro. Tocar cualquiera pasa al siguiente posible. */
@Composable
private fun PairBar(n1: String, a1: Int?, c1: Color, on1: () -> Unit, n2: String, a2: Int?, c2: Color, enabled2: Boolean, m: Modifier = Modifier.fillMaxWidth(), on2: () -> Unit) = Row(m.height(40.dp), Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
    @Composable fun half(n: String, a: Int?, c: Color, on: Boolean, l: String, f: () -> Unit) = Column(Modifier.weight(1f).fillMaxHeight().then(if (a == null) Modifier.skin(Part.TRACK, 10.dp) else Modifier.skin(Part.PLATE, 10.dp, lerp(c, Color.Black, .22f))).clickable(enabled = on, onClickLabel = l, onClick = f), Arrangement.Center, Alignment.CenterHorizontally) {
        T(n, 11, if (a == null) Dim else Color.White, a != null, lines = 1); if (a != null) T("$a", 15, Color.White, true, lines = 1)
    }
    half(n1, a1, c1, true, "Cambiar el país de origen", on1); T("›", 16, Dim, true); half(n2, a2, c2, enabled2, "Cambiar el país de destino", on2)
}

@Composable
private fun Players(vm: GameModel, g: Game) = Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
    vm.tick
    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.Bottom) { T("Ronda ${g.round}", 11, Gold, true, Modifier.weight(1f), lines = 1); listOf("País", "Ejér.", "Tarj.").forEach { T(it, 9, Dim, modifier = Modifier.width(30.dp), align = TextAlign.End, lines = 1) } }
    for (i in 0 until g.n) { val p = g.order[i]; val on = p == g.current && g.phase != Phase.OVER; val alive = g.alive(p)
        var arm = 0; for (t in g.owner.indices) if (g.owner[t] == p) arm += g.armies[t]
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(if (on) Panel2 else Color.Transparent).padding(horizontal = 4.dp, vertical = 1.dp).alpha(if (alive) 1f else .4f), verticalAlignment = Alignment.CenterVertically) {
            Dot(vm.color(p), 10.dp); Spacer(Modifier.width(5.dp)); T(vm.seats[p].name, 12, Ink, on, Modifier.weight(1f), lines = 1)
            listOf(g.count[p], arm, g.hand[p].size).forEach { T("$it", 12, Ink, on, Modifier.width(30.dp), TextAlign.End, 1) }
        } }
}


/** Tarjetas de la persona. Las elegidas para el canje se levantan y brillan; las otras se apagan. */
@Composable
private fun Cards(vm: GameModel, g: Game, close: () -> Unit) = Sheet("Tus tarjetas", close, 640.dp) {
    vm.tick
    val v = vm.viewer; if (v < 0) return@Sheet; val hand = g.hand[v].toList()
    val can = vm.humanTurn && g.current == v && g.phase == Phase.PLACE && g.round >= 4 && vm.pending.isEmpty(); val best = Game.bestSet(hand, g.claimed)
    // Si se puede canjear, abre con el mejor trío ya marcado.
    val sel = remember(hand) { mutableStateListOf<Int>().apply { if (can && best != null) addAll(best) } }; val ok = sel.size == 3 && Game.isSet(sel[0], sel[1], sel[2])
    val sets = remember(hand) { hand.indices.flatMap { i -> (i + 1 until hand.size).flatMap { k -> (k + 1 until hand.size).map { listOf(hand[i], hand[k], hand[it]) } } }.filter { Game.isSet(it[0], it[1], it[2]) } }
    /** Si [c] puede completar un canje con lo ya elegido. */
    fun fits(c: Int) = sel.size < 3 && sets.any { c in it && it.containsAll(sel) }
    if (hand.isEmpty()) T("Todavía no tenés tarjetas. Conquistá un país en tu turno para recibir una.", 14, Dim)
    Row(Modifier.padding(top = 12.dp, bottom = 4.dp), Arrangement.spacedBy(10.dp)) { hand.forEach { c -> val on = c in sel; val off = sel.isNotEmpty() && !on
        val up by animateDpAsState(if (on) (-10).dp else 0.dp, label = "u")
        Column(Modifier.weight(1f, false).width(113.dp), Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) {
        Box(Modifier.offset(y = up).alpha(if (off) (if (fits(c)) .62f else .32f) else 1f)) {
            if (on) for (k in 3 downTo 1) Box(Modifier.matchParentSize().drawBehind { val e = k * 4.dp.toPx(); drawRoundRect(Gold.copy(.24f), Offset(-e, -e), Size(size.width + 2 * e, size.height + 2 * e), CornerRadius(12.dp.toPx() + e)) })
            CardFace(c, vm.look, Modifier.fillMaxWidth().border(if (on) 2.5.dp else 0.dp, if (on) Color(0xFFFFE08A) else Color.Transparent, CardShape)
                .clickable(onClickLabel = if (on) "Sacar del canje" else "Usar en el canje") { if (on) sel.remove(c) else { if (sel.size == 3) sel.clear(); sel.add(c) } }.semantics { selected = on })
            if (on) Box(Modifier.align(Alignment.TopEnd).offset(7.dp, (-7).dp).size(24.dp).clip(CircleShape).background(Gold), Alignment.Center) { T("✓", 14, Color(0xFF2A1E00), true, lines = 1) }
        }
        T(if (g.claimed[c]) "Premio cobrado" else if (g.owner[c] == v) "+3 al terminar" else "+3 si es tuyo", 10, if (on) Gold else Dim, align = TextAlign.Center, lines = 1)
        } } }
    if (hand.isNotEmpty()) { Spacer(Modifier.height(10.dp)); val kinds = sel.map { Game.symbol(it) }
        T(when { !can && best == null -> "Todavía no tenés tres iguales ni tres distintas."; !can -> "Los canjes se hacen al empezar a incorporar, desde la ronda 4."; best == null -> "Todavía no tenés tres iguales ni tres distintas."
            ok -> (if (3 in kinds) "Trío con comodín" else if (kinds.distinct().size == 1) "Tres iguales" else "Tres distintas") + ": recibís ${g.exchangeValue(v)} ejércitos."; sel.size == 3 -> "Esas tres no forman un canje."; else -> "Elegí tres iguales o tres distintas." }, 14, if (ok && can) Gold else Dim, ok && can)
        Spacer(Modifier.height(8.dp)); Btn("Canjear por ${g.exchangeValue(v)}", Modifier.fillMaxWidth(), primary = true, enabled = can && ok) { vm.exchange(sel.toList()); close() } }
}
/** La tarjeta que se gana al terminar el turno. Se guarda sola a los pocos segundos, o al tocar. */
@Composable
private fun GotCard(n: NewCard, look: Look, keep: () -> Unit) {
    LaunchedEffect(n) { delay(3200); keep() }
    val pop = remember(n) { Animatable(.7f) }; LaunchedEffect(n) { pop.animateTo(1f, spring(.55f, 500f)) }; val name = WorldMap.names[n.card]
    Box(Modifier.fillMaxSize().background(Color(0xFF050B10).copy(.6f)).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClick = keep), Alignment.Center) {
        Row(Modifier.widthIn(max = 470.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }.skin(Part.PANEL, 18.dp).padding(18.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
            CardFace(n.card, look, Modifier.width(176.dp))
            Column(Modifier.weight(1f, false), Arrangement.spacedBy(8.dp)) {
                T("¡Nueva tarjeta!", 22, Gold, true, family = Title)
                T(if (n.paid) "$name es tuyo: recibe 3 ejércitos." else "Si conquistás $name, recibe 3 ejércitos.", 15)
                if (n.others.isNotEmpty()) T("También cobran 3: " + n.others.joinToString { WorldMap.names[it] } + ".", 13, Dim)
                Btn("Continuar", Modifier.fillMaxWidth(), primary = true, compact = true, onClick = keep) }
        }
    }
}
@Composable
private fun Continents(vm: GameModel, g: Game) = Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
    vm.tick
    Column(Modifier.weight(1.4f), Arrangement.spacedBy(5.dp)) { for (c in 0 until 6) { val m = WorldMap.members[c]; val top = (0 until g.n).maxBy { p -> m.count { g.owner[it] == p } }; val k = m.count { g.owner[it] == top }
        Row(verticalAlignment = Alignment.CenterVertically) { T(WorldMap.continents[c], 14, CONT[c], true, Modifier.weight(1f)); T("+${WorldMap.bonus[c]}", 14, Gold, true, Modifier.width(34.dp)); Dot(vm.color(top), 10.dp); T(" $k de ${m.size}", 12, Dim, modifier = Modifier.width(56.dp)) } } }
    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) { T("Canjes de cada jugador", 13, Dim, true); for (i in 0..5) T("${i + 1}.º canje: ${Game.exchangeValueFor(i)} ejércitos", 13); T("Después, 4 más cada vez.", 12, Dim) }
}

@Composable
private fun GameOver(vm: GameModel, g: Game) = Sheet(if (vm.seats[g.winner].name == "Vos") "¡Ganaste!" else if (vm.seats[g.winner].human) "¡Victoria de ${vm.seats[g.winner].name}!" else "Ganó ${vm.seats[g.winner].name}", null, 640.dp) {
    T(vm.winReason() + ", en ${g.round} rondas.", 15, Gold, true); Spacer(Modifier.height(8.dp))
    // Jugadores a la izquierda y evolución a la derecha: uno abajo del otro no entraban seis.
    Row(Modifier.weight(1f, false).heightIn(max = 200.dp), Arrangement.spacedBy(18.dp)) {
        Column(Modifier.weight(1.25f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(3.dp)) { for (p in 0 until g.n) Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) { Box(Modifier.padding(top = 4.dp)) { Dot(vm.color(p), 10.dp) }; Column {
            T("${vm.seats[p].name} (${vm.seats[p].kind.label}): ${g.count[p]} países", 13, Ink, p == g.winner); if (g.cfg.objectives) T(vm.objectiveText(p), 11, Dim) } } }
        Column(Modifier.weight(1f)) { T("Países de cada jugador por ronda", 12, Dim, lines = 2)
            Canvas(Modifier.fillMaxWidth().height(110.dp).padding(vertical = 6.dp)) {
                val h = vm.history; if (h.size > 1) { drawLine(Dim.copy(.4f), Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
                    for (p in 0 until g.n) { val path = Path(); h.forEachIndexed { i, c -> val x = size.width * i / (h.size - 1); val y = size.height * (1 - c[p] / 43f); if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }; drawPath(path, vm.color(p), style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)) } }
            } }
    }
    Spacer(Modifier.height(10.dp)); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Btn("Ver el mapa", Modifier.weight(1f)) { vm.dismissedOver = true }; Btn("Menú", Modifier.weight(1f)) { vm.abandon() }; Btn("Revancha", Modifier.weight(1f), primary = true) { vm.start(vm.lastSetup()) } }
}
