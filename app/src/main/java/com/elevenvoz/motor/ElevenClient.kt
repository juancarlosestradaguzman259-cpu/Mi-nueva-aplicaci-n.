package com.elevenvoz.motor

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

/** Cliente mínimo de la API de ElevenLabs (sin librerías externas). */
class ElevenClient {

    class ApiException(val code: Int, mensaje: String) : Exception(mensaje)

    companion object {
        private const val BASE = "https://api.elevenlabs.io"
    }

    @Volatile
    private var actual: HttpURLConnection? = null

    /** Corta la petición en curso (cuando el lector interrumpe la voz). */
    fun cancel() {
        try {
            actual?.disconnect()
        } catch (e: Exception) {
            // ya estaba cerrada
        }
    }

    private fun abrir(ruta: String, clave: String, post: Boolean): HttpURLConnection {
        val c = URL(BASE + ruta).openConnection() as HttpURLConnection
        c.connectTimeout = 6000
        c.readTimeout = 12000
        c.setRequestProperty("xi-api-key", clave)
        c.setRequestProperty("User-Agent", "MotorVozElevenLabs/1.0")
        if (post) {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
        }
        return c
    }

    private fun fallar(c: HttpURLConnection): Nothing {
        val codigo = c.responseCode
        val cuerpo = try {
            c.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
        } catch (e: Exception) {
            ""
        }
        throw ApiException(codigo, describir(cuerpo, codigo))
    }

    private fun describir(cuerpo: String, codigo: Int): String {
        try {
            val d = JSONObject(cuerpo).opt("detail")
            if (d is JSONObject) {
                val m = d.optString("message")
                if (m.isNotEmpty()) return m
                val s = d.optString("status")
                if (s.isNotEmpty()) return s
            } else if (d is String) {
                if (d.isNotEmpty()) return d
            } else if (d is JSONArray) {
                val m = d.optJSONObject(0)?.optString("msg") ?: ""
                if (m.isNotEmpty()) return m
            }
        } catch (e: Exception) {
            // el cuerpo no era JSON
        }
        return when (codigo) {
            401 -> "Clave rechazada, sin permiso o sin créditos"
            429 -> "Demasiadas peticiones a la vez"
            else -> "Error $codigo"
        }
    }

    /**
     * Pide audio PCM de 16 bits, mono, 24 kHz. Llama a [alRecibir] con cada trozo (longitud par).
     * Si [alRecibir] devuelve false se corta y esta función devuelve false.
     */
    fun stream(
        clave: String,
        voz: String,
        modelo: String,
        texto: String,
        velocidad: Double,
        previo: String?,
        siguiente: String?,
        alRecibir: (ByteArray, Int) -> Boolean
    ): Boolean {
        val cuerpo = JSONObject()
        cuerpo.put("text", texto)
        cuerpo.put("model_id", modelo)
        if (abs(velocidad - 1.0) > 0.01) {
            cuerpo.put("voice_settings", JSONObject().put("speed", velocidad))
        }
        if (!previo.isNullOrEmpty()) cuerpo.put("previous_text", previo)
        if (!siguiente.isNullOrEmpty()) cuerpo.put("next_text", siguiente)

        val ruta = "/v1/text-to-speech/" + URLEncoder.encode(voz, "UTF-8") + "/stream?output_format=pcm_24000"
        val conn = abrir(ruta, clave, true)
        actual = conn
        try {
            conn.outputStream.use { it.write(cuerpo.toString().toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) fallar(conn)
            val entrada = conn.inputStream
            val buf = ByteArray(16384)
            var llenos = 0
            while (true) {
                val n = entrada.read(buf, llenos, buf.size - llenos)
                if (n < 0) break
                llenos += n
                val utiles = llenos and 1.inv()
                if (utiles > 0) {
                    if (!alRecibir(buf, utiles)) return false
                    if (llenos > utiles) buf[0] = buf[utiles]
                    llenos -= utiles
                }
            }
            return true
        } finally {
            if (actual === conn) actual = null
            conn.disconnect()
        }
    }

    /** Lista las voces de la cuenta: pares (id, nombre). */
    fun voices(clave: String): List<Pair<String, String>> {
        var ultimo: Exception? = null
        for (ruta in listOf("/v2/voices?page_size=100", "/v1/voices")) {
            try {
                val c = abrir(ruta, clave, false)
                try {
                    if (c.responseCode !in 200..299) fallar(c)
                    val txt = c.inputStream.bufferedReader().use { it.readText() }
                    val arr = JSONObject(txt).optJSONArray("voices") ?: JSONArray()
                    val salida = ArrayList<Pair<String, String>>()
                    for (i in 0 until arr.length()) {
                        val v = arr.getJSONObject(i)
                        val id = v.optString("voice_id")
                        if (id.isEmpty()) continue
                        val categoria = v.optString("category")
                        val nombre = v.optString("name", id)
                        salida.add(Pair(id, if (categoria.isNotEmpty()) "$nombre ($categoria)" else nombre))
                    }
                    return salida
                } finally {
                    c.disconnect()
                }
            } catch (e: Exception) {
                ultimo = e
            }
        }
        throw ultimo ?: IOException("Sin respuesta")
    }

    /** Texto con el plan y los créditos usados. */
    fun subscription(clave: String): String {
        val c = abrir("/v1/user/subscription", clave, false)
        try {
            if (c.responseCode !in 200..299) fallar(c)
            val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val usados = o.optLong("character_count", -1)
            val limite = o.optLong("character_limit", -1)
            val plan = o.optString("tier")
            val sb = StringBuilder("La clave funciona.")
            if (plan.isNotEmpty()) sb.append(" Plan: ").append(plan).append(".")
            if (usados >= 0 && limite > 0) {
                sb.append(" Créditos usados: ").append(usados).append(" de ").append(limite)
                sb.append(" (quedan ").append(limite - usados).append(").")
            }
            return sb.toString()
        } finally {
            c.disconnect()
        }
    }
}
