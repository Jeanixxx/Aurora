package com.aurora

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.View
import kotlin.math.PI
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
