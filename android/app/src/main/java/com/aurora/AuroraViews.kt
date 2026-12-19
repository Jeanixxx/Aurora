package com.aurora

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.ScrollView
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/*
 * Vistas dibujadas a mano para Aurora. Todo el movimiento se calcula con el reloj del cuadro
 * (no con animadores sueltos), y se detiene solo si el usuario desactivó las animaciones del sistema.
 */

private val TAU = (2.0 * PI).toFloat()
private val TEAL = Palette.mint
private val VIOLET = Palette.lilac
private val PINK = Palette.rose
private val GREEN = Palette.ok
private val AMBER = Palette.warn
private val RED = Palette.bad

/** Tiempo transcurrido entre cuadros, con tope para que un salto largo no dispare la animación. */
private class FrameClock {
    private var last = 0L
    fun reset() { last = 0L }
    fun dt(): Float {
        val now = System.nanoTime()
        val d = if (last == 0L) 0f else min(0.05f, (now - last) / 1_000_000_000f)
        last = now
        return d
    }
}

enum class OrbState { IDLE, LISTENING, THINKING, SPEAKING }

/**
 * La "aurora": tres cortinas de luz dentro de un cristal circular.
 * Reposo: respira despacio. Escuchando: las cortinas siguen el volumen de tu voz y salen ondas.
 * Pensando: gira un arco alrededor. Hablando: las cortinas laten con un ritmo propio.
 */
class AuroraOrb(context: Context) : View(context) {
    var state: OrbState = OrbState.IDLE
        set(v) { field = v; invalidate() }

    /** Volumen de entrada, 0..1 (lo actualiza quien escucha el micrófono). */
    var level: Float = 0f

