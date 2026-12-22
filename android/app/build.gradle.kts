import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    signingConfigs {
        // Llave propia y secreta (desde 0.21.1). Vive fuera del repo; en GitHub llega por los secretos
        // AURORA_KEYSTORE_B64 / AURORA_KEYSTORE_PASSWORD. Sin ella el APK release no se construye (a propósito:
        // un APK firmado con otra llave no se instalaría encima). Eureka fija la huella de este certificado.
        create("release") {
            System.getenv("AURORA_KEYSTORE")?.let { path ->
                storeFile = file(path)
                storePassword = System.getenv("AURORA_KEYSTORE_PASSWORD")
                keyAlias = "aurora"
                keyPassword = System.getenv("AURORA_KEYSTORE_PASSWORD")
            }
        }
    }
    buildTypes {
        // la que se instala: sin modo depuración (con él, cualquiera con un cable leía los archivos de Aurora)
        getByName("release") {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
        }
    }
    lint { checkReleaseBuilds = false }   // la revisión de lint no debe frenar el APK; las pruebas sí
    namespace = "com.aurora"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.aurora"
        minSdk = 26
        targetSdk = 34
        versionCode = 46
        versionName = "0.31.0"
        // huella SHA-256 del certificado de Eureka. 0.27.1: si no llega -PeurekaSha256 (o llega vacía), se usa la del
        // certificado con que se publican las APK de Eureka (releases apk-58 y apk-60); es un dato público del certificado.
        val eurekaPublicada = "66436E11B838832DB0EA65F418A113CDAD5875F0B04DC95659FFA6E5955777D3"
        manifestPlaceholders["eurekaSha256"] = providers.gradleProperty("eurekaSha256").orNull
            ?.takeIf { it.isNotBlank() } ?: eurekaPublicada
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") } // teléfonos reales; deja fuera x86 y ahorra ~20 MB
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    // capturas de pantalla (docs/capturas.md): Robolectric necesita los recursos de la app en las pruebas
    testOptions { unitTests { isIncludeAndroidResources = true } }
    packaging {
        jniLibs {
            // 0.29: el oído propio (sherpa-onnx) solo en teléfonos de 64 bits como el Motorola; sin las bibliotecas que no usa
            // su puente con Kotlin (c-api, cxx-api). Comprimidas dentro del APK: se descarga menos y Android las saca al instalar.
            excludes += listOf("lib/*/libsherpa-onnx-c-api.so", "lib/*/libsherpa-onnx-cxx-api.so",
                               "lib/armeabi-v7a/libsherpa-onnx-jni.so", "lib/armeabi-v7a/libonnxruntime.so")
            useLegacyPackaging = true
        }
    }
}

// 0.29: sherpa-onnx (Silero VAD + Whisper para el oído propio). No está en Maven Central: se baja una vez el AAR que
// publica el proyecto en GitHub (licencia Apache 2.0), se revisa su huella SHA-256 y queda en app/libs (fuera de git).
val sherpaVersion = "2.0.4"
val sherpaSha256 = "1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc"
val sherpaAar = file("libs/sherpa-onnx-$sherpaVersion.aar")
fun sha256(f: File): String = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { b -> "%02x".format(b) }
if (!sherpaAar.exists() || sha256(sherpaAar) != sherpaSha256) {
    sherpaAar.parentFile.mkdirs()
    val part = File(sherpaAar.path + ".part")
    URI("https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaVersion/sherpa-onnx-$sherpaVersion.aar")
        .toURL().openStream().use { input -> part.outputStream().use { output -> input.copyTo(output) } }
    check(sha256(part) == sherpaSha256) { "sherpa-onnx-$sherpaVersion.aar no tiene la huella esperada" }
    part.renameTo(sherpaAar)
}

// Las capturas (paquete «capturas» de las pruebas) dibujan cada ventana con Android real en la JVM. Son lentas, así que
// solo corren con -Pcapturas; las pruebas de siempre no cambian.
tasks.withType<Test>().configureEach {
    if (project.hasProperty("capturas")) {
        // -Pcapturas: las pantallas; -Pcapturas=datos: solo escribe los datos de muestra (para el hub falso del emulador)
        val datos = project.findProperty("capturas")?.toString() == "datos"
        filter { includeTestsMatching(if (datos) "capturas.DatosDeMuestra" else "capturas.Capturas") }
        systemProperty("capturas.dir", project.findProperty("capturasDir")?.toString() ?: layout.buildDirectory.dir("capturas").get().asFile.path)
        systemProperty("user.timezone", "America/Mexico_City")
        // 0.29: hora fija de los datos de muestra (AAAA-MM-DDTHH:MM:SS); vacía = la hora real (android/capturas/reloj.sh)
        systemProperty("capturas.ahora", project.findProperty("capturasAhora")?.toString() ?: "")
        systemProperty("user.language", "es")
        systemProperty("user.country", "MX")
        maxHeapSize = "3g"
        outputs.upToDateWhen { false }
        testLogging { events("passed", "failed", "skipped"); showStandardStreams = true; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    } else {
        exclude("capturas/**")
        testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    }
}

dependencies {
    implementation("ai.picovoice:porcupine-android:4.0.2")
    implementation("com.alphacephei:vosk-android:0.3.75")
    implementation(files(sherpaAar))   // 0.29: oído propio (ver arriba)
    // 0.30: el timbre de ntfy (UnifiedPush, Apache 2.0). La 3.0.10 es la última hecha con Kotlin 2.0, el de este proyecto
    implementation("org.unifiedpush.android:connector:3.0.10")
    // 0.31: Shizuku (Apache 2.0) para cambiar ajustes del teléfono sin root
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.14.1")   // solo para las capturas (-Pcapturas)   // en las pruebas de Gradle el org.json de Android viene vacío; esta es la implementación real
}
