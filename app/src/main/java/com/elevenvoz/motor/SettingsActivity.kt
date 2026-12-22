package com.elevenvoz.motor

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.ByteArrayOutputStream

/** Pantalla de ajustes, pensada para usarse con lector de pantalla. */
class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var estado: TextView
    private lateinit var resumen: TextView
    private lateinit var campoClave: EditText
    private lateinit var campoModelo: EditText
    private lateinit var campoMin: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Motor de voz ElevenLabs"
        prefs = Prefs(this)

        val margen = (16 * resources.displayMetrics.density).toInt()
        val raiz = LinearLayout(this)
        raiz.orientation = LinearLayout.VERTICAL
        raiz.setPadding(margen, margen, margen, margen)
        val scroll = ScrollView(this)
        scroll.addView(raiz)
        setContentView(scroll)

        val titulo = TextView(this)
        titulo.text = "Motor de voz ElevenLabs"
        titulo.textSize = 22f
        if (Build.VERSION.SDK_INT >= 28) titulo.isAccessibilityHeading = true
        raiz.addView(titulo)

        estado = TextView(this)
        estado.textSize = 16f
        estado.text = "Pega tu clave y pulsa Guardar ajustes."
        raiz.addView(estado)

        resumen = TextView(this)
        resumen.textSize = 16f
        raiz.addView(resumen)

        campoClave = campo(
            raiz, "Clave API de ElevenLabs. Déjala vacía para conservar la guardada.",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        )
        campoModelo = campo(raiz, "Modelo de voz", InputType.TYPE_CLASS_TEXT)
        campoModelo.setText(prefs.modelId)
        campoMin = campo(
            raiz,
            "Usar la voz local en textos con menos de este número de caracteres. Cero significa siempre ElevenLabs.",
            InputType.TYPE_CLASS_NUMBER
        )
        campoMin.setText(prefs.minChars.toString())

        boton(raiz, "Guardar ajustes") { guardar() }
        boton(raiz, "Elegir voz") { elegirVoz() }
        boton(raiz, "Probar voz") { probarVoz() }
        boton(raiz, "Comprobar clave y créditos") { comprobar() }
        boton(raiz, "Elegir motor de respaldo") { elegirRespaldo() }
        boton(raiz, "Borrar clave guardada") { borrarClave() }
        boton(raiz, "Abrir ajustes de texto a voz de Android") { abrirAjustesTts() }

        refrescar()
    }

    override fun onResume() {
        super.onResume()
        refrescar()
    }

    private fun campo(raiz: LinearLayout, etiqueta: String, tipo: Int): EditText {
        val entrada = EditText(this)
        entrada.id = View.generateViewId()
        entrada.setSingleLine(true)
        entrada.inputType = tipo
        val texto = TextView(this)
        texto.text = etiqueta
        texto.textSize = 16f
        texto.labelFor = entrada.id
        raiz.addView(texto)
        raiz.addView(entrada)
        return entrada
    }

    private fun boton(raiz: LinearLayout, texto: String, accion: () -> Unit) {
        val b = Button(this)
        b.text = texto
        b.setAllCaps(false)
        b.setOnClickListener { accion() }
        raiz.addView(b)
    }

    private fun mensaje(t: String) {
        estado.text = t
        estado.announceForAccessibility(t)
    }

    private fun describir(e: Exception): String = when (e) {
        is ElevenClient.ApiException -> "Error ${e.code}: ${e.message}"
        else -> "No se pudo conectar: ${e.message ?: e.javaClass.simpleName}"
    }

    private fun refrescar() {
        val clave = prefs.apiKey
        val sb = StringBuilder()
        sb.append(
            when {
                prefs.hayClaveGuardada -> "Clave guardada, termina en ${clave.takeLast(4)}. "
                clave.isNotEmpty() -> "Clave incluida en la app. "
                else -> "Falta la clave. "
            }
        )
        sb.append(if (prefs.voiceId.isEmpty()) "Voz sin elegir. " else "Voz: ${prefs.voiceName}. ")
        sb.append("Modelo: ${prefs.modelId}. ")
        sb.append("Voz de respaldo: ${nombreRespaldo()}. ")
        sb.append("Motor predeterminado de Android: ${motorPredeterminado()}.")
        resumen.text = sb.toString()
    }

    private fun motorPredeterminado(): String {
        return try {
            val actual = Settings.Secure.getString(contentResolver, "tts_default_synth")
            if (actual == packageName) "este motor" else "otro motor"
        } catch (e: Exception) {
            "desconocido"
        }
    }

    private fun nombreRespaldo(): String {
        val motores = LocalFallback.motoresInstalados(this).filter { it.first != packageName }
        val elegido = motores.firstOrNull { it.first == prefs.fallbackPkg }
            ?: motores.firstOrNull { it.first == "com.google.android.tts" }
            ?: motores.firstOrNull()
        return elegido?.second ?: "ninguna instalada"
    }

    private fun guardar() {
        val clave = campoClave.text.toString().trim()
        if (clave.isNotEmpty()) prefs.apiKey = clave
        val modelo = campoModelo.text.toString().trim()
        prefs.modelId = if (modelo.isNotEmpty()) modelo else Prefs.MODELO_POR_DEFECTO
        prefs.minChars = (campoMin.text.toString().trim().toIntOrNull() ?: 0).coerceIn(0, 500)
        campoClave.setText("")
        refrescar()
        mensaje("Ajustes guardados.")
        if (prefs.apiKey.isNotEmpty() && prefs.voiceId.isEmpty()) elegirPrimeraVoz()
    }

    /** Si aún no hay voz, toma la primera de la cuenta para que el motor ya pueda hablar. */
    private fun elegirPrimeraVoz() {
        val clave = prefs.apiKey
        mensaje("Ajustes guardados. Buscando una voz…")
        Thread {
            try {
                val lista = ElevenClient().voices(clave)
                runOnUiThread {
                    if (lista.isEmpty()) {
                        mensaje("Tu cuenta no tiene voces disponibles.")
                    } else {
                        prefs.voiceId = lista[0].first
                        prefs.voiceName = lista[0].second
                        refrescar()
                        mensaje("Voz elegida: ${lista[0].second}. Puedes cambiarla con Elegir voz.")
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { mensaje(describir(e)) }
            }
        }.start()
    }

    private fun elegirVoz() {
        val clave = prefs.apiKey
        if (clave.isEmpty()) {
            mensaje("Primero guarda tu clave.")
            return
        }
        mensaje("Cargando tus voces…")
        Thread {
            try {
                val lista = ElevenClient().voices(clave)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (lista.isEmpty()) {
                        mensaje("Tu cuenta no tiene voces disponibles.")
                    } else {
                        val nombres = lista.map { it.second }.toTypedArray()
                        AlertDialog.Builder(this)
                            .setTitle("Elige una voz")
                            .setItems(nombres) { _, i ->
                                prefs.voiceId = lista[i].first
                                prefs.voiceName = lista[i].second
                                refrescar()
                                mensaje("Voz elegida: ${lista[i].second}")
                            }
                            .setNegativeButton("Cancelar", null)
                            .show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { mensaje(describir(e)) }
            }
        }.start()
    }

    private fun probarVoz() {
        val clave = prefs.apiKey
        val voz = prefs.voiceId
        val modelo = prefs.modelId
        if (clave.isEmpty() || voz.isEmpty()) {
            mensaje("Falta la clave o la voz.")
            return
        }
        mensaje("Generando la prueba…")
        Thread {
            try {
                val audio = ByteArrayOutputStream()
                ElevenClient().stream(
                    clave, voz, modelo,
                    "Hola. Esta es la voz de ElevenLabs funcionando en tu teléfono.",
                    1.0, null, null
                ) { b, n ->
                    audio.write(b, 0, n)
                    true
                }
                val pcm = audio.toByteArray()
                if (pcm.isEmpty()) {
                    runOnUiThread { mensaje("ElevenLabs no devolvió audio.") }
                } else {
                    reproducir(pcm)
                    runOnUiThread { mensaje("La prueba funcionó.") }
                }
            } catch (e: Exception) {
                runOnUiThread { mensaje(describir(e)) }
            }
        }.start()
    }

    private fun reproducir(pcm: ByteArray) {
        val atributos = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val formato = AudioFormat.Builder()
            .setSampleRate(24000)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        val pista = AudioTrack.Builder()
            .setAudioAttributes(atributos)
            .setAudioFormat(formato)
            .setBufferSizeInBytes(pcm.size)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        try {
            pista.write(pcm, 0, pcm.size)
            pista.play()
            Thread.sleep(pcm.size / 48L + 400L) // 48 bytes por milisegundo
        } finally {
            pista.release()
        }
    }

    private fun comprobar() {
        val clave = prefs.apiKey
        if (clave.isEmpty()) {
            mensaje("Primero guarda tu clave.")
            return
        }
        mensaje("Comprobando…")
        Thread {
            try {
                val info = ElevenClient().subscription(clave)
                runOnUiThread { mensaje(info) }
            } catch (e: Exception) {
                runOnUiThread { mensaje(describir(e)) }
            }
        }.start()
    }

    private fun elegirRespaldo() {
        val motores = LocalFallback.motoresInstalados(this).filter { it.first != packageName }
        val nombres = (listOf("Automático") + motores.map { it.second }).toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Voz de respaldo")
            .setItems(nombres) { _, i ->
                prefs.fallbackPkg = if (i == 0) "" else motores[i - 1].first
                refrescar()
                mensaje("Voz de respaldo: ${nombres[i]}")
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun borrarClave() {
        prefs.apiKey = ""
        refrescar()
        mensaje("Clave borrada de este teléfono.")
    }

    private fun abrirAjustesTts() {
        try {
            startActivity(Intent("com.android.settings.TTS_SETTINGS"))
        } catch (e: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } catch (e2: Exception) {
                mensaje("Abre Ajustes, Accesibilidad, Salida de texto a voz, y elige este motor.")
            }
        }
    }
}