    private val d = resources.displayMetrics.density
    private val clock = FrameClock()
    private var amp = 0f
    private var phase = 0f
    private var spin = 0f
    private var cx = 0f
    private var cy = 0f
    private var r = 0f
    private val colors = intArrayOf(TEAL, VIOLET, PINK)
    private val clip = Path()
    private val wave = Path()
    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Palette.alpha(Palette.lilac, 110) }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val ribbons = Array(3) { Paint(Paint.ANTI_ALIAS_FLAG) }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        cx = w / 2f
        cy = h / 2f
        r = min(w, h) / 2f * 0.74f
        clip.rewind()
        clip.addCircle(cx, cy, r, Path.Direction.CW)
        // perla luminosa: blanca arriba, con un reflejo lila hacia abajo; y un halo suave alrededor
        body.shader = RadialGradient(
            cx, cy - r * 0.35f, r * 1.4f,
            intArrayOf(Palette.orbCore, Palette.alpha(Palette.lilac, 60)),
            null, Shader.TileMode.CLAMP,
        )
        glow.shader = RadialGradient(
            cx, cy, r * 1.34f,
            intArrayOf(Palette.alpha(Palette.lilac, 70), Palette.alpha(Palette.mint, 30), Palette.alpha(Palette.rose, 0)),
            floatArrayOf(0.62f, 0.82f, 1f), Shader.TileMode.CLAMP,
        )
        for (i in 0..2) {
            val base = cy + (i - 1) * r * 0.3f
            ribbons[i].shader = LinearGradient(
                0f, base - r * 0.4f, 0f, base + r * 0.9f,
                intArrayOf(Palette.alpha(colors[i], 210), Palette.alpha(colors[i], 0)),
                null, Shader.TileMode.CLAMP,
            )
        }
        rim.strokeWidth = d
        ring.strokeWidth = 1.5f * d
        arc.strokeWidth = 2.5f * d
        arc.shader = SweepGradient(
            cx, cy,
            intArrayOf(Palette.alpha(TEAL, 0), TEAL, VIOLET, Palette.alpha(VIOLET, 0)),
            floatArrayOf(0f, 0.5f, 0.8f, 1f),
        )
    }

    override fun onDraw(canvas: Canvas) {
        if (r <= 0f) return
        val dt = clock.dt()
        val animate = ValueAnimator.areAnimatorsEnabled()
        val speed = when (state) {
            OrbState.IDLE -> 0.3f
            OrbState.LISTENING -> 0.8f
            OrbState.THINKING -> 1.5f
            OrbState.SPEAKING -> 1.1f
        }
        phase += dt * speed
        spin += dt * (if (state == OrbState.THINKING) 250f else 30f)
        val target = when (state) {
            OrbState.IDLE -> 0.08f
            OrbState.LISTENING -> level
            OrbState.THINKING -> 0.3f
            OrbState.SPEAKING -> 0.45f + 0.3f * sin(phase * 8f) * sin(phase * 3.1f)
        }
        amp += (target - amp) * min(1f, dt * 9f)

        canvas.drawCircle(cx, cy, r * 1.34f * (1f + 0.04f * amp), glow)
        canvas.drawCircle(cx, cy, r, body)
        canvas.save()
        canvas.clipPath(clip)
        val w = r * 2f
        val left = cx - r
        val step = max(4f * d, 3f)
        for (i in 0..2) {
            val base = cy + (i - 1) * r * 0.3f
            val a = r * (0.10f + 0.36f * amp)
            val f = 1.1f + i * 0.45f
            val off = i * 2.1f
            val speedI = 2.2f + i * 0.6f
            wave.rewind()
            wave.moveTo(left, cy + r)
            var x = 0f
            while (x <= w) {
                val t = x / w
                val edge = 0.6f + 0.4f * sin(PI.toFloat() * t)
                val y = base + a * sin(TAU * t * f + phase * speedI + off) * edge
                wave.lineTo(left + x, y)
                x += step
            }
            wave.lineTo(left + w, cy + r)
            wave.close()
            canvas.drawPath(wave, ribbons[i])
        }
        canvas.restore()
        canvas.drawCircle(cx, cy, r, rim)

        if (state == OrbState.THINKING) {
            canvas.save()
            canvas.rotate(spin, cx, cy)
            canvas.drawCircle(cx, cy, r + 5f * d, arc)
            canvas.restore()
        }
        if (state == OrbState.LISTENING || state == OrbState.SPEAKING) {
            for (k in 0..1) {
                val t = (phase * 0.6f + k * 0.5f) % 1f
                ring.color = Palette.alpha(TEAL, ((1f - t) * (0.15f + 0.6f * amp) * 255f).toInt())
                canvas.drawCircle(cx, cy, r * (1.04f + 0.4f * t * (0.5f + amp)), ring)
            }
        }
        // 0.24.1: se pausa cuando no se ve (otra ventana, otra pantalla); wake() la despierta. El dibujo no cambia.
        if (animate) { if (onScreen()) postInvalidateOnAnimation() else paused = true }
    }

    private var paused = false
    private val seen = android.graphics.Rect()
    private fun onScreen() = isShown && getGlobalVisibleRect(seen)

    /** Vuelve a animar si estaba en pausa por no verse. */
    fun wake() { if (paused) { paused = false; clock.reset(); invalidate() } }

    override fun onVisibilityAggregated(isVisible: Boolean) { super.onVisibilityAggregated(isVisible); if (isVisible) wake() }
}

/** Barras de voz que siguen el volumen del micrófono mientras Aurora escucha. */
class VoiceWave(context: Context) : View(context) {
    var level: Float = 0f
    private val n = 30
    private val hs = FloatArray(n)
    private val d = resources.displayMetrics.density
    private val clock = FrameClock()
    private var phase = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        paint.shader = LinearGradient(0f, 0f, w.toFloat(), 0f, intArrayOf(TEAL, VIOLET, PINK), null, Shader.TileMode.CLAMP)
        paint.strokeWidth = max(2f * d, w.toFloat() / n * 0.42f)
    }

    override fun onDraw(canvas: Canvas) {
        val dt = clock.dt()
        phase += dt
        val w = width.toFloat()
        val h = height.toFloat()
        val cy = h / 2f
        val minH = 3f * d
        for (i in 0 until n) {
            val env = sin(PI.toFloat() * (i + 0.5f) / n)
            val shake = 0.55f + 0.45f * abs(sin(phase * 9f + i * 0.7f))
            val target = 0.08f + 0.92f * level * env * shake
            hs[i] += (target - hs[i]) * min(1f, dt * 16f)
            val bar = max(minH, hs[i] * h)
            val x = (i + 0.5f) * w / n
            canvas.drawLine(x, cy - bar / 2f, x, cy + bar / 2f, paint)
        }
        if (ValueAnimator.areAnimatorsEnabled()) postInvalidateOnAnimation()
    }
}

