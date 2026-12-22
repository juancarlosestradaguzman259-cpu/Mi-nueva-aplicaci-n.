package com.elevenvoz.motor

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Ajustes del motor. La clave API se guarda cifrada con el Keystore de Android. */
class Prefs(contexto: Context) {

    companion object {
        const val MODELO_POR_DEFECTO = "eleven_flash_v2_5"
        private const val ALIAS = "eleven_clave_v1"
    }

    private val sp: SharedPreferences =
        contexto.applicationContext.getSharedPreferences("eleven_tts", Context.MODE_PRIVATE)

    /** Hay una clave guardada por el usuario en este teléfono. */
    val hayClaveGuardada: Boolean
        get() = sp.contains("clave")

    /** El APK trae una clave por defecto (secreto de GitHub Actions). */
    val hayClaveDeCompilacion: Boolean
        get() = BuildConfig.CLAVE_POR_DEFECTO.isNotEmpty()

    var apiKey: String
        get() {
            val guardada = sp.getString("clave", null)
            if (guardada != null) {
                val texto = abrir(guardada)
                if (texto.isNotEmpty()) return texto
            }
            return BuildConfig.CLAVE_POR_DEFECTO
        }
        set(valor) {
            val limpio = valor.trim()
            if (limpio.isEmpty()) {
                sp.edit().remove("clave").apply()
            } else {
                sp.edit().putString("clave", sellar(limpio)).apply()
            }
        }

    var voiceId: String
        get() = sp.getString("voz", "") ?: ""
        set(v) {
            sp.edit().putString("voz", v).apply()
        }

    var voiceName: String
        get() = sp.getString("voz_nombre", "") ?: ""
        set(v) {
            sp.edit().putString("voz_nombre", v).apply()
        }

    var modelId: String
        get() = sp.getString("modelo", MODELO_POR_DEFECTO) ?: MODELO_POR_DEFECTO
        set(v) {
            sp.edit().putString("modelo", v).apply()
        }

    /** Textos con menos caracteres que esto usan la voz local (0 = siempre ElevenLabs). */
    var minChars: Int
        get() = sp.getInt("min_chars", 0)
        set(v) {
            sp.edit().putInt("min_chars", v).apply()
        }

    /** Paquete del motor de voz de respaldo ("" = automático). */
    var fallbackPkg: String
        get() = sp.getString("respaldo", "") ?: ""
        set(v) {
            sp.edit().putString("respaldo", v).apply()
        }

    private fun clave(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore")
        ks.load(null)
        val existente = ks.getKey(ALIAS, null)
        if (existente is SecretKey) return existente
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return kg.generateKey()
    }

    // "e:" = cifrado con Keystore. "p:" = respaldo si el Keystore del teléfono falla
    // (queda en el almacenamiento privado de la app).
    private fun sellar(plano: String): String {
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, clave())
            val cifrado = c.doFinal(plano.toByteArray(Charsets.UTF_8))
            "e:" + Base64.encodeToString(c.iv + cifrado, Base64.NO_WRAP)
        } catch (e: Exception) {
            "p:" + Base64.encodeToString(plano.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        }
    }

    private fun abrir(guardado: String): String {
        return try {
            val crudo = Base64.decode(guardado.substring(2), Base64.NO_WRAP)
            if (guardado.startsWith("p:")) {
                String(crudo, Charsets.UTF_8)
            } else {
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.DECRYPT_MODE, clave(), GCMParameterSpec(128, crudo, 0, 12))
                String(c.doFinal(crudo, 12, crudo.size - 12), Charsets.UTF_8)
            }
        } catch (e: Exception) {
            ""
        }
    }
}
