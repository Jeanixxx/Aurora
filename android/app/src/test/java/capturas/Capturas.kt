package capturas

import com.aurora.AgendaPage
import com.aurora.Ask
import com.aurora.CarVoiceService
import com.aurora.ConnectionsPanel
import com.aurora.LearnedText
import com.aurora.Notice
import com.aurora.Pager
import com.aurora.TodayPage
import com.aurora.UiView
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.sin

/**
 * Capturas de todas las ventanas de Aurora, de noche (la apariencia de siempre) y de día, más las animaciones principales.
 * Se corren con `gradle testDebugUnitTest -Pcapturas` (ver docs/capturas.md); el flujo de GitHub las publica en la rama
 * «capturas». No prueban nada: si algo no se puede mostrar, lo dicen en el registro y siguen con lo demás.
 *
 * Pantalla: Motorola Edge 70 Fusion, 1220 × 2712 px. La densidad que usa el teléfono no la sabemos; se supone 440 dpi
 * (unos 443 × 986 dp). Si el teléfono usa otra, cambia cuánto cabe a lo ancho, no los colores ni el orden.
 * instrumentedPackages: para que el reloj de la app (esfera, animaciones) sea el reloj de mentira de la prueba.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "es-rMX-w443dp-h986dp-port-440dpi", instrumentedPackages = ["com.aurora"])
class Capturas : Camara() {
    private val pager get() = field<Pager>("pager")
    private val agenda get() = field<AgendaPage>("agenda")

    @After fun done() = close()

    @Test fun noche() = walk(dia = false)

    @Test fun dia() = walk(dia = true)

    private fun step(what: String, f: () -> Unit) {
        runCatching(f).onFailure { System.err.println("No salió «$what» ($theme): $it"); it.printStackTrace() }
    }

    private fun page(i: Int) { pager.goTo(i, smooth = false); advance(700) }

    /**
     * Al abrir, la app a veces queda mostrando «Modo coche» aunque los puntos digan «Chat» (el deslizador se acomoda antes
     * de medir sus ventanas). Si pasa, se guarda como prueba y se acomoda, para que las demás capturas salgan bien.
     */
    private fun checkPager(group: String) {
        if (pager.width > 0 && pager.scrollX != pager.index * pager.width) {
            System.err.println("Al abrir, el deslizador muestra otra ventana: scrollX=${pager.scrollX}, ventana ${pager.index}, ancho ${pager.width}")
            shot("al-abrir-ventana-cruzada", "Al abrir: se ve Modo coche aunque los puntos dicen Chat (pasa a veces)", group)
            pager.goTo(pager.index, smooth = false)
            advance(500)
        }
    }

    /** Como en el teléfono, la respuesta tarda un poco (si llegara en el mismo instante, el subtítulo se quedaría en «Pensando»). */
    private fun say(text: String) { call("send", text, false); advance(400); waitNet(); advance(7000) }

    private fun walk(dia: Boolean) {
        open(dia)
        hub.thinkMs = 700
        waitNet()
        advance(2500)   // la entrada corta (ya se vio hoy) y lo que llega del hub
        hub.replies["¿Qué tengo hoy?"] = """{"reply": "Señor, hoy tiene la junta de mantenimiento a las 12:30 y pagar la luz a las 17:00.\nAyer quedó sin hacer «Enviar el reporte semanal»."}"""
        hub.replies["Recuérdame comprar café mañana a las 9"] = """{"reply": "Listo. Mañana a las 9:00 le recuerdo comprar café.", "show": "reminders", "ui": {"ops": [{"op": "added", "kind": "reminder", "id": 70}]}}"""
        hub.replies["Ponme música para manejar"] = """{"reply": "Pongo su lista de manejo en Spotify."}"""
        hub.replies["Borra la nota del garrafón"] = """{"reply": "¿Borro la nota «Garrafón: pedir 2 el jueves»?", "confirm": true, "awaiting": true}"""

        val chat = "Chat"
        checkPager(chat)
        step("chat al abrir") { shot("chat-inicio", "Chat al abrir, sin mensajes (la esfera grande y los atajos)", chat) }
        step("conversación") {
            say("¿Qué tengo hoy?")
            say("Recuérdame comprar café mañana a las 9")
            page(1)   // «show» la llevó un momento a Recordatorios; vuelve al chat como haría sola a los 5.5 s
            hub.thinkMs = 3000
            call("send", "Ponme música para manejar", false)
            advance(700)
            shot("chat-pensando", "Chat esperando la respuesta («Pensando»)", chat)
            hub.thinkMs = 700
            waitNet(); advance(7000)
            say("Borra la nota del garrafón")
            shot("chat-conversacion", "Chat con conversación; Aurora pregunta sí o no (botones Sí, Cambiar, No)", chat)
        }
        step("escuchando") {
            setField("listening", true)
            call("showListening", true)
            call("setLevel", 0.65f)
            call("refreshOrb")
            advance(600)
            shot("chat-escuchando", "Chat escuchando por el micrófono (barras de voz)", chat)
            setField("listening", false)
            call("showListening", false)
            call("refreshOrb")
            advance(400)
        }
        step("conexiones") {
            field<ConnectionsPanel>("connections").toggle()
            waitNet(); advance(900)
            shot("conexiones", "Panel de conexiones y ajustes (chip de arriba a la derecha)", "Ajustes")
            full("conexiones-completa", "Panel de conexiones completo", "Ajustes")
            field<ConnectionsPanel>("connections").toggle()
            advance(600)
        }

        step("modo coche") {
            page(0)
            shot("coche-apagado", "Modo coche apagado", "Modo coche")
            CarVoiceService.running = true
            call("refreshOrb"); advance(800)
            shot("coche-encendido", "Modo coche encendido (escuchando «Aurora»)", "Modo coche")
            CarVoiceService.running = false
            call("refreshOrb"); advance(400)
        }

        step("hoy") {
            page(2)
            field<TodayPage>("todayPage").refresh()
            waitNet(); advance(900)
            shot("hoy", "Hoy", "Hoy")
            full("hoy-completa", "Hoy, la página entera", "Hoy")
        }

        val ag = "Agenda"
        step("agenda") {
            page(3)
            waitNet()
            agenda.apply(UiView(calendar = "day"), "calendar"); advance(900)
            shot("agenda-calendario-dia", "Agenda › Calendario, vista Día (hoy)", ag)
            full("agenda-calendario-dia-completa", "Agenda › Calendario Día, completo", ag)
            agenda.apply(UiView(calendar = "week"), "calendar"); advance(900)
            shot("agenda-calendario-semana", "Agenda › Calendario, vista Semana", ag)
            agenda.apply(UiView(calendar = "month"), "calendar"); advance(900)
            shot("agenda-calendario-mes", "Agenda › Calendario, vista Mes", ag)
            full("agenda-calendario-mes-completa", "Agenda › Calendario Mes, completo", ag)
            agenda.apply(null, "reminders"); advance(900)
            shot("agenda-recordatorios", "Agenda › Recordatorios", ag)
            full("agenda-recordatorios-completa", "Agenda › Recordatorios, completo", ag)
            agenda.apply(UiView(tasks = "list"), "tasks"); advance(900)
            shot("agenda-pendientes-lista", "Agenda › Pendientes, lista", ag)
            full("agenda-pendientes-lista-completa", "Agenda › Pendientes, lista completa", ag)
            agenda.apply(UiView(tasks = "board"), "tasks"); advance(900)
            shot("agenda-pendientes-tablero", "Agenda › Pendientes, tablero (Por hacer, En curso, Hecho)", ag)
            agenda.apply(null, "notes"); advance(900)
            shot("agenda-notas", "Agenda › Notas", ag)
            full("agenda-notas-completa", "Agenda › Notas, completo", ag)
        }

        val hojas = "Hojas, tarjetas y avisos"
        step("hojas nuevas") {
            agenda.apply(null, "reminders"); advance(600)
            agenda.create(); advance(800)
            shot("hoja-nuevo-recordatorio", "Hoja «Nuevo recordatorio» (botón +)", hojas)
            agenda.back(); advance(600)
            agenda.apply(UiView(tasks = "list"), "tasks"); advance(600)
            agenda.create(); advance(800)
            shot("hoja-nuevo-pendiente", "Hoja «Nuevo pendiente»", hojas)
            agenda.back(); advance(600)
            agenda.apply(null, "notes"); advance(600)
            agenda.create(); advance(800)
            shot("hoja-nueva-nota", "Hoja «Nueva nota»", hojas)
            agenda.back(); advance(600)
        }
        step("nota abierta") {
            agenda.apply(null, "notes"); advance(600)
            if (tap("Medidas del cuarto")) { advance(800); shot("hoja-nota", "Una nota abierta", hojas); agenda.back(); advance(600) }
        }
        step("recordatorio abierto") {
            agenda.apply(null, "reminders"); advance(600)
            val r = listOf("Llamar a mamá", "Regar las plantas", "Pagar la luz", "Cambiar el filtro del agua")
                .firstOrNull { t -> findText(t)?.let { clickableOf(it).hasOnClickListeners() } == true }
            if (r != null && tap(r)) { advance(800); shot("agenda-recordatorio-acciones", "Recordatorio tocado: sus acciones", hojas); tap(r); advance(600) }
        }
        step("pendiente abierto") {
            agenda.apply(UiView(tasks = "list"), "tasks"); advance(600)
            if (tap("Revisar la tarjeta del variador")) { advance(800); shot("agenda-pendiente-acciones", "Pendiente tocado: sus acciones", hojas); tap("Revisar la tarjeta del variador"); advance(600) }
        }
        step("mover a") {
            agenda.apply(UiView(calendar = "week"), "calendar"); advance(600)
            agenda.apply(UiView(calendar = "day"), "calendar"); advance(800)
            val item = listOf("Probar Aurora en el teléfono", "Revisar la tarjeta del variador", "Llamar a mamá", "Pagar la luz").firstOrNull { findText(it) != null }
            if (item != null) {
                tap(item); advance(800)
                shot("hoja-mover-a", "Hoja «Mover a…» (tocar algo del calendario)", hojas)
                agenda.back(); advance(600)
                hold(item, 560)?.let { release ->
                    shot("tarjeta-detalle", "Tarjeta de detalle (mantener algo del calendario)", hojas)
                    release()
                }
                agenda.back(); advance(400)
            }
        }
        step("aviso deshacer") {
            agenda.say("Se borró: Comprar café") {}
            advance(500)
            shot("aviso-deshacer", "Aviso con «Deshacer»", hojas)
            advance(5000)
        }
        step("pregunta") {
            Ask.show(act, LearnedText.confirmAll(8), "Borrar") {}
            advance(600)
            shot("pregunta-borrar", "Pregunta de confirmación (borrar)", hojas)
            Ask.close(); advance(500)
        }
        step("aviso corto") {
            Notice.show(act, "Copié el chat completo")
            advance(500)
            shot("aviso-corto", "Aviso corto", hojas)
            advance(4500)
        }

        step("lo que sé de ti") {
            page(4)
            waitNet(); advance(1200)
            shot("lo-que-se-de-ti", "Lo que sé de ti", "Lo que sé de ti")
            full("lo-que-se-de-ti-completa", "Lo que sé de ti, completo", "Lo que sé de ti")
        }

        val sin = "Sin conexión"
        step("sin conexión") {
            com.aurora.HubClient.base = "http://127.0.0.1:9"   // nada escucha ahí: como la PC apagada o Tailscale sin conectar
            page(1)
            call("send", "¿Qué tengo mañana?", false)
            com.aurora.AgendaStore.refresh()
            field<TodayPage>("todayPage").refresh()
            realWait(5000); advance(6000)
            shot("chat-sin-conexion", "Chat cuando no llega al hub", sin)
            page(3)
            agenda.apply(UiView(calendar = "day"), "calendar"); advance(900)
            shot("agenda-sin-conexion", "Agenda sin conexión (usa la copia del teléfono)", sin)
            page(2); advance(600)
            shot("hoy-sin-conexion", "Hoy sin conexión (la última copia)", sin)
        }
        saveIndex(theme)
    }

    // ---------------------------------------------------------------- animaciones (de noche, la apariencia de siempre)

    @Test fun animaciones() {
        theme = "noche"
        open(dia = false, firstOfDay = true)
        // la entrada completa empieza en onCreate: se graba desde ya, sin esperar a la red
        val root = field<android.widget.FrameLayout>("root")
        var fit: () -> Unit = {}
        var layer: android.view.View = this.root
        val kids = (0 until root.childCount).map { root.getChildAt(it) }
        println("Raíz al abrir: " + kids.joinToString { "${it.javaClass.simpleName}(${it.width}x${it.height}, a=${it.alpha}, v=${it.visibility}, «${it.contentDescription ?: ""}»)" })
        println("splash_day = " + act.getSharedPreferences("aurora", android.content.Context.MODE_PRIVATE).getString("splash_day", "(nada)"))
        if (kids.none { it.contentDescription?.startsWith("Jean Environment") == true }) {
            // En Robolectric la entrada ya se retiró al terminar de abrir. Se vuelve a poner con el mismo código de la app
            // (Splash.play), en una capa propia encima de todo, y se avisa (con la pila) si algo la quita antes de tiempo.
            System.err.println("La entrada no está en pantalla al abrir; la pongo con el mismo código de la app (Splash.play)")
            act.getSharedPreferences("aurora", android.content.Context.MODE_PRIVATE).edit().remove("splash_day").commit()
            val host = android.widget.FrameLayout(act)
            act.findViewById<android.view.ViewGroup>(android.R.id.content).addView(host,
                android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT))
            host.setOnHierarchyChangeListener(object : android.view.ViewGroup.OnHierarchyChangeListener {
                override fun onChildViewAdded(parent: android.view.View?, child: android.view.View?) {}
                override fun onChildViewRemoved(parent: android.view.View?, child: android.view.View?) {
                    System.err.println("La entrada se retiró (reloj ${android.os.SystemClock.uptimeMillis()} ms):")
                    Throwable().printStackTrace()
                }
            })
            println("Reloj al poner la entrada: ${android.os.SystemClock.uptimeMillis()} ms; animaciones: ${android.animation.ValueAnimator.areAnimatorsEnabled()}")
            com.aurora.Splash(act, com.aurora.Ui(act)).play(host)
            layer = host   // se dibuja la capa de la entrada directamente
            fit = {
                val w = root.rootView.width; val h = root.rootView.height
                host.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY),
                    android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY))
                host.layout(0, 0, w, h)
            }
        }
        record("entrada", "Entrada de la app (primera vez del día)", 4600, during = { t ->
            fit()
            if (t == 200L) println("Capa de la entrada a los 200 ms: " + (act.findViewById<android.view.ViewGroup>(android.R.id.content)
                .let { c -> (0 until c.childCount).map { c.getChildAt(it) }.joinToString { "${it.javaClass.simpleName}(${it.width}x${it.height})" } }))
        }, target = { layer })
        checkPager("Animaciones")
        waitNet(); advance(1500)
        hub.replies["Hola Aurora"] = """{"reply": "Hola, señor.\nHoy tiene tres cosas en la agenda.\nLa primera es la junta de las 12:30.\n¿Quiere que le lea las demás?"}"""
        step("respuesta") {
            hub.thinkMs = 1500
            record("respuesta", "Mensaje enviado, «Pensando» y la respuesta línea por línea", 6000,
                start = { call("send", "Hola Aurora", false) })
            hub.thinkMs = 0
            waitNet(); advance(6000)
        }
        step("esfera") {
            record("esfera-estados", "La esfera: escuchando, pensando, hablando y en reposo", 6000, during = { t ->
                when {
                    t == 0L -> { setField("listening", true); call("showListening", true); call("refreshOrb") }
                    t < 2000 -> call("setLevel", (0.5f + 0.45f * sin(t / 90.0).toFloat()).coerceIn(0f, 1f))
                    t == 2000L -> { setField("listening", false); call("showListening", false); setField("pending", 1); call("refreshOrb") }
                    t == 3500L -> { setField("pending", 0); setField("speaking", true); call("refreshOrb") }
                    t == 5000L -> { setField("speaking", false); call("refreshOrb") }
                }
            })
        }
        step("deslizar") {
            record("deslizar-ventanas", "Deslizar entre ventanas (Chat → Hoy → Agenda)", 1500, start = { pager.goTo(2) }, during = { t ->
                if (t == 750L) pager.goTo(3)
            })
        }
        step("pestañas") {
            record("agenda-pestanas", "Cambiar de pestaña en la Agenda (barra inferior)", 2100, start = {
                agenda.select(AgendaPage.Tab.CALENDAR, animate = false)
            }, during = { t ->
                when (t) { 100L -> agenda.select(AgendaPage.Tab.REMINDERS, fromUser = true); 800L -> agenda.select(AgendaPage.Tab.TASKS, fromUser = true); 1500L -> agenda.select(AgendaPage.Tab.NOTES, fromUser = true) }
            })
        }
        step("hoja") {
            agenda.select(AgendaPage.Tab.REMINDERS, animate = false); advance(600)
            record("hoja", "Abrir y cerrar una hoja", 1400, during = { t ->
                when (t) { 100L -> agenda.create(); 900L -> { agenda.back() } }
            })
        }
        step("aviso") {
            record("aviso-deshacer", "El aviso con «Deshacer» entra y sale", 5200, step = 100, start = { agenda.say("Se borró: Comprar café") {} })
        }
        saveIndex("animaciones")
    }
}
