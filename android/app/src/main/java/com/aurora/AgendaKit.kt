package com.aurora

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.hypot

/** Las curvas de toda la app (0.24.1): la Agenda, el chat, las listas y Conexiones se mueven igual. */
object Motion {
    val ease = PathInterpolator(.23f, 1f, .32f, 1f)
    val spring = PathInterpolator(.34f, 1.45f, .64f, 1f)
    val barSpring = PathInterpolator(.34f, 1.3f, .64f, 1f)
}

/**
 * Piezas de la agenda nueva (0.24), con la forma y el movimiento del prototipo: radios 16/12/24, anillo de 1 dp en vez de
 * borde, franja de color de 4 dp, y animaciones cortas (menos de 300 ms) que se apagan con «reducir movimiento».
 */
class Kit(val act: Activity, val ui: Ui) {
    val ease = Motion.ease
    val spring = Motion.spring
    val barSpring = Motion.barSpring
    private val heights = WeakHashMap<View, ValueAnimator>()   // el desplegar en curso de cada vista (para interrumpirlo)
    private val halos = WeakHashMap<View, android.graphics.drawable.Drawable?>()

    /** «Reducir movimiento» (escala de animación en 0): se aplica el estado final sin animar. */
    val still get() = !ValueAnimator.areAnimatorsEnabled() ||
        runCatching { Settings.Global.getFloat(act.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)

    fun dp(v: Int) = ui.dp(v)

    /** Color de cada tipo (sección 4.1): recordatorio lila, pendiente menta, vencido rosa. */
    fun color(t: Tone) = when (t) { Tone.OVERDUE -> Palette.rose; Tone.REMINDER -> Palette.lilac; Tone.TASK -> Palette.mint; Tone.EVENT -> Palette.peach }

    /** Superficie con anillo de 1 dp (tinta al 7 %) y sin borde duro. */
    fun surface(radius: Int, color: Int = Palette.surface, topOnly: Boolean = false) = GradientDrawable().apply {
        setColor(color)
        val r = dp(radius).toFloat()
        cornerRadii = if (topOnly) floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) else floatArrayOf(r, r, r, r, r, r, r, r)
        setStroke(dp(1), Palette.alpha(Palette.ink, 18))
    }

    fun tinted(t: Tone, radius: Int = 12, strong: Boolean = false) = surface(radius, Palette.tint(color(t), if (strong) 0.34f else 0.24f))

    fun text(t: CharSequence, size: Float = 15f, color: Int = Palette.ink, bold: Boolean = false, lines: Int = 0) = TextView(act).apply {
        text = t; textSize = size; setTextColor(color)
        if (bold) typeface = ui.medium
        if (lines > 0) { maxLines = lines; ellipsize = TextUtils.TruncateAt.END }
        isFontFeatureSettingsNumeric()
    }

    private fun TextView.isFontFeatureSettingsNumeric() { fontFeatureSettings = "tnum" }   // cifras tabulares: horas y conteos no saltan

    fun title(t: String) = TextView(act).apply { text = t; textSize = 26f; typeface = ui.serif; setTextColor(Palette.ink) }

    /** Subtítulo de grupo: 12 sp, mayúsculas, espaciado 0.04 em; TalkBack lo anuncia como encabezado. */
    fun groupHead(t: String, count: Int? = null, color: Int = Palette.mist) = TextView(act).apply {
        text = (if (count == null) t else "$t · $count").uppercase()
        textSize = 12f; letterSpacing = 0.04f; typeface = ui.medium; setTextColor(color)
        setPadding(dp(4), dp(18), 0, dp(6))
        if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
    }

    fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT, top: Int = 0, weight: Float = 0f) =
        LinearLayout.LayoutParams(w, h, weight).apply { topMargin = dp(top) }

    fun column() = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
    fun row() = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

    /** Botón pequeño (acciones de fila, chips). [main]: el principal, en tinta; [bad]: borrar, en rojo. */
    fun action(label: String, main: Boolean = false, bad: Boolean = false, onClick: () -> Unit) = TextView(act).apply {
        text = label; textSize = 14f; typeface = ui.medium; gravity = Gravity.CENTER
        setTextColor(when { main -> Palette.onInk; bad -> Palette.badText; else -> Palette.ink })
        background = when { main -> ui.fill(Palette.ink, 12); bad -> surface(12, Palette.tint(Palette.rose, 0.18f)); else -> surface(12) }
        setPadding(dp(14), 0, dp(14), 0)
        minimumHeight = dp(48); minHeight = dp(48)
        press(this)
        setOnClickListener { onClick() }
    }

    fun chip(label: String, on: Boolean, bad: Boolean = false, onClick: () -> Unit) = TextView(act).apply {
        text = label; textSize = 14f; gravity = Gravity.CENTER
        setPadding(dp(14), 0, dp(14), 0)
        minHeight = dp(48)
        if (bad && !on) { setTextColor(Palette.badText); background = surface(12, Palette.tint(Palette.rose, 0.18f)); contentDescription = label }
        else paintChip(this, label, on)
        press(this)
        setOnClickListener { onClick() }
    }

    /** Pinta un chip como elegido o no (también cuando cambia sin rehacerlo, p. ej. al desplazar el tablero). */
    fun paintChip(v: TextView, label: String, on: Boolean) {
        v.setTextColor(if (on) Palette.onAccent else Palette.ink)
        v.background = if (on) ui.fill(Palette.lilac, 12) else surface(12)
        v.isSelected = on
        v.contentDescription = label + if (on) ", elegido" else ""
    }

    /** Segmentado (Día/Semana/Mes, Lista/Tablero): radio 14 con botones internos de 11. */
    fun segmented(options: List<String>, selected: Int, onPick: (Int) -> Unit) = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        background = surface(14, Palette.tint(Palette.lilac, 0.12f))
        setPadding(dp(3), dp(3), dp(3), dp(3))
        options.forEachIndexed { i, o ->
            addView(TextView(act).apply {
                text = o; textSize = 14f; gravity = Gravity.CENTER; typeface = if (i == selected) ui.medium else null
                setTextColor(Palette.ink)
                background = if (i == selected) surface(11) else null
                minHeight = dp(48)
                isSelected = i == selected
                contentDescription = o + if (i == selected) ", elegido" else ""
                press(this)
                setOnClickListener { if (i != selected) onPick(i) }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    /** Franja de color del tipo, a la izquierda, dentro del radio. */
    fun stripe(color: Int) = View(act).apply {
        background = GradientDrawable().apply { setColor(color); cornerRadius = dp(2).toFloat() }
        layoutParams = LinearLayout.LayoutParams(dp(4), ViewGroup.LayoutParams.MATCH_PARENT).apply { rightMargin = dp(10) }
    }

    // ---------------------------------------------------------------- movimiento

    /** Presionar: escala a .97. No consume el toque (el clic, el arrastre y el deslizar siguen igual). */
    @SuppressLint("ClickableViewAccessibility")
    fun press(v: View, target: View = v) {
        v.setOnTouchListener { _, e ->
            if (!still) when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> target.animate().scaleX(.97f).scaleY(.97f).setStartDelay(0).setDuration(90).setInterpolator(ease).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> target.animate().scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(160).setInterpolator(ease).start()
            }
            false
        }
    }

    /** Entrada de ventana: desliza 20 dp y aparece (240 ms). */
    fun enter(v: View, dir: Int) {
        if (still) return
        v.alpha = 0f; v.translationX = dp(20) * dir.toFloat()
        v.animate().alpha(1f).translationX(0f).setStartDelay(0).setDuration(240).setInterpolator(ease).start()
    }

    /** Escalonado: hasta 10 elementos, 28 ms entre uno y otro (260 ms cada uno); el resto entra junto. */
    fun stagger(views: List<View>) {
        if (still) return
        views.forEachIndexed { i, v ->
            v.alpha = 0f; v.translationY = dp(8).toFloat()
            v.animate().alpha(1f).translationY(0f).setStartDelay(minOf(i, 10) * 28L).setDuration(260).setInterpolator(ease)
                .withEndAction { v.animate().setStartDelay(0) }.start()
        }
    }

    /** «Pop» al crear o soltar: de .9 a 1 con opacidad .4 a 1, con rebote ligero (300 ms). */
    fun pop(v: View) {
        if (still) return
        v.scaleX = .9f; v.scaleY = .9f; v.alpha = .4f
        v.animate().scaleX(1f).scaleY(1f).alpha(1f).setStartDelay(0).setDuration(300).setInterpolator(spring).start()
    }

    /** Halo menta de 1.2 s alrededor de lo que Aurora acaba de agregar o cambiar. */
    fun halo(v: View) {
        if (!halos.containsKey(v)) halos[v] = v.foreground
        val r = (v.background as? GradientDrawable)?.cornerRadius?.takeIf { it > 0f } ?: dp(12).toFloat()
        val mine = GradientDrawable().apply { cornerRadius = r; setStroke(dp(2), Palette.mint); setColor(Palette.alpha(Palette.mint, 40)) }
        v.foreground = mine
        v.postDelayed({ if (v.foreground === mine) { v.foreground = halos[v]; halos.remove(v) } }, 1200)
    }

    /** Se encoge y desaparece (borrado). */
    fun vanish(v: View, done: () -> Unit = {}) {
        if (still || v.height == 0) { done(); return }
        val h = v.height
        v.animate().alpha(0f).translationX(dp(40).toFloat()).setStartDelay(0).setDuration(220).setInterpolator(ease).withEndAction {
            ValueAnimator.ofInt(h, 0).apply {
                duration = 200; interpolator = ease
                addUpdateListener { v.layoutParams = v.layoutParams.apply { height = it.animatedValue as Int }; v.requestLayout() }
                addListener(object : AnimatorListenerAdapter() { override fun onAnimationEnd(a: Animator) = done() })
                start()
            }
        }.start()
    }

    /** Desplegar o plegar (acciones de una fila, paneles): se anima la altura (240 ms). */
    fun expand(v: View, open: Boolean) {
        val running = heights.remove(v)?.also { it.removeAllListeners(); it.cancel() }
        if (still) { v.visibility = if (open) View.VISIBLE else View.GONE; v.layoutParams = v.layoutParams.apply { height = ViewGroup.LayoutParams.WRAP_CONTENT }; return }
        // si iba a medias, parte de la altura que tiene ahora (se puede interrumpir con otro toque)
        val from = if (v.visibility == View.VISIBLE) v.height else 0
        if (open) {
            v.measure(View.MeasureSpec.makeMeasureSpec((v.parent as? View)?.width?.takeIf { it > 0 } ?: act.resources.displayMetrics.widthPixels, View.MeasureSpec.AT_MOST),
                      View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            val target = v.measuredHeight
            if (running == null && v.visibility == View.VISIBLE) return
            v.layoutParams = v.layoutParams.apply { height = from }
            v.visibility = View.VISIBLE
            heights[v] = ValueAnimator.ofInt(from, target).apply {
                duration = 240; interpolator = ease
                addUpdateListener { v.layoutParams = v.layoutParams.apply { height = it.animatedValue as Int }; v.requestLayout() }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: Animator) { heights.remove(v); v.layoutParams = v.layoutParams.apply { height = ViewGroup.LayoutParams.WRAP_CONTENT } }
                })
                start()
            }
        } else {
            if (v.visibility != View.VISIBLE) return
            heights[v] = ValueAnimator.ofInt(from, 0).apply {
                duration = 200; interpolator = ease
                addUpdateListener { v.layoutParams = v.layoutParams.apply { height = it.animatedValue as Int }; v.requestLayout() }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: Animator) { heights.remove(v); v.visibility = View.GONE; v.layoutParams = v.layoutParams.apply { height = ViewGroup.LayoutParams.WRAP_CONTENT } }
                })
                start()
            }
        }
    }

    fun buzz() = Haptics.play(act, Haptics.Kind.TAP)
}

