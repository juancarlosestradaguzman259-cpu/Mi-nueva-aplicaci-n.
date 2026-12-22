package com.elevenvoz.motor

import java.util.Locale
import java.util.MissingResourceException

class WavInfo(val hz: Int, val canales: Int, val inicio: Int, val largo: Int)

object Util {

    private val IDIOMAS = listOf(
        "en", "ja", "zh", "de", "hi", "fr", "ko", "pt", "it", "es", "id", "nl", "tr", "fil", "pl",
        "sv", "bg", "ro", "ar", "cs", "el", "fi", "hr", "ms", "sk", "da", "ta", "uk", "ru", "hu",
        "no", "nb", "vi"
    )

    /** Idiomas aceptados, en códigos ISO de 3 letras (así los pide Android). */
    val soportados: Set<String> by lazy { IDIOMAS.mapNotNull { iso3(it) }.toSet() }

    fun iso3(idioma: String?): String? {
        if (idioma.isNullOrEmpty()) return null
        return try {
            Locale(idioma).isO3Language.lowercase()
        } catch (e: MissingResourceException) {
            idioma.lowercase()
        }
    }

    /** Convierte los códigos ISO3 que manda Android (spa, ESP) en un Locale normal. */
    fun toLocale(lang3: String?, country3: String?): Locale {
        if (lang3.isNullOrEmpty()) return Locale.getDefault()
        var alterno: Locale? = null
        for (l in Locale.getAvailableLocales()) {
            try {
                if (!l.isO3Language.equals(lang3, ignoreCase = true)) continue
                if (country3.isNullOrEmpty()) {
                    if (l.country.isEmpty()) return l
                } else if (l.variant.isEmpty() && l.isO3Country.equals(country3, ignoreCase = true)) {
                    return l
                }
                if (alterno == null) alterno = l
            } catch (e: MissingResourceException) {
                // idioma sin código ISO3: se ignora
            }
        }
        return alterno ?: Locale(lang3)
    }

    /** Quita caracteres de control y convierte saltos de línea en pausas. */
    fun limpiar(entrada: String): String {
        val sb = StringBuilder(entrada.length)
        for (c in entrada) sb.append(if (c.isISOControl() && c != '\n') ' ' else c)
        var t = sb.toString()
        t = t.replace(Regex("(?<=[.!?:;,…。！？])\\s*\\n\\s*"), " ")
        t = t.replace(Regex("\\s*\\n\\s*"), ". ")
        t = t.replace(Regex("\\s{2,}"), " ")
        return t.trim()
    }

    /** True si el texto tiene alguna letra o número (si no, no hay nada que pronunciar). */
    fun hablable(t: String): Boolean = t.any { it.isLetterOrDigit() }

    /** Parte el texto en trozos: el primero corto para empezar a hablar pronto. */
    fun trocear(texto: String): List<String> {
        val salida = ArrayList<String>()
        var resto = texto.trim()
        var limite = 110
        while (resto.length > limite) {
            var corte = ultimoCorte(resto, limite, ".!?。！？…\n;")
            if (corte < limite / 3) corte = ultimoCorte(resto, limite, ",:，、 ")
            if (corte < limite / 3) corte = limite
            val parte = resto.substring(0, corte).trim()
            if (parte.isNotEmpty()) salida.add(parte)
            resto = resto.substring(corte).trim()
            limite = 300
        }
        if (resto.isNotEmpty()) salida.add(resto)
        return salida
    }

    private fun ultimoCorte(s: String, limite: Int, signos: String): Int {
        var i = limite - 1
        while (i > 0) {
            val c = s[i]
            if (signos.indexOf(c) >= 0) {
                val numero = (c == '.' || c == ',') && i + 1 < s.length &&
                    s[i + 1].isDigit() && s[i - 1].isDigit()
                if (!numero) return i + 1
            }
            i--
        }
        return -1
    }

    /** Lee la cabecera de un WAV PCM de 16 bits (el que escribe Android). */
    fun leerWav(w: ByteArray): WavInfo? {
        if (w.size < 44) return null
        if (String(w, 0, 4, Charsets.US_ASCII) != "RIFF") return null
        val canales = le16(w, 22)
        val hz = le32(w, 24)
        val bits = le16(w, 34)
        var pos = 12
        while (pos + 8 <= w.size) {
            val nombre = String(w, pos, 4, Charsets.US_ASCII)
            val tam = le32(w, pos + 4)
            if (nombre == "data") {
                val ini = pos + 8
                val largo = if (tam <= 0 || ini.toLong() + tam > w.size) w.size - ini else tam
                if (bits != 16 || hz <= 0 || canales !in 1..2) return null
                return WavInfo(hz, canales, ini, largo and 1.inv())
            }
            if (tam < 0) return null
            pos += 8 + tam + (tam and 1)
        }
        return null
    }

    private fun le16(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

    private fun le32(b: ByteArray, o: Int): Int = le16(b, o) or (le16(b, o + 2) shl 16)
}
