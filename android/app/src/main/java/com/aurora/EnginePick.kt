package com.aurora

/**
 * 0.25: qué motor de voz usa Aurora. Android puede tener varios (el de Google, el de Samsung, uno neuronal sin conexión
 * como el de sherpa-onnx). Sin elección, Aurora usa el predeterminado del teléfono, como antes. Sin Android (se prueba
 * en la JVM): recibe los paquetes instalados y devuelve paquetes.
 */
object EnginePick {
    /** El motor neuronal sin conexión de sherpa-onnx (voces Piper en español de México). */
    const val NEURAL = "com.k2fsa.sherpa.onnx.tts.engine"

    /** El motor elegido si sigue instalado; null = el predeterminado del teléfono. */
    fun chosen(saved: String?, installed: List<String>): String? = saved?.takeIf { it in installed }

    /** El siguiente motor de la lista; después del último vuelve al predeterminado (null). */
    fun next(current: String?, installed: List<String>): String? {
        if (installed.isEmpty()) return null
        val i = installed.indexOf(current)
        return if (i + 1 < installed.size) installed[i + 1] else null
    }
}
