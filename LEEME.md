# Motor de voz ElevenLabs para Android

Motor de texto a voz (TTS) del sistema que habla con las voces de tu cuenta de ElevenLabs.
Se instala como cualquier otro motor (Google TTS, RHVoice, eSpeak...) y lo puede usar
cualquier lector de pantalla que permita elegir el motor de voz.

## Compilar el APK con GitHub Actions

1. Crea un repositorio y sube todo el contenido de esta carpeta, incluida la carpeta oculta `.github`.
   Si el navegador no la sube, usa "Add file" > "Create new file", pon de nombre
   `.github/workflows/compilar.yml` y pega el contenido de ese archivo.
2. En la pestaña Actions abre "Compilar APK". Se ejecuta al subir archivos, o con "Run workflow".
3. Al terminar, descarga el artefacto `MotorVozElevenLabs-apk`, descomprímelo e instala `app-debug.apk`.

## Primer uso

1. Abre "Motor de voz ElevenLabs", pega tu clave API y pulsa "Guardar ajustes".
2. Al guardar se elige la primera voz de tu cuenta. Con "Elegir voz" puedes cambiarla.
3. Pulsa "Probar voz". No cambies de motor hasta que esta prueba funcione.
4. Elige este motor en los ajustes de texto a voz de Android o en los ajustes de voz de tu lector.

No desinstales tu motor de voz actual: se usa como respaldo.

## Tu clave API

La clave no está escrita en el código a propósito: si una clave de ElevenLabs llega a un
repositorio público de GitHub, ElevenLabs la desactiva automáticamente.

- Si quieres que el APK ya la traiga: en tu repositorio, Settings > Secrets and variables >
  Actions > New repository secret, con el nombre `ELEVENLABS_API_KEY`. No compartas ese APK.
- Usa una clave restringida: permiso de Text to Speech, lectura de Voices y de User
  (para ver los créditos) y un límite de créditos.
- En el plan gratis, las voces de la biblioteca no funcionan por API.

## Cómo se comporta

- Si ElevenLabs falla, no hay internet o no quedan créditos, habla la voz de respaldo.
- Las frases cortas repetidas se guardan en memoria para no volver a gastar créditos.
- ElevenLabs solo acelera hasta 1,2x; las velocidades mayores se aplican en el teléfono.
- Si al teclear las letras salen con retraso, pon 3 en el campo de textos cortos:
  las letras sueltas usarán la voz local.
