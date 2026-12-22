package capturas

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import com.aurora.AgendaState
import com.aurora.AgendaStore
import com.aurora.CarVoiceService
import com.aurora.Conversation
import com.aurora.HubClient
import com.aurora.MainActivity
import com.aurora.Palette
import org.json.JSONArray
import org.json.JSONObject
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.time.LocalDate

/**
 * Lo que comparten las capturas: abre Aurora contra el [HubFalso], la mueve como lo haría una persona (o como lo hace el
 * hub con «show»/«ui») y guarda lo que se ve, píxel por píxel, con el dibujo real de Android (Robolectric, modo NATIVE).
 *
 * El reloj de la pantalla es de mentira: avanza solo cuando [advance] lo pide, así cada animación se puede fotografiar
 * cuadro por cuadro. La red sí es real (hilos de HubClient contra 127.0.0.1), por eso [waitNet] espera con el reloj real.
 */
open class Camara {
    lateinit var hub: HubFalso
    lateinit var act: MainActivity
    /** «noche» (la apariencia Aurora boreal, la de siempre) o «dia» (Como el teléfono, con el teléfono en modo claro). */
    var theme = "noche"
    private val entries = JSONArray()
    val out = File(System.getProperty("capturas.dir") ?: "build/capturas")
    private val looper get() = shadowOf(Looper.getMainLooper())

    // ---------------------------------------------------------------- abrir

    /** Deja los objetos compartidos como recién instalada la app (Robolectric reusa la misma JVM entre pruebas). */
    private fun reset() {
        fun set(owner: Class<*>, name: String, value: Any?) {
            runCatching { owner.getDeclaredField(name).apply { isAccessible = true }.set(null, value) }
                .onFailure { System.err.println("No pude reiniciar ${owner.simpleName}.$name: ${it.message}") }
        }
        fun clear(owner: Class<*>, name: String) {
            runCatching { (owner.getDeclaredField(name).apply { isAccessible = true }.get(null) as MutableCollection<*>).clear() }
                .onFailure { System.err.println("No pude vaciar ${owner.simpleName}.$name: ${it.message}") }
        }
        val store = AgendaStore::class.java
        set(store, "app", null)
        clear(store, "local")
        clear(store, "listeners")
        set(store, "server", AgendaState())
        set(store, "state", AgendaState())
        set(store, "online", true)
        set(store, "started", 0)
        set(store, "applied", 0)
        val conv = Conversation::class.java
        clear(conv, "items")
        set(conv, "added", 0)
        CarVoiceService.running = false
    }