enum class Glyph { MIC, STOP, SEND, NETWORK, CALENDAR, BELL, VOICE }

/** Íconos de trazo dibujados en una cuadrícula de 24 unidades (sin emojis ni fuentes de íconos). */
class GlyphView(context: Context) : View(context) {
    var glyph: Glyph = Glyph.MIC
        set(v) { field = v; invalidate() }
    var tint: Int = Palette.ink
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val iw = width - paddingLeft - paddingRight
        val ih = height - paddingTop - paddingBottom
        val s = min(iw, ih).toFloat()
        if (s <= 0f) return
        canvas.save()
        canvas.translate(paddingLeft + (iw - s) / 2f, paddingTop + (ih - s) / 2f)
        canvas.scale(s / 24f, s / 24f)
        p.color = tint
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.9f
        when (glyph) {
            Glyph.MIC -> {
                rect.set(9f, 2.5f, 15f, 13f)
                canvas.drawRoundRect(rect, 3f, 3f, p)
                rect.set(6f, 5f, 18f, 17f)
                canvas.drawArc(rect, 0f, 180f, false, p)
                canvas.drawLine(12f, 17f, 12f, 21f, p)
            }
            Glyph.STOP -> {
                p.style = Paint.Style.FILL
                rect.set(7f, 7f, 17f, 17f)
                canvas.drawRoundRect(rect, 2.5f, 2.5f, p)
            }
            Glyph.SEND -> {
                canvas.drawLine(12f, 19f, 12f, 5f, p)
                path.rewind()
                path.moveTo(6.5f, 10.5f)
                path.lineTo(12f, 5f)
                path.lineTo(17.5f, 10.5f)
                canvas.drawPath(path, p)
            }
            Glyph.NETWORK -> {
                canvas.drawLine(11f, 8f, 6.6f, 15.2f, p)
                canvas.drawLine(13f, 8f, 17.4f, 15.2f, p)
                canvas.drawLine(8.4f, 18f, 15.6f, 18f, p)
                canvas.drawCircle(12f, 5.6f, 2.4f, p)
                canvas.drawCircle(5.6f, 18f, 2.4f, p)
                canvas.drawCircle(18.4f, 18f, 2.4f, p)
            }
            Glyph.CALENDAR -> {
                rect.set(4f, 6f, 20f, 20f)
                canvas.drawRoundRect(rect, 3f, 3f, p)
                canvas.drawLine(4f, 11f, 20f, 11f, p)
                canvas.drawLine(8.5f, 3.5f, 8.5f, 7.5f, p)
                canvas.drawLine(15.5f, 3.5f, 15.5f, 7.5f, p)
            }
            Glyph.BELL -> {
                path.rewind()
                path.moveTo(6f, 17f)
                path.lineTo(18f, 17f)
                path.lineTo(16.5f, 15f)
                path.lineTo(16.5f, 10f)
                path.cubicTo(16.5f, 5.8f, 7.5f, 5.8f, 7.5f, 10f)
                path.lineTo(7.5f, 15f)
                path.close()
                canvas.drawPath(path, p)
                rect.set(10f, 17.5f, 14f, 21f)
                canvas.drawArc(rect, 0f, 180f, false, p)
            }
            Glyph.VOICE -> {
                path.rewind()
                path.moveTo(4f, 9.5f)
                path.lineTo(8f, 9.5f)
                path.lineTo(13f, 5f)
                path.lineTo(13f, 19f)
                path.lineTo(8f, 14.5f)
                path.lineTo(4f, 14.5f)
                path.close()
                canvas.drawPath(path, p)
                rect.set(10f, 8f, 18f, 16f)
                canvas.drawArc(rect, -50f, 100f, false, p)
                rect.set(9f, 4.5f, 22f, 19.5f)
                canvas.drawArc(rect, -45f, 90f, false, p)
            }
        }
        canvas.restore()
    }
}

enum class DotState { CHECKING, ON, WARN, OFF }

