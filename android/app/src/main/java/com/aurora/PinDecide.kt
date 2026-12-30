package com.aurora

/** Un aparato Bluetooth de sonido. [direccion]: puede venir vacía (Android 8) o medio tapada («XX:XX:XX:XX:12:34»), pero siempre igual. */
data class Audifono(val nombre: String, val direccion: String)

/**
 * 0.35: ¿se desbloquea el teléfono para hacer esta orden? Solo reglas, sin Android: aquí está todo lo que debe cumplirse, y se prueban
 * todas las combinaciones. Quien mira el teléfono y le hace caso es [Desbloqueo]; quien vigila que se vuelva a bloquear, [PinGuardian].
 * Lo que hace y lo que arriesga: docs/pin.md.
 */
object PinDecide {
    /** Lista cerrada: las órdenes que necesitan la pantalla. Llamar ya viene confirmada del hub. */
    val ORDENES = setOf("music", "open_app", "navigate", "call")

    data class Situacion(
        val orden: String,
        val encendido: Boolean,             // la función, en Conexiones, con su PIN guardado
        val intentoSinCerrar: Boolean,      // el PIN se escribió una vez y no abrió (o Aurora se cerró a medias): no se repite
        val bloqueado: Boolean,
        val enLlamada: Boolean,             // suena o hay una llamada: lo escrito caería en su pantalla
        val puedeAbrir: Boolean,            // el permiso «Mostrar sobre otras apps», o Aurora a la vista
        val fijado: Audifono?,              // los suyos, los que estaban puestos al encenderla
        val conectados: List<Audifono>,
        val shizuku: AjustesTelefono.Estado,
    )

    sealed class Que {
        /** La orden se hace como siempre, sin tocar el bloqueo. [porque]: se agrega si la orden falla. */
        data class Sigue(val porque: String? = null) : Que()
        /** Ni se desbloquea ni se hace: se dice esto. */
        data class Detente(val porque: String) : Que()
        /** Se apaga la función, se avisa, y la orden sigue como siempre. */
        data class Apaga(val porque: String) : Que()
        object Desbloquea : Que()
    }

    fun decide(s: Situacion): Que = when {
        s.orden !in ORDENES || !s.encendido -> Que.Sigue()
        s.intentoSinCerrar -> Que.Apaga("La última vez no pude comprobar que tu PIN abriera el teléfono. No lo intento otra vez: escríbelo de nuevo en Conexiones.")
        !s.bloqueado -> Que.Sigue()          // ya lo está usando: tampoco se vuelve a bloquear
        s.enLlamada -> Que.Sigue("no desbloqueo durante una llamada")
        !s.puedeAbrir -> Que.Sigue()         // la orden misma explica qué permiso falta
        s.fijado == null || s.conectados.isEmpty() -> Que.Sigue("no desbloqueé porque tus audífonos no están conectados")
        s.conectados.none { mismo(s.fijado, it) } -> Que.Sigue("no desbloqueé porque los audífonos conectados no son «${s.fijado.nombre}»")
        s.shizuku != AjustesTelefono.Estado.LISTO -> Que.Detente("No pude desbloquear: " + when (s.shizuku) {
            AjustesTelefono.Estado.SIN_SHIZUKU -> "falta instalar Shizuku."
            AjustesTelefono.Estado.SIN_PERMISO -> "falta darle permiso a Aurora en Shizuku."
            else -> "Shizuku está apagado. Hay que encenderlo después de cada reinicio."
        })
        else -> Que.Desbloquea
    }

    /** Mismo nombre y misma dirección. Si al encenderla había dirección, sin ella no se reconoce: el nombre cualquiera lo copia. */
    fun mismo(a: Audifono, b: Audifono) = a.nombre == b.nombre && a.direccion.equals(b.direccion, ignoreCase = true)

    /** Los aparatos distintos: unos mismos audífonos salen dos veces, una para música y otra para llamadas. */
    fun distintos(l: List<Audifono>) = l.distinctBy { it.nombre to it.direccion.uppercase() }

    // ---------------------------------------------------------------- encenderla

