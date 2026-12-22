package com.elevenvoz.motor

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Cambia la velocidad del audio sin cambiar el tono (WSOLA).
 * ElevenLabs solo acelera hasta 1,2x; lo que falte para la velocidad del lector se hace aquí.
 */
object TimeStretch {

    /** speed > 1 acelera (más corto); speed < 1 ralentiza. Audio mono de 16 bits. */
    fun stretch(src: ShortArray, speed: Double, sampleRate: Int): ShortArray {
        if (abs(speed - 1.0) < 0.03 || src.size < 4096) return src

        val frame = ((sampleRate * 0.032).toInt() / 2) * 2
        val hop = frame / 2
        val tol = (sampleRate * 0.012).toInt()
        val outLen = (src.size / speed).toInt()
        val out = FloatArray(outLen + frame * 2)
        val win = FloatArray(frame) { (0.5 - 0.5 * cos(2.0 * PI * it / frame)).toFloat() }

        // Primer fotograma: la primera mitad sin ventana, para no tener un fade-in al principio.
        for (i in 0 until hop) out[i] = src[i].toFloat()
        for (i in hop until frame) out[i] = src[i] * win[i]
        var prev = 0
        var end = frame
        var k = 1
        while (true) {
            val outPos = k * hop
            if (outPos >= outLen) break
            val natural = prev + hop
            if (natural + frame > src.size) break
            val nominal = (outPos * speed).toInt()
            val lo = max(0, nominal - tol)
            val hi = min(src.size - frame, nominal + tol)
            if (lo > hi) break

            // Busca el punto cercano que mejor continúa la onda anterior.
            var best = lo
            var bestScore = -Double.MAX_VALUE
            var s = lo
            while (s <= hi) {
                var ab = 0.0
                var aa = 1e-9
                var j = 0
                while (j < hop) {
                    val a = src[s + j].toDouble()
                    ab += a * src[natural + j]
                    aa += a * a
                    j += 2
                }
                val score = ab / sqrt(aa)
                if (score > bestScore) {
                    bestScore = score
                    best = s
                }
                s++
            }
            for (i in 0 until frame) out[outPos + i] += src[best + i] * win[i]
            prev = best
            end = outPos + frame
            k++
        }

        val n = min(end - hop, out.size)
        return ShortArray(n) { out[it].roundToInt().coerceIn(-32768, 32767).toShort() }
    }
}
