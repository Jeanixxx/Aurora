package com.aurora

import android.app.Notification
import android.os.Build

/**
 * 0.25: Live Updates de Android 16. Una notificación «en curso» que el usuario empezó (el modo coche, un recordatorio a
 * punto de sonar) se pide como Live Update: sube en el panel y deja un chip con texto corto en la barra de estado.
 * Android decide si la promueve (el usuario puede apagarlo por app y Motorola puede poner reglas propias); si no, queda
 * como la notificación de siempre.
 *
 * Los dos métodos son de la API 36 y la app compila con la 35 (subir compileSdk pide otra versión de Gradle y del plugin
 * de Android). Por eso se llaman por nombre, solo en Android 16 o más. Cuando la app compile con la 36, se cambian por
 * las llamadas directas y este archivo se va.
 */
object LiveUpdate {
    /** [chip]: el texto del chip (menos de 7 letras se ve completo); null deja que el chip muestre la hora o la cuenta atrás. */
    fun request(builder: Notification.Builder, chip: String? = null): Notification.Builder {
        if (Build.VERSION.SDK_INT < 36) return builder
        call(builder, "setRequestPromotedOngoing", Boolean::class.javaPrimitiveType!!, true)
        if (chip != null) call(builder, "setShortCriticalText", String::class.java, chip)
        return builder
    }

    private fun call(builder: Notification.Builder, name: String, type: Class<*>, value: Any) {
        runCatching { Notification.Builder::class.java.getMethod(name, type).invoke(builder, value) }
    }
}
