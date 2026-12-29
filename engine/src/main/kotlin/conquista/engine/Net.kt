package conquista.engine

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.exp

/** Red compartida por todos los jugadores: entrada -> H1 -> H2 -> puntaje; softmax entre los que siguen vivos = P(ganar). */
class Net(val h1: Int = 64, val h2: Int = 32) {
    val inN = Features.SPARSE + Features.DENSE
    val w1 = FloatArray(inN * h1); val b1 = FloatArray(h1)
    val w2 = FloatArray(h1 * h2); val b2 = FloatArray(h2)
    val w3 = FloatArray(h2); val b3 = FloatArray(1)
    val params get() = listOf(w1, b1, w2, b2, w3, b3)

    fun init(r: java.util.Random) {
        for (i in w1.indices) w1[i] = (r.nextGaussian() * .12).toFloat()
        for (i in w2.indices) w2[i] = (r.nextGaussian() * Math.sqrt(2.0 / h1)).toFloat()
        for (i in w3.indices) w3[i] = (r.nextGaussian() * .05).toFloat()
    }
    fun copy() = Net(h1, h2).also { o -> params.zip(o.params).forEach { (a, b) -> a.copyInto(b) } }

    fun save(o: OutputStream) = DataOutputStream(o.buffered()).run {
        writeInt(MAGIC); writeInt(inN); writeInt(h1); writeInt(h2); params.forEach { a -> a.forEach { writeFloat(it) } }; flush()
    }
    companion object {
        private const val MAGIC = 0x434F4E32
        fun load(s: InputStream): Net = DataInputStream(s.buffered()).run {
            require(readInt() == MAGIC) { "archivo de red inválido" }
            val i = readInt(); val n = Net(readInt(), readInt()); require(i == n.inN) { "la red no corresponde a esta versión" }
            n.params.forEach { a -> for (k in a.indices) a[k] = readFloat() }; n
        }
    }
}

/** Evalúa posiciones. No es seguro entre hilos: usar uno por hilo. */
class Evaluator(val net: Net) {
    private val f = Features()
    private val a1 = FloatArray(net.h1); private val a2 = FloatArray(net.h2)
    private val vv = FloatArray(320); private val oo = IntArray(320)
    var evals = 0L

    private fun add4(a: FloatArray, w: FloatArray, n: Int, v0: Float, o0: Int, v1: Float, o1: Int, v2: Float, o2: Int, v3: Float, o3: Int) {
        for (j in 0 until n) a[j] += v0 * w[o0 + j] + v1 * w[o1 + j] + v2 * w[o2 + j] + v3 * w[o3 + j]
    }

    fun score(b: Board, p: Int): Float {
        f.forPlayer(b, p)
        val h1 = net.h1; val h2 = net.h2; val w1 = net.w1; val w2 = net.w2
        net.b1.copyInto(a1)
        // Junta las entradas activas y procesa de a 4 filas: mucho más rápido que fila por fila.
        var m = 0
        for (k in 0 until f.sparseN) { vv[m] = f.sparseVal[k]; oo[m++] = f.sparseIdx[k] * h1 }
        for (k in 0 until Features.DENSE) if (f.dense[k] != 0f) { vv[m] = f.dense[k]; oo[m++] = (Features.SPARSE + k) * h1 }
        var r = 0
        while (r + 3 < m) { add4(a1, w1, h1, vv[r], oo[r], vv[r + 1], oo[r + 1], vv[r + 2], oo[r + 2], vv[r + 3], oo[r + 3]); r += 4 }
        while (r < m) { add4(a1, w1, h1, vv[r], oo[r], 0f, 0, 0f, 0, 0f, 0); r++ }
        net.b2.copyInto(a2)
        m = 0
        for (i in 0 until h1) if (a1[i] > 0f) { vv[m] = a1[i]; oo[m++] = i * h2 }
        r = 0
        while (r + 3 < m) { add4(a2, w2, h2, vv[r], oo[r], vv[r + 1], oo[r + 1], vv[r + 2], oo[r + 2], vv[r + 3], oo[r + 3]); r += 4 }
        while (r < m) { add4(a2, w2, h2, vv[r], oo[r], 0f, 0, 0f, 0, 0f, 0); r++ }
        var s = net.b3[0]
        for (j in 0 until h2) if (a2[j] > 0f) s += a2[j] * net.w3[j]
        return s
    }

    /** Llena [out] con P(ganar) de cada jugador. */
    fun values(b: Board, out: FloatArray) {
        evals++
        f.prepare(b); var m = Float.NEGATIVE_INFINITY; var alive = 0
        for (p in 0 until b.n) if (b.count[p] > 0) { out[p] = score(b, p); if (out[p] > m) m = out[p]; alive++ }
        var z = 0f
        for (p in 0 until b.n) if (b.count[p] > 0) { out[p] = exp(out[p] - m); z += out[p] } else out[p] = 0f
        for (p in 0 until b.n) out[p] /= z
    }
    private val tmp = FloatArray(6)
    fun value(b: Board, p: Int): Float { if (b.count[p] == 0) return 0f; values(b, tmp); return tmp[p] }
}
