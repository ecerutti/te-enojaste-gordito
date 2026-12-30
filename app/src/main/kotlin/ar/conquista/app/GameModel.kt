package ar.conquista.app

import android.app.Application
import android.content.Context
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import conquista.engine.*
import kotlinx.coroutines.*
import java.io.*
import kotlin.random.Random

enum class Kind(val label: String, val hint: String) {
    HUMAN("Humano", "Juega en este teléfono"),
    RECRUIT("Recluta", "Reglas fijas, como los juegos viejos"),
    OFFICER("Oficial", "Táctica evolucionada, con errores a propósito"),
    GENERAL("General", "Táctica evolucionada en miles de torneos"),
    MARSHAL("Mariscal", "Ensaya cada jugada y la respuesta de todos los rivales"),
}

/** Un jugador; [color] es el índice en SEAT y COLOR_NAMES. */
data class Seat(val name: String, val kind: Kind, val color: Int = 0) { val human get() = kind == Kind.HUMAN }
data class Setup(val seats: List<Seat>, val objectives: Boolean, val destruction: Boolean, val rotating: Boolean, val divided: Boolean) {
    fun config() = Config(seats.size, objectives = objectives, destruction = destruction, rotating = rotating, divided = divided)
}

enum class Speed(val label: String, val f: Float) { SLOW("Lenta", 1.7f), NORMAL("Normal", 1f), FAST("Rápida", .4f), INSTANT("Inmediata", 0f) }
enum class Screen { MENU, SETUP, GAME, RULES, STATS }

/** Efecto visible de la última jugada sobre el mapa. */
data class Fx(val from: Int, val to: Int, val color: Int, val id: Int, val lossA: Int = 0, val lossD: Int = 0)
/** Cuándo aparece el cuadro con la tirada de los dados. */
enum class Dice(val label: String) { ALWAYS("Siempre"), MINE("Solo los míos"), NEVER("Nunca") }
/** Qué dice el porcentaje al atacar: quedarse con el país o ganar la próxima tirada. */
enum class Chance(val label: String) { COUNTRY("De conquistar el país"), ROLL("De ganar la tirada") }
data class LogLine(val color: Int, val text: String)

val COLOR_NAMES = listOf("Rojo", "Azul", "Amarillo", "Verde", "Violeta", "Celeste")
val BOT_NAMES = listOf("Aníbal", "Azurduy", "Güemes", "Cleopatra", "Saladino", "Boudica", "Escipión", "Zenobia", "Temístocles", "Belgrano")

/** El asiento de la persona se llama "Vos": el historial le habla de vos. */
private val YOU = mapOf("Vos canjea " to "Canjeás ", "Vos incorpora " to "Incorporás ", "Vos conquista " to "Conquistás ", "Vos mueve " to "Movés ", "Vos gana " to "Ganás ", "¡Vos quedó " to "¡Quedaste ")

/** Tarjeta recién ganada: si el país ya es propio cobra 3 ejércitos; [others] son los que cobran por tarjetas anteriores. */
class NewCard(val card: Int, val paid: Boolean, val others: List<Int>)

class GameModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("conquista", Context.MODE_PRIVATE)
    private val saveFile = File(app.filesDir, "partida.bin")
    private val nets: Bots by lazy { Bots(app) }
    val sound = Sound(app)

    var screen by mutableStateOf(Screen.MENU)
    var tick by mutableIntStateOf(0); private set
    var g: Game? = null; private set
    var seats: List<Seat> = emptyList(); private set
    private var bots: List<Bot?> = emptyList()
    private var job: Job? = null

    // --- selección del humano ---
    var from by mutableIntStateOf(-1)
    var to by mutableIntStateOf(-1)
    val pending = mutableStateMapOf<Int, Int>()
    /** Reagrupes de este turno, de país a país. Ya están hechos en el mapa y se pueden deshacer hasta terminar el turno. */
    val moves = mutableStateMapOf<Pair<Int, Int>, Int>()
    var roll by mutableStateOf<Roll?>(null)
    var fx by mutableStateOf<Fx?>(null)
    val log = mutableStateListOf<LogLine>()
    var thinking by mutableStateOf(false)
    /** Con varios humanos en un teléfono: tapa la pantalla hasta que lo reciba el siguiente. */
    var handover by mutableStateOf(false)
    var paused by mutableStateOf(false); private set
    var hint by mutableStateOf<String?>(null)
    var dismissedOver by mutableStateOf(false)
    val history = ArrayList<IntArray>()
    private var counted = false

    var speed by mutableStateOf(Speed.entries[prefs.getInt("speed", 1)]); private set
    var soundOn by mutableStateOf(prefs.getBoolean("sound", true)); private set
    var names by mutableStateOf(prefs.getBoolean("names", false)); private set
    var hasSave by mutableStateOf(saveFile.exists()); private set

    fun chooseSpeed(s: Speed) { speed = s; prefs.edit().putInt("speed", s.ordinal).apply() }
    fun toggleSound() { soundOn = !soundOn; prefs.edit().putBoolean("sound", soundOn).apply() }
    /** Continente resaltado al tocar su cartel, o -1. */
    var focus by mutableIntStateOf(-1)
    var dice by mutableStateOf(Dice.entries[prefs.getInt("dice", Dice.MINE.ordinal)]); private set
    fun chooseDice(d: Dice) { dice = d; prefs.edit().putInt("dice", d.ordinal).apply() }
    var chance by mutableStateOf(Chance.entries.getOrElse(prefs.getInt("chance", 0)) { Chance.COUNTRY }); private set
    fun chooseChance(c: Chance) { chance = c; prefs.edit().putInt("chance", c.ordinal).apply() }
    var look by mutableStateOf(Look.entries.getOrElse(prefs.getInt("look", 0)) { Look.RELIEF }); private set
    fun chooseLook(l: Look) { look = l; prefs.edit().putInt("look", l.ordinal).apply() }
    /** Última tirada, si corresponde mostrarla. Entre bots a velocidad inmediata no se llegaría a ver. */
    val shownRoll: Roll? get() = roll?.takeIf { val mine = seats[it.attacker].human || seats[it.defender].human; mine && dice != Dice.NEVER || dice == Dice.ALWAYS && speed != Speed.INSTANT }
    /** Países que importan ahora: el elegido y los que puede atacar o reforzar, o los del continente tocado. Null: todos. */
    fun lit(): Set<Int>? {
        val g = g ?: return null; val f = from
        if (focus >= 0) return WorldMap.members[focus].toSet()
        if (humanTurn && batchContinent >= 0) return WorldMap.members[batchContinent].toSet()
        if (!humanTurn || f < 0 || g.owner[f] != g.current) return null
        return when (g.phase) {
            Phase.ATTACK -> WorldMap.adj[f].filter { g.owner[it] != g.current }.toSet() + f
            Phase.OCCUPY -> setOf(g.occFrom, g.occTo)
            Phase.FORTIFY -> WorldMap.adj[f].filter { g.owner[it] == g.current }.toSet() + f
            else -> null
        }
    }
    fun toggleNames() = showNames(!names)
    fun showNames(on: Boolean) { names = on; prefs.edit().putBoolean("names", on).apply() }
    /** País recién tocado: muestra su nombre un momento, sea de quien sea y en cualquier turno. Cada toque es un objeto nuevo y reinicia la cuenta. */
    class Peek(val t: Int)
    var peek by mutableStateOf<Peek?>(null)
    fun play(s: Sfx) { if (soundOn) sound.play(s) }

    val current get() = g?.current ?: 0
    fun color(p: Int) = SEAT[seats[p].color]
    val humanTurn get() = g?.let { it.phase != Phase.OVER && seats[it.current].human && !handover } == true
    /** Humano cuyos datos secretos se pueden mostrar ahora. */
    val viewer: Int get() { val h = seats.indices.filter { seats[it].human }; return if (h.size == 1) h[0] else if (g != null && seats[current].human && !handover) current else -1 }

    fun lastSetup(): Setup {
        val p = prefs.getString("setup", null)
        if (p != null) runCatching {
            val a = p.split('|'); val s = a.drop(4).map { val (k, c, n) = it.split(':', limit = 3); Seat(n, Kind.valueOf(k), c.toInt()) }
            if (s.size in 2..6 && s.map { it.color }.toSet().size == s.size) return Setup(s, a[0] == "1", a[1] == "1", a[2] == "1", a[3] == "1")
        }
        return Setup(listOf(Seat("Vos", Kind.HUMAN)) + (0 until 5).map { Seat(BOT_NAMES[it], Kind.MARSHAL, it + 1) }, objectives = false, destruction = true, rotating = true, divided = false)
    }
    private fun b(x: Boolean) = if (x) "1" else "0"

    fun start(s: Setup, rng: Random = Random.Default) {
        prefs.edit().putString("setup", (listOf(b(s.objectives), b(s.destruction), b(s.rotating), b(s.divided)) + s.seats.map { "${it.kind}:${it.color}:${it.name.replace("|", " ")}" }).joinToString("|")).apply()
        begin(Game.new(s.config(), rng), s.seats); history.clear(); history += g!!.count.copyOf(); counted = false
        say(-1, "Comienza la partida. Abre ${seats[current].name}.")
        save()
    }

    private fun begin(game: Game, st: List<Seat>) {
        job?.cancel(); g = game; seats = st; bots = st.map { nets.make(it.kind, game.cfg) }
        focus = -1; clearSel(); log.clear(); roll = null; fx = null; newCard = null; paused = false; hint = null; dismissedOver = false
        handover = multi && seats[game.current].human; screen = Screen.GAME; tick++; kick()
    }
    private val multi get() = seats.count { it.human } > 1

    fun save() {
        val game = g ?: return
        if (game.phase == Phase.OVER) { saveFile.delete(); hasSave = false; return }
        runCatching {
            val tmp = File(saveFile.path + ".tmp")
            DataOutputStream(tmp.outputStream().buffered()).use { o ->
                o.writeInt(-seats.size); seats.forEach { o.writeUTF(it.kind.name); o.writeUTF(it.name); o.writeInt(it.color) }; game.save(o)
                o.writeInt(history.size); history.forEach { h -> h.forEach { o.writeInt(it) } }
            }
            tmp.renameTo(saveFile); hasSave = true
        }
    }
    fun resume() {
        runCatching {
            DataInputStream(saveFile.inputStream().buffered()).use { i ->
                val k = i.readInt() // negativo: guarda también el color de cada jugador
                val s = List(kotlin.math.abs(k)) { q -> val kind = Kind.valueOf(i.readUTF()); val name = i.readUTF(); Seat(name, kind, if (k < 0) i.readInt() else q) }
                val game = Game.load(i); val h = List(i.readInt()) { IntArray(s.size) { i.readInt() } }
                begin(game, s); history.clear(); history.addAll(h); counted = false; say(-1, "Partida retomada en la ronda ${game.round}.")
            }
        }.onFailure { saveFile.delete(); hasSave = false }
    }

    /** Cámaras simuladas; solo lo usan las pruebas. */
    internal var testCuts: List<android.graphics.Rect>? = null
    fun leave() { save(); job?.cancel(); job = null; screen = Screen.MENU }
    fun abandon() { job?.cancel(); job = null; g = null; saveFile.delete(); hasSave = false; screen = Screen.MENU }
    fun pause(p: Boolean) { paused = p; if (!p) kick() }

    private fun say(c: Int, t: String) { log.add(LogLine(c, YOU.entries.fold(t) { x, (a, b) -> x.replace(a, b) })); if (log.size > 120) log.removeRange(0, 40) }
    /** Suelta los países elegidos sin olvidar lo reagrupado, que todavía se puede deshacer. */
    /** Por qué no sirve el país recién tocado. */
    var note by mutableStateOf<String?>(null); private set
    fun release() { from = -1; to = -1 }
    fun clearSel() { note = null; from = -1; to = -1; pending.clear(); placed.clear(); batch = 0; moves.clear() }

    /** Tarjeta que la persona acaba de ganar, a la vista hasta que la guarda. Los bots esperan. */
    var newCard by mutableStateOf<NewCard?>(null); private set
    fun keepCard() { if (newCard != null) { newCard = null; kick() } }

    // --- bots ------------------------------------------------------------------
    private fun kick() {
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            while (true) {
                val game = g ?: break
                if (game.phase == Phase.OVER || paused || handover || newCard != null || seats[game.current].human) break
                val bot = bots[game.current]!!
                thinking = true
                val a = withContext(Dispatchers.Default) { bot.act(game) }
                thinking = false
                if (paused) { perform(a); break }
                val involved = perform(a)
                val ms = when (a) { is Action.Place -> 300; is Action.Attack -> if (shownRoll != null) 1300 else if (involved) 750 else 260; is Action.Exchange -> 700; is Action.Fortify -> 260; is Action.EndTurn -> 220; else -> 60 }
                delay((ms * speed.f).toLong().coerceAtLeast(if (speed == Speed.INSTANT) 1 else 25))
            }
            thinking = false
        }
    }

    /** Aplica una jugada y cuenta lo que pasó. Devuelve true si le toca a un humano (atacante o defensor). */
    private fun perform(a: Action): Boolean {
        val game = g ?: return false; val p = game.current; val who = seats[p].name; val M = WorldMap; val r0 = game.round
        val def = if (a is Action.Attack) game.owner[a.to] else -1
        val value = if (a is Action.Exchange) game.exchangeValue(p) else 0; val noCard = a is Action.EndTurn && game.earnsCard(p, game.conquests) && game.handFull(p)
        game.apply(a)
        when (a) {
            is Action.Exchange -> { say(p, "$who canjea tarjetas: +$value ejércitos") }
            is Action.Place -> { fx = Fx(-1, a.t, p, tick); say(p, "$who incorpora ${a.n} en ${M.names[a.t]}") }
            is Action.Attack -> {
                val r = game.lastRoll!!; roll = r; fx = Fx(a.from, a.to, p, tick, r.lossA, r.lossD)
                if (r.conquered) {
                    say(p, "$who conquista ${M.names[a.to]} (de ${seats[def].name})")
                    if (r.eliminated) say(def, "¡${seats[def].name} quedó fuera de la partida!")
                }
            }
            is Action.Fortify -> { fx = Fx(a.from, a.to, p, tick); say(p, "$who mueve ${a.n}: ${M.names[a.from]} → ${M.names[a.to]}") }
            Action.EndTurn -> {
                game.lastBonus.forEach { say(p, "${M.names[it]} recibe 3 ejércitos por tarjeta") }
                if (noCard && seats[p].human) say(p, "Ya tenés 5 tarjetas: no recibís otra hasta canjear")
                if (seats[p].human && game.lastCard >= 0 && game.phase != Phase.OVER) newCard = NewCard(game.lastCard, game.lastCard in game.lastBonus, game.lastBonus.filter { it != game.lastCard })
            }
            else -> {}
        }
        if (game.round != r0) { history += game.count.copyOf(); say(-1, "— Ronda ${game.round} —"); save() }
        if (game.phase == Phase.OVER) finish()
        else if (game.current != p || a is Action.EndTurn) {
            clearSel(); hint = null
            if (seats[game.current].human) { save(); if (multi) handover = true else play(Sfx.TURN) }
        }
        tick++
        return seats[p].human || (def >= 0 && seats[def].human)
    }

    private fun finish() {
        val game = g!!; history += game.count.copyOf(); save(); val w = game.winner
        say(w, "${seats[w].name} gana la partida")
        if (seats[w].human) play(Sfx.WIN)
        if (!counted && seats.count { it.human } == 1) {
            counted = true; val top = seats.filter { !it.human }.maxOf { it.kind }; val k = "${if (game.cfg.objectives) "obj" else "dom"}_${top}"
            prefs.edit().putInt("p_$k", prefs.getInt("p_$k", 0) + 1).putInt("w_$k", prefs.getInt("w_$k", 0) + if (seats[w].human) 1 else 0).apply()
        }
    }
    fun record(obj: Boolean, k: Kind): Pair<Int, Int> { val s = "${if (obj) "obj" else "dom"}_$k"; return prefs.getInt("w_$s", 0) to prefs.getInt("p_$s", 0) }

    /** Motivo de la victoria, para la pantalla final. */
    fun winReason(): String { val game = g!!; val w = game.winner; val me = seats[w].name == "Vos"; fun v(el: String, vos: String) = if (me) vos else el
        return when { game.aliveCount == 1 -> v("Eliminó a todos sus", "Eliminaste a todos tus") + " rivales"; game.count[w] >= game.cfg.target -> if (game.cfg.objectives) v("Cumplió", "Cumpliste") + " el objetivo común: ${game.cfg.target} países" else v("Conquistó", "Conquistaste") + " el mundo entero"; else -> v("Cumplió su", "Cumpliste tu") + " objetivo secreto" } }
    fun objectiveText(p: Int) = g?.let { if (it.cfg.objectives) Objectives.text(it.objective[p]) { q -> COLOR_NAMES[seats[q].color].lowercase() + " (" + seats[q].name + ")" } else "Dominar el mundo: conquistar los 43 países." } ?: ""

    // --- jugadas del humano --------------------------------------------------------
    fun acceptHandover() { handover = false; tick++; kick() }
    private fun human(a: Action) { val game = g ?: return; if (humanTurn && game.legal(a)) { hint = null; note = null; perform(a); kick() } }

    // Incorporar va por tandas: primero lo que corresponde por cantidad de países, en cualquier lado, y después lo de cada continente
    // conquistado, solo ahí adentro. Nada queda firme hasta cerrar la última tanda.
    /** Continente de cada tanda del turno, o -1 para la de países, con su cantidad. */
    val batches: List<Pair<Int, Int>> get() { val game = g ?: return emptyList(); return listOf(-1 to game.freePool).filter { it.second > 0 } + (0 until 6).filter { game.contPool[it] > 0 }.map { it to game.contPool[it] } }
    var batch by mutableIntStateOf(0); private set
    /** Lo puesto en cada tanda y país; [pending] es la suma por país. */
    private val placed = mutableStateMapOf<Pair<Int, Int>, Int>()
    private fun inBatch(t: Int) = placed[batch to t] ?: 0
    /** Continente que toca ahora, o -1 si se puede poner en cualquier país propio. */
    val batchContinent: Int get() = if (g?.phase == Phase.PLACE) batches.getOrNull(batch)?.first ?: -1 else -1
    fun poolLeft(): Int = (batches.getOrNull(batch)?.second ?: 0) - placed.entries.sumOf { if (it.key.first == batch) it.value else 0 }
    fun canPlace(t: Int): Int { val game = g ?: return 0; val c = batchContinent; return if (game.owner[t] != game.current || c >= 0 && WorldMap.continentOf[t] != c) 0 else poolLeft() }
    fun canUnplace(t: Int) = if (t >= 0) inBatch(t) else 0
    private fun add(t: Int, n: Int) { placed[batch to t] = inBatch(t) + n; val s = (pending[t] ?: 0) + n; if (s > 0) pending[t] = s else pending.remove(t) }
    fun place(t: Int, n: Int) { val k = minOf(n, canPlace(t)); if (k > 0) add(t, k); if (g?.owner?.get(t) == current) from = t }
    /** Devuelve a la reserva ejércitos puestos en [t] en esta tanda. */
    fun unplace(t: Int, n: Int) { val k = minOf(n, inBatch(t)); if (k > 0) add(t, -k) }
    val lastBatch get() = batch >= batches.size - 1
    fun nextBatch() { if (poolLeft() == 0 && !lastBatch) { batch++; from = -1 } }
    fun previousBatch() { if (batch > 0) { batch--; from = -1 } }

    /** Países que se pueden elegir con las flechas del panel, en el orden del mapa. */
    private fun sources(): List<Int> { val game = g ?: return emptyList(); val p = game.current
        return game.owner.indices.filter { t -> game.owner[t] == p && when (game.phase) {
            Phase.PLACE -> canPlace(t) > 0 || canUnplace(t) > 0
            Phase.ATTACK -> game.armies[t] > 1 && WorldMap.adj[t].any { game.owner[it] != p }
            Phase.FORTIFY -> (game.movable(t) > 0 || moves.keys.any { it.first == t }) && WorldMap.adj[t].any { game.owner[it] == p }
            else -> false } } }
    private fun targets(): List<Int> { val game = g ?: return emptyList(); if (from < 0) return emptyList(); val p = game.current
        return WorldMap.adj[from].filter { if (game.phase == Phase.ATTACK) game.owner[it] != p else game.owner[it] == p } }
    private fun next(l: List<Int>, x: Int, d: Int) = if (l.isEmpty()) -1 else { val i = l.indexOf(x); if (i < 0) l[if (d > 0) 0 else l.size - 1] else l[(i + d + l.size) % l.size] }
    fun cycleFrom(d: Int) { if (!humanTurn) return; dropFirst(); from = next(sources(), from, d); to = -1; if (g?.phase != Phase.PLACE && from >= 0) cycleTo(1) }
    fun cycleTo(d: Int) { if (!humanTurn) return; dropFirst(); to = next(targets(), to, d); moveFirst() }

    fun confirmPlace() {
        if (poolLeft() != 0 || !lastBatch) return
        val all = pending.toList(); val p = current; clearSel()
        // Primero lo atado a un continente, para no gastar refuerzos libres de más.
        for ((t, n) in all.sortedByDescending { (t, _) -> g!!.contPool[WorldMap.continentOf[t]] }) { val game = g!!; if (game.current == p && game.phase == Phase.PLACE) human(Action.Place(t, n)) }
    }
    fun exchange(cards: List<Int>) { if (pending.isEmpty()) human(Action.Exchange(cards)) }

    private fun useless(t: Int): String { val game = g!!; val n = WorldMap.names[t]; val attack = game.phase == Phase.ATTACK; return when {
        game.armies[t] < 2 -> "$n tiene un solo ejército: no puede ${if (attack) "atacar" else "mandar"}."
        attack -> "$n no limita con ningún enemigo."
        WorldMap.adj[t].none { game.owner[it] == game.current } -> "$n no limita con otro país tuyo."
        else -> "Los ejércitos que llegaron a $n ya no se mueven este turno." } }

    fun tap(t: Int) {
        focus = -1; note = null
        val game = g ?: return; if (!humanTurn) return; val p = game.current; val mine = game.owner[t] == p
        roll = null   // al elegir, los dados anteriores dejan ver el tablero
        when (game.phase) {
            Phase.PLACE -> if (mine && (batchContinent < 0 || WorldMap.continentOf[t] == batchContinent)) { if (from == t) place(t, 1) else from = t }   // el primer toque elige; los siguientes son lo mismo que el +
            Phase.ATTACK -> when {
                mine && t !in sources() -> { from = -1; to = -1; note = useless(t); hint = null }
                mine -> { from = if (from == t) -1 else t; to = -1 }
                from >= 0 && WorldMap.adjacent(from, t) && game.armies[from] > 1 -> to = t
                else -> { // tocar primero al enemigo: elige solo el mejor país propio para atacarlo
                    val a = WorldMap.adj[t].filter { game.owner[it] == p && game.armies[it] > 1 }.maxByOrNull { game.armies[it] }
                    if (a != null) { from = a; to = t }
                }
            }
            Phase.FORTIFY -> when {
                !mine || t == from -> { from = -1; to = -1 }
                from >= 0 && t == to -> shift(1)   // tocar otra vez al que recibe es lo mismo que el +
                from >= 0 && WorldMap.adjacent(from, t) && (game.movable(from) > 0 || moved(from, t) > 0) -> { to = t; moveFirst(); first = null }
                t !in sources() -> { from = -1; to = -1; note = useless(t); hint = null }
                else -> { from = t; to = -1 }
            }
            else -> {}
        }
    }

    fun attackOnce() { if (from >= 0 && to >= 0) { human(Action.Attack(from, to)); afterAttack() } }
    /** Tras conquistar se vuelve al mapa entero, para elegir con libertad desde dónde seguir. */
    private fun afterAttack() { val game = g ?: return; if (game.phase != Phase.ATTACK || to >= 0 && game.owner[to] == game.current || from >= 0 && game.armies[from] < 2) { from = -1; to = -1 } }
    fun occupy(n: Int) { human(Action.Occupy(n)); from = -1; to = -1 }
    fun endAttack() { human(Action.EndAttack); from = -1; to = -1 }
    fun reopenAttack() { if (humanTurn && g!!.canReopenAttack) { g!!.reopenAttack(); from = -1; to = -1; hint = null; tick++ } }

    // Reagrupar: cada + y cada − mueve ejércitos en el acto, y todo se puede desandar hasta terminar el turno.
    fun moved(a: Int, b: Int) = moves[a to b] ?: 0
    /** Cuántos ejércitos más pueden ir de [from] a [to]: primero vuelven los que habían venido de ahí. */
    fun canShift(): Int { val game = g ?: return 0; return if (from < 0 || to < 0 || game.phase != Phase.FORTIFY) 0 else minOf(moved(to, from), game.frozen[from], game.armies[from] - 1) + game.movable(from) }
    /** Al elegir el par ya pasa uno. Si se eligió con las flechas y se sigue de largo sin tocar nada, ese uno vuelve. */
    private var first: Pair<Int, Int>? = null
    private fun moveFirst() { if (g?.phase == Phase.FORTIFY && from >= 0 && to >= 0 && moved(from, to) == 0 && moved(to, from) == 0 && canShift() > 0) { shift(1); first = from to to } }
    private fun dropFirst() { first?.let { (a, b) -> if (g?.phase == Phase.FORTIFY && moved(a, b) == 1) unmove(a, b, 1) }; first = null }
    fun shift(n: Int) {
        first = null; if (!humanTurn || from < 0 || to < 0) return
        val back = unmove(to, from, n); val k = minOf(n - back, g!!.movable(from))
        if (k > 0 && g!!.legal(Action.Fortify(from, to, k))) { human(Action.Fortify(from, to, k)); moves[from to to] = moved(from, to) + k }
    }
    fun unshift(n: Int) { first = null; if (humanTurn && from >= 0 && to >= 0) unmove(from, to, n) }
    private fun unmove(a: Int, b: Int, n: Int): Int {
        val k = g!!.undoFortify(a, b, minOf(n, moved(a, b))); val rest = moved(a, b) - k
        if (rest > 0) moves[a to b] = rest else moves.remove(a to b); if (k > 0) tick++; return k
    }
    /** Deshace todos los reagrupes del turno. Puede hacer falta más de una vuelta si un país recibió y también mandó. */
    fun undoMoves() { if (!humanTurn) return; repeat(WorldMap.size) { for ((m, n) in moves.toList()) unmove(m.first, m.second, n) }; from = -1; to = -1 }
    fun endTurn() { first = null; if (g?.phase == Phase.ATTACK) human(Action.EndAttack); moves.clear(); human(Action.EndTurn) }

    private var asking: Job? = null
    fun hideHint() { asking?.cancel(); hint = null; note = null }
    /** El botón del consejo: lo pide y, si ya está a la vista o en camino, lo saca. */
    fun toggleHint() { if (hint != null) hideHint() else askHint() }
    /** Consejo del bot más fuerte para el humano: usa solo lo que el jugador puede ver. */
    private fun askHint() {
        val game = g ?: return; if (!humanTurn) return
        hint = "…"; note = null; asking?.cancel()
        asking = viewModelScope.launch {
            val copy = game.copy(Random(1)); val M = WorldMap
            val text = withContext(Dispatchers.Default) {
                val bot = nets.make(Kind.MARSHAL, copy.cfg)!!
                when (val a = bot.act(copy)) {
                    is Action.Exchange -> "Te conviene canjear tarjetas ahora."
                    is Action.Place -> { val l = ArrayList<String>(); var x: Action = a; var k = 0
                        while (x is Action.Place && k++ < 6 && copy.current == game.current) { l += "${x.n} en ${M.names[x.t]}"; copy.apply(x); if (copy.phase != Phase.PLACE) break; x = bot.act(copy) }
                        "Yo pondría " + l.joinToString(", ") + "." }
                    is Action.Attack -> "Atacaría ${M.names[a.to]} desde ${M.names[a.from]} (${(Battle.pWin(copy.armies[a.from], copy.armies[a.to]) * 100).toInt()} % de conquistar)."
                    is Action.Occupy -> "Pasaría ${a.n}."
                    Action.EndAttack -> "No atacaría más en este turno."
                    is Action.Fortify -> "Movería ${a.n} de ${M.names[a.from]} a ${M.names[a.to]}."
                    Action.EndTurn -> "Terminaría el turno."
                }
            }
            if (hint == "…") hint = text   // si mientras tanto se jugó o se sacó, ya no sirve
        }
    }

    override fun onCleared() { save(); sound.release() }
}

/** Carga lo aprendido que viene dentro de la app y arma los bots de cada nivel. */
class Bots(private val ctx: Context) {
    private val net by lazy { ctx.assets.open("net.bin").use { Net.load(it) } }
    private val tactics by lazy { ctx.assets.open("tactic.bin").use { Tactics.load(it) } }
    private val threads = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 4)
    private val pool by lazy { java.util.concurrent.Executors.newFixedThreadPool(threads) { r -> Thread(r, "bots").apply { isDaemon = true } } }
    fun make(k: Kind, cfg: Config): Bot? = when (k) {
        Kind.HUMAN -> null
        Kind.RECRUIT -> ClassicBot()
        Kind.OFFICER -> TacticBot(tactics.of(cfg), noise = 1f)
        Kind.GENERAL -> TacticBot(tactics.of(cfg))
        Kind.MARSHAL -> SearchBot(net, tactics, maxSims = 160, pool = pool, threads = threads, doubt = 1.0)
    }
}
