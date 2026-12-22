package com.elevenvoz.motor

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech

/** Android la usa para comprobar que el motor tiene voces disponibles. */
class CheckVoiceData : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val disponibles = arrayListOf(
            "spa-ESP", "spa-MEX", "spa-USA", "eng-USA", "eng-GBR",
            "fra-FRA", "deu-DEU", "ita-ITA", "por-BRA", "por-PRT"
        )
        val resultado = Intent()
        resultado.putStringArrayListExtra(TextToSpeech.Engine.EXTRA_AVAILABLE_VOICES, disponibles)
        resultado.putStringArrayListExtra(TextToSpeech.Engine.EXTRA_UNAVAILABLE_VOICES, ArrayList<String>())
        setResult(TextToSpeech.Engine.CHECK_VOICE_DATA_PASS, resultado)
        finish()
    }
}

/** Android la usa para el botón "Escuchar un ejemplo" de los ajustes de texto a voz. */
class GetSampleText : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val idioma = (intent?.getStringExtra("language") ?: "").lowercase()
        val texto = when (idioma) {
            "spa", "es" -> "Esta es una muestra de la voz de ElevenLabs."
            "fra", "fr" -> "Voici un exemple de la voix d'ElevenLabs."
            "deu", "de" -> "Dies ist ein Beispiel für die Stimme von ElevenLabs."
            "ita", "it" -> "Questo è un esempio della voce di ElevenLabs."
            "por", "pt" -> "Esta é uma amostra da voz do ElevenLabs."
            else -> "This is a sample of the ElevenLabs voice."
        }
        val resultado = Intent()
        resultado.putExtra(TextToSpeech.Engine.EXTRA_SAMPLE_TEXT, texto)
        setResult(TextToSpeech.LANG_AVAILABLE, resultado)
        finish()
    }
}
