package com.aurora

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject

/**
 * 0.32: las conexiones de Aurora como datos: qué hay, cómo está cada una, qué le falta y qué botones o campos trae. La interfaz las dibuja
 * (hojas.js, consSheet) y lo que se toca llega a [toca]. Antes era el panel «Conexiones» hecho con vistas.
 *
 * Estados: on (bien), warn (le falta algo), off (no responde), wait (revisando).
 */
class Conexiones(private val act: MainActivity) {
    companion object {
        const val PERMISO_CALENDARIO = 3
        const val PERMISO_LLAMADAS = 4
        const val PERMISO_MICROFONO = 2
        const val ARCHIVO_PALABRA = 8
    }

    /** [accion]: tocar la fila hace algo; [forma]: lo que se abre debajo. [pide]: el botón con que la interfaz la pide en «Tú y Aurora». */
    private class Fila(val id: String, val nombre: String, val accion: (() -> Unit)? = null, val forma: (() -> List<JSONObject>)? = null) {
        var s = "wait"; var d = ""; var pide: String? = null
    }

    private val filas = LinkedHashMap<String, Fila>()
    private var delHub: List<Fila> = emptyList()
    private val negados = mutableSetOf<String>()

    private fun fila(id: String, nombre: String, accion: (() -> Unit)? = null, forma: (() -> List<JSONObject>)? = null) { filas[id] = Fila(id, nombre, accion, forma) }
    private fun boton(id: String, t: String, pri: Boolean = false) = JSONObject().put("k", "boton").put("id", id).put("t", t).put("pri", pri)
    private fun campo(id: String, t: String, v: String = "", secreto: Boolean = false, url: Boolean = false) =
        JSONObject().put("k", "campo").put("id", id).put("t", t).put("v", v).put("secreto", secreto).put("url", url)