    /** Por qué no se puede encender ahora; null si se puede. */
    fun faltaParaEncender(pantallaSegura: Boolean, conectados: List<Audifono>, shizuku: AjustesTelefono.Estado): String? = when {
        !pantallaSegura -> "Tu teléfono no tiene PIN: no hay nada que desbloquear."
        shizuku != AjustesTelefono.Estado.LISTO -> "Primero enciende Shizuku y dale permiso a Aurora."
        distintos(conectados).isEmpty() -> "Conecta primero tus audífonos: solo servirá con ellos."
        distintos(conectados).size > 1 -> "Deja conectados solo tus audífonos: ahora hay ${distintos(conectados).size} aparatos Bluetooth."
        else -> null
    }

    /** Un PIN de Android: solo números, de 4 a 16. Nada más llega nunca a un comando. */
    fun valido(pin: String) = pin.length in 4..16 && pin.all { it in '0'..'9' }

    fun problemaDelPin(uno: String, dos: String): String? = when {
        uno.isEmpty() -> "Escribe tu PIN."
        !valido(uno) -> "Solo sirve con un PIN de 4 a 16 números."
        uno != dos -> "No son iguales. Escríbelo otra vez."
        else -> null
    }

    /** El estado y el texto de la fila en Conexiones. [porque]: por qué se apagó sola. */
    fun fila(encendido: Boolean, fijado: Audifono?, porque: String, shizuku: AjustesTelefono.Estado): Pair<String, String> = when {
        encendido && shizuku != AjustesTelefono.Estado.LISTO -> "warn" to "Encendido, pero Shizuku no está listo"
        encendido -> "on" to "Solo con «${fijado?.nombre.orEmpty()}». Al terminar vuelve a bloquear"
        porque.isNotEmpty() -> "warn" to porque
        else -> "wait" to "Apagado"
    }

    // ---------------------------------------------------------------- qué hay en la pantalla

    /** Cómo está el teléfono en un momento. [enApp]: al frente hay una app que no es Aurora ni la pantalla de inicio. */
    data class Foto(val enApp: Boolean = false, val suena: Boolean = false, val llamada: Boolean = false)

    private val FOCO = Regex("""mCurrentFocus=Window\{\S+ (?:u\d+ )?([^}]+)\}""")

    /** Qué ventana recibe las teclas, según `dumpsys window`; null si no se entiende. */
    fun foco(salida: String?): String? = salida?.let { FOCO.find(it) }?.groupValues?.get(1)?.trim()

    /** ¿Las teclas le llegan a la pantalla de bloqueo? (Android 11 en adelante la dibuja NotificationShade; antes, StatusBar). */
    fun esCandado(foco: String?) = foco == "NotificationShade" || foco == "StatusBar"

    fun esApp(foco: String?, propia: String, inicio: String?): Boolean {
        val paquete = foco?.takeIf { '/' in it }?.substringBefore('/') ?: return false
        return paquete != propia && paquete != inicio
    }

    /** ¿Ya se ve que la orden se hizo, [ms] después de darla? Se espera un poco más de lo justo para no bloquear a medio abrir. */
    fun hecho(orden: String, antes: Foto, ahora: Foto, ms: Long): Boolean = when (orden) {
        "music" -> ahora.suena && ms >= (if (antes.suena) 4000 else 1500)   // si ya sonaba algo, hay que dejar que cambie
        "open_app" -> ahora.enApp && ms >= 1200
        "navigate" -> ahora.enApp && ms >= 6000      // Maps tarda en calcular la ruta; ya arrancada, su voz sigue con la pantalla bloqueada
        "call" -> ahora.llamada && ms >= 800
        else -> true
    }

    /** Cuánto se espera a verlo, a lo mucho. */
    fun tope(orden: String): Long = if (orden == "navigate") 9000 else if (orden == "open_app") 5000 else 8000

    fun sinVer(orden: String) = "la pedí, pero no alcancé a ver que " + when (orden) {
        "music" -> "empezara a sonar"
        "open_app" -> "se abriera"
        "navigate" -> "se abriera el mapa"
        else -> "empezara la llamada"
    }

    /** Agrega una nota a un «ok» con el formato que entiende el hub: «ok, <nota>» y, después de «|», sus datos. */
    fun conNota(detalle: String, nota: String): String {
        val (texto, datos) = detalle.substringBefore('|') to detalle.substringAfter('|', "")
        val previa = texto.trim().removePrefix("ok").trim(' ', ',', '.')
        return "ok, " + (if (previa.isEmpty()) "" else "$previa. ") + nota + (if (datos.isEmpty()) "" else "|$datos")
    }
}
