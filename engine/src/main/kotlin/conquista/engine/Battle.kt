package conquista.engine

/**
 * Probabilidades exactas de combate. Ambos bandos tiran hasta 3 dados; el empate es del defensor.
 * El atacante sigue mientras tenga 3 dados, o al menos tantos atacantes como defensores ([keepGoing]).
 */
object Battle {
    const val MAX = 40
    /** loss[a][d][k]: probabilidad de que el atacante pierda k ejércitos (el defensor pierde min(a,d)-k). */
    val loss = Array(4) { a -> Array(4) { d -> if (a == 0 || d == 0) DoubleArray(1) else rollTable(a, d) } }
    private val win = Array(MAX + 1) { DoubleArray(MAX + 1) }
    private val winLeft = Array(MAX + 1) { DoubleArray(MAX + 1) }
    private val loseDef = Array(MAX + 1) { DoubleArray(MAX + 1) }
    private val loseAtt = Array(MAX + 1) { DoubleArray(MAX + 1) }

    fun keepGoing(att: Int, def: Int) = def > 0 && att >= 2 && (att >= 4 || att - 1 >= def)

    init {
        for (a in 0..MAX) for (d in 0..MAX) {
            if (d == 0) { win[a][d] = 1.0; winLeft[a][d] = a.toDouble(); continue }
            if (!keepGoing(a, d)) { loseDef[a][d] = d.toDouble(); loseAtt[a][d] = a.toDouble(); continue }
            val da = minOf(3, a - 1); val dd = minOf(3, d); val m = minOf(da, dd)
            for (k in 0..m) {
                val p = loss[da][dd][k]; val na = a - k; val nd = d - (m - k)
                win[a][d] += p * win[na][nd]; winLeft[a][d] += p * winLeft[na][nd]
                loseDef[a][d] += p * loseDef[na][nd]; loseAtt[a][d] += p * loseAtt[na][nd]
            }
        }
    }

    private fun rollTable(a: Int, d: Int): DoubleArray {
        val m = minOf(a, d); val r = DoubleArray(m + 1); val dice = IntArray(a + d)
        var total = 1; repeat(a + d) { total *= 6 }
        for (c in 0 until total) {
            var x = c; for (i in dice.indices) { dice[i] = x % 6; x /= 6 }
            val s = dice.copyOfRange(0, a).also { it.sortDescending() }; val t = dice.copyOfRange(a, a + d).also { it.sortDescending() }
            var l = 0; for (i in 0 until m) if (s[i] <= t[i]) l++
            r[l] += 1.0 / total
        }
        return r
    }

    private inline fun <T> scaled(a: Int, d: Int, f: (Int, Int, Double) -> T): T {
        val m = maxOf(a, d)
        if (m <= MAX) return f(a, d, 1.0)
        val s = m.toDouble() / MAX
        return f(maxOf(1, (a / s).toInt()), maxOf(1, Math.ceil(d / s).toInt()), s)
    }
    /** Una sola tirada entre esos ejércitos: cuántos dados tira cada uno y la probabilidad de perder menos que el otro, lo mismo o más. */
    class Roll(val attDice: Int, val defDice: Int, val win: Double, val tie: Double, val lose: Double)
    fun roll(att: Int, def: Int): Roll {
        val a = minOf(3, att - 1); val d = minOf(3, def); val m = minOf(a, d); var w = 0.0; var t = 0.0; var l = 0.0
        for (k in 0..m) { val p = loss[a][d][k]; if (2 * k < m) w += p else if (2 * k == m) t += p else l += p }
        return Roll(a, d, w, t, l)
    }
    /** Probabilidad de conquistar con [att] ejércitos en el país atacante (incluye el que se queda). */
    fun pWin(att: Int, def: Int) = scaled(att, def) { a, d, _ -> win[a][d] }
    /** Ejércitos esperados en el atacante si conquista. */
    fun leftIfWin(att: Int, def: Int) = scaled(att, def) { a, d, s -> if (win[a][d] > 1e-9) maxOf(2.0, winLeft[a][d] / win[a][d] * s) else 2.0 }
    fun defIfLose(att: Int, def: Int) = scaled(att, def) { a, d, s -> val q = 1 - win[a][d]; if (q > 1e-9) maxOf(1.0, loseDef[a][d] / q * s) else 1.0 }
    fun attIfLose(att: Int, def: Int) = scaled(att, def) { a, d, s -> val q = 1 - win[a][d]; if (q > 1e-9) maxOf(1.0, loseAtt[a][d] / q * s) else 1.0 }
}
