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
        versionCode = 10
        versionName = "0.9.1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("ai.picovoice:porcupine-android:4.0.2")
    testImplementation("junit:junit:4.13.2")
}
