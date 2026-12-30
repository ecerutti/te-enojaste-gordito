package ar.conquista.app

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import conquista.engine.*

@Composable
fun AppRoot(vm: GameModel, geo: Geo) = AppTheme { val ctx = androidx.compose.ui.platform.LocalContext.current; val look = vm.look; val skin = remember(look) { skinOf(ctx, look) }
    CompositionLocalProvider(LocalSkin provides skin) { Box(Modifier.fillMaxSize().backdrop()) { FitScreen {
        when (vm.screen) {
            Screen.MENU -> Menu(vm, geo)
            Screen.SETUP -> { BackHandler { vm.screen = Screen.MENU }; SetupScreen(vm) }
            Screen.GAME -> GameScreen(vm, geo)
            Screen.RULES -> { BackHandler { vm.screen = Screen.MENU }; RulesScreen { vm.screen = Screen.MENU } }
            Screen.STATS -> { BackHandler { vm.screen = Screen.MENU }; StatsScreen(vm) }
        }
    } } }
}

/**
 * Adapta toda la app al tamaño de la pantalla. Todo está pensado para 640×360 dp o más: si hay menos lugar se achica en proporción,
 * y en las tabletas se agranda para que no queden botones diminutos. La letra del sistema se respeta hasta [MAX_FONT], que es lo que entra
 * en el tablero; las reglas, que se desplazan, usan la letra completa.
 */
@Composable
private fun FitScreen(content: @Composable () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val d = LocalDensity.current; val w = maxWidth.value; val h = maxHeight.value; val small = minOf(w / 640, h / 360); val big = minOf(w / 800, h / 480)
    val zoom = if (small < 1f) small.coerceAtLeast(.55f) else big.coerceIn(1f, 1.7f)
    CompositionLocalProvider(LocalDensity provides Density(d.density * zoom, minOf(d.fontScale, MAX_FONT)), LocalFullFont provides d.fontScale, content = content)
}
private const val MAX_FONT = 1.15f
/** Tamaño de letra que la persona eligió en el sistema, sin tope. */
private val LocalFullFont = compositionLocalOf { 1f }

@Composable
private fun Menu(vm: GameModel, geo: Geo) {
    var ask by remember { mutableStateOf(false) }
    val base = skin().panel.c
    Canvas(Modifier.fillMaxSize()) {
        val s = maxOf(size.width / 2100f, size.height / 1150f)
        withTransform({ translate((size.width - 2200 * s) / 2 + size.width * .12f, (size.height - 1200 * s) / 2); scale(s, s, androidx.compose.ui.geometry.Offset.Zero) }) {
            for (t in geo.path.indices) { drawPath(geo.path[t], SEAT[(t * 7 + WorldMap.continentOf[t]) % 6].copy(.26f)) }
        }
        drawRect(Brush.horizontalGradient(listOf(base.copy(.9f), base.copy(.75f), Color.Transparent)))
    }
    Row(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 28.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        // El margen de adentro es para el borde de los botones, que se dibuja apenas por fuera.
        Column(Modifier.widthIn(max = 330.dp).verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
            T("T.E,G.", 54, Gold, true, family = Title); T("Te Enojaste, Gordito", 24, Ink, true, family = Title)
            T("Conquistá el mundo sin conexión", 15, Dim); Spacer(Modifier.height(14.dp))
            if (vm.hasSave) { Btn("Continuar partida", Modifier.fillMaxWidth(), primary = true) { vm.resume() }; Spacer(Modifier.height(8.dp)) }
            Btn("Nueva partida", Modifier.fillMaxWidth(), primary = !vm.hasSave) { if (vm.hasSave) ask = true else vm.screen = Screen.SETUP }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Btn("Reglas", Modifier.weight(1f)) { vm.screen = Screen.RULES }; Btn("Mis resultados", Modifier.weight(1f)) { vm.screen = Screen.STATS } }
        }
    }
    val ctx = androidx.compose.ui.platform.LocalContext.current; val version = remember { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp, vertical = 8.dp), Alignment.BottomEnd) { T("v$version", 11, Dim, lines = 1) }
    if (ask) Sheet("¿Empezar otra partida?", { ask = false }, 400.dp) {
        T("La partida guardada se reemplaza cuando empieces la nueva.", 14, Dim); Spacer(Modifier.height(12.dp))
        Btn("Elegir la nueva partida", Modifier.fillMaxWidth(), primary = true) { ask = false; vm.screen = Screen.SETUP }
    }
}