/** Indicador de una conexión: gira mientras comprueba, late suave cuando está conectada. */
class StatusDot(context: Context) : View(context) {
    var state: DotState = DotState.CHECKING
        set(v) {
            if (field == v) return
            field = v
            scaleX = 0.5f
            scaleY = 0.5f
            animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(2.2f)).start()
            invalidate()
        }
    private val d = resources.displayMetrics.density
    private val clock = FrameClock()
    private var phase = 0f
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val dt = clock.dt()
        phase += dt
        val cx = width / 2f
        val cy = height / 2f
        val core = 4.5f * d
        stroke.strokeWidth = 1.6f * d
        when (state) {
            DotState.CHECKING -> {
                stroke.color = Palette.alpha(Palette.mist, 200)
                rect.set(cx - 7f * d, cy - 7f * d, cx + 7f * d, cy + 7f * d)
                canvas.drawArc(rect, phase * 360f * 1.2f, 100f, false, stroke)
            }
            DotState.ON -> {
                fill.color = GREEN
                canvas.drawCircle(cx, cy, core, fill)
                val t = (phase * 0.42f) % 1f
                stroke.color = Palette.alpha(GREEN, ((1f - t) * 140f).toInt())
                canvas.drawCircle(cx, cy, core + t * 5f * d, stroke)
            }
            DotState.WARN -> { fill.color = AMBER; canvas.drawCircle(cx, cy, core, fill) }
            DotState.OFF -> { fill.color = RED; canvas.drawCircle(cx, cy, core, fill) }
        }
        if ((state == DotState.CHECKING || state == DotState.ON) && ValueAnimator.areAnimatorsEnabled()) postInvalidateOnAnimation()
    }
}

enum class MarkState { SENDING, DONE, FAILED }

/** Marca bajo tu mensaje: arco giratorio al enviar; al llegar, la palomita se dibuja trazo a trazo. */
class SendMark(context: Context) : View(context) {
    var state: MarkState = MarkState.SENDING
        set(v) {
            if (field == v) return
            field = v
            if (v == MarkState.SENDING) { progress = 0f; invalidate(); return }
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 280
                addUpdateListener { progress = it.animatedValue as Float; invalidate() }
                start()
            }
            if (!ValueAnimator.areAnimatorsEnabled()) { progress = 1f; invalidate() }
        }
    private var progress = 0f
    private val d = resources.displayMetrics.density
    private val clock = FrameClock()
    private var phase = 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val rect = RectF()
    private val src = Path()
    private val dst = Path()

    override fun onDraw(canvas: Canvas) {
        val dt = clock.dt()
        phase += dt
        val s = min(width, height).toFloat()
        p.strokeWidth = 1.6f * d
        when (state) {
            MarkState.SENDING -> {
                p.color = Palette.alpha(Palette.mist, 190)
                rect.set(s * 0.18f, s * 0.18f, s * 0.82f, s * 0.82f)
                canvas.drawArc(rect, phase * 420f, 110f, false, p)
            }
            MarkState.DONE -> {
                p.color = GREEN
                src.rewind()
                src.moveTo(s * 0.2f, s * 0.54f)
                src.lineTo(s * 0.43f, s * 0.77f)
                src.lineTo(s * 0.82f, s * 0.26f)
                drawPartial(canvas)
            }
            MarkState.FAILED -> {
                p.color = AMBER
                src.rewind()
                src.moveTo(s * 0.26f, s * 0.26f)
                src.lineTo(s * 0.74f, s * 0.74f)
                src.moveTo(s * 0.74f, s * 0.26f)
                src.lineTo(s * 0.26f, s * 0.74f)
                drawPartial(canvas)
            }
        }
        if (state == MarkState.SENDING && ValueAnimator.areAnimatorsEnabled()) postInvalidateOnAnimation()
    }

    private fun drawPartial(canvas: Canvas) {
        val pm = PathMeasure(src, false)
        var remaining = pm.length * progress
        dst.rewind()
        do {
            val len = pm.length
            val take = min(len, remaining)
            if (take > 0f) pm.getSegment(0f, take, dst, true)
            remaining -= len
        } while (pm.nextContour() && remaining > 0f)
        canvas.drawPath(dst, p)
    }
}

/** ScrollView que nunca crece más de [maxPx]; evita que el panel de conexiones tape toda la pantalla. */
class CappedScrollView(context: Context, private val maxPx: Int) : ScrollView(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val mode = MeasureSpec.getMode(heightMeasureSpec)
        val size = MeasureSpec.getSize(heightMeasureSpec)
        val cap = if (mode == MeasureSpec.UNSPECIFIED) maxPx else min(maxPx, size)
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST))
    }
}
