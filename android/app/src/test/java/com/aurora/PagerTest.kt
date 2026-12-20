package com.aurora

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import android.widget.FrameLayout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * El deslizador de ventanas (0.24.2): cada prueba es uno de los fallos que se veían en el teléfono al cambiar de ventana.
 * Pantalla de 400 px de ancho (mdpi), 5 ventanas; el campo de escribir vive en la ventana 1, como el del chat.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-mdpi")
class PagerTest {
    private lateinit var pager: Pager
    private lateinit var field: EditText
    private val seen = mutableListOf<Int>()
    private var downTime = 0L
    private val w get() = pager.width

    private fun build(clickablePages: Boolean = false, chatPage: ((Activity) -> android.view.View)? = null) {
        val act = Robolectric.buildActivity(Activity::class.java).setup().get()
        field = EditText(act)
        val pages = (0 until 5).map { i ->
            if (i == 1 && chatPage != null) chatPage(act)
            else FrameLayout(act).apply {
                isClickable = clickablePages
                if (i == 1) addView(field, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
            }
        }
        pager = Pager(act, pages) { seen.add(it) }
        val holder = FrameLayout(act)
        holder.addView(pager, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 600))
        act.setContentView(holder)
        idle(200)
        // una pasada más de medida, forzada hasta las ventanas (con el Pager de 0.24.1 hacía falta para que tuvieran ancho)
        pager.forceLayout(); pager.getChildAt(0).forceLayout(); holder.requestLayout()
        idle(200)
        assertEquals(400, w)
        assertEquals("las 5 ventanas a lo ancho (ventana 0: ${pager.getChildAt(0).let { r -> (r as ViewGroup).getChildAt(0).width }})",
            5 * w, pager.getChildAt(0).width)
        pager.goTo(1, smooth = false)
        idle(100)
        assertEquals(w, pager.scrollX)
        seen.clear()
    }

    private fun idle(ms: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun touch(action: Int, x: Float) {
        val e = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, 300f, 0)
        pager.dispatchTouchEvent(e)
        e.recycle()
    }

    /** Un dedo de [from] a [to] (px dentro del deslizador) en [ms] milisegundos. */
    private fun drag(from: Float, to: Float, ms: Long, steps: Int = 10) {
        downTime = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, from)
        for (k in 1..steps) {
            idle(ms / steps)
            touch(MotionEvent.ACTION_MOVE, from + (to - from) * k / steps)
        }
        touch(MotionEvent.ACTION_UP, to)
    }

    private fun tap(x: Float) {
        downTime = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, x)
        idle(40)
        touch(MotionEvent.ACTION_UP, x)
    }

    private fun assertAt(page: Int, why: String) {
        idle(1000)
        assertEquals("$why: ventana", page, pager.index)
        assertEquals("$why: entera, no a la mitad (scrollX)", page * w, pager.scrollX)
    }

    @Test fun deslizarNormalCambiaUnaVentanaYAvisaUnaVez() {
        build()
        drag(300f, 100f, 150)
        assertAt(2, "a la izquierda")
        assertEquals(listOf(2), seen)
        drag(100f, 300f, 150)
        assertAt(1, "de regreso")
        drag(200f, 180f, 600)   // 5 %: se queda
        assertAt(1, "deslizamiento corto")
    }

    // el fallo «se queda a la mitad»: al enfocar el campo del chat estando en otra ventana, HorizontalScrollView se movía hacia él
    @Test fun enfocarElCampoDelChatDesdeOtraVentanaNoMueveNada() {
        build()
        pager.goTo(3, smooth = false)
        idle(50)
        field.requestFocus()
        assertAt(3, "con el foco en el chat estando en la Agenda")
    }

    // el teclado que se esconde, el nombre de la ventana que se oculta en la Agenda o el subtítulo cambian la altura
    @Test fun cambiarDeAltoConElFocoEnElChatNoMueveNada() {
        build()
        field.requestFocus()
        pager.isSmoothScrollingEnabled = false   // el movimiento por foco del sistema, si lo hubiera, se vería de inmediato
        for ((page, height) in listOf(2 to 520, 3 to 460, 4 to 600)) {
            pager.goTo(page, smooth = false)
            idle()
            pager.layoutParams.height = height
            pager.requestLayout()
            assertAt(page, "altura $height en la ventana $page")
        }
    }

    // el fallo «me manda a otra ventana»: tocar mientras se desliza medía contra la ventana de destino y regresaba
    @Test fun tocarDuranteLaAnimacionNoRegresa() {
        build()
        pager.goTo(2)
        idle(60)
        tap(200f)
        assertAt(2, "toque durante la animación")
    }

    @Test fun segundoDeslizamientoDuranteLaAnimacionVaALaSiguiente() {
        build()
        pager.goTo(2)
        idle(80)
        drag(300f, 200f, 500)   // un cuarto de pantalla, lento
        assertAt(3, "segundo deslizamiento encima de la animación")
    }

    @Test fun dosGolpesRapidosAvanzanDos() {
        build()
        drag(320f, 120f, 80)
        idle(30)
        drag(320f, 120f, 80)
        assertAt(3, "dos golpes rápidos")
        drag(120f, 320f, 80)
        idle(30)
        drag(120f, 320f, 80)
        idle(30)
        drag(120f, 320f, 80)
        assertAt(0, "tres golpes rápidos de regreso")
    }

    // red de seguridad: si algo la dejó entre dos ventanas y el toque se lo queda un botón, termina de llegar
    @Test fun nuncaSeQuedaEntreDosVentanas() {
        build(clickablePages = true)
        pager.goTo(2, smooth = false)
        idle()
        pager.scrollTo(2 * w - 150, 0)
        tap(200f)
        assertAt(2, "toque sobre un botón con la vista a medias")
    }

    @Test fun talkBackPasaDeUnaVentanaEnteraALaSiguiente() {
        build()
        pager.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null)
        assertAt(2, "TalkBack adelante")
        pager.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null)
        assertAt(1, "TalkBack atrás")
    }

    @Test fun irAUnaVentanaPorCodigoLlegaEntera() {
        build()
        pager.goTo(4)
        idle(100)
        pager.goTo(0)   // cambia de idea a media animación (Aurora vuelve al chat, o tocas un punto)
        assertAt(0, "cambio de destino a media animación")
        assertEquals(listOf(4, 0), seen)
    }

    // «se atonta»: mientras el chat bajaba solo (Aurora escribiendo su respuesta), el ScrollView se quedaba con el dedo
    @Test fun deslizarMientrasElChatVaBajandoCambiaDeVentana() {
        lateinit var chat: ChatLog
        build(chatPage = { act -> ChatLog(act, Ui(act)).also { chat = it }.scroll })
        repeat(30) { chat.addUser("Mensaje número $it, para que el chat sea más alto que la pantalla") }
        idle(1500)
        chat.addUser("Uno más")   // el chat baja hasta el final
        idle(20)                  // la bajada apenas empieza
        drag(300f, 100f, 150)
        assertAt(2, "deslizar mientras el chat baja")
    }
}
