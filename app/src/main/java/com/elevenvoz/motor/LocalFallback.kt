package com.elevenvoz.motor

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Voz local de respaldo (Google TTS, RHVoice, eSpeak...). Se usa cuando ElevenLabs falla,
 * no hay internet o no quedan créditos: un lector de pantalla nunca debe quedarse mudo.
 */
class LocalFallback(contexto: Context, private val prefs: Prefs) {

    companion object {
        private const val TAG = "MotorVozEleven"

        /** Motores de voz instalados: pares (paquete, nombre). */
        @Suppress("DEPRECATION")
        fun motoresInstalados(ctx: Context): List<Pair<String, String>> {
            val pm = ctx.packageManager
            val lista = pm.queryIntentServices(Intent("android.intent.action.TTS_SERVICE"), 0)
            val salida = ArrayList<Pair<String, String>>()
            for (r in lista) {
                val si = r.serviceInfo ?: continue
                if (salida.none { it.first == si.packageName }) {
                    salida.add(Pair(si.packageName, r.loadLabel(pm).toString()))
                }
            }
            return salida
        }
    }

    private val ctx: Context = contexto.applicationContext

    @Volatile
    private var tts: TextToSpeech? = null

    @Volatile
    private var funciona = false

    @Volatile
    private var listo = CountDownLatch(1)

    @Volatile
    private var prefUsada: String? = null

    private fun elegirMotor(pref: String): String? {
        val propio = ctx.packageName
        val instalados = motoresInstalados(ctx).map { it.first }.filter { it != propio }
        if (pref.isNotEmpty() && pref in instalados) return pref
        if ("com.google.android.tts" in instalados) return "com.google.android.tts"
        return instalados.firstOrNull()
    }

    @Synchronized
    private fun asegurar(): TextToSpeech? {
        val pref = prefs.fallbackPkg
        if (tts != null && prefUsada == pref) return tts
        try {
            tts?.shutdown()
        } catch (e: Exception) {
            // ya estaba cerrado
        }
        tts = null
        funciona = false
        prefUsada = pref
        val cierre = CountDownLatch(1)
        listo = cierre
        val paquete = elegirMotor(pref)
        if (paquete == null) {
            cierre.countDown()
            return null
        }
        try {
            tts = TextToSpeech(ctx, TextToSpeech.OnInitListener { estado ->
                funciona = estado == TextToSpeech.SUCCESS
                cierre.countDown()
            }, paquete)
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo iniciar la voz de respaldo: ${e.message}")
            cierre.countDown()
        }
        return tts
    }

    fun iniciar() {
        asegurar()
    }

    fun cancelar() {
        try {
            tts?.stop()
        } catch (e: Exception) {
            // nada que cancelar
        }
    }

    fun destruir() {
        try {
            tts?.shutdown()
        } catch (e: Exception) {
            // ya estaba cerrado
        }
        tts = null
    }

    /** Devuelve true si se encargó de la frase (también si la cortaron); false si no pudo hablar. */
    fun hablar(
        texto: String,
        idioma3: String?,
        pais3: String?,
        ritmo: Int,
        tono: Int,
        cb: SynthesisCallback,
        detenido: () -> Boolean
    ): Boolean {
        val t = asegurar() ?: return false
        try {
            if (!listo.await(4, TimeUnit.SECONDS) || !funciona) return false
        } catch (e: InterruptedException) {
            return false
        }
        if (detenido()) return true

        val archivo = File.createTempFile("respaldo", ".wav", ctx.cacheDir)
        try {
            t.setLanguage(Util.toLocale(idioma3, pais3))
            t.setSpeechRate(ritmo.coerceAtLeast(10) / 100f)
            t.setPitch(tono.coerceAtLeast(10) / 100f)

            val id = "r" + System.nanoTime()
            val fin = CountDownLatch(1)
            val bien = AtomicBoolean(false)
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}

                override fun onDone(utteranceId: String?) {
                    if (utteranceId == id) {
                        bien.set(true)
                        fin.countDown()
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == id) fin.countDown()
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId == id) fin.countDown()
                }

                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    if (utteranceId == id) fin.countDown()
                }
            })

            if (t.synthesizeToFile(texto, null, archivo, id) != TextToSpeech.SUCCESS) return false
            fin.await(20, TimeUnit.SECONDS)
            if (detenido()) return true
            if (!bien.get()) {
                t.stop()
                return false
            }
            return entregar(archivo.readBytes(), cb)
        } catch (e: Exception) {
            Log.w(TAG, "Falló la voz de respaldo: ${e.message}")
            return false
        } finally {
            archivo.delete()
        }
    }

    private fun entregar(wav: ByteArray, cb: SynthesisCallback): Boolean {
        val info = Util.leerWav(wav) ?: return false
        if (cb.start(info.hz, AudioFormat.ENCODING_PCM_16BIT, info.canales) != TextToSpeech.SUCCESS) return true
        val max = cb.maxBufferSize and 1.inv()
        var pos = info.inicio
        val fin = info.inicio + info.largo
        while (pos < fin) {
            val n = minOf(max, fin - pos)
            if (cb.audioAvailable(wav, pos, n) != TextToSpeech.SUCCESS) return true
            pos += n
        }
        cb.done()
        return true
    }
}