/** Un casillero por color: tocarlo cambia entre humano, bot y vacío. */
@Composable
fun SetupScreen(vm: GameModel) {
    val init = remember { vm.lastSetup() }
    val slots = remember { mutableStateListOf<Seat?>().apply { for (c in 0 until 6) add(init.seats.find { it.color == c }) } }
    var level by remember { mutableStateOf(init.seats.lastOrNull { !it.human }?.kind ?: Kind.MARSHAL) }
    var obj by remember { mutableStateOf(init.objectives) }; var des by remember { mutableStateOf(init.destruction) }
    var rot by remember { mutableStateOf(init.rotating) }; var div by remember { mutableStateOf(init.divided) }
    val n = slots.count { it != null }; val canObj = n >= 3; if (!canObj && obj) obj = false
    fun bot(c: Int) = Seat(BOT_NAMES.first { x -> slots.none { it?.name == x } }, level, c)
    fun human(c: Int) = Seat(if (slots.none { it?.name == "Vos" }) "Vos" else (2..7).map { "Jugador $it" }.first { x -> slots.none { it?.name == x } }, Kind.HUMAN, c)
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Btn("Volver", compact = true) { vm.screen = Screen.MENU }
            Column(Modifier.weight(1f)) { T("Nueva partida", 21, Ink, true, family = Title, lines = 1); FitText(if (n < 2) "Hacen falta al menos 2 jugadores." else "$n jugadores. Tocá un color para cambiar entre humano, bot y vacío.", 12, if (n < 2) Danger else Dim, false, 1, Modifier.fillMaxWidth(), TextAlign.Start) }
            Btn("Comenzar", Modifier.width(160.dp), primary = true, enabled = n >= 2) { vm.start(Setup(slots.filterNotNull(), obj, des, rot, div)) }
        }
        Row(Modifier.fillMaxWidth().weight(1f, false).heightIn(max = 300.dp), Arrangement.spacedBy(8.dp)) {
            for (c in 0 until 6) { val s = slots[c]; val col = SEAT[c]
                Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(14.dp)).background(if (s == null) Panel.copy(.5f) else lerp(col, Color.Black, .55f)).border(if (s == null) 1.dp else 2.dp, col.copy(if (s == null) .35f else 1f), RoundedCornerShape(14.dp))
                    .clickable(onClickLabel = "Cambiar ${COLOR_NAMES[c]}") { slots[c] = when { s == null -> human(c); s.human -> { slots[c] = null; bot(c) }; else -> null } }.padding(6.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
                    Figure(s?.kind, col, Modifier.weight(1f).fillMaxWidth().padding(4.dp))
                    if (s == null) { T("Vacío", 14, Dim, true); T(COLOR_NAMES[c], 11, Dim) } else {
                        Row(verticalAlignment = Alignment.CenterVertically) { if (s.human) BasicTextField(s.name, { slots[c] = s.copy(name = it.take(14)) }, Modifier.fillMaxWidth(), singleLine = true, textStyle = TextStyle(Color.White, 14.sp, androidx.compose.ui.text.font.FontWeight.Bold, textAlign = TextAlign.Center), cursorBrush = SolidColor(Gold), decorationBox = { f -> Box(Modifier.fillMaxWidth().heightIn(min = 32.dp), Alignment.Center) { f() } }) else T(s.name, 14, Color.White, true, lines = 1) }
                        if (s.human) T("Humano", 12, Good, true, Modifier.padding(vertical = 6.dp))
                        else Box(Modifier.clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(.3f)).clickable(onClickLabel = "Cambiar nivel") { slots[c] = s.copy(kind = Kind.entries[1 + s.kind.ordinal % 4]) }.heightIn(min = 32.dp).padding(horizontal = 10.dp), Alignment.Center) { T(s.kind.label, 12, Gold, true, lines = 1) }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
            @Composable fun RowScope.opt(t: String, w: Float, sub: String, body: @Composable () -> Unit) = Column(Modifier.weight(w), Arrangement.spacedBy(3.dp)) { T(t, 12, Dim, true, lines = 1); body(); T(sub, 11, Dim, lines = 2) }
            opt("Nivel de todos los bots", 1.25f, "${level.hint}. También podés tocar el nivel de cada uno.") { Choice(Kind.entries.drop(1).map { it.label }, level.ordinal - 1) { k -> level = Kind.entries[k + 1]; for (i in slots.indices) slots[i]?.let { if (!it.human) slots[i] = it.copy(kind = level) } } }
            opt("Para ganar", 1f, if (!canObj) "Los objetivos secretos necesitan 3 jugadores." else if (obj) "Gana quien cumpla su carta secreta o llegue a 25 países." else "Gana quien conquiste los 43 países.") { Choice(listOf("Dominar el mundo", "Objetivos secretos"), if (obj) 1 else 0, enabled = canObj) { obj = it == 1 } }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
            @Composable fun RowScope.line(t: String, a: String, b: String, v: Boolean, set: (Boolean) -> Unit) = Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { T(t, 12, Dim, true, lines = 2); Choice(listOf(a, b), if (v) 1 else 0, Modifier.weight(1f)) { set(it == 1) } }
            line("Orden", "Fijo", "Rotativo", rot) { rot = it }; line("Turnos", "Completos", "Divididos", div) { div = it }
            if (obj) line("Destruir color", "Con", "Sin", !des) { des = !it }
        }
    }
}