/** Casilla grande (48 dp) que dibuja su palomita (260 ms, el trazo empieza 60 ms después). */
class CheckView(ctx: Context, private val kit: Kit) : View(ctx) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = kit.dp(2).toFloat() }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = kit.dp(2).toFloat() * 1.2f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private var drawn = 0f
    private var anim: ValueAnimator? = null
    var checked = false
        private set

    fun set(on: Boolean, animate: Boolean) {
        checked = on
        anim?.cancel(); anim = null
        if (!animate || kit.still) { drawn = if (on) 1f else 0f; invalidate(); return }
        anim = ValueAnimator.ofFloat(drawn, if (on) 1f else 0f).apply {
            startDelay = 60; duration = 260; interpolator = kit.ease
            addUpdateListener { drawn = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(kit.dp(48), kit.dp(48))

    override fun onDraw(c: Canvas) {
        val r = kit.dp(11).toFloat(); val cx = width / 2f; val cy = height / 2f
        val box = RectF(cx - r, cy - r, cx + r, cy + r)
        ring.color = if (checked) Palette.mint else Palette.mist
        if (drawn > 0f) { fill.color = Palette.alpha(Palette.mint, (255 * drawn).toInt()); c.drawRoundRect(box, kit.dp(6).toFloat(), kit.dp(6).toFloat(), fill) }
        c.drawRoundRect(box, kit.dp(6).toFloat(), kit.dp(6).toFloat(), ring)
        if (drawn <= 0f) return
        mark.color = Palette.onAccent
        val p = Path()
        val a = floatArrayOf(cx - r * .5f, cy + r * .05f); val b = floatArrayOf(cx - r * .12f, cy + r * .42f); val d = floatArrayOf(cx + r * .55f, cy - r * .4f)
        p.moveTo(a[0], a[1])
        val first = .4f
        if (drawn < first) p.lineTo(a[0] + (b[0] - a[0]) * drawn / first, a[1] + (b[1] - a[1]) * drawn / first)
        else { p.lineTo(b[0], b[1]); val t = (drawn - first) / (1 - first); p.lineTo(b[0] + (d[0] - b[0]) * t, b[1] + (d[1] - b[1]) * t) }
        c.drawPath(p, mark)
    }
}

/** Anillo de progreso del día (700 ms con 150 ms de retraso, solo al entrar a la Lista). */
class RingView(ctx: Context, private val kit: Kit) : View(ctx) {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = kit.dp(6).toFloat() }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = kit.dp(6).toFloat(); strokeCap = Paint.Cap.ROUND }
    private var shown = 0f

    fun set(p: Float, animate: Boolean) {
        if (!animate || kit.still) { shown = p; invalidate(); return }
        shown = 0f
        ValueAnimator.ofFloat(0f, p).apply {
            startDelay = 150; duration = 700; interpolator = kit.ease
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(kit.dp(56), kit.dp(56))

    override fun onDraw(c: Canvas) {
        val pad = kit.dp(4).toFloat()
        val box = RectF(pad, pad, width - pad, height - pad)
        track.color = Palette.tint(Palette.mint, 0.3f)
        arc.color = Palette.mint
        c.drawArc(box, 0f, 360f, false, track)
        if (shown > 0f) c.drawArc(box, -90f, 360f * shown, false, arc)
    }
}

/** Íconos de la barra inferior, dibujados (sin archivos de imagen). */
class TabIcon(ctx: Context, private val kit: Kit, private val kind: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    var on = false
        set(v) { field = v; invalidate() }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(kit.dp(24), kit.dp(24))

    override fun onDraw(c: Canvas) {
        val u = width / 24f
        p.strokeWidth = 1.8f * u
        p.color = if (on) Palette.lilacInk else Palette.mist
        when (kind) {
            0 -> { c.drawRoundRect(RectF(4 * u, 5 * u, 20 * u, 20 * u), 2.5f * u, 2.5f * u, p); c.drawLine(4 * u, 10 * u, 20 * u, 10 * u, p)
                   c.drawLine(9 * u, 3 * u, 9 * u, 7 * u, p); c.drawLine(15 * u, 3 * u, 15 * u, 7 * u, p) }
            1 -> { val path = Path(); path.moveTo(6 * u, 9 * u); path.cubicTo(6 * u, 2 * u, 18 * u, 2 * u, 18 * u, 9 * u)
                   path.cubicTo(18 * u, 15 * u, 21 * u, 17 * u, 21 * u, 17 * u); path.lineTo(3 * u, 17 * u); path.cubicTo(3 * u, 17 * u, 6 * u, 15 * u, 6 * u, 9 * u)
                   c.drawPath(path, p); c.drawArc(RectF(10 * u, 19 * u, 14 * u, 23 * u), 0f, 180f, false, p) }
            2 -> { c.drawCircle(12 * u, 12 * u, 9 * u, p); val path = Path(); path.moveTo(8 * u, 12.5f * u); path.lineTo(10.7f * u, 15.2f * u); path.lineTo(16 * u, 9.5f * u); c.drawPath(path, p) }
            // 0.27: carrito (Compras)
            3 -> { val path = Path(); path.moveTo(2.5f * u, 4 * u); path.lineTo(5.5f * u, 4 * u); path.lineTo(8 * u, 15 * u); path.lineTo(18.5f * u, 15 * u)
                   path.lineTo(20.5f * u, 7.5f * u); path.lineTo(6.3f * u, 7.5f * u); c.drawPath(path, p)
                   c.drawCircle(9.5f * u, 19 * u, 1.4f * u, p); c.drawCircle(17 * u, 19 * u, 1.4f * u, p) }
            else -> { val path = Path(); path.moveTo(5 * u, 4 * u); path.lineTo(19 * u, 4 * u); path.lineTo(19 * u, 15 * u); path.lineTo(14 * u, 20 * u); path.lineTo(5 * u, 20 * u); path.close()
                      c.drawPath(path, p); c.drawLine(8.5f * u, 9 * u, 15.5f * u, 9 * u, p); c.drawLine(8.5f * u, 12.5f * u, 12.5f * u, 12.5f * u, p) }
        }
    }
}

/**
 * Fila que se desliza: a la derecha marca hecho, a la izquierda borra (umbral 90 dp, con el fondo menta o rosa detrás).
 * Para no pelear con el deslizador de ventanas: al tocarla se queda con el gesto y lo suelta si el dedo va más vertical
 * que horizontal (así la lista sigue desplazándose). Un toque que empieza cerca del borde de la pantalla (56 dp) no se toma:
 * ese es para cambiar de ventana. Siempre hay alternativa por toque (abrir la fila y elegir).
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class SwipeRow(ctx: Context, private val kit: Kit, val front: View, private val onRight: (() -> Unit)?, private val onLeft: (() -> Unit)?,
               rightLabel: String = "Hecho", leftLabel: String = "Borrar") : FrameLayout(ctx) {
    private val back = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; visibility = View.INVISIBLE
        setPadding(kit.dp(18), 0, kit.dp(18), 0)
    }
    private val leftText = kit.text(rightLabel, 14f, Palette.onAccent, bold = true)
    private val rightText = kit.text(leftLabel, 14f, Palette.onAccent, bold = true).apply { gravity = Gravity.END }
    private var downX = 0f; private var downY = 0f; private var swiping = false; private var tracking = false
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    // 0.24.2: 56 dp desde la orilla de la pantalla (antes 24, que quedaba casi todo en el margen de la app o en el gesto
    // «Atrás» del sistema): un deslizamiento que empieza ahí cambia de ventana en lugar de mover la fila
    private val edge = kit.dp(56)
    private val doneBack = kit.surface(12, Palette.mint)
    private val deleteBack = kit.surface(12, Palette.rose)

    init {
        back.addView(leftText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        back.addView(rightText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(back, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(front, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (onRight == null && onLeft == null) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX; downY = e.rawY; swiping = false
                val w = resources.displayMetrics.widthPixels
                tracking = e.rawX > edge && e.rawX < w - edge
                if (tracking) parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> if (tracking && !swiping) {
                val dx = e.rawX - downX; val dy = e.rawY - downY
                if (abs(dy) > slop && abs(dy) > abs(dx)) { tracking = false; parent?.requestDisallowInterceptTouchEvent(false) }
                else if (abs(dx) > slop && abs(dx) > abs(dy) * 1.4f) { swiping = true; return true }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
        }
        return false
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!swiping) return super.onTouchEvent(e)
        val dx = e.rawX - downX
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val allowed = if (dx > 0 && onRight == null || dx < 0 && onLeft == null) 0f else dx
                front.translationX = allowed
                back.visibility = View.VISIBLE
                val bg = if (allowed >= 0) doneBack else deleteBack
                if (back.background !== bg) back.background = bg
                leftText.visibility = if (allowed > 0) View.VISIBLE else View.INVISIBLE
                rightText.visibility = if (allowed < 0) View.VISIBLE else View.INVISIBLE
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                swiping = false
                val limit = kit.dp(90)
                val action = when { e.actionMasked == MotionEvent.ACTION_CANCEL -> null; dx > limit -> onRight; dx < -limit -> onLeft; else -> null }
                if (action != null) {
                    kit.buzz()
                    front.animate().translationX(if (dx > 0) width * 1.1f else -width * 1.1f).setDuration(180).setInterpolator(kit.ease).withEndAction { action() }.start()
                } else front.animate().translationX(0f).setDuration(260).setInterpolator(kit.ease).withEndAction { back.visibility = View.INVISIBLE }.start()
            }
        }
        return true
    }
}

/**
 * Mantener pulsado: escala hacia .96 mientras espera; al cumplirse llama [onHold]; si luego el dedo se mueve más de 8 dp,
 * empieza el arrastre ([onDrag] con la posición en pantalla) y al soltar [onDrop]. Antes de cumplirse, un movimiento suelta
 * el gesto para que la lista se desplace. Un toque corto es un clic normal.
 */
@SuppressLint("ClickableViewAccessibility")
class Hold(private val kit: Kit, private val delay: Long, private val onHold: (View) -> Unit, private val onRelease: () -> Unit = {},
           private val onDrag: ((View, Float, Float) -> Unit)? = null, private val onMove: (Float, Float) -> Unit = { _, _ -> },
           private val onDrop: (Float, Float, Boolean) -> Unit = { _, _, _ -> }) : View.OnTouchListener {
    private val handler = Handler(Looper.getMainLooper())
    private var x = 0f; private var y = 0f
    private var held = false; private var dragging = false
    private var pending: Runnable? = null

    fun attach(v: View) = v.setOnTouchListener(this)

    override fun onTouch(v: View, e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x = e.rawX; y = e.rawY; held = false; dragging = false
                if (!kit.still) v.animate().scaleX(.96f).scaleY(.96f).setStartDelay(0).setDuration(delay).setInterpolator(kit.ease).start()
                pending = Runnable {
                    held = true
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    Haptics.play(v.context, Haptics.Kind.TAP)
                    onHold(v)
                }.also { handler.postDelayed(it, delay) }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dist = hypot(e.rawX - x, e.rawY - y)
                if (!held) {
                    if (dist > kit.dp(10)) { cancel(v); v.parent?.requestDisallowInterceptTouchEvent(false); return false }
                } else if (!dragging && onDrag != null && dist > kit.dp(8)) {
                    dragging = true
                    onRelease()
                    onDrag.invoke(v, e.rawX, e.rawY)
                } else if (dragging) onMove(e.rawX, e.rawY)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasHeld = held; val wasDragging = dragging
                cancel(v)
                v.parent?.requestDisallowInterceptTouchEvent(false)
                when {
                    wasDragging -> onDrop(e.rawX, e.rawY, e.actionMasked == MotionEvent.ACTION_UP)
                    wasHeld -> onRelease()
                    e.actionMasked == MotionEvent.ACTION_UP && hypot(e.rawX - x, e.rawY - y) < kit.dp(10) -> v.performClick()
                }
                return true
            }
        }
        return false
    }

    private fun cancel(v: View) {
        pending?.let { handler.removeCallbacks(it) }
        pending = null
        held = false; dragging = false
        v.animate().scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(120).start()
    }
}

/** Acción de accesibilidad con nombre (TalkBack): la alternativa al gesto. */
fun View.accessAction(id: Int, label: String, run: () -> Unit) {
    val prev = accessibilityDelegate
    accessibilityDelegate = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            (prev ?: View.AccessibilityDelegate()).onInitializeAccessibilityNodeInfo(host, info)
            info.addAction(AccessibilityNodeInfo.AccessibilityAction(id, label))
        }

        override fun performAccessibilityAction(host: View, action: Int, args: android.os.Bundle?): Boolean =
            if (action == id) { run(); true } else (prev ?: View.AccessibilityDelegate()).performAccessibilityAction(host, action, args)
    }
}
