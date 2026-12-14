plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    signingConfigs {
        // Llave de depuración fija (pública a propósito): así cada APK nuevo se instala SOBRE el anterior
        // sin desinstalar ni perder permisos. Solo para uso personal; no sirve para publicar en Play Store.
        getByName("debug") {
            storeFile = rootProject.file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    namespace = "com.aurora"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.aurora"
        minSdk = 26
        targetSdk = 34
        versionCode = 30
        versionName = "0.21.0"
        // huella SHA-256 del certificado de Eureka (-PeurekaSha256=...); sin ella el puente rechaza a todos
        manifestPlaceholders["eurekaSha256"] = providers.gradleProperty("eurekaSha256").orElse("").get()
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") } // teléfonos reales; deja fuera x86 y ahorra ~20 MB
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("ai.picovoice:porcupine-android:4.0.2")
    implementation("com.alphacephei:vosk-android:0.3.75")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")   // en las pruebas de Gradle el org.json de Android viene vacío; esta es la implementación real
}
