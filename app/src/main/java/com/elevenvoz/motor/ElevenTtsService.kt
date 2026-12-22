package com.elevenvoz.motor

import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.util.Log
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * Motor de texto a voz del sistema. Cada frase que pide el lector de pantalla se envía a
 * ElevenLabs y el audio vuelve a Android. Si ElevenLabs falla, habla una voz local.
 */
class ElevenTtsService : TextToSpeechService() {

    companion object {
        private const val TAG = "MotorVozEleven"
        private const val HZ = 24000
    }

    private enum class Resultado { LISTO, DETENIDO, FALLO_TEMPRANO, FALLO_TARDE }

    private lateinit var prefs: Prefs
    private lateinit var respaldo: LocalFallback
    private val cliente = ElevenClient()
    private val generacion = AtomicInteger(0)

    // Frases cortas ya generadas (botones, etiquetas...): ahorra créditos y tiempo.
    private val cache = object : LruCache<String, ByteArray>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ByteArray): Int = value.size
    }

    @Volatile
    private var idiomaActual = "spa"

    @Volatile
    private var paisActual = ""

    @Volatile
    private var varianteActual = ""

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(applicationContext)
        respaldo = LocalFallback(applicationContext, prefs)
        respaldo.iniciar()
    }

    override fun onDestroy() {
        respaldo.destruir()
        super.onDestroy()
    }

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int {
        val l = Util.iso3(lang) ?: return TextToSpeech.LANG_NOT_SUPPORTED
        if (l !in Util.soportados) return TextToSpeech.LANG_NOT_SUPPORTED
        return if (country.isNullOrEmpty()) TextToSpeech.LANG_AVAILABLE else TextToSpeech.LANG_COUNTRY_AVAILABLE
    }

    override fun onGetLanguage(): Array<String> = arrayOf(idiomaActual, paisActual, varianteActual)

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int {
        val r = onIsLanguageAvailable(lang, country, variant)
        if (r >= TextToSpeech.LANG_AVAILABLE) {
            idiomaActual = lang ?: ""
            paisActual = country ?: ""
            varianteActual = variant ?: ""
        }
        return r
    }

    override fun onStop() {
        generacion.incrementAndGet()
        cliente.cancel()
        respaldo.cancelar()
    }

    override fun onSynthesizeText(request: SynthesisRequest, callback: SynthesisCallback) {
        try {
            sintetizar(request, callback)
        } catch (e: Exception) {
            Log.e(TAG, "Error al sintetizar", e)
            try {
                callback.error()
            } catch (e2: Exception) {
                // el sistema ya cerró la petición
            }
        }
    }

    private fun sintetizar(request: SynthesisRequest, callback: SynthesisCallback) {
        val gen = generacion.get()
        val detenido = { generacion.get() != gen }
        val texto = Util.limpiar(request.charSequenceText?.toString() ?: "")

        if (texto.isEmpty()) {
            if (callback.start(HZ, AudioFormat.ENCODING_PCM_16BIT, 1) == TextToSpeech.SUCCESS) callback.done()
            return
        }

        val soloLocal = request.params?.getBoolean(TextToSpeech.Engine.KEY_FEATURE_EMBEDDED_SYNTHESIS, false) == true
        val clave = prefs.apiKey
        val usarEleven = !soloLocal &&
            clave.isNotEmpty() &&
            prefs.voiceId.isNotEmpty() &&
            Util.hablable(texto) &&
            (prefs.minChars <= 0 || texto.length >= prefs.minChars)

        if (usarEleven) {
            when (hablarEleven(texto, clave, request, callback, detenido)) {
                Resultado.LISTO, Resultado.DETENIDO -> return
                Resultado.FALLO_TARDE -> {
                    callback.done()
                    return
                }
                Resultado.FALLO_TEMPRANO -> { }
            }
        }

        if (detenido()) return
        val ok = respaldo.hablar(
            texto, request.language, request.country,
            request.speechRate, request.pitch, callback, detenido
        )
        if (!ok) callback.error()
    }

    private fun hablarEleven(
        texto: String,
        clave: String,
        request: SynthesisRequest,
        cb: SynthesisCallback,
        detenido: () -> Boolean
    ): Resultado {
        val voz = prefs.voiceId
        val modelo = prefs.modelId
        val ritmo = request.speechRate.coerceAtLeast(20) / 100.0
        val velApi = ritmo.coerceIn(0.7, 1.2)      // ElevenLabs solo llega a 1,2x
        val residuo = ritmo / velApi               // lo que falte se acelera aquí
        val estirar = abs(residuo - 1.0) > 0.04
        val trozos = Util.trocear(texto)
        var iniciado = false

        fun enviar(buf: ByteArray, n: Int = buf.size): Boolean {
            if (!iniciado) {
                if (cb.start(HZ, AudioFormat.ENCODING_PCM_16BIT, 1) != TextToSpeech.SUCCESS) return false
                iniciado = true
            }
            val max = cb.maxBufferSize and 1.inv()
            var pos = 0
            while (pos < n) {
                val len = minOf(max, n - pos)
                if (cb.audioAvailable(buf, pos, len) != TextToSpeech.SUCCESS) return false
                pos += len
            }
            return true
        }

        for ((i, trozo) in trozos.withIndex()) {
            if (detenido()) return Resultado.DETENIDO

            val claveCache = "$voz|$modelo|${(velApi * 100).toInt()}|$trozo"
            val guardado = cache.get(claveCache)
            if (guardado != null) {
                val ok = if (estirar) enviar(estirarPcm(guardado, residuo)) else enviar(guardado)
                if (!ok) return Resultado.DETENIDO
                continue
            }

            val previo = if (i > 0) trozos[i - 1].takeLast(200) else null
            val siguiente = trozos.getOrNull(i + 1)?.take(200)
            val acumulado = ByteArrayOutputStream()
            try {
                val completo = cliente.stream(clave, voz, modelo, trozo, velApi, previo, siguiente) { buf, n ->
                    acumulado.write(buf, 0, n)
                    if (detenido()) false else if (estirar) true else enviar(buf, n)
                }
                if (!completo) return Resultado.DETENIDO
            } catch (e: Exception) {
                if (detenido()) return Resultado.DETENIDO
                Log.w(TAG, "ElevenLabs falló: ${e.message}")
                return if (iniciado) Resultado.FALLO_TARDE else Resultado.FALLO_TEMPRANO
            }

            val pcm = acumulado.toByteArray()
            if (pcm.isNotEmpty() && trozo.length <= 160) cache.put(claveCache, pcm)
            if (estirar && pcm.isNotEmpty() && !enviar(estirarPcm(pcm, residuo))) return Resultado.DETENIDO
        }

        if (!iniciado && cb.start(HZ, AudioFormat.ENCODING_PCM_16BIT, 1) != TextToSpeech.SUCCESS) {
            return Resultado.DETENIDO
        }
        cb.done()
        return Resultado.LISTO
    }

    private fun estirarPcm(pcm: ByteArray, factor: Double): ByteArray {
        val n = pcm.size / 2
        val muestras = ShortArray(n) { ((pcm[2 * it + 1].toInt() shl 8) or (pcm[2 * it].toInt() and 0xFF)).toShort() }
        val salida = TimeStretch.stretch(muestras, factor, HZ)
        val bytes = ByteArray(salida.size * 2)
        for (i in salida.indices) {
            bytes[2 * i] = (salida[i].toInt() and 0xFF).toByte()
            bytes[2 * i + 1] = (salida[i].toInt() shr 8).toByte()
        }
        return bytes
    }
}