    init {
        // la contraseña y la clave nunca se le pasan a la interfaz: solo se dice si ya hay una
        fila("hub", "Hub de Aurora", forma = { listOf(campo("url", "http://nombre-del-hub:8765", HubClient.base, url = true),
            campo("clave", if (HubClient.token.isEmpty()) "Contraseña del hub" else "Contraseña guardada", secreto = true), boton("guardar", "Guardar y probar", true)) })
        fila("notif", "Notificaciones", { abre(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) })
        fila("apps", "Apps que Aurora lee", { act.decir("apps", JSONArray().also { a -> ReadApps.list(act).forEach { (p, n, si) -> a.put(JSONObject().put("p", p).put("n", n).put("on", si)) } }) })
        fila("cal", "Calendario", { permiso("cal", PERMISO_CALENDARIO, Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR) })
        fila("mic", "Micrófono", { permiso("mic", PERMISO_MICROFONO, Manifest.permission.RECORD_AUDIO) })
        fila("voz", "Voz de Aurora", forma = { listOf(boton("probar", "Probar voz"), boton("siguiente", "Siguiente voz"), boton("motor", "Cambiar motor de voz"), boton("voces", "Descargar más voces")) })
        fila("palabra", "Palabra «Aurora»", forma = {
            (if (VoskModel.ready(act)) emptyList() else listOf(boton("bajar", if (VoskModel.downloading) "Descargando, ${VoskModel.progress} %" else "Descargar la voz (40 MB)", true))) +
                listOf(campo("llave", if (CarPrefs.accessKey(act).isEmpty()) "Opcional: clave de Picovoice" else "Clave de Picovoice guardada", secreto = true),
                    boton("guardarLlave", "Guardar la clave"), boton("archivo", "Elegir archivo de la palabra"), boton("llamadas", "Permitir llamadas y contactos"))
        })
        fila("oido", "Oído sin internet", forma = {
            (if (OwnEarModel.ready(act)) emptyList() else listOf(boton("bajar", if (OwnEarModel.downloading) "Descargando, ${OwnEarModel.progress} %" else "Descargar (160 MB, con Wi-Fi)", true))) +
                boton("modo", "Usar: " + EarRoute.label(AuroraEars.mode(act)))
        })
        fila("seguir", "Seguir escuchando", { CarPrefs.setSeguir(act, !CarPrefs.seguir(act)); seguir() })
        fila("encima", "Abrir apps con la pantalla apagada", { abre(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + act.packageName))) })
        fila("musica", "Música", forma = { listOf(boton("copiarMusica", "Copiar los últimos intentos")) })
        fila("boton", "Botón de encendido", { abre(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS), Intent("android.settings.MANAGE_DEFAULT_APPS_SETTINGS"), Intent(Settings.ACTION_SETTINGS)) })
        fila("audifonos", "Botón de los audífonos", { pruebaAudifonos() })
        fila("rapidos", "Botón en ajustes rápidos", { ajustesRapidos() })
        fila("abaco", "Ábaco (finanzas)", { act.packageManager.getLaunchIntentForPackage("mx.abaco.app")?.let { abre(it) } })
        fila("eureka", "Eureka (ideas)", { copiaHuella() })
        fila("timbre", "Avisos al instante (ntfy)", { timbre() })
        fila("shizuku", "Ajustes del teléfono (Shizuku)", { shizuku() })
        // 0.35: el PIN se escribe en una ventana de Android ([PinHoja]), no aquí: la interfaz nunca lo ve
        fila("pin", "Desbloquear con mis audífonos", forma = { listOf(if (PinGuardado(act).encendido) boton("apagar", "Apagar y borrar el PIN", true) else boton("poner", "Escribir mi PIN", true)) })
    }

    fun json(): JSONArray = JSONArray().also { a ->
        (filas.values + delHub).forEach { f ->
            a.put(JSONObject().put("id", f.id).put("n", f.nombre).put("s", f.s).put("d", f.d).apply {
                if (f.accion != null) put("a", 1)
                f.forma?.let { put("f", JSONArray(it())) }
                f.pide?.let { put("pide", 1); put("b", it) }
                if (f.id == "hub" && HubClient.token.isEmpty()) put("falta", true)
            })
        }
    }

    private val avisa = Runnable { act.decir("conex", json()) }
    private fun pon(id: String, s: String, d: String, pide: String? = null) {
        val f = filas[id] ?: return
        f.s = s; f.d = d; f.pide = pide
        act.espera.removeCallbacks(avisa); act.espera.postDelayed(avisa, 60)   // varias seguidas se cuentan de una vez
    }

    // ---------------------------------------------------------------- lo que se toca

    fun toca(id: String, que: String, campos: JSONObject) {
        if (que == "abrir") { filas[id]?.accion?.invoke(); return }
        when ("$id.$que") {
            "hub.guardar" -> {
                HubClient.save(act, campos.optString("url").ifBlank { HubClient.base }, campos.optString("clave").trim().ifEmpty { HubClient.token })
                revisa(); act.alDia()
            }
            "voz.probar" -> AuroraVoice.sample()
            "voz.siguiente" -> { AuroraVoice.next(); voz(); AuroraVoice.sample() }
            "voz.motor" -> { AuroraVoice.nextEngine(); voz(); AuroraVoice.sample() }
            "voz.voces" -> abre(Intent("com.android.settings.TTS_SETTINGS"), Intent(Settings.ACTION_SETTINGS))
            "palabra.bajar" -> bajaPalabra()
            "palabra.guardarLlave" -> { campos.optString("llave").trim().takeIf { it.isNotEmpty() }?.let { CarPrefs.setAccessKey(act, it) }; palabra() }
            "palabra.archivo" -> runCatching {
                @Suppress("DEPRECATION")
                act.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), ARCHIVO_PALABRA)
            }
            "palabra.llamadas" -> permiso("calls", PERMISO_LLAMADAS, Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE)
            "oido.bajar" -> { if (!OwnEarModel.ready(act) && !OwnEarModel.downloading) OwnEarModel.download(act.applicationContext); sigue({ OwnEarModel.downloading }) { oido() } }
            "musica.copiarMusica" -> copiaMusica()
            "pin.poner" -> PinHoja.abre(act) { estadoPin() }
            "pin.apagar" -> { PinGuardado(act).borra(""); estadoPin(); act.decir("aviso", "Apagado. Borré el PIN") }
            "oido.modo" -> { AuroraEars.setMode(act, EarRoute.next(AuroraEars.mode(act))); oido() }
        }
    }

    /** Baja el modelo de Vosk y va contando el avance (aquí y en la ventana Coche). */
    fun bajaPalabra() {
        if (!VoskModel.ready(act) && !VoskModel.downloading) { CarPrefs.setLastError(act, ""); VoskModel.download(act.applicationContext) }
        sigue({ VoskModel.downloading }) {
            if (VoskModel.progress == -2) CarPrefs.setLastError(act, VoskModel.lastError)
            palabra(); act.coche()
        }
    }

    /** Repite [paso] mientras dure la descarga, y una última vez al terminar. */
    private fun sigue(mientras: () -> Boolean, paso: () -> Unit) {
        paso()
        if (mientras()) act.espera.postDelayed({ if (!act.isDestroyed) sigue(mientras, paso) }, 700)
    }

    private fun abre(vararg i: Intent) { if (i.none { runCatching { act.startActivity(it) }.isSuccess }) act.decir("aviso", "Este teléfono no deja abrir ese ajuste") }

    private fun tiene(vararg p: String) = p.all { act.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    private fun permiso(clave: String, codigo: Int, vararg p: String) = when {
        tiene(*p) -> {}
        clave in negados -> abre(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${act.packageName}")))
        else -> act.requestPermissions(p, codigo)
    }

    fun respondieron(codigo: Int, dado: Boolean) {
        if (!dado) when (codigo) { PERMISO_MICROFONO -> negados.add("mic"); PERMISO_CALENDARIO -> negados.add("cal"); PERMISO_LLAMADAS -> negados.add("calls") }
        revisa()
    }

    private fun ajustesRapidos() {
        if (Build.VERSION.SDK_INT < 33) { act.decir("aviso", "Edite los ajustes rápidos y arrastre Aurora"); return }
        act.getSystemService(android.app.StatusBarManager::class.java)?.requestAddTileService(ComponentName(act, AuroraTile::class.java), "Aurora",
            Icon.createWithResource(act, R.drawable.ic_tile), act.mainExecutor) { r ->
            val listo = r == android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED || r == android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED
            pon("rapidos", if (listo) "on" else "wait", if (listo) "Baja el panel de arriba y toca Aurora" else "Toca para agregarlo")
        }
    }

    private fun copiaHuella() {
        val huella = EurekaIdentity.installedFingerprint(act)
        if (huella == null) { act.decir("aviso", "Eureka no está instalada"); return }
        act.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Huella de Eureka", huella))
        act.decir("aviso", "Copié la huella de Eureka")
    }

    /** 0.35: qué se intentó las últimas veces que se pidió música, para saber qué falla en este teléfono. */
    private fun copiaMusica() {
        val t = MusicaTelefono.bitacora(act).texto()
        if (t.isEmpty()) { act.decir("aviso", "Todavía no me has pedido música"); return }
        act.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Música en Aurora", t))
        act.decir("aviso", "Copié los últimos intentos")
    }

    private fun tienda(paquete: String) = abre(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$paquete")), Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$paquete")))

    private fun timbre() {
        if (!Timbre.hayDistribuidor(act)) tienda(TimbreElige.NTFY)   // la app ntfy es gratis y libre; Aurora solo abre su página
        else { Timbre.asegurar(act); Timbre.reintentar(act); act.decir("aviso", "Le pedí a ntfy la dirección del timbre") }
        act.espera.postDelayed({ ntfy() }, 1500)
    }

    private fun shizuku() = when (ShizukuPuente.estado(act)) {
        AjustesTelefono.Estado.SIN_SHIZUKU -> tienda(ShizukuPuente.PAQUETE)
        AjustesTelefono.Estado.APAGADO -> { act.packageManager.getLaunchIntentForPackage(ShizukuPuente.PAQUETE)?.let { abre(it) }; Unit }
        AjustesTelefono.Estado.SIN_PERMISO -> { ShizukuPuente.pedirPermiso { act.runOnUiThread { estadoShizuku() } }; Unit }
        AjustesTelefono.Estado.LISTO -> act.decir("aviso", "Shizuku ya está listo")
    }

    /** El usuario eligió su archivo `.ppn` de Picovoice. */
    fun archivoDePalabra(uri: Uri) {
        runCatching { act.contentResolver.openInputStream(uri)?.use { i -> AtomicWrite.file(CarPrefs.keywordFile(act)) { o -> i.copyTo(o) } } }
            .onFailure { CarPrefs.setLastError(act, "No pude leer el archivo de la palabra") }
        if (CarPrefs.hasKeyword(act)) CarPrefs.setLastError(act, "")
        palabra(); act.coche()
    }

    // ---------------------------------------------------------------- cómo está cada una

    fun revisa() {
        HubClient.load(act)
        val acceso = Settings.Secure.getString(act.contentResolver, "enabled_notification_listeners")?.contains(act.packageName) == true
        pon("notif", if (acceso) "on" else "warn", if (acceso) "Lee WhatsApp y tus demás apps" else "Sin acceso no leo tus mensajes", if (acceso) null else "Dar acceso")
        pon("apps", "on", ReadApps.summary(act))
        val cal = tiene(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        pon("cal", if (cal) "on" else "warn", if (cal) "Agenda citas en tu teléfono" else "Falta el permiso", if (cal) null else "Permitir")
        val mic = tiene(Manifest.permission.RECORD_AUDIO)
        pon("mic", if (mic) "on" else "warn", if (mic) "Te escucha cuando le hablas" else "Falta el permiso", if (mic) null else "Permitir")
        val asistente = listOf("assistant", "voice_interaction_service").any { Settings.Secure.getString(act.contentResolver, it)?.startsWith(act.packageName + "/") == true }
        pon("boton", if (asistente) "on" else "wait", if (asistente) "Mantén el botón de encendido para llamarla" else "Elige a Aurora como asistente digital")
        RutaAudifonos.estado(act).let { (t, d) -> pon("audifonos", t, d) }
        if (filas["rapidos"]?.s != "on") pon("rapidos", "wait", "Abre Aurora escuchando desde el panel de arriba")
        val encima = Settings.canDrawOverlays(act)
        pon("encima", if (encima) "on" else "warn", if (encima) "Puede abrir Maps o Spotify con la pantalla apagada" else "Falta «Mostrar sobre otras apps»")
        MusicaTelefono.bitacora(act).fila(acceso).let { (t, d) -> pon("musica", t, d) }
        when (EurekaIdentity.provider(act)) {
            EurekaIdentity.Verdict.TRUSTED -> pon("eureka", "on", "Ve tus mapas y te propone ideas")
            EurekaIdentity.Verdict.NOT_EUREKA -> pon("eureka", "off", "No está instalada, o su firma no es la esperada")
            EurekaIdentity.Verdict.NO_FINGERPRINT -> pon("eureka", "warn", "Falta su huella. Toca para copiarla")
        }
        palabra(); oido(); seguir(); voz(); ntfy(); estadoShizuku(); estadoPin(); abaco(); hub()
    }

    private fun hub() {
        if (HubClient.token.isEmpty()) { delHub = emptyList(); pon("hub", "warn", "Falta la contraseña", "Conectar"); return }
        pon("hub", "wait", "Conectando…")
        HubClient.get("/ping") { r ->
            act.runOnUiThread {
                val casa = Uri.parse(HubClient.base).host ?: HubClient.base
                when {
                    r.ok -> { pon("hub", "on", "Conectada a $casa"); delHub() }
                    r.code == 401 -> pon("hub", "warn", "Contraseña incorrecta", "Corregir")
                    r.code == 429 -> pon("hub", "warn", HubClient.explain(r))
                    r.code == -1 -> { delHub = emptyList(); pon("hub", "warn", r.body, "Corregir") }   // dirección no permitida: decir por qué
                    else -> { delHub = emptyList(); pon("hub", "off", "Sin conexión con $casa") }
                }
            }
        }
    }

    /** Conectores del hub (Notion, Google…): una fila por cada uno, con el estado que informa el hub. */
    private fun delHub() = HubClient.get("/connectors") { r ->
        val l = (if (r.ok) runCatching { JSONArray(r.body) }.getOrNull() else null) ?: return@get
        act.runOnUiThread {
            // un dato raro del hub se salta, no cierra la app
            delHub = (0 until l.length()).mapNotNull { l.optJSONObject(it) }.mapIndexed { i, o ->
                Fila("x$i", o.optString("name")).apply { s = when (o.optString("state")) { "on" -> "on"; "warn" -> "warn"; else -> "off" }; d = o.optString("detail") }
            }
            act.decir("conex", json())
        }
    }

    /** Si el motor aún se está preparando, vuelve a mirar en vez de dar una falsa alarma. */
    private fun voz(intento: Int = 0) {
        if (AuroraVoice.failed) { pon("voz", "warn", "El motor de voz no arrancó", "Reintentar"); AuroraVoice.retry(); return }
        val l = AuroraVoice.voices()
        val motor = AuroraVoice.engineLabel()?.let { "$it · " }.orEmpty()
        when (VoiceStatus.kind(AuroraVoice.isReady, l.size, AuroraVoice.spanishWorks())) {
            VoiceStatus.Kind.LISTED -> { val i = l.indexOfFirst { it.name == AuroraVoice.chosenName() }.coerceAtLeast(0); pon("voz", "on", "${motor}Voz ${i + 1} de ${l.size} (${l[i].lang})") }
            VoiceStatus.Kind.SYSTEM_SPANISH -> pon("voz", "on", "${motor}Voz del sistema en español")
            VoiceStatus.Kind.PREPARING -> if (intento < 10) { pon("voz", "wait", "Preparando la voz…"); act.espera.postDelayed({ if (!act.isDestroyed) voz(intento + 1) }, 1000) }
                                          else pon("voz", "warn", "El motor de voz no respondió", "Revisar")
            VoiceStatus.Kind.MISSING -> pon("voz", "warn", "Sin voz en español", "Descargar")
        }
    }

    private fun palabra() {
        val mal = CarPrefs.lastError(act); val falta = CarPrefs.missing(act)
        when {
            CarVoiceService.running -> pon("palabra", "on", "Escuchando «Aurora»" + if (WakeEngines.usingPicovoice(act)) " (Picovoice)" else "")
            mal.isNotEmpty() -> pon("palabra", "warn", mal)
            falta != null -> pon("palabra", "warn", falta, if (VoskModel.downloading) null else "Descargar")
            else -> pon("palabra", "on", "Lista para el modo coche")
        }
    }

    private fun oido() = when {
        OwnEarModel.downloading -> pon("oido", "wait", "Descargando, ${OwnEarModel.progress} %")
        OwnEarModel.progress == -2 -> pon("oido", "warn", OwnEarModel.lastError)
        OwnEarModel.ready(act) -> pon("oido", "on", when (AuroraEars.mode(act)) {
            EarMode.AUTO -> "Sin internet te entiende Whisper, en el teléfono"
            EarMode.OWN -> "Siempre te entiende Whisper, en el teléfono"
            EarMode.GOOGLE -> "Descargado, pero elegiste siempre Google"
        })
        else -> pon("oido", "warn", "Sin descargar: sin internet se usa el del teléfono")
    }

    private fun seguir() = if (CarPrefs.seguir(act)) pon("seguir", "on", "Encendido: tras contestarte te oye ${Seguir.EN_LA_MANO / 1000} segundos más, ${Seguir.MANOS_LIBRES / 1000} con audífonos o en el coche")
        else pon("seguir", "wait", "Apagado: solo sigue oyendo si te preguntó algo")

    private fun tono(t: TimbreElige.Tono) = when (t) { TimbreElige.Tono.ON -> "on"; TimbreElige.Tono.WARN -> "warn"; TimbreElige.Tono.OFF -> "off" }
    private fun ntfy() { val (t, d) = Timbre.estado(act); pon("timbre", tono(t), d) }
    private fun estadoPin() { val (s, d) = Desbloqueo.fila(act); pon("pin", s, d) }
    private fun estadoShizuku() { val (t, d) = AjustesTelefono.texto(ShizukuPuente.estado(act)); pon("shizuku", if (tono(t) == "on") "on" else "warn", d) }

    /** 0.33: hace lo mismo que el botón de los audífonos: Aurora escucha, o Android pregunta a quién darle el botón. Si es de otra app, se le quita ahí. */
    private fun pruebaAudifonos() {
        val quien = RutaAudifonos.quienAtiende(act)
        if (Audifonos.dueno(quien, act.packageName) == Audifonos.Dueno.OTRA) abre(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$quien")))
        else abre(RutaAudifonos.orden())
    }

    /** Solo lee si Ábaco comparte su copia, no los datos. */
    private fun abaco() {
        Thread {
            val (ok, detalle) = AbacoReader.read(act)
            val (t, d) = AbacoSnapshot.status(ok, detalle)
            act.runOnUiThread { pon("abaco", when (t) { AbacoSnapshot.Tone.ON -> "on"; AbacoSnapshot.Tone.WARN -> "warn"; AbacoSnapshot.Tone.OFF -> "off" }, d) }
        }.start()
    }
}
