package com.aurora

import android.app.AlertDialog
import android.app.KeyguardManager
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 0.35: donde se escribe el PIN, dos veces. Es una ventana de Android y no de la interfaz web a propósito: el PIN no pasa por el WebView, y
 * con FLAG_SECURE no sale en capturas, grabaciones ni en la lista de apps recientes.
 */
object PinHoja {
    fun abre(act: MainActivity, listo: () -> Unit) {
        val conectados = PinDecide.distintos(Desbloqueo.conectados(act))
        val segura = act.getSystemService(KeyguardManager::class.java).isDeviceSecure
        PinDecide.faltaParaEncender(segura, conectados, ShizukuPuente.estado(act))?.let { act.decir("aviso", it); return }
        val suyo = conectados.single()
        val dp = act.resources.displayMetrics.density
        fun campo(pista: String) = EditText(act).apply {
            hint = pista
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            filters = arrayOf(InputFilter.LengthFilter(16))
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            isSaveEnabled = false
            isLongClickable = false
        }
        val uno = campo("Tu PIN"); val dos = campo("Otra vez")
        val texto = TextView(act).apply {
            textSize = 15f
            text = "Con «${suyo.nombre}» conectados, Aurora desbloqueará para poner música, abrir una app, navegar o llamar, y volverá a bloquear.\n\n" +
                "Quien tenga tus audífonos conectados cerca de tu teléfono podría pedirlo también. El PIN se guarda cifrado aquí y no sale del teléfono."
        }
        val caja = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((24 * dp).toInt(), (12 * dp).toInt(), (24 * dp).toInt(), 0)
            addView(texto); addView(uno); addView(dos)
        }
        val tema = if (Look.dark(act)) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
        val d = AlertDialog.Builder(act, tema).setTitle("Desbloquear con mis audífonos").setView(caja)
            .setPositiveButton("Encender", null).setNegativeButton("Cancelar", null).create()
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        d.setOnDismissListener { uno.text.clear(); dos.text.clear() }
        d.setOnShowListener {
            val si = d.getButton(AlertDialog.BUTTON_POSITIVE)
            si.filterTouchesWhenObscured = true   // que nada pueda taparlo y robarse el toque
            si.setOnClickListener {
                val a = uno.text.toString()
                PinDecide.problemaDelPin(a, dos.text.toString())?.let { dos.error = it; return@setOnClickListener }
                si.isEnabled = false
                Thread {
                    val ok = PinGuardado(act).guarda(a, suyo)
                    act.runOnUiThread {
                        if (!act.isDestroyed && d.isShowing) d.dismiss()
                        act.decir("aviso", if (ok) "Encendido. Pruébalo con el teléfono en la mano" else "Tu teléfono no dejó guardar el PIN cifrado")
                        listo()
                    }
                }.start()
            }
        }
        d.show()
    }
}