/** Dibujo del casillero: persona, robot o lugar libre. */
@Composable
private fun Figure(k: Kind?, c: Color, m: Modifier) = Canvas(m) {
    val u = minOf(size.width, size.height); val o = androidx.compose.ui.geometry.Offset((size.width - u) / 2, (size.height - u) / 2)
    fun at(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(o.x + x * u, o.y + y * u)
    fun sz(w: Float, h: Float) = androidx.compose.ui.geometry.Size(w * u, h * u)
    fun round(x: Float, y: Float, w: Float, h: Float, r: Float, col: Color) = drawRoundRect(col, at(x, y), sz(w, h), androidx.compose.ui.geometry.CornerRadius(r * u))
    val hi = lerp(c, Color.White, .3f)
    when {
        k == null -> { drawLine(c.copy(.5f), at(.5f, .32f), at(.5f, .68f), u * .06f, StrokeCap.Round); drawLine(c.copy(.5f), at(.32f, .5f), at(.68f, .5f), u * .06f, StrokeCap.Round) }
        k == Kind.HUMAN -> { drawCircle(hi, u * .19f, at(.5f, .29f)); drawPath(Path().apply { moveTo(at(.14f, .94f).x, at(.14f, .94f).y); cubicTo(at(.14f, .46f).x, at(.14f, .5f).y, at(.86f, .5f).x, at(.86f, .5f).y, at(.86f, .94f).x, at(.86f, .94f).y); close() }, hi) }
        else -> {
            drawLine(hi, at(.5f, .2f), at(.5f, .08f), u * .045f, StrokeCap.Round); drawCircle(Gold, u * .05f, at(.5f, .07f))
            round(.2f, .2f, .6f, .42f, .1f, hi); drawCircle(Color(0xFF14202B), u * .065f, at(.37f, .39f)); drawCircle(Color(0xFF14202B), u * .065f, at(.63f, .39f)); round(.36f, .51f, .28f, .045f, .02f, Color(0xFF14202B))
            round(.26f, .67f, .48f, .27f, .07f, hi); round(.12f, .69f, .1f, .2f, .05f, hi); round(.78f, .69f, .1f, .2f, .05f, hi)
            for (i in 0 until k.ordinal) drawCircle(Gold, u * .035f, at(.5f + (i - (k.ordinal - 1) / 2f) * .1f, .8f)) // rango del bot
        }
    }
}

@Composable
private fun StatsScreen(vm: GameModel) = Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Btn("Volver", compact = true) { vm.screen = Screen.MENU }; T("Mis resultados", 22, Ink, true, family = Title) }
    Spacer(Modifier.height(12.dp)); T("Partidas terminadas con un solo humano, según el bot más fuerte de la mesa.", 13, Dim); Spacer(Modifier.height(10.dp))
    Column(Modifier.widthIn(max = 560.dp).skin(Part.PANEL, 14.dp).padding(14.dp), Arrangement.spacedBy(10.dp)) {
        Row { T("", modifier = Modifier.weight(1f)); T("Dominación", 13, Dim, true, Modifier.weight(1f)); T("Objetivos", 13, Dim, true, Modifier.weight(1f)) }
        Kind.entries.drop(1).forEach { k -> Row { T(k.label, 15, Ink, true, Modifier.weight(1f)); for (o in listOf(false, true)) { val (w, p) = vm.record(o, k); T(if (p == 0) "Sin partidas" else "Ganaste $w de $p", 14, if (p == 0) Dim else Ink, modifier = Modifier.weight(1f)) } } }
    }
}