    fun open(dia: Boolean, firstOfDay: Boolean = false) {
        reset()
        theme = if (dia) "dia" else "noche"
        hub = HubFalso()
        HubClient.base = hub.base
        HubClient.token = "muestra"
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CALENDAR,
            Manifest.permission.WRITE_CALENDAR, Manifest.permission.POST_NOTIFICATIONS)
        app.getSharedPreferences("aurora", Context.MODE_PRIVATE).edit().apply {
            putString("look", if (dia) "phone" else "aurora")
            if (firstOfDay) remove("splash_day") else putString("splash_day", LocalDate.now().toString())
        }.commit()
        RuntimeEnvironment.setQualifiers(if (dia) "+notnight" else "+night")
        act = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    }

    fun close() {
        runCatching { act.finish(); looper.idle() }
        hub.stop()
    }

    // ---------------------------------------------------------------- tiempo

    /** Avanza el reloj de la pantalla [ms] en cuadros de 16 ms (corre animaciones y lo programado). */
    fun advance(ms: Long) {
        var t = 0L
        while (t < ms) {
            val s = minOf(16L, ms - t)
            looper.idleFor(Duration.ofMillis(s))
            t += s
        }
    }

    /** Espera (en tiempo real) a que la app termine de hablar con el hub y pinte lo que llegó. No mueve el reloj de la pantalla. */
    fun waitNet(maxMs: Long = 20000, quietMs: Long = 500) {
        val end = System.nanoTime() + maxMs * 1_000_000
        var quiet = System.nanoTime()
        while (System.nanoTime() < end) {
            looper.idle()
            Thread.sleep(15)
            if (!hub.idle) quiet = System.nanoTime()
            else if (System.nanoTime() - quiet > quietMs * 1_000_000) break
        }
        looper.idle()
    }

    /** Espera en tiempo real sin tocar el reloj de la pantalla (p. ej. una conexión rechazada y su reintento). */
    fun realWait(ms: Long) {
        val end = System.nanoTime() + ms * 1_000_000
        while (System.nanoTime() < end) { looper.idle(); Thread.sleep(20) }
        looper.idle()
    }

    // ---------------------------------------------------------------- tocar la app como una persona

    @Suppress("UNCHECKED_CAST")
    fun <T> field(name: String): T = MainActivity::class.java.getDeclaredField(name).let { it.isAccessible = true; it.get(act) as T }

    fun setField(name: String, value: Any?) = MainActivity::class.java.getDeclaredField(name).let { it.isAccessible = true; it.set(act, value) }

    fun call(name: String, vararg args: Any) {
        val m = MainActivity::class.java.declaredMethods.first { it.name == name && it.parameterCount == args.size }
        m.isAccessible = true
        m.invoke(act, *args)
    }

    val root: View get() = act.window.decorView

    /** Busca solo en lo que se ve en pantalla (las otras ventanas del deslizador también existen, pero fuera de la vista). */
    fun findText(text: String, from: View = root): TextView? {
        if (!from.isShown || !from.getGlobalVisibleRect(android.graphics.Rect())) return null
        if (from is TextView && from.isShown && from.text?.toString()?.contains(text) == true) return from
        if (from is ViewGroup) for (i in 0 until from.childCount) findText(text, from.getChildAt(i))?.let { return it }
        return null
    }

    fun clickableOf(v: View): View {
        var p: View? = v
        while (p != null && !p.hasOnClickListeners()) p = p.parent as? View
        return p ?: v
    }

    fun tap(text: String): Boolean {
        val v = findText(text) ?: return false.also { System.err.println("No encontré «$text» en pantalla") }
        clickableOf(v).performClick()
        return true
    }

    private fun touch(v: View, action: Int, downAt: Long) {
        val loc = IntArray(2)
        v.getLocationInWindow(loc)
        val e = MotionEvent.obtain(downAt, SystemClock.uptimeMillis(), action, loc[0] + v.width / 2f, loc[1] + v.height / 2f, 0)
        root.dispatchTouchEvent(e)
        e.recycle()
    }

    /** Mantiene el dedo sobre [text] [ms] milisegundos; devuelve con qué soltarlo (cancela, para no contar como toque). */
    fun hold(text: String, ms: Long): (() -> Unit)? {
        val v = findText(text) ?: return null.also { System.err.println("No encontré «$text» para mantener") }
        val target = clickableOf(v)
        val t = SystemClock.uptimeMillis()
        touch(target, MotionEvent.ACTION_DOWN, t)
        advance(ms)
        return { touch(target, MotionEvent.ACTION_CANCEL, t); advance(300) }
    }

    // ---------------------------------------------------------------- fotografiar

    private fun write(bmp: Bitmap, rel: String) {
        val f = File(out, rel)
        f.parentFile?.mkdirs()
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun grab(v: View = root): Bitmap {
        looper.idle()
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        return bmp
    }

    /** Lo que se ve en la pantalla completa. [group]: en qué parte del índice va. */
    fun shot(name: String, title: String, group: String) {
        write(grab(), "$theme/$name.png")
        entries.put(JSONObject().put("file", "$theme/$name.png").put("title", title).put("group", group).put("theme", theme).put("kind", "pantalla"))
        println("Captura: $theme/$name.png")
    }

    /**
     * La lista entera aunque no quepa en la pantalla: dibuja el contenido de la ventana desplazable más alta que se vea,
     * sobre el fondo de la app (solo si de verdad no cabe).
     */
    fun full(name: String, title: String, group: String, from: View = root) {
        // 0.27: solo lo que está a la vista. El deslizador tiene todas las ventanas puestas (isShown es cierto aunque estén fuera
        // de la pantalla): antes «hoy-completa» salía con el chat, que era el más grande. Si lo visible cabe entero, se toma igual.
        val visible = scrollables(from).filter { it.isShown && it.getChildAt(0) != null && onScreen(it) }
        val scroll = (visible.filter { it.getChildAt(0).height > it.height + 4 }.ifEmpty { visible })
            .maxByOrNull { it.width * it.height } ?: return
        val child = scroll.getChildAt(0)
        val pad = (16 * act.resources.displayMetrics.density).toInt()
        val bmp = Bitmap.createBitmap(child.width + pad * 2, child.height + pad * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Palette.paper, Palette.dawn)).apply {
            setBounds(0, 0, bmp.width, bmp.height); draw(canvas)
        }
        canvas.translate(pad.toFloat(), pad.toFloat())
        child.draw(canvas)
        write(bmp, "$theme/$name.png")
        entries.put(JSONObject().put("file", "$theme/$name.png").put("title", title).put("group", group).put("theme", theme).put("kind", "completa"))
        println("Captura completa: $theme/$name.png")
    }

    /** ¿Se ve al menos la mitad de su ancho en la pantalla? (una ventana vecina del deslizador no) */
    private fun onScreen(v: View): Boolean {
        val r = android.graphics.Rect()
        return v.getGlobalVisibleRect(r) && r.width() * 2 >= v.width && r.left < root.width && r.right > 0
    }

    private fun scrollables(v: View): List<ScrollView> {
        val list = mutableListOf<ScrollView>()
        if (v is ScrollView) list.add(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) list.addAll(scrollables(v.getChildAt(i)))
        return list
    }

    // ---------------------------------------------------------------- animaciones

    /**
     * Graba [ms] milisegundos, un cuadro cada [step] ms, a la mitad del tamaño (para que el GIF no pese tanto).
     * [during] corre antes de cada cuadro con el tiempo transcurrido (para mover algo a mano, p. ej. el nivel de la voz).
     */
    fun record(name: String, title: String, ms: Long, step: Long = 50, start: () -> Unit = {}, during: (Long) -> Unit = {},
               target: () -> View = { root }) {
        val dir = "animaciones/$name"
        File(out, dir).deleteRecursively()
        start()
        var t = 0L
        var n = 0
        while (t <= ms) {
            during(t)
            val full = grab(target())
            val small = Bitmap.createScaledBitmap(full, full.width / 2, full.height / 2, true)
            write(small, "$dir/f%04d.png".format(n++))
            full.recycle(); small.recycle()
            advance(step)
            t += step
        }
        entries.put(JSONObject().put("file", "$dir.gif").put("title", title).put("group", "Animaciones").put("theme", theme)
            .put("kind", "animacion").put("frames", n).put("step_ms", step))
        println("Animación: $dir ($n cuadros)")
    }

    /** El índice de esta prueba (lo junta capturas/indice.py en README.md e index.html). */
    fun saveIndex(name: String) {
        val f = File(out, "indices/$name.json")
        f.parentFile?.mkdirs()
        f.writeText(entries.toString(2))
    }
}
