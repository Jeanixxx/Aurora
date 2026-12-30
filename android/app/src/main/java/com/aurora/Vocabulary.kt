package com.aurora

import android.content.Context
import android.os.SystemClock

/** Nombres propios que el dictado debe reconocer: los fijos, tus contactos y tus apps. */
object Vocabulary {
    /** 0.35: con sus apps y lo del trabajo, que Google oía como otra palabra («Duet» no es «duelo»). Se ponen primero: los de más peso. */
    val FIXED = listOf("Aurora", "Duet", "Ábaco", "Eureka", "Filament", "JeanLauncher", "WhatsApp", "Notion")
    private const val LIMIT = 200
    private const val REFRESH_MS = 60 * 60 * 1000L

    @Volatile private var cached = FIXED
    @Volatile private var loadedAt = -REFRESH_MS

    /** Lo último que se leyó; si ya es viejo se vuelve a leer aparte, sin frenar el micrófono. */
    fun words(ctx: Context): List<String> {
        if (SystemClock.elapsedRealtime() - loadedAt >= REFRESH_MS) {
            loadedAt = SystemClock.elapsedRealtime()
            val app = ctx.applicationContext
            Thread {
                val contacts = PhoneActions.contacts(app)
                cached = pick(FIXED, contacts, PhoneActions.apps(app).keys.toList(), LIMIT)
                if (contacts.isEmpty()) loadedAt = -REFRESH_MS   // quizá aún no hay permiso: se reintenta la próxima vez
            }.start()
        }
        return cached
    }

    /** Los fijos y luego uno de cada lista por turno, para que ninguna deje fuera a la otra. Sin Android para probarlo. */
    fun pick(fixed: List<String>, contacts: List<String>, apps: List<String>, limit: Int): List<String> {
        fun usable(names: List<String>) = names.map { it.trim() }.filter { n -> n.length in 2..40 && n.any { it.isLetter() } }
        val (a, b) = usable(contacts) to usable(apps)
        val mixed = (0 until maxOf(a.size, b.size)).flatMap { listOfNotNull(a.getOrNull(it), b.getOrNull(it)) }
        return (fixed + mixed).distinctBy { it.lowercase() }.take(limit)
    }
}