val RULES = listOf(
    "Objetivo" to "Dominar el mundo: gana quien conquista los 43 países. Objetivos secretos: gana quien cumple su carta o llega primero a 25 países. Si tu carta pide destruir a un color, tenés que quitarle vos el último país; si lo elimina otro, seguís con el objetivo común.",
    "Comienzo" to "Los países se reparten al azar con un ejército cada uno. En la primera ronda todos ponen 5 ejércitos y en la segunda, 3. La tercera es solo de ataque. Desde la cuarta, cada turno empieza incorporando.",
    "Incorporar" to "Recibís la mitad de tus países, redondeada hacia abajo, con un mínimo de 3. Si tenés un continente entero, sumás un extra que va obligatoriamente a ese continente: Asia 6, Europa 5, América del Norte 5, América del Sur 4, África 4, Oceanía 2. Tocá un país para elegirlo; cada toque más sobre el mismo país le suma un ejército.",
    "Atacar" to "Se ataca desde un país con 2 o más ejércitos a uno limítrofe o unido por una ruta marítima. El atacante tira un dado por ejército sin contar el que se queda, hasta 3. El defensor tira uno por ejército, también hasta 3. Se comparan de mayor a menor y los empates son del defensor. El porcentaje que ves antes de atacar es el de quedarte con el país o el de ganar la próxima tirada, según elijas en el menú de la partida o tocando el mismo porcentaje. Una tirada se gana si perdés menos ejércitos que el otro; si pierden los mismos, es empate.",
    "Conquistar" to "Al dejar un país sin ejércitos lo conquistás y pasás entre 1 y 3 ejércitos. Podés seguir atacando todas las veces que quieras.",
    "Reagrupar" to "Al terminar los ataques podés mover ejércitos entre países propios limítrofes: tocá el que manda y después el que recibe; cada toque más sobre el que recibe le pasa otro. Un ejército que ya se movió no puede volver a moverse en ese turno, y siempre queda al menos uno.",
    "Tarjetas" to "Si conquistaste al menos un país recibís una tarjeta. Desde tu tercer canje hacen falta dos conquistas. Si tenés el país de la tarjeta, ese país recibe 3 ejércitos una vez.",
    "Canjes" to "Tres tarjetas del mismo símbolo, o tres distintas, se canjean por ejércitos al empezar a incorporar. El comodín vale por cualquiera. Tus canjes valen 3, 6 y 9; después, 4 más cada vez: 13, 17, 21. Se puede tener hasta 5 tarjetas: con 5 no estás obligado a canjear, pero no recibís otra hasta que lo hagas.",
)

@Composable
fun RulesScreen(onBack: () -> Unit) = Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Btn("Volver", compact = true, onClick = onBack); T("Reglas", 22, Ink, true, family = Title) }
    Spacer(Modifier.height(10.dp)); RulesText(Modifier.widthIn(max = 720.dp))
}
@Composable fun RulesText(m: Modifier) = CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, LocalFullFont.current)) {
    Column(m.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) { RULES.forEach { (a, b) -> Column { T(a, 16, Gold, true); T(b, 14) } } }
}
