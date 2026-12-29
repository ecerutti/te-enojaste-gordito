package conquista.engine

/**
 * Objetivos secretos. Código: 0..8 ocupación, [DESTROY]+q destruir al jugador q, [COMMON] solo el objetivo común.
 * Las cantidades van en el orden de [WorldMap.continents].
 */
object Objectives {
    const val COMMON = -1
    const val DESTROY = 100
    private const val ALL = 99
    /** Países pedidos por continente: N.Am, S.Am, Europa, África, Asia, Oceanía. */
    val need: Array<IntArray> = arrayOf(
        intArrayOf(5, 0, 4, ALL, 0, 0), intArrayOf(0, ALL, 7, 0, 0, 0), intArrayOf(0, 2, 0, 0, ALL, 0), intArrayOf(0, 2, ALL, 0, 4, 0), intArrayOf(ALL, 0, 0, 0, 4, 2),
        intArrayOf(4, 2, 3, 2, 3, 2), intArrayOf(ALL, 0, 2, 0, 0, ALL), intArrayOf(0, ALL, 0, ALL, 4, 0), intArrayOf(5, 0, 0, ALL, 0, ALL),
    ).map { r -> IntArray(6) { minOf(r[it], WorldMap.members[it].size) } }.toTypedArray()
    val size = need.size
    /** Este objetivo pide además 3 países limítrofes entre sí en cualquier otro lugar. */
    const val TRIO = 1

    fun isDestroy(o: Int) = o >= DESTROY
    fun targetOf(o: Int) = o - DESTROY

    /** Países que le faltan a [p] para cumplir el objetivo de ocupación [o]; [own] = países de p por continente. */
    fun missing(owner: IntArray, p: Int, own: IntArray, o: Int): Int {
        val r = need[o]; var m = 0
        for (c in 0 until 6) if (own[c] < r[c]) m += r[c] - own[c]
        return if (o == TRIO) m + trioMissing(owner, p) else m
    }

    /** Países que faltan para tener una cadena de 3 limítrofes fuera de América del Sur y sin contar los 7 de Europa. */
    fun trioMissing(owner: IntArray, p: Int): Int {
        var eu = 0; for (t in WorldMap.members[2]) if (owner[t] == p) eu++
        val spare = maxOf(0, eu - 7); var best = 0
        for (t in owner.indices) if (owner[t] == p && WorldMap.continentOf[t] != 1) {
            var e = if (WorldMap.continentOf[t] == 2) 1 else 0; if (e > spare) continue
            var k = 1
            for (u in WorldMap.adj[t]) if (owner[u] == p && WorldMap.continentOf[u] != 1) {
                if (WorldMap.continentOf[u] == 2) { if (e + 1 > spare) continue; e++ }
                if (++k == 3) return 0
            }
            if (k > best) best = k
        }
        return 3 - best
    }

    fun text(o: Int, nameOf: (Int) -> String): String = when {
        o == COMMON -> "Cumplir el objetivo común."
        isDestroy(o) -> "Destruir al ejército ${nameOf(targetOf(o))}."
        else -> {
            val parts = ArrayList<String>()
            for (c in 0 until 6) if (need[o][c] == WorldMap.members[c].size) parts += WorldMap.continents[c]
            for (c in 0 until 6) if (need[o][c] in 1 until WorldMap.members[c].size) parts += "${need[o][c]} países de ${WorldMap.continents[c]}"
            if (o == TRIO) parts += "3 países limítrofes entre sí en cualquier otro lugar"
            "Ocupar " + (if (parts.size == 1) parts[0] else parts.dropLast(1).joinToString(", ") + " y " + parts.last()) + "."
        }
    }
}
