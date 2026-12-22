plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// La clave NO se escribe en el codigo. Si existe el secreto ELEVENLABS_API_KEY en GitHub Actions
// (o la variable de entorno al compilar en tu PC), se incluye como clave por defecto del APK.
val claveCompilacion: String = (System.getenv("ELEVENLABS_API_KEY") ?: "")
    .trim().replace("\"", "").replace("\\", "")

android {
    namespace = "com.elevenvoz.motor"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.elevenvoz.motor"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
        buildConfigField("String", "CLAVE_POR_DEFECTO", "\"" + claveCompilacion + "\"")
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}
