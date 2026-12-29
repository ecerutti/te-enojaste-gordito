package conquista.engine

/** Tablero fijo: 43 países, 6 continentes. El índice en [ids] identifica a cada país en todo el motor. */
object WorldMap {
    val continents = arrayOf("América del Norte", "América del Sur", "Europa", "África", "Asia", "Oceanía")
    val bonus = intArrayOf(5, 4, 5, 4, 6, 2)

    private val def = arrayOf(
        "ALASKA:Alaska YUKON:Yukón CANADA:Canadá LABRADOR:Labrador GROENLANDIA:Groenlandia NEWYORK:Nueva_York OREGON:Oregón CALIFORNIA:California MEXICO:México",
        "COLOMBIA:Colombia PERU:Perú BRASIL:Brasil ARGENTINA:Argentina CHILE:Chile URUGUAY:Uruguay",
        "ISLANDIA:Islandia GRANBRETANA:Gran_Bretaña SUECIA:Suecia ESPANA:España FRANCIA:Francia ALEMANIA:Alemania ITALIA:Italia RUSIA:Rusia",
        "SAHARA:Sahara EGIPTO:Egipto ETIOPIA:Etiopía ZAIRE:Zaire SUDAFRICA:Sudáfrica MADAGASCAR:Madagascar",
        "ARAL:Aral SIBERIA:Siberia KAMCHATKA:Kamchatka MONGOLIA:Mongolia GOBI:Gobi TURQUIA:Turquía ISRAEL:Israel CHINA:China INDIA:India JAPON:Japón",
        "SUMATRA:Sumatra BORNEO:Borneo JAVA:Java AUSTRALIA:Australia",
    )
    private val edges = """
        ALASKA-YUKON ALASKA-OREGON YUKON-CANADA YUKON-OREGON CANADA-OREGON CANADA-NEWYORK CANADA-LABRADOR OREGON-NEWYORK OREGON-CALIFORNIA
        NEWYORK-CALIFORNIA CALIFORNIA-MEXICO LABRADOR-NEWYORK COLOMBIA-PERU COLOMBIA-BRASIL PERU-BRASIL PERU-CHILE PERU-ARGENTINA BRASIL-ARGENTINA
        BRASIL-URUGUAY ARGENTINA-URUGUAY ARGENTINA-CHILE ESPANA-FRANCIA FRANCIA-ALEMANIA FRANCIA-ITALIA ALEMANIA-ITALIA ALEMANIA-RUSIA SUECIA-RUSIA RUSIA-ARAL
        RUSIA-MONGOLIA RUSIA-GOBI RUSIA-TURQUIA ALEMANIA-TURQUIA ARAL-SIBERIA ARAL-MONGOLIA SIBERIA-MONGOLIA SIBERIA-KAMCHATKA SIBERIA-CHINA KAMCHATKA-CHINA
        MONGOLIA-CHINA MONGOLIA-GOBI GOBI-CHINA GOBI-INDIA GOBI-TURQUIA TURQUIA-ISRAEL CHINA-INDIA SAHARA-EGIPTO SAHARA-ETIOPIA SAHARA-ZAIRE EGIPTO-ETIOPIA ETIOPIA-ZAIRE
        ETIOPIA-SUDAFRICA ZAIRE-SUDAFRICA
        ALASKA-KAMCHATKA LABRADOR-GROENLANDIA NEWYORK-GROENLANDIA GROENLANDIA-ISLANDIA MEXICO-COLOMBIA BRASIL-SAHARA CHILE-AUSTRALIA ISLANDIA-SUECIA
        ISLANDIA-GRANBRETANA GRANBRETANA-ESPANA GRANBRETANA-ALEMANIA ESPANA-SAHARA ALEMANIA-EGIPTO TURQUIA-EGIPTO ISRAEL-EGIPTO KAMCHATKA-JAPON CHINA-JAPON
        INDIA-SUMATRA INDIA-BORNEO SUMATRA-AUSTRALIA BORNEO-AUSTRALIA JAVA-AUSTRALIA EGIPTO-MADAGASCAR ZAIRE-MADAGASCAR"""

    val ids: Array<String>
    val names: Array<String>
    val continentOf: IntArray
    val members: Array<IntArray>
    val adj: Array<IntArray>
    val size: Int

    init {
        val i = ArrayList<String>(); val n = ArrayList<String>(); val c = ArrayList<Int>()
        def.forEachIndexed { k, row ->
            row.split(' ').forEach { val (a, b) = it.split(':'); i += a; n += b.replace('_', ' '); c += k }
        }
        ids = i.toTypedArray(); names = n.toTypedArray(); continentOf = c.toIntArray(); size = i.size
        members = Array(continents.size) { k -> (0 until size).filter { continentOf[it] == k }.toIntArray() }
        val s = Array(size) { sortedSetOf<Int>() }
        edges.trim().split(Regex("\\s+")).forEach {
            val (a, b) = it.split('-').map { x -> i.indexOf(x).also { p -> require(p >= 0) { x } } }
            s[a] += b; s[b] += a
        }
        adj = Array(size) { s[it].toIntArray() }
    }

    fun index(id: String) = ids.indexOf(id)
    fun adjacent(a: Int, b: Int) = adj[a].contains(b)
}
